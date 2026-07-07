package com.example.concurrencylab.step1;

import com.example.concurrencylab.common.OrderResponse;
import com.example.concurrencylab.common.OrderWork;
import com.example.concurrencylab.common.TomcatDiagnostics;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * STEP 1 - plan.md: "Code chạy tuần tự quá chậm, cần chạy song song".
 *
 * >>> MỤC TIÊU HỌC & LOẠI MINH CHỨNG (xem đầy đủ trong ../plan.md) <<<
 * Loại: 🟡 HIỆU NĂNG - KHÔNG PHẢI BUG. Bản BUGGY (tuần tự) vẫn cho ra kết quả ĐÚNG 100%, chỉ
 * chậm hơn vì giữ 1 Tomcat worker thread lâu hơn mức cần thiết. Vì vậy đừng gọi bản tuần tự là
 * "sai" - nó chỉ là chưa tối ưu. Nên đo bằng benchmark (tổng thời gian xử lý batch), không nên
 * coi đây là "phát hiện lỗi".
 * Học được gì: cách nhận diện các bước xử lý ĐỘC LẬP DỮ LIỆU với nhau (reserveInventory,
 * chargePayment, fraudCheck không đọc/ghi chung biến nào) - đây là điều kiện BẮT BUỘC để chạy
 * song song an toàn mà không cần lo race condition.
 * Giúp ích gì: áp dụng trực tiếp cho mọi luồng gọi nhiều API/service độc lập nhau - giảm
 * latency thực tế mà không cần thêm thread pool hay công cụ phức tạp gì khác.
 *
 * BUGGY:  placeOrder() chạy reserveInventory -> chargePayment -> fraudCheck -> sendEmail
 *         tuần tự, mỗi request giữ 1 Tomcat worker thread trong ~4 giây.
 *
 * FIXED:  dùng Thread + join() để chạy reserveInventory, chargePayment, fraudCheck SONG SONG
 *         (3 thread cùng lúc) trong lúc xử lý 1 request, rồi mới sendEmail tuần tự sau cùng.
 *         Giảm thời gian giữ thread từ ~4s xuống ~2s - gấp đôi, dễ đo và dễ thuyết phục hơn
 *         nhiều so với chỉ chạy song song 2/3 bước (chỉ giảm 33%).
 *
 * Cách simulator chứng minh: bắn TRỌN 1 batch N request cố định qua M connection (autocannon
 * amount mode, không phải duration mode) và so sánh TỔNG THỜI GIAN xử lý hết batch - con số
 * tuyệt đối (giây) dễ hiểu và dễ gây ấn tượng hơn % latency trung bình.
 *
 * @ConditionalOnProperty: controller này CHỈ được Spring đăng ký (tạo bean) khi
 * lab.step1.enabled=true (bật qua profile "step1" - xem application-step1.yml). Khi chạy
 * app với profile khác (step2/step3), class này hoàn toàn không tồn tại trong context,
 * tránh chiếm resource hoặc xung đột endpoint giữa các step khi đo đạc.
 */
@RestController
@RequestMapping("/api/step1")
@ConditionalOnProperty(prefix = "lab.step1", name = "enabled", havingValue = "true")
public class Step1Controller {

    // AtomicInteger là counter thread-safe cho nhiều Tomcat worker thread cùng tăng/giảm.
    // Dùng khi nhiều thread update cùng một số đơn giản (count, metric, sequence) và không cần
    // khóa cả một khối logic lớn bằng synchronized.
    private final AtomicInteger inFlight = new AtomicInteger(0);
    private final TomcatDiagnostics tomcatDiagnostics;

    public Step1Controller(TomcatDiagnostics tomcatDiagnostics) {
        this.tomcatDiagnostics = tomcatDiagnostics;
    }

    @PostMapping("/buggy/place-order")
    public OrderResponse placeOrderBuggy() {
        int concurrentNow = inFlight.incrementAndGet(); // tăng biến đếm khi bắt đầu xử lý request
        long start = System.currentTimeMillis();        // ghi lại mốc thời gian bắt đầu
        try {
            // BUGGY: 4 tác vụ chạy TUẦN TỰ, mỗi tác vụ 1s -> tổng ~4s giữ 1 Tomcat worker thread
            OrderWork.reserveInventory();
            OrderWork.chargePayment();
            OrderWork.fraudCheck();
            OrderWork.sendEmail();
        } finally {
            inFlight.decrementAndGet(); // luôn giảm biến đếm khi xử lý xong, kể cả khi có lỗi
        }
        long elapsed = System.currentTimeMillis() - start; // tính thời gian xử lý thực tế
        return new OrderResponse(UUID.randomUUID().toString(), elapsed,
                Thread.currentThread().getName() + " (peakInFlight=" + concurrentNow + ")");
    }

