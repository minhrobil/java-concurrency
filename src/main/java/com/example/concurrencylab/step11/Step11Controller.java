package com.example.concurrencylab.step11;

import com.example.concurrencylab.common.StepResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * STEP 11 - plan.md: "synchronized quá đơn giản, cần kiểm soát lock tốt hơn".
 *
 * >>> MỤC TIÊU HỌC & LOẠI MINH CHỨNG (xem đầy đủ trong ../plan.md) <<<
 * Loại: 🟢 ENABLER. ReentrantLock/ReadWriteLock không sửa lỗi của synchronized, mà thêm tryLock,
 * timeout, fairness tùy chọn, nhiều reader chạy song song và unlock thủ công trong finally.
 * Học được gì: hiểu khi nào synchronized đủ tốt, khi nào cần Lock API, và cái giá của Lock là
 * phải tự unlock đúng chỗ.
 * Giúp ích gì: production thường cần timeout khi tranh tài nguyên, quan sát lock contention, hoặc
 * tối ưu read-heavy cache bằng read/write lock thay vì một monitor duy nhất.
 *
 * BUGGY: synchronized đúng nhưng chỉ có một monitor, không thử lock/timeout được.
 * FIXED: dùng ReentrantLock/ReadWriteLock để có quyền kiểm soát rõ hơn.
 *
 * @ConditionalOnProperty: controller này chỉ được Spring đăng ký khi lab.step11.enabled=true
 * (profile "step11"). Chạy profile khác thì endpoint Step 11 trả 404 để số liệu không bị nhiễu.
 */
@RestController
@RequestMapping("/api/step11")
@ConditionalOnProperty(prefix = "lab.step11", name = "enabled", havingValue = "true")
public class Step11Controller {

    private int synchronizedBalance = 1_000;
    private int lockedBalance = 1_000;
    // monitor là intrinsic lock dùng với synchronized. Dùng khi cần mutual exclusion đơn giản,
    // không cần timeout/tryLock/fairness và muốn JVM tự unlock khi ra khỏi block.
    private final Object monitor = new Object();
    // ReentrantLock là lock tường minh: cần khi muốn tryLock, timeout, interruptible lock,
    // hoặc fairness. Đổi lại phải unlock trong finally, nếu quên sẽ treo các thread sau.
    private final ReentrantLock lock = new ReentrantLock();
    // ReadWriteLock tách read/write: phù hợp cache đọc nhiều ghi ít, vì nhiều reader có thể
    // cùng giữ readLock; writer vẫn cần độc quyền.
    private final ReadWriteLock readWriteLock = new ReentrantReadWriteLock();

    @PostMapping("/buggy/update-balance")
    public StepResponse updateBuggy() {
        long start = System.currentTimeMillis();
        synchronized (monitor) {
            // synchronized tự lock/unlock nhưng không có API tryLock/timeout.
            synchronizedBalance += 10;
            sleep(50);
        }
        return StepResponse.of("step11", "buggy", start, Map.of(
                "balance", synchronizedBalance,
                "correct", true,
                "lockType", "intrinsic monitor",
                "limitation", "synchronized đúng nhưng không có tryLock/timeout/fairness riêng"
        ));
    }

    @PostMapping("/fixed/update-balance")
    public StepResponse updateFixed() {
        long start = System.currentTimeMillis();
        // tryLock cho phép endpoint quyết định không chờ vô hạn nếu lock đang bận.
        boolean acquired = lock.tryLock();
        if (acquired) {
            try {
                lockedBalance += 10;
            } finally {
                lock.unlock(); // Với Lock phải tự unlock trong finally.
            }
        }

        // ReadWriteLock tách read lock/write lock, phù hợp cache đọc nhiều ghi ít.
        readWriteLock.readLock().lock();
        try {
            return StepResponse.of("step11", "fixed", start, Map.of(
                    "balance", lockedBalance,
                    "tryLockAcquired", acquired,
                    "lockType", "ReentrantLock + ReadWriteLock",
                    "manualUnlockRequired", true,
                    "benefit", "ReentrantLock có tryLock; ReadWriteLock cho phép nhiều reader cùng lúc"
            ));
        } finally {
            readWriteLock.readLock().unlock();
        }
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
