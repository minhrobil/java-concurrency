package com.example.concurrencylab.step20;

import com.example.concurrencylab.common.StepResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * STEP 20 - plan.md: "Backend có rất nhiều request blocking I/O".
 *
 * >>> MỤC TIÊU HỌC & LOẠI MINH CHỨNG (xem đầy đủ trong ../plan.md) <<<
 * Loại: 🟡 HIỆU NĂNG/SCALE. Virtual thread không làm downstream nhanh hơn, nhưng làm việc chờ I/O
 * rẻ hơn platform thread. Bản platform thread vẫn đúng, chỉ giới hạn scale hơn.
 * Học được gì: phân biệt platform thread, virtual thread, carrier thread, và hiểu rằng connection
 * pool/rate limit/pinning vẫn là bottleneck riêng.
 * Giúp ích gì: backend nhiều blocking I/O có thể giữ code blocking dễ đọc mà phục vụ nhiều request
 * đang chờ hơn, miễn là vẫn giới hạn downstream bằng pool/semaphore/rate limit.
 *
 * BUGGY: fixed platform pool nhỏ phải xử lý nhiều blocking task theo từng đợt.
 * FIXED: virtual-thread-per-task executor tạo nhiều blocking task nhẹ hơn.
 *
 * @ConditionalOnProperty: controller này chỉ được Spring đăng ký khi lab.step20.enabled=true
 * (profile "step20"). Chạy profile khác thì endpoint Step 20 trả 404 để số liệu không bị nhiễu.
 */
@RestController
@RequestMapping("/api/step20")
@ConditionalOnProperty(prefix = "lab.step20", name = "enabled", havingValue = "true")
public class Step20Controller {

    @PostMapping("/buggy/blocking-io")
    public StepResponse blockingIoBuggy() throws Exception {
        long start = System.currentTimeMillis();
        // Platform pool nhỏ: 80 blocking task phải chạy thành nhiều đợt 8 task.
        // Dùng khi muốn giới hạn OS thread rõ ràng, nhưng blocking I/O sẽ giữ chặt các thread này.
        try (var executor = Executors.newFixedThreadPool(8)) {
            // List<Future<String>> giữ biên nhận của 80 task để caller chờ tất cả hoàn tất.
            List<Future<String>> futures = submitBlockingTasks(executor, 80);
            for (Future<String> future : futures) {
                // get() chờ từng task hoàn tất; task chủ yếu đang sleep giả lập I/O.
                future.get();
            }
        }
        return StepResponse.of("step20", "buggy", start, Map.of(
                "tasks", 80,
                "blockingMillisPerTask", 80,
                "maxPlatformThreads", 8,
                "threadModel", "platform fixed pool 8",
                "lesson", "Đúng kết quả nhưng phải xếp hàng theo pool nhỏ"
        ));
    }

    @PostMapping("/fixed/blocking-io")
    public StepResponse blockingIoFixed() throws Exception {
        long start = System.currentTimeMillis();
        // Virtual-thread-per-task: mỗi task blocking có thread nhẹ riêng, không cần giữ 80 OS thread.
        // Dùng tốt cho blocking I/O nhiều và code blocking dễ đọc; vẫn phải giới hạn DB/API pool riêng.
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<String>> futures = submitBlockingTasks(executor, 80);
            for (Future<String> future : futures) {
                future.get();
            }
        }
        return StepResponse.of("step20", "fixed", start, Map.of(
                "tasks", 80,
                "blockingMillisPerTask", 80,
                "downstreamLimitChanged", false,
                "threadModel", "virtual-thread-per-task",
                "caveat", "DB/API pool vẫn phải giới hạn riêng; pinning cần đo bằng tracePinnedThreads/JFR"
        ));
    }

    private static List<Future<String>> submitBlockingTasks(java.util.concurrent.ExecutorService executor, int total) {
        // Future ở đây không phải để compose phức tạp; chỉ để request thread biết từng task đã xong.
        List<Future<String>> futures = new ArrayList<>();
        for (int i = 0; i < total; i++) {
            futures.add(executor.submit(() -> {
                // Giả lập blocking I/O: virtual thread có thể unmount, platform thread thì bị giữ.
                Thread.sleep(80);
                return Thread.currentThread().toString();
            }));
        }
        return futures;
    }
}
