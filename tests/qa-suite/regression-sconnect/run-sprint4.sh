#!/usr/bin/env bash
# Sprint 4 (4.4.5) Track B entry — SConnect regression + EC1 4.4.5 smoke gate.
# Usage:
#   bash tests/qa-suite/regression-sconnect/run-sprint4.sh --fixtures-only
#   bash tests/qa-suite/regression-sconnect/run-sprint4.sh --topology <compose-config.json>
#   bash tests/qa-suite/regression-sconnect/run-sprint4.sh --live
# SIM_REPLICAS=<positive int> sets the expected simulation-service replica count
# for topology/initial-ops checks (default strictly 2; core/webconsole stay 2).
# See run_sprint4.py --help for environment variables and BLOCKED semantics.
set -eu
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
exec python3 "$SCRIPT_DIR/run_sprint4.py" "$@"
