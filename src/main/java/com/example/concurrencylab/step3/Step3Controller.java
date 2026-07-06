package com.example.concurrencylab.step3;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * STEP 3 - plan.md: "Nhiều thread sửa chung dữ liệu làm kết quả sai".
 *
 * >>> MỤC TIÊU HỌC & LOẠI MINH CHỨNG (xem đầy đủ trong ../plan.md) <<<
 * Loại: 🔴 BUG THẬT (correctness bug) - ví dụ RÕ RÀNG NHẤT về "đúng/sai" trong toàn bộ lộ
 * trình. Không có trade-off ở đây: nếu cần đếm đúng dưới nhiều thread, code không đồng bộ ĐƠN
 * GIẢN LÀ SAI, không phải "chấp nhận được tùy tình huống".
 * Học được gì: phân biệt "code chạy không exception" với "code cho kết quả ĐÚNG" - đây là 2
 * khái niệm khác nhau. Bug này không ném lỗi gì cả, chỉ âm thầm cho ra số liệu sai hơn.
 * Giúp ích gì: mọi bộ đếm/số dư/tồn kho dùng chung giữa nhiều thread (đếm tồn kho, số dư tài
 * khoản) đều cần cơ chế đồng bộ đúng - nếu không, hệ thống có thể bán vượt tồn kho hoặc trừ
 * tiền sai mà KHÔNG có log lỗi nào để phát hiện, rất khó debug về sau.
 *
 * BUGGY:  /buggy/increment gọi UnsafeCounter.increment() (count++ thường).
 *         Khi gọi tuần tự (1 request tại 1 thời điểm) kết quả luôn đúng.
 *         Nhưng khi giả lập N request đồng thời, count++ không atomic
 *         (đọc - cộng - ghi 3 bước riêng biệt) nên nhiều request tranh nhau
 *         đọc cùng giá trị cũ -> final count < số request thực sự đã gọi.
 *         Đây chính là race condition kinh điển.
 *
 * SYNC:   /sync/increment gọi SynchronizedCounter.increment() dùng từ khóa
 *         `synchronized` (monitor lock/mutex). Kết quả luôn ĐÚNG như FIXED, nhưng
 *         cơ chế đảm bảo là CHẶN THREAD (mutual exclusion) - thread khác phải xếp
 *         hàng chờ thay vì được chạy song song. Dùng để so sánh throughput/latency
 *         trực tiếp với FIXED (AtomicInteger) - cả 2 đều đúng, khác nhau ở CÁCH đúng.
 *
 * FIXED:  /fixed/increment gọi SafeCounter.increment() dùng AtomicInteger
 *         (CAS - compare-and-swap, LOCK-FREE, không chặn thread). Dù bắn bao nhiêu
 *         request đồng thời, final count luôn khớp chính xác với số lần gọi.
 *
 * Dùng /reset trước mỗi lần chạy simulator để counter về 0, và /count sau khi
 * chạy xong để so sánh với tổng số request mà simulator đã gửi.
 *
 * @ConditionalOnProperty: controller này CHỈ được Spring đăng ký khi lab.step3.enabled=true
 * (bật qua profile "step3" - xem application-step3.yml). Khi chạy app với profile khác,
 * class này hoàn toàn không tồn tại trong context.
 */
@RestController
@RequestMapping("/api/step3")
@ConditionalOnProperty(prefix = "lab.step3", name = "enabled", havingValue = "true")
public class Step3Controller {

    // Mỗi bản counter độc lập với nhau để buggy/sync/fixed không ảnh hưởng lẫn nhau khi test song song.
    // Đây không phải 3 cách cùng bảo vệ một biến; mỗi endpoint đang dùng một object riêng để so sánh công bằng.
    private final UnsafeCounter unsafeCounter = new UnsafeCounter();
    private final SynchronizedCounter synchronizedCounter = new SynchronizedCounter();
    private final SafeCounter safeCounter = new SafeCounter();

