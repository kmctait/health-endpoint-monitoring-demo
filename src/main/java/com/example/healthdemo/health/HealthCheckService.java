package com.example.healthdemo.health;

import com.example.healthdemo.config.HealthProperties;
import com.example.healthdemo.core.Dependency;
import com.example.healthdemo.core.DependencyCheck;
import com.example.healthdemo.core.HealthKind;
import com.example.healthdemo.core.HealthReport;
import com.example.healthdemo.core.HealthStatus;
import com.example.healthdemo.dependencies.DependencySimulator;
import jakarta.annotation.PreDestroy;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Runs shallow and deep health checks, aggregates dependency results, and
 * caches deep reports so repeated dashboard polling does not repeatedly hit
 * every dependency.
 */
@Service
public class HealthCheckService {

    private final DependencySimulator dependencies;
    private final StartupState startup;
    private final HealthProperties properties;
    private final ExecutorService checkExecutor = Executors.newVirtualThreadPerTaskExecutor();
    private final Object cacheLock = new Object();

    private HealthReport cachedDeep;
    private long cachedAtNanos;

    public HealthCheckService(
            DependencySimulator dependencies,
            StartupState startup,
            HealthProperties properties) {
        this.dependencies = dependencies;
        this.startup = startup;
        this.properties = properties;
    }

    @PreDestroy
    void stop() {
        checkExecutor.shutdownNow();
    }

    /** Liveness never touches downstream dependencies. */
    public HealthReport liveness() {
        long started = System.nanoTime();
        return report(HealthKind.LIVE, HealthStatus.UP, started, List.of(),
                "Process responded; no dependencies were checked", false, 0);
    }

    /** Startup reports STARTING until the initialization window finishes. */
    public HealthReport startupReport() {
        long started = System.nanoTime();
        HealthStatus status = startup.isReady() ? HealthStatus.UP : HealthStatus.STARTING;
        String summary = startup.isReady()
                ? "Initialization complete; the instance may receive traffic"
                : "Application is still initializing; defer traffic and do not restart the process";
        return report(HealthKind.STARTUP, status, started, List.of(), summary, false, 0);
    }

    /** Readiness checks only the dependencies required to serve requests. */
    public HealthReport readiness() {
        long started = System.nanoTime();
        if (!startup.isReady()) {
            return report(HealthKind.READY, HealthStatus.STARTING, started, List.of(),
                    "Application is still initializing", false, 0);
        }
        List<Dependency> required = Arrays.stream(Dependency.values())
                .filter(Dependency::required)
                .toList();
        List<DependencyCheck> checks = checkDependencies(required);
        HealthStatus status = aggregate(checks);
        return report(HealthKind.READY, status, started, checks, summarize(status, checks, false),
                false, 0);
    }

    /** Deep checks every dependency, including optional ones. */
    public HealthReport deep() {
        long started = System.nanoTime();
        if (!startup.isReady()) {
            return report(HealthKind.DEEP, HealthStatus.STARTING, started, List.of(),
                    "Application is still initializing", false, 0);
        }
        List<DependencyCheck> checks = checkDependencies(Arrays.asList(Dependency.values()));
        HealthStatus status = aggregate(checks);
        return report(HealthKind.DEEP, status, started, checks, summarize(status, checks, true),
                false, 0);
    }

    /**
     * Returns the cached deep report when it is still fresh. Callers can see
     * the cache age, which makes the staleness trade-off explicit.
     */
    public HealthReport cachedDeep() {
        long ttlMs = properties.getCacheTtlMs();
        synchronized (cacheLock) {
            if (!startup.isReady()) {
                return deep().withCache(false, 0, ttlMs).withKind(HealthKind.CACHED);
            }
            long now = System.nanoTime();
            if (cachedDeep != null && now - cachedAtNanos < TimeUnit.MILLISECONDS.toNanos(ttlMs)) {
                long ageMs = TimeUnit.NANOSECONDS.toMillis(now - cachedAtNanos);
                return cachedDeep.withCache(true, Math.max(0, ageMs), ttlMs)
                        .withKind(HealthKind.CACHED);
            }
        }
        return refreshCachedDeep(HealthKind.CACHED);
    }

    /** Forces a fresh deep check and replaces the cached report. */
    public HealthReport deepAndCache() {
        return refreshCachedDeep(HealthKind.DEEP);
    }

    private HealthReport refreshCachedDeep(HealthKind kind) {
        HealthReport fresh = deep();
        long ttlMs = properties.getCacheTtlMs();
        if (fresh.status() != HealthStatus.STARTING) {
            synchronized (cacheLock) {
                cachedDeep = fresh;
                cachedAtNanos = System.nanoTime();
            }
        }
        return fresh.withCache(false, 0, ttlMs).withKind(kind);
    }

