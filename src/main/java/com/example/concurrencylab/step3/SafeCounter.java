package com.example.concurrencylab.step3;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * Counter thread-safe dùng AtomicInteger (cơ chế CAS - Compare-And-Swap).
 * Mỗi lần increment được đảm bảo là 1 thao tác ATOMIC (không thể bị chen ngang
 * giữa chừng), nên kết quả cuối cùng LUÔN đúng bằng chính xác số lần increment
 * đã gọi, bất kể có bao nhiêu thread gọi đồng thời.
 */
public class SafeCounter {

    // AtomicInteger dùng CAS ở tầng CPU/JVM, không cần synchronized nhưng vẫn atomic.
    // Dùng tốt cho counter/sequence/metric đơn giản; nếu update nhiều field cùng lúc thì cần lock/transaction.
    private final AtomicInteger count = new AtomicInteger(0);

    public void increment() {
        count.incrementAndGet(); // đọc + cộng + ghi diễn ra ATOMIC, không thể bị race condition
    }

    public int getCount() {
        return count.get();
    }

    // Đưa counter về 0 để bắt đầu 1 lượt đo mới (simulator gọi trước mỗi lần test)
    public void reset() {
        count.set(0);
    }
}
