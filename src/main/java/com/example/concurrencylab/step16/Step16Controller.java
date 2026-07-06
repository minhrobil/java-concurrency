package com.example.concurrencylab.step16;

import com.example.concurrencylab.common.StepResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * STEP 16 - plan.md: "Gọi nhiều API song song và combine kết quả".
 *
 * >>> MỤC TIÊU HỌC & LOẠI MINH CHỨNG (xem đầy đủ trong ../plan.md) <<<
 * Loại: 🟡 + 🟢. CompletableFuture giúp song song hóa I/O độc lập và compose flow async dễ đọc hơn.
 * Bản tuần tự không sai, chỉ chậm hơn khi các API độc lập.
 * Học được gì: allOf/thenApply để combine, executor tường minh để tránh commonPool, và timeout APIs
 * như orTimeout/completeOnTimeout với caveat không tự kill task bên dưới.
 * Giúp ích gì: order detail, dashboard aggregate, hoặc mọi endpoint gọi nhiều downstream độc lập
 * đều cần compose async rõ ràng kèm timeout và error handling.
 *
 * BUGGY: gọi order/payment/shipment tuần tự.
 * FIXED: dùng CompletableFuture với executor tường minh, timeout và combine kết quả.
 *
 * @ConditionalOnProperty: controller này chỉ được Spring đăng ký khi lab.step16.enabled=true
 * (profile "step16"). Chạy profile khác thì endpoint Step 16 trả 404 để số liệu không bị nhiễu.
 */
@RestController
@RequestMapping("/api/step16")
@ConditionalOnProperty(prefix = "lab.step16", name = "enabled", havingValue = "true")
public class Step16Controller {

    @PostMapping("/buggy/order-detail")
    public StepResponse orderDetailBuggy() {
        long start = System.currentTimeMillis();
        // Ba call này độc lập dữ liệu nhưng vẫn bị gọi tuần tự, tổng latency cộng dồn.
        String order = call("order", 120);
        String payment = call("payment", 120);
        String shipment = call("shipment", 120);
        return StepResponse.of("step16", "buggy", start, Map.of(
                "detail", order + "+" + payment + "+" + shipment,
                "independentCalls", 3,
                "style", "tuần tự"
        ));
    }

    @PostMapping("/fixed/order-detail")
    public StepResponse orderDetailFixed() {
        long start = System.currentTimeMillis();
        // Fixed pool size=3 vì có đúng 3 downstream call độc lập cần chạy song song.
        // Luôn truyền executor tường minh để không vô tình dùng ForkJoinPool.commonPool().
        try (var executor = Executors.newFixedThreadPool(3)) {
            // Mỗi CompletableFuture là một pipeline async cho một downstream call.
            // Dùng khi cần compose/timeout/combine nhiều task, thay vì chỉ get() từng Future thủ công.
            CompletableFuture<String> order = CompletableFuture.supplyAsync(() -> call("order", 120), executor)
                    .orTimeout(500, TimeUnit.MILLISECONDS);
            CompletableFuture<String> payment = CompletableFuture.supplyAsync(() -> call("payment", 120), executor)
                    .completeOnTimeout("payment-fallback", 500, TimeUnit.MILLISECONDS);
            CompletableFuture<String> shipment = CompletableFuture.supplyAsync(() -> call("shipment", 120), executor)
                    .orTimeout(500, TimeUnit.MILLISECONDS);

            // allOf chỉ chờ hoàn tất; join từng future để lấy kết quả và build DTO cuối.
            String detail = CompletableFuture.allOf(order, payment, shipment)
                    .thenApply(v -> order.join() + "+" + payment.join() + "+" + shipment.join())
                    .whenComplete((result, error) -> {
                        // whenComplete chỉ dùng để log/metric, không đổi kết quả gốc.
                    })
                    .join();
            return StepResponse.of("step16", "fixed", start, Map.of(
                    "detail", detail,
                    "independentCalls", 3,
                    "timeoutMillis", 500,
                    "executor", "newFixedThreadPool(3)",
                    "timeoutCaveat", "CompletableFuture timeout complete future, không tự kill HTTP/DB call nếu client không timeout",
                    "style", "song song + timeout + executor tường minh"
            ));
        }
    }

    private static String call(String name, long millis) {
        // Giả lập downstream I/O blocking bằng sleep có kiểm tra interrupt ở helper.
        sleep(millis);
        return name;
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
