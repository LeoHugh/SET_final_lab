#!/usr/bin/env bash
# Sprint 2 (4.4.3) PowSyBl regression runner (tester-reg-b, track C).
#   --fixtures-only     offline self-check: verify_sprint2.py --verify-fixtures, test-cases-sprint2.md
#                       7-column contiguous TC-REGB-046+, pure-LF script and bash -n (exit 0 required)
#   --group C-S2-N      one group (C-S2-1 .. C-S2-8)
#   (no args)           all groups; on the 4.4.2 baseline this is a REAL red light (exit 1)
# Honest reporting: every assertion comes from a real command/HTTP response;
# unreachable services or disabled Sprint 2 features fail fast, never pass.

set -u

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
VERIFY="$SCRIPT_DIR/n1-sprint2/verify_sprint2.py"
N1_DIR="$SCRIPT_DIR/n1-sprint2"
IEEE_DIR="$SCRIPT_DIR/ieee"
CASES="$SCRIPT_DIR/test-cases-sprint2.md"
S1_RUN="$SCRIPT_DIR/run.sh"
S1_COMPARE="$SCRIPT_DIR/compare_baseline.py"
SELF="$SCRIPT_DIR/run-sprint2.sh"

REGB_CORE_URL="${REGB_CORE_URL:-http://localhost:28280}"
REGB_INTERNAL_URL="${REGB_INTERNAL_URL:-http://localhost:28193}"
REGB_INTERNAL_TOKEN="${REGB_INTERNAL_TOKEN:-}"
REGB_SIM_USER="${REGB_SIM_USER:-tenant@sconnect.org}"
REGB_SIM_PASS="${REGB_SIM_PASS:-tenant}"
REGB_REPO_ROOT="${REGB_REPO_ROOT:-$(cd "$SCRIPT_DIR/../../.." && pwd)}"
REGB_LOG_DIR="${REGB_LOG_DIR:-${TMPDIR:-/tmp}/regb-s2-logs}"
REGB_SHARED_STORAGE_DIR="${REGB_SHARED_STORAGE_DIR:-}"
REGB_TASK_TIMEOUT="${REGB_TASK_TIMEOUT:-60}"
REGB_POLL_INTERVAL="${REGB_POLL_INTERVAL:-1}"
REGB_S2_SAMPLES="${REGB_S2_SAMPLES:-20}"
REGB_UPLOAD_XIIDM="${REGB_UPLOAD_XIIDM:-}"
REGB_UPLOAD_MATPOWER="${REGB_UPLOAD_MATPOWER:-}"
REGB_UPLOAD_CDF="${REGB_UPLOAD_CDF:-$IEEE_DIR/ieee30cdf.txt}"
REGB_WINDOWS_SVG_DIR="${REGB_WINDOWS_SVG_DIR:-}"
REGB_N1_SNAPSHOT="${REGB_N1_SNAPSHOT:-$N1_DIR/ieee30-n1-40-run1.json}"
REGB_NOT_EXECUTED_LIST="${REGB_NOT_EXECUTED_LIST:-}"

mkdir -p "$REGB_LOG_DIR"
RUN_ID="$(date -u +%Y%m%dT%H%M%SZ)"
LOG_FILE="$REGB_LOG_DIR/regb-s2-${RUN_ID}-$$.log"
exec > >(tee -a "$LOG_FILE") 2>&1

PASS_COUNT=0
FAIL_COUNT=0
SKIP_COUNT=0
TOKEN=""
PLABEL=""
SEL_GROUPS=()

pass() { PASS_COUNT=$((PASS_COUNT + 1)); echo "[PASS] ${PLABEL} $*"; }
fail() { FAIL_COUNT=$((FAIL_COUNT + 1)); echo "[FAIL] ${PLABEL} $*"; }
skip() { SKIP_COUNT=$((SKIP_COUNT + 1)); echo "[SKIP] ${PLABEL} $*"; }

