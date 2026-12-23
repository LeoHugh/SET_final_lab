#!/usr/bin/env bash
# Sprint 1 (4.4.2) PowSyBl regression red-light runner (tester-reg-b).
# Groups: fixtures | C-1 | C-2 | C-3 | C-4 | C-5 | C-6 | all
# Honest reporting: every assertion comes from a real command/HTTP response;
# unreachable services fail fast (curl --connect-timeout 3 --max-time 10).

set -u

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
COMPARE="$SCRIPT_DIR/compare_baseline.py"
IEEE_DIR="$SCRIPT_DIR/ieee"

REGB_CORE_URL="${REGB_CORE_URL:-http://localhost:28280}"
REGB_INTERNAL_URL="${REGB_INTERNAL_URL:-http://localhost:28193}"
REGB_INTERNAL_TOKEN="${REGB_INTERNAL_TOKEN:-}"
REGB_SIM_USER="${REGB_SIM_USER:-tenant@sconnect.org}"
REGB_SIM_PASS="${REGB_SIM_PASS:-tenant}"
REGB_REPO_ROOT="${REGB_REPO_ROOT:-$(cd "$SCRIPT_DIR/../../.." && pwd)}"
REGB_LOG_DIR="${REGB_LOG_DIR:-${TMPDIR:-/tmp}/regb-logs}"
REGB_SHARED_STORAGE_DIR="${REGB_SHARED_STORAGE_DIR:-}"
REGB_TASK_TIMEOUT="${REGB_TASK_TIMEOUT:-60}"
REGB_POLL_INTERVAL="${REGB_POLL_INTERVAL:-1}"

mkdir -p "$REGB_LOG_DIR"
RUN_ID="$(date -u +%Y%m%dT%H%M%SZ)"
LOG_FILE="$REGB_LOG_DIR/regb-${RUN_ID}-$$.log"
exec > >(tee -a "$LOG_FILE") 2>&1

PASS_COUNT=0
FAIL_COUNT=0
SKIP_COUNT=0
TOKEN=""
PLABEL=""

_strip_label() {
  local m="$*"
  if [ -n "$PLABEL" ] && [ "${m#"$PLABEL" }" != "$m" ]; then
    m="${m#"$PLABEL" }"
  fi
  printf '%s' "$m"
}
pass() { PASS_COUNT=$((PASS_COUNT + 1)); echo "[PASS] ${PLABEL} $(_strip_label "$@")"; }
fail() { FAIL_COUNT=$((FAIL_COUNT + 1)); echo "[FAIL] ${PLABEL} $(_strip_label "$@")"; }
skip() { SKIP_COUNT=$((SKIP_COUNT + 1)); echo "[SKIP] ${PLABEL} $(_strip_label "$@")"; }

