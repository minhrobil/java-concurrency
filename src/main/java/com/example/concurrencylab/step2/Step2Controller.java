package com.example.concurrencylab.step2;

import com.example.concurrencylab.common.OrderResponse;
import com.example.concurrencylab.common.OrderWork;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;

/**
 * STEP 2 - plan.md: "Tạo thread thủ công làm app khó kiểm soát".
 *
 * >>> MỤC TIÊU HỌC & LOẠI MINH CHỨNG (xem đầy đủ trong ../plan.md) <<<
 * Loại: 🔴 BUG THẬT (resource-safety bug) - KHÁC Step 1 (chỉ là hiệu năng), đây là bug có thể
 * dẫn tới CRASH THẬT (OutOfMemoryError: unable to create native thread) khi tải đủ cao, đã
 * verify bằng log lỗi thật khi thiết kế demo --advanced trong simulator/step2.js.
 * Học được gì: OS thread là tài nguyên GIỚI HẠN (mỗi thread tốn ~1MB stack + chi phí context-
 * switch) - không phải "new Thread() là miễn phí". ExecutorService không phải để "code gọn
 * hơn", mà để ĐẶT TRẦN rõ ràng cho tài nguyên được dùng, bất kể tải tăng cao thế nào.
 * Giúp ích gì: mọi service production cần trả lời được "worst case tốn tối đa bao nhiêu
 * thread/memory" - pool cố định trả lời câu hỏi đó, tránh 1 đợt traffic tăng đột biến làm sập
 * CẢ SERVICE (không chỉ riêng request đó) - xem chứng minh thực tế trong simulator/step2.js.
 *
 * BUGGY:  mỗi request tự spawn 2 raw Thread (new Thread(...).start()) để chạy
 *         reserveInventory/chargePayment song song, giống cách "fixed" của Step 1.
 *         Vấn đề chỉ lộ ra khi giả lập NHIỀU request đồng thời: mỗi request tạo
 *         thêm 2 OS thread mới, không giới hạn -> tổng số thread JVM
 *         (jvm_threads_live_threads, xem trên Grafana) tăng tuyến tính theo số
 *         request đồng thời, có thể dẫn tới OutOfMemoryError: unable to create
 *         new native thread hoặc context-switch overhead làm chậm toàn hệ thống.
 *
 * FIXED:  dùng 1 ExecutorService (fixed pool 20 thread) DÙNG CHUNG cho mọi request.
 *         Số thread JVM luôn ổn định quanh pool size dù có bao nhiêu request đồng
 *         thời gửi tới - request thừa chỉ phải CHỜ trong queue, không tạo thread mới.
 *
 * @ConditionalOnProperty: controller này CHỈ được Spring đăng ký khi lab.step2.enabled=true
 * (bật qua profile "step2" - xem application-step2.yml). Khi chạy app với profile khác,
 * class này (và Step2Config đi kèm) hoàn toàn không tồn tại trong context.
 */
@RestController
@RequestMapping("/api/step2")
@ConditionalOnProperty(prefix = "lab.step2", name = "enabled", havingValue = "true")
public class Step2Controller {

    // ExecutorService là "nơi nhận việc" có pool thread dùng lại. Controller không tự new Thread
    // nữa, mà submit task vào đây để giới hạn resource và để Spring quản lý lifecycle.
    private final ExecutorService step2Executor;

    public Step2Controller(@Qualifier("step2Executor") ExecutorService step2Executor) {
        this.step2Executor = step2Executor;
    }

    @PostMapping("/buggy/place-order")
    public OrderResponse placeOrderBuggy() throws InterruptedException {
        long start = System.currentTimeMillis();

        // BUGGY: mỗi lần gọi endpoint này đều TẠO MỚI 2 raw Thread, không tái sử dụng gì cả
        // Nếu 100 request gọi đồng thời -> JVM phải tạo 200 OS thread ngay lập tức
        Thread inventoryThread = new Thread(OrderWork::reserveInventory);
        Thread paymentThread = new Thread(OrderWork::chargePayment);

        inventoryThread.start(); // tạo & khởi động OS thread thật (tốn tài nguyên hệ điều hành)
        paymentThread.start();

        inventoryThread.join(); // chờ 2 thread trên chạy xong rồi mới tiếp tục
        paymentThread.join();

        OrderWork.sendEmail();

        long elapsed = System.currentTimeMillis() - start;
        int liveThreads = Thread.activeCount(); // đếm nhanh số thread đang sống trong JVM (ước lượng)
        return new OrderResponse(UUID.randomUUID().toString(), elapsed,
                Thread.currentThread().getName() + " (approxLiveThreads=" + liveThreads + ")");
    }

    @PostMapping("/fixed/place-order")
    public OrderResponse placeOrderFixed() throws Exception {
        long start = System.currentTimeMillis();

        // FIXED: KHÔNG tạo thread mới, chỉ "gửi việc" (submit task) vào pool cố định 20 thread.
        // Dù có bao nhiêu request đồng thời, số thread thực tế vẫn bị giới hạn ở POOL_SIZE=20
        // Future<?> là "biên nhận" cho task đã submit: dùng nó khi caller cần chờ task xong,
        // bắt exception từ task, hoặc cancel task. Dấu ? nghĩa là task Runnable này không trả result.
        Future<?> inventoryFuture = step2Executor.submit(OrderWork::reserveInventory);
        Future<?> paymentFuture = step2Executor.submit(OrderWork::chargePayment);

        inventoryFuture.get(); // chờ kết quả (block) tương tự join(), nhưng thread chạy task lấy từ pool có sẵn
        paymentFuture.get();

        OrderWork.sendEmail();

        long elapsed = System.currentTimeMillis() - start;
        int liveThreads = Thread.activeCount();
        return new OrderResponse(UUID.randomUUID().toString(), elapsed,
                Thread.currentThread().getName() + " (approxLiveThreads=" + liveThreads + ")");
    }
}
