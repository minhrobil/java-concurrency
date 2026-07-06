package com.example.concurrencylab.step10;

import com.example.concurrencylab.common.StepResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * STEP 10 - plan.md: "Task quá nhiều, app quá tải".
 *
 * >>> MỤC TIÊU HỌC & LOẠI MINH CHỨNG (xem đầy đủ trong ../plan.md) <<<
 * Loại: 🔴 + 🟢. Tự nối producer/consumer bằng List dễ race/crash/mất task; BlockingQueue vừa có
 * thread-safety contract vừa đóng gói wait/notify/backpressure.
 * Học được gì: queue giữa producer và consumer phải bảo vệ cả dữ liệu lẫn nhịp sản xuất/tiêu thụ.
 * Giúp ích gì: đây là pattern nền cho worker nội bộ, batch queue, retry queue; nếu tự viết bằng
 * List + polling/wait thủ công rất dễ tạo bug khó tái hiện.
 *
 * BUGGY: producer/consumer dùng ArrayList shared không đồng bộ.
 * FIXED: producer put vào BlockingQueue, consumer take ra có backpressure.
 *
 * @ConditionalOnProperty: controller này chỉ được Spring đăng ký khi lab.step10.enabled=true
 * (profile "step10"). Chạy profile khác thì endpoint Step 10 trả 404 để số liệu không bị nhiễu.
 */
@RestController
@RequestMapping("/api/step10")
@ConditionalOnProperty(prefix = "lab.step10", name = "enabled", havingValue = "true")
public class Step10Controller {

    @PostMapping("/buggy/produce-consume")
    public StepResponse produceConsumeBuggy() throws InterruptedException {
        long start = System.currentTimeMillis();
        // ArrayList chỉ an toàn khi một thread sở hữu nó, hoặc mọi truy cập đã được khóa bên ngoài.
        // Ở đây producer add và consumer remove đồng thời nên cố tình sai để thấy thiếu contract.
        List<Integer> shared = new ArrayList<>();
        // CountDownLatch(2) vì có đúng 2 worker: producer và consumer. Request thread await latch này
        // để biết demo đã xong hay bị kẹt. Dùng latch khi một thread cần chờ N task con kết thúc một lần.
        CountDownLatch done = new CountDownLatch(2);

        // Producer tạo item giả lập id order từ 0..999 và ghi vào shared list.
        Thread producer = new Thread(() -> {
            for (int i = 0; i < 1_000; i++) {
                shared.add(i); // BUGGY: ArrayList không thread-safe.
            }
            done.countDown();
        }, "step10-buggy-producer");
        // Consumer đọc item từ cùng shared list. Không có lock nên isEmpty/remove không atomic với add.
        Thread consumer = new Thread(() -> {
            int consumed = 0;
            while (consumed < 1_000) {
                if (!shared.isEmpty()) {
                    // remove(0) đồng thời với add() có thể race, throw exception hoặc làm mất item.
                    shared.remove(0);
                    consumed++;
                }
            }
            done.countDown();
        }, "step10-buggy-consumer");

        producer.start();
        consumer.start();
        // Deadline tránh simulator treo nếu consumer bị kẹt vì race.
        boolean completed = done.await(800, TimeUnit.MILLISECONDS);
        return StepResponse.of("step10", "buggy", start, Map.of(
                "completedWithinDeadline", completed,
                "remaining", shared.size(),
                "contract", "ArrayList không hứa an toàn khi nhiều thread add/remove đồng thời",
                "risk", "ArrayList shared có race/crash/mất task dưới tải thật"
        ));
    }

    @PostMapping("/fixed/produce-consume")
    public StepResponse produceConsumeFixed() throws InterruptedException {
        long start = System.currentTimeMillis();
        // BlockingQueue<Integer> là hàng đợi thread-safe nối producer và consumer.
        // Integer ở demo là id order giả; trong service thật thường là Order/Event object.
        // ArrayBlockingQueue<>(50) là queue bounded: nếu đủ 50 item, producer put() sẽ chờ,
        // tạo backpressure thay vì để memory phình vô hạn.
        BlockingQueue<Integer> queue = new ArrayBlockingQueue<>(50);
        // CountDownLatch(2) vẫn là chờ 2 worker kết thúc. Latch không thay thế queue; nó chỉ giúp
        // request thread biết producer/consumer đã dừng để trả response demo.
        CountDownLatch done = new CountDownLatch(2);
        // Poison pill là sentinel để consumer biết producer đã hết việc.
        // Chỉ dùng được khi có một giá trị chắc chắn không phải dữ liệu hợp lệ; ở đây id order không âm.
        int poison = -1;

        Thread producer = new Thread(() -> {
            try {
                for (int i = 0; i < 1_000; i++) {
                    queue.put(i); // FIXED: put block khi queue đầy, tạo backpressure.
                }
                queue.put(poison);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                done.countDown();
            }
        }, "step10-fixed-producer");
        Thread consumer = new Thread(() -> {
            try {
                while (queue.take() != poison) {
                    // take() block khi queue rỗng, không cần tự viết wait/notify.
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                done.countDown();
            }
        }, "step10-fixed-consumer");

        producer.start();
        consumer.start();
        boolean completed = done.await(2, TimeUnit.SECONDS);
        return StepResponse.of("step10", "fixed", start, Map.of(
                "completedWithinDeadline", completed,
                "queueCapacity", 50,
                "remaining", queue.size(),
                "contract", "BlockingQueue bảo đảm thread-safe put/take và visibility giữa producer/consumer",
                "lesson", "BlockingQueue gom wait/notify/backpressure vào API đúng sẵn"
        ));
    }
}
