package com.example.concurrencylab.step15;

import com.example.concurrencylab.common.StepResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * STEP 15 - plan.md: "Nhiều task cần chờ nhau".
 *
 * >>> MỤC TIÊU HỌC & LOẠI MINH CHỨNG (xem đầy đủ trong ../plan.md) <<<
 * Loại: 🟢 CHẤT LƯỢNG CODE. Latch/Semaphore/Barrier thay thế việc tự viết wait/notify thủ công
 * cho workflow nhiều thread; giá trị chính là code rõ mục đích và ít lỗi coordination hơn.
 * Học được gì: CountDownLatch chờ hoàn tất, Semaphore giới hạn song song, CyclicBarrier bắt nhiều
 * worker cùng đi qua một mốc.
 * Giúp ích gì: batch job, worker pool, migration task, hoặc test đồng thời đều cần primitive đúng
 * mục đích thay vì tự quản lý biến đếm/flag rải rác.
 *
 * BUGGY: tự quản lý trạng thái chờ bằng biến đếm rất dễ sai.
 * FIXED: dùng CountDownLatch, Semaphore, CyclicBarrier đúng mục đích.
 *
 * @ConditionalOnProperty: controller này chỉ được Spring đăng ký khi lab.step15.enabled=true
 * (profile "step15"). Chạy profile khác thì endpoint Step 15 trả 404 để số liệu không bị nhiễu.
 */
@RestController
@RequestMapping("/api/step15")
@ConditionalOnProperty(prefix = "lab.step15", name = "enabled", havingValue = "true")
public class Step15Controller {

    @PostMapping("/buggy/coordinate")
    public StepResponse coordinateBuggy() throws InterruptedException {
        long start = System.currentTimeMillis();
        // AtomicInteger ở bản buggy chỉ là counter thread-safe để đếm worker xong.
        // Nó không tự giúp request thread biết khi nào nên chờ/dừng; vì vậy vẫn phải join thủ công.
        AtomicInteger completed = new AtomicInteger();
        // Mảng Thread giữ reference để caller có thể join từng worker. Đây là coordination thủ công,
        // hợp demo nhỏ nhưng dài và dễ sót khi số worker thay đổi.
        Thread[] workers = new Thread[4];
        for (int i = 0; i < workers.length; i++) {
            workers[i] = new Thread(() -> {
                sleep(40);
                // Baseline: tự tăng biến đếm, caller phải tự join từng thread.
                completed.incrementAndGet();
            }, "step15-buggy-worker-" + i);
            workers[i].start();
        }
        for (Thread worker : workers) {
            worker.join();
        }
        return StepResponse.of("step15", "buggy", start, Map.of(
                "completed", completed.get(),
                "coordinationStyle", "manual join + counter",
                "problem", "Tự quản lý biến đếm thay cho primitive chuyên dụng dễ dài và dễ sai"
        ));
    }

    @PostMapping("/fixed/coordinate")
    public StepResponse coordinateFixed() throws Exception {
        long start = System.currentTimeMillis();
        // CountDownLatch(4) vì có đúng 4 worker; request thread await cho tới khi cả 4 countDown.
        // Dùng latch khi cần chờ một nhóm task kết thúc một lần.
        CountDownLatch done = new CountDownLatch(4);
        // Semaphore(2) là "2 giấy phép": tối đa 2 worker được vào critical section cùng lúc.
        // Dùng khi cần giới hạn concurrency tới DB/API/file/resource đắt tiền.
        Semaphore maxTwoAtOnce = new Semaphore(2);
        // CyclicBarrier(4) ép 4 worker cùng chạm mốc rồi mới đi tiếp.
        // Dùng khi nhiều worker cần bắt đầu phase tiếp theo cùng lúc; barrier có thể tái sử dụng theo chu kỳ.
        CyclicBarrier startTogether = new CyclicBarrier(4);
        // Hai counter này đo concurrency thật để chứng minh Semaphore không cho quá 2 worker cùng vào.
        AtomicInteger maxConcurrent = new AtomicInteger();
        AtomicInteger current = new AtomicInteger();

        for (int i = 0; i < 4; i++) {
            new Thread(() -> {
                try {
                    startTogether.await();
                    maxTwoAtOnce.acquire();
                    int now = current.incrementAndGet();
                    // Lưu peak concurrency để simulator kiểm chứng Semaphore giới hạn đúng.
                    maxConcurrent.accumulateAndGet(now, Math::max);
                    sleep(50);
                    current.decrementAndGet();
                    maxTwoAtOnce.release();
                } catch (Exception e) {
                    Thread.currentThread().interrupt();
                } finally {
                    done.countDown();
                }
            }, "step15-fixed-worker-" + i).start();
        }
        done.await();
        return StepResponse.of("step15", "fixed", start, Map.of(
                "completed", 4,
                "maxConcurrent", maxConcurrent.get(),
                "coordinationStyle", "CyclicBarrier + Semaphore + CountDownLatch",
                "lesson", "Barrier cùng xuất phát, Semaphore giới hạn song song, Latch chờ hoàn tất"
        ));
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
