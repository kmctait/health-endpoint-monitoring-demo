package com.example.healthdemo.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "monitor")
public class MonitorProperties {

    /** Whether the simulated external monitoring agent runs on a schedule. */
    private boolean enabled = true;

    /** Delay between probe cycles. */
    private long intervalMs = 3500;

    /** Delay before the first probe after the application starts. */
    private long initialDelayMs = 2800;

    /** Consecutive failed probes before the agent raises an alert. */
    private int failureThreshold = 2;

    /** Probe duration above this is flagged slow by the agent. */
    private long latencyThresholdMs = 700;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public long getIntervalMs() {
        return intervalMs;
    }

    public void setIntervalMs(long intervalMs) {
        this.intervalMs = intervalMs;
    }

    public long getInitialDelayMs() {
        return initialDelayMs;
    }

    public void setInitialDelayMs(long initialDelayMs) {
        this.initialDelayMs = initialDelayMs;
    }

    public int getFailureThreshold() {
        return failureThreshold;
    }

    public void setFailureThreshold(int failureThreshold) {
        this.failureThreshold = failureThreshold;
    }

    public long getLatencyThresholdMs() {
        return latencyThresholdMs;
    }

    public void setLatencyThresholdMs(long latencyThresholdMs) {
        this.latencyThresholdMs = latencyThresholdMs;
    }
}
