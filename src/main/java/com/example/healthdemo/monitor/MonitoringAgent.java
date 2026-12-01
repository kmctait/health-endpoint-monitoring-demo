package com.example.healthdemo.monitor;

import com.example.healthdemo.config.MonitorProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * A simulated external monitoring tool. It calls the health endpoints over
 * HTTP, evaluates status codes and latency, tracks consecutive failures, and
 * raises an alert after the configured threshold. It also checks the ping
 * nonce to prove it is talking to the expected live application.
 */
@Component
public class MonitoringAgent {

    private static final Logger log = LoggerFactory.getLogger(MonitoringAgent.class);
    private static final List<String> ENDPOINTS = List.of(
            "/healthz/live",
            "/healthz/startup",
            "/healthz/ready",
            "/healthz/cached",
            "/healthz/ping");

    private final MonitorProperties properties;
    private final ObjectMapper objectMapper;
    private final int serverPort;
    private final HttpClient httpClient;
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "monitoring-agent");
        thread.setDaemon(true);
        return thread;
    });

    private final ConcurrentHashMap<String, EndpointState> endpointStates = new ConcurrentHashMap<>();
    private final Deque<ProbeRecord> recent = new ArrayDeque<>();
    private final AtomicLong totalProbes = new AtomicLong();
    private final AtomicLong failedProbes = new AtomicLong();
    private final AtomicBoolean probing = new AtomicBoolean(false);
    private final AtomicBoolean selfTestOk = new AtomicBoolean(true);

    private volatile Instant lastProbeAt;
    private volatile UUID lastPingNonce;

    public MonitoringAgent(
            MonitorProperties properties,
            ObjectMapper objectMapper,
            @Value("${server.port:8095}") int serverPort) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.serverPort = serverPort;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(1))
                .build();
        ENDPOINTS.forEach(endpoint -> endpointStates.put(endpoint, new EndpointState()));
    }

    @EventListener(ApplicationReadyEvent.class)
    public void start() {
        if (!properties.isEnabled()) {
            log.info("Monitoring agent is disabled");
            return;
        }
        scheduler.scheduleWithFixedDelay(
                this::scheduledProbe,
                Math.max(0, properties.getInitialDelayMs()),
                Math.max(500, properties.getIntervalMs()),
                TimeUnit.MILLISECONDS);
        log.info("Monitoring agent started: every {} ms against port {}",
                properties.getIntervalMs(), serverPort);
    }

    @PreDestroy
    void stop() {
        scheduler.shutdownNow();
    }

    private void scheduledProbe() {
        try {
            probeOnce();
        } catch (RuntimeException failure) {
            log.warn("Monitoring probe cycle failed: {}", failure.getMessage());
        }
    }

    /**
     * Runs one complete probe cycle. The admin endpoint calls this so a user
     * can trigger an immediate observation instead of waiting for the schedule.
     */
    public MonitorSnapshot probeOnce() {
        if (!probing.compareAndSet(false, true)) {
            return snapshot();
        }
        try {
            for (String endpoint : ENDPOINTS) {
                ProbeRecord record = probe(endpoint);
                endpointStates.get(endpoint).record(record);
                synchronized (recent) {
                    recent.addFirst(record);
                    while (recent.size() > 60) {
                        recent.removeLast();
                    }
                }
                totalProbes.incrementAndGet();
                if (!record.ok()) {
                    failedProbes.incrementAndGet();
                }
            }
            lastProbeAt = Instant.now();
            return snapshot();
        } finally {
            probing.set(false);
        }
    }

    private ProbeRecord probe(String endpoint) {
        String url = "http://localhost:" + serverPort + endpoint;
        long started = System.nanoTime();
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(3))
                    .header("Accept", "application/json")
                    .GET()
                    .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            long durationMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
            JsonNode body = response.body() == null || response.body().isBlank()
                    ? null
                    : objectMapper.readTree(response.body());
            String reportedStatus = body == null ? "UNKNOWN" : body.path("status").asText("UNKNOWN");
            boolean ok = response.statusCode() >= 200 && response.statusCode() < 300;
            boolean slow = durationMs > properties.getLatencyThresholdMs();
            String detail = "HTTP " + response.statusCode() + " in " + durationMs + " ms"
                    + (slow ? " (above latency threshold)" : "");

            if ("/healthz/ping".equals(endpoint) && body != null) {
                String nonceValue = body.path("nonce").asText(null);
                if (nonceValue != null) {
                    UUID nonce = UUID.fromString(nonceValue);
                    boolean changed = lastPingNonce == null || !nonce.equals(lastPingNonce);
                    selfTestOk.set(changed);
                    lastPingNonce = nonce;
                }
            }

            return new ProbeRecord(
                    UUID.randomUUID(),
                    endpoint,
                    response.statusCode(),
                    reportedStatus,
                    durationMs,
                    ok,
                    slow,
                    Instant.now(),
                    detail);
        } catch (Exception failure) {
            long durationMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
            return new ProbeRecord(
                    UUID.randomUUID(),
                    endpoint,
                    0,
                    "UNREACHABLE",
                    durationMs,
                    false,
                    false,
                    Instant.now(),
                    failure.getClass().getSimpleName() + ": " + failure.getMessage());
        }
    }

    public MonitorSnapshot snapshot() {
        long total = totalProbes.get();
        long failed = failedProbes.get();
        double availability = total == 0 ? 100.0 : ((total - failed) * 100.0) / total;

        List<EndpointSummary> endpoints = ENDPOINTS.stream()
                .map(endpoint -> endpointStates.get(endpoint)
                        .summary(endpoint, properties.getFailureThreshold()))
                .toList();

        List<ProbeRecord> records;
        synchronized (recent) {
            records = new ArrayList<>(recent);
        }

        return new MonitorSnapshot(
                properties.isEnabled(),
                properties.getIntervalMs(),
                properties.getFailureThreshold(),
                properties.getLatencyThresholdMs(),
                lastProbeAt,
                total,
                failed,
                Math.round(availability * 10.0) / 10.0,
                endpoints.stream().anyMatch(EndpointSummary::alerting),
                selfTestOk.get(),
                lastPingNonce,
                endpoints,
                records);
    }

    public void reset() {
        endpointStates.values().forEach(EndpointState::clear);
        synchronized (recent) {
            recent.clear();
        }
        totalProbes.set(0);
        failedProbes.set(0);
        lastProbeAt = null;
        lastPingNonce = null;
        selfTestOk.set(true);
    }

    private static final class EndpointState {

        private long total;
        private long failures;
        private long totalDurationMs;
        private int consecutiveFailures;
        private String lastStatus = "UNKNOWN";
        private int lastHttpStatus;
        private long lastDurationMs;
        private Instant lastProbedAt;
        private boolean lastSlow;

        synchronized void record(ProbeRecord record) {
            total++;
            totalDurationMs += record.durationMs();
            if (record.ok()) {
                consecutiveFailures = 0;
            } else {
                failures++;
                consecutiveFailures++;
            }
            lastStatus = record.reportedStatus();
            lastHttpStatus = record.httpStatus();
            lastDurationMs = record.durationMs();
            lastProbedAt = record.occurredAt();
            lastSlow = record.slow();
        }

        synchronized EndpointSummary summary(String endpoint, int failureThreshold) {
            double successRate = total == 0 ? 100.0 : ((total - failures) * 100.0) / total;
            long average = total == 0 ? 0 : totalDurationMs / total;
            return new EndpointSummary(
                    endpoint,
                    lastStatus,
                    lastHttpStatus,
                    lastDurationMs,
                    consecutiveFailures,
                    consecutiveFailures >= failureThreshold,
                    Math.round(successRate * 10.0) / 10.0,
                    average,
                    lastProbedAt,
                    lastSlow);
        }

        synchronized void clear() {
            total = 0;
            failures = 0;
            totalDurationMs = 0;
            consecutiveFailures = 0;
            lastStatus = "UNKNOWN";
            lastHttpStatus = 0;
            lastDurationMs = 0;
            lastProbedAt = null;
            lastSlow = false;
        }
    }
}
