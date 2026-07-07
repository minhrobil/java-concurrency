const autocannon = require("autocannon");
const { execFile } = require("child_process");
const { BASE_URL, assertEndpointExists } = require("./common");

const OBSERVE = process.env.STEP1_OBSERVE !== "false";
const CONTAINER_NAME = process.env.LAB_APP_CONTAINER || "concurrency-lab-app";

/**
 * STEP 1 simulator - plan.md STEP 1 "Code chạy tuần tự quá chậm".
 *
 * Thay vì so latency trung bình (chỉ chênh %), script này bắn TRỌN 1 batch
 * cố định N request qua M connection (autocannon amount mode) và đo TỔNG
 * THỜI GIAN xử lý hết batch - một con số tuyệt đối (giây) dễ hiểu và gây
 * ấn tượng mạnh hơn nhiều: "cùng xử lý 320 đơn hàng, buggy mất bao lâu, fixed
 * mất bao lâu".
 *
 * Vì mỗi connection tự chạy tuần tự các request của mình (round-trip xong mới
 * gửi tiếp), tổng thời gian gần đúng bằng:
 *   (amount / connections) * thời gian xử lý trung bình của 1 request
 * BUGGY: 4 tác vụ tuần tự (reserveInventory+chargePayment+fraudCheck+sendEmail) = ~4s/request.
 * FIXED: 3 tác vụ đầu chạy song song (~1s) + sendEmail (~1s) = ~2s/request.
 * => Chênh lệch tổng thời gian gần như gấp đôi, không phụ thuộc vào việc chỉnh Tomcat pool.
 */