    public void clearCache() {
        synchronized (cacheLock) {
            cachedDeep = null;
            cachedAtNanos = 0;
        }
    }

    public long cacheTtlMs() {
        return properties.getCacheTtlMs();
    }

    private List<DependencyCheck> checkDependencies(List<Dependency> selected) {
        List<Future<DependencyCheck>> futures = new ArrayList<>();
        List<Long> submittedAt = new ArrayList<>();
        for (Dependency dependency : selected) {
            futures.add(checkExecutor.submit(() -> dependencies.check(dependency)));
            submittedAt.add(System.nanoTime());
        }

        List<DependencyCheck> checks = new ArrayList<>();
        for (int index = 0; index < selected.size(); index++) {
            Dependency dependency = selected.get(index);
            Future<DependencyCheck> future = futures.get(index);
            long started = submittedAt.get(index);
            try {
                checks.add(future.get(properties.getCheckTimeoutMs(), TimeUnit.MILLISECONDS));
            } catch (TimeoutException timeout) {
                future.cancel(true);
                long latencyMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
                checks.add(new DependencyCheck(
                        dependency.id(),
                        dependency.displayName(),
                        dependency.required(),
                        HealthStatus.DOWN,
                        latencyMs,
                        properties.getCheckTimeoutMs(),
                        true,
                        "Timed out after " + properties.getCheckTimeoutMs()
                                + " ms; the probe was cancelled",
                        Instant.now()));
            } catch (ExecutionException failure) {
                long latencyMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
                Throwable cause = failure.getCause() == null ? failure : failure.getCause();
                checks.add(new DependencyCheck(
                        dependency.id(),
                        dependency.displayName(),
                        dependency.required(),
                        HealthStatus.DOWN,
                        latencyMs,
                        properties.getCheckTimeoutMs(),
                        false,
                        cause.getMessage() == null ? cause.getClass().getSimpleName() : cause.getMessage(),
                        Instant.now()));
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                future.cancel(true);
                checks.add(new DependencyCheck(
                        dependency.id(),
                        dependency.displayName(),
                        dependency.required(),
                        HealthStatus.DOWN,
                        TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started),
                        properties.getCheckTimeoutMs(),
                        true,
                        "Health check interrupted",
                        Instant.now()));
            }
        }
        return checks;
    }

    private HealthStatus aggregate(List<DependencyCheck> checks) {
        boolean requiredDown = checks.stream()
                .anyMatch(check -> check.required() && check.status() == HealthStatus.DOWN);
        if (requiredDown) {
            return HealthStatus.DOWN;
        }
        boolean degraded = checks.stream()
                .anyMatch(check -> check.status() == HealthStatus.DEGRADED
                        || (!check.required() && check.status() == HealthStatus.DOWN));
        return degraded ? HealthStatus.DEGRADED : HealthStatus.UP;
    }

    private String summarize(HealthStatus status, List<DependencyCheck> checks, boolean includeOptional) {
        int requiredFailures = (int) checks.stream()
                .filter(check -> check.required() && check.status() == HealthStatus.DOWN)
                .count();
        int optionalFailures = (int) checks.stream()
                .filter(check -> !check.required() && check.status() != HealthStatus.UP)
                .count();
        if (status == HealthStatus.DOWN) {
            return requiredFailures + " required dependency check(s) failed";
        }
        if (status == HealthStatus.DEGRADED) {
            if (optionalFailures > 0) {
                return "Required dependencies are available; "
                        + optionalFailures + " optional dependency check(s) degraded";
            }
            return "Dependencies responded slowly; the instance can still serve traffic";
        }
        return includeOptional
                ? "All required and optional dependencies are healthy"
                : "All required dependencies are healthy";
    }

    private HealthReport report(
            HealthKind kind,
            HealthStatus status,
            long startedNanos,
            List<DependencyCheck> checks,
            String summary,
            boolean cacheHit,
            long cacheAgeMs) {
        long durationMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedNanos);
        int requiredFailures = (int) checks.stream()
                .filter(check -> check.required() && check.status() == HealthStatus.DOWN)
                .count();
        int optionalFailures = (int) checks.stream()
                .filter(check -> !check.required() && check.status() != HealthStatus.UP)
                .count();
        return new HealthReport(
                kind,
                status,
                status.httpStatus(),
                Instant.now(),
                durationMs,
                startup.uptimeMs(),
                startup.isReady(),
                cacheHit,
                cacheAgeMs,
                properties.getCacheTtlMs(),
                List.copyOf(checks),
                summary,
                requiredFailures,
                optionalFailures);
    }

    public long checkTimeoutMs() {
        return properties.getCheckTimeoutMs();
    }

    public Duration startupWindow() {
        return Duration.ofMillis(startup.startupDelayMs());
    }
}
