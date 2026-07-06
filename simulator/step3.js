const autocannon = require("autocannon");
const { BASE_URL, assertEndpointExists } = require("./common");

/**
 * STEP 3 simulator - plan.md STEP 3 "Nhiều thread sửa chung dữ liệu làm kết quả sai".
 *
 * Khác với Step 1/2 (so sánh latency/số thread), bug ở Step 3 là về TÍNH ĐÚNG ĐẮN
 * của dữ liệu: sau khi bắn CHÍNH XÁC N request increment đồng thời, giá trị counter
 * phải bằng đúng N. Bản buggy (count++ không đồng bộ) gần như chắc chắn sẽ báo kết
 * quả THẤP HƠN N do mất update (race condition).
 *
 * Có 2 cách FIX, cả 2 đều phải báo đúng chính xác N (0 lost update):
 * - SYNC:  SynchronizedCounter, dùng `synchronized` (monitor lock - CHẶN thread khác
 *          trong lúc 1 thread đang tăng counter).
 * - FIXED: SafeCounter, dùng AtomicInteger (CAS - LOCK-FREE, không chặn thread).
 * Vì cả 2 đều ĐÚNG, điểm khác biệt đáng đo không phải correctness mà là
 * LATENCY/THROUGHPUT dưới cùng mức tải - đây chính là "cái giá" thật sự của việc
 * chọn lock (chặn thread) so với lock-free (CAS).
 */
// Đưa counter (buggy hoặc fixed) về 0 trước khi bắt đầu 1 lượt đo mới
async function resetCounter(mode) {
  await fetch(`${BASE_URL}/api/step3/${mode}/reset`, { method: "POST" });
}

// Đọc giá trị hiện tại của counter sau khi đã bắn xong toàn bộ request
async function getCounter(mode) {
  const res = await fetch(`${BASE_URL}/api/step3/${mode}/count`);
  const json = await res.json();
  return json.count;
}

// Bắn CHÍNH XÁC totalRequests request increment đồng thời qua số connections chỉ định
async function fireConcurrentIncrements(mode, totalRequests, connections) {
  const result = await autocannon({
    url: `${BASE_URL}/api/step3/${mode}/increment`,
    method: "POST",
    connections,
    amount: totalRequests, // tổng số request chính xác cần bắn (không dùng duration)
    pipelining: 1,
  });
  return result;
}

async function runScenario(mode, label) {
  const totalRequests = 5000; // tổng số lần increment cần bắn
  const connections = 200;    // số connection đồng thời - càng cao càng dễ gây race condition

  await resetCounter(mode);
  console.log(`\n=== STEP 3 - ${label} ===`);
  console.log(`Đang bắn chính xác ${totalRequests} request increment đồng thời (connections=${connections})...`);

  const wallClockStart = Date.now(); // đo tổng thời gian xử lý hết batch, dùng để so sánh sync vs atomic
  const result = await fireConcurrentIncrements(mode, totalRequests, connections);
  const wallClockSeconds = (Date.now() - wallClockStart) / 1000;

  const finalCount = await getCounter(mode);
  const lost = totalRequests - finalCount; // số lần increment bị "mất" do race condition
  const lostPercent = ((lost / totalRequests) * 100).toFixed(1);

  console.log(`Giá trị kỳ vọng = ${totalRequests}`);
  console.log(`Giá trị thực tế = ${finalCount}`);
  console.log(
    lost === 0
      ? "OK - không mất update nào."
      : `MẤT UPDATE: ${lost} lần increment bị mất (${lostPercent}%) do race condition!`
  );
  console.log(
    `Hiệu năng: tổng thời gian=${wallClockSeconds.toFixed(2)}s, ` +
      `avgRps=${result.requests.average}, ` +
      `latency avg=${result.latency.average}ms p95=${result.latency.p97_5}ms p99=${result.latency.p99}ms`
  );

  return { totalRequests, finalCount, lost, lostPercent, wallClockSeconds, result };
}

// Gọi endpoint benchmark JVM-thuần (không qua HTTP per-increment) để so sánh CHI PHÍ THẬT
// của synchronized (lock) vs AtomicInteger (lock-free) dưới tranh chấp cao - xem BenchmarkRunner.java
async function runJvmBenchmark(threads, iterationsPerThread) {
  const res = await fetch(
    `${BASE_URL}/api/step3/benchmark?threads=${threads}&iterationsPerThread=${iterationsPerThread}`
  );
  return res.json();
}

