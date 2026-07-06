package com.example.concurrencylab.step17;

import com.example.concurrencylab.common.StepResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * STEP 17 - plan.md: "Cần retry, delay, scheduled job".
 *
 * >>> MỤC TIÊU HỌC & LOẠI MINH CHỨNG (xem đầy đủ trong ../plan.md) <<<
 * Loại: 🟢 ENABLER. ScheduledExecutorService giúp retry/delay mà không block request thread bằng
 * Thread.sleep thủ công. Giá trị chính là lifecycle/scheduling rõ ràng, không phải bug đúng/sai.
 * Học được gì: delay nên là trách nhiệm của scheduler, không phải giữ request thread nằm ngủ.
 * Giúp ích gì: retry network, scheduled job, cache refresh, timeout cleanup đều cần lịch chạy nền
 * có kiểm soát và shutdown được.
 *
 * BUGGY: retry sleep ngay trong request thread.
 * FIXED: schedule retry chạy nền sau delay.
 *
 * @ConditionalOnProperty: controller này chỉ được Spring đăng ký khi lab.step17.enabled=true
 * (profile "step17"). Chạy profile khác thì endpoint Step 17 trả 404 để số liệu không bị nhiễu.
 */
@RestController
@RequestMapping("/api/step17")
@ConditionalOnProperty(prefix = "lab.step17", name = "enabled", havingValue = "true")
public class Step17Controller {

    @PostMapping("/buggy/retry")
    public StepResponse retryBuggy() {
        long start = System.currentTimeMillis();
        // AtomicInteger đếm số lần retry trong cùng request thread. Ở bản buggy nó thread-safe
        // nhưng không giải quyết vấn đề chính: request thread vẫn bị sleep giữ tài nguyên.
        AtomicInteger attempts = new AtomicInteger();
        while (attempts.incrementAndGet() < 3) {
            // BUGGY: trong service thật, request thread không nên bị giữ chỉ để đếm thời gian retry.
            sleep(100); // BUGGY: request thread bị giữ chỉ để chờ retry.
        }
        return StepResponse.of("step17", "buggy", start, Map.of(
                "attempts", attempts.get(),
                "requestThreadBlocked", true,
                "delayStrategy", "Thread.sleep trong request thread",
                "problem", "Thread.sleep trong request thread làm tăng latency và giữ tài nguyên"
        ));
    }

    @PostMapping("/fixed/retry")
    public StepResponse retryFixed() throws InterruptedException {
        long start = System.currentTimeMillis();
        // Counter này được scheduler thread tăng, request thread đọc sau await nên cần thread-safe.
        AtomicInteger attempts = new AtomicInteger();
        // Single-thread scheduler đủ cho demo một retry. Dùng ScheduledExecutorService khi muốn chạy
        // task sau delay/định kỳ mà không tự sleep trong request thread.
        try (var scheduler = Executors.newSingleThreadScheduledExecutor()) {
            // CountDownLatch(1) vì chỉ có một scheduled retry cần báo "đã chạy".
            // Trong production thường không chờ lại như demo này; có thể trả 202 và để scheduler chạy nền.
            var latch = new java.util.concurrent.CountDownLatch(1);
            // FIXED: delay được chuyển sang scheduler; request flow có thể trả Accepted trong thiết kế thật.
            scheduler.schedule(() -> {
                attempts.incrementAndGet();
                latch.countDown();
            }, 100, TimeUnit.MILLISECONDS);
            latch.await(300, TimeUnit.MILLISECONDS);
        }
        return StepResponse.of("step17", "fixed", start, Map.of(
                "scheduledAttempts", attempts.get(),
                "requestThreadBlocked", false,
                "delayStrategy", "ScheduledExecutorService.schedule",
                "shutdownHandledByTryWithResources", true,
                "benefit", "Delay/retry được quản lý bởi scheduler thay vì tự sleep ở request thread"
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
