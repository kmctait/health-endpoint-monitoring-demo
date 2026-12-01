package com.example.healthdemo.monitor;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Snapshot of the monitoring agent's observations and alert state. */
public record MonitorSnapshot(
        boolean enabled,
        long intervalMs,
        int failureThreshold,
        long latencyThresholdMs,
        Instant lastProbeAt,
        long totalProbes,
        long failedProbes,
        double availabilityPercent,
        boolean alerting,
        boolean selfTestOk,
        UUID lastPingNonce,
        List<EndpointSummary> endpoints,
        List<ProbeRecord> recent) {
}
