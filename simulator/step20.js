const { assertEndpointExists } = require("./common");
const { postJson, printResponse } = require("./step-utils");

/**
 * STEP 20 simulator - fixed platform pool vs virtual-thread-per-task cho blocking I/O giả lập.
 */
async function main() {
  await assertEndpointExists("/api/step20/buggy/blocking-io", "step20");
  const buggy = await postJson("/api/step20/buggy/blocking-io", 30000);
  const fixed = await postJson("/api/step20/fixed/blocking-io", 30000);
  printResponse("STEP 20 - BUGGY (platform fixed pool)", buggy);
  printResponse("STEP 20 - FIXED (virtual thread per task)", fixed);

  const speedup = buggy.elapsedMillis / Math.max(fixed.elapsedMillis, 1);
  console.log("\n=== VERDICT ===");
  console.log(`BUGGY elapsed=${buggy.elapsedMillis}ms, FIXED elapsed=${fixed.elapsedMillis}ms, speedup=${speedup.toFixed(2)}x.`);
  console.log("=> Virtual thread làm việc chờ I/O rẻ hơn, nhưng DB/API pool/rate limit/pinning vẫn phải đo riêng.");
}

main().catch((err) => {
  console.error(err);
  process.exit(1);
});
