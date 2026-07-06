package com.example.concurrencylab.step14;

import com.example.concurrencylab.common.StepResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.UUID;

/**
 * STEP 14 - plan.md: "Mỗi thread cần dữ liệu riêng, không dùng chung".
 *
 * >>> MỤC TIÊU HỌC & LOẠI MINH CHỨNG (xem đầy đủ trong ../plan.md) <<<
 * Loại: 🟢 + 🔴. ThreadLocal giúp code không phải truyền traceId qua mọi method; nếu thay bằng
 * static mutable field thì có bug rò context thật giữa request.
 * Học được gì: context gắn với thread hiện tại, không phải biến global; phải remove() khi dùng
 * thread pool vì thread được tái sử dụng cho request sau.
 * Giúp ích gì: MDC/log traceId, SecurityContext và transaction context trong Spring đều liên quan
 * trực tiếp tới ThreadLocal; hiểu phần này giúp debug mất traceId khi @Async/CompletableFuture.
 *
 * BUGGY: static field dùng chung cho mọi request.
 * FIXED: ThreadLocal giữ context riêng theo thread và remove ở finally.
 *
 * @ConditionalOnProperty: controller này chỉ được Spring đăng ký khi lab.step14.enabled=true
 * (profile "step14"). Chạy profile khác thì endpoint Step 14 trả 404 để số liệu không bị nhiễu.
 */
@RestController
@RequestMapping("/api/step14")
@ConditionalOnProperty(prefix = "lab.step14", name = "enabled", havingValue = "true")
public class Step14Controller {

    // staticTraceId là biến global của class: mọi request/thread cùng đọc ghi một chỗ.
    // Giữ lại để minh họa bug rò context; không dùng cho request-scoped data trong production.
    private static String staticTraceId;
    // ThreadLocal tạo một "ô dữ liệu riêng" cho mỗi thread. Dùng cho MDC/trace/security context
    // khi code sâu bên dưới cần đọc context mà không muốn truyền tham số qua mọi method.
    // Phải remove() khi xong vì Tomcat/pool thread được tái sử dụng cho request khác.
    private static final ThreadLocal<String> TRACE_ID = new ThreadLocal<>();

    @PostMapping("/buggy/trace")
    public StepResponse traceBuggy() {
        long start = System.currentTimeMillis();
        // BUGGY: static field là global state, request khác có thể ghi đè bất kỳ lúc nào.
        staticTraceId = UUID.randomUUID().toString();
        String serviceLayerTrace = readStaticTrace();
        return StepResponse.of("step14", "buggy", start, Map.of(
                "traceId", serviceLayerTrace,
                "scope", "global static field",
                "safeAcrossConcurrentRequests", false,
                "risk", "static field bị request khác ghi đè khi chạy đồng thời"
        ));
    }

    @PostMapping("/fixed/trace")
    public StepResponse traceFixed() {
        long start = System.currentTimeMillis();
        // ThreadLocal giúp service layer đọc traceId mà không phải truyền tham số qua mọi method.
        TRACE_ID.set(UUID.randomUUID().toString());
        try {
            String serviceLayerTrace = readThreadLocalTrace();
            return StepResponse.of("step14", "fixed", start, Map.of(
                    "traceId", serviceLayerTrace,
                    "scope", "current thread",
                    "safeAcrossConcurrentRequests", true,
                    "asyncPropagation", "không tự propagate sang executor/@Async",
                    "cleanup", "remove trong finally để tránh leak qua thread pool"
            ));
        } finally {
            // Bắt buộc cleanup vì Tomcat worker thread sẽ được tái sử dụng cho request khác.
            TRACE_ID.remove();
        }
    }

    private static String readStaticTrace() {
        return staticTraceId;
    }

    private static String readThreadLocalTrace() {
        return TRACE_ID.get();
    }
}
