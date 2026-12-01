package com.example.healthdemo.web;

import com.example.healthdemo.core.HealthReport;
import com.example.healthdemo.core.PingResponse;
import com.example.healthdemo.health.HealthCheckService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Health endpoints organized by the signal they provide:
 * liveness, startup, readiness, deep diagnostics, and a cached deep view.
 */
@RestController
@RequestMapping("/healthz")
public class HealthController {

    private final HealthCheckService health;
    private final String instanceId = UUID.randomUUID().toString();

    public HealthController(HealthCheckService health) {
        this.health = health;
    }

    @GetMapping({"", "/"})
    public Map<String, Object> index() {
        return Map.of(
                "pattern", "health-endpoint-monitoring",
                "endpoints", List.of(
                        "/healthz/live",
                        "/healthz/startup",
                        "/healthz/ready",
                        "/healthz/deep",
                        "/healthz/cached",
                        "/healthz/ping"),
                "note", "live is shallow; ready checks required dependencies; deep checks all dependencies");
    }

    /** Shallow process check. Never touches downstream dependencies. */
    @GetMapping("/live")
    public ResponseEntity<HealthReport> live() {
        return respond(health.liveness());
    }

    /** Initialization gate. Returns 503 STARTING during the startup window. */
    @GetMapping("/startup")
    public ResponseEntity<HealthReport> startup() {
        return respond(health.startupReport());
    }

    /** Required dependencies only; 503 when the instance cannot serve traffic. */
    @GetMapping("/ready")
    public ResponseEntity<HealthReport> ready() {
        return respond(health.readiness());
    }

    /** Fresh check of every dependency, including optional ones. */
    @GetMapping("/deep")
    public ResponseEntity<HealthReport> deep() {
        return respond(health.deep());
    }

    /** Cached deep report, returned without re-checking dependencies while fresh. */
    @GetMapping("/cached")
    public ResponseEntity<HealthReport> cached() {
        return respond(health.cachedDeep());
    }

    /** Changes on every call so a monitoring agent can verify it reached the app. */
    @GetMapping("/ping")
    public PingResponse ping() {
        return new PingResponse("UP", instanceId, UUID.randomUUID(), Instant.now());
    }

    private static ResponseEntity<HealthReport> respond(HealthReport report) {
        return ResponseEntity.status(report.httpStatus()).body(report);
    }
}
