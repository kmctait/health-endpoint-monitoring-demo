package com.example.healthdemo.dependencies;

import com.example.healthdemo.config.HealthProperties;
import com.example.healthdemo.core.Dependency;
import com.example.healthdemo.core.DependencyCheck;
import com.example.healthdemo.core.DependencyMode;
import com.example.healthdemo.core.DependencyView;
import com.example.healthdemo.core.HealthStatus;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Simulates downstream dependencies. The health checker calls this from worker
 * threads with a timeout, so a SLOW dependency demonstrates bounded probes and
 * a DOWN dependency demonstrates failing checks.
 */
@Component
public class DependencySimulator {

    private final HealthProperties properties;
    private final Map<Dependency, AtomicReference<DependencyMode>> modes = new ConcurrentHashMap<>();

    public DependencySimulator(HealthProperties properties) {
        this.properties = properties;
        Arrays.stream(Dependency.values()).forEach(dependency ->
                modes.put(dependency, new AtomicReference<>(DependencyMode.UP)));
    }

    public DependencyMode mode(Dependency dependency) {
        return modes.get(dependency).get();
    }

    public void setMode(Dependency dependency, DependencyMode mode) {
        modes.get(dependency).set(mode);
    }

    public Optional<Dependency> find(String id) {
        return Dependency.fromId(id);
    }

    public void reset() {
        Arrays.stream(Dependency.values()).forEach(dependency ->
                modes.get(dependency).set(DependencyMode.UP));
    }

    public List<DependencyView> views() {
        return Arrays.stream(Dependency.values())
                .map(dependency -> new DependencyView(
                        dependency.id(),
                        dependency.displayName(),
                        dependency.required(),
                        mode(dependency),
                        properties.getBaseLatencyMs(),
                        properties.getSlowLatencyMs(),
                        properties.getCheckTimeoutMs(),
                        properties.getDegradedLatencyMs(),
                        dependency.description()))
                .toList();
    }

    /**
     * Performs one simulated check. A DOWN dependency returns quickly with a
     * failure. A SLOW dependency sleeps for longer than the configured timeout;
     * the health service cancels it and records a timeout.
     */
    public DependencyCheck check(Dependency dependency) {
        DependencyMode mode = mode(dependency);
        Instant checkedAt = Instant.now();
        long started = System.nanoTime();

        if (mode == DependencyMode.DOWN) {
            sleep(Math.min(properties.getBaseLatencyMs(), 25));
            return result(dependency, HealthStatus.DOWN, started, checkedAt, false,
                    "Simulated connection refused by " + dependency.displayName());
        }

        long delay = mode == DependencyMode.SLOW
                ? properties.getSlowLatencyMs()
                : properties.getBaseLatencyMs();

        try {
            Thread.sleep(delay);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return result(dependency, HealthStatus.DOWN, started, checkedAt, true,
                    "Check was interrupted or cancelled");
        }

        long latencyMs = elapsedMs(started);
        if (mode == DependencyMode.SLOW && latencyMs >= properties.getDegradedLatencyMs()) {
            return result(dependency, HealthStatus.DEGRADED, started, checkedAt, false,
                    "Responded in " + latencyMs + " ms (slow threshold "
                            + properties.getDegradedLatencyMs() + " ms)");
        }
        return result(dependency, HealthStatus.UP, started, checkedAt, false, "OK");
    }

    private DependencyCheck result(
            Dependency dependency,
            HealthStatus status,
            long started,
            Instant checkedAt,
            boolean timedOut,
            String detail) {
        return new DependencyCheck(
                dependency.id(),
                dependency.displayName(),
                dependency.required(),
                status,
                elapsedMs(started),
                properties.getCheckTimeoutMs(),
                timedOut,
                detail,
                checkedAt);
    }

    private static void sleep(long millis) {
        if (millis <= 0) {
            return;
        }
        try {
            Thread.sleep(millis);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private static long elapsedMs(long startedNanos) {
        return (System.nanoTime() - startedNanos) / 1_000_000;
    }
}
