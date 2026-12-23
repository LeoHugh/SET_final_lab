#!/usr/bin/env bash
# EC1 smoke gate skeleton (Sprint 0 scaffold, PBI-06 completes it in Sprint 1).
#
#   tests/qa-suite/ec1/smoke.sh                  # run against the deployed stack
#   tests/qa-suite/ec1/smoke.sh --fixtures-only   # only verify the versioned IEEE fixtures
#
# Environment overrides:
#   EC1_CORE_URL       core base url            (default http://localhost:28280)
#   EC1_FRONTEND_URL   webconsole base url      (default http://localhost:28200)
#   EC1_TENANT_USER    tenant login user        (default tenant@sconnect.org)
#   EC1_TENANT_PASSWORD tenant login password   (default tenant)
set -uo pipefail

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../.." && pwd)"
core_url="${EC1_CORE_URL:-http://localhost:28280}"
frontend_url="${EC1_FRONTEND_URL:-http://localhost:28200}"
tenant_user="${EC1_TENANT_USER:-tenant@sconnect.org}"
tenant_password="${EC1_TENANT_PASSWORD:-tenant}"
fixtures_only=0
if [[ "${1:-}" == "--fixtures-only" ]]; then
  fixtures_only=1
fi

failures=0
pass() { printf '  [ok]   %s\n' "$1"; }
fail() { printf '  [FAIL] %s\n' "$1"; failures=$((failures + 1)); }
skip() { printf '  [skip] %s\n' "$1"; }

http_code() { curl -s -o /dev/null -w '%{http_code}' --max-time 10 "$@" 2>/dev/null; }

echo "== IEEE fixtures (RB-17)"
ieee_dir="$repo_root/tests/qa-suite/regression-powsybl/ieee"
for name in manifest.json \
    ieee14cdf.txt ieee30cdf.txt ieee118cdf.txt \
    ieee14-ac-baseline.json ieee14-dc-baseline.json \
    ieee30-ac-baseline.json ieee30-dc-baseline.json \
    ieee118-ac-baseline.json ieee118-dc-baseline.json; do
  if [[ -f "$ieee_dir/$name" ]]; then
    pass "$name present"
  else
    fail "$name missing"
  fi
done

if (( fixtures_only )); then
  echo
  if (( failures > 0 )); then
    echo "ec1-smoke: $failures check(s) failed"
    exit 1
  fi
  echo "ec1-smoke: fixtures ok"
  exit 0
fi

echo "== core health"
if [[ "$(http_code "$core_url/actuator/health")" == "200" ]]; then
  pass "core health endpoint"
else
  fail "core health endpoint ($core_url/actuator/health)"
fi

echo "== login"
login_body="$(curl -s --max-time 10 -X POST "$core_url/api/auth/login" \
  -H 'Content-Type: application/json' \
  -d "{\"username\":\"$tenant_user\",\"password\":\"$tenant_password\"}" 2>/dev/null)"
if printf '%s' "$login_body" | grep -q '"token"'; then
  pass "tenant login ($tenant_user)"
else
  fail "tenant login ($tenant_user)"
fi

echo "== webconsole"
code="$(http_code "$frontend_url/")"
if [[ "$code" == "200" ]]; then
  pass "webconsole reachable ($frontend_url)"
else
  fail "webconsole reachable ($frontend_url, got ${code:-none})"
fi

echo "== simulation role entry (Sprint 1 PBI-06)"
skip "simulation role entry check pending simulation-service API freeze"

echo "== IEEE 14 load flow (Sprint 1 PBI-06)"
skip "IEEE 14 load flow check pending simulation-service API freeze"

echo
if (( failures > 0 )); then
  echo "ec1-smoke: $failures check(s) failed"
  exit 1
fi
echo "ec1-smoke: all active checks passed"
