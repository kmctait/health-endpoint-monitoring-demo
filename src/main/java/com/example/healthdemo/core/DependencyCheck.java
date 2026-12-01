package com.example.healthdemo.core;

import java.time.Instant;

/** Result of checking one dependency. */
public record DependencyCheck(
        String id,
        String name,
        boolean required,
        HealthStatus status,
        long latencyMs,
        long timeoutMs,
        boolean timedOut,
        String detail,
        Instant checkedAt) {
}
