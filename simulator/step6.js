const { assertEndpointExists } = require("./common");
const { postJson, printResponse } = require("./step-utils");

/**
 * STEP 6 simulator - deadlock/liveness.
 *
 * BUGGY cố tình tạo 2 thread lock A->B và B->A. Controller không để request treo vô hạn mà dùng
 * deadline nội bộ để báo deadlockDetected=true. FIXED lock theo thứ tự cố định.
 */
async function main() {
  await assertEndpointExists("/api/step6/buggy/transfer", "step6");

  const buggy = await postJson("/api/step6/buggy/transfer");
  const fixed = await postJson("/api/step6/fixed/transfer");
  printResponse("STEP 6 - BUGGY (lock ngược thứ tự)", buggy);
  printResponse("STEP 6 - FIXED (lock ordering)", fixed);

  console.log("\n=== VERDICT ===");
  console.log(
    buggy.details.deadlockDetected
      ? "BUG CONFIRMED: BUGGY không hoàn tất trong deadline vì 2 thread chờ lock của nhau."
      : "Chưa thấy deadlock ở lượt này, cần kiểm tra lại cách ép 2 thread vào lock đầu tiên."
  );
  console.log(
    fixed.details.deadlockDetected
      ? "FIX FAILED: FIXED vẫn bị deadlock."
      : "FIX VERIFIED: lock ordering giúp transfer hoàn tất trong deadline."
  );
}

main().catch((err) => {
  console.error(err);
  process.exit(1);
});
