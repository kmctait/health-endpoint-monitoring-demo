package com.example.healthdemo;

import com.example.healthdemo.core.DependencyCheck;
import com.example.healthdemo.core.HealthReport;
import com.example.healthdemo.core.HealthStatus;
import com.example.healthdemo.health.StartupState;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.MethodOrderer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Exercises the health endpoints over real HTTP, so status-code mapping,
 * timeouts, cache behaviour, and the startup gate are all covered.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class HealthEndpointMonitoringIntegrationTest {

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private StartupState startup;

    @BeforeEach
    void waitUntilInitialised() {
        assertThat(startup.awaitReady(Duration.ofSeconds(10))).isTrue();
        rest.postForEntity("/api/admin/reset", null, Map.class);
    }

    @Test
    @Order(1)
    void livenessStaysUpWhileRequiredDependencyIsDown() {
        setMode("database", "DOWN");

        HealthReport live = get("/healthz/live", HttpStatus.OK);
        assertThat(live.status()).isEqualTo(HealthStatus.UP);
        assertThat(live.checks()).isEmpty();

        HealthReport ready = get("/healthz/ready", HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(ready.status()).isEqualTo(HealthStatus.DOWN);
        assertThat(ready.requiredFailures()).isEqualTo(1);
        assertThat(ready.checks())
                .filteredOn(check -> check.id().equals("database"))
                .singleElement()
                .extracting(DependencyCheck::status)
                .isEqualTo(HealthStatus.DOWN);
    }

    @Test
    @Order(2)
    void optionalDependencyFailureDegradesDeepCheckButKeepsReadiness() {
        setMode("payment-api", "DOWN");

        HealthReport ready = get("/healthz/ready", HttpStatus.OK);
        assertThat(ready.status()).isEqualTo(HealthStatus.UP);

        HealthReport deep = get("/healthz/deep", HttpStatus.OK);
        assertThat(deep.status()).isEqualTo(HealthStatus.DEGRADED);
        assertThat(deep.httpStatus()).isEqualTo(200);
        assertThat(deep.optionalFailures()).isEqualTo(1);
        assertThat(deep.checks())
                .filteredOn(check -> check.id().equals("payment-api"))
                .singleElement()
                .extracting(DependencyCheck::status)
                .isEqualTo(HealthStatus.DOWN);
    }

    @Test
    @Order(3)
    void slowDependencyIsBoundedByTheProbeTimeout() {
        setMode("cache", "SLOW");

        long started = System.currentTimeMillis();
        HealthReport ready = get("/healthz/ready", HttpStatus.SERVICE_UNAVAILABLE);
        long elapsed = System.currentTimeMillis() - started;

        assertThat(ready.status()).isEqualTo(HealthStatus.DOWN);
        assertThat(elapsed).isLessThan(2000);
        assertThat(ready.checks())
                .filteredOn(check -> check.id().equals("cache"))
                .singleElement()
                .satisfies(check -> {
                    assertThat(check.timedOut()).isTrue();
                    assertThat(check.status()).isEqualTo(HealthStatus.DOWN);
                    assertThat(check.detail()).contains("Timed out");
                });
    }

    @Test
    @Order(4)
    void cachedReportServesStaleStatusUntilCleared() {
        rest.postForEntity("/api/admin/cache/clear", null, Map.class);

        HealthReport first = get("/healthz/cached", HttpStatus.OK);
        assertThat(first.cacheHit()).isFalse();
        assertThat(first.status()).isEqualTo(HealthStatus.UP);

        setMode("database", "DOWN");

        HealthReport stale = get("/healthz/cached", HttpStatus.OK);
        assertThat(stale.cacheHit()).isTrue();
        assertThat(stale.status()).isEqualTo(HealthStatus.UP);
        assertThat(stale.cacheAgeMs()).isGreaterThanOrEqualTo(0);

        rest.postForEntity("/api/admin/cache/clear", null, Map.class);

        HealthReport fresh = get("/healthz/cached", HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(fresh.cacheHit()).isFalse();
        assertThat(fresh.status()).isEqualTo(HealthStatus.DOWN);
    }

    @Test
    @Order(5)
    void startupGateMovesFromStartingToUpWithoutRestartingTheProcess() {
        ResponseEntity<HealthReport> restarted =
                rest.postForEntity("/api/admin/startup/restart", null, HealthReport.class);
        // Admin actions always return HTTP 200; the report body carries the signal.
        assertThat(restarted.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(restarted.getBody()).isNotNull();
        assertThat(restarted.getBody().status()).isEqualTo(HealthStatus.STARTING);
        assertThat(restarted.getBody().httpStatus()).isEqualTo(503);

        HealthReport starting = get("/healthz/startup", HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(starting.status()).isEqualTo(HealthStatus.STARTING);
        assertThat(starting.httpStatus()).isEqualTo(503);

        get("/healthz/ready", HttpStatus.SERVICE_UNAVAILABLE);

        long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        HealthReport recovered = null;
        while (System.nanoTime() < deadline) {
            ResponseEntity<HealthReport> poll = rest.getForEntity("/healthz/startup", HealthReport.class);
            recovered = poll.getBody();
            if (recovered != null && recovered.status() == HealthStatus.UP) {
                assertThat(poll.getStatusCode()).isEqualTo(HttpStatus.OK);
                break;
            }
            sleep(50);
        }

        assertThat(recovered).isNotNull();
        assertThat(recovered.status()).isEqualTo(HealthStatus.UP);
        get("/healthz/ready", HttpStatus.OK);
    }

    @Test
    @Order(6)
    void overviewExposesAllSignalsAndScenarios() {
        JsonNode overview = rest.getForObject("/api/health/overview", JsonNode.class);

        assertThat(overview).isNotNull();
        assertThat(overview.path("liveness").path("status").asText()).isEqualTo("UP");
        assertThat(overview.path("readiness").path("status").asText()).isEqualTo("UP");
        assertThat(overview.path("startup").path("status").asText()).isEqualTo("UP");
        assertThat(overview.path("dependencies")).hasSize(4);
        assertThat(overview.path("scenarios")).hasSize(6);
        assertThat(overview.path("monitor").path("enabled").asBoolean()).isFalse();
        assertThat(overview.path("cacheTtlMs").asLong()).isEqualTo(1500);
        assertThat(overview.path("checkTimeoutMs").asLong()).isEqualTo(200);
    }

    @Test
    @Order(7)
    void demoScenarioReturnsObservedTransitions() {
        ResponseEntity<JsonNode> response =
                rest.postForEntity("/api/demo/scenarios/required-dependency-down", null, JsonNode.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().path("scenario").asText()).isEqualTo("required-dependency-down");
        assertThat(response.getBody().path("verdict").asText()).contains("readiness");
        assertThat(response.getBody().path("observations").path("readinessWhileDown").path("status").asText())
                .isEqualTo("DOWN");
        assertThat(response.getBody().path("observations").path("readinessAfterRecovery").path("status").asText())
                .isEqualTo("UP");
    }

    @Test
    @Order(8)
    void pingNonceChangesOnEveryCall() {
        JsonNode first = rest.getForObject("/healthz/ping", JsonNode.class);
        JsonNode second = rest.getForObject("/healthz/ping", JsonNode.class);

        assertThat(first).isNotNull();
        assertThat(second).isNotNull();
        assertThat(first.path("nonce").asText())
                .isNotBlank()
                .isNotEqualTo(second.path("nonce").asText());
        assertThat(first.path("status").asText()).isEqualTo("UP");
    }

    @Test
    @Order(9)
    void unknownDependencyReturnsBadRequest() {
        ResponseEntity<JsonNode> response = rest.postForEntity(
                "/api/admin/dependencies/not-a-dependency",
                Map.of("mode", "DOWN"),
                JsonNode.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().path("message").asText()).contains("Unknown dependency");
    }

    private void setMode(String id, String mode) {
        ResponseEntity<JsonNode> response = rest.postForEntity(
                "/api/admin/dependencies/" + id,
                Map.of("mode", mode),
                JsonNode.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    private HealthReport get(String path, HttpStatus expected) {
        ResponseEntity<HealthReport> response =
                rest.getForEntity(path, HealthReport.class);
        assertThat(response.getStatusCode()).isEqualTo(expected);
        assertThat(response.getBody()).isNotNull();
        return response.getBody();
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
