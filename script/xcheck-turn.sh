#!/usr/bin/env bash
# Host-side post-turn audit & telemetry collector for Hermes agent runs.
# Usage: bash script/xcheck-turn.sh -r <role> [-s sprint1] [-l label] [--allow-main] [--no-metrics] [--skip-ci]
set -euo pipefail

usage() {
  echo "Usage: bash script/xcheck-turn.sh -r <role> [-s sprint1] [-l label] [--allow-main] [--no-metrics] [--skip-ci]" >&2
  exit 2
}

ROLE=""
SPRINT="sprint1"
LABEL="turn"
EXTRA=()

while [[ $# -gt 0 ]]; do
  case "$1" in
    -r|--role) ROLE="${2:-}"; shift 2 ;;
    -s|--sprint) SPRINT="${2:-}"; shift 2 ;;
    -l|--label) LABEL="${2:-}"; shift 2 ;;
    --allow-main|--no-metrics|--skip-ci) EXTRA+=("$1"); shift ;;
    -h|--help) usage ;;
    *) usage ;;
  esac
done

[[ -n "$ROLE" ]] || usage

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
py=""
for cand in python3 python; do
  if command -v "$cand" >/dev/null 2>&1 && "$cand" --version >/dev/null 2>&1; then
    py="$cand"
    break
  fi
done
if [[ -z "$py" ]]; then
  echo "xcheck-turn: python3/python not found on PATH" >&2
  exit 1
fi

exec "$py" "$root/script/check/turn_guard.py" --role "$ROLE" --sprint "$SPRINT" --label "$LABEL" "${EXTRA[@]}"
