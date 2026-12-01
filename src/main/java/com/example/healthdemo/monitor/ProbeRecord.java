package com.example.healthdemo.monitor;

import java.time.Instant;
import java.util.UUID;

/** One HTTP probe performed by the simulated external monitoring agent. */
public record ProbeRecord(
        UUID id,
        String endpoint,
        int httpStatus,
        String reportedStatus,
        long durationMs,
        boolean ok,
        boolean slow,
        Instant occurredAt,
        String detail) {
}
