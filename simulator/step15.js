const { assertEndpointExists } = require("./common");
const { postJson, printResponse } = require("./step-utils");

/**
 * STEP 15 simulator - coordination primitives.
 */
async function main() {
  await assertEndpointExists("/api/step15/buggy/coordinate", "step15");
  const buggy = await postJson("/api/step15/buggy/coordinate");
  const fixed = await postJson("/api/step15/fixed/coordinate");
  printResponse("STEP 15 - BASELINE (biến đếm thủ công)", buggy);
  printResponse("STEP 15 - FIXED (Latch/Semaphore/Barrier)", fixed);

  console.log("\n=== VERDICT ===");
  console.log(`BUGGY completed=${buggy.details.completed}, nhưng tự quản lý trạng thái chờ.`);
  console.log(`FIXED completed=${fixed.details.completed}, maxConcurrent=${fixed.details.maxConcurrent}.`);
  console.log("=> Primitive chuyên dụng làm workflow nhiều thread rõ hơn và ít lỗi thủ công hơn.");
}

main().catch((err) => {
  console.error(err);
  process.exit(1);
});
