package com.example.concurrencylab.step3;

/**
 * Counter thread-safe dùng `synchronized` (monitor lock / mutex tích hợp sẵn trong JVM).
 * Mỗi lần gọi increment(), thread phải CHIẾM ĐƯỢC lock của object (this) trước khi vào
 * được critical section; thread khác gọi increment() cùng lúc phải BỊ CHẶN (blocked) và
 * xếp hàng chờ, không được chạy song song. Vì vậy kết quả luôn đúng, giống AtomicInteger,
 * nhưng cơ chế đảm bảo đúng là "chặn thread" (mutual exclusion) chứ không phải "không khóa"
 * như CAS. Dùng để so sánh trực tiếp với SafeCounter (AtomicInteger) - xem context.md.
 */
public class SynchronizedCounter {

    private int count = 0; // KHÔNG cần volatile: synchronized đã tự đảm bảo cả visibility lẫn atomicity

    public synchronized void increment() {
        count++; // an toàn vì tại 1 thời điểm chỉ 1 thread được giữ lock của object này
    }

    public synchronized int getCount() {
        return count;
    }

    // Đưa counter về 0 để bắt đầu 1 lượt đo mới (simulator gọi trước mỗi lần test)
    public synchronized void reset() {
        count = 0;
    }
}
