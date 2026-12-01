# Health Endpoint Monitoring Demo (Java / Spring Boot)

A self-contained Java demo of the
[Azure Architecture Center: Health Endpoint Monitoring pattern](https://learn.microsoft.com/en-us/azure/architecture/patterns/health-endpoint-monitoring).
An application exposes functional checks at HTTP endpoints, and an external tool probes them on a
schedule to decide whether the instance is alive, still starting, ready for traffic, or unhealthy.

The demo separates the checks that are usually conflated into one `/health` endpoint:

- **Liveness** — is the process running? It never touches a dependency.
- **Startup** — has initialization finished? A failed startup probe must not trigger a restart.
- **Readiness** — can this instance serve traffic? Only required dependencies are checked.
- **Deep** — inspect every dependency, including optional ones, for diagnosis.
- **Cached deep** — reuse a recent deep result instead of hammering dependencies on every poll.
- **Ping** — a changing nonce that proves the agent reached the expected live instance.

A simulated **external monitoring agent** probes those endpoints over real HTTP, tracks latency and
availability, raises an alert after consecutive failures, and verifies the ping nonce. Everything is
in-memory: no database, broker, or external service is needed.

The project uses **Spring Boot 3.2** and **Java 21**, with the Gradle wrapper included.

---

## The pattern in one minute

A health endpoint is a functional check that an external tool can call at a regular interval. The
tool — a load balancer, orchestrator probe, or standalone monitor — decides what to do with the
answer:

| Signal | Question | Typical consumer | Wrong answer causes |
|---|---|---|---|
| **Liveness** | Is the process alive and responsive? | Kubernetes liveness probe | A restart loop or a dead container kept alive |
| **Startup** | Has initialization completed? | Kubernetes startup probe | Traffic sent before the app can serve it |
| **Readiness** | Can this instance serve requests now? | Load balancer / readiness probe | Traffic routed to an instance that must be isolated |
| **Deep** | Which dependency is failing? | Operators and dashboards | Diagnosis without removing the instance from rotation |
| **Cached deep** | What did the last deep check say? | High-frequency dashboards and monitors | Stale status hiding a fresh failure |

The demo makes the trade-offs visible:

- A required dependency failure returns **DOWN / 503** from readiness, so the instance leaves rotation.
- An optional dependency failure keeps readiness **UP**, while a deep check reports **DEGRADED / 200**.
- A dependency that is slower than the probe timeout fails quickly instead of hanging the probe.
- A cached report can stay **UP** after a failure until its TTL expires or the cache is cleared.
- Startup is a separate gate: the process stays **live** while readiness says **STARTING**.

---

## Architecture

```mermaid
flowchart LR
    UI["Dashboard<br/>http://localhost:8095"] --> API["Demo API<br/>/api/*"]
    API --> SVC["HealthCheckService<br/>aggregation + cache"]

    subgraph APP["health-endpoint-monitoring-demo :8095"]
        direction TB
        SVC --> LIVE["Liveness<br/>shallow"]
        SVC --> START["StartupState<br/>initialization window"]
        SVC --> READY["Readiness<br/>required dependencies"]
        SVC --> DEEP["Deep<br/>all dependencies"]

        READY --> DB[("DATABASE<br/>required")]
        READY --> CACHE[("CACHE<br/>required")]
        DEEP --> DB
        DEEP --> CACHE
        DEEP --> PAY["PAYMENT_API<br/>optional"]
        DEEP --> SEARCH["SEARCH<br/>optional"]

        START --> GATE{"startup ready?"}
        GATE --> READY

        AGENT["MonitoringAgent<br/>scheduled HTTP probes"] -.->|"GET /healthz/*"| LIVE
        AGENT -.-> START
        AGENT -.-> READY
        AGENT -.-> DEEP
        AGENT -.-> CACHE

        UI --> DEP["DependencySimulator<br/>UP / SLOW / DOWN"]
    end
```

The monitoring agent is deliberately a separate code path from the controllers: it calls the
application over HTTP on `localhost:8095`, just as an external tool would. That means it observes the
real status codes, latency, and JSON bodies.

---

## Health statuses and HTTP codes

| Status | HTTP | Meaning | Instance should receive traffic? |
|---|---|---|---|
| `UP` | 200 | All checks that this probe performs passed | Yes |
| `DEGRADED` | 200 | Required checks passed; optional checks failed or were slow | Yes, with reduced functionality |
| `DOWN` | 503 | A required dependency failed or timed out | No |
| `STARTING` | 503 | Initialization is still in progress | Not yet |

Statuses are computed by the endpoint, not by the transport. Every `/healthz/*` response
sets the matching HTTP status code and also includes `status` and `httpStatus` in the body.

---

## Health endpoints

| Endpoint | Checks | Behaviour |
|---|---|---|
| `GET /healthz` | None | Lists the available health endpoints |
| `GET /healthz/live` | None | Always `UP / 200` while the process can respond |
| `GET /healthz/startup` | Startup gate | `STARTING / 503` during the initialization window, then `UP / 200` |
| `GET /healthz/ready` | `DATABASE`, `CACHE` | `DOWN / 503` if a required dependency fails or times out |
| `GET /healthz/deep` | All four dependencies | Fresh checks; optional failures produce `DEGRADED / 200` |
| `GET /healthz/cached` | Cached deep report | Serves the previous deep result while fresh, then refreshes |
| `GET /healthz/ping` | None | Returns a new nonce on every call for agent self-tests |

### Dependency behaviour

| Dependency | Required? | Failure effect |
|---|---|---|
| `database` | Yes | Readiness and deep checks return `DOWN / 503` |
| `cache` | Yes | `SLOW` exceeds the probe timeout, so readiness fails quickly with `timedOut: true` |
| `payment-api` | No | Readiness stays `UP`; deep checks return `DEGRADED / 200` |
| `search` | No | Readiness stays `UP`; deep checks return `DEGRADED / 200` |

Modes are `UP`, `SLOW`, and `DOWN`. A `SLOW` dependency simulates 1600 ms of latency while the
probe timeout is 500 ms, which demonstrates bounded checks. Checks run in parallel with a
per-dependency timeout; a timed-out check is cancelled.

---

## Demo API

| Endpoint | Description |
|---|---|
| `GET /` | Interactive dashboard |
| `GET /api/health/overview` | One poll containing every signal, dependency mode, and monitor snapshot |
| `GET /api/health/dependencies` | Runtime dependency state |
| `GET /api/monitor` | Monitoring agent observations and recent probes |
| `GET /api/demo/scenarios` | Scenario catalogue |
| `POST /api/demo/scenarios/{id}` | Run one scenario and return its observed transitions |
| `POST /api/admin/dependencies/{id}` | Set a dependency to `UP`, `SLOW`, or `DOWN` |
| `POST /api/admin/cache/clear` | Clear the cached deep report |
| `POST /api/admin/health/deep` | Force a fresh deep check and replace the cache |
| `POST /api/admin/startup/restart` | Restart the initialization window |
| `POST /api/admin/monitor/probe` | Run a full agent probe cycle immediately |
| `POST /api/admin/monitor/reset` | Clear agent history and alerts |
| `POST /api/admin/reset` | Restore all dependencies, clear caches, and reset the agent |

Admin actions return HTTP `200` even when the report they return describes a `DOWN` or `STARTING`
state; the report's `httpStatus` field carries the signal. The `/healthz/*` endpoints use the real
HTTP status.

Changing a dependency mode deliberately **does not** invalidate the cached deep report. That is what
makes manual cache-staleness demonstrations possible; use `POST /api/admin/cache/clear` or the
“Clear cache” button when you want the next read to be fresh. `POST /api/admin/reset` does clear it.

---

## Scenarios

| Scenario ID | What it demonstrates |
|---|---|
| `required-dependency-down` | Database down → readiness `DOWN / 503`, liveness still `UP`; recovery returns readiness to `UP` |
| `optional-dependency-down` | Payment provider down → readiness `UP / 200`, deep `DEGRADED / 200`; the instance stays in rotation |
| `slow-dependency-timeout` | Cache slower than the timeout → readiness fails in about the timeout instead of hanging |
| `cached-status-staleness` | Cache a healthy report, break the database, observe the stale cache hit, then clear and see `DOWN` |
| `startup-gate` | Startup window restarts → `STARTING / 503`, then `UP / 200` without a process restart |
| `recovery` | Required and optional failures together → deep `DOWN`; restoring both returns deep `UP` |

Each scenario returns a verdict and the observed reports, so the result can be read without watching
the dashboard. Scenarios restore dependency modes when they finish.

---

## Quick start

Requirements: **JDK 21** and **curl** (used by the script for its health check). The Gradle wrapper is
included, so no local Gradle installation is needed.

```bash
cd health-endpoint-monitoring-demo
./run-demo.sh
```

The script builds the jar, starts it on port **8095**, waits for `/healthz/live`, and prints the URLs.
Open:

**http://localhost:8095**

Allow about three seconds after startup for the monitoring agent's first probe cycle. Press
`Ctrl+C` to stop. Logs go to `logs/app.log`.

### Manual start

```bash
./gradlew build
java -jar build/libs/health-endpoint-monitoring-demo.jar
```

To make the startup window and probes faster:

```bash
java -jar build/libs/health-endpoint-monitoring-demo.jar \
  --health.startup-delay-ms=500 \
  --health.base-latency-ms=5 \
  --monitor.initial-delay-ms=500 \
  --monitor.interval-ms=1500
```

---

## What to try

1. **Break the required database.** Set `database` to `DOWN` in the dashboard. Liveness stays `UP`
   while readiness switches to `DOWN / 503`. The agent records failed probes and raises an alert
   after two consecutive cycles.
2. **Break an optional dependency.** Set `payment-api` to `DOWN`. Readiness stays `UP`, but the deep
   check reports `DEGRADED` and still returns HTTP 200. That is the difference between “remove this
   instance” and “page someone”.
3. **Make the cache slow.** Set `cache` to `SLOW`. Readiness fails in roughly the 500 ms timeout
   rather than waiting for the 1600 ms dependency. The deep detail shows `timedOut: true`.
4. **Watch the cache go stale.** Force a deep check (cache populated), set `database` to `DOWN`,
   then read `/healthz/cached`. It still reports `UP` with `cacheHit: true`. Clear the cache and the
   next read reports `DOWN`.
5. **Restart the startup window.** `/healthz/startup` and `/healthz/ready` return `STARTING / 503`
   for about two seconds while `/healthz/live` keeps returning 200. No process restart occurs.
6. **Run the scenarios.** Each one returns a verdict plus the server-side observations.

### curl examples

```bash
# Liveness, readiness, and the full deep report
curl -s http://localhost:8095/healthz/live | python3 -m json.tool
curl -s -i http://localhost:8095/healthz/ready
curl -s http://localhost:8095/healthz/deep | python3 -m json.tool

# Break the database, then observe readiness and liveness
curl -s -X POST http://localhost:8095/api/admin/dependencies/database \
  -H 'Content-Type: application/json' -d '{"mode":"DOWN"}'
curl -s -i http://localhost:8095/healthz/ready
curl -s -i http://localhost:8095/healthz/live

# Optional failure keeps readiness available but degrades the deep check
curl -s -X POST http://localhost:8095/api/admin/dependencies/payment-api \
  -H 'Content-Type: application/json' -d '{"mode":"DOWN"}'
curl -s http://localhost:8095/healthz/deep | python3 -m json.tool

# Slow dependency is bounded by the timeout
curl -s -X POST http://localhost:8095/api/admin/dependencies/cache \
  -H 'Content-Type: application/json' -d '{"mode":"SLOW"}'
time curl -s http://localhost:8095/healthz/ready | python3 -m json.tool

# Cache staleness
curl -s -X POST http://localhost:8095/api/admin/cache/clear
curl -s http://localhost:8095/healthz/cached | python3 -m json.tool
curl -s -X POST http://localhost:8095/api/admin/dependencies/database \
  -H 'Content-Type: application/json' -d '{"mode":"DOWN"}'
curl -s http://localhost:8095/healthz/cached | python3 -m json.tool   # cacheHit: true
curl -s -X POST http://localhost:8095/api/admin/cache/clear
curl -s http://localhost:8095/healthz/cached | python3 -m json.tool   # DOWN, cacheHit: false

# Monitoring agent and scenarios
curl -s http://localhost:8095/api/monitor | python3 -m json.tool
curl -s -X POST http://localhost:8095/api/demo/scenarios/required-dependency-down | python3 -m json.tool
curl -s -X POST http://localhost:8095/api/demo/scenarios/optional-dependency-down | python3 -m json.tool

# Restore everything
curl -s -X POST http://localhost:8095/api/admin/reset | python3 -m json.tool
```

A ready-to-run IntelliJ HTTP Client file is included at [`requests.http`](requests.http).

---

## Monitoring agent

The agent simulates a standalone monitoring tool:

- It probes `/healthz/live`, `/healthz/startup`, `/healthz/ready`, `/healthz/cached`, and
  `/healthz/ping` over HTTP on a fixed schedule.
- It records HTTP status, reported status, duration, and a human-readable detail for every probe.
- It tracks per-endpoint success rate, average latency, and **consecutive failures**.
- It raises an alert when an endpoint reaches the failure threshold (default 2 consecutive failures).
- It flags probes slower than the latency threshold (default 700 ms).
- It verifies the `/healthz/ping` nonce changes between cycles; a static nonce would mean a cached
  or proxy response rather than the expected live instance.

Agent settings are under `monitor.*`. The agent starts a few seconds after the application so the
first startup window can be observed. In tests it is disabled with `monitor.enabled=false`.

Alerts are advisory: the agent never changes dependency modes or restarts the instance. That mirrors
the separation between monitoring and remediation in a real deployment.

---

## Configuration

| Property | Default | Purpose |
|---|---|---|
| `server.port` | `8095` | HTTP port |
| `health.startup-delay-ms` | `2000` | Initialization window where probes report `STARTING` |
| `health.check-timeout-ms` | `500` | Per-dependency timeout for readiness and deep checks |
| `health.base-latency-ms` | `20` | Simulated healthy dependency latency |
| `health.slow-latency-ms` | `1600` | Latency of `SLOW` mode, intentionally above the timeout |
| `health.degraded-latency-ms` | `150` | A completed check slower than this is `DEGRADED` |
| `health.cache-ttl-ms` | `7000` | Lifetime of a cached deep report |
| `monitor.enabled` | `true` | Run the scheduled monitoring agent |
| `monitor.interval-ms` | `3500` | Delay between probe cycles |
| `monitor.initial-delay-ms` | `2800` | Delay before the first probe cycle |
| `monitor.failure-threshold` | `2` | Consecutive failures before an alert |
| `monitor.latency-threshold-ms` | `700` | Probe duration considered slow |

Spring Boot Actuator is also included for `/actuator/health`, but the demo's own endpoints are
independent so their behaviour is explicit and easy to observe.

---

## How it works

- [`HealthCheckService`](src/main/java/com/example/healthdemo/health/HealthCheckService.java)
  runs dependency checks in parallel on virtual threads, applies a per-check timeout, aggregates
  required versus optional results, and caches deep reports with a TTL.
- [`StartupState`](src/main/java/com/example/healthdemo/health/StartupState.java) models the
  initialization window with a generation counter, so a restarted window cannot be marked ready by
  an older scheduled task.
- [`DependencySimulator`](src/main/java/com/example/healthdemo/dependencies/DependencySimulator.java)
  holds each dependency's mode and simulates latency or connection failure.
- [`MonitoringAgent`](src/main/java/com/example/healthdemo/monitor/MonitoringAgent.java) performs the
  external-style HTTP probes and analysis described above.
- [`HealthController`](src/main/java/com/example/healthdemo/web/HealthController.java) maps each
  report to its HTTP status.
- [`DemoService`](src/main/java/com/example/healthdemo/demo/DemoService.java) runs the six scenarios
  and restores state afterwards.

### Why readiness excludes optional dependencies

If readiness included an optional dependency, a payment-provider outage would remove every instance
from rotation and turn a partial degradation into a full outage. Readiness answers “can this instance
serve the core traffic right now?”. The deep endpoint answers “what exactly is broken?”. Both are
useful; using one for the other causes the failure modes the pattern is meant to avoid.

### Why the cached endpoint exists

Deep checks are expensive: they touch every dependency. A dashboard polling every second should not
multiply that load. The cached endpoint reuses a deep result for a bounded TTL and exposes
`cacheHit`, `cacheAgeMs`, and `cacheTtlMs`. The trade-off is detection latency: a failure that occurs
just after a refresh is invisible until the TTL expires. Size the TTL against your detection budget,
and clear the cache when an operator needs an immediate answer.

### Timeouts are part of the contract

A health check that waits indefinitely is worse than one that fails: it consumes monitoring
connections and can cascade. This demo cancels checks at `health.check-timeout-ms`, records
`timedOut: true`, and returns a bounded response. A slow dependency then fails readiness quickly.

---

## Tests

There are nine integration tests that start the application on a random port and exercise the real
HTTP endpoints:

```bash
./gradlew test
```

Covered behaviour:

- Liveness stays `UP` during a required outage; readiness becomes `DOWN / 503`.
- An optional outage keeps readiness `UP` and makes the deep check `DEGRADED / 200`.
- A slow dependency is cancelled at the timeout and reported as `timedOut`.
- A cached report serves a stale `UP` until cleared, then exposes the failure.
- The startup gate moves from `STARTING / 503` to `UP / 200` without restarting the process.
- The aggregate overview exposes all signals, dependencies, and scenarios.
- A demo scenario returns its observed transitions.
- `GET /healthz/ping` changes its nonce on every call.
- Unknown dependency IDs return `400` with a readable message.

Test settings live in
[`src/test/resources/application.yml`](src/test/resources/application.yml). The scheduled agent is
disabled there to avoid fixed-port probes and timing noise.

---

## Project layout

```
health-endpoint-monitoring-demo/
├── build.gradle
├── settings.gradle
├── run-demo.sh
├── requests.http
├── README.md
└── src
    ├── main
    │   ├── java/com/example/healthdemo
    │   │   ├── HealthDemoApplication.java
    │   │   ├── config/          HealthProperties, MonitorProperties
    │   │   ├── core/            statuses, reports, dependency models
    │   │   ├── dependencies/    DependencySimulator
    │   │   ├── health/          checks, startup gate, overview service
    │   │   ├── monitor/         external-style probe agent
    │   │   ├── demo/            scenarios and reset
    │   │   └── web/             health, admin, monitor, demo controllers
    │   └── resources
    │       ├── application.yml
    │       └── static/index.html
    └── test
        ├── java/com/example/healthdemo/HealthEndpointMonitoringIntegrationTest.java
        └── resources/application.yml
```

---

## Production notes

This demo is intentionally permissive so it can be explored from a browser. In production:

- **Do not expose deep checks publicly.** They can reveal dependency names, latencies, and failure
  details. Restrict them to the monitoring network or protect them with authentication.
- **Keep liveness shallow.** A liveness probe that calls a database can restart a healthy process
  during a database outage.
- **Keep readiness core-only.** Use deep checks for diagnosis, not for removing instances.
- **Bound every check.** Use short timeouts, run checks in parallel, and never let a probe hang.
- **Cache deliberately.** Document the detection delay introduced by the TTL and provide a way to
  force a refresh during an incident.
- **Distinguish startup from readiness.** Startup probes protect slow initializations; readiness
  probes handle ongoing dependency health.
- **Watch the monitor itself.** An agent that is down, misconfigured, or probing the wrong instance
  produces false confidence. The ping nonce check is a small guard against proxied or cached
  responses.
- **Alert on sustained failures, not single blips.** Consecutive-failure thresholds reduce noise,
  but pair them with latency and availability trends.

---

## Reference

- [Health Endpoint Monitoring pattern — Microsoft Learn](https://learn.microsoft.com/en-us/azure/architecture/patterns/health-endpoint-monitoring)
- [Health Endpoint Monitoring pattern — Azure Architecture Center](https://learn.microsoft.com/en-us/azure/architecture/patterns/health-endpoint-monitoring#context-and-problem)
