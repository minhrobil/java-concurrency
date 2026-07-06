package com.example.concurrencylab.step3;

/**
 * Counter KHÔNG an toàn (unsafe): `count++` thực chất là 3 bước read-modify-write,
 * KHÔNG PHẢI 1 thao tác atomic. Khi nhiều thread cùng increment đồng thời, 2 thread
 * có thể cùng đọc 1 giá trị cũ rồi ghi đè lên nhau, khiến kết quả cuối cùng THẤP HƠN
 * số lần increment thực tế đã gọi (mất update - lost update).
 *
 * increment() được viết tường minh thành 3 bước read -> yield -> write (thay vì chỉ
 * viết gọn `count++`) để CỐ Ý nới rộng race window (khoảng thời gian dễ xảy ra tranh
 * chấp). `Thread.yield()` đặt giữa lúc đọc và lúc ghi gợi ý scheduler chuyển sang chạy
 * thread khác NGAY TẠI thời điểm nguy hiểm nhất, khiến lost update xảy ra với TỶ LỆ RẤT
 * CAO thay vì chỉ thỉnh thoảng - biến 1 race condition nhỏ, hiếm gặp thành 1 bug rõ ràng,
 * dễ tái hiện dưới tải đồng thời (xem simulator/step3.js).
 */
public class UnsafeCounter {

    private int count = 0; // biến đếm dùng chung, KHÔNG có bất kỳ cơ chế đồng bộ nào bảo vệ

    public void increment() {
        int current = count;   // BƯỚC 1 - ĐỌC: lấy giá trị hiện tại vào biến cục bộ
        Thread.yield();        // CỐ Ý nhường CPU cho thread khác ngay tại đây để nới rộng race window
        count = current + 1;   // BƯỚC 2 - GHI: có thể ghi đè lên update của thread khác đã chạy xen vào lúc yield()
    }

    public int getCount() {
        return count;
    }

    // Đưa counter về 0 để bắt đầu 1 lượt đo mới (simulator gọi trước mỗi lần test)
    public void reset() {
        count = 0;
    }
}
