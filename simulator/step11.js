const { assertEndpointExists } = require("./common");
const { postJson, printResponse } = require("./step-utils");

/**
 * STEP 11 simulator - synchronized baseline vs ReentrantLock/ReadWriteLock.
 *
 * Đây là 🟢 enabler: synchronized không sai, nhưng Lock API mở thêm tryLock, timeout, nhiều reader.
 */
async function main() {
  await assertEndpointExists("/api/step11/buggy/update-balance", "step11");
  const buggy = await postJson("/api/step11/buggy/update-balance");
  const fixed = await postJson("/api/step11/fixed/update-balance");
  printResponse("STEP 11 - BASELINE (synchronized)", buggy);
  printResponse("STEP 11 - ENABLER (ReentrantLock/ReadWriteLock)", fixed);

  console.log("\n=== VERDICT ===");
  console.log("Không gọi synchronized là bug: nó vẫn đúng và đơn giản.");
  console.log(`FIXED tryLockAcquired=${fixed.details.tryLockAcquired}.`);
  console.log("=> ReentrantLock/ReadWriteLock đáng dùng khi cần khả năng mà synchronized không có.");
}

main().catch((err) => {
  console.error(err);
  process.exit(1);
});
