package com.example.concurrencylab.step19;

import com.example.concurrencylab.common.StepResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * STEP 19 - plan.md: "Task bị treo, app không shutdown được".
 *
 * >>> MỤC TIÊU HỌC & LOẠI MINH CHỨNG (xem đầy đủ trong ../plan.md) <<<
 * Loại: 🔴 BUG THẬT. Task không có timeout/cancel/shutdown đúng có thể giữ thread mãi, làm request
 * treo hoặc app shutdown/redeploy không dứt khoát.
 * Học được gì: interrupt là cơ chế hợp tác, future.get(timeout) chỉ giới hạn caller, cancel(true)
 * chỉ gửi tín hiệu interrupt, và shutdown cần trình tự shutdown -> awaitTermination -> shutdownNow.
 * Giúp ích gì: mọi external call/batch job cần timeout ở cả caller và downstream client; nếu không
 * production dễ gặp pod terminating lâu hoặc thread pool cạn dần.
 *
 * BUGGY: chờ Future không timeout.
 * FIXED: dùng get(timeout), cancel(true), kiểm tra interrupt và shutdown sequence.
 *
 * @ConditionalOnProperty: controller này chỉ được Spring đăng ký khi lab.step19.enabled=true
 * (profile "step19"). Chạy profile khác thì endpoint Step 19 trả 404 để số liệu không bị nhiễu.
 */
@RestController
@RequestMapping("/api/step19")
@ConditionalOnProperty(prefix = "lab.step19", name = "enabled", havingValue = "true")
public class Step19Controller {

    @PostMapping("/buggy/call-slow-api")
    public StepResponse callSlowApiBuggy() {
        long start = System.currentTimeMillis();
        try (var executor = Executors.newSingleThreadExecutor()) {
            // Future<String> đại diện cho kết quả external call sẽ có sau này.
            // Nếu gọi get() không timeout, caller có thể kẹt mãi khi downstream treo.
            Future<String> future = executor.submit(() -> {
                // Giả lập external API chậm nhưng cuối cùng vẫn trả kết quả.
                sleep(300);
                return "slow-result";
            });
            String result = future.get(); // BUGGY: nếu API treo thật thì caller chờ vô hạn.
            return StepResponse.of("step19", "buggy", start, Map.of(
                    "result", result,
                    "callerTimeoutMillis", "none",
                    "cancelOnTimeout", false,
                    "risk", "future.get() không timeout có thể làm request chờ mãi"
            ));
        } catch (Exception e) {
            return StepResponse.of("step19", "buggy", start, Map.of("error", e.getClass().getSimpleName()));
        }
    }

    @PostMapping("/fixed/call-slow-api")
    public StepResponse callSlowApiFixed() throws InterruptedException {
        long start = System.currentTimeMillis();
        // Executor không dùng try-with-resources ở đây để demo shutdown sequence thủ công:
        // shutdown -> awaitTermination -> shutdownNow.
        var executor = Executors.newSingleThreadExecutor();
        // Future dùng để áp timeout/cancel lên task. cancel(true) chỉ gửi interrupt, task phải hợp tác.
        Future<String> future = executor.submit(() -> {
            while (!Thread.currentThread().isInterrupted()) {
                // Task hợp tác: định kỳ kiểm tra interrupt qua sleep helper.
                sleep(50);
            }
            return "cancelled-cleanly";
        });
        boolean cancelled = false;
        try {
            // Caller không chờ vô hạn; quá deadline thì chuyển sang cancel.
            future.get(120, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            cancelled = future.cancel(true);
        } catch (Exception ignored) {
            // Demo chỉ quan tâm timeout/cancel, không lan exception ra response.
        } finally {
            executor.shutdown();
            if (!executor.awaitTermination(300, TimeUnit.MILLISECONDS)) {
                executor.shutdownNow();
            }
        }
        return StepResponse.of("step19", "fixed", start, Map.of(
                "cancelRequested", cancelled,
                "executorTerminated", executor.isTerminated(),
                "callerTimeoutMillis", 120,
                "awaitTerminationMillis", 300,
                "interruptIsCooperative", true,
                "lesson", "Timeout ở caller phải đi cùng task tôn trọng interrupt"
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
