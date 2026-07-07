package com.example.concurrencylab.common;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.apache.coyote.AbstractProtocol;
import org.apache.tomcat.util.threads.ThreadPoolExecutor;
import org.springframework.boot.web.embedded.tomcat.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.Executor;

/**
 * Diagnostic để nhìn vào Tomcat executor.
 *
 * Thread dump chỉ cho thấy request đã được gán vào HTTP worker thread. Class này đọc trực tiếp
 * executor của Tomcat để thấy thêm số request/task đang nằm trong queue trước khi có worker xử lý.
 */
@Component
public class TomcatDiagnostics implements WebServerFactoryCustomizer<TomcatServletWebServerFactory> {

    // ProtocolHandler được Tomcat tạo khi start connector; giữ reference để endpoint đọc metric live.
    private volatile AbstractProtocol<?> protocol;

    public TomcatDiagnostics(MeterRegistry meterRegistry) {
        // Các gauge này giúp Grafana thấy phần "đang xử lý" và "đang chờ trong Tomcat queue".
        Gauge.builder("lab_tomcat_worker_active", this, TomcatDiagnostics::activeWorkerThreads)
                .description("Số Tomcat worker thread đang bận xử lý task")
                .register(meterRegistry);
        Gauge.builder("lab_tomcat_worker_pool_size", this, TomcatDiagnostics::poolSize)
                .description("Số Tomcat worker thread hiện đang tồn tại")
                .register(meterRegistry);
        Gauge.builder("lab_tomcat_worker_largest_pool_size", this, TomcatDiagnostics::largestPoolSize)
                .description("Pool size lớn nhất Tomcat từng tạo từ khi app start")
                .register(meterRegistry);
        Gauge.builder("lab_tomcat_queue_size", this, TomcatDiagnostics::queuedTasks)
                .description("Số task đang chờ trong queue của Tomcat executor")
                .register(meterRegistry);
        Gauge.builder("lab_tomcat_submitted_tasks", this, TomcatDiagnostics::submittedCount)
                .description("Số task đã submit nhưng chưa completed theo Tomcat executor")
                .register(meterRegistry);
        Gauge.builder("lab_tomcat_completed_tasks", this, TomcatDiagnostics::completedTaskCount)
                .description("Tổng số task Tomcat executor đã xử lý xong")
                .register(meterRegistry);
        Gauge.builder("lab_tomcat_current_connections", this, TomcatDiagnostics::currentConnections)
                .description("Số connection hiện tại theo Tomcat protocol")
                .register(meterRegistry);
        Gauge.builder("lab_tomcat_max_threads", this, TomcatDiagnostics::maxThreads)
                .description("Cấu hình maxThreads của Tomcat connector")
                .register(meterRegistry);
        Gauge.builder("lab_tomcat_max_connections", this, TomcatDiagnostics::maxConnections)
                .description("Cấu hình maxConnections của Tomcat connector")
                .register(meterRegistry);
        Gauge.builder("lab_tomcat_accept_count", this, TomcatDiagnostics::acceptCount)
                .description("Cấu hình acceptCount của Tomcat connector")
                .register(meterRegistry);
    }

    @Override
    public void customize(TomcatServletWebServerFactory factory) {
        // Connector customizer chạy trong quá trình Tomcat khởi tạo connector HTTP.
        factory.addConnectorCustomizers(connector -> {
            if (connector.getProtocolHandler() instanceof AbstractProtocol<?> abstractProtocol) {
                protocol = abstractProtocol;
            }
        });
    }

    public Map<String, Object> snapshot() {
        if (protocol == null) {
            return Map.of("ready", false, "reason", "Tomcat protocol chưa sẵn sàng");
        }

        Executor executor = protocol.getExecutor(); // executor xử lý request của connector hiện tại
        if (executor instanceof ThreadPoolExecutor tomcatExecutor) {
            return Map.ofEntries(
                    Map.entry("ready", true),
                    Map.entry("executorType", executor.getClass().getName()),
                    Map.entry("activeWorkerThreads", tomcatExecutor.getActiveCount()),
                    Map.entry("queuedTasks", tomcatExecutor.getQueue().size()),
                    Map.entry("poolSize", tomcatExecutor.getPoolSize()),
                    Map.entry("largestPoolSize", tomcatExecutor.getLargestPoolSize()),
                    Map.entry("completedTaskCount", tomcatExecutor.getCompletedTaskCount()),
                    Map.entry("submittedCount", tomcatExecutor.getSubmittedCount()),
                    Map.entry("maxThreads", protocol.getMaxThreads()),
                    Map.entry("minSpareThreads", protocol.getMinSpareThreads()),
                    Map.entry("currentConnections", protocol.getConnectionCount()),
                    Map.entry("maxConnections", protocol.getMaxConnections()),
                    Map.entry("acceptCount", protocol.getAcceptCount()),
                    Map.entry("serverSideRejectedRequests", "Tomcat không expose counter reject đơn giản ở API này; xem autocannon errors/timeouts/non2xx")
            );
        }

        return Map.of(
                "ready", true,
                "executorType", executor == null ? "null" : executor.getClass().getName(),
                "reason", "Executor hiện tại không phải org.apache.tomcat.util.threads.ThreadPoolExecutor"
        );
    }

    private double activeWorkerThreads() {
        ThreadPoolExecutor executor = tomcatExecutor();
        return executor == null ? 0 : executor.getActiveCount();
    }

    private double poolSize() {
        ThreadPoolExecutor executor = tomcatExecutor();
        return executor == null ? 0 : executor.getPoolSize();
    }

    private double largestPoolSize() {
        ThreadPoolExecutor executor = tomcatExecutor();
        return executor == null ? 0 : executor.getLargestPoolSize();
    }

    private double queuedTasks() {
        ThreadPoolExecutor executor = tomcatExecutor();
        return executor == null ? 0 : executor.getQueue().size();
    }

    private double submittedCount() {
        ThreadPoolExecutor executor = tomcatExecutor();
        return executor == null ? 0 : executor.getSubmittedCount();
    }

    private double completedTaskCount() {
        ThreadPoolExecutor executor = tomcatExecutor();
        return executor == null ? 0 : executor.getCompletedTaskCount();
    }

    private double currentConnections() {
        AbstractProtocol<?> currentProtocol = protocol;
        return currentProtocol == null ? 0 : currentProtocol.getConnectionCount();
    }

    private double maxThreads() {
        AbstractProtocol<?> currentProtocol = protocol;
        return currentProtocol == null ? 0 : currentProtocol.getMaxThreads();
    }

    private double maxConnections() {
        AbstractProtocol<?> currentProtocol = protocol;
        return currentProtocol == null ? 0 : currentProtocol.getMaxConnections();
    }

    private double acceptCount() {
        AbstractProtocol<?> currentProtocol = protocol;
        return currentProtocol == null ? 0 : currentProtocol.getAcceptCount();
    }

    private ThreadPoolExecutor tomcatExecutor() {
        AbstractProtocol<?> currentProtocol = protocol;
        if (currentProtocol == null) {
            return null;
        }
        Executor executor = currentProtocol.getExecutor();
        return executor instanceof ThreadPoolExecutor tomcatExecutor ? tomcatExecutor : null;
    }
}
