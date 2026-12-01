package com.example.healthdemo.demo;

import com.example.healthdemo.core.Dependency;
import com.example.healthdemo.core.DependencyCheck;
import com.example.healthdemo.core.DependencyMode;
import com.example.healthdemo.core.HealthReport;
import com.example.healthdemo.core.HealthStatus;
import com.example.healthdemo.dependencies.DependencySimulator;
import com.example.healthdemo.health.HealthCheckService;
import com.example.healthdemo.health.StartupState;
import com.example.healthdemo.monitor.MonitoringAgent;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Runs the dashboard scenarios and coordinates demo resets. */
@Service
public class DemoService {

    private final DependencySimulator dependencies;
    private final HealthCheckService health;
    private final StartupState startup;
    private final MonitoringAgent monitor;

    public DemoService(
            DependencySimulator dependencies,
            HealthCheckService health,
            StartupState startup,
            MonitoringAgent monitor) {
        this.dependencies = dependencies;
        this.health = health;
        this.startup = startup;
        this.monitor = monitor;
    }

    public DemoScenarioResult run(DemoScenario scenario) {
        return switch (scenario) {
            case REQUIRED_DEPENDENCY_DOWN -> requiredDependencyDown();
            case OPTIONAL_DEPENDENCY_DOWN -> optionalDependencyDown();
            case SLOW_DEPENDENCY_TIMEOUT -> slowDependencyTimeout();
            case CACHED_STATUS_STALENESS -> cachedStatusStaleness();
            case STARTUP_GATE -> startupGate();
            case RECOVERY -> recovery();
        };
    }

    private DemoScenarioResult requiredDependencyDown() {
        HealthReport readinessDown;
        HealthReport deepDown;
        try {
            dependencies.setMode(Dependency.DATABASE, DependencyMode.DOWN);
            readinessDown = health.readiness();
            deepDown = health.deep();
        } finally {
            dependencies.setMode(Dependency.DATABASE, DependencyMode.UP);
            health.clearCache();
        }
        HealthReport readinessUp = health.readiness();

        Map<String, Object> observations = new LinkedHashMap<>();
        observations.put("readinessWhileDown", reportSummary(readinessDown));
        observations.put("deepWhileDown", reportSummary(deepDown));
        observations.put("readinessAfterRecovery", reportSummary(readinessUp));

        String verdict = readinessDown.status() == HealthStatus.DOWN
                && readinessDown.httpStatus() == 503
                && readinessUp.status() == HealthStatus.UP
                ? "The database failure pulled readiness DOWN with HTTP 503 while liveness was unaffected. Restoring the database returned readiness to UP."
                : "Readiness did not react to the required dependency outage as expected.";
        return result(DemoScenario.REQUIRED_DEPENDENCY_DOWN, verdict, observations);
    }

    private DemoScenarioResult optionalDependencyDown() {
        HealthReport readiness;
        HealthReport deepDown;
        try {
            dependencies.setMode(Dependency.PAYMENT_API, DependencyMode.DOWN);
            readiness = health.readiness();
            deepDown = health.deep();
        } finally {
            dependencies.setMode(Dependency.PAYMENT_API, DependencyMode.UP);
            health.clearCache();
        }
        HealthReport deepUp = health.deep();

        Map<String, Object> observations = new LinkedHashMap<>();
        observations.put("readinessWhileOptionalDown", reportSummary(readiness));
        observations.put("deepWhileOptionalDown", reportSummary(deepDown));
        observations.put("deepAfterRecovery", reportSummary(deepUp));

        String verdict = readiness.status() == HealthStatus.UP
                && readiness.httpStatus() == 200
                && deepDown.status() == HealthStatus.DEGRADED
                && deepDown.httpStatus() == 200
                ? "The optional payment provider failed. Readiness stayed UP/200 because optional dependencies do not remove an instance; the deep check reported DEGRADED/200."
                : "The optional dependency did not degrade the deep check while keeping readiness available.";
        return result(DemoScenario.OPTIONAL_DEPENDENCY_DOWN, verdict, observations);
    }

    private DemoScenarioResult slowDependencyTimeout() {
        HealthReport readiness;
        HealthReport deep;
        try {
            dependencies.setMode(Dependency.CACHE, DependencyMode.SLOW);
            readiness = health.readiness();
            deep = health.deep();
        } finally {
            dependencies.setMode(Dependency.CACHE, DependencyMode.UP);
            health.clearCache();
        }

        Map<String, Object> observations = new LinkedHashMap<>();
        observations.put("readinessWithSlowCache", reportSummary(readiness));
        observations.put("deepWithSlowCache", reportSummary(deep));
        observations.put("configuredTimeoutMs", health.checkTimeoutMs());

        boolean timedOut = readiness.checks().stream()
                .anyMatch(check -> check.id().equals(Dependency.CACHE.id()) && check.timedOut());
        String verdict = timedOut && readiness.status() == HealthStatus.DOWN
                ? "The cache exceeded the probe timeout. Readiness failed in " + readiness.durationMs()
                        + " ms instead of waiting for the slow dependency, avoiding a cascading probe failure."
                : "The slow dependency was not reported as a timeout.";
        return result(DemoScenario.SLOW_DEPENDENCY_TIMEOUT, verdict, observations);
    }

