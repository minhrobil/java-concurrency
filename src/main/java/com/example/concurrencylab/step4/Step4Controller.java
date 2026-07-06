package com.example.concurrencylab.step4;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * STEP 4 - plan.md: "Thread không thấy dữ liệu mới của thread khác".
 *
 * >>> MỤC TIÊU HỌC & LOẠI MINH CHỨNG (xem đầy đủ trong ../plan.md) <<<
 * Loại: 🔴 BUG THẬT nhưng KHÓ TÁI HIỆN ỔN ĐỊNH. Đây là một visibility bug thật về mặt lý thuyết
 * (Java Memory Model không bảo đảm thread khác sẽ thấy giá trị mới nếu thiếu volatile/synchronized),
 * nhưng việc nó lộ ra rõ ràng hay không phụ thuộc vào JVM, JIT, hệ điều hành, và may rủi.
 * Học được gì: biết khi nào cần dùng volatile để bảo đảm 1 thread khác nhìn thấy tín hiệu stop/giao
 * tiếp state mới, thay vì chỉ tin vào việc code "trông có vẻ đúng".
 * Giúp ích gì: giúp nhận diện đúng loại rủi ro khi thiết kế background worker, shutdown hook, hoặc
 * flag điều khiển vòng lặp chạy lâu dài; nếu bỏ qua, hệ thống có thể bị treo hoặc chờ đợi lâu hơn kỳ
 * vọng mà không có exception rõ ràng.
 *
 * BUGGY: worker dùng boolean thông thường, không volatile; khi thread chủ gửi tín hiệu stop, worker
 *        có thể vẫn tiếp tục chạy thêm vài vòng vì không thấy giá trị mới ngay lập tức.
 * FIXED: worker dùng volatile boolean; tín hiệu stop được truyền đúng lúc và vòng lặp dừng nhanh.
 *
 * @ConditionalOnProperty: controller này CHỈ được Spring đăng ký khi lab.step4.enabled=true
 * (bật qua profile "step4" - xem application-step4.yml). Khi chạy app với profile khác,
 * class này hoàn toàn không tồn tại trong context.
 */
@RestController
@RequestMapping("/api/step4")
@ConditionalOnProperty(prefix = "lab.step4", name = "enabled", havingValue = "true")
public class Step4Controller {

    // Chạy nhiều round vì visibility bug phụ thuộc JVM/JIT/scheduler, không phải lúc nào cũng lộ.
    private static final int TOTAL_ROUNDS = 12;
    // Cho worker chạy đủ lâu để vòng lặp nóng lên; nếu dừng quá sớm thì chưa thấy khác biệt.
    private static final int WARM_UP_MILLIS = 120;
    // Không join vô hạn: deadline biến bug "thread không dừng" thành số liệu quan sát được.
    private static final int STOP_DEADLINE_MILLIS = 80;

    @PostMapping("/buggy/stop-and-wait")
    public Map<String, Object> stopAndWaitBuggy() throws InterruptedException {
        return runScenario(false);
    }

    @PostMapping("/fixed/stop-and-wait")
    public Map<String, Object> stopAndWaitFixed() throws InterruptedException {
        return runScenario(true);
    }

    private Map<String, Object> runScenario(boolean useVolatile) throws InterruptedException {
        int failures = 0;
        long maxIterations = 0;

        for (int round = 0; round < TOTAL_ROUNDS; round++) {
            boolean workerStillAlive;
            if (useVolatile) {
                // Worker fixed dùng volatile flag; dùng khi 1 thread gửi tín hiệu đơn giản cho thread khác.
                VolatileVisibilityWorker worker = new VolatileVisibilityWorker();
                Thread workerThread = new Thread(worker::runUntilStopped, "step4-fixed-worker-" + round);
                workerThread.start();
                Thread.sleep(WARM_UP_MILLIS); // cho worker chạy đủ lâu để JIT có thể tối ưu hóa vòng lặp
                worker.stop();
                workerThread.join(STOP_DEADLINE_MILLIS);
                workerStillAlive = workerThread.isAlive();
                maxIterations = Math.max(maxIterations, worker.getCompletedIterations());
            } else {
                // Worker buggy cố tình dùng boolean thường để thấy rủi ro thiếu visibility.
                BuggyVisibilityWorker worker = new BuggyVisibilityWorker();
                Thread workerThread = new Thread(worker::runUntilStopped, "step4-buggy-worker-" + round);
                workerThread.start();
                Thread.sleep(WARM_UP_MILLIS); // cho worker chạy đủ lâu để JIT có thể tối ưu hóa vòng lặp
                worker.stop();
                workerThread.join(STOP_DEADLINE_MILLIS);
                workerStillAlive = workerThread.isAlive();
                maxIterations = Math.max(maxIterations, worker.getCompletedIterations());
            }

            if (workerStillAlive) {
                failures++;
            }
        }

        return Map.of(
                "mode", useVolatile ? "fixed" : "buggy",
                "rounds", TOTAL_ROUNDS,
                "failures", failures,
                "maxIterations", maxIterations,
                "deadlineMillis", STOP_DEADLINE_MILLIS
        );
    }
}
