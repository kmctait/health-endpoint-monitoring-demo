package com.example.healthdemo.core;

/**
 * Aggregated health status. UP and DEGRADED are acceptable for traffic;
 * DOWN and STARTING must not receive user traffic.
 */
public enum HealthStatus {
    UP(200),
    DEGRADED(200),
    DOWN(503),
    STARTING(503);

    private final int httpStatus;

    HealthStatus(int httpStatus) {
        this.httpStatus = httpStatus;
    }

    public int httpStatus() {
        return httpStatus;
    }

    public boolean canServeTraffic() {
        return this == UP || this == DEGRADED;
    }
}
