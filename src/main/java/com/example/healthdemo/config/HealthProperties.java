package com.example.healthdemo.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "health")
public class HealthProperties {

    /** How long the application reports STARTING before readiness turns UP. */
    private long startupDelayMs = 2000;

    /** Per-dependency timeout for readiness and deep probes. */
    private long checkTimeoutMs = 500;

    /** Simulated normal dependency latency. */
    private long baseLatencyMs = 20;

    /** Latency used by the SLOW mode; normally longer than the timeout. */
    private long slowLatencyMs = 1600;

    /** A completed check slower than this is DEGRADED. */
    private long degradedLatencyMs = 150;

    /** How long a cached deep-check result stays fresh. */
    private long cacheTtlMs = 7000;

    public long getStartupDelayMs() {
        return startupDelayMs;
    }

    public void setStartupDelayMs(long startupDelayMs) {
        this.startupDelayMs = startupDelayMs;
    }

    public long getCheckTimeoutMs() {
        return checkTimeoutMs;
    }

    public void setCheckTimeoutMs(long checkTimeoutMs) {
        this.checkTimeoutMs = checkTimeoutMs;
    }

    public long getBaseLatencyMs() {
        return baseLatencyMs;
    }

    public void setBaseLatencyMs(long baseLatencyMs) {
        this.baseLatencyMs = baseLatencyMs;
    }

    public long getSlowLatencyMs() {
        return slowLatencyMs;
    }

    public void setSlowLatencyMs(long slowLatencyMs) {
        this.slowLatencyMs = slowLatencyMs;
    }

    public long getDegradedLatencyMs() {
        return degradedLatencyMs;
    }

    public void setDegradedLatencyMs(long degradedLatencyMs) {
        this.degradedLatencyMs = degradedLatencyMs;
    }

    public long getCacheTtlMs() {
        return cacheTtlMs;
    }

    public void setCacheTtlMs(long cacheTtlMs) {
        this.cacheTtlMs = cacheTtlMs;
    }
}
