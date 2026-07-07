#!/usr/bin/env bash
set -euo pipefail

usage() {
  cat <<'EOF'
Usage:
  bash scripts/switch-step.sh <1..22|step1..step22> [--build] [--run]

Examples:
  bash scripts/switch-step.sh step5
  bash scripts/switch-step.sh 6 --run
  bash scripts/switch-step.sh step22 --build --run

Options:
  --build  Rebuild jar + container image before starting the stack.
  --run    Run the matching simulator after the app is healthy.
EOF
}

if [[ $# -lt 1 ]]; then
  usage
  exit 1
fi

step_arg="$1"
shift

build=false
run_simulator=false
while [[ $# -gt 0 ]]; do
  case "$1" in
    --build)
      build=true
      ;;
    --run)
      run_simulator=true
      ;;
    -h|--help)
      usage
      exit 0
      ;;
    *)
      echo "Unknown option: $1" >&2
      usage
      exit 1
      ;;
  esac
  shift
done

step_number="${step_arg#step}"
if ! [[ "$step_number" =~ ^[0-9]+$ ]] || (( step_number < 1 || step_number > 22 )); then
  echo "Invalid step: $step_arg. Expected 1..22 or step1..step22." >&2
  exit 1
fi

profile="step${step_number}"
compose_file="docker-compose.yml"

if [[ ! -f "$compose_file" || ! -d "src/main/java" || ! -d "simulator" ]]; then
  echo "Run this script from concurrency-lab root." >&2
  exit 1
fi

# shellcheck source=scripts/lib/runtime.sh
source scripts/lib/runtime.sh

export LAB_STEP_PROFILE="$profile"

if [[ "$build" == true ]]; then
  if [[ -z "${JAVA_HOME:-}" ]]; then
    if [[ "$(uname -s)" == "Darwin" ]] && command -v /usr/libexec/java_home >/dev/null 2>&1; then
      # macOS không luôn export JAVA_HOME dù lệnh java đang trỏ đúng JDK.
      java_home_candidate="$(/usr/libexec/java_home -v 21 2>/dev/null || true)"
      if [[ -n "$java_home_candidate" && -x "$java_home_candidate/bin/java" ]]; then
        export JAVA_HOME="$java_home_candidate"
        export PATH="$JAVA_HOME/bin:$PATH"
      fi
    fi

    for candidate in \
      "/usr/lib/jvm/java-21-openjdk-amd64" \
      "/usr/lib/jvm/msopenjdk-21-amd64" \
      "/usr/lib/jvm/temurin-21-jdk-amd64"; do
      if [[ -n "${JAVA_HOME:-}" ]]; then
        break
      fi
      if [[ -x "$candidate/bin/java" ]]; then
        export JAVA_HOME="$candidate"
        export PATH="$JAVA_HOME/bin:$PATH"
        break
      fi
    done
  fi

  if command -v mvn >/dev/null 2>&1 && [[ -n "${JAVA_HOME:-}" && -x "$JAVA_HOME/bin/java" ]]; then
    echo "Building jar with Maven and JAVA_HOME=$JAVA_HOME..."
    mvn package -DskipTests
  elif [[ -f "target/concurrency-lab-1.0.0.jar" ]]; then
    echo "WARNING: Maven/JAVA_HOME is not ready in this shell; reusing existing target/concurrency-lab-1.0.0.jar."
    echo "Install/configure JDK 21 + Maven in WSL if you need to compile fresh Java changes here."
  else
    cat >&2 <<'EOF'
Cannot build: Maven/JAVA_HOME is not ready and target/concurrency-lab-1.0.0.jar is missing.

Fix by installing/configuring JDK 21 + Maven.

On macOS, for example:
  export JAVA_HOME=$(/usr/libexec/java_home -v 21)
  export PATH="$JAVA_HOME/bin:$PATH"

On WSL/Linux, for example:
  sudo apt install -y maven
  # install a JDK 21 distribution, then:
  export JAVA_HOME=/path/to/jdk-21
  export PATH="$JAVA_HOME/bin:$PATH"

Or build the jar from Windows first, then rerun this script.
EOF
    exit 1
  fi
  echo "Starting full stack with forced app image rebuild for $profile..."
  "${COMPOSE_CMD[@]}" down >/dev/null 2>&1 || true
  "$CONTAINER_ENGINE" rmi "$APP_IMAGE" >/dev/null 2>&1 || true
  "${COMPOSE_CMD[@]}" build --no-cache app
  "${COMPOSE_CMD[@]}" up -d --force-recreate app prometheus grafana
else
  if "$CONTAINER_ENGINE" image inspect "$APP_IMAGE" >/dev/null 2>&1; then
    echo "Starting/switching stack to $profile without rebuilding image..."
    "${COMPOSE_CMD[@]}" up -d --no-build --force-recreate app prometheus grafana
  else
    echo "Image $APP_IMAGE does not exist; building once."
    echo "Next step switches can run without --build."
    "${COMPOSE_CMD[@]}" up -d --build
  fi
fi

echo "Waiting for app health..."
for _ in {1..60}; do
  if curl -fsS "http://127.0.0.1:8080/actuator/health" >/dev/null 2>&1; then
    break
  fi
  sleep 1
done

curl -fsS "http://127.0.0.1:8080/actuator/health" >/dev/null
echo "App is healthy on profile $profile."

echo "Prometheus target:"
curl -s "http://127.0.0.1:9090/api/v1/targets" | grep -E '"health"|"scrapeUrl"|"lastError"' || true

if [[ "$run_simulator" == true ]]; then
  echo "Running simulator $profile..."
  (cd simulator && npm run "$profile")
fi

echo
echo "URLs:"
echo "  App:        http://127.0.0.1:8080"
echo "  Prometheus: http://127.0.0.1:9090"
echo "  Grafana:    http://127.0.0.1:3000"
