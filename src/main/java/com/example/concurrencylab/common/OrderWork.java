package com.example.concurrencylab.common;

/**
 * Giả lập 1 tác vụ blocking tốn thời gian (gọi DB, cổng thanh toán, gửi SMTP...).
 * Mỗi tác vụ mất khoảng 1 giây để hoàn thành, mô phỏng đúng ví dụ
 * "reserveInventory / chargePayment / fraudCheck / sendEmail" trong plan.md.
 */
public final class OrderWork {

    // Constructor private vì class chỉ chứa static method, không cần khởi tạo instance
    private OrderWork() {
    }

    // Giả lập bước trừ kho - tốn 1 giây
    public static void reserveInventory() {
        sleep(1000);
    }

    // Giả lập bước thanh toán - tốn 1 giây
    public static void chargePayment() {
        sleep(1000);
    }

    // Giả lập bước kiểm tra gian lận - tốn 1 giây
    public static void fraudCheck() {
        sleep(1000);
    }

    // Giả lập bước gửi email xác nhận - tốn 1 giây
    public static void sendEmail() {
        sleep(1000);
    }

    // Hàm dùng chung để "chờ" giả lập I/O tốn thời gian (DB/API/SMTP)
    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            // Khôi phục lại cờ interrupt của thread trước khi ném lỗi tiếp
            // (best practice khi bắt InterruptedException, tránh "nuốt" tín hiệu interrupt)
            Thread.currentThread().interrupt();
            throw new RuntimeException("Interrupted while simulating work", e);
        }
    }
}
