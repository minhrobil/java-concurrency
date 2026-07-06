package com.example.concurrencylab.step7;

import com.example.concurrencylab.common.StepResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * STEP 7 - plan.md: "Hiểu vì sao volatile/synchronized hoạt động".
 *
 * >>> MỤC TIÊU HỌC & LOẠI MINH CHỨNG (xem đầy đủ trong ../plan.md) <<<
 * Loại: 🟢 LÝ THUYẾT NỀN TẢNG. Step này không cố tạo bug runtime ổn định, vì JMM/safe publication
 * là mô hình suy luận về visibility/ordering chứ không phải một endpoint luôn đỏ/xanh.
 * Học được gì: hiểu happens-before, this-escape, final field guarantee và các kênh publish object
 * an toàn như volatile reference, synchronized/Lock, BlockingQueue, ConcurrentHashMap.
 * Giúp ích gì: khi review code constructor/listener/cache config, biết phát hiện object bị publish
 * trước khi khởi tạo xong thay vì chỉ trông chờ stress test may mắn lộ bug.
 *
 * BUGGY: publish object khi constructor chưa hoàn tất là ví dụ this-escape.
 * FIXED: immutable object với final field, không this-escape, và publish qua kênh có happens-before.
 *
 * @ConditionalOnProperty: controller này chỉ được Spring đăng ký khi lab.step7.enabled=true
 * (profile "step7"). Chạy profile khác thì endpoint Step 7 trả 404 để số liệu không bị nhiễu.
 */
@RestController
@RequestMapping("/api/step7")
@ConditionalOnProperty(prefix = "lab.step7", name = "enabled", havingValue = "true")
public class Step7Controller {

    @PostMapping("/buggy/publish")
    public StepResponse publishBuggy() {
        long start = System.currentTimeMillis();
        return StepResponse.of("step7", "buggy", start, Map.of(
                "pattern", "this-escape",
                "risk", "Thread khác có thể thấy object nửa vời nếu reference thoát trước khi constructor xong",
                "example", "register(this) trong constructor trước khi mọi field được gán",
                "whyHardToTest", "Bug phụ thuộc timing/JIT; stress test không phải cách duy nhất để chứng minh sai",
                "reviewRule", "Không start thread/register listener/lưu this vào collection shared trong constructor"
        ));
    }

    @PostMapping("/fixed/publish")
    public StepResponse publishFixed() {
        long start = System.currentTimeMillis();
        // Record tự tạo immutable object với final field, không setter và không để this thoát trong constructor.
        ImmutableConfig config = new ImmutableConfig("loaded", 3);
        return StepResponse.of("step7", "fixed", start, Map.of(
                "value", config.value(),
                "version", config.version(),
                "safeBecause", "Object immutable dùng final field và không this-escape trong constructor",
                "safePublicationChannels", "volatile reference, synchronized/Lock, ConcurrentHashMap, BlockingQueue",
                "finalFieldNuance", "final field giúp visibility của field sau constructor, nhưng reference vẫn nên publish qua kênh rõ ràng"
        ));
    }

    private record ImmutableConfig(String value, int version) {
    }
}
