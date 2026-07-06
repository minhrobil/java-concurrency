const { assertEndpointExists } = require("./common");
const { postJson, printResponse } = require("./step-utils");

/**
 * STEP 21 simulator - future rời rạc vs fail-one-cancel-rest.
 *
 * Project Java 21 không bật preview nên endpoint FIXED mô phỏng semantic ShutdownOnFailure bằng
 * ExecutorCompletionService + cancel(true). context.md mô tả API StructuredTaskScope thật.
 */
async function main() {
  await assertEndpointExists("/api/step21/buggy/fetch-detail", "step21");
  const buggy = await postJson("/api/step21/buggy/fetch-detail");
  const fixed = await postJson("/api/step21/fixed/fetch-detail");
  printResponse("STEP 21 - BUGGY (future rời rạc)", buggy);
  printResponse("STEP 21 - FIXED (fail-one-cancel-rest)", fixed);

  console.log("\n=== VERDICT ===");
  console.log(`BUGGY paymentFailed=${buggy.details.paymentFailed}, shipmentStillRunning=${buggy.details.shipmentStillRunning}.`);
  console.log(`FIXED failed=${fixed.details.failed}, cancelledTasks=${fixed.details.cancelledTasks}.`);
  console.log("=> Structured Concurrency làm policy vòng đời nhóm task thành cấu trúc thay vì cleanup rải rác.");
}

main().catch((err) => {
  console.error(err);
  process.exit(1);
});
