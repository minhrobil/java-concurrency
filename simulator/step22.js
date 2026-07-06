const { assertEndpointExists } = require("./common");
const { postJson, printResponse } = require("./step-utils");

/**
 * STEP 22 simulator - Spring production concerns: executor, context, MDC-style propagation.
 */
async function main() {
  await assertEndpointExists("/api/step22/buggy/send-email", "step22");
  const buggy = await postJson("/api/step22/buggy/send-email");
  const fixed = await postJson("/api/step22/fixed/send-email");
  printResponse("STEP 22 - BUGGY (commonPool mất ThreadLocal)", buggy);
  printResponse("STEP 22 - FIXED (custom executor + truyền context)", fixed);

  console.log("\n=== VERDICT ===");
  console.log(`BUGGY result=${buggy.details.result}`);
  console.log(`FIXED result=${fixed.details.result}`);
  console.log("=> Trong Spring production, phải cấu hình executor rõ ràng và truyền context/MDC có chủ đích.");
}

main().catch((err) => {
  console.error(err);
  process.exit(1);
});
