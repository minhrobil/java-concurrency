package com.example.concurrencylab.common;

import java.util.Map;

/**
 * Response chung cho các step sau Step 4, giúp endpoint trả dữ liệu đo đạc nhất quán.
 */
public record StepResponse(
        String step,
        String mode,
        long elapsedMillis,
        String handledByThread,
        Map<String, Object> details
) {

    public static StepResponse of(String step, String mode, long startMillis, Map<String, Object> details) {
        return new StepResponse(
                step,
                mode,
                System.currentTimeMillis() - startMillis,
                Thread.currentThread().getName(),
                details
        );
    }
}
