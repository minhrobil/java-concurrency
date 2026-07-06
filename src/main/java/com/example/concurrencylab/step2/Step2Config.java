package com.example.concurrencylab.step2;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Pool thread cố định (bounded), dùng CHUNG cho mọi request tại endpoint FIXED của Step 2.
 * Dù có bao nhiêu HTTP request đồng thời gửi tới, tối đa chỉ {@code POOL_SIZE} OS thread
 * được dùng để chạy các tác vụ reserveInventory/chargePayment - request thừa chỉ phải CHỜ
 * trong hàng đợi (queue) của executor thay vì tạo thêm raw thread mới không giới hạn
 * (xem Step2Controller để so sánh với bản BUGGY).
 *
 * @ConditionalOnProperty: cả class Configuration này (và bean step2Executor bên trong) CHỈ
 * được Spring tạo khi lab.step2.enabled=true (bật qua profile "step2"). Nhờ vậy, khi đang
 * chạy app với profile step1 hoặc step3, 20 thread của pool này KHÔNG được tạo ra - không
 * tốn tài nguyên hệ điều hành một cách vô ích, và không ảnh hưởng tới phép đo thread count
 * của các step khác.
 */
@Configuration
@ConditionalOnProperty(prefix = "lab.step2", name = "enabled", havingValue = "true")
public class Step2Config {

    // POOL_SIZE là trần số OS thread cho nhóm việc Step 2. Chọn 20 để thấy rõ "có giới hạn",
    // không phải con số production mặc định; thực tế phải chọn theo CPU, downstream, latency và tải đo được.
    private static final int POOL_SIZE = 20;

    // Bean này được Spring quản lý vòng đời: destroyMethod="shutdown" đảm bảo pool được
    // đóng đúng cách (shutdown()) khi ứng dụng dừng, tránh leak thread khi restart/redeploy
    @Bean(name = "step2Executor", destroyMethod = "shutdown")
    public ExecutorService step2Executor() {
        // newFixedThreadPool giới hạn số worker thread, nhưng queue phía sau là unbounded.
        // Ở Step 2 ta dùng để học "đừng tạo raw Thread vô hạn"; Step 9 sẽ giải thích vì sao
        // production thường cần ThreadPoolExecutor có queue capacity/rejection rõ ràng hơn.
        return Executors.newFixedThreadPool(POOL_SIZE);
    }
}
