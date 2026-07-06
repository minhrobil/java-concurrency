const autocannon = require("autocannon");
const { BASE_URL, assertEndpointExists } = require("./common");

/**
 * STEP 1 simulator - plan.md STEP 1 "Code chạy tuần tự quá chậm".
 *
 * Thay vì so latency trung bình (chỉ chênh %), script này bắn TRỌN 1 batch
 * cố định N request qua M connection (autocannon amount mode) và đo TỔNG
 * THỜI GIAN xử lý hết batch - một con số tuyệt đối (giây) dễ hiểu và gây
 * ấn tượng mạnh hơn nhiều: "cùng xử lý 320 đơn hàng, buggy mất bao lâu, fixed
 * mất bao lâu".
 *
 * Vì mỗi connection tự chạy tuần tự các request của mình (round-trip xong mới
 * gửi tiếp), tổng thời gian gần đúng bằng:
 *   (amount / connections) * thời gian xử lý trung bình của 1 request
 * BUGGY: 4 tác vụ tuần tự (reserveInventory+chargePayment+fraudCheck+sendEmail) = ~4s/request.
 * FIXED: 3 tác vụ đầu chạy song song (~1s) + sendEmail (~1s) = ~2s/request.
 * => Chênh lệch tổng thời gian gần như gấp đôi, không phụ thuộc vào việc chỉnh Tomcat pool.
 */
async function runBatch(label, path, amount, connections) {
  console.log(`\n=== ${label} ===`);
  console.log(`POST ${BASE_URL}${path} | batch=${amount} requests qua ${connections} connections`);

  const wallClockStart = Date.now(); // mốc thời gian bắt đầu đo tổng wall-clock time
  const result = await autocannon({
    url: `${BASE_URL}${path}`,
    method: "POST",
    connections, // số connection song song, mỗi connection tự xử lý tuần tự phần request của mình
    amount, // tổng số request CHÍNH XÁC cần hoàn thành, không dùng duration
    pipelining: 1,
  });
  const wallClockSeconds = (Date.now() - wallClockStart) / 1000; // tổng thời gian thực tế đã trôi qua

  console.log(
    [
      `requests hoàn thành: ${result.requests.total}/${amount}`,
      `TỔNG THỜI GIAN xử lý hết batch: ${wallClockSeconds.toFixed(1)}s`,
      `latency avg=${result.latency.average}ms p95=${result.latency.p97_5}ms`,
      `errors=${result.errors} timeouts=${result.timeouts} non2xx=${result.non2xx}`,
    ].join("\n")
  );

  return { wallClockSeconds, result };
}

async function main() {
  const amount = 300; // tổng số order cần xử lý trong batch
  const connections = 300; // => mỗi connection xử lý 320/40 = 8 request tuần tự

  // Kiểm tra app đang chạy đúng profile "step1" trước khi bắn tải thật (tránh nhầm 404 khó hiểu)
  await assertEndpointExists("/api/step1/buggy/place-order", "step1");

  // Chạy batch với endpoint BUGGY trước (4 tác vụ tuần tự, tốn ~4s/request)
  const buggy = await runBatch(
    "STEP 1 - BUGGY (4 tác vụ tuần tự, ~4s/request)",
    "/api/step1/buggy/place-order",
    amount,
    connections
  );

  // Sau đó chạy batch với endpoint FIXED (3 tác vụ song song + email, tốn ~2s/request)
  const fixed = await runBatch(
    "STEP 1 - FIXED (3 tác vụ song song + email, ~2s/request)",
    "/api/step1/fixed/place-order",
    amount,
    connections
  );

  const speedup = buggy.wallClockSeconds / fixed.wallClockSeconds; // tỷ lệ nhanh hơn của fixed so với buggy

  console.log("\n=== VERDICT ===");
  console.log(`Xử lý cùng ${amount} order: BUGGY mất ${buggy.wallClockSeconds.toFixed(1)}s, ` +
      `FIXED chỉ mất ${fixed.wallClockSeconds.toFixed(1)}s.`);
  console.log(`=> FIXED nhanh hơn BUGGY khoảng ${speedup.toFixed(2)}x (kỳ vọng ~2.0x vì 4s -> 2s/request).`);
}

main().catch((err) => {
  console.error(err);
  process.exit(1);
});
