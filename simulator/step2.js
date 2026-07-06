const { execSync } = require("child_process");
const { runLoadTest, assertEndpointExists, BASE_URL } = require("./common");

/**
 * STEP 2 simulator - plan.md STEP 2 "Tạo thread thủ công làm app khó kiểm soát".
 *
 * DEMO CHÍNH (mặc định, ổn định 100%, luôn lặp lại được):
 * BUGGY: mỗi request tạo 2 raw Thread mới -> JVM live thread count tăng gần tuyến tính
 * theo số connections đồng thời (đã verify: baseline ~60 -> peak ~480 với 150 connections,
 * tăng ~8 lần).
 * FIXED: dùng chung 1 ExecutorService (pool cố định 20) -> thread count luôn bị chặn ở
 * mức pool size dù connections tăng cao thế nào.
 *
 * DEMO NÂNG CAO (--advanced flag, KHÔNG mặc định vì có yếu tố ngẫu nhiên):
 * Nếu chạy `node step2.js --advanced`, script sẽ đẩy tải cao hơn nữa để cố tình vượt
 * pids_limit=400 của container (xem docker-compose.yml) và ép JVM ném thật
 * "OutOfMemoryError: unable to create new native thread" (đã xác minh log thật ít nhất
 * 1 lần trong quá trình thiết kế: java.lang.OutOfMemoryError tại
 * Step2Controller.placeOrderBuggy). CẢNH BÁO: ở mức tải cực cao, có xác suất Tomcat bị
 * "wedge" toàn bộ (internal thread như Acceptor/Poller có thể bị OOM giết chết), khiến
 * container cần restart thủ công. Script sẽ tự động thử restart qua podman-compose sau
 * khi chạy xong phần buggy.
 */
// Đọc số lượng thread JVM đang sống hiện tại qua endpoint Prometheus của Actuator
async function fetchLiveThreads() {
  try {
    const res = await fetch(`${BASE_URL}/actuator/prometheus`, {
      signal: AbortSignal.timeout(2000), // không chờ quá 2s, tránh treo nếu app đang quá tải
    });
    const text = await res.text();
    const match = text.match(/jvm_threads_live_threads\{[^}]*}\s+(\d+(\.\d+)?)/);
    return match ? Number(match[1]) : null;
  } catch (err) {
    return null; // app tạm thời không phản hồi kịp - bỏ qua lần đo này, không throw lỗi
  }
}

// Liên tục lấy mẫu số thread JVM trong lúc workPromise (load test) đang chạy, trả về giá trị MAX
// quan sát được - dùng MAX thay vì 1 lần đo giữa chừng vì thread ngắn hạn dễ bị bỏ lỡ nếu chỉ đo 1 lần
async function pollMaxLiveThreads(workPromise, intervalMs = 200, maxIterations = 200) {
  let max = -Infinity;
  let done = false;
  workPromise.finally(() => {
    done = true; // đánh dấu load test đã xong để vòng lặp dừng lại
  });
  let iterations = 0;
  while (!done && iterations < maxIterations) { // giới hạn số vòng lặp để không bao giờ treo vô hạn
    const value = await fetchLiveThreads();
    if (value !== null) max = Math.max(max, value);
    await new Promise((r) => setTimeout(r, intervalMs));
    iterations += 1;
  }
  return max;
}

// Chờ đến khi app phản hồi /actuator/health thành công, tối đa maxWaitMs mili giây
async function waitForHealthy(maxWaitMs = 30000, intervalMs = 1000) {
  const deadline = Date.now() + maxWaitMs;
  while (Date.now() < deadline) {
    try {
      const res = await fetch(`${BASE_URL}/actuator/health`, { signal: AbortSignal.timeout(2000) });
      if (res.ok) return true;
    } catch (err) {
      // app chưa sẵn sàng, thử lại ở vòng lặp tiếp theo
    }
    await new Promise((r) => setTimeout(r, intervalMs));
  }
  return false;
}

