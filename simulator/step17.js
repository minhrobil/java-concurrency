const { assertEndpointExists } = require("./common");
const { postJson, printResponse } = require("./step-utils");

/**
 * STEP 17 simulator - Thread.sleep retry vs ScheduledExecutorService.
 */
async function main() {
  await assertEndpointExists("/api/step17/buggy/retry", "step17");
  const buggy = await postJson("/api/step17/buggy/retry");
  const fixed = await postJson("/api/step17/fixed/retry");
  printResponse("STEP 17 - BUGGY (sleep retry trong request thread)", buggy);
  printResponse("STEP 17 - FIXED (scheduled retry)", fixed);

  console.log("\n=== VERDICT ===");
  console.log(`BUGGY giữ request thread ${buggy.elapsedMillis}ms để sleep retry.`);
  console.log(`FIXED dùng scheduler, scheduledAttempts=${fixed.details.scheduledAttempts}.`);
  console.log("=> ScheduledExecutorService là enabler cho delay/retry/job định kỳ có cấu trúc.");
}

main().catch((err) => {
  console.error(err);
  process.exit(1);
});