    private DemoScenarioResult cachedStatusStaleness() {
        dependencies.reset();
        health.clearCache();
        try {
            HealthReport initial = health.deepAndCache();
            dependencies.setMode(Dependency.DATABASE, DependencyMode.DOWN);
            HealthReport stale = health.cachedDeep();
            health.clearCache();
            HealthReport fresh = health.cachedDeep();

            Map<String, Object> observations = new LinkedHashMap<>();
            observations.put("initialCachedDeep", reportSummary(initial));
            observations.put("cachedReadAfterDatabaseFailure", reportSummary(stale));
            observations.put("freshReadAfterCacheClear", reportSummary(fresh));
            observations.put("cacheTtlMs", health.cacheTtlMs());

            String verdict = initial.status() == HealthStatus.UP
                    && stale.status() == HealthStatus.UP
                    && stale.cacheHit()
                    && fresh.status() == HealthStatus.DOWN
                    && !fresh.cacheHit()
                    ? "The cached read stayed UP for the TTL even though the database was down. Clearing the cache exposed the failure immediately; size the TTL against your detection budget."
                    : "The cache staleness window was not observed as expected.";
            return result(DemoScenario.CACHED_STATUS_STALENESS, verdict, observations);
        } finally {
            dependencies.setMode(Dependency.DATABASE, DependencyMode.UP);
            health.clearCache();
        }
    }

    private DemoScenarioResult startupGate() {
        startup.restart();
        HealthReport startupStarting = health.startupReport();
        HealthReport readinessStarting = health.readiness();
        boolean recovered = startup.awaitReady(Duration.ofSeconds(10));
        HealthReport startupUp = health.startupReport();

        Map<String, Object> observations = new LinkedHashMap<>();
        observations.put("startupDuringInitialization", reportSummary(startupStarting));
        observations.put("readinessDuringInitialization", reportSummary(readinessStarting));
        observations.put("recovered", recovered);
        observations.put("startupAfterInitialization", reportSummary(startupUp));

        String verdict = startupStarting.status() == HealthStatus.STARTING
                && startupStarting.httpStatus() == 503
                && recovered
                && startupUp.status() == HealthStatus.UP
                ? "Startup returned STARTING/503 during the initialization window, then UP/200. The process stayed live and was not restarted."
                : "The startup gate did not transition from STARTING to UP as expected.";
        return result(DemoScenario.STARTUP_GATE, verdict, observations);
    }

    private DemoScenarioResult recovery() {
        HealthReport down;
        try {
            dependencies.setMode(Dependency.DATABASE, DependencyMode.DOWN);
            dependencies.setMode(Dependency.PAYMENT_API, DependencyMode.DOWN);
            health.clearCache();
            down = health.deep();
        } finally {
            dependencies.reset();
            health.clearCache();
        }
        HealthReport up = health.deep();

        Map<String, Object> observations = new LinkedHashMap<>();
        observations.put("deepDuringOutage", reportSummary(down));
        observations.put("deepAfterRecovery", reportSummary(up));

        String verdict = down.status() == HealthStatus.DOWN
                && up.status() == HealthStatus.UP
                ? "A required failure made the overall status DOWN while the optional failure was also visible. Restoring both dependencies returned the deep check to UP."
                : "The outage and recovery statuses did not match the expected transitions.";
        return result(DemoScenario.RECOVERY, verdict, observations);
    }

    public void reset() {
        dependencies.reset();
        health.clearCache();
        monitor.reset();
    }

    private DemoScenarioResult result(
            DemoScenario scenario,
            String verdict,
            Map<String, Object> observations) {
        return new DemoScenarioResult(scenario.id(), scenario.label(), verdict, observations);
    }

    private static Map<String, Object> reportSummary(HealthReport report) {
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("status", report.status());
        summary.put("httpStatus", report.httpStatus());
        summary.put("durationMs", report.durationMs());
        summary.put("cacheHit", report.cacheHit());
        summary.put("cacheAgeMs", report.cacheAgeMs());
        summary.put("requiredFailures", report.requiredFailures());
        summary.put("optionalFailures", report.optionalFailures());
        summary.put("summary", report.summary());
        List<Map<String, Object>> checks = report.checks().stream()
                .map(DemoService::checkSummary)
                .toList();
        summary.put("checks", checks);
        return summary;
    }

    private static Map<String, Object> checkSummary(DependencyCheck check) {
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("id", check.id());
        summary.put("required", check.required());
        summary.put("status", check.status());
        summary.put("latencyMs", check.latencyMs());
        summary.put("timedOut", check.timedOut());
        summary.put("detail", check.detail());
        return summary;
    }
}
