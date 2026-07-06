#!/usr/bin/env bash
set -euo pipefail

if [[ ! -f "docker-compose.yml" ]]; then
  echo "Run this script from concurrency-lab root." >&2
  exit 1
fi

# shellcheck source=scripts/lib/runtime.sh
source scripts/lib/runtime.sh

echo "Stopping concurrency-lab stack..."
"${COMPOSE_CMD[@]}" down
echo "Stack stopped."