usage() {
  cat <<'EOF'
Usage: run.sh [--group <fixtures|C-1|C-2|C-3|C-4|C-5|C-6|all>] [--list]

Environment:
  REGB_CORE_URL          core base URL (default http://localhost:28280)
  REGB_INTERNAL_URL      simulation-service internal URL (default http://localhost:28193)
  REGB_INTERNAL_TOKEN    X-Internal-Token value for /internal/simulation/v1/**
  REGB_SIM_USER          SIMULATION_ENGINEER username (default tenant@sconnect.org)
  REGB_SIM_PASS          password (default tenant)
  REGB_REPO_ROOT         repo root for static C-3/C-4 checks (default script_dir/../../..)
  REGB_LOG_DIR           log/artifact output dir (default ${TMPDIR:-/tmp}/regb-logs)
  REGB_SHARED_STORAGE_DIR optional shared storage root for model/result file hash checks
  REGB_TASK_TIMEOUT      per-task poll deadline seconds (default 60)
  REGB_POLL_INTERVAL     poll interval seconds (default 1)
EOF
}

list_groups() {
  cat <<'EOF'
groups:
  fixtures  frozen ieee/ manifest verification (10 files, SHA-256, topology counts) [TC-REGB-006]
  C-1       built-in case identity/topology/hash + manifest freeze [TC-REGB-001..007]
  C-2       engine version declaration (internal endpoint + terminal task) [TC-REGB-008..010]
  C-3       KLU native library + headless environment [TC-REGB-011..014]
  C-4       dependency/build isolation, no PowSyBl Groovy [TC-REGB-015..018]
  C-5       AC/DC numeric baseline regression 1e-4 + maxIterations=1 non-convergence [TC-REGB-019..043]
  C-6       failure trace evidence (actual/expected/diff/traceId/resultPath) [TC-REGB-044..045]
  all       C-1 through C-6 (fixtures included in C-1)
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
  TOKEN="$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1])).get("token",""))' "$out" 2>/dev/null || true)"
  if [ -z "$TOKEN" ]; then
    fail "login: HTTP 200 but token field missing/empty"
    return 1
  fi
  echo "[INFO] ${PLABEL} login ok user=$REGB_SIM_USER core=$REGB_CORE_URL"
  return 0
}

instantiate_case() { # caseCode outfile -> prints modelId (empty on failure)
  local case_code="$1" out="$2"
  local code
  code="$(http POST "$REGB_CORE_URL/api/simulation/models/built-in/${case_code}/instantiate" "$out" "$TOKEN" "" "")"
  if [ "$code" != "201" ]; then
    echo "[INFO] ${PLABEL} instantiate ${case_code} -> HTTP $code" >&2
    return 1
  fi
  python3 -c 'import json,sys; d=json.load(open(sys.argv[1])); print(d.get("id",""))' "$out" 2>/dev/null || true
}

submit_task() { # name modelId paramsJson outfile -> prints taskId
  local name="$1" model="$2" params="$3" out="$4"
  local payload code
  payload="$(python3 -c 'import json,sys; print(json.dumps({"name": sys.argv[1], "taskType": "LOAD_FLOW", "modelId": sys.argv[2], "parameters": json.loads(sys.argv[3])}))' "$name" "$model" "$params")"
  code="$(http POST "$REGB_CORE_URL/api/simulation/tasks" "$out" "$TOKEN" "" "$payload")"
  if [ "$code" != "202" ]; then
    echo "[INFO] ${PLABEL} submit task -> HTTP $code ($(head -c 300 "$out" 2>/dev/null))" >&2
    return 1
  fi
  python3 -c 'import json,sys; d=json.load(open(sys.argv[1])); print(d.get("id",""))' "$out" 2>/dev/null || true
}

poll_task() { # taskId outfile -> prints terminal status or POLL_TIMEOUT:<code>
  local tid="$1" out="$2"
  local deadline=$(( $(date +%s) + REGB_TASK_TIMEOUT ))
  local code st
  while :; do
    code="$(http GET "$REGB_CORE_URL/api/simulation/tasks/${tid}" "$out" "$TOKEN" "")"
    if [ "$code" = "200" ]; then
      st="$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1])).get("status",""))' "$out" 2>/dev/null || true)"
      case "$st" in
        SUCCEEDED|FAILED|TIMEOUT|CANCELLED) printf '%s' "$st"; return 0 ;;
      esac
    fi
    if [ "$(date +%s)" -ge "$deadline" ]; then
      printf 'POLL_TIMEOUT:%s' "$code"
      return 1
    fi
    sleep "$REGB_POLL_INTERVAL"
  done
}

# ---------------------------------------------------------------------------
# fixtures
# ---------------------------------------------------------------------------
group_fixtures() {
  PLABEL="fixtures"
  local out="$REGB_LOG_DIR/manifest-verify-${RUN_ID}.log"
  if python3 "$COMPARE" --verify-manifest "$IEEE_DIR" > "$out" 2>&1; then
    tail -n 3 "$out"
    pass "frozen ieee/ manifest: 10 files SHA-256 + topology counts verified (log=$out)"
    return 0
  else
    cat "$out"
    fail "frozen ieee/ manifest verification failed (log=$out)"
    return 1
  fi
}

# ---------------------------------------------------------------------------
# C-1 built-in case identity / topology / hash + frozen manifest
# ---------------------------------------------------------------------------
group_c1() {
  PLABEL="C-1"
  group_fixtures || true
  PLABEL="C-1"

  if ! login_core; then
    fail "C-1 skipped service checks: core unreachable/login failed ($REGB_CORE_URL)"
    return 1
  fi

  local resp="$REGB_LOG_DIR/builtin-${RUN_ID}.json"
  local code
  code="$(http GET "$REGB_CORE_URL/api/simulation/models/built-in" "$resp" "$TOKEN" "")"
  if [ "$code" != "200" ]; then
    fail "C-1 GET /api/simulation/models/built-in -> HTTP $code (expected 200)"
    return 1
  fi
  pass "C-1 GET /api/simulation/models/built-in -> HTTP 200"

  if python3 "$COMPARE" --check-builtin "$resp" --manifest "$IEEE_DIR/manifest.json"; then
    pass "C-1 BuiltInCaseDescriptor: 3 cases, counts 14/20/5, 30/41/6, 118/186/54, format=XIIDM, sha256/size format"
  else
    fail "C-1 BuiltInCaseDescriptor checks failed (response=$resp)"
  fi

  # loadability + identity via instantiate
  local model_out="$REGB_LOG_DIR/model-IEEE_14-${RUN_ID}.json"
  local model_id
  model_id="$(instantiate_case IEEE_14 "$model_out")" || true
  if [ -z "$model_id" ]; then
    fail "C-1 POST /api/simulation/models/built-in/IEEE_14/instantiate did not return 201+id"
    return 1
  fi
  pass "C-1 POST instantiate IEEE_14 -> HTTP 201 modelId=$model_id"
  if python3 "$COMPARE" --check-model "$model_out" --case IEEE_14 --manifest "$IEEE_DIR/manifest.json"; then
    pass "C-1 GridModelResponse fields (BUILT_IN/XIIDM/objectKey/counts) valid"
  else
    fail "C-1 GridModelResponse field checks failed (model=$model_out)"
  fi

  # descriptor sha256 must equal GET model sha256
  local get_out="$REGB_LOG_DIR/model-get-${RUN_ID}.json"
  code="$(http GET "$REGB_CORE_URL/api/simulation/models/${model_id}" "$get_out" "$TOKEN" "")"
  if [ "$code" != "200" ]; then
    fail "C-1 GET /api/simulation/models/{id} -> HTTP $code (expected 200)"
  else
    local descriptor_sha model_sha
    descriptor_sha="$(python3 -c 'import json,sys; d=json.load(open(sys.argv[1])); print(next((c["sha256"] for c in d if c["caseCode"]=="IEEE_14"),""))' "$resp" 2>/dev/null || true)"
    model_sha="$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1])).get("sha256",""))' "$get_out" 2>/dev/null || true)"
    if [ -n "$descriptor_sha" ] && [ "$descriptor_sha" = "$model_sha" ]; then
      pass "C-1 IEEE_14 descriptor sha256 == instantiated model sha256 ($model_sha)"
    else
      fail "C-1 IEEE_14 descriptor sha256 ($descriptor_sha) != model sha256 ($model_sha)"
    fi
    if [ -n "$REGB_SHARED_STORAGE_DIR" ]; then
      local okey stored
      okey="$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1])).get("objectKey",""))' "$model_out" 2>/dev/null || true)"
      stored="$REGB_SHARED_STORAGE_DIR/$okey"
      if [ -f "$stored" ]; then
        local stored_sha
        stored_sha="$(sha256sum "$stored" | awk '{print $1}')"
        if [ "$stored_sha" = "$descriptor_sha" ]; then
          pass "C-1 shared storage model.xiidm sha256 == descriptor sha256 ($stored)"
        else
          fail "C-1 shared storage model.xiidm sha256 ($stored_sha) != descriptor ($descriptor_sha)"
        fi
      else
        fail "C-1 shared storage model file missing at $stored"
      fi
    else
      skip "C-1 shared storage model.xiidm byte hash not verified: REGB_SHARED_STORAGE_DIR unset (descriptor-vs-model API sha256 already verified)"
    fi
  fi

  # loadable as valid IIDM without parse failure: submit IEEE_14 AC and require SUCCEEDED
  local sub="$REGB_LOG_DIR/c1-submit-${RUN_ID}.json"
  local taskid
  taskid="$(submit_task "REGB C-1 IEEE_14 load check" "$model_id" '{"mode":"AC"}' "$sub")" || true
  if [ -z "$taskid" ]; then
    fail "C-1 POST /api/simulation/tasks (IEEE_14 AC) not accepted"
  else
    local taskout="$REGB_LOG_DIR/c1-task-${RUN_ID}.json"
    local st
    st="$(poll_task "$taskid" "$taskout")" || true
    if [ "$st" = "SUCCEEDED" ]; then
      pass "C-1 IEEE_14 loaded as valid IIDM and solved SUCCEEDED (taskId=$taskid)"
    else
      fail "C-1 IEEE_14 task terminal status=$st (expected SUCCEEDED, no parse error)"
    fi
  fi
}

# ---------------------------------------------------------------------------
# C-2 engine version declaration
# ---------------------------------------------------------------------------
group_c2() {
  PLABEL="C-2"
  if [ -z "$REGB_INTERNAL_TOKEN" ]; then
    fail "C-2 REGB_INTERNAL_TOKEN is not set; cannot query /internal/simulation/v1/engine"
    return 1
  fi
  local eng="$REGB_LOG_DIR/engine-${RUN_ID}.json"
  local code
  code="$(http GET "$REGB_INTERNAL_URL/internal/simulation/v1/engine" "$eng" "" "$REGB_INTERNAL_TOKEN")"
  if [ "$code" != "200" ]; then
    fail "C-2 GET $REGB_INTERNAL_URL/internal/simulation/v1/engine -> HTTP $code (expected 200)"
    return 1
  fi
  pass "C-2 internal engine endpoint -> HTTP 200"
  if python3 "$COMPARE" --check-engine "$eng"; then
    pass "C-2 EngineInfo reports powsybl 7.5.0 / open-loadflow 3.0.2 / jvm 25 / Sprint 1 features"
  else
    fail "C-2 EngineInfo field checks failed (response=$eng)"
  fi

  if ! login_core; then
    fail "C-2 terminal task engine check skipped: core login failed"
    return 1
  fi
  local model_out="$REGB_LOG_DIR/model-c2-${RUN_ID}.json"
  local model_id
  model_id="$(instantiate_case IEEE_14 "$model_out")" || true
  if [ -z "$model_id" ]; then
    fail "C-2 instantiate IEEE_14 failed; cannot verify terminal task engine"
    return 1
  fi
  local sub="$REGB_LOG_DIR/c2-submit-${RUN_ID}.json"
  local taskid
  taskid="$(submit_task "REGB C-2 engine metadata" "$model_id" '{"mode":"AC"}' "$sub")" || true
  if [ -z "$taskid" ]; then
    fail "C-2 POST /api/simulation/tasks not accepted"
    return 1
  fi
  local taskout="$REGB_LOG_DIR/c2-task-${RUN_ID}.json"
  local st
  st="$(poll_task "$taskid" "$taskout")" || true
  if [ "$st" = "SUCCEEDED" ] || [ "$st" = "FAILED" ]; then
    pass "C-2 task $taskid reached terminal status=$st"
    if python3 "$COMPARE" --check-task-engine "$taskout"; then
      pass "C-2 terminal task engine reports powsybl 7.5.0 / open-loadflow 3.0.2 / jvm 25"
    else
      fail "C-2 terminal task engine fields invalid (task=$taskout)"
    fi
  else
    fail "C-2 task $taskid did not reach terminal state (status=$st)"
  fi
}

# ---------------------------------------------------------------------------
# C-3 KLU native lib + headless environment
# ---------------------------------------------------------------------------
group_c3() {
  PLABEL="C-3"
  local health="$REGB_LOG_DIR/health-${RUN_ID}.json"
  local code
  code="$(http GET "$REGB_INTERNAL_URL/actuator/health" "$health" "" "$REGB_INTERNAL_TOKEN")"
  if [ "$code" != "200" ]; then
    fail "C-3 GET $REGB_INTERNAL_URL/actuator/health -> HTTP $code (expected 200)"
  else
    pass "C-3 GET /actuator/health -> HTTP 200"
    if python3 "$COMPARE" --check-health "$health"; then
      pass "C-3 health=UP with KLU self-check, no UnsatisfiedLinkError"
    else
      fail "C-3 health payload checks failed (response=$health)"
    fi
  fi

  local pom="$REGB_REPO_ROOT/deliverable/productservices/src/pom.xml"
  if [ ! -f "$pom" ]; then
    fail "static checks blocked: $pom not found (deliverable/ not mounted in this environment?)"
    return 1
  fi
  if grep -q "powsybl-math-native" "$pom" && grep -q "1.5.0" "$pom"; then
    pass "C-3 powsybl-math-native 1.5.0 declared in deliverable/productservices/src/pom.xml"
  else
    fail "C-3 powsybl-math-native 1.5.0 not declared in $pom"
  fi

  local headless_hits
  headless_hits="$(grep -rIl "java.awt.headless=true" "$REGB_REPO_ROOT/deliverable" "$REGB_REPO_ROOT/script/deploy" 2>/dev/null | wc -l | tr -d ' ')"
  if [ "${headless_hits:-0}" -ge 1 ]; then
    pass "C-3 JAVA_TOOL_OPTIONS=-Djava.awt.headless=true injected (files=$headless_hits)"
  else
    fail "C-3 -Djava.awt.headless=true not found in deliverable/ or script/deploy configuration"
  fi
}

# ---------------------------------------------------------------------------
# C-4 dependency and build isolation
# ---------------------------------------------------------------------------
group_c4() {
  PLABEL="C-4"
  local root="$REGB_REPO_ROOT"
  local pom="$root/deliverable/productservices/src/pom.xml"
  if [ ! -f "$pom" ]; then
    fail "C-4 static check blocked: $pom not found (REGB_REPO_ROOT=$root; deliverable/ not mounted?)"
    return 1
  fi
  if grep -q "<artifactId>simulation</artifactId>" "$pom"; then
    pass "C-4 artifactId=simulation in deliverable/productservices/src/pom.xml"
  else
    fail "C-4 artifactId=simulation missing from $pom"
  fi
  local dep_ok=1
  for token in "powsybl-core" "powsybl-open-loadflow" "powsybl-math-native" "7.5.0" "3.0.2" "1.5.0"; do
    if ! grep -q "$token" "$pom"; then
      dep_ok=0
      echo "[INFO] C-4 missing token in pom: $token"
    fi
  done
  if [ "$dep_ok" -eq 1 ]; then
    pass "C-4 powsybl-* pinned versions present in productservices pom (7.5.0 / 3.0.2 / 1.5.0)"
  else
    fail "C-4 powsybl-* pinned versions incomplete in $pom"
  fi

  local core_dir="$root/deliverable/core"
  if [ ! -d "$core_dir" ]; then
    fail "C-4 deliverable/core directory missing; cannot verify core dependency isolation"
  else
    local core_hits
    core_hits="$(grep -rIl "powsybl" "$core_dir" --include="pom.xml" 2>/dev/null | wc -l | tr -d ' ')"
    if [ "${core_hits:-0}" = "0" ]; then
      pass "C-4 core pom powsybl hits = 0"
    else
      fail "C-4 core pom references powsybl (hits=$core_hits)"
    fi
  fi

  local groovy_hits
  groovy_hits="$(grep -rIli "groovy" "$root/deliverable/productservices" 2>/dev/null | wc -l | tr -d ' ')"
  if [ "${groovy_hits:-0}" = "0" ]; then
    pass "C-4 PowSyBl Groovy disabled (no groovy references under deliverable/productservices)"
  else
    fail "C-4 groovy references found under deliverable/productservices (files=$groovy_hits)"
  fi

  if [ ! -d "$root/deliverable/productservices/simulation-service" ]; then
    pass "C-4 no forbidden deliverable/productservices/simulation-service/ directory"
  else
    fail "C-4 forbidden deliverable/productservices/simulation-service/ directory exists"
  fi
  local srctest_hits
  srctest_hits="$(find "$root/deliverable" -type d -path "*/src/test" 2>/dev/null | wc -l | tr -d ' ')"
  if [ "${srctest_hits:-0}" = "0" ]; then
    pass "C-4 repository has no src/test/ directories (tests live in module top-level test/)"
  else
    fail "C-4 src/test/ directories found under deliverable/ (count=$srctest_hits)"
  fi
}

# ---------------------------------------------------------------------------
# C-5 numeric baseline regression AC/DC + non-convergence
# ---------------------------------------------------------------------------
run_baseline_case() { # caseCode N mode maxIter
  local case_code="$1" n="$2" mode="$3" max_iter="${4:-30}"
  local tag="${case_code}-${mode}"
  local model_out="$REGB_LOG_DIR/model-c5-${tag}-${RUN_ID}.json"
  local model_id
  model_id="$(instantiate_case "$case_code" "$model_out")" || true
  if [ -z "$model_id" ]; then
    fail "C-5 ${tag}: instantiate failed (HTTP not 201)"
    return 1
  fi
  local params
  if [ "$max_iter" != "30" ]; then
    params="{\"mode\":\"${mode}\",\"maxIterations\":${max_iter}}"
  else
    params="{\"mode\":\"${mode}\"}"
  fi
  local sub="$REGB_LOG_DIR/c5-submit-${tag}-${RUN_ID}.json"
  local taskid
  taskid="$(submit_task "REGB C-5 ${case_code} ${mode}" "$model_id" "$params" "$sub")" || true
  if [ -z "$taskid" ]; then
    fail "C-5 ${tag}: POST /api/simulation/tasks not accepted (expected 202)"
    return 1
  fi
  local taskout="$REGB_LOG_DIR/c5-task-${tag}-${RUN_ID}.json"
  local st
  st="$(poll_task "$taskid" "$taskout")" || true
  if [ "$st" != "SUCCEEDED" ]; then
    local errinfo
    errinfo="$(python3 -c 'import json,sys; d=json.load(open(sys.argv[1])); e=d.get("error") or {}; print("code=%s reason=%s" % (e.get("code"), e.get("reason")))' "$taskout" 2>/dev/null || echo "unreadable")"
    fail "C-5 ${tag}: task $taskid terminal status=$st ($errinfo)"
    return 1
  fi
  local trace_id
  trace_id="$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1])).get("traceId",""))' "$taskout" 2>/dev/null || true)"

  local res="$REGB_LOG_DIR/result-${tag}-${RUN_ID}.json"
  local code
  code="$(http GET "$REGB_CORE_URL/api/simulation/tasks/${taskid}/result" "$res" "$TOKEN" "")"
  if [ "$code" != "200" ]; then
    fail "C-5 ${tag}: GET .../result -> HTTP $code (expected 200)"
    return 1
  fi
  pass "C-5 ${tag}: task $taskid SUCCEEDED, result fetched HTTP 200"

  local baseline="$IEEE_DIR/ieee${n}-${mode,,}-baseline.json"
  if python3 "$COMPARE" --compare-result "$res" --baseline "$baseline" \
      --case "$case_code" --mode "$mode" --max-iterations "$max_iter" \
      --trace-id "$trace_id" --result-path "$res"; then
    pass "C-5 ${tag}: numeric baseline matches frozen snapshot within 1e-4 (all buses/branches/summary)"
  else
    fail "C-5 ${tag}: numeric mismatches exceed 1e-4 vs $baseline (evidence above, result=$res)"
  fi

  # result.json hash + shared storage consistency
  local rkey rsha
  rkey="$(python3 -c 'import json,sys; d=json.load(open(sys.argv[1])); print(((d.get("result") or {}).get("resultObjectKey")) or "")' "$taskout" 2>/dev/null || true)"
  rsha="$(python3 -c 'import json,sys; d=json.load(open(sys.argv[1])); print(((d.get("result") or {}).get("resultSha256")) or "")' "$taskout" 2>/dev/null || true)"
  if [ -n "$rkey" ] && [ -n "$rsha" ]; then
    local exp_key="simulation/results/${taskid}/result.json"
    if [ "$rkey" = "$exp_key" ]; then
      pass "C-5 ${tag}: resultObjectKey=$rkey"
    else
      fail "C-5 ${tag}: resultObjectKey=$rkey != $exp_key"
    fi
    if [ -n "$REGB_SHARED_STORAGE_DIR" ]; then
      local rf="$REGB_SHARED_STORAGE_DIR/$rkey"
      if [ -f "$rf" ]; then
        local actual_sha
        actual_sha="$(sha256sum "$rf" | awk '{print $1}')"
        if [ "$actual_sha" = "$rsha" ]; then
          pass "C-5 ${tag}: resultSha256 matches shared storage file ($rf)"
        else
          fail "C-5 ${tag}: resultSha256 ($rsha) != file sha256 ($actual_sha) $rf"
        fi
      else
        fail "C-5 ${tag}: shared storage result file missing at $rf"
      fi
    else
      skip "C-5 ${tag}: resultSha256 vs shared storage file not verified: REGB_SHARED_STORAGE_DIR unset"
    fi
  else
    fail "C-5 ${tag}: task.response result.resultObjectKey/resultSha256 missing"
  fi
  return 0
}

group_c5() {
  PLABEL="C-5"
  if ! login_core; then
    fail "C-5 service checks skipped: core unreachable/login failed ($REGB_CORE_URL)"
    return 1
  fi
  run_baseline_case IEEE_14 14 AC 30 || true
  run_baseline_case IEEE_14 14 DC 30 || true
  run_baseline_case IEEE_30 30 AC 30 || true
  run_baseline_case IEEE_30 30 DC 30 || true
  run_baseline_case IEEE_118 118 AC 30 || true
  run_baseline_case IEEE_118 118 DC 30 || true

  # UC-04 AF2: maxIterations=1 must FAIL with SIM-422-001 / MAX_ITERATION_REACHED
  local model_out="$REGB_LOG_DIR/model-c5-nonconv-${RUN_ID}.json"
  local model_id
  model_id="$(instantiate_case IEEE_14 "$model_out")" || true
  if [ -z "$model_id" ]; then
    fail "C-5 non-convergence: instantiate IEEE_14 failed"
  else
    local sub="$REGB_LOG_DIR/c5-submit-nonconv-${RUN_ID}.json"
    local taskid
    taskid="$(submit_task "REGB C-5 maxIterations=1" "$model_id" '{"mode":"AC","maxIterations":1}' "$sub")" || true
    if [ -z "$taskid" ]; then
      fail "C-5 non-convergence: POST /api/simulation/tasks (maxIterations=1) not accepted"
    else
      pass "C-5 non-convergence: POST task maxIterations=1 accepted (taskId=$taskid)"
      local taskout="$REGB_LOG_DIR/c5-task-nonconv-${RUN_ID}.json"
      local st
      st="$(poll_task "$taskid" "$taskout")" || true
      local err_out="$REGB_LOG_DIR/c5-result-error-nonconv-${RUN_ID}.json"
      local rcode
      rcode="$(http GET "$REGB_CORE_URL/api/simulation/tasks/${taskid}/result" "$err_out" "$TOKEN" "")"
      if python3 "$COMPARE" --check-nonconvergence "$taskout" --result-http-code "$rcode" --result-error "$err_out"; then
        pass "C-5 non-convergence: status=FAILED, SIM-422-001/MAX_ITERATION_REACHED, result=null, GET result 409 SIM-409-001"
      else
        fail "C-5 non-convergence: response violated FAILED/SIM-422-001 contract (task=$taskout, resultHttp=$rcode)"
      fi
    fi
  fi
}

# ---------------------------------------------------------------------------
# C-6 failure trace evidence
# ---------------------------------------------------------------------------
group_c6() {
  PLABEL="C-6"
  if python3 "$COMPARE" --self-test-evidence --ieee-dir "$IEEE_DIR"; then
    pass "C-6 comparator emits actual/expected/diff/traceId/resultPath on out-of-tolerance values (offline self-test)"
  else
    fail "C-6 comparator evidence self-test failed"
  fi
  echo "[INFO] C-6 live mismatches (if any) are emitted during C-5 above with the same MISMATCH five-field format."
}

# ---------------------------------------------------------------------------
# main
# ---------------------------------------------------------------------------
GROUP="all"
while [ $# -gt 0 ]; do
  case "$1" in
    --group)
      if [ $# -lt 2 ]; then echo "ERROR: --group requires a value" >&2; exit 2; fi
      GROUP="$2"; shift 2 ;;
    --group=*)
      GROUP="${1#*=}"; shift ;;
    --list)
      list_groups; exit 0 ;;
    -h|--help)
      usage; exit 0 ;;
    *)
      echo "ERROR: unknown argument: $1" >&2; usage >&2; exit 2 ;;
  esac
