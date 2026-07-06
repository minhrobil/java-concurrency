package com.example.concurrencylab.step4;

/**
 * Worker FIXED dùng field volatile để đảm bảo tín hiệu stop được thấy đúng lúc
 * bởi worker thread khác, dù JVM/JIT có tối ưu hóa vòng lặp hay không.
 */
public class VolatileVisibilityWorker {

    // volatile phù hợp cho tín hiệu đơn giản: một thread ghi flag, thread khác đọc flag.
    // Nó bảo đảm visibility, nhưng không thay thế AtomicInteger/synchronized cho phép toán read-modify-write.
    private volatile boolean running = true;
    // Counter này không cần volatile vì chỉ dùng làm evidence sau khi đã chờ worker dừng/gần dừng.
    private long completedIterations = 0;

    public void runUntilStopped() {
        while (running) {
            completedIterations++;
            if ((completedIterations & 0x3FFF) == 0L) {
                // Hint rằng đây là vòng spin ngắn; không phải cơ chế đồng bộ hóa.
                Thread.onSpinWait();
            }
        }
    }

    public void stop() {
        running = false;
    }

    public long getCompletedIterations() {
        return completedIterations;
    }
}
