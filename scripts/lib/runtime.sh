#!/usr/bin/env bash

detect_default_runtime() {
  case "$(uname -s)" in
    Darwin)
      echo "docker"
      ;;
    *)
      echo "podman"
      ;;
  esac
}

runtime="${LAB_RUNTIME:-$(detect_default_runtime)}"

case "$runtime" in
  podman)
    CONTAINER_ENGINE="${CONTAINER_ENGINE:-podman}"
    COMPOSE_FILE="${LAB_COMPOSE_FILE:-docker-compose.yml}"
    COMPOSE_CMD=(podman-compose -f "$COMPOSE_FILE")
    APP_IMAGE="${LAB_APP_IMAGE:-concurrency-lab-app:latest}"
    ;;
  docker)
    CONTAINER_ENGINE="${CONTAINER_ENGINE:-docker}"
    COMPOSE_FILE="${LAB_COMPOSE_FILE:-docker-compose.docker.yml}"
    if command -v docker-compose >/dev/null 2>&1; then
      COMPOSE_CMD=(docker-compose -f "$COMPOSE_FILE")
    else
      COMPOSE_CMD=(docker compose -f "$COMPOSE_FILE")
    fi
    APP_IMAGE="${LAB_APP_IMAGE:-concurrency-lab-app:latest}"
    ;;
  *)
    echo "Unsupported LAB_RUNTIME=$runtime. Expected podman or docker." >&2
    exit 1
    ;;
esac

if [[ ! -f "$COMPOSE_FILE" ]]; then
  echo "Compose file not found: $COMPOSE_FILE" >&2
  exit 1
fi

if ! command -v "$CONTAINER_ENGINE" >/dev/null 2>&1; then
  echo "Container engine not found: $CONTAINER_ENGINE" >&2
  exit 1
fi

if [[ "$runtime" == "podman" ]]; then
  if ! command -v podman-compose >/dev/null 2>&1; then
    echo "podman-compose not found. Install it, or run with LAB_RUNTIME=docker." >&2
    exit 1
  fi
else
  if ! command -v docker-compose >/dev/null 2>&1 && ! docker compose version >/dev/null 2>&1; then
    echo "Docker Compose not found. Install Docker Desktop/Compose, or run with LAB_RUNTIME=podman." >&2
    exit 1
  fi
fi
