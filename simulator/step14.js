const { assertEndpointExists } = require("./common");
const { postJson, printResponse } = require("./step-utils");

/**
 * STEP 14 simulator - static context vs ThreadLocal.
 *
 * Step này vừa là 🟢 code quality vừa có bug thật nếu dùng static field thay request context.
 */
async function main() {
  await assertEndpointExists("/api/step14/buggy/trace", "step14");
  const buggy = await postJson("/api/step14/buggy/trace");
  const fixed = await postJson("/api/step14/fixed/trace");
  printResponse("STEP 14 - BUGGY (static traceId)", buggy);
  printResponse("STEP 14 - FIXED (ThreadLocal + remove)", fixed);

  console.log("\n=== VERDICT ===");
  console.log("BUGGY một request đơn vẫn trông đúng, nhưng static field có thể bị request khác ghi đè.");
  console.log("FIXED giữ traceId theo thread hiện tại và cleanup bằng remove().");
  console.log("=> ThreadLocal là công cụ context, nhưng phải nhớ không tự propagate qua async và phải remove.");
}

main().catch((err) => {
  console.error(err);
  process.exit(1);
});
