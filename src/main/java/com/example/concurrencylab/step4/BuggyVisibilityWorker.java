package com.example.concurrencylab.step4;

/**
 * Worker BUGGY dùng field boolean thông thường để mô phỏng visibility bug.
 * Nếu thread làm việc không thấy tín hiệu stop từ thread khác, vòng lặp có thể
 * tiếp tục chạy thêm vài vòng dù đã có lệnh dừng, đặc biệt khi JVM/JIT tối ưu hóa
 * việc đọc field trong vòng lặp.
 */
public class BuggyVisibilityWorker {

    // running là stop flag: thread chủ gọi stop() để đổi false, worker đọc trong vòng lặp.
    // Vì KHÔNG volatile/synchronized, Java Memory Model không bắt buộc worker thấy giá trị mới ngay.
    private boolean running = true;
    // Chỉ worker thread ghi counter này; request thread đọc sau join/deadline để có evidence.
    private long completedIterations = 0;

    public void runUntilStopped() {
        while (running) {
            completedIterations++;
            if ((completedIterations & 0x3FFF) == 0L) {
                // onSpinWait là hint cho CPU/JVM khi đang spin; nó KHÔNG sửa visibility bug.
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
