package com.zood.cex.matching.engine;

import java.time.Instant;
import java.util.List;

public record SymbolEngineStats(
        String symbol,
        boolean running,
        String healthStatus,
        List<String> healthReasons,
        String workerThreadName,
        int queueSize,
        int queueCapacity,
        int remainingQueueCapacity,
        int queueUtilizationBps,
        int maxObservedQueueSize,
        long submittedTasks,
        long processedTasks,
        long rejectedTasks,
        long failedTasks,
        long lastTaskDurationMicros,
        long averageTaskDurationMicros,
        long maxTaskDurationMicros,
        long p50TaskDurationMicros,
        long p95TaskDurationMicros,
        long p99TaskDurationMicros,
        Instant startedAt,
        Instant lastProcessedAt,
        String lastFailureMessage
) {
}
