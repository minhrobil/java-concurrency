const { assertEndpointExists } = require("./common");
const { postJson, printResponse } = require("./step-utils");

/**
 * STEP 13 simulator - HashMap shared vs ConcurrentHashMap.merge.
 *
 * Đây là 🔴 correctness bug. BUGGY có thể mất update; FIXED phải đạt expected.
 */
async function main() {
  await assertEndpointExists("/api/step13/buggy/count-product", "step13");
  const buggy = await postJson("/api/step13/buggy/count-product");
  const fixed = await postJson("/api/step13/fixed/count-product");
  printResponse("STEP 13 - BUGGY (HashMap + get/put)", buggy);
  printResponse("STEP 13 - FIXED (ConcurrentHashMap.merge)", fixed);

  console.log("\n=== VERDICT ===");
  console.log(`BUGGY expected=${buggy.details.expected}, actual=${buggy.details.actual}, lost=${buggy.details.lostUpdates}.`);
  console.log(`FIXED expected=${fixed.details.expected}, actual=${fixed.details.actual}, lost=${fixed.details.lostUpdates}.`);
  console.log(
    fixed.details.lostUpdates === 0
      ? "FIX VERIFIED: ConcurrentHashMap.merge giữ update atomic cho key."
      : "FIX FAILED: ConcurrentHashMap result không đúng."
  );
}

main().catch((err) => {
  console.error(err);
  process.exit(1);
});
