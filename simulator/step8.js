const { assertEndpointExists } = require("./common");
const { postJson, printResponse } = require("./step-utils");

/**
 * STEP 8 simulator - Runnable holder vs Callable/Future.
 *
 * Step này là 🟢 enabler: so sánh độ rõ ràng của cách lấy kết quả async, không phải stress test.
 */
async function main() {
  await assertEndpointExists("/api/step8/buggy/calculate", "step8");

  const buggy = await postJson("/api/step8/buggy/calculate");
  const fixed = await postJson("/api/step8/fixed/calculate");
  printResponse("STEP 8 - BUGGY (Runnable + holder shared)", buggy);
  printResponse("STEP 8 - FIXED (Callable + Future)", fixed);

  console.log("\n=== VERDICT ===");
  console.log(`BUGGY result=${buggy.details.result}, nhưng phải truyền qua holder shared.`);
  console.log(`FIXED result=${fixed.details.result}, Future giữ kết quả/exception có cấu trúc.`);
  console.log("=> Callable/Future là enabler để async task trả kết quả sạch hơn.");
}

main().catch((err) => {
  console.error(err);
  process.exit(1);
});