    @PostMapping("/fixed/place-order")
    public OrderResponse placeOrderFixed() throws InterruptedException {
        int concurrentNow = inFlight.incrementAndGet();
        long start = System.currentTimeMillis();
        try {
            // Thread raw ở đây dùng để học lifecycle/start/join: mỗi biến là 1 OS thread chạy 1
            // việc độc lập. Cách này chỉ hợp demo hoặc việc one-off rất nhỏ; production nên đi tiếp
            // Step 2 với ExecutorService để tái sử dụng và giới hạn số thread.
            Thread inventoryThread = new Thread(OrderWork::reserveInventory, "inventory-worker");
            Thread paymentThread = new Thread(OrderWork::chargePayment, "payment-worker");
            Thread fraudCheckThread = new Thread(OrderWork::fraudCheck, "fraud-check-worker");

            // Khởi động cả 3 thread gần như cùng lúc -> chạy song song thay vì tuần tự
            inventoryThread.start();
            paymentThread.start();
            fraudCheckThread.start();

            // join() chặn thread hiện tại (Tomcat worker) chờ thread con chạy xong.
            // Dùng join khi thread cha KHÔNG được đi tiếp cho tới khi việc con hoàn tất.
            // Vì cả 3 chạy song song, tổng thời gian chờ chỉ ~1s (thay vì 1s*3 nếu tuần tự)
            inventoryThread.join();
            paymentThread.join();
            fraudCheckThread.join();

            // sendEmail chạy SAU CÙNG, tuần tự (giả lập việc phải có kết quả 3 bước trên mới gửi email)
            OrderWork.sendEmail();
        } finally {
            inFlight.decrementAndGet();
        }
        long elapsed = System.currentTimeMillis() - start;
        return new OrderResponse(UUID.randomUUID().toString(), elapsed,
                Thread.currentThread().getName() + " (peakInFlight=" + concurrentNow + ")");
    }

    /**
     * Demo cho mục "Vòng đời của 1 Thread (Thread.State)" trong plan.md Step 1 và context.md.
     * KHÔNG phải benchmark buggy/fixed như 2 endpoint trên — đây là công cụ QUAN SÁT thật để
     * verify bằng mắt chuỗi trạng thái NEW -> RUNNABLE -> TIMED_WAITING -> TERMINATED, thay vì chỉ
     * đọc lý thuyết suông. Gọi thử: GET /api/step1/demo/thread-states, rồi xem cả response JSON
     * lẫn console log của app (mỗi dòng có prefix "[ThreadStateDemo]").
     *
     * Lưu ý quan trọng (đúng như cảnh báo ở context.md): bước "2. Ngay sau start()" có thể ĐÔI KHI
     * đã in ra TIMED_WAITING thay vì RUNNABLE nếu OS scheduler chạy demoThread nhanh bất thường và
     * nó đã kịp vào Thread.sleep(1000) trước khi dòng getState() kế tiếp chạy — đây KHÔNG phải bug
     * của demo, mà là ví dụ sống của chính bài học "getState() chỉ là 1 ảnh chụp tức thời, có thể
     * đổi ngay sau khi đọc".
     */
    @GetMapping("/demo/thread-states")
    public ThreadStateDemoResponse demoThreadStates() throws InterruptedException {
        // List này chỉ được ghi bởi request thread, không chia sẻ cho demoThread, nên ArrayList là đủ.
        // Nếu nhiều thread cùng add/read list thì phải dùng collection thread-safe hoặc đồng bộ hóa.
        List<String> observations = new ArrayList<>();
        String threadName = "state-demo-worker";

        // Thread object này được giữ trong biến để request thread có thể gọi getState()/start()/join().
        // Khi chỉ cần submit việc vào pool thì không nên tự giữ raw Thread như vậy.
        Thread demoThread = new Thread(() -> {
            try {
                // sleep đưa chính demoThread vào TIMED_WAITING; dùng để quan sát state, không phải
                // cách coordination tốt giữa thread trong business code.
                Thread.sleep(1000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }, threadName);

        observe(observations, "1. Ngay sau new Thread(...), TRUOC khi start() - ky vong NEW", demoThread);

        demoThread.start();
        observe(observations, "2. Ngay sau start() - ky vong RUNNABLE", demoThread);

        // Đợi 1 chút để tăng khả năng demoThread đã vào Thread.sleep(1000) bên trong run().
        // Đây là sleep phục vụ demo state; không dùng sleep để "đoán" completion trong code thật.
        Thread.sleep(200);
        observe(observations, "3. Dang doi 200ms trong luc demoThread Thread.sleep(1000) - ky vong TIMED_WAITING", demoThread);

        demoThread.join();
        observe(observations, "4. Ngay sau join() tra ve - ky vong TERMINATED", demoThread);

        return new ThreadStateDemoResponse(threadName, observations);
    }

    @GetMapping("/diagnostics/tomcat")
    public Object tomcatDiagnostics() {
        // inFlight là số request đã vào controller; Tomcat diagnostics cho biết thêm queue trước controller.
        return java.util.Map.of(
                "controllerInFlight", inFlight.get(),
                "tomcat", tomcatDiagnostics.snapshot()
        );
    }

    private void observe(List<String> observations, String moment, Thread thread) {
        String line = moment + " => " + thread.getState();
        System.out.println("[ThreadStateDemo] " + line); // in console để quan sát trực tiếp khi chạy app
        observations.add(line);
    }
}
