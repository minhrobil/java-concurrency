package com.example.concurrencylab.step5;

import com.example.concurrencylab.common.StepResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/**
 * STEP 5 - plan.md: "Thread cần chờ nhau thay vì busy-wait".
 *
 * >>> MỤC TIÊU HỌC & LOẠI MINH CHỨNG (xem đầy đủ trong ../plan.md) <<<
 * Loại: 🟢 CHẤT LƯỢNG CODE / HIỆU NĂNG CPU. Cả busy-wait và wait/notify đều có thể trả đúng dữ
 * liệu, nên không gọi busy-wait là correctness bug. Điểm cần chứng minh là busy-wait phải quay
 * vòng liên tục trong lúc chờ, còn wait/notify đưa thread vào trạng thái ngủ.
 * Học được gì: hiểu monitor wait-set, quy tắc gọi wait/notify trong synchronized, và vì sao luôn
 * kiểm tra điều kiện chờ bằng while thay vì if để chịu được spurious wakeup/missed signal.
 * Giúp ích gì: áp dụng cho worker/consumer chờ event lâu dài; giảm CPU waste và chuẩn bị tư duy
 * cho BlockingQueue ở Step 10, nơi JDK đóng gói sẵn pattern wait/notify này.
 *
 * BUGGY: consumer quay vòng liên tục kiểm tra biến shared cho tới khi producer set order.
 * FIXED: consumer vào synchronized(monitor), gọi wait() trong while, producer set order rồi
 *        notifyAll() để đánh thức consumer đúng lúc.
 *
 * @ConditionalOnProperty: controller này chỉ được Spring đăng ký khi lab.step5.enabled=true
 * (profile "step5"). Chạy profile khác thì endpoint Step 5 trả 404 để số liệu không bị nhiễu.
 */
@RestController
@RequestMapping("/api/step5")
@ConditionalOnProperty(prefix = "lab.step5", name = "enabled", havingValue = "true")
public class Step5Controller {

    @PostMapping("/buggy/wait-order")
    public StepResponse waitOrderBuggy() throws InterruptedException {
        long start = System.currentTimeMillis();
        long startNanos = System.nanoTime();
        // AtomicReference<String> giữ order được producer ghi và consumer đọc từ thread khác.
        // Dùng ở bản BUGGY để tránh nhầm với visibility bug; bài học ở đây là CPU waste do spin.
        AtomicReference<String> order = new AtomicReference<>();
        // Mảng 1 phần tử chỉ để lambda có thể mutate counter; không phải pattern nên dùng trong production.
        long[] spinCount = {0};

        // Producer là thread tạo dữ liệu sau 120ms; consumer chính là request thread đang chạy vòng while.
        Thread producer = new Thread(() -> {
            // Producer cố tình tạo độ trễ để consumer có thời gian "chờ".
            sleep(120);
            // AtomicReference bảo đảm visibility để demo tập trung vào CPU waste của busy-wait.
            order.set("ORDER-5");
        }, "step5-buggy-producer");

        producer.start();
        while (order.get() == null) {
            spinCount[0]++; // BUGGY: vòng lặp này giữ CPU bận dù chưa có việc thật.
        }
        producer.join();

        long elapsedNanos = System.nanoTime() - startNanos;
        return StepResponse.of("step5", "buggy", start, Map.of(
                "order", order.get(),
                "spinCount", spinCount[0],
                "spinsPerMillisecond", spinCount[0] / Math.max(1, elapsedNanos / 1_000_000),
                "evidence", "spinCount càng lớn càng cho thấy thread đã tiêu CPU chỉ để hỏi 'có order chưa?'",
                "lesson", "Busy-wait trả đúng dữ liệu nhưng tốn CPU trong lúc chờ"
        ));
    }

    @PostMapping("/fixed/wait-order")
    public StepResponse waitOrderFixed() throws InterruptedException {
        long start = System.currentTimeMillis();
        // monitor là object khóa chung cho wait()/notifyAll(); wait/notify LUÔN phải gọi khi đang
        // giữ đúng monitor này bằng synchronized(monitor).
        Object monitor = new Object();
        // State được bảo vệ bởi cùng monitor: producer set order trước khi notify, consumer kiểm tra
        // trong while sau khi được đánh thức.
        AtomicReference<String> order = new AtomicReference<>();
        // Đếm số lần consumer thật sự đi ngủ; thường là 1 nếu producer đến sau consumer.
        long[] waitCount = {0};

        Thread producer = new Thread(() -> {
            // Producer cũng delay giống bản buggy để so sánh công bằng.
            sleep(120);
            synchronized (monitor) {
                // Ghi state khi đang giữ cùng monitor mà consumer dùng để wait.
                order.set("ORDER-5");
                // notifyAll đánh thức mọi thread đang wait trên monitor này. Dùng notifyAll khi có
                // thể có nhiều loại waiter/điều kiện; thread nào chưa đủ điều kiện sẽ quay lại wait.
                monitor.notifyAll(); // FIXED: đánh thức consumer đúng lúc có dữ liệu.
            }
        }, "step5-fixed-producer");

        producer.start();
        synchronized (monitor) {
            while (order.get() == null) {
                waitCount[0]++;
                // wait() nhả monitor lock và đưa thread vào wait-set, không chiếm CPU trong lúc ngủ.
                monitor.wait(); // FIXED: thread ngủ, không quay CPU vô ích.
            }
        }
        producer.join();

        return StepResponse.of("step5", "fixed", start, Map.of(
                "order", order.get(),
                "waitCount", waitCount[0],
                "evidence", "waitCount thường chỉ là 1: consumer ngủ một lần rồi được producer notify",
                "lesson", "wait/notify giúp consumer ngủ cho tới khi producer báo có dữ liệu"
        ));
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
