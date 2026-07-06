const { assertEndpointExists } = require("./common");
const { postJson, printResponse } = require("./step-utils");

/**
 * STEP 19 simulator - Future without timeout vs timeout/cancel/shutdown.
 */
async function main() {
  await assertEndpointExists("/api/step19/buggy/call-slow-api", "step19");
  const buggy = await postJson("/api/step19/buggy/call-slow-api");
  const fixed = await postJson("/api/step19/fixed/call-slow-api");
  printResponse("STEP 19 - BUGGY (future.get không timeout)", buggy);
  printResponse("STEP 19 - FIXED (timeout + cancel + shutdown)", fixed);

  console.log("\n=== VERDICT ===");
  console.log(`BUGGY elapsed=${buggy.elapsedMillis}ms vì chờ slow API tới khi xong.`);
  console.log(`FIXED cancelRequested=${fixed.details.cancelRequested}, executorTerminated=${fixed.details.executorTerminated}.`);
  console.log("=> Timeout ở caller phải đi cùng task tôn trọng interrupt và shutdown sequence rõ ràng.");
}

main().catch((err) => {
  console.error(err);
  process.exit(1);
});
