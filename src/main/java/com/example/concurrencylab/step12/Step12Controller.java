package com.example.concurrencylab.step12;

import com.example.concurrencylab.common.StepResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.concurrent.locks.StampedLock;

/**
 * STEP 12 - plan.md: "ReadWriteLock vẫn ưu tiên writer, cần lock tối ưu hơn".
 *
 * >>> MỤC TIÊU HỌC & LOẠI MINH CHỨNG (xem đầy đủ trong ../plan.md) <<<
 * Loại: 🟡 HIỆU NĂNG HẸP. StampedLock hữu ích khi workload đọc nhiều, ghi ít, và chấp nhận
 * optimistic read phức tạp hơn. Cả synchronized và StampedLock đều có thể đúng.
 * Học được gì: optimistic read chỉ là "đọc thử"; bắt buộc validate stamp trước khi tin dữ liệu.
 * Giúp ích gì: một số cache/read-heavy structure có thể giảm lock contention, nhưng chỉ nên dùng
 * khi benchmark chứng minh đáng đổi lấy độ phức tạp.
 *
 * BUGGY: dùng synchronized cho cả đọc và ghi, mọi reader xếp hàng.
 * FIXED: dùng StampedLock optimistic read và validate stamp.
 *
 * @ConditionalOnProperty: controller này chỉ được Spring đăng ký khi lab.step12.enabled=true
 * (profile "step12"). Chạy profile khác thì endpoint Step 12 trả 404 để số liệu không bị nhiễu.
 */
@RestController
@RequestMapping("/api/step12")
@ConditionalOnProperty(prefix = "lab.step12", name = "enabled", havingValue = "true")
public class Step12Controller {

    private int x = 10;
    private int y = 20;
    // monitor là baseline đơn giản: mọi reader/writer đi qua một khóa duy nhất.
    private final Object monitor = new Object();
    // StampedLock dùng khi workload đọc rất nhiều, ghi ít, và đã chấp nhận complexity của stamp.
    // Nó không reentrant; đừng dùng nếu code cần cùng thread lấy lại lock lồng nhau.
    private final StampedLock stampedLock = new StampedLock();

    @PostMapping("/buggy/read-point")
    public StepResponse readBuggy() {
        long start = System.currentTimeMillis();
        int sum;
        synchronized (monitor) {
            // Baseline đơn giản: reader cũng phải vào cùng monitor như writer.
            sum = x + y;
        }
        return StepResponse.of("step12", "buggy", start, Map.of(
                "sum", sum,
                "correct", true,
                "style", "synchronized serialize mọi reader"
        ));
    }

    @PostMapping("/fixed/read-point")
    public StepResponse readFixed() {
        long start = System.currentTimeMillis();
        // stamp là token cho lần đọc thử. Nó không khóa writer; chỉ dùng để validate sau khi đọc.
        long stamp = stampedLock.tryOptimisticRead();
        int localX = x;
        int localY = y;
        // Nếu có writer chen vào sau lúc đọc thử, validate=false và phải fallback sang read lock thật.
        boolean optimisticValid = stampedLock.validate(stamp);
        if (!optimisticValid) {
            stamp = stampedLock.readLock();
            try {
                localX = x;
                localY = y;
            } finally {
                stampedLock.unlockRead(stamp);
            }
        }
        return StepResponse.of("step12", "fixed", start, Map.of(
                "sum", localX + localY,
                "optimisticReadValid", optimisticValid,
                "fallbackToReadLock", !optimisticValid,
                "nonReentrant", true,
                "tradeOff", "Nhanh khi ít writer nhưng code phức tạp hơn và không reentrant"
        ));
    }
}