function sleep(ms) {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

function containerEngine() {
  if (process.env.CONTAINER_ENGINE) return process.env.CONTAINER_ENGINE;
  if (process.env.LAB_RUNTIME === "podman") return "podman";
  if (process.env.LAB_RUNTIME === "docker") return "docker";
  return process.platform === "darwin" ? "docker" : "podman";
}

function execEngine(args, timeoutMillis = 1500) {
  return new Promise((resolve) => {
    execFile(containerEngine(), args, { timeout: timeoutMillis }, (error, stdout) => {
      resolve(error ? "" : stdout.trim());
    });
  });
}

function metricValue(prometheusText, metricName, labelMatcher = "") {
  const lines = prometheusText.split("\n");
  for (const line of lines) {
    if (!line.startsWith(metricName)) continue;
    if (labelMatcher && !line.includes(labelMatcher)) continue;
    const value = Number(line.trim().split(/\s+/).pop());
    return Number.isFinite(value) ? value : 0;
  }
  return 0;
}

async function readPrometheusMetrics() {
  const res = await fetch(`${BASE_URL}/actuator/prometheus`, {
    signal: AbortSignal.timeout(1000),
  });
  return res.ok ? res.text() : "";
}

async function readTomcatDiagnostics() {
  const res = await fetch(`${BASE_URL}/api/step1/diagnostics/tomcat`, {
    signal: AbortSignal.timeout(1000),
  });
  return res.ok ? res.json() : null;
}

async function readSocketStates() {
  const script = [
    "awk '",
    "function state(s){",
    "m[\"01\"]=\"ESTABLISHED\";m[\"02\"]=\"SYN_SENT\";m[\"03\"]=\"SYN_RECV\";m[\"06\"]=\"TIME_WAIT\";m[\"08\"]=\"CLOSE_WAIT\";m[\"0A\"]=\"LISTEN\";",
    "return (s in m)?m[s]:s",
    "}",
    "NR>1 && ($2 ~ /:1F90$/ || $3 ~ /:1F90$/) {c[state($4)]++}",
    "END {for (s in c) print s \"=\" c[s]}' /proc/net/tcp /proc/net/tcp6 2>/dev/null",
  ].join("");
  const output = await execEngine(["exec", CONTAINER_NAME, "sh", "-lc", script]);
  return output.replace(/\n/g, " ") || "không đọc được socket";
}

async function sampleDuringLoad(label, isDone) {
  if (!OBSERVE) return;

  console.log("\n--- OBSERVE trong lúc chạy load ---");
  while (!isDone()) {
    let metricText = "metrics=timeout";
    let socketText = "sockets=không đọc được";

    try {
      const diagnostics = await readTomcatDiagnostics();
      const metrics = await readPrometheusMetrics(); // request này cũng cần Tomcat worker, nên overload có thể làm timeout
      const activePost = metricValue(metrics, "http_server_requests_active_seconds_count", 'method="POST"');
      const liveThreads = metricValue(metrics, "jvm_threads_live_threads");
      const waitingThreads = metricValue(metrics, "jvm_threads_states_threads", 'state="waiting"');
      const timedWaitingThreads = metricValue(metrics, "jvm_threads_states_threads", 'state="timed-waiting"');
      const tomcat = diagnostics?.tomcat || {};
      metricText =
        `controllerInFlight=${diagnostics?.controllerInFlight ?? "?"} ` +
        `tomcatActive=${tomcat.activeWorkerThreads ?? "?"} ` +
        `tomcatQueue=${tomcat.queuedTasks ?? "?"} ` +
        `submitted=${tomcat.submittedCount ?? "?"} ` +
        `tomcatConnections=${tomcat.currentConnections ?? "?"} ` +
        `activePost=${activePost} liveThreads=${liveThreads} ` +
        `waiting=${waitingThreads} timedWaiting=${timedWaitingThreads}`;
    } catch (error) {
      metricText = `metrics=${error.message}`;
    }

    try {
      socketText = `sockets{${await readSocketStates()}}`;
    } catch (error) {
      socketText = `sockets=${error.message}`;
    }

    console.log(`[${label}] ${metricText} ${socketText}`);
    await sleep(1000);
  }
}

async function runBatch(label, path, amount, connections) {
  console.log(`\n=== ${label} ===`);
  console.log(`POST ${BASE_URL}${path} | batch=${amount} requests qua ${connections} connections`);

  const wallClockStart = Date.now(); // mốc thời gian bắt đầu đo tổng wall-clock time
  let done = false;
  const resultPromise = new Promise((resolve, reject) => {
    autocannon(
      {
        url: `${BASE_URL}${path}`,
        method: "POST",
        connections, // số connection song song, mỗi connection tự xử lý tuần tự phần request của mình
        amount, // tổng số request CHÍNH XÁC cần hoàn thành, không dùng duration
        pipelining: 1,
      },
      (error, result) => {
        done = true;
        if (error) reject(error);
        else resolve(result);
      }
    );
  });
  const [result] = await Promise.all([
    resultPromise,
    sampleDuringLoad(label, () => done),
  ]);
  const wallClockSeconds = (Date.now() - wallClockStart) / 1000; // tổng thời gian thực tế đã trôi qua

  console.log(
    [
      `requests hoàn thành: ${result.requests.total}/${amount}`,
      `TỔNG THỜI GIAN xử lý hết batch: ${wallClockSeconds.toFixed(1)}s`,
      `latency avg=${result.latency.average}ms p95=${result.latency.p97_5}ms`,
      `errors=${result.errors} timeouts=${result.timeouts} non2xx=${result.non2xx}`,
    ].join("\n")
  );

  return { wallClockSeconds, result };
}

async function runStep1Mode(mode, options = {}) {
  const amount = options.amount || 320;
  const connections = options.connections || 40;
  const path = `/api/step1/${mode}/place-order`;
  const label = mode === "buggy"
    ? "STEP 1 - BUGGY (4 tác vụ tuần tự)"
    : "STEP 1 - FIXED (Thread + join)";

  await assertEndpointExists(path, "step1");
  return runBatch(label, path, amount, connections);
}

async function main() {
  const amount = 300; // tổng số order cần xử lý trong batch
  const connections = 300; // số connection phía client; server concurrency thực tế phụ thuộc Tomcat/pids_limit

  // Kiểm tra app đang chạy đúng profile "step1" trước khi bắn tải thật (tránh nhầm 404 khó hiểu)
  await assertEndpointExists("/api/step1/buggy/place-order", "step1");

  // Chạy batch với endpoint BUGGY trước (4 tác vụ tuần tự, tốn ~4s/request)
  const buggy = await runBatch(
    "STEP 1 - BUGGY (4 tác vụ tuần tự, ~4s/request)",
    "/api/step1/buggy/place-order",
    amount,
    connections
  );

  // Sau đó chạy batch với endpoint FIXED (3 tác vụ song song + email, tốn ~2s/request)
  const fixed = await runBatch(
    "STEP 1 - FIXED (3 tác vụ song song + email, ~2s/request)",
    "/api/step1/fixed/place-order",
    amount,
    connections
  );

  const speedup = buggy.wallClockSeconds / fixed.wallClockSeconds; // tỷ lệ nhanh hơn của fixed so với buggy

  console.log("\n=== VERDICT ===");
  console.log(`Xử lý cùng ${amount} order: BUGGY mất ${buggy.wallClockSeconds.toFixed(1)}s, ` +
      `FIXED chỉ mất ${fixed.wallClockSeconds.toFixed(1)}s.`);
  console.log(`=> FIXED nhanh hơn BUGGY khoảng ${speedup.toFixed(2)}x (kỳ vọng ~2.0x vì 4s -> 2s/request).`);
}

if (require.main === module) {
  main().catch((err) => {
    console.error(err);
    process.exit(1);
  });
}

module.exports = { runBatch, runStep1Mode };