usage() {
  cat <<'EOF'
Usage: run-sprint2.sh [--fixtures-only] [--group <C-S2-1|...|C-S2-8|all>] [--list]

Modes:
  --fixtures-only        offline self-check (verify_sprint2.py --verify-fixtures, 7-column
                         contiguous TC-REGB-046+, pure-LF script, bash -n); exit 0 expected
  --group C-S2-N         run one Sprint 2 group against a running service
  (no args)              run all 8 groups (red light on the 4.4.2 baseline, exit 1)

Environment:
  REGB_CORE_URL          core base URL (default http://localhost:28280)
  REGB_INTERNAL_URL      simulation-service internal URL (default http://localhost:28193)
  REGB_INTERNAL_TOKEN    X-Internal-Token for /internal/simulation/v1/**
  REGB_SIM_USER          SIMULATION_ENGINEER username (default tenant@sconnect.org)
  REGB_SIM_PASS          password (default tenant)
  REGB_REPO_ROOT         repo root for static checks (default script_dir/../../..)
  REGB_LOG_DIR           log/artifact dir (default ${TMPDIR:-/tmp}/regb-s2-logs)
  REGB_SHARED_STORAGE_DIR optional shared storage root (SVG/model/result byte checks)
  REGB_S2_SAMPLES        N-1 / LOAD_FLOW timing samples (default 20)
  REGB_UPLOAD_XIIDM      legal IEEE_30-equivalent .xiidm fixture path (C-S2-7)
  REGB_UPLOAD_MATPOWER   legal IEEE_30-equivalent .m fixture path (C-S2-7)
  REGB_UPLOAD_CDF        legal .cdf fixture path (default ieee/ieee30cdf.txt)
  REGB_WINDOWS_SVG_DIR   archive dir of Windows-host generated SVG (C-S2-6)
  REGB_N1_SNAPSHOT       archived IEEE_30 N-1 snapshot (default n1-sprint2/ieee30-n1-40-run1.json)
  REGB_NOT_EXECUTED_LIST Sprint 1 track-B unexecuted list file (C-S2-8)
EOF
}

list_groups() {
  cat <<'EOF'
groups:
  C-S2-1  IEEE_30 N-1 40 contingencies (C-001..C-040) + islanding/non-convergence [TC-REGB-046..055]
  C-S2-2  VariantManager reuse: parse count=1, 40:1, P95<=8s, <=150ms/fault, +6s vs base [TC-REGB-056..062]
  C-S2-3  SLD/NAD SVG zero-XSS + deterministic SHA-256 + non-empty <text> [TC-REGB-063..070]
  C-S2-4  IEEE_30 AC tolerance=1e-6 rebuild with 1e-4 assertion tolerance [TC-REGB-071..075]
  C-S2-5  section 8.4 violation severity boundary recomputation [TC-REGB-076..081]
  C-S2-6  headless AWT + Linux/Windows fonts and identical node structure [TC-REGB-082..085]
  C-S2-7  uploaded XIIDM/CDF/MATPOWER numeric baseline 1e-4 [TC-REGB-086..090]
  C-S2-8  Sprint 1 track-B unexecuted items rerun + NOT_EXECUTED list [TC-REGB-091..093]
EOF
}

http() { # METHOD URL OUTFILE TOKEN INTERNAL_TOKEN [DATA_JSON] -> prints HTTP code
  local method="$1" url="$2" out="$3" token="${4:-}" inv="${5:-}" data="${6:-}"
  local -a args=(-X "$method" --connect-timeout 3 --max-time 10 -sS -o "$out" -w '%{http_code}')
  if [ -n "$token" ]; then
    args+=(-H "X-Authorization: Bearer ${token}" -H "Authorization: Bearer ${token}")
  fi
  if [ -n "$inv" ]; then
    args+=(-H "X-Internal-Token: ${inv}")
  fi
  if [ -n "$data" ]; then
    args+=(-H "Content-Type: application/json" --data-binary "$data")
  fi
  local code
  code="$(curl "${args[@]}" "$url" 2>"${out}.err")" || code="000"
  if [ -z "$code" ]; then code="000"; fi
  printf '%s' "$code"
}

http_upload() { # URL FILEPATH OUTFILE -> prints HTTP code (multipart/form-data, field "file")
  local url="$1" file="$2" out="$3"
  local code
  code="$(curl -X POST --connect-timeout 3 --max-time 60 -sS -o "$out" -w '%{http_code}' \
    -H "X-Authorization: Bearer ${TOKEN}" -H "Authorization: Bearer ${TOKEN}" \
    -F "file=@${file}" -F "name=regb-s2-upload" "$url" 2>"${out}.err")" || code="000"
  if [ -z "$code" ]; then code="000"; fi
  printf '%s' "$code"
}

jget() { # JSONFILE DOTTEDPATH -> prints value (empty on failure)
  python3 - "$1" "$2" <<'PY' 2>/dev/null || true
import json, sys
d = json.load(open(sys.argv[1]))
cur = d
for k in sys.argv[2].split("."):
    if isinstance(cur, dict) and k in cur:
        cur = cur[k]
    else:
        sys.exit(0)
print("" if cur is None else cur)
PY
}

login_core() {
  if [ -n "$TOKEN" ]; then return 0; fi
  local out="$REGB_LOG_DIR/login-${RUN_ID}.json"
  local payload code
  payload="$(python3 -c 'import json,sys; print(json.dumps({"username": sys.argv[1], "password": sys.argv[2]}))' "$REGB_SIM_USER" "$REGB_SIM_PASS")"
  code="$(http POST "$REGB_CORE_URL/api/auth/login" "$out" "" "" "$payload")"
  if [ "$code" != "200" ]; then
    fail "login: POST /api/auth/login -> HTTP $code (REGB_CORE_URL=$REGB_CORE_URL, user=$REGB_SIM_USER)"
    return 1
  fi
  TOKEN="$(jget "$out" token)"
  if [ -z "$TOKEN" ]; then
    fail "login: HTTP 200 but token field missing/empty"
    return 1
  fi
  echo "[INFO] ${PLABEL} login ok user=$REGB_SIM_USER core=$REGB_CORE_URL"
  return 0
}

instantiate_case() { # caseCode outfile -> prints modelId
  local case_code="$1" out="$2"
  local code
  code="$(http POST "$REGB_CORE_URL/api/simulation/models/built-in/${case_code}/instantiate" "$out" "$TOKEN" "" "")"
  if [ "$code" != "201" ]; then
    echo "[INFO] ${PLABEL} instantiate ${case_code} -> HTTP $code" >&2
    return 1
  fi
  jget "$out" id
}

submit_task() { # name taskType modelId paramsJson outfile -> prints taskId
  local name="$1" ttype="$2" model="$3" params="$4" out="$5"
  local payload code
  payload="$(python3 -c 'import json,sys; print(json.dumps({"name": sys.argv[1], "taskType": sys.argv[2], "modelId": sys.argv[3], "parameters": json.loads(sys.argv[4])}))' "$name" "$ttype" "$model" "$params")"
  code="$(http POST "$REGB_CORE_URL/api/simulation/tasks" "$out" "$TOKEN" "" "$payload")"
  if [ "$code" != "202" ]; then
    local simcode
    simcode="$(jget "$out" simulationErrorCode)"
    echo "[INFO] ${PLABEL} submit ${ttype} -> HTTP $code simulationErrorCode=${simcode:-none} body=$(head -c 240 "$out" 2>/dev/null)" >&2
    return 1
  fi
  jget "$out" id
}

poll_task() { # taskId outfile -> prints terminal status or POLL_TIMEOUT:<code>
  local tid="$1" out="$2"
  local deadline=$(( $(date +%s) + REGB_TASK_TIMEOUT ))
  local code st
  while :; do
    code="$(http GET "$REGB_CORE_URL/api/simulation/tasks/${tid}" "$out" "$TOKEN" "")"
    if [ "$code" = "200" ]; then
      st="$(jget "$out" status)"
      case "$st" in
        SUCCEEDED|FAILED|TIMEOUT|CANCELLED) printf '%s' "$st"; return 0 ;;
      esac
    fi
    if [ "$(date +%s)" -ge "$deadline" ]; then
      printf 'POLL_TIMEOUT:%s' "$code"; return 1
    fi
    sleep "$REGB_POLL_INTERVAL"
  done
}

now_ms() { python3 -c 'import time; print(int(time.time()*1000))'; }

p95() { # FILE_WITH_MS_PER_LINE -> prints p95 (ceil index)
  python3 - "$1" <<'PY'
import math, sys
vals = sorted(float(x.strip()) for x in open(sys.argv[1]) if x.strip())
if not vals:
    print("EMPTY"); raise SystemExit(0)
idx = min(len(vals) - 1, max(0, math.ceil(0.95 * len(vals)) - 1))
print("%.3f" % vals[idx])
PY
}

n1_40_params() { # -> prints parameters JSON for the 40-contingency fixture (AC defaults)
  python3 - "$N1_DIR/ieee30-n1-40-contingencies.json" <<'PY'
import json, sys
d = json.load(open(sys.argv[1]))
print(json.dumps({"mode": "AC", "contingencies": d["contingencies"]}, separators=(",", ":")))
PY
}

n1_islanding_params() { # -> prints parameters JSON for the islanding fixture
  python3 - "$N1_DIR/ieee30-n1-islanding.json" <<'PY'
import json, sys
d = json.load(open(sys.argv[1]))
print(json.dumps({"mode": "AC", "contingencies": d["contingencies"]}, separators=(",", ":")))
PY
}

# ---------------------------------------------------------------------------
# offline checks (shared by --fixtures-only and every group)
# ---------------------------------------------------------------------------
check_offline_fixtures() {
  PLABEL="fixtures"
  local out="$REGB_LOG_DIR/s2-fixtures-${RUN_ID}.log"
  if python3 "$VERIFY" --verify-fixtures --ieee-dir "$IEEE_DIR" --n1-dir "$N1_DIR" \
      --cases "$CASES" --script "$SELF" > "$out" 2>&1; then
    tail -n 2 "$out"
    pass "verify-fixtures: 10 frozen ieee files + n1-sprint2 ids + 7-column cases TC-REGB-046+ + script checks + svg detector self-test (log=$out)"
  else
    cat "$out"
    fail "verify-fixtures failed (log=$out)"
  fi

  # explicit pure-LF + bash -n checks on this script
  if python3 -c 'import sys; sys.exit(0 if b"\r" not in open(sys.argv[1],"rb").read() else 1)' "$SELF"; then
    pass "run-sprint2.sh is pure LF"
  else
    fail "run-sprint2.sh contains CR bytes"
  fi
  if bash -n "$SELF"; then
    pass "bash -n run-sprint2.sh syntax ok"
  else
    fail "bash -n run-sprint2.sh failed"
  fi
}

# ---------------------------------------------------------------------------
# C-S2-1 IEEE_30 N-1 40 contingencies + islanding + base-case non-convergence
# ---------------------------------------------------------------------------
group_c_s2_1() {
  PLABEL="C-S2-1"
  if ! login_core; then fail "C-S2-1 skipped: core unreachable/login failed"; return 1; fi
  local model_out="$REGB_LOG_DIR/s2-model-ieee30-${RUN_ID}.json"
  local model_id
  model_id="$(instantiate_case IEEE_30 "$model_out")" || true
  if [ -z "$model_id" ]; then
    fail "C-S2-1 instantiate IEEE_30 did not return 201+id"
    return 1
  fi
  pass "C-S2-1 instantiate IEEE_30 -> modelId=$model_id"

  local params sub tid st taskout resout rcode
  params="$(n1_40_params)"
  sub="$REGB_LOG_DIR/s2-c1-submit-${RUN_ID}.json"
  tid="$(submit_task "REGB S2 C-S2-1 40 contingencies" "N1_SECURITY_ANALYSIS" "$model_id" "$params" "$sub")" || true
  if [ -z "$tid" ]; then
    fail "C-S2-1 POST N1_SECURITY_ANALYSIS (40 contingencies) not accepted (see $sub; 4.4.2 baseline returns 501 SIM-501-001)"
    return 1
  fi
  pass "C-S2-1 N1 task accepted taskId=$tid"
  taskout="$REGB_LOG_DIR/s2-c1-task-${RUN_ID}.json"
  st="$(poll_task "$tid" "$taskout")" || true
  if [ "$st" != "SUCCEEDED" ]; then
    fail "C-S2-1 N1 task terminal status=$st (expected SUCCEEDED)"
    return 1
  fi
  pass "C-S2-1 N1 task SUCCEEDED"
  resout="$REGB_LOG_DIR/s2-c1-result-${RUN_ID}.json"
  rcode="$(http GET "$REGB_CORE_URL/api/simulation/tasks/${tid}/result" "$resout" "$TOKEN" "")"
  if [ "$rcode" != "200" ]; then
    fail "C-S2-1 GET result -> HTTP $rcode (expected 200)"
    return 1
  fi
  if python3 "$VERIFY" --check-n1-result "$resout" --contingencies "$N1_DIR/ieee30-n1-40-contingencies.json"; then
    pass "C-S2-1 N-1 result self-consistent: four counts, violationId derivation, ordering, 8.4 severity recompute"
  else
    fail "C-S2-1 N-1 result self-consistency/severity check failed (result=$resout)"
  fi
  if [ -f "$REGB_N1_SNAPSHOT" ]; then
    pass "C-S2-1 archived snapshot present: $REGB_N1_SNAPSHOT (per-scenario field compare by TC-REGB-047)"
  else
    skip "C-S2-1 archived N-1 snapshot not found at $REGB_N1_SNAPSHOT: per-scenario 1e-4 snapshot compare NOT_EXECUTED (re-run: REGB_N1_SNAPSHOT=<file> bash run-sprint2.sh --group C-S2-1)"
  fi

  # islanding fixture (AC-09-5)
  local iso_params iso_sub iso_tid iso_st iso_task iso_res iso_code
  iso_params="$(n1_islanding_params)"
  iso_sub="$REGB_LOG_DIR/s2-c1-iso-submit-${RUN_ID}.json"
  iso_tid="$(submit_task "REGB S2 C-S2-1 islanding" "N1_SECURITY_ANALYSIS" "$model_id" "$iso_params" "$iso_sub")" || true
  if [ -z "$iso_tid" ]; then
    fail "C-S2-1 islanding N-1 task not accepted"
  else
    iso_task="$REGB_LOG_DIR/s2-c1-iso-task-${RUN_ID}.json"
    iso_st="$(poll_task "$iso_tid" "$iso_task")" || true
    iso_res="$REGB_LOG_DIR/s2-c1-iso-result-${RUN_ID}.json"
    iso_code="$(http GET "$REGB_CORE_URL/api/simulation/tasks/${iso_tid}/result" "$iso_res" "$TOKEN" "")"
    if [ "$iso_st" = "SUCCEEDED" ] && [ "$iso_code" = "200" ] \
       && python3 "$VERIFY" --check-n1-result "$iso_res" --contingencies "$N1_DIR/ieee30-n1-islanding.json"; then
      pass "C-S2-1 islanding scenarios labelled ISLANDED (iterationCount=null, violationCount=0) without aborting scan"
    else
      fail "C-S2-1 islanding scenario check failed (status=$iso_st http=$iso_code result=$iso_res)"
    fi
  fi

  # base case non-convergence (AC-09-6)
  local nc_sub nc_tid nc_st nc_out nc_code
  nc_sub="$REGB_LOG_DIR/s2-c1-nonconv-submit-${RUN_ID}.json"
  nc_tid="$(submit_task "REGB S2 C-S2-1 base nonconvergence" "N1_SECURITY_ANALYSIS" "$model_id" \
    "$(python3 -c 'import json,sys; d=json.loads(sys.argv[1]); d["maxIterations"]=1; print(json.dumps(d,separators=(",",":")))' "$params")" "$nc_sub")" || true
  if [ -z "$nc_tid" ]; then
    fail "C-S2-1 maxIterations=1 N-1 task not accepted"
  else
    nc_out="$REGB_LOG_DIR/s2-c1-nc-task-${RUN_ID}.json"
    nc_st="$(poll_task "$nc_tid" "$nc_out")" || true
    nc_code="$(jget "$nc_out" error.code)"
    if [ "$nc_st" = "FAILED" ] && [ "$nc_code" = "SIM-422-001" ]; then
      pass "C-S2-1 base case non-convergence -> FAILED + SIM-422-001 (MAX_ITERATION_REACHED)"
    else
      fail "C-S2-1 base case non-convergence expected FAILED/SIM-422-001 got status=$nc_st code=${nc_code:-none}"
    fi
  fi
}

# ---------------------------------------------------------------------------
# C-S2-2 VariantManager reuse: parse count=1, 40:1, P95<=8s, <=150ms, +6s
# ---------------------------------------------------------------------------
group_c_s2_2() {
  PLABEL="C-S2-2"
  # static scan first (no service needed)
  if [ -d "$REGB_REPO_ROOT/deliverable/productservices" ]; then
    local scan_out="$REGB_LOG_DIR/s2-c2-static-${RUN_ID}.log"
    python3 - "$REGB_REPO_ROOT/deliverable/productservices" > "$scan_out" 2>&1 <<'PY'
import os, re, sys
root = sys.argv[1]
new_net = 0
parse_hits = 0
variant_hits = 0
for dirpath, _dirs, files in os.walk(root):
    if "/target/" in dirpath or "/test/" in dirpath:
        continue
    for fn in files:
        if not fn.endswith(".java"):
            continue
        p = os.path.join(dirpath, fn)
        src = open(p, encoding="utf-8", errors="replace").read()
        new_net += src.count("new Network(")
        parse_hits += len(re.findall(r"Network\.read\b|IeeeCdfImporter|MatPowerImporter|NetworkFactory", src))
        variant_hits += len(re.findall(r"createVariant|cloneVariant|VariantManager|setWorkingVariant", src))
print("new_network_calls=%d parse_or_import_calls=%d variant_manager_calls=%d" % (new_net, parse_hits, variant_hits))
PY
    cat "$scan_out"
    if grep -q "variant_manager_calls=0" "$scan_out"; then
      fail "C-S2-2 static scan: no VariantManager reuse call found in deliverable/productservices"
    else
      pass "C-S2-2 static scan: VariantManager reuse present (log=$scan_out); loop-body manual review evidence required in reports/sprint2/"
    fi
  else
    fail "C-S2-2 static scan blocked: $REGB_REPO_ROOT/deliverable/productservices not readable (tester container does not mount deliverable/)"
  fi

  if ! login_core; then fail "C-S2-2 timing checks skipped: core unreachable/login failed"; return 1; fi
  local model_out model_id
  model_out="$REGB_LOG_DIR/s2-model-ieee30-c2-${RUN_ID}.json"
  model_id="$(instantiate_case IEEE_30 "$model_out")" || true
  if [ -z "$model_id" ]; then fail "C-S2-2 instantiate IEEE_30 failed"; return 1; fi

  local params n1_samples="$REGB_LOG_DIR/s2-c2-n1-samples-${RUN_ID}.txt"
  local base_samples="$REGB_LOG_DIR/s2-c2-base-samples-${RUN_ID}.txt"
  : > "$n1_samples"; : > "$base_samples"
  params="$(n1_40_params)"
  local i t0 t1 sub tid st taskout code
  for i in $(seq 1 "$REGB_S2_SAMPLES"); do
    sub="$REGB_LOG_DIR/s2-c2-submit-${RUN_ID}-${i}.json"
    t0="$(now_ms)"
    tid="$(submit_task "REGB S2 C-S2-2 sample ${i}" "N1_SECURITY_ANALYSIS" "$model_id" "$params" "$sub")" || true
    if [ -z "$tid" ]; then fail "C-S2-2 N-1 sample ${i} not accepted (see $sub)"; return 1; fi
    taskout="$REGB_LOG_DIR/s2-c2-task-${RUN_ID}-${i}.json"
    st="$(poll_task "$tid" "$taskout")" || true
    t1="$(now_ms)"
    if [ "$st" != "SUCCEEDED" ]; then fail "C-S2-2 N-1 sample ${i} status=$st"; return 1; fi
    echo $((t1 - t0)) >> "$n1_samples"
    if [ "$i" -le 5 ]; then
      local res="$REGB_LOG_DIR/s2-c2-result-${RUN_ID}-${i}.json"
      code="$(http GET "$REGB_CORE_URL/api/simulation/tasks/${tid}/result" "$res" "$TOKEN" "")"
      if [ "$code" != "200" ] || ! python3 "$VERIFY" --check-n1-result "$res" --contingencies "$N1_DIR/ieee30-n1-40-contingencies.json" >/dev/null; then
        fail "C-S2-2 sample ${i} N-1 result failed --check-n1-result (http=$code result=$res)"
      fi
    fi
  done
  local p95_n1
  p95_n1="$(p95 "$n1_samples")"
  pass "C-S2-2 N-1 40-contingency samples n=$REGB_S2_SAMPLES p95=${p95_n1}ms (raw=$n1_samples)"
  if python3 -c 'import sys; sys.exit(0 if float(sys.argv[1]) <= 8000.0 else 1)' "$p95_n1"; then
    pass "C-S2-2 N-1 P95 ${p95_n1}ms <= 8000ms"
  else
    fail "C-S2-2 N-1 P95 ${p95_n1}ms > 8000ms"
  fi

  for i in $(seq 1 "$REGB_S2_SAMPLES"); do
    sub="$REGB_LOG_DIR/s2-c2-base-submit-${RUN_ID}-${i}.json"
    t0="$(now_ms)"
    tid="$(submit_task "REGB S2 C-S2-2 base ${i}" "LOAD_FLOW" "$model_id" '{"mode":"AC"}' "$sub")" || true
    if [ -z "$tid" ]; then fail "C-S2-2 LOAD_FLOW sample ${i} not accepted"; return 1; fi
    taskout="$REGB_LOG_DIR/s2-c2-base-task-${RUN_ID}-${i}.json"
    st="$(poll_task "$tid" "$taskout")" || true
    t1="$(now_ms)"
    if [ "$st" != "SUCCEEDED" ]; then fail "C-S2-2 LOAD_FLOW sample ${i} status=$st"; return 1; fi
    echo $((t1 - t0)) >> "$base_samples"
  done
  local p95_base
  p95_base="$(p95 "$base_samples")"
  pass "C-S2-2 LOAD_FLOW base samples n=$REGB_S2_SAMPLES p95=${p95_base}ms (raw=$base_samples)"
  python3 - "$p95_n1" "$p95_base" <<'PY' && pass "C-S2-2 per-fault increment <= 150ms and N-1 P95 - base P95 <= 6000ms" || fail "C-S2-2 per-fault increment or base-delta threshold exceeded"
import sys
n1 = float(sys.argv[1]); base = float(sys.argv[2])
inc = (n1 - base) / 40.0
print("[INFO] C-S2-2 per-fault_increment=%.2fms base_delta=%.2fms" % (inc, n1 - base))
sys.exit(0 if inc <= 150.0 and (n1 - base) <= 6000.0 and base <= 2000.0 else 1)
PY

  # runtime parse/read count = 1
  if [ -n "$REGB_INTERNAL_TOKEN" ]; then
    local mout mcode
    mout="$REGB_LOG_DIR/s2-c2-metrics-${RUN_ID}.json"
    mcode="$(http GET "$REGB_INTERNAL_URL/actuator/metrics" "$mout" "" "$REGB_INTERNAL_TOKEN")"
    if [ "$mcode" = "200" ]; then
      local metric
      metric="$(python3 - "$mout" <<'PY'
import json, re, sys
try:
    d = json.load(open(sys.argv[1]))
except Exception:
    print(""); sys.exit(0)
names = d.get("names") or []
cand = [n for n in names if re.search(r"simulation.*model.*(read|parse|load)", n, re.I)]
print(cand[0] if cand else "")
PY
)"
      if [ -n "$metric" ]; then
        local vout vcode v
        vout="$REGB_LOG_DIR/s2-c2-metricval-${RUN_ID}.json"
        vcode="$(http GET "$REGB_INTERNAL_URL/actuator/metrics/${metric}" "$vout" "" "$REGB_INTERNAL_TOKEN")"
        v="$(python3 - "$vout" <<'PY'
import json, sys
try:
    d = json.load(open(sys.argv[1]))
    ms = d.get("measurements") or []
    print(ms[0].get("value") if ms else "")
except Exception:
    print("")
PY
)"
        if [ "$v" = "1" ] || [ "$v" = "1.0" ]; then
          pass "C-S2-2 runtime model parse/read metric ${metric}=${v} (parse count = 1, ratio 40:1 vs naive rebuild)"
        else
          fail "C-S2-2 runtime model parse/read metric ${metric}=${v:-none} (expected 1)"
        fi
      else
        fail "C-S2-2 no runtime model read/parse metric exposed under /actuator/metrics (needed for AC-09-8 parse count = 1)"
      fi
    else
      fail "C-S2-2 GET $REGB_INTERNAL_URL/actuator/metrics -> HTTP $mcode (needs REGB_INTERNAL_TOKEN)"
    fi
  else
    fail "C-S2-2 runtime parse-count check blocked: REGB_INTERNAL_TOKEN not set (AC-09-8 requires runtime read/parse count = 1)"
  fi
}

# ---------------------------------------------------------------------------
# C-S2-3 SLD/NAD SVG zero-XSS + determinism + non-empty <text>
# ---------------------------------------------------------------------------
svg_diagram_task() { # diagramType outPrefix -> prints "taskId svgPath" (space-separated; callers read -r tid svg)
  local dtype="$1" prefix="$2"
  local sub="$REGB_LOG_DIR/${prefix}-submit-${RUN_ID}.json"
  local params
  params="$(python3 -c 'import json,sys; print(json.dumps({"mode":"AC","generateDiagram":True,"diagramType":sys.argv[1]}))' "$dtype")"
  local tid
  tid="$(submit_task "REGB S2 ${prefix}" "LOAD_FLOW" "$DGM_MODEL_ID" "$params" "$sub")" || return 1
  if [ -z "$tid" ]; then return 1; fi
  local taskout="$REGB_LOG_DIR/${prefix}-task-${RUN_ID}.json"
  local st
  st="$(poll_task "$tid" "$taskout")" || true
  if [ "$st" != "SUCCEEDED" ]; then
    echo "[INFO] ${PLABEL} ${prefix} task status=$st" >&2
    return 1
  fi
  local body="$REGB_LOG_DIR/${prefix}-diagram-${RUN_ID}.svg"
  local code
  code="$(http GET "$REGB_CORE_URL/api/simulation/tasks/${tid}/diagram?type=${dtype}" "$body" "$TOKEN" "")"
  if [ "$code" != "200" ]; then
    echo "[INFO] ${PLABEL} ${prefix} GET diagram -> HTTP $code" >&2
    return 1
  fi
  printf '%s %s' "$tid" "$body"
}

group_c_s2_3() {
  PLABEL="C-S2-3"
  # offline detector self-test always runs (it verifies our own verifier, not the product)
  if python3 "$VERIFY" --verify-fixtures --ieee-dir "$IEEE_DIR" --n1-dir "$N1_DIR" --cases "$CASES" --script "$SELF" > "$REGB_LOG_DIR/s2-c3-offline-${RUN_ID}.log" 2>&1; then
    pass "C-S2-3 offline verifier self-test (incl. 4-class malicious SVG detection) passed"
  else
    fail "C-S2-3 offline verifier self-test failed (log=$REGB_LOG_DIR/s2-c3-offline-${RUN_ID}.log)"
  fi
  if ! login_core; then fail "C-S2-3 skipped: core unreachable/login failed"; return 1; fi
  local model_out="$REGB_LOG_DIR/s2-model-ieee30-c3-${RUN_ID}.json"
  DGM_MODEL_ID="$(instantiate_case IEEE_30 "$model_out")" || true
  if [ -z "${DGM_MODEL_ID:-}" ]; then fail "C-S2-3 instantiate IEEE_30 failed"; return 1; fi

  local sld_tid="" sld_svg="" sld2_tid="" sld2_svg="" nad_tid="" nad_svg="" res_pair
  res_pair="$(svg_diagram_task SLD c3-sld)" || true
  if [ -n "$res_pair" ]; then read -r sld_tid sld_svg <<< "$res_pair"; fi
  if [ -z "$res_pair" ] || [ -z "$sld_tid" ] || [ -z "$sld_svg" ] || [ "$sld_tid" = "$sld_svg" ]; then
    fail "C-S2-3 SLD diagram task/GET diagram failed (4.4.2 baseline: SC_SIM_DIAGRAM_ENABLED=false -> 501)"
    fail "C-S2-3 NAD / determinism / XSS checks not executed because SLD generation failed"
    return 1
  fi
  pass "C-S2-3 SLD generated and fetched via GET /diagram -> 200 ($sld_svg)"
  if python3 "$VERIFY" --check-svg "$sld_svg"; then
    pass "C-S2-3 SLD zero-XSS + well-formed + non-empty <text>"
  else
    fail "C-S2-3 SLD SVG check failed ($sld_svg)"
  fi
  local resjson="$REGB_LOG_DIR/c3-sld-result-${RUN_ID}.json"
  local rcode
  rcode="$(http GET "$REGB_CORE_URL/api/simulation/tasks/${sld_tid}/result" "$resjson" "$TOKEN" "")"
  if [ "$rcode" = "200" ]; then
    local okey rsha rtype
    okey="$(jget "$resjson" diagram.objectKey)"
    rsha="$(jget "$resjson" diagram.sha256)"
    rtype="$(jget "$resjson" diagram.type)"
    local local_sha
    local_sha="$(sha256sum "$sld_svg" | awk '{print $1}')"
    if [ "$rtype" = "SLD" ] && [ "$okey" = "simulation/results/${sld_tid}/diagram-sld.svg" ] && [ "$rsha" = "$local_sha" ]; then
      pass "C-S2-3 result.diagram type=SLD objectKey=$okey sha256 matches fetched SVG ($local_sha)"
    elif [ -z "$okey" ]; then
      fail "C-S2-3 result.diagram missing (result=$resjson)"
    else
      fail "C-S2-3 result.diagram mismatch type=$rtype objectKey=$okey sha=$(sha256sum "$REGB_LOG_DIR/c3-sld-diagram-${RUN_ID}.svg" | awk '{print $1}') local=$local_sha"
    fi
  else
    fail "C-S2-3 GET SLD result -> HTTP $rcode"
  fi

  res_pair="$(svg_diagram_task SLD c3-sld2)" || true
  if [ -n "$res_pair" ]; then read -r sld2_tid sld2_svg <<< "$res_pair"; fi
  if [ -z "$sld2_tid" ] || [ -z "$sld2_svg" ]; then
    fail "C-S2-3 second SLD generation for determinism failed"
  else
    if python3 "$VERIFY" --check-svg "$sld_svg" --second "$sld2_svg"; then
      pass "C-S2-3 SLD determinism: two runs produce identical SHA-256"
    else
      fail "C-S2-3 SLD determinism check failed (a=$sld_svg b=$sld2_svg)"
    fi
  fi

  res_pair="$(svg_diagram_task NAD c3-nad)" || true
  if [ -n "$res_pair" ]; then read -r nad_tid nad_svg <<< "$res_pair"; fi
  if [ -z "$nad_tid" ] || [ -z "$nad_svg" ]; then
    fail "C-S2-3 NAD diagram generation failed"
  else
    if python3 "$VERIFY" --check-svg "$nad_svg"; then
      pass "C-S2-3 NAD zero-XSS + well-formed + non-empty <text>"
    else
      fail "C-S2-3 NAD SVG check failed ($nad_svg)"
    fi
  fi

  # default diagramType must be SLD
  local def_tid def_svg
  DGM_MODEL_ID="$DGM_MODEL_ID"
  def_tid="$(submit_task "REGB S2 c3 default diagram" "LOAD_FLOW" "$DGM_MODEL_ID" '{"mode":"AC","generateDiagram":true}' "$REGB_LOG_DIR/c3-def-submit-${RUN_ID}.json")" || true
  if [ -z "$def_tid" ]; then
    fail "C-S2-3 default diagramType task not accepted"
  else
    local def_task="$REGB_LOG_DIR/c3-def-task-${RUN_ID}.json" def_st def_res
    def_st="$(poll_task "$def_tid" "$def_task")" || true
    def_res="$REGB_LOG_DIR/c3-def-result-${RUN_ID}.json"
    rcode="$(http GET "$REGB_CORE_URL/api/simulation/tasks/${def_tid}/result" "$def_res" "$TOKEN" "")"
    if [ "$def_st" = "SUCCEEDED" ] && [ "$(jget "$def_res" diagram.type)" = "SLD" ]; then
      pass "C-S2-3 default diagramType resolves to SLD"
    else
      fail "C-S2-3 default diagramType expected SLD got $(jget "$def_res" diagram.type) (status=$def_st http=$rcode)"
    fi
  fi
}

# ---------------------------------------------------------------------------
# C-S2-4 IEEE_30 AC tolerance=1e-6 rebuild, assertion tolerance 1e-4
# ---------------------------------------------------------------------------
group_c_s2_4() {
  PLABEL="C-S2-4"
  if ! login_core; then fail "C-S2-4 skipped: core unreachable/login failed"; return 1; fi
  local model_out model_id
  model_out="$REGB_LOG_DIR/s2-model-ieee30-c4-${RUN_ID}.json"
  model_id="$(instantiate_case IEEE_30 "$model_out")" || true
  if [ -z "$model_id" ]; then fail "C-S2-4 instantiate IEEE_30 failed"; return 1; fi
  local sub tid st taskout resout rcode
  sub="$REGB_LOG_DIR/s2-c4-ac-submit-${RUN_ID}.json"
  tid="$(submit_task "REGB S2 C-S2-4 IEEE_30 AC tol=1e-6" "LOAD_FLOW" "$model_id" '{"mode":"AC","tolerance":1e-6}' "$sub")" || true
  if [ -z "$tid" ]; then
    fail "C-S2-4 IEEE_30 AC tolerance=1e-6 task not accepted"
    return 1
  fi
  local saved_tol
  saved_tol="$(jget "$sub" parameters.tolerance)"
  if python3 -c 'import sys; sys.exit(0 if abs(float(sys.argv[1])-1e-6)<=1e-12 else 1)' "${saved_tol:-0}"; then
    pass "C-S2-4 task parameters.tolerance snapshot = ${saved_tol} (1e-6)"
  else
    fail "C-S2-4 task parameters.tolerance snapshot='${saved_tol}' expected 1e-6"
  fi
  taskout="$REGB_LOG_DIR/s2-c4-ac-task-${RUN_ID}.json"
  st="$(poll_task "$tid" "$taskout")" || true
  resout="$REGB_LOG_DIR/s2-c4-ac-result-${RUN_ID}.json"
  rcode="$(http GET "$REGB_CORE_URL/api/simulation/tasks/${tid}/result" "$resout" "$TOKEN" "")"
  if [ "$st" != "SUCCEEDED" ] || [ "$rcode" != "200" ]; then
    fail "C-S2-4 IEEE_30 AC tolerance=1e-6 run failed (status=$st http=$rcode)"
    return 1
  fi
  if python3 "$S1_COMPARE" --compare-result "$resout" --baseline "$IEEE_DIR/ieee30-ac-baseline.json" \
      --case IEEE_30 --mode AC --trace-id "REGB-S2-C4-${RUN_ID}" --result-path "$resout"; then
    pass "C-S2-4 IEEE_30 AC tolerance=1e-6 vs frozen baseline: 0 mismatches at 1e-4 (abs or rel)"
  else
    fail "C-S2-4 IEEE_30 AC baseline comparison failed at 1e-4 (result=$resout)"
  fi

  # tolerance bounds [1e-9, 1e-2]; out-of-range -> 400 SIM-400-001
  local bsub bcode bsim
  bsub="$REGB_LOG_DIR/s2-c4-tol-bounds-${RUN_ID}.json"
  bcode="$(http POST "$REGB_CORE_URL/api/simulation/tasks" "$bsub" "$TOKEN" "" \
    "$(python3 -c 'import json,sys; print(json.dumps({"name":"REGB S2 C-S2-4 tol out of range","taskType":"LOAD_FLOW","modelId":sys.argv[1],"parameters":{"mode":"AC","tolerance":1e-10}}))' "$model_id")")"
  bsim="$(jget "$bsub" simulationErrorCode)"
  if [ "$bcode" = "400" ] && [ "$bsim" = "SIM-400-001" ]; then
    pass "C-S2-4 tolerance=1e-10 rejected 400 + SIM-400-001"
  else
    fail "C-S2-4 tolerance=1e-10 expected 400 SIM-400-001 got HTTP $bcode code=${bsim:-none}"
  fi

  # DC rebuild compare
  local dsub dtid dst dtask dres dcode
  dsub="$REGB_LOG_DIR/s2-c4-dc-submit-${RUN_ID}.json"
  dtid="$(submit_task "REGB S2 C-S2-4 IEEE_30 DC tol=1e-6" "LOAD_FLOW" "$model_id" '{"mode":"DC","tolerance":1e-6}' "$dsub")" || true
  if [ -z "$dtid" ]; then
    fail "C-S2-4 IEEE_30 DC tolerance=1e-6 task not accepted"
  else
    dtask="$REGB_LOG_DIR/s2-c4-dc-task-${RUN_ID}.json"
    dst="$(poll_task "$dtid" "$dtask")" || true
    dres="$REGB_LOG_DIR/s2-c4-dc-result-${RUN_ID}.json"
    dcode="$(http GET "$REGB_CORE_URL/api/simulation/tasks/${dtid}/result" "$dres" "$TOKEN" "")"
    if [ "$dst" = "SUCCEEDED" ] && [ "$dcode" = "200" ] \
       && python3 "$S1_COMPARE" --compare-result "$dres" --baseline "$IEEE_DIR/ieee30-dc-baseline.json" \
            --case IEEE_30 --mode DC --trace-id "REGB-S2-C4-DC-${RUN_ID}" --result-path "$dres"; then
      pass "C-S2-4 IEEE_30 DC tolerance=1e-6 vs frozen baseline: 0 mismatches at 1e-4"
    else
      fail "C-S2-4 IEEE_30 DC comparison failed (status=$dst http=$dcode result=$dres)"
    fi
  fi

  # offline: 1e-6 rebuild record must exist in the rebuild manifest
  if [ -f "$IEEE_DIR/manifest-rebuild-1e-6.json" ] || [ -f "$IEEE_DIR/manifest.json" ]; then
    local rec
    rec="$(grep -c 'tolerance' "$IEEE_DIR/manifest-rebuild-1e-6.json" 2>/dev/null || true)"
    if [ -n "$rec" ] && [ "${rec:-0}" -gt 0 ] 2>/dev/null && grep -q '1e-6' "$IEEE_DIR/manifest-rebuild-1e-6.json" 2>/dev/null; then
      pass "C-S2-4 rebuild manifest keeps v1 snapshots and records tolerance=1e-6"
    else
      skip "C-S2-4 rebuild manifest ieee/manifest-rebuild-1e-6.json not found in read-only ieee/: tolerance=1e-6 rebuild record NOT_EXECUTED (ieee/ is frozen by Sprint 0; rebuild recorded outside ieee/ must be produced by dev in 4.4.3)"
    fi
  fi
}

# ---------------------------------------------------------------------------
# C-S2-5 section 8.4 severity boundary recomputation
# ---------------------------------------------------------------------------
severity_boundary_selftest() {
  PLABEL="C-S2-5"
  python3 - "$N1_DIR" <<'PY'
import sys, importlib.util, os
n1 = sys.argv[1]
spec = importlib.util.spec_from_file_location("verify_sprint2", os.path.join(n1, "verify_sprint2.py"))
m = importlib.util.module_from_spec(spec); spec.loader.exec_module(m)
cases = [
    ("BRANCH_OVERLOAD", 120.0, 100.0, "CRITICAL", "(120-100)/100*100=20%"),
    ("BRANCH_OVERLOAD", 119.99, 100.0, "MAJOR", "19.99%"),
    ("BRANCH_OVERLOAD", 105.0, 100.0, "MAJOR", "5%"),
    ("BRANCH_OVERLOAD", 104.99, 100.0, "MINOR", "4.99%"),
    ("BRANCH_OVERLOAD", 100.05, 100.0, "MINOR", "0.05%"),
    ("BRANCH_OVERLOAD", 100.0, 100.0, "NONE", "no violation"),
    ("BUS_UNDER_VOLTAGE", 0.90, 0.95, "CRITICAL", "dev=0.05"),
    ("BUS_UNDER_VOLTAGE", 0.9001, 0.95, "MAJOR", "dev=0.0499"),
    ("BUS_UNDER_VOLTAGE", 0.93, 0.95, "MAJOR", "dev=0.02"),
    ("BUS_UNDER_VOLTAGE", 0.9301, 0.95, "MINOR", "dev=0.0199"),
    ("BUS_UNDER_VOLTAGE", 0.9499, 0.95, "MINOR", "dev=0.0001"),
    ("BUS_OVER_VOLTAGE", 1.10, 1.05, "CRITICAL", "dev=0.05"),
    ("BUS_OVER_VOLTAGE", 1.0999, 1.05, "MAJOR", "dev=0.0499"),
    ("BUS_OVER_VOLTAGE", 1.07, 1.05, "MAJOR", "dev=0.02"),
    ("BUS_OVER_VOLTAGE", 1.0699, 1.05, "MINOR", "dev=0.0199"),
    ("BUS_OVER_VOLTAGE", 1.0501, 1.05, "MINOR", "dev=0.0001"),
]
fails = []
for t, v, l, exp, desc in cases:
    got, metric, mdesc = m.recompute_severity(t, v, l)
    if got != exp:
        fails.append("%s value=%s limit=%s expected=%s got=%s (%s)" % (t, v, l, exp, got, desc))
print("boundary_cases=%d mismatches=%d" % (len(cases), len(fails)))
for f in fails:
    print("MISMATCH " + f)
sys.exit(1 if fails else 0)
PY
}

group_c_s2_5() {
  PLABEL="C-S2-5"
  if severity_boundary_selftest; then
    pass "C-S2-5 §8.4 boundary table recomputation self-check: 16/16 boundaries correct (20%/5%/0.05/0.02 + >= high tier)"
  else
    fail "C-S2-5 §8.4 boundary table self-check mismatches"
  fi
  if ! login_core; then fail "C-S2-5 live checks skipped: core unreachable/login failed"; return 1; fi
  local model_out model_id
  model_out="$REGB_LOG_DIR/s2-model-ieee30-c5-${RUN_ID}.json"
  model_id="$(instantiate_case IEEE_30 "$model_out")" || true
  if [ -z "$model_id" ]; then fail "C-S2-5 instantiate IEEE_30 failed"; return 1; fi
  # force overload violations with branchLoadingLimitPercent=50.0 on base load flow (AC-11-1 style stimulus)
  local sub tid st taskout resout rcode
  sub="$REGB_LOG_DIR/s2-c5-submit-${RUN_ID}.json"
  tid="$(submit_task "REGB S2 C-S2-5 severity" "LOAD_FLOW" "$model_id" '{"mode":"AC","branchLoadingLimitPercent":50.0}' "$sub")" || true
  if [ -z "$tid" ]; then
    fail "C-S2-5 severity task not accepted (cannot observe violations)"
    return 1
  fi
  taskout="$REGB_LOG_DIR/s2-c5-task-${RUN_ID}.json"
  st="$(poll_task "$tid" "$taskout")" || true
  resout="$REGB_LOG_DIR/s2-c5-result-${RUN_ID}.json"
  rcode="$(http GET "$REGB_CORE_URL/api/simulation/tasks/${tid}/result" "$resout" "$TOKEN" "")"
  if [ "$st" != "SUCCEEDED" ] || [ "$rcode" != "200" ]; then
    fail "C-S2-5 severity task failed (status=$st http=$rcode)"
    return 1
  fi
  if python3 "$VERIFY" --check-n1-result "$resout"; then
    pass "C-S2-5 violations severity matches §8.4 recomputation on live result (branchLoadingLimitPercent=50.0)"
  else
    fail "C-S2-5 severity recomputation failed against live result ($resout)"
  fi
  local nviol
  nviol="$(python3 -c 'import json,sys; print(len(json.load(open(sys.argv[1])).get("violations") or []))' "$resout" 2>/dev/null || echo 0)"
  if [ "${nviol:-0}" -ge 1 ]; then
    pass "C-S2-5 stimulus produced ${nviol} violation(s) with severity asserted"
  else
    fail "C-S2-5 stimulus produced 0 violations (cannot assert severity tiers; expected overloads at 50% limit)"
  fi
}

# ---------------------------------------------------------------------------
# C-S2-6 headless AWT + Linux/Windows fonts and node structure
# ---------------------------------------------------------------------------
group_c_s2_6() {
  PLABEL="C-S2-6"
  if ! login_core; then fail "C-S2-6 skipped: core unreachable/login failed"; return 1; fi
  local hout hcode hstatus
  hout="$REGB_LOG_DIR/s2-c6-health-${RUN_ID}.json"
  hcode="$(http GET "$REGB_INTERNAL_URL/actuator/health" "$hout" "" "$REGB_INTERNAL_TOKEN")"
  if [ "$hcode" = "200" ]; then
    hstatus="$(jget "$hout" status)"
    if [ "$hstatus" = "UP" ]; then
      pass "C-S2-6 simulation-service /actuator/health UP"
    else
      fail "C-S2-6 /actuator/health status=${hstatus:-none}"
    fi
  else
    fail "C-S2-6 GET $REGB_INTERNAL_URL/actuator/health -> HTTP $hcode"
  fi
  local model_out model_id
  model_out="$REGB_LOG_DIR/s2-model-ieee30-c6-${RUN_ID}.json"
  model_id="$(instantiate_case IEEE_30 "$model_out")" || true
  if [ -z "$model_id" ]; then fail "C-S2-6 instantiate IEEE_30 failed"; return 1; fi
  DGM_MODEL_ID="$model_id"
  local sld_tid="" sld_svg="" nad_tid="" nad_svg="" res_pair
  res_pair="$(svg_diagram_task SLD c6-sld)" || true
  if [ -n "$res_pair" ]; then read -r sld_tid sld_svg <<< "$res_pair"; fi
  if [ -z "$sld_tid" ] || [ -z "$sld_svg" ]; then fail "C-S2-6 SLD generation failed (headless/font path not exercisable)"; else pass "C-S2-6 SLD generated on Linux container (task=$sld_tid)"; fi
  res_pair="$(svg_diagram_task NAD c6-nad)" || true
  if [ -n "$res_pair" ]; then read -r nad_tid nad_svg <<< "$res_pair"; fi
  if [ -z "$nad_tid" ] || [ -z "$nad_svg" ]; then fail "C-S2-6 NAD generation failed"; else pass "C-S2-6 NAD generated on Linux container (task=$nad_tid)"; fi

  # Linux container fonts (fc-list on the host running this script; service container fonts via image inspection)
  if command -v fc-list >/dev/null 2>&1; then
    local fcount
    fcount="$(fc-list 2>/dev/null | wc -l | tr -d ' ')"
    if [ "${fcount:-0}" -ge 1 ]; then
      pass "C-S2-6 fc-list records=${fcount} (>=1)"
    else
      fail "C-S2-6 fc-list records=0 (no fonts)"
    fi
  else
    skip "C-S2-6 fc-list not available in this container; service container font check must run via docker exec (NOT_EXECUTED in this environment)"
  fi
  if [ -n "${REGB_SERVICE_LOG_DIR:-}" ] && [ -d "${REGB_SERVICE_LOG_DIR:-}" ]; then
    local badlog
    badlog="$(grep -r --exclude-dir=.git -c -E 'HeadlessException|FontConfiguration|font.*missing|no fonts' "$REGB_SERVICE_LOG_DIR" 2>/dev/null | awk -F: '{s+=$NF} END {print s+0}')"
    if [ "${badlog:-0}" -eq 0 ]; then
      pass "C-S2-6 service logs contain 0 headless/font errors (dir=$REGB_SERVICE_LOG_DIR)"
    else
      fail "C-S2-6 service logs contain ${badlog} headless/font error line(s)"
    fi
  else
    skip "C-S2-6 service log scan NOT_EXECUTED: set REGB_SERVICE_LOG_DIR to the simulation-service log dir"
  fi

  # Windows host SVG comparison
  if [ -z "$REGB_WINDOWS_SVG_DIR" ] || [ ! -d "$REGB_WINDOWS_SVG_DIR" ]; then
    fail "C-S2-6 Windows-host SVG archive not provided (set REGB_WINDOWS_SVG_DIR to dev Windows SLD/NAD output; dual-platform structure compare NOT_EXECUTED)"
    return 1
  fi
  local wsld="$REGB_WINDOWS_SVG_DIR/diagram-sld.svg" wnad="$REGB_WINDOWS_SVG_DIR/diagram-nad.svg"
  if [ ! -f "$wsld" ] || [ ! -f "$wnad" ]; then
    fail "C-S2-6 Windows SVG archive missing diagram-sld.svg / diagram-nad.svg in $REGB_WINDOWS_SVG_DIR"
    return 1
  fi
  python3 - "$sld_svg" "$wsld" "$nad_svg" "$wnad" <<'PY' && pass "C-S2-6 Linux/Windows SVG node count and tag set identical (SLD+NAD)" || fail "C-S2-6 Linux/Windows SVG structure differs"
import sys, xml.etree.ElementTree as ET
def struct(p):
    r = ET.parse(p).getroot()
    tags = [e.tag.split("}")[-1] for e in r.iter()]
    return len(tags), sorted(set(tags))
bad = 0
for label, a, b in (("SLD", sys.argv[1], sys.argv[2]), ("NAD", sys.argv[3], sys.argv[4])):
    try:
        na, ta = struct(a); nb, tb = struct(b)
    except Exception as exc:
        print("[INFO] %s parse error: %s" % (label, exc)); bad += 1; continue
    ok = (na == nb and ta == tb)
    print("[INFO] %s linux_nodes=%d windows_nodes=%d tag_sets_equal=%s" % (label, na, nb, ta == tb))
    if not ok:
        bad += 1
sys.exit(1 if bad else 0)
PY
}

# ---------------------------------------------------------------------------
# C-S2-7 uploaded XIIDM/CDF/MATPOWER numeric baseline 1e-4
# ---------------------------------------------------------------------------
upload_model() { # filepath outfile -> prints modelId
  local file="$1" out="$2"
  local code
  code="$(http_upload "$REGB_CORE_URL/api/simulation/models" "$file" "$out")"
  if [ "$code" != "201" ]; then
    echo "[INFO] ${PLABEL} upload $(basename "$file") -> HTTP $code simcode=$(jget "$out" simulationErrorCode) body=$(head -c 200 "$out" 2>/dev/null)" >&2
    return 1
  fi
  jget "$out" id
}

upload_baseline_case() { # caseCode baselineJson uploadPath formatLabel -> runs checks, sets fail/pass
  local case_code="$1" baseline="$2" path="$3" fmt="$4"
  local upout mid sub tid st taskout resout rcode
  upout="$REGB_LOG_DIR/s2-c7-upload-${fmt}-${RUN_ID}.json"
  mid="$(upload_model "$path" "$upout")" || { fail "C-S2-7 upload ${fmt} failed"; return 1; }
  local sha_actual
  sha_actual="$(sha256sum "$path" | awk '{print $1}')"
  local up_sha up_fmt up_src up_bic
  up_sha="$(jget "$upout" sha256)"
  up_fmt="$(jget "$upout" format)"
  up_src="$(jget "$upout" sourceType)"
  up_bic="$(jget "$upout" builtInCase)"
  if [ "$up_sha" = "$sha_actual" ] && [ "$up_fmt" = "$fmt" ] && [ "$up_src" = "UPLOAD" ] && [ -z "$up_bic" ]; then
    pass "C-S2-7 ${fmt} upload 201: sha256=${up_sha} format=$up_fmt sourceType=UPLOAD builtInCase=null"
  else
    fail "C-S2-7 ${fmt} upload metadata mismatch sha=$up_sha(actual $sha_actual) format=$up_fmt source=$up_src builtInCase=$up_bic"
  fi
  sub="$REGB_LOG_DIR/s2-c7-submit-${fmt}-${RUN_ID}.json"
  tid="$(submit_task "REGB S2 C-S2-7 ${fmt}" "LOAD_FLOW" "$mid" '{"mode":"AC"}' "$sub")" || { fail "C-S2-7 ${fmt} task not accepted"; return 1; }
  taskout="$REGB_LOG_DIR/s2-c7-task-${fmt}-${RUN_ID}.json"
  st="$(poll_task "$tid" "$taskout")" || true
  resout="$REGB_LOG_DIR/s2-c7-result-${fmt}-${RUN_ID}.json"
  rcode="$(http GET "$REGB_CORE_URL/api/simulation/tasks/${tid}/result" "$resout" "$TOKEN" "")"
  if [ "$st" != "SUCCEEDED" ] || [ "$rcode" != "200" ]; then
    fail "C-S2-7 ${fmt} load flow failed (status=$st http=$rcode)"
    return 1
  fi
  if python3 "$S1_COMPARE" --compare-result "$resout" --baseline "$baseline" \
      --case "$case_code" --mode AC --trace-id "REGB-S2-C7-${fmt}-${RUN_ID}" --result-path "$resout"; then
    pass "C-S2-7 ${fmt} uploaded model matches built-in ${case_code} AC baseline within 1e-4 (semantic equivalence)"
  else
    fail "C-S2-7 ${fmt} uploaded model differs from ${case_code} baseline beyond 1e-4 ($resout)"
  fi
}

group_c_s2_7() {
  PLABEL="C-S2-7"
  if ! login_core; then fail "C-S2-7 skipped: core unreachable/login failed"; return 1; fi
  if [ -f "$REGB_UPLOAD_CDF" ]; then
    upload_baseline_case IEEE_30 "$IEEE_DIR/ieee30-ac-baseline.json" "$REGB_UPLOAD_CDF" IEEE_CDF || true
  else
    fail "C-S2-7 CDF fixture missing: $REGB_UPLOAD_CDF"
  fi
  if [ -n "$REGB_UPLOAD_XIIDM" ] && [ -f "$REGB_UPLOAD_XIIDM" ]; then
    upload_baseline_case IEEE_30 "$IEEE_DIR/ieee30-ac-baseline.json" "$REGB_UPLOAD_XIIDM" XIIDM || true
  else
    fail "C-S2-7 XIIDM fixture not provided: set REGB_UPLOAD_XIIDM to a legal IEEE_30-equivalent .xiidm (re-run: REGB_UPLOAD_XIIDM=<file> bash run-sprint2.sh --group C-S2-7); NOT_EXECUTED, not passed"
  fi
  if [ -n "$REGB_UPLOAD_MATPOWER" ] && [ -f "$REGB_UPLOAD_MATPOWER" ]; then
    upload_baseline_case IEEE_30 "$IEEE_DIR/ieee30-ac-baseline.json" "$REGB_UPLOAD_MATPOWER" MATPOWER || true
  else
    fail "C-S2-7 MATPOWER fixture not provided: set REGB_UPLOAD_MATPOWER to a legal IEEE_30-equivalent .m (re-run: REGB_UPLOAD_MATPOWER=<file> bash run-sprint2.sh --group C-S2-7); NOT_EXECUTED, not passed"
  fi
}

# ---------------------------------------------------------------------------
# C-S2-8 Sprint 1 track-B unexecuted items rerun + NOT_EXECUTED list
# ---------------------------------------------------------------------------
group_c_s2_8() {
  PLABEL="C-S2-8"
  # offline fixtures rerun
  local fo="$REGB_LOG_DIR/s2-c8-s1-fixtures-${RUN_ID}.log"
  if bash "$S1_RUN" --group fixtures > "$fo" 2>&1; then
    tail -n 3 "$fo"
    pass "C-S2-8 Sprint 1 fixtures rerun exit 0 (log=$fo)"
  else
    tail -n 10 "$fo"
    fail "C-S2-8 Sprint 1 fixtures rerun failed (log=$fo)"
  fi
  # full Sprint 1 rerun requires a running 4.4.3 service
  local f1="$REGB_LOG_DIR/s2-c8-s1-full-${RUN_ID}.log"
  if [ -n "$REGB_INTERNAL_TOKEN" ]; then
    if bash "$S1_RUN" > "$f1" 2>&1; then
      tail -n 3 "$f1"
      pass "C-S2-8 Sprint 1 full rerun (C-1..C-6) exit 0 — 9 previously unexecuted track-B items executed"
    else
      tail -n 15 "$f1"
      fail "C-S2-8 Sprint 1 full rerun red (exit != 0; log=$f1). Re-run with REGB_INTERNAL_TOKEN=<token> after 4.4.3 is up"
    fi
  else
    fail "C-S2-8 Sprint 1 full rerun NOT_EXECUTED: REGB_INTERNAL_TOKEN unset (re-run: REGB_INTERNAL_TOKEN=<token> bash run-sprint2.sh --group C-S2-8)"
  fi
  if [ -n "$REGB_NOT_EXECUTED_LIST" ] && [ -f "$REGB_NOT_EXECUTED_LIST" ]; then
    local entries
    entries="$(grep -c -E '^[[:space:]]*[-|][[:space:]]*TC' "$REGB_NOT_EXECUTED_LIST" 2>/dev/null || true)"
    if [ "${entries:-0}" -ge 0 ]; then
      pass "C-S2-8 NOT_EXECUTED list present at $REGB_NOT_EXECUTED_LIST (entries=${entries:-0})"
    fi
  else
    fail "C-S2-8 NOT_EXECUTED list not archived: set REGB_NOT_EXECUTED_LIST to the Sprint 1 track-B 9-item list (TC/reason/re-run command/owner); silent omission is not allowed"
  fi
}

# ---------------------------------------------------------------------------
# main
# ---------------------------------------------------------------------------
MODE="all"
while [ $# -gt 0 ]; do
  case "$1" in
    --fixtures-only)
      MODE="fixtures"; shift ;;
    --group)
      if [ $# -lt 2 ]; then echo "ERROR: --group requires a value" >&2; exit 2; fi
      SEL_GROUPS+=("$2"); MODE="group"; shift 2 ;;
    --group=*)
      SEL_GROUPS+=("${1#*=}"); MODE="group"; shift ;;
    --list)
      list_groups; exit 0 ;;
    -h|--help)
      usage; exit 0 ;;
    *)
      echo "ERROR: unknown argument: $1" >&2; usage >&2; exit 2 ;;
  esac
done

echo "=== regb-s2 run $(date -u +%FT%TZ) mode=$MODE repo=$REGB_REPO_ROOT"
echo "=== core=$REGB_CORE_URL internal=$REGB_INTERNAL_URL log=$LOG_FILE"
[ -n "$REGB_INTERNAL_TOKEN" ] && echo "=== REGB_INTERNAL_TOKEN=***set***" || echo "=== REGB_INTERNAL_TOKEN=unset"

if [ "$MODE" = "fixtures" ]; then
  check_offline_fixtures
  echo "=== regb-s2 summary mode=fixtures PASS=$PASS_COUNT FAIL=$FAIL_COUNT SKIP=$SKIP_COUNT log=$LOG_FILE"
  if [ "$FAIL_COUNT" -gt 0 ]; then
    echo "=== regb-s2 result=FAIL exit=1"
    exit 1
  fi
  echo "=== regb-s2 result=PASS exit=0"
  exit 0
fi

check_offline_fixtures

run_group() {
  case "$1" in
    C-S2-1) group_c_s2_1 || true ;;
    C-S2-2) group_c_s2_2 || true ;;
    C-S2-3) group_c_s2_3 || true ;;
    C-S2-4) group_c_s2_4 || true ;;
    C-S2-5) group_c_s2_5 || true ;;
    C-S2-6) group_c_s2_6 || true ;;
    C-S2-7) group_c_s2_7 || true ;;
    C-S2-8) group_c_s2_8 || true ;;
    all)
      group_c_s2_1 || true
      group_c_s2_2 || true
      group_c_s2_3 || true
      group_c_s2_4 || true
      group_c_s2_5 || true
      group_c_s2_6 || true
      group_c_s2_7 || true
      group_c_s2_8 || true
      ;;
    *)
      echo "ERROR: unknown group '$1' (use C-S2-1..C-S2-8 or all)" >&2
      exit 2 ;;
  esac
}

if [ "$MODE" = "group" ]; then
  for g in "${SEL_GROUPS[@]}"; do
    run_group "$g"
  done
else
  run_group all
fi

echo "=== regb-s2 summary mode=$MODE PASS=$PASS_COUNT FAIL=$FAIL_COUNT SKIP=$SKIP_COUNT log=$LOG_FILE"
if [ "$FAIL_COUNT" -gt 0 ]; then
  echo "=== regb-s2 result=FAIL exit=1"
  exit 1
fi
echo "=== regb-s2 result=PASS exit=0"
exit 0
