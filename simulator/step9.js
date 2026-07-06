const { assertEndpointExists } = require("./common");
const { postJson, printResponse } = require("./step-utils");

/**
 * STEP 9 simulator - executor unbounded queue vs bounded queue/rejection.
 *
 * Đây là 🔴 resource-safety bug. Simulator không ép OOM thật mặc định, mà đo backlog sau một burst
 * nhỏ: BUGGY dùng LinkedBlockingQueue unbounded, FIXED dùng ArrayBlockingQueue có capacity rõ ràng.
 */
async function main() {
  await assertEndpointExists("/api/step9/buggy/submit-burst", "step9");

  const buggy = await postJson("/api/step9/buggy/submit-burst");
  const fixed = await postJson("/api/step9/fixed/submit-burst");
  printResponse("STEP 9 - BUGGY (newFixedThreadPool queue không giới hạn)", buggy);
  printResponse("STEP 9 - FIXED (bounded queue + rejection metric)", fixed);

  console.log("\n=== VERDICT ===");
  console.log(`BUGGY queuedAfterBurst=${buggy.details.queuedAfterBurst}, queueCapacity=${buggy.details.queueCapacity}.`);
  console.log(`FIXED queuedAfterBurst=${fixed.details.queuedAfterBurst}/${fixed.details.queueCapacity}, rejectedOrCallerRuns=${fixed.details.rejectedOrCallerRuns}.`);
  console.log(
    fixed.details.rejectedOrCallerRuns > 0
      ? "FIX VERIFIED: hệ thống tạo backpressure thay vì nhận task vô hạn."
      : "FIX hoạt động nhưng burst này chưa đủ để kích hoạt rejection; tăng burst nếu muốn thấy counter > 0."
  );
}

main().catch((err) => {
  console.error(err);
  process.exit(1);
});
