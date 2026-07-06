package com.example.concurrencylab.step21;

import com.example.concurrencylab.common.StepResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletionService;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * STEP 21 - plan.md: "Nhiều virtual thread con cần quản lý vòng đời cùng nhau".
 *
 * >>> MỤC TIÊU HỌC & LOẠI MINH CHỨNG (xem đầy đủ trong ../plan.md) <<<
 * Loại: 🟢 CHẤT LƯỢNG CODE. Project compile Java 21 không bật preview, nên controller này minh họa
 * semantic "fail one, cancel rest" bằng ExecutorCompletionService; context.md chứa API
 * StructuredTaskScope thật và caveat version.
 * Học được gì: nhiều Future rời rạc không có lifecycle cha-con; khi một subtask fail, nếu không
 * có policy hủy nhóm, task còn lại có thể tiếp tục chạy dù kết quả tổng đã vô nghĩa.
 * Giúp ích gì: order detail/API aggregation trên virtual thread cần cleanup/cancel theo nhóm để
 * tránh task mồ côi và resource leak khi downstream lỗi sớm.
 *
 * BUGGY: nhiều Future rời rạc, một task lỗi nhưng task khác vẫn chạy.
 * FIXED: theo dõi nhóm task và cancel phần còn lại khi một task fail.
 *
 * @ConditionalOnProperty: controller này chỉ được Spring đăng ký khi lab.step21.enabled=true
 * (profile "step21"). Chạy profile khác thì endpoint Step 21 trả 404 để số liệu không bị nhiễu.
 */
@RestController
@RequestMapping("/api/step21")
@ConditionalOnProperty(prefix = "lab.step21", name = "enabled", havingValue = "true")
public class Step21Controller {

    @PostMapping("/buggy/fetch-detail")
    public StepResponse fetchDetailBuggy() throws Exception {
        long start = System.currentTimeMillis();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            // Ba future rời rạc: không có scope/policy chung buộc chúng cùng sống cùng chết.
            // Đây là điều cần tránh khi các task là con của cùng một request tổng.
            Future<String> order = executor.submit(() -> call("order", 80, false));
            Future<String> payment = executor.submit(() -> call("payment", 40, true));
            Future<String> shipment = executor.submit(() -> call("shipment", 250, false));
            boolean paymentFailed = false;
            try {
                payment.get();
            } catch (Exception e) {
                paymentFailed = true;
            }
            return StepResponse.of("step21", "buggy", start, Map.of(
                    "paymentFailed", paymentFailed,
                    "orderDone", order.isDone(),
                    "shipmentStillRunning", !shipment.isDone(),
                    "lifecycleModel", "unstructured futures",
                    "risk", "Future rời rạc không tự hủy task còn lại khi một task lỗi"
            ));
        }
    }

    @PostMapping("/fixed/fetch-detail")
    public StepResponse fetchDetailFixed() throws Exception {
        long start = System.currentTimeMillis();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            // CompletionService gom kết quả hoàn tất vào một queue nội bộ theo thứ tự xong trước.
            // Dùng khi muốn phản ứng ngay với task đầu tiên fail/xong, thay vì get tuần tự từng future.
            CompletionService<String> completion = new ExecutorCompletionService<>(executor);
            // Vẫn giữ List<Future> để khi một task fail thì cancel được toàn bộ nhóm còn lại.
            List<Future<String>> futures = new ArrayList<>();
            futures.add(completion.submit(() -> call("order", 80, false)));
            futures.add(completion.submit(() -> call("payment", 40, true)));
            futures.add(completion.submit(() -> call("shipment", 250, false)));

            boolean failed = false;
            for (int i = 0; i < futures.size(); i++) {
                try {
                    completion.take().get();
                } catch (Exception e) {
                    failed = true;
                    // Mô phỏng ShutdownOnFailure: một task fail thì gửi cancel tới cả nhóm.
                    futures.forEach(f -> f.cancel(true)); // FIXED: mô phỏng policy ShutdownOnFailure.
                    break;
                }
            }
            long cancelled = futures.stream().filter(Future::isCancelled).count();
            return StepResponse.of("step21", "fixed", start, Map.of(
                    "failed", failed,
                    "cancelledTasks", cancelled,
                    "lifecycleModel", "fail-one-cancel-rest",
                    "previewApiAvoided", "StructuredTaskScope không dùng trực tiếp vì project Java 21 không bật preview",
                    "note", "Demo không dùng StructuredTaskScope preview; xem context.md để biết API thật"
            ));
        }
    }

    private static String call(String name, long millis, boolean fail) throws Exception {
        // Sleep giả lập downstream call; nếu task bị cancel(true), InterruptedException sẽ thoát ra.
        Thread.sleep(millis);
        if (fail) {
            throw new IllegalStateException(name + " failed");
        }
        return name;
    }
}
