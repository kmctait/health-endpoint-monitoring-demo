package com.example.healthdemo.core;

import com.example.healthdemo.demo.DemoScenarioInfo;
import com.example.healthdemo.monitor.MonitorSnapshot;

import java.time.Instant;
import java.util.List;

/** Everything the dashboard needs in one poll. */
public record HealthOverview(
        Instant now,
        HealthReport liveness,
        HealthReport readiness,
        HealthReport startup,
        HealthReport cachedDeep,
        List<DependencyView> dependencies,
        MonitorSnapshot monitor,
        List<DemoScenarioInfo> scenarios,
        long cacheTtlMs,
        long checkTimeoutMs,
        long startupDelayMs) {
}
