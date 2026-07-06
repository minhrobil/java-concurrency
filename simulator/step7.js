const { assertEndpointExists } = require("./common");
const { postJson, printResponse } = require("./step-utils");

/**
 * STEP 7 simulator - JMM / happens-before / safe publication.
 *
 * Đây là step 🟢 lý thuyết nền tảng, không cố tạo flaky runtime bug. Simulator đóng vai trò
 * checklist tương tác: BUGGY mô tả this-escape, FIXED mô tả publish an toàn bằng immutable object.
 */
async function main() {
  await assertEndpointExists("/api/step7/buggy/publish", "step7");

  const buggy = await postJson("/api/step7/buggy/publish");
  const fixed = await postJson("/api/step7/fixed/publish");
  printResponse("STEP 7 - BUGGY PATTERN (this-escape)", buggy);
  printResponse("STEP 7 - FIXED PATTERN (safe publication)", fixed);

  console.log("\n=== VERDICT ===");
  console.log("Không có stress verdict cho Step 7: đây là bài JMM/suy luận happens-before.");
  console.log("Điểm cần nhớ: đừng để reference thoát trước constructor; ưu tiên immutable final object hoặc publish qua kênh có happens-before.");
}

main().catch((err) => {
  console.error(err);
  process.exit(1);
});