done

echo "=== regb run $(date -u +%FT%TZ) group=$GROUP repo=$REGB_REPO_ROOT"
echo "=== core=$REGB_CORE_URL internal=$REGB_INTERNAL_URL log=$LOG_FILE"
[ -n "$REGB_INTERNAL_TOKEN" ] && echo "=== REGB_INTERNAL_TOKEN=***set***" || echo "=== REGB_INTERNAL_TOKEN=unset"

case "$GROUP" in
  fixtures) group_fixtures || true ;;
  C-1) group_c1 || true ;;
  C-2) group_c2 || true ;;
  C-3) group_c3 || true ;;
  C-4) group_c4 || true ;;
  C-5) group_c5 || true ;;
  C-6) group_c6 || true ;;
  all)
    group_c1 || true
    group_c2 || true
    group_c3 || true
    group_c4 || true
    group_c5 || true
    group_c6 || true
    ;;
  *)
    echo "ERROR: unknown group '$GROUP' (use --group fixtures|C-1|C-2|C-3|C-4|C-5|C-6|all)" >&2
    exit 2 ;;
esac

echo "=== regb summary group=$GROUP PASS=$PASS_COUNT FAIL=$FAIL_COUNT SKIP=$SKIP_COUNT log=$LOG_FILE"
if [ "$FAIL_COUNT" -gt 0 ]; then
  echo "=== regb result=FAIL exit=1"
  exit 1
fi
echo "=== regb result=PASS exit=0"
exit 0