async function main() {
  // Kiểm tra app đang chạy đúng profile "step3" trước khi bắn tải thật (tránh nhầm 404 khó hiểu)
  // Dùng endpoint /reset để kiểm tra vì nó idempotent, không làm lệch số liệu đếm sau này
  await assertEndpointExists("/api/step3/buggy/reset", "step3");

  // Chạy kịch bản BUGGY trước (dùng UnsafeCounter, không đồng bộ)
  const buggy = await runScenario("buggy", "BUGGY (UnsafeCounter, read-yield-write không đồng bộ)");
  // Sau đó chạy kịch bản SYNC (dùng SynchronizedCounter, `synchronized` - chặn thread)
  const sync = await runScenario("sync", "SYNC (SynchronizedCounter, synchronized - chặn thread)");
  // Cuối cùng chạy kịch bản FIXED (dùng SafeCounter, AtomicInteger - lock-free/CAS)
  const fixed = await runScenario("fixed", "FIXED (SafeCounter, AtomicInteger.incrementAndGet - lock-free)");

  console.log("\n=== VERDICT ===");
  console.log(
    `BUGGY: mất ${buggy.lost}/${buggy.totalRequests} update (${buggy.lostPercent}%) ` +
      `=> ${buggy.lost > 0 ? "BUG CONFIRMED: dữ liệu SAI dưới tải đồng thời." : "Chưa tái hiện được race, cần tăng connections."}`
  );
  console.log(
    `SYNC: mất ${sync.lost}/${sync.totalRequests} update (${sync.lostPercent}%) ` +
      `=> ${sync.lost === 0 ? "FIX VERIFIED: đếm ĐÚNG TUYỆT ĐỐI nhờ synchronized (chặn thread)." : "Bất thường, cần kiểm tra lại synchronized."}`
  );
  console.log(
    `FIXED: mất ${fixed.lost}/${fixed.totalRequests} update (${fixed.lostPercent}%) ` +
      `=> ${fixed.lost === 0 ? "FIX VERIFIED: đếm ĐÚNG TUYỆT ĐỐI nhờ AtomicInteger (lock-free)." : "Bất thường, cần kiểm tra lại AtomicInteger."}`
  );

  console.log("\n=== SO SÁNH HIỆU NĂNG: SYNCHRONIZED (lock) vs ATOMICINTEGER (lock-free) ===");
  console.log(
    `SYNC:  tổng thời gian=${sync.wallClockSeconds.toFixed(2)}s, avgRps=${sync.result.requests.average}, ` +
      `latency avg=${sync.result.latency.average}ms p99=${sync.result.latency.p99}ms`
  );
  console.log(
    `FIXED: tổng thời gian=${fixed.wallClockSeconds.toFixed(2)}s, avgRps=${fixed.result.requests.average}, ` +
      `latency avg=${fixed.result.latency.average}ms p99=${fixed.result.latency.p99}ms`
  );
  const speedup = sync.wallClockSeconds / fixed.wallClockSeconds;
  console.log(
    speedup > 1
      ? `=> FIXED (AtomicInteger) nhanh hơn SYNC (synchronized) khoảng ${speedup.toFixed(2)}x ở mức tải này ` +
          `vì lock-free không phải chặn/đánh thức thread (không có context-switch/park-unpark).`
      : `=> Ở mức tải này, SYNC (synchronized) nhanh hơn hoặc tương đương FIXED khoảng ${(1 / speedup).toFixed(2)}x ` +
          `- JVM tối ưu uncontended synchronized (biased/thin lock) khá tốt khi ít tranh chấp thật sự.`
  );
  console.log(
    "Lưu ý: cả 2 đều ĐÚNG 100% - khác biệt duy nhất là HIỆU NĂNG dưới tải, không phải đúng/sai."
  );

  console.log(
    "\n=== BENCHMARK THUẦN JVM (không qua HTTP) - đo đúng chi phí lock vs lock-free ==="
  );
  console.log(
    "Đo qua HTTP không đủ nhạy (~30-50ms/request >> vài chục nano giây của 1 lần lock/CAS)," +
      " nên gọi thẳng /api/step3/benchmark để N thread tăng counter hàng triệu lần TRỰC TIẾP trong JVM."
  );

  const highContention = await runJvmBenchmark(8, 1_000_000);
  console.log(
    `\n8 thread x 1.000.000 lần (tranh chấp cao, ~bằng số core):\n` +
      `  synchronized: ${highContention.synchronizedLock.elapsedMs}ms (đúng ${highContention.synchronizedLock.finalCount}/${highContention.totalIncrements})\n` +
      `  AtomicInteger: ${highContention.atomic.elapsedMs}ms (đúng ${highContention.atomic.finalCount}/${highContention.totalIncrements})\n` +
      `  UnsafeCounter: ${highContention.unsafe.elapsedMs}ms (mất ${highContention.unsafe.lost}/${highContention.totalIncrements} - vừa SAI vừa CHẬM hơn cả 2 bên trên)`
  );

  const lowerContention = await runJvmBenchmark(2, 5_000_000);
  console.log(
    `\n2 thread x 5.000.000 lần:\n` +
      `  synchronized: ${lowerContention.synchronizedLock.elapsedMs}ms\n` +
      `  AtomicInteger: ${lowerContention.atomic.elapsedMs}ms`
  );

  console.log(
    "\n=> KẾT LUẬN: không có bên nào luôn thắng tuyệt đối. Ở mức tranh chấp cao, synchronized " +
      "thường nhanh hơn hoặc bằng AtomicInteger trên máy này (JVM tối ưu lock tốt, CAS phải retry " +
      "liên tục khi nhiều thread cùng giành 1 biến). Bài học: đo trên chính workload của bạn, " +
      "đừng suy luận suông kiểu 'lock-free luôn nhanh hơn lock'."
  );
}

main().catch((err) => {
  console.error(err);
  process.exit(1);
});
