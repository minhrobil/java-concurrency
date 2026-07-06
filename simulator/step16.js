const { assertEndpointExists } = require("./common");
const { postJson, printResponse } = require("./step-utils");

/**
 * STEP 16 simulator - tuần tự vs CompletableFuture compose.
 */
async function main() {
  await assertEndpointExists("/api/step16/buggy/order-detail", "step16");
  const buggy = await postJson("/api/step16/buggy/order-detail");
  const fixed = await postJson("/api/step16/fixed/order-detail");
  printResponse("STEP 16 - BUGGY (3 API tuần tự)", buggy);
  printResponse("STEP 16 - FIXED (CompletableFuture song song)", fixed);

  const speedup = buggy.elapsedMillis / Math.max(fixed.elapsedMillis, 1);
  console.log("\n=== VERDICT ===");
  console.log(`BUGGY elapsed=${buggy.elapsedMillis}ms, FIXED elapsed=${fixed.elapsedMillis}ms, speedup=${speedup.toFixed(2)}x.`);
  console.log("=> CompletableFuture giúp song song hóa I/O độc lập và compose kết quả rõ hơn.");
  console.log("Lưu ý: timeout của CompletableFuture không tự kill HTTP/DB call bên dưới nếu client không có timeout riêng.");
}

main().catch((err) => {
  console.error(err);
  process.exit(1);
});
