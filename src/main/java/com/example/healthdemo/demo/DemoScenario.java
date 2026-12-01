package com.example.healthdemo.demo;

/** One-click demonstrations of the health-monitoring behaviours. */
public enum DemoScenario {

    REQUIRED_DEPENDENCY_DOWN(
            "required-dependency-down",
            "Required dependency outage",
            "Take the database down. Liveness stays UP while readiness and deep checks return 503; recovery restores traffic."),

    OPTIONAL_DEPENDENCY_DOWN(
            "optional-dependency-down",
            "Optional dependency outage",
            "Take the payment provider down. Readiness stays UP and deep checks report DEGRADED with HTTP 200, so the instance stays in rotation."),

    SLOW_DEPENDENCY_TIMEOUT(
            "slow-dependency-timeout",
            "Slow dependency is bounded",
            "Make the cache respond slower than the probe timeout. Readiness must fail quickly instead of hanging or cascading."),

    CACHED_STATUS_STALENESS(
            "cached-status-staleness",
            "Cached status goes stale",
            "Cache a healthy deep report, break the database, then compare the cached read with a forced refresh."),

    STARTUP_GATE(
            "startup-gate",
            "Startup gate",
            "Restart the initialization window. Startup and readiness return STARTING/503, then recover without restarting the process."),

    RECOVERY(
            "recovery",
            "Outage and recovery",
            "Break a required and an optional dependency together, then restore everything and compare the deep checks.");

    private final String id;
    private final String label;
    private final String description;

    DemoScenario(String id, String label, String description) {
        this.id = id;
        this.label = label;
        this.description = description;
    }

    public String id() {
        return id;
    }

    public String label() {
        return label;
    }

    public String description() {
        return description;
    }

    public static DemoScenario fromId(String id) {
        for (DemoScenario scenario : values()) {
            if (scenario.id.equalsIgnoreCase(id) || scenario.name().equalsIgnoreCase(id)) {
                return scenario;
            }
        }
        throw new IllegalArgumentException("Unknown demo scenario: " + id);
    }
}
