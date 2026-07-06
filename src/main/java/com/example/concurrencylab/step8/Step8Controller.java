package com.example.concurrencylab.step8;

import com.example.concurrencylab.common.StepResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * STEP 8 - plan.md: "Task chạy async nhưng cần trả kết quả".
 *
 * >>> MỤC TIÊU HỌC & LOẠI MINH CHỨNG (xem đầy đủ trong ../plan.md) <<<
 * Loại: 🟢 ENABLER. Runnable chạy được việc nhưng không trả kết quả/exception có cấu trúc; Callable
 * + Future mở ra flow async có kết quả, timeout và exception propagation.
 * Học được gì: phân biệt "task chỉ chạy" với "task trả kết quả"; biết vì sao dùng holder shared
 * để lấy kết quả từ thread khác là smell trước khi học Future/CompletableFuture.
 * Giúp ích gì: mọi flow gọi API/query DB/background calculation cần trả kết quả cho caller đều cần
 * abstraction có contract rõ ràng thay vì tự truyền mutable state giữa thread.
 *
 * BUGGY: dùng Runnable nên phải truyền kết quả qua shared mutable holder.
 * FIXED: dùng Callable/Future để lấy kết quả và exception từ task.
 *
 * @ConditionalOnProperty: controller này chỉ được Spring đăng ký khi lab.step8.enabled=true
 * (profile "step8"). Chạy profile khác thì endpoint Step 8 trả 404 để số liệu không bị nhiễu.
 */
@RestController
@RequestMapping("/api/step8")
@ConditionalOnProperty(prefix = "lab.step8", name = "enabled", havingValue = "true")
public class Step8Controller {

    @PostMapping("/buggy/calculate")
    public StepResponse calculateBuggy() throws InterruptedException {
        long start = System.currentTimeMillis();
        // Holder mảng 1 phần tử là cách tự chế để thread con ghi kết quả cho thread cha.
        // Đây là smell: không có contract rõ về exception, cancel, timeout; dùng để thấy vì sao cần Future.
        String[] holder = new String[1];
        // Runnable không có return value, nên demo phải ghi kết quả vào holder bên ngoài.
        Thread thread = new Thread(() -> holder[0] = "ORDER-READY", "step8-raw-thread");
        thread.start();
        // join chỉ biết thread đã xong; kết quả/exception vẫn phải lấy qua cơ chế tự chế.
        thread.join();
        return StepResponse.of("step8", "buggy", start, Map.of(
                "result", holder[0],
                "sharedMutableHolder", true,
                "exceptionPropagation", "không có contract tự nhiên; phải tự bắt và lưu exception nếu cần",
                "problem", "Runnable không có return value nên phải dùng holder shared dễ sai"
        ));
    }

    @PostMapping("/fixed/calculate")
    public StepResponse calculateFixed() throws ExecutionException, InterruptedException {
        long start = System.currentTimeMillis();
        try (var executor = Executors.newSingleThreadExecutor()) {
            // Executor 1 thread là đủ vì demo chỉ chạy 1 task async. Dùng pool nhỏ để tránh tạo raw Thread.
            // Callable có return value; dùng khi task async cần trả business result hoặc ném exception.
            Callable<String> task = () -> "ORDER-READY";
            // Future<String> là "phiếu hẹn" cho kết quả String trong tương lai.
            // future.get() sẽ block caller cho tới khi task xong và wrap exception thành ExecutionException.
            Future<String> future = executor.submit(task);
            return StepResponse.of("step8", "fixed", start, Map.of(
                    "result", future.get(),
                    "sharedMutableHolder", false,
                    "exceptionPropagation", "future.get() ném ExecutionException nếu task fail",
                    "benefit", "Callable/Future trả kết quả có cấu trúc"
            ));
        }
    }
}
