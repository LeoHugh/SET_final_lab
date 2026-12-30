#!/usr/bin/env bash
# Sprint 4 (4.4.5) PowSyBl cluster regression runner (tester-reg-b, track C).
# Modes:
#   --fixtures-only           offline self-check (exit 0 expected)
#   --topology <json>         validate host-exported `docker compose config --format json`
#                             (reads ONLY the given JSON; 4.4.4 contract gaps -> exit 1)
#   --live                    public gateway contract against SC_BASE_URL (needs SC_TOKEN)
set -eu

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PY_SCRIPT="$SCRIPT_DIR/sprint4/check_sprint4.py"

if ! command -v python3 >/dev/null 2>&1; then
  echo "[FAIL] TC-CLSIM-0001 python3 not found (stdlib-only runner requires python3)" >&2
  exit 2
fi

exec python3 "$PY_SCRIPT" "$@"
