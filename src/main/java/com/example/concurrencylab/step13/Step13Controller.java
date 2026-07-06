package com.example.concurrencylab.step13;

import com.example.concurrencylab.common.StepResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;

/**
 * STEP 13 - plan.md: "HashMap bị lỗi khi nhiều thread dùng chung".
 *
 * >>> MỤC TIÊU HỌC & LOẠI MINH CHỨNG (xem đầy đủ trong ../plan.md) <<<
 * Loại: 🔴 BUG THẬT. HashMap không thread-safe; nhiều thread get/put cùng key có thể mất update
 * thật mà không có exception nào báo trước. ConcurrentHashMap cung cấp operation atomic theo key.
 * Học được gì: collection thread-safe không chỉ là "không crash"; phải dùng đúng atomic method
 * như merge/compute thay vì tự tách get rồi put.
 * Giúp ích gì: cache/counter/index dùng chung trong backend rất dễ bị sai số nếu update bằng
 * HashMap thường dưới request đồng thời.
 *
 * BUGGY: nhiều thread update HashMap thường.
 * FIXED: dùng ConcurrentHashMap.merge để update atomic.
 *
 * @ConditionalOnProperty: controller này chỉ được Spring đăng ký khi lab.step13.enabled=true
 * (profile "step13"). Chạy profile khác thì endpoint Step 13 trả 404 để số liệu không bị nhiễu.
 */
@RestController
@RequestMapping("/api/step13")
@ConditionalOnProperty(prefix = "lab.step13", name = "enabled", havingValue = "true")
public class Step13Controller {

    @PostMapping("/buggy/count-product")
    public StepResponse countBuggy() throws InterruptedException {
        long start = System.currentTimeMillis();
        // HashMap thường chỉ dùng khi có một thread sở hữu map, hoặc toàn bộ access đã được khóa.
        // Ở đây nhiều thread cùng update để cố tình tạo lost update.
        Map<String, Integer> map = new HashMap<>();
        CountDownLatch done = runCounters(() -> {
            // BUGGY: read và write tách rời, nhiều thread có thể cùng đọc một giá trị cũ.
            int current = map.getOrDefault("apple", 0);
            Thread.yield(); // Chủ đích nới rộng race window giữa read và write.
            map.put("apple", current + 1);
        });
        done.await();
        int actual = map.getOrDefault("apple", 0);
        return StepResponse.of("step13", "buggy", start, Map.of(
                "expected", 20_000,
                "actual", actual,
                "lostUpdates", 20_000 - actual,
                "threads", 8,
                "iterationsPerThread", 2_500,
                "bugMechanism", "getOrDefault + put không atomic"
        ));
    }

    @PostMapping("/fixed/count-product")
    public StepResponse countFixed() throws InterruptedException {
        long start = System.currentTimeMillis();
        // ConcurrentHashMap bảo vệ cấu trúc map khi nhiều thread truy cập.
        // Muốn update đúng vẫn phải dùng operation atomic như merge/compute, không tự get rồi put.
        ConcurrentHashMap<String, Integer> map = new ConcurrentHashMap<>();
        // merge chạy update theo contract atomic của ConcurrentHashMap cho key apple.
        CountDownLatch done = runCounters(() -> map.merge("apple", 1, Integer::sum));
        done.await();
        int actual = map.getOrDefault("apple", 0);
        return StepResponse.of("step13", "fixed", start, Map.of(
                "expected", 20_000,
                "actual", actual,
                "lostUpdates", 20_000 - actual,
                "threads", 8,
                "iterationsPerThread", 2_500,
                "fixMechanism", "ConcurrentHashMap.merge atomic theo key"
        ));
    }

    private static CountDownLatch runCounters(Runnable action) {
        // 8 thread * 2_500 lần = 20_000 expected update, đủ lớn để lost update lộ rõ.
        int threads = 8;
        int iterationsPerThread = 2_500;
        // CountDownLatch(threads) giúp caller chờ đúng số worker counter kết thúc.
        // Dùng latch cho "chờ N việc xong một lần"; nếu cần tái sử dụng vòng sau thì dùng Barrier/Phaser.
        CountDownLatch done = new CountDownLatch(threads);
        for (int i = 0; i < threads; i++) {
            Thread thread = new Thread(() -> {
                for (int j = 0; j < iterationsPerThread; j++) {
                    action.run();
                }
                done.countDown();
            }, "step13-counter-" + i);
            thread.start();
        }
        return done;
    }
}
