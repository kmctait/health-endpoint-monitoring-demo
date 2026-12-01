#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")"

SKIP_BUILD=false
if [[ "${1:-}" == "--skip-build" ]]; then
    SKIP_BUILD=true
fi

JAR="build/libs/health-endpoint-monitoring-demo.jar"
PID=""
CLEANED_UP=false

cleanup() {
    if [[ "${CLEANED_UP}" == "true" ]]; then
        return
    fi
    CLEANED_UP=true
    echo
    echo "Stopping health monitoring demo..."
    if [[ -n "${PID}" ]]; then
        kill "${PID}" 2>/dev/null || true
        wait "${PID}" 2>/dev/null || true
    fi
    echo "Stopped."
}
trap cleanup EXIT INT TERM

if [[ "${SKIP_BUILD}" == "false" ]]; then
    echo "Building (tests skipped)..."
    ./gradlew build -x test --console=plain
fi

if [[ ! -f "${JAR}" ]]; then
    echo "Jar not found at ${JAR}. Run ./gradlew build first." >&2
    exit 1
fi

mkdir -p logs
echo "Starting health monitoring demo on :8095..."
java -jar "${JAR}" > logs/app.log 2>&1 &
PID=$!

for _ in $(seq 1 60); do
    if curl -sf http://localhost:8095/healthz/live >/dev/null 2>&1; then
        cat <<'EOF'

  Health Endpoint Monitoring demo is running
  ------------------------------------------
  Dashboard  : http://localhost:8095
  Liveness   : http://localhost:8095/healthz/live
  Readiness  : http://localhost:8095/healthz/ready
  Deep check : http://localhost:8095/healthz/deep
  Cached     : http://localhost:8095/healthz/cached
  Scenario   : http://localhost:8095/api/demo/scenarios
  Logs       : ./logs/app.log

  Allow ~3 seconds after startup for the first probe cycle.
  Press Ctrl+C to stop.

EOF
        wait "${PID}"
        exit 0
    fi
    if ! kill -0 "${PID}" 2>/dev/null; then
        echo "Service exited during startup. See logs/app.log:" >&2
        tail -40 logs/app.log >&2 || true
        exit 1
    fi
    sleep 1
done

echo "Service did not become live on :8095. See logs/app.log." >&2
exit 1
