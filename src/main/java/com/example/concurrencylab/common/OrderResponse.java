package com.example.concurrencylab.common;

/**
 * Response chung cho mọi endpoint step, giúp simulator đo được latency và
 * biết thread nào đã xử lý request (phục vụ việc quan sát/so sánh buggy vs fixed).
 */
public class OrderResponse {

    private final String orderId;          // ID giả lập cho đơn hàng, dùng để phân biệt các request
    private final long elapsedMillis;       // Thời gian xử lý thực tế của request này (ms)
    private final String handledByThread;   // Tên thread đã xử lý request, kèm thông tin phụ (peakInFlight, liveThreads...)

    public OrderResponse(String orderId, long elapsedMillis, String handledByThread) {
        this.orderId = orderId;
        this.elapsedMillis = elapsedMillis;
        this.handledByThread = handledByThread;
    }

    public String getOrderId() {
        return orderId;
    }

    public long getElapsedMillis() {
        return elapsedMillis;
    }

    public String getHandledByThread() {
        return handledByThread;
    }
}
