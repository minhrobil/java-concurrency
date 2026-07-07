#!/usr/bin/env bash
set -euo pipefail

container="${1:-concurrency-lab-app}"
timestamp="$(date +%Y%m%d-%H%M%S)"
step_name="${2:-}"

if [[ ! -f "docker-compose.yml" ]]; then
  echo "Chạy script này từ thư mục root của concurrency-lab." >&2
  exit 1
fi

# Dùng runtime mặc định theo OS: macOS dùng Docker, Windows/WSL/Linux dùng Podman.
source scripts/lib/runtime.sh

if ! "$CONTAINER_ENGINE" container inspect "$container" >/dev/null 2>&1; then
  echo "Không tìm thấy container: $container" >&2
  echo "Hãy start app trước, ví dụ: bash scripts/switch-step.sh step5" >&2
  exit 1
fi

if ! "$CONTAINER_ENGINE" exec "$container" sh -lc "command -v jcmd >/dev/null 2>&1"; then
  cat >&2 <<'EOF'
Không có jcmd trong app container.
Hãy rebuild image sau khi Dockerfile dùng eclipse-temurin:21-jdk:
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
host_file="target/concurrency-lab-${safe_step_name}-${timestamp}.threads.txt"

echo "Đang tìm Java PID trong $container..."
pid="$("$CONTAINER_ENGINE" exec "$container" sh -lc "jcmd | awk '/app\\.jar|ConcurrencyLabApplication|org.springframework.boot.loader|JarLauncher/ {print \$1; exit}'" | tr -d '\r' | head -n 1)"
if [[ -z "$pid" ]]; then
  pid="1"
fi

echo "Đang ghi thread dump từ PID $pid ra $host_file ..."
"$CONTAINER_ENGINE" exec "$container" jcmd "$pid" Thread.print -l > "$host_file"

echo "Đã tạo thread dump:"
ls -lh "$host_file"
