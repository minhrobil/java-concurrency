const { assertEndpointExists } = require("./common");
const { postJson, printResponse } = require("./step-utils");

/**
 * STEP 5 simulator - wait/notify vs busy-wait.
 *
 * Step này là 🟢/hiệu năng CPU, không phải bug đúng/sai. Cả hai endpoint đều nhận được order,
 * nhưng BUGGY phải quay vòng hàng chục triệu lần trong lúc chờ producer.
 */
async function main() {
  await assertEndpointExists("/api/step5/buggy/wait-order", "step5");

  const buggy = await postJson("/api/step5/buggy/wait-order");
  const fixed = await postJson("/api/step5/fixed/wait-order");
  printResponse("STEP 5 - BUGGY (busy-wait)", buggy);
  printResponse("STEP 5 - FIXED (wait/notify)", fixed);

  const spinCount = buggy.details.spinCount;
  const waitCount = fixed.details.waitCount;
  console.log("\n=== VERDICT ===");
  console.log(`BUGGY vẫn nhận đúng order nhưng phải quay ${spinCount.toLocaleString("vi-VN")} vòng.`);
  console.log(`FIXED chỉ wait ${waitCount} lần rồi được notify.`);
  console.log("=> wait/notify không sửa correctness bug; nó loại bỏ CPU waste và code chờ thủ công.");
}

main().catch((err) => {
  console.error(err);
  process.exit(1);
});
