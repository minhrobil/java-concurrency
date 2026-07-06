package com.example.concurrencylab.step9;

import com.example.concurrencylab.common.StepResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * STEP 9 - plan.md: "Executor cấu hình sai gây OOM production".
 *
 * >>> MỤC TIÊU HỌC & LOẠI MINH CHỨNG (xem đầy đủ trong ../plan.md) <<<
 * Loại: 🔴 BUG THẬT. Executor giới hạn thread nhưng queue không giới hạn vẫn có thể làm memory tăng
 * tới OOM khi producer submit nhanh hơn consumer xử lý.
 * Học được gì: pool size và queue capacity là hai giới hạn khác nhau; factory method tiện lợi như
 * newFixedThreadPool che giấu LinkedBlockingQueue unbounded nên không đủ an toàn cho production.
 * Giúp ích gì: biết cấu hình ThreadPoolExecutor tường minh, đặt tên thread, đo queue size và đếm
 * rejection để hệ thống degrade có kiểm soát thay vì nhận task vô hạn.
 *
 * BUGGY: newFixedThreadPool dùng queue không giới hạn, backlog tăng âm thầm.
 * FIXED: ThreadPoolExecutor có bounded queue, ThreadFactory đặt tên, rejection metric.
 *
 * @ConditionalOnProperty: controller này chỉ được Spring đăng ký khi lab.step9.enabled=true
 * (profile "step9"). Chạy profile khác thì endpoint Step 9 trả 404 để số liệu không bị nhiễu.
 */
@RestController
@RequestMapping("/api/step9")
@ConditionalOnProperty(prefix = "lab.step9", name = "enabled", havingValue = "true")
public class Step9Controller {

    @PostMapping("/buggy/submit-burst")
    public StepResponse submitBurstBuggy() {
        long start = System.currentTimeMillis();
        // newFixedThreadPool giới hạn số thread = 2 nhưng dùng LinkedBlockingQueue không capacity.
        var executor = (ThreadPoolExecutor) Executors.newFixedThreadPool(2);
        submitSleepTasks(executor, 120);
        // Queue còn lại sau burst là bằng chứng backlog được nhận vô hạn thay vì backpressure.
        int queued = executor.getQueue().size();
        executor.shutdownNow();
        return StepResponse.of("step9", "buggy", start, Map.of(
                "queueType", executor.getQueue().getClass().getSimpleName(),
                "queueCapacity", "unbounded",
                "queuedAfterBurst", queued,
                "activeCount", executor.getActiveCount(),
                "poolSize", executor.getPoolSize(),
                "risk", "Backlog có thể tăng tới OOM nếu producer nhanh hơn consumer"
        ));
    }

    @PostMapping("/fixed/submit-burst")
    public StepResponse submitBurstFixed() {
        long start = System.currentTimeMillis();
        // AtomicInteger vì rejection handler và thread factory có thể được gọi từ nhiều thread.
        // Dùng nó cho metric/counter đơn giản cần tăng atomically mà không khóa cả executor.
        AtomicInteger rejected = new AtomicInteger();
        AtomicInteger threadNo = new AtomicInteger();
        // Cấu hình tường minh: core/max thread, queue có capacity, thread name và rejection handler.
        ThreadPoolExecutor executor = new ThreadPoolExecutor(
                2,
                4,
                30,
                TimeUnit.SECONDS,
                // ArrayBlockingQueue<>(20) là queue bounded: nhận tối đa 20 task chờ.
                // Dùng queue bounded khi muốn có backpressure/rejection thay vì backlog tăng tới OOM.
                new ArrayBlockingQueue<>(20),
                // ThreadFactory đặt tên thread để log/metric/thread dump nhìn ra pool nào đang chạy.
                task -> new Thread(task, "step9-payment-worker-" + threadNo.incrementAndGet()),
                (task, exec) -> {
                    // Đếm mọi lần hệ thống quá tải trước khi áp dụng CallerRunsPolicy.
                    rejected.incrementAndGet();
                    new ThreadPoolExecutor.CallerRunsPolicy().rejectedExecution(task, exec);
                }
        );
        submitSleepTasks(executor, 120);
        int queued = executor.getQueue().size();
        int active = executor.getActiveCount();
        long completed = executor.getCompletedTaskCount();
        executor.shutdownNow();
        return StepResponse.of("step9", "fixed", start, Map.of(
                "queueType", executor.getQueue().getClass().getSimpleName(),
                "queueCapacity", 20,
                "queuedAfterBurst", queued,
                "activeCount", active,
                "completedTaskCount", completed,
                "rejectedOrCallerRuns", rejected.get(),
                "evidence", "queue bị chặn ở capacity 20; phần vượt quá kích hoạt rejection/backpressure"
        ));
    }

    private static void submitSleepTasks(ThreadPoolExecutor executor, int total) {
        List<byte[]> payloads = new ArrayList<>();
        for (int i = 0; i < total; i++) {
            // Payload nhỏ tượng trưng cho object request/order bị queue giữ reference trong memory.
            payloads.add(new byte[1024]);
            executor.submit(() -> {
                // Task ngủ để consumer xử lý chậm hơn producer submit, làm backlog lộ rõ.
                sleep(200);
                return payloads.size();
            });
        }
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
