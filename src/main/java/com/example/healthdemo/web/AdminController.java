package com.example.healthdemo.web;

import com.example.healthdemo.core.Dependency;
import com.example.healthdemo.core.DependencyMode;
import com.example.healthdemo.core.DependencyView;
import com.example.healthdemo.core.HealthReport;
import com.example.healthdemo.demo.DemoService;
import com.example.healthdemo.dependencies.DependencySimulator;
import com.example.healthdemo.health.HealthCheckService;
import com.example.healthdemo.health.StartupState;
import com.example.healthdemo.monitor.MonitorSnapshot;
import com.example.healthdemo.monitor.MonitoringAgent;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Demo controls. These endpoints are how a presenter breaks and restores the
 * simulated dependencies without restarting the application.
 */
@RestController
@RequestMapping("/api/admin")
public class AdminController {

    private final DependencySimulator dependencies;
    private final HealthCheckService health;
    private final StartupState startup;
    private final MonitoringAgent monitor;
    private final DemoService demo;

    public AdminController(
            DependencySimulator dependencies,
            HealthCheckService health,
            StartupState startup,
            MonitoringAgent monitor,
            DemoService demo) {
        this.dependencies = dependencies;
        this.health = health;
        this.startup = startup;
        this.monitor = monitor;
        this.demo = demo;
    }

    /** Changes the simulated mode of one dependency: UP, SLOW, or DOWN. */
    @PostMapping("/dependencies/{id}")
    public DependencyView setMode(
            @PathVariable String id,
            @RequestBody Map<String, String> body) {
        Dependency dependency = dependencies.find(id)
                .orElseThrow(() -> new IllegalArgumentException("Unknown dependency: " + id));
        String modeValue = body.get("mode");
        if (modeValue == null || modeValue.isBlank()) {
            throw new IllegalArgumentException("Request body must contain a mode");
        }
        DependencyMode mode = parseMode(modeValue);
        dependencies.setMode(dependency, mode);
        // Deliberately do not clear the deep-check cache here: changing a
        // dependency must not silently invalidate the cached status, otherwise
        // the staleness behaviour cannot be observed from the dashboard.
        return dependencies.views().stream()
                .filter(view -> view.id().equals(dependency.id()))
                .findFirst()
                .orElseThrow();
    }

    @PostMapping("/cache/clear")
    public Map<String, Object> clearCache() {
        health.clearCache();
        return Map.of("cleared", true, "cacheTtlMs", health.cacheTtlMs());
    }

    /** Forces a fresh deep check and refreshes the cache. */
    @PostMapping("/health/deep")
    public HealthReport deep() {
        return health.deepAndCache();
    }

    /** Restarts the simulated initialization window. */
    @PostMapping("/startup/restart")
    public HealthReport restartStartup() {
        startup.restart();
        return health.startupReport();
    }

    /** Runs one monitoring-agent probe cycle immediately. */
    @PostMapping("/monitor/probe")
    public MonitorSnapshot probe() {
        return monitor.probeOnce();
    }

    @PostMapping("/monitor/reset")
    public MonitorSnapshot resetMonitor() {
        monitor.reset();
        return monitor.snapshot();
    }

    /** Restores every dependency to UP and clears caches and monitor history. */
    @PostMapping("/reset")
    public Map<String, Object> reset() {
        demo.reset();
        return Map.of("reset", true, "dependencies", dependencies.views());
    }

    private static DependencyMode parseMode(String value) {
        try {
            return DependencyMode.valueOf(value.trim().toUpperCase());
        } catch (IllegalArgumentException invalid) {
            throw new IllegalArgumentException(
                    "Unknown mode '" + value + "'. Use UP, SLOW, or DOWN.");
        }
    }
}
