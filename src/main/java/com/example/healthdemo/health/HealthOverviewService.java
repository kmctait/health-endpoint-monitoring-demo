package com.example.healthdemo.health;

import com.example.healthdemo.core.HealthOverview;
import com.example.healthdemo.demo.DemoScenario;
import com.example.healthdemo.demo.DemoScenarioInfo;
import com.example.healthdemo.dependencies.DependencySimulator;
import com.example.healthdemo.monitor.MonitoringAgent;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Arrays;

/** Assembles the single snapshot consumed by the dashboard. */
@Service
public class HealthOverviewService {

    private final HealthCheckService health;
    private final DependencySimulator dependencies;
    private final MonitoringAgent monitor;
    private final StartupState startup;

    public HealthOverviewService(
            HealthCheckService health,
            DependencySimulator dependencies,
            MonitoringAgent monitor,
            StartupState startup) {
        this.health = health;
        this.dependencies = dependencies;
        this.monitor = monitor;
        this.startup = startup;
    }

    public HealthOverview overview() {
        return new HealthOverview(
                Instant.now(),
                health.liveness(),
                health.readiness(),
                health.startupReport(),
                health.cachedDeep(),
                dependencies.views(),
                monitor.snapshot(),
                Arrays.stream(DemoScenario.values()).map(DemoScenarioInfo::from).toList(),
                health.cacheTtlMs(),
                health.checkTimeoutMs(),
                startup.startupDelayMs());
    }
}
