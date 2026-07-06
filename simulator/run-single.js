const autocannon = require("autocannon");
const { BASE_URL, assertEndpointExists, runLoadTest } = require("./common");
const { postJson, printResponse } = require("./step-utils");

const step = normalizeStep(process.argv[2]);
const mode = process.argv[3];

if (!step || !["buggy", "fixed"].includes(mode)) {
  console.error("Usage: node run-single.js <step1..step22|1..22> <buggy|fixed>");
  process.exit(1);
}

const SIMPLE_ENDPOINTS = {
  step5: {
    buggy: ["/api/step5/buggy/wait-order", "STEP 5 - BUGGY (busy-wait)"],
    fixed: ["/api/step5/fixed/wait-order", "STEP 5 - FIXED (wait/notify)"],
  },
  step6: {
    buggy: ["/api/step6/buggy/transfer", "STEP 6 - BUGGY (lock ngược thứ tự)"],
    fixed: ["/api/step6/fixed/transfer", "STEP 6 - FIXED (lock ordering)"],
  },
  step7: {
    buggy: ["/api/step7/buggy/publish", "STEP 7 - BUGGY PATTERN (this-escape)"],
    fixed: ["/api/step7/fixed/publish", "STEP 7 - FIXED PATTERN (safe publication)"],
  },
  step8: {
    buggy: ["/api/step8/buggy/calculate", "STEP 8 - BUGGY (Runnable + holder shared)"],
    fixed: ["/api/step8/fixed/calculate", "STEP 8 - FIXED (Callable + Future)"],
  },
  step9: {
    buggy: ["/api/step9/buggy/submit-burst", "STEP 9 - BUGGY (unbounded queue)"],
    fixed: ["/api/step9/fixed/submit-burst", "STEP 9 - FIXED (bounded queue)"],
  },
  step10: {
    buggy: ["/api/step10/buggy/produce-consume", "STEP 10 - BUGGY (ArrayList shared)"],
    fixed: ["/api/step10/fixed/produce-consume", "STEP 10 - FIXED (BlockingQueue)"],
  },
  step11: {
    buggy: ["/api/step11/buggy/update-balance", "STEP 11 - BASELINE (synchronized)"],
    fixed: ["/api/step11/fixed/update-balance", "STEP 11 - ENABLER (ReentrantLock/ReadWriteLock)"],
  },
  step12: {
    buggy: ["/api/step12/buggy/read-point", "STEP 12 - BASELINE (synchronized read)"],
    fixed: ["/api/step12/fixed/read-point", "STEP 12 - FIXED (StampedLock optimistic read)"],
  },
  step13: {
    buggy: ["/api/step13/buggy/count-product", "STEP 13 - BUGGY (HashMap + get/put)"],
    fixed: ["/api/step13/fixed/count-product", "STEP 13 - FIXED (ConcurrentHashMap.merge)"],
  },
  step14: {
    buggy: ["/api/step14/buggy/trace", "STEP 14 - BUGGY (static traceId)"],
    fixed: ["/api/step14/fixed/trace", "STEP 14 - FIXED (ThreadLocal + remove)"],
  },
  step15: {
    buggy: ["/api/step15/buggy/coordinate", "STEP 15 - BASELINE (manual counter/join)"],
    fixed: ["/api/step15/fixed/coordinate", "STEP 15 - FIXED (Latch/Semaphore/Barrier)"],
  },
  step16: {
    buggy: ["/api/step16/buggy/order-detail", "STEP 16 - BUGGY (3 API tuần tự)"],
    fixed: ["/api/step16/fixed/order-detail", "STEP 16 - FIXED (CompletableFuture song song)"],
  },
  step17: {
    buggy: ["/api/step17/buggy/retry", "STEP 17 - BUGGY (sleep retry trong request thread)"],
    fixed: ["/api/step17/fixed/retry", "STEP 17 - FIXED (scheduled retry)"],
  },
  step18: {
    buggy: ["/api/step18/buggy/sum", "STEP 18 - BUGGY (sequential sum)"],
    fixed: ["/api/step18/fixed/sum", "STEP 18 - FIXED (ForkJoin RecursiveTask)"],
  },
  step19: {
    buggy: ["/api/step19/buggy/call-slow-api", "STEP 19 - BUGGY (future.get không timeout)"],
    fixed: ["/api/step19/fixed/call-slow-api", "STEP 19 - FIXED (timeout + cancel + shutdown)"],
  },
  step20: {
    buggy: ["/api/step20/buggy/blocking-io", "STEP 20 - BUGGY (platform fixed pool)", 30000],
    fixed: ["/api/step20/fixed/blocking-io", "STEP 20 - FIXED (virtual thread per task)", 30000],
  },
  step21: {
    buggy: ["/api/step21/buggy/fetch-detail", "STEP 21 - BUGGY (future rời rạc)"],
    fixed: ["/api/step21/fixed/fetch-detail", "STEP 21 - FIXED (fail-one-cancel-rest)"],
  },
  step22: {
    buggy: ["/api/step22/buggy/send-email", "STEP 22 - BUGGY (commonPool mất ThreadLocal)"],
    fixed: ["/api/step22/fixed/send-email", "STEP 22 - FIXED (custom executor + truyền context)"],
  },
};

