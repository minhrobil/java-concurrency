package com.example.concurrencylab.step18;

import com.example.concurrencylab.common.StepResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.RecursiveTask;
import java.util.stream.IntStream;

/**
 * STEP 18 - plan.md: "Xử lý dữ liệu lớn, CPU-heavy".
 *
 * >>> MỤC TIÊU HỌC & LOẠI MINH CHỨNG (xem đầy đủ trong ../plan.md) <<<
 * Loại: 🟡 HIỆU NĂNG. ForkJoinPool/RecursiveTask phù hợp CPU-bound có thể chia nhỏ; bản tuần tự
 * vẫn đúng nhưng có thể chậm hơn khi dữ liệu đủ lớn.
 * Học được gì: chia bài toán theo threshold, fork một nhánh và compute nhánh còn lại để giảm
 * overhead, tránh lạm dụng commonPool/parallelStream trong request path.
 * Giúp ích gì: batch calculation/reporting/indexing CPU-heavy có thể tận dụng nhiều core nếu
 * workload đủ lớn và không bị bottleneck I/O.
 *
 * BUGGY: tính tuần tự trên một thread.
 * FIXED: chia mảng bằng RecursiveTask trong ForkJoinPool riêng.
 *
 * @ConditionalOnProperty: controller này chỉ được Spring đăng ký khi lab.step18.enabled=true
 * (profile "step18"). Chạy profile khác thì endpoint Step 18 trả 404 để số liệu không bị nhiễu.
 */
@RestController
@RequestMapping("/api/step18")
@ConditionalOnProperty(prefix = "lab.step18", name = "enabled", havingValue = "true")
public class Step18Controller {

    // Dataset cố định để buggy/fixed tính cùng một input. Dùng static final để tránh tạo lại mảng
    // mỗi request, vì step này muốn đo cách chia việc chứ không đo chi phí build data.
    private static final int[] NUMBERS = IntStream.rangeClosed(1, 200_000).toArray();

    @PostMapping("/buggy/sum")
    public StepResponse sumBuggy() {
        long start = System.currentTimeMillis();
        long total = 0;
        for (int number : NUMBERS) {
            // Baseline: một thread tự cộng toàn bộ mảng.
            total += number;
        }
        return StepResponse.of("step18", "buggy", start, Map.of(
                "total", total,
                "items", NUMBERS.length,
                "parallel", false,
                "style", "sequential loop"
        ));
    }

    @PostMapping("/fixed/sum")
    public StepResponse sumFixed() {
        long start = System.currentTimeMillis();
        // ForkJoinPool phù hợp CPU-bound có thể chia nhỏ. Dùng pool riêng để không tranh
        // ForkJoinPool.commonPool với parallelStream/CompletableFuture mặc định của app.
        try (ForkJoinPool pool = new ForkJoinPool()) {
            long total = pool.invoke(new SumTask(0, NUMBERS.length));
            return StepResponse.of("step18", "fixed", start, Map.of(
                    "total", total,
                    "style", "ForkJoinPool + RecursiveTask",
                    "items", NUMBERS.length,
                    "threshold", SumTask.THRESHOLD,
                    "parallelism", pool.getParallelism()
            ));
        }
    }

    private static class SumTask extends RecursiveTask<Long> {
        // THRESHOLD quyết định khi nào ngừng chia nhỏ và tính tuần tự.
        // Quá thấp thì overhead fork/join lớn; quá cao thì không tận dụng đủ core.
        private static final int THRESHOLD = 10_000;
        // start/end là nửa khoảng [start, end) của mảng NUMBERS mà task này sở hữu.
        private final int start;
        private final int end;

        private SumTask(int start, int end) {
            this.start = start;
            this.end = end;
        }

        @Override
        protected Long compute() {
            if (end - start <= THRESHOLD) {
                long total = 0;
                for (int i = start; i < end; i++) {
                    // Leaf task đủ nhỏ thì tính tuần tự để tránh overhead fork quá nhiều.
                    total += NUMBERS[i];
                }
                return total;
            }
            int middle = (start + end) / 2;
            SumTask left = new SumTask(start, middle);
            SumTask right = new SumTask(middle, end);
            // Fork một nhánh, compute nhánh còn lại ngay trên worker hiện tại để giảm scheduling overhead.
            left.fork();
            return right.compute() + left.join();
        }
    }
}