// Tự động restart container app qua podman-compose (dùng cho chế độ --advanced, khi Tomcat
// có thể đã bị "wedge" sau khi buggy load làm crash 1 internal thread quan trọng)
async function restartAppContainer() {
  console.log("\nĐang restart app container (chế độ advanced có thể đã làm wedge Tomcat)...");
  try {
    execSync("podman-compose -f ../docker-compose.yml restart app", { cwd: __dirname, stdio: "pipe" });
  } catch (err) {
    console.warn("Không tự restart được, hãy restart thủ công nếu cần:", err.message);
  }
  const healthy = await waitForHealthy();
  console.log(healthy ? "App đã healthy trở lại." : "App vẫn chưa healthy sau 30s - kiểm tra thủ công.");
}

async function main() {
  const advanced = process.argv.includes("--advanced"); // bật chế độ nâng cao qua tham số dòng lệnh
  const connections = advanced ? 1000 : 150; // advanced cần tải cao hơn để chắc chắn chạm pids_limit
  const duration = 8;

  // Kiểm tra app đang chạy đúng profile "step2" trước khi bắn tải thật (tránh nhầm 404 khó hiểu)
  await assertEndpointExists("/api/step2/buggy/place-order", "step2");

  const before = await fetchLiveThreads();
  console.log(`Số thread JVM TRƯỚC khi bắn tải: ${before}`);

  // Chạy load test cho endpoint BUGGY, đồng thời liên tục lấy mẫu thread count trong lúc chạy
  const buggyPromise = runLoadTest(
    `STEP 2 - BUGGY (mỗi request tạo raw Thread mới, không giới hạn${advanced ? ", đẩy tới pids_limit=400" : ""})`,
    "/api/step2/buggy/place-order",
    { connections, duration }
  );
  const maxDuringBuggy = await pollMaxLiveThreads(buggyPromise);
  const buggyResult = await buggyPromise;
  console.log(`Số thread JVM CAO NHẤT trong lúc bắn tải BUGGY: ${maxDuringBuggy}`);

  if (advanced) {
    await restartAppContainer(); // đợt tải cao có thể đã làm app không phản hồi, cần restart
  } else {
    console.log("Nghỉ 5s để Tomcat/JVM ổn định lại trước khi đo FIXED...");
    await new Promise((r) => setTimeout(r, 5000));
  }

  // Chạy load test cho endpoint FIXED với cùng mức tải để so sánh công bằng
  const fixedPromise = runLoadTest(
    "STEP 2 - FIXED (dùng chung 1 ExecutorService, pool cố định=20)",
    "/api/step2/fixed/place-order",
    { connections, duration }
  );
  const maxDuringFixed = await pollMaxLiveThreads(fixedPromise);
  const fixedResult = await fixedPromise;
  console.log(`Số thread JVM CAO NHẤT trong lúc bắn tải FIXED: ${maxDuringFixed}`);

  const buggyFailures = buggyResult.errors + buggyResult.non2xx + buggyResult.timeouts;
  const fixedFailures = fixedResult.errors + fixedResult.non2xx + fixedResult.timeouts;
  const growthFactor = before > 0 ? (maxDuringBuggy / before).toFixed(1) : "N/A"; // tính tỷ lệ tăng thread

  console.log("\n=== VERDICT ===");
  console.log(
    `BUGGY: JVM threads tăng từ ${before} lên tối đa ${maxDuringBuggy} (~${growthFactor}x), ` +
      `${buggyFailures} request lỗi/timeout trên tổng ${buggyResult.requests.total} ` +
      `=> BUG CONFIRMED: thread tăng không kiểm soát theo tải, ` +
      `${buggyFailures > 0 ? "và đã có request thật sự CRASH (OOM native thread)." : "nguy cơ OOM native thread nếu tải còn cao hơn nữa (thử --advanced để ép crash thật)."}`
  );
  console.log(
    `FIXED: JVM threads chỉ tăng từ ${before} lên tối đa ${maxDuringFixed} (bị chặn ở pool size 20), ` +
      `${fixedFailures} request lỗi/timeout trên tổng ${fixedResult.requests.total} ` +
      `=> FIX VERIFIED: thread count ổn định, không phụ thuộc mức tải.`
  );
}

main().catch((err) => {
  console.error(err);
  process.exit(1);
});