function normalizeStep(value) {
  if (!value) return null;
  const number = String(value).replace(/^step/, "");
  if (!/^\d+$/.test(number)) return null;
  const n = Number(number);
  return n >= 1 && n <= 22 ? `step${n}` : null;
}

async function runStep1() {
  const path = `/api/step1/${mode}/place-order`;
  await assertEndpointExists(path, "step1");
  const amount = 320;
  const connections = 40;
  const label = mode === "buggy"
    ? "STEP 1 - BUGGY (4 tác vụ tuần tự)"
    : "STEP 1 - FIXED (Thread + join)";
  console.log(`\n=== ${label} ===`);
  console.log(`POST ${BASE_URL}${path} | batch=${amount} requests qua ${connections} connections`);
  const wallClockStart = Date.now();
  const result = await autocannon({
    url: `${BASE_URL}${path}`,
    method: "POST",
    connections,
    amount,
    pipelining: 1,
  });
  const wallClockSeconds = (Date.now() - wallClockStart) / 1000;
  console.log(
    [
      `requests hoàn thành: ${result.requests.total}/${amount}`,
      `TỔNG THỜI GIAN xử lý hết batch: ${wallClockSeconds.toFixed(1)}s`,
      `latency avg=${result.latency.average}ms p95=${result.latency.p97_5}ms`,
      `errors=${result.errors} timeouts=${result.timeouts} non2xx=${result.non2xx}`,
    ].join("\n")
  );
}

async function runStep2() {
  const path = `/api/step2/${mode}/place-order`;
  await assertEndpointExists(path, "step2");
  const connections = process.argv.includes("--advanced") ? 1000 : 150;
  await runLoadTest(`STEP 2 - ${mode.toUpperCase()}`, path, { connections, duration: 8 });
}

async function runStep3() {
  const endpointMode = mode;
  await assertEndpointExists(`/api/step3/${endpointMode}/reset`, "step3");
  const totalRequests = 5000;
  const connections = 200;
  await fetch(`${BASE_URL}/api/step3/${endpointMode}/reset`, { method: "POST" });
  console.log(`\n=== STEP 3 - ${mode.toUpperCase()} ===`);
  const result = await autocannon({
    url: `${BASE_URL}/api/step3/${endpointMode}/increment`,
    method: "POST",
    connections,
    amount: totalRequests,
    pipelining: 1,
  });
  const countRes = await fetch(`${BASE_URL}/api/step3/${endpointMode}/count`);
  const count = (await countRes.json()).count;
  const lost = totalRequests - count;
  console.log(`expected=${totalRequests} actual=${count} lost=${lost}`);
  console.log(`avgRps=${result.requests.average} latencyAvg=${result.latency.average}ms errors=${result.errors} non2xx=${result.non2xx}`);
}

async function runStep4() {
  const path = `/api/step4/${mode}/stop-and-wait`;
  await assertEndpointExists(path, "step4");
  const json = await postJson(path, 20000);
  console.log(`\n=== STEP 4 - ${mode.toUpperCase()} ===`);
  console.log(JSON.stringify(json, null, 2));
}

async function runSimpleStep() {
  const config = SIMPLE_ENDPOINTS[step];
  if (!config) throw new Error(`No single-mode mapping for ${step}`);
  const [path, label, timeout] = config[mode];
  await assertEndpointExists(path, step);
  const json = await postJson(path, timeout || 15000);
  printResponse(label, json);
  console.log("\n=== VERDICT ===");
  console.log(`Single-mode run: ${step} ${mode}. Chạy không so sánh với mode còn lại trong cùng lượt.`);
}

async function main() {
  if (step === "step1") return runStep1();
  if (step === "step2") return runStep2();
  if (step === "step3") return runStep3();
  if (step === "step4") return runStep4();
  return runSimpleStep();
}

main().catch((err) => {
  console.error(err);
  process.exit(1);
});
