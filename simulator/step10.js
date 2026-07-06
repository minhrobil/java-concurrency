const { assertEndpointExists } = require("./common");
const { postJson, printResponse } = require("./step-utils");

/**
 * STEP 10 simulator - producer/consumer bằng shared List vs BlockingQueue.
 */
async function main() {
  await assertEndpointExists("/api/step10/buggy/produce-consume", "step10");

  const buggy = await postJson("/api/step10/buggy/produce-consume");
  const fixed = await postJson("/api/step10/fixed/produce-consume");
  printResponse("STEP 10 - BUGGY (ArrayList shared)", buggy);
  printResponse("STEP 10 - FIXED (BlockingQueue)", fixed);

  console.log("\n=== VERDICT ===");
  console.log(
    buggy.details.completedWithinDeadline
      ? "BUGGY lượt này hoàn tất, nhưng vẫn dùng ArrayList shared không có thread-safety contract."
      : "BUG CONFIRMED: BUGGY không hoàn tất đúng hạn do tự nối producer/consumer bằng shared List."
  );
  console.log(
    fixed.details.completedWithinDeadline
      ? "FIX VERIFIED: BlockingQueue hoàn tất, có backpressure bằng put/take."
      : "FIX FAILED: BlockingQueue không hoàn tất đúng hạn."
  );
}

main().catch((err) => {
  console.error(err);
  process.exit(1);
});
