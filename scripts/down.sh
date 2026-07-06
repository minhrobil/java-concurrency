#!/usr/bin/env bash
set -euo pipefail

if [[ ! -f "docker-compose.yml" ]]; then
  echo "Run this script from concurrency-lab root." >&2
  exit 1
fi

echo "Stopping concurrency-lab stack..."
podman-compose -f docker-compose.yml down
echo "Stack stopped."
