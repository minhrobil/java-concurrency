const { assertEndpointExists } = require("./common");
const { postJson, printResponse } = require("./step-utils");

/**
 * STEP 12 simulator - synchronized read vs StampedLock optimistic read.
 *
 * Step này là 🟡 trade-off hẹp: optimistic read có lợi khi đọc nhiều, ghi ít, nhưng code phức tạp hơn.
 */
async function main() {
  await assertEndpointExists("/api/step12/buggy/read-point", "step12");
  const buggy = await postJson("/api/step12/buggy/read-point");
  const fixed = await postJson("/api/step12/fixed/read-point");
  printResponse("STEP 12 - BASELINE (synchronized read)", buggy);
  printResponse("STEP 12 - FIXED (StampedLock optimistic read)", fixed);

  console.log("\n=== VERDICT ===");
  console.log(`BUGGY sum=${buggy.details.sum}; FIXED sum=${fixed.details.sum}; cả hai đều đúng.`);
  console.log(`optimisticReadValid=${fixed.details.optimisticReadValid}.`);
  console.log("=> StampedLock là trade-off hiệu năng/độ phức tạp, không phải replacement mặc định.");
}

main().catch((err) => {
  console.error(err);
  process.exit(1);
});
