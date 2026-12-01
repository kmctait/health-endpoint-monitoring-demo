package com.example.healthdemo.health;

import com.example.healthdemo.config.HealthProperties;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Simulates an application initialization window. Liveness is available
 * immediately, but startup/readiness probes return STARTING until the window
 * elapses. Restarting the window demonstrates startup probes and recovery.
 */
@Component
public class StartupState {

    private final long delayMs;
    private final Instant startedAt = Instant.now();
    private final AtomicBoolean ready = new AtomicBoolean(false);
    private final AtomicLong generation = new AtomicLong();
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "startup-window");
        thread.setDaemon(true);
        return thread;
    });

    private volatile Instant readyAt;

    public StartupState(HealthProperties properties) {
        this.delayMs = Math.max(0, properties.getStartupDelayMs());
    }

    @PostConstruct
    void init() {
        restart();
    }

    @PreDestroy
    void stop() {
        scheduler.shutdownNow();
    }

    /** Restarts the initialization window. A readiness probe will see STARTING. */
    public void restart() {
        ready.set(false);
        readyAt = null;
        long thisGeneration = generation.incrementAndGet();
        if (delayMs == 0) {
            markReady();
            return;
        }
        scheduler.schedule(() -> {
            if (generation.get() == thisGeneration) {
                markReady();
            }
        }, delayMs, TimeUnit.MILLISECONDS);
    }

    private void markReady() {
        readyAt = Instant.now();
        ready.set(true);
    }

    public boolean isReady() {
        return ready.get();
    }

    public boolean awaitReady(Duration timeout) {
        long deadline = System.nanoTime() + timeout.toNanos();
        while (System.nanoTime() < deadline) {
            if (ready.get()) {
                return true;
            }
            try {
                Thread.sleep(10);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return ready.get();
    }

    public long uptimeMs() {
        return Duration.between(startedAt, Instant.now()).toMillis();
    }

    public Instant startedAt() {
        return startedAt;
    }

    public Instant readyAt() {
        return readyAt;
    }

    public long startupDelayMs() {
        return delayMs;
    }
}