    // Tăng counter buggy lên 1 (KHÔNG an toàn dưới tải đồng thời - xem UnsafeCounter)
    @PostMapping("/buggy/increment")
    public Map<String, Object> incrementBuggy() {
        unsafeCounter.increment();
        return Map.of("count", unsafeCounter.getCount());
    }

    // Đưa counter buggy về 0, gọi trước khi simulator bắt đầu 1 lượt đo mới
    @PostMapping("/buggy/reset")
    public Map<String, Object> resetBuggy() {
        unsafeCounter.reset();
        return Map.of("count", unsafeCounter.getCount());
    }

    // Đọc giá trị hiện tại của counter buggy, dùng để so sánh với số request đã gửi
    @GetMapping("/buggy/count")
    public Map<String, Object> countBuggy() {
        return Map.of("count", unsafeCounter.getCount());
    }

    // Tăng counter sync lên 1 (LUÔN an toàn nhờ synchronized - xem SynchronizedCounter)
    @PostMapping("/sync/increment")
    public Map<String, Object> incrementSync() {
        synchronizedCounter.increment();
        return Map.of("count", synchronizedCounter.getCount());
    }

    // Đưa counter sync về 0, gọi trước khi simulator bắt đầu 1 lượt đo mới
    @PostMapping("/sync/reset")
    public Map<String, Object> resetSync() {
        synchronizedCounter.reset();
        return Map.of("count", synchronizedCounter.getCount());
    }

    // Đọc giá trị hiện tại của counter sync, dùng để so sánh với số request đã gửi
    @GetMapping("/sync/count")
    public Map<String, Object> countSync() {
        return Map.of("count", synchronizedCounter.getCount());
    }

    // Tăng counter fixed lên 1 (LUÔN an toàn nhờ AtomicInteger - xem SafeCounter)
    @PostMapping("/fixed/increment")
    public Map<String, Object> incrementFixed() {
        safeCounter.increment();
        return Map.of("count", safeCounter.getCount());
    }

    // Đưa counter fixed về 0, gọi trước khi simulator bắt đầu 1 lượt đo mới
    @PostMapping("/fixed/reset")
    public Map<String, Object> resetFixed() {
        safeCounter.reset();
        return Map.of("count", safeCounter.getCount());
    }

    // Đọc giá trị hiện tại của counter fixed, dùng để so sánh với số request đã gửi
    @GetMapping("/fixed/count")
    public Map<String, Object> countFixed() {
        return Map.of("count", safeCounter.getCount());
    }

    // Benchmark THUẦN TRONG JVM (không qua HTTP) để so sánh chi phí thật của synchronized
    // (lock, chặn thread) vs AtomicInteger (CAS, lock-free) dưới tranh chấp cao - xem
    // BenchmarkRunner để hiểu vì sao cần đo kiểu này thay vì dùng số liệu từ autocannon.
    @GetMapping("/benchmark")
    public Map<String, Object> benchmark(
            @RequestParam(defaultValue = "8") int threads,
            @RequestParam(defaultValue = "1000000") int iterationsPerThread) throws InterruptedException {
        BenchmarkRunner.Result unsafe = BenchmarkRunner.runUnsafe(threads, iterationsPerThread);
        BenchmarkRunner.Result sync = BenchmarkRunner.runSynchronized(threads, iterationsPerThread);
        BenchmarkRunner.Result atomic = BenchmarkRunner.runAtomic(threads, iterationsPerThread);

        return Map.of(
                "threads", threads,
                "iterationsPerThread", iterationsPerThread,
                "totalIncrements", (long) threads * iterationsPerThread,
                "unsafe", Map.of("elapsedMs", unsafe.elapsedMillis(), "finalCount", unsafe.finalCount(), "lost", unsafe.lost()),
                "synchronizedLock", Map.of("elapsedMs", sync.elapsedMillis(), "finalCount", sync.finalCount(), "lost", sync.lost()),
                "atomic", Map.of("elapsedMs", atomic.elapsedMillis(), "finalCount", atomic.finalCount(), "lost", atomic.lost())
        );
    }
}
