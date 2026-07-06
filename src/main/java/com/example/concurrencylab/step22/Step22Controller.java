package com.example.concurrencylab.step22;

import com.example.concurrencylab.common.StepResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * STEP 22 - plan.md: "Áp dụng vào Spring Boot production".
 *
 * >>> MỤC TIÊU HỌC & LOẠI MINH CHỨNG (xem đầy đủ trong ../plan.md) <<<
 * Loại: TỔNG HỢP. Step này gom @Async/pool sizing/MDC/transaction context thành các rủi ro vận hành
 * trong Spring Boot; đây không phải một concept đơn lẻ mà là nơi các step trước gặp framework thật.
 * Học được gì: ThreadLocal/MDC/transaction không tự đi qua thread khác; CompletableFuture không
 * truyền context nếu dùng commonPool; custom executor cần pool size, queue, thread name rõ ràng.
 * Giúp ích gì: production Spring Boot cần debug được request async, tránh mất traceId, tránh pool
 * unbounded và hiểu transaction chạy theo thread nào.
 *
 * BUGGY: dùng async mặc định/không truyền context, dễ mất traceId và khó quan sát pool.
 * FIXED: dùng custom executor có queue, thread name và truyền context tường minh.
 *
 * @ConditionalOnProperty: controller này chỉ được Spring đăng ký khi lab.step22.enabled=true
 * (profile "step22"). Chạy profile khác thì endpoint Step 22 trả 404 để số liệu không bị nhiễu.
 */
@RestController
@RequestMapping("/api/step22")
@ConditionalOnProperty(prefix = "lab.step22", name = "enabled", havingValue = "true")
public class Step22Controller {

    // ThreadLocal giả lập MDC/trace context nằm trên request thread.
    // Nó không tự nhảy sang thread của commonPool/@Async; phải capture/propagate tường minh hoặc dùng TaskDecorator.
    private static final ThreadLocal<String> TRACE_ID = new ThreadLocal<>();

    @PostMapping("/buggy/send-email")
    public StepResponse sendEmailBuggy() {
        long start = System.currentTimeMillis();
        // Giả lập MDC/traceId lưu trong ThreadLocal của request thread.
        TRACE_ID.set(UUID.randomUUID().toString());
        try {
            // BUGGY: không truyền executor -> dùng commonPool; ThreadLocal của request thread không tự sang thread khác.
            CompletableFuture<String> future = CompletableFuture.supplyAsync(() ->
                    "traceInAsync=" + TRACE_ID.get()
            );
            return StepResponse.of("step22", "buggy", start, Map.of(
                    "result", future.join(),
                    "executor", "ForkJoinPool.commonPool",
                    "contextPropagated", false,
                    "risk", "ThreadLocal/MDC không tự đi qua CompletableFuture commonPool"
            ));
        } finally {
            TRACE_ID.remove();
        }
    }

    @PostMapping("/fixed/send-email")
    public StepResponse sendEmailFixed() {
        long start = System.currentTimeMillis();
        // ThreadPoolTaskExecutor là executor kiểu Spring: đặt được core/max/queue/thread name và tích hợp lifecycle.
        // Demo tạo ngay trong request để thấy config; production nên khai báo @Bean tái sử dụng.
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(20);
        executor.setThreadNamePrefix("order-async-");
        executor.initialize();

        // FIXED: capture context ở request thread rồi truyền tường minh vào async task.
        String traceId = UUID.randomUUID().toString();
        try {
            CompletableFuture<String> future = CompletableFuture.supplyAsync(() ->
                    "traceInAsync=" + traceId + ", thread=" + Thread.currentThread().getName(),
                    executor
            );
            return StepResponse.of("step22", "fixed", start, Map.of(
                    "result", future.join(),
                    "corePoolSize", executor.getCorePoolSize(),
                    "maxPoolSize", executor.getMaxPoolSize(),
                    "queueCapacity", 20,
                    "executor", "ThreadPoolTaskExecutor(order-async-*)",
                    "contextPropagated", true,
                    "productionNote", "Trong app thật nên dùng @Bean executor + TaskDecorator/MDC propagation",
                    "lesson", "Custom executor + truyền context tường minh giúp production dễ debug hơn"
            ));
        } finally {
            executor.shutdown();
        }
    }
}
