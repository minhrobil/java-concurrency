#!/usr/bin/env bash
set -euo pipefail

usage() {
  cat <<'EOF'
Usage:
  bash scripts/run-step-test.sh [1..22|step1..step22] [buggy|fixed]

Examples:
  bash scripts/run-step-test.sh step5
  bash scripts/run-step-test.sh step5 buggy
  bash scripts/run-step-test.sh step5 fixed
  bash scripts/run-step-test.sh 10
  LAB_STEP_PROFILE=step6 bash scripts/run-step-test.sh
  LAB_STEP_PROFILE=step6 bash scripts/run-step-test.sh buggy

This script only runs the JS simulator for a step. It does NOT switch Spring profile.
Without buggy/fixed it runs the original full simulator, which usually executes both modes.
Use scripts/switch-step.sh first when you need to change the running app profile.
EOF
}

if [[ "${1:-}" == "-h" || "${1:-}" == "--help" ]]; then
  usage
  exit 0
fi

if [[ "${1:-}" == "buggy" || "${1:-}" == "fixed" ]]; then
  step_arg="${LAB_STEP_PROFILE:-}"
  mode="$1"
else
  step_arg="${1:-${LAB_STEP_PROFILE:-}}"
  mode="${2:-both}"
fi
if [[ -z "$step_arg" ]]; then
  echo "Missing step. Pass stepN, or set LAB_STEP_PROFILE=stepN." >&2
  usage
  exit 1
fi

step_number="${step_arg#step}"
if ! [[ "$step_number" =~ ^[0-9]+$ ]] || (( step_number < 1 || step_number > 22 )); then
  echo "Invalid step: $step_arg. Expected 1..22 or step1..step22." >&2
  exit 1
fi

profile="step${step_number}"
if [[ "$mode" != "both" && "$mode" != "buggy" && "$mode" != "fixed" ]]; then
  echo "Invalid mode: $mode. Expected buggy, fixed, or omit it to run both." >&2
  usage
  exit 1
fi

if [[ ! -f "simulator/package.json" ]]; then
  echo "Run this script from concurrency-lab root." >&2
  exit 1
fi

echo "Checking app health..."
curl -fsS "http://127.0.0.1:8080/actuator/health" >/dev/null

if [[ ! -d "simulator/node_modules" ]]; then
  echo "Installing simulator dependencies..."
  (cd simulator && npm install)
fi

if [[ "$mode" == "both" ]]; then
  echo "Running full JS simulator for $profile (buggy + fixed)..."
  (cd simulator && npm run "$profile")
else
  echo "Running single-mode JS simulator for $profile $mode..."
  (cd simulator && node run-single.js "$profile" "$mode")
fi
