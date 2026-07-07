#!/usr/bin/env bash
set -euo pipefail

container="${1:-concurrency-lab-app}"
timestamp="$(date +%Y%m%d-%H%M%S)"
step_name="${2:-}"

if [[ ! -f "docker-compose.yml" ]]; then
  echo "Run this script from concurrency-lab root." >&2
  exit 1
fi

# shellcheck source=scripts/lib/runtime.sh
source scripts/lib/runtime.sh

if ! "$CONTAINER_ENGINE" container inspect "$container" >/dev/null 2>&1; then
  echo "Container not found: $container" >&2
  echo "Start the app first, for example: bash scripts/switch-step.sh step5" >&2
  exit 1
fi

if ! "$CONTAINER_ENGINE" exec "$container" sh -lc "command -v jcmd >/dev/null 2>&1"; then
  cat >&2 <<'EOF'
jcmd is not available in the app container.
Rebuild the image after Dockerfile switches to eclipse-temurin:21-jdk:
  bash scripts/switch-step.sh step5 --build
EOF
  exit 1
fi

mkdir -p target

if [[ -z "$step_name" ]]; then
  step_name="$("$CONTAINER_ENGINE" exec "$container" sh -lc 'printenv SPRING_PROFILES_ACTIVE 2>/dev/null || true' | tr -d '\r' | head -n 1)"
fi
if [[ -z "$step_name" ]]; then
  step_name="unknown-step"
fi
safe_step_name="$(printf '%s' "$step_name" | tr -c '[:alnum:]_.-' '-')"
container_file="/tmp/concurrency-lab-${safe_step_name}-${timestamp}.hprof"
host_file="target/concurrency-lab-${safe_step_name}-${timestamp}.hprof"

echo "Finding Java PID in $container..."
pid="$("$CONTAINER_ENGINE" exec "$container" sh -lc "jcmd | awk '/app\\.jar|ConcurrencyLabApplication|org.springframework.boot.loader|JarLauncher/ {print \$1; exit}'" | tr -d '\r' | head -n 1)"
if [[ -z "$pid" ]]; then
  pid="1"
fi

echo "Dumping heap from PID $pid to $container:$container_file ..."
"$CONTAINER_ENGINE" exec "$container" jcmd "$pid" GC.heap_dump "$container_file"

echo "Copying heap dump to $host_file ..."
"$CONTAINER_ENGINE" cp "$container:$container_file" "$host_file"

echo "Cleaning temporary container file..."
"$CONTAINER_ENGINE" exec "$container" rm -f "$container_file" >/dev/null 2>&1 || true

echo "Heap dump created:"
ls -lh "$host_file"
