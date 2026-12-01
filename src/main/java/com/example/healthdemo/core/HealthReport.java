package com.example.healthdemo.core;

import java.time.Instant;
import java.util.List;

/**
 * Response body for every /healthz endpoint. The HTTP status is included so
 * monitoring tools can be tested without parsing the body.
 */
public record HealthReport(
        HealthKind kind,
        HealthStatus status,
        int httpStatus,
        Instant generatedAt,
        long durationMs,
        long uptimeMs,
        boolean startupReady,
        boolean cacheHit,
        long cacheAgeMs,
        long cacheTtlMs,
        List<DependencyCheck> checks,
        String summary,
        int requiredFailures,
        int optionalFailures) {

    public HealthReport withCache(boolean hit, long ageMs, long ttlMs) {
        return new HealthReport(
                kind,
                status,
                httpStatus,
                generatedAt,
                durationMs,
                uptimeMs,
                startupReady,
                hit,
                ageMs,
                ttlMs,
                checks,
                summary,
                requiredFailures,
                optionalFailures);
    }

    public HealthReport withKind(HealthKind nextKind) {
        return new HealthReport(
                nextKind,
                status,
                httpStatus,
                generatedAt,
                durationMs,
                uptimeMs,
                startupReady,
                cacheHit,
                cacheAgeMs,
                cacheTtlMs,
                checks,
                summary,
                requiredFailures,
                optionalFailures);
    }
}
