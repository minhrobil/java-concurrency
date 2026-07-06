const { BASE_URL, assertEndpointExists } = require("./common");

/**
 * STEP 4 simulator - plan.md STEP 4 "Thread không thấy dữ liệu mới của thread khác".
 *
 * Vì đây là bug visibility, không phải race condition đơn giản, việc tái hiện lỗi có thể bị
 * phụ thuộc vào JIT và scheduler. Script này chạy nhiều vòng thử nhỏ (rounds) cho cả bản BUGGY
 * và bản FIXED, rồi báo số vòng mà worker vẫn còn sống sau khi đã gửi tín hiệu stop.
 * Nếu BUGGY có ít nhất 1 round không dừng đúng hạn, đây là bằng chứng thực nghiệm đủ để minh họa
 * bug dù không thể chắc chắn 100% mỗi lần chạy.
 */
async function runScenario(mode, label) {
  const path = `/api/step4/${mode}/stop-and-wait`;
  const res = await fetch(`${BASE_URL}${path}`, {
    method: "POST",
    signal: AbortSignal.timeout(20000),
  });
  const json = await res.json();
  console.log(`\n=== STEP 4 - ${label} ===`);
  console.log(`rounds=${json.rounds} failures=${json.failures} maxIterations=${json.maxIterations} deadline=${json.deadlineMillis}ms`);
  return json;
}

async function main() {
  await assertEndpointExists("/api/step4/buggy/stop-and-wait", "step4");

  const buggy = await runScenario("buggy", "BUGGY (boolean không volatile)");
  const fixed = await runScenario("fixed", "FIXED (volatile boolean)");

  console.log("\n=== VERDICT ===");
  console.log(
    `BUGGY: ${buggy.failures}/${buggy.rounds} round không dừng đúng hạn trong ${buggy.deadlineMillis}ms ` +
      `=> ${buggy.failures > 0 ? "BUG CONFIRMED: tín hiệu stop không luôn được nhìn thấy ngay." : "Lần này chưa tái hiện được visibility bug, cần chạy lại vài lần."}`
  );
  console.log(
    `FIXED: ${fixed.failures}/${fixed.rounds} round không dừng đúng hạn ` +
      `=> ${fixed.failures === 0 ? "FIX VERIFIED: tín hiệu stop luôn được nhìn thấy đúng lúc." : "Không như kỳ vọng, cần kiểm tra lại code."}`
  );
}

main().catch((err) => {
  console.error(err);
  process.exit(1);
});
