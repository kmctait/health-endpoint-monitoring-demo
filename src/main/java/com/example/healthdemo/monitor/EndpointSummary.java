package com.example.healthdemo.monitor;

import java.time.Instant;

/** Agent-side analysis of one endpoint over the current observation window. */
public record EndpointSummary(
        String endpoint,
        String lastStatus,
        int lastHttpStatus,
        long lastDurationMs,
        int consecutiveFailures,
        boolean alerting,
        double successRate,
        long averageLatencyMs,
        Instant lastProbedAt,
        boolean lastSlow) {
}
