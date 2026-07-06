package com.example.concurrencylab.step1;

import java.util.List;

/**
 * Response cho endpoint demo /api/step1/demo/thread-states — trả về danh sách các mốc quan sát
 * Thread.State thật, để verify bằng mắt (và qua console log) chuỗi trạng thái
 * NEW -> RUNNABLE -> TIMED_WAITING -> TERMINATED có thực sự diễn ra như context.md mô tả hay
 * không, thay vì chỉ đọc lý thuyết suông.
 */
public class ThreadStateDemoResponse {

    private final String threadName;
    private final List<String> observations;

    public ThreadStateDemoResponse(String threadName, List<String> observations) {
        this.threadName = threadName;
        this.observations = observations;
    }

    public String getThreadName() {
        return threadName;
    }

    public List<String> getObservations() {
        return observations;
    }
}
