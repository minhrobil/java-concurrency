const { assertEndpointExists } = require("./common");
const { postJson, printResponse } = require("./step-utils");

/**
 * STEP 18 simulator - sequential CPU work vs ForkJoin RecursiveTask.
 */
async function main() {
  await assertEndpointExists("/api/step18/buggy/sum", "step18");
  const buggy = await postJson("/api/step18/buggy/sum");
  const fixed = await postJson("/api/step18/fixed/sum");
  printResponse("STEP 18 - BUGGY (sequential sum)", buggy);
  printResponse("STEP 18 - FIXED (ForkJoin RecursiveTask)", fixed);

  console.log("\n=== VERDICT ===");
  console.log(`BUGGY total=${buggy.details.total}, FIXED total=${fixed.details.total}.`);
  console.log(`ForkJoin parallelism=${fixed.details.parallelism}.`);
  console.log("=> Cả hai đúng; ForkJoin chỉ đáng dùng khi workload CPU đủ lớn để bù overhead chia nhỏ.");
}

main().catch((err) => {
  console.error(err);
  process.exit(1);
});
