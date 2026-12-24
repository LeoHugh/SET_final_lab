#!/usr/bin/env bash
# Sprint 3 (4.4.4) PowSyBl regression runner (tester-reg-b, track C).
# --fixtures-only: validate 7-col cases TC-REGB-094..143, UCxTC matrix (Covered, no orphan TC),
#   pure LF + bash -n, 10 ieee fixtures (exit 0). --group C-S3-N: one group. No args: all 11 groups.
# On 4.4.3 baseline or unreachable services: real [FAIL] lines and exit 1 (never a fake pass).

set -u
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
IEEE_DIR="$SCRIPT_DIR/ieee"; N1_DIR="$SCRIPT_DIR/n1-sprint2"
VERIFY="$SCRIPT_DIR/n1-sprint2/verify_sprint2.py"; COMPARE="$SCRIPT_DIR/compare_baseline.py"
S1_RUN="$SCRIPT_DIR/run.sh"; S2_RUN="$SCRIPT_DIR/run-sprint2.sh"
CASES="$SCRIPT_DIR/test-cases-sprint3.md"; SELF="$SCRIPT_DIR/run-sprint3.sh"
REGB_CORE_URL="${REGB_CORE_URL:-http://localhost:28280}"
REGB_INTERNAL_URL="${REGB_INTERNAL_URL:-http://localhost:28193}"
REGB_INTERNAL_URL_2="${REGB_INTERNAL_URL_2:-http://localhost:28194}"
REGB_INTERNAL_TOKEN="${REGB_INTERNAL_TOKEN:-}"
REGB_SIM_USER="${REGB_SIM_USER:-tenant@sconnect.org}"; REGB_SIM_PASS="${REGB_SIM_PASS:-tenant}"
REGB_REPO_ROOT="${REGB_REPO_ROOT:-$(cd "$SCRIPT_DIR/../../.." && pwd)}"
REGB_LOG_DIR="${REGB_LOG_DIR:-${TMPDIR:-/tmp}/regb-s3-logs}"
REGB_TASK_TIMEOUT="${REGB_TASK_TIMEOUT:-90}"; REGB_POLL_INTERVAL="${REGB_POLL_INTERVAL:-1}"
REGB_S3_SAMPLES="${REGB_S3_SAMPLES:-20}"; REGB_S3_REST_SECONDS="${REGB_S3_REST_SECONDS:-60}"
mkdir -p "$REGB_LOG_DIR"
RUN_ID="$(date -u +%Y%m%dT%H%M%SZ)"; LOG_FILE="$REGB_LOG_DIR/regb-s3-${RUN_ID}-$$.log"
exec > >(tee -a "$LOG_FILE") 2>&1
PASS_COUNT=0; FAIL_COUNT=0; SKIP_COUNT=0; TOKEN=""; PLABEL=""
LAST_TID=""; LAST_ST=""; LAST_TASK=""; LAST_RES=""; SEL_GROUPS=()
pass() { PASS_COUNT=$((PASS_COUNT + 1)); echo "[PASS] ${PLABEL} $*"; }
fail() { FAIL_COUNT=$((FAIL_COUNT + 1)); echo "[FAIL] ${PLABEL} $*"; }
skip() { SKIP_COUNT=$((SKIP_COUNT + 1)); echo "[SKIP] ${PLABEL} $*"; }

usage() {
  cat <<'EOF'
Usage: run-sprint3.sh [--fixtures-only] [--group <C-S3-1|...|C-S3-11|all>] [--list]
  --fixtures-only   offline validation (cases/matrix/LF/bash -n/10 ieee fixtures); exit 0
  --group C-S3-N    run one Sprint 3 track-C group against the running 4.4.4 services
  (no args)         run all 11 groups (real red light on 4.4.3 baseline -> exit 1)
Env: REGB_CORE_URL, REGB_INTERNAL_URL, REGB_INTERNAL_URL_2, REGB_INTERNAL_TOKEN,
     REGB_SIM_USER, REGB_SIM_PASS, REGB_REPO_ROOT, REGB_LOG_DIR, REGB_S3_SAMPLES.
EOF
}
list_groups() {
  echo "groups: C-S3-1 AC 1e-6 baseline(AC-D3) [094..099] | C-S3-2 N-1 perf + dual-replica determinism [100..105] | C-S3-3 numeric invariance under 429 + QUEUE_FULL [106..109] | C-S3-4 SVG zero-XSS + determinism [110..114] | C-S3-5 composite stress NFR-01/02 + ramp zero OOM [115..122] | C-S3-6 memory/quotas/zero OOM [123..126] | C-S3-7 timeout + rate-limit coordination [127..129] | C-S3-8 severity recompute [130..132] | C-S3-9 static anti-pattern scan [133..137] | C-S3-10 Sprint2 rerun + final regression [138..140] | C-S3-11 container-internal dual-platform SVG [141..143]"
}

http() { # METHOD URL OUTFILE TOKEN INTERNAL_TOKEN [DATA_JSON] -> http code
  local method="$1" url="$2" out="$3" token="${4:-}" inv="${5:-}" data="${6:-}"
  local -a a=(-X "$method" --connect-timeout 3 --max-time 15 -sS -o "$out" -w '%{http_code}')
  [ -n "$token" ] && a+=(-H "X-Authorization: Bearer ${token}" -H "Authorization: Bearer ${token}")
  [ -n "$inv" ] && a+=(-H "X-Internal-Token: ${inv}")
  [ -n "$data" ] && a+=(-H "Content-Type: application/json" --data-binary "$data")
  local c; c="$(curl "${a[@]}" "$url" 2>"${out}.err")" || c="000"; [ -z "$c" ] && c="000"; printf '%s' "$c"
}
jget() { python3 - "$1" "$2" <<'PY' 2>/dev/null || true
import json,sys
cur=json.load(open(sys.argv[1]))
for k in sys.argv[2].split("."):
    cur=cur[k] if isinstance(cur,dict) and k in cur else None
    if cur is None: sys.exit(0)
print(cur)
PY
}
login_core() {
  [ -n "$TOKEN" ] && return 0
  local out="$REGB_LOG_DIR/s3-login-${RUN_ID}.json" p c
  p="$(python3 -c 'import json,sys; print(json.dumps({"username":sys.argv[1],"password":sys.argv[2]}))' "$REGB_SIM_USER" "$REGB_SIM_PASS")"
  c="$(http POST "$REGB_CORE_URL/api/auth/login" "$out" "" "" "$p")"
  [ "$c" = "200" ] || { fail "login POST /api/auth/login -> HTTP $c (core=$REGB_CORE_URL)"; return 1; }
  TOKEN="$(jget "$out" token)"; [ -n "$TOKEN" ] || { fail "login HTTP 200 but token empty"; return 1; }
  echo "[INFO] ${PLABEL} login ok user=$REGB_SIM_USER"; return 0
}
instantiate_case() { local c; c="$(http POST "$REGB_CORE_URL/api/simulation/models/built-in/${1}/instantiate" "$2" "$TOKEN" "")"; [ "$c" = "201" ] || { echo "[INFO] ${PLABEL} instantiate $1 -> HTTP $c" >&2; return 1; }; jget "$2" id; }
submit_task() { # name ttype model params outfile -> taskId (prints id only on 202)
  local payload c
  payload="$(python3 -c 'import json,sys; print(json.dumps({"name":sys.argv[1],"taskType":sys.argv[2],"modelId":sys.argv[3],"parameters":json.loads(sys.argv[4])}))' "$1" "$2" "$3" "$4")"
  c="$(http POST "$REGB_CORE_URL/api/simulation/tasks" "$5" "$TOKEN" "" "$payload")"
  if [ "$c" != "202" ]; then local sc; sc="$(jget "$5" simulationErrorCode)"; echo "[INFO] ${PLABEL} submit $2 -> HTTP $c simulationErrorCode=${sc:-none}" >&2; return 1; fi
  jget "$5" id
}
poll_task() { # taskId outfile -> terminal status or POLL_TIMEOUT:<code>
  local tid="$1" out="$2" dl=$(( $(date +%s) + REGB_TASK_TIMEOUT )) c st
  while :; do
    c="$(http GET "$REGB_CORE_URL/api/simulation/tasks/${tid}" "$out" "$TOKEN" "")"
    if [ "$c" = "200" ]; then st="$(jget "$out" status)"; case "$st" in SUCCEEDED|FAILED|TIMEOUT|CANCELLED) printf '%s' "$st"; return 0 ;; esac; fi
    [ "$(date +%s)" -ge "$dl" ] && { printf 'POLL_TIMEOUT:%s' "$c"; return 1; }; sleep "$REGB_POLL_INTERVAL"
  done
}
submit_and_wait() { LAST_TID="$(submit_task "$1" "$2" "$3" "$4" "${5}-sub.json")" || { LAST_TID=""; return 1; }; LAST_TASK="${5}-task.json"; LAST_ST="$(poll_task "$LAST_TID" "$LAST_TASK")" || true; return 0; }
get_result() { LAST_RES="${2}-res.json"; http GET "$REGB_CORE_URL/api/simulation/tasks/${1}/result" "$LAST_RES" "$TOKEN" ""; }
now_ms() { python3 -c 'import time; print(int(time.time()*1000))'; }
p95() { python3 - "$1" <<'PY'
import math,sys
v=sorted(float(x.strip()) for x in open(sys.argv[1]) if x.strip())
print("EMPTY" if not v else "%.3f"%v[min(len(v)-1,max(0,math.ceil(0.95*len(v))-1))])
PY
}
json_close() { python3 - "$1" "$2" "$3" "${4:-}" <<'PY'
import json,sys
def pick(d,p):
    for k in p.split("."): d=d[k] if isinstance(d,dict) and k in d else None
    return d
def cmp(x,y):
    if isinstance(x,bool) or isinstance(y,bool) or x is None or y is None or isinstance(x,str) or isinstance(y,str): return 0 if x==y else 1
    if isinstance(x,(int,float)) and isinstance(y,(int,float)): return 0 if abs(x-y)<=T*max(1.0,abs(x),abs(y)) else 1
    if isinstance(x,dict) and isinstance(y,dict): return 0 if set(x)==set(y) and all(cmp(x[k],y[k])==0 for k in x) else 1
    if isinstance(x,list) and isinstance(y,list): return 0 if len(x)==len(y) and all(cmp(a,b)==0 for a,b in zip(x,y)) else 1
    return 1
a=json.load(open(sys.argv[1])); b=json.load(open(sys.argv[2])); T=float(sys.argv[3]); k=sys.argv[4] if len(sys.argv)>4 else ""
if k: a=pick(a,k); b=pick(b,k)
sys.exit(0 if a is not None and b is not None and cmp(a,b)==0 else 1)
PY
}
n1_params() { python3 - "$N1_DIR/ieee30-n1-40-contingencies.json" "${1:-}" <<'PY'
import json,sys
d=json.load(open(sys.argv[1])); p={"mode":"AC","contingencies":d["contingencies"]}
if sys.argv[2]: p["branchLoadingLimitPercent"]=float(sys.argv[2])
print(json.dumps(p,separators=(",",":")))
PY
}

preflight_444() {
  local out="$REGB_LOG_DIR/s3-engine-${RUN_ID}.json" c sv
  [ -n "$REGB_INTERNAL_TOKEN" ] || { fail "preflight REGB_INTERNAL_TOKEN unset; cannot verify serviceVersion=4.4.4"; return 1; }
  c="$(http GET "$REGB_INTERNAL_URL/internal/simulation/v1/engine" "$out" "" "$REGB_INTERNAL_TOKEN")"
  [ "$c" = "200" ] || { fail "preflight GET /internal/simulation/v1/engine -> HTTP $c (service not ready)"; return 1; }
  sv="$(jget "$out" serviceVersion)"
  [ "$sv" = "4.4.4" ] || { fail "preflight serviceVersion=${sv:-missing} (expected 4.4.4; 4.4.3 baseline is red)"; return 1; }
  if python3 -c 'import json,sys; f=(json.load(open(sys.argv[1])).get("features") or {}); n=["customModelUpload","loadFlow","n1SecurityAnalysis","diagram","cancel"]; sys.exit(0 if set(f)==set(n) and all(f[k] is True for k in n) else 1)' "$out"
  then pass "preflight serviceVersion=4.4.4 features=5/5 true"; else fail "preflight features must be the 5 frozen booleans all true"; fi
}

# ---------------------------------------------------------------------------
# offline fixtures + document validation (shared by every mode)
# ---------------------------------------------------------------------------
check_offline() {
  PLABEL="fixtures"
  if python3 - "$CASES" "$IEEE_DIR" <<'PY'
import os,re,sys
t=open(sys.argv[1],encoding="utf-8").read(); ieee=sys.argv[2]
s1=t.split("## 第 1 节",1)[1].split("## 第 2 节",1)[0]; s2=t.split("## 第 2 节",1)[1]
rows=[[c.strip() for c in l.strip().strip("|").split("|")] for l in s1.splitlines() if l.strip().startswith("| TC-REGB-")]
errs=[]; ids=[c[0] for c in rows if len(c)==7]
if len(rows)!=50: errs.append("row_count=%d"%len(rows))
for c in rows:
    if len(c)!=7: errs.append("cols!=7: %s"%c[0]); continue
    if not re.search(r"UC-\d{2}\s+(MF|AF\d)",c[1]) or not re.search(r"PBI-\d{2}",c[1]) or not re.search(r"AC-[A-Z0-9-]+",c[1]): errs.append(c[0]+" col2 needs UC path; PBI; AC")
    if c[6] not in ("P0","P1","P2"): errs.append(c[0]+" priority "+c[6])
exp=["TC-REGB-%03d"%i for i in range(94,144)]
if len(ids)!=len(set(ids)) or set(ids)!=set(exp): errs.append("ids not contiguous 094..143 unique")
refs=set(); mrows=0
for l in s2.splitlines():
    if not l.strip().startswith("| UC-"): continue
    c=[x.strip() for x in l.strip().strip("|").split("|")]; mrows+=1
    if len(c)!=6: errs.append("matrix cols!=6"); continue
    if c[4]!="Covered": errs.append("matrix %s %s not Covered"%(c[0],c[1]))
    rs=re.findall(r"TC-REGB-\d{3}",c[3]); refs.update(rs)
    if not rs: errs.append("matrix %s %s no TC"%(c[0],c[1]))
    if any(r not in ids for r in rs): errs.append("matrix refs unknown TC")
if not mrows or any(x not in refs for x in exp): errs.append("matrix empty or TC not linked to UC path")
for f in "manifest.json ieee14cdf.txt ieee30cdf.txt ieee118cdf.txt ieee14-ac-baseline.json ieee14-dc-baseline.json ieee30-ac-baseline.json ieee30-dc-baseline.json ieee118-ac-baseline.json ieee118-dc-baseline.json".split():
    if not os.path.isfile(os.path.join(ieee,f)): errs.append("missing ieee fixture "+f)
if errs: print("\n".join("VIOLATION: "+e for e in errs)); sys.exit(1)
print("cases=50 ids=TC-REGB-094..143 columns=7 matrix_rows=%d all_Covered gap=0 fixtures=10"%mrows)
PY
  then pass "test-cases-sprint3.md 7 columns / TC-REGB-094..143 contiguous unique / matrix Covered gap=0 / 10 ieee fixtures"; else fail "offline case or matrix validation failed"; fi
  if python3 -c 'import sys; sys.exit(0 if b"\r" not in open(sys.argv[1],"rb").read() else 1)' "$SELF"; then pass "run-sprint3.sh pure LF"; else fail "run-sprint3.sh contains CR bytes"; fi
  if bash -n "$SELF"; then pass "bash -n run-sprint3.sh ok"; else fail "bash -n run-sprint3.sh failed"; fi
}

# ---------------------------------------------------------------------------
# groups
# ---------------------------------------------------------------------------
group_c_s3_1() {
  PLABEL="C-S3-1"; preflight_444 || return 1
  if python3 -c 'import json,re,sys; t=open(sys.argv[1],encoding="utf-8").read().lower(); json.load(open(sys.argv[1])); sys.exit(0 if "1e-6" in t and re.search(r"rebuild|rebuilt|重建",t) else 1)' "$IEEE_DIR/manifest.json"
  then pass "manifest keeps v1 snapshot and carries tolerance=1e-6 rebuild record (AC-D3)"; else fail "manifest missing tolerance=1e-6 rebuild record (AC-D3 hanging item 3)"; fi
  login_core || return 1
  local mo="$REGB_LOG_DIR/s3-c1-model.json" mid; mid="$(instantiate_case IEEE_30 "$mo")" || { fail "instantiate IEEE_30 failed"; return 1; }
  submit_and_wait "REGB S3 C-S3-1 AC 1e-6" LOAD_FLOW "$mid" '{"mode":"AC","tolerance":1e-6}' "$REGB_LOG_DIR/s3-c1" || { fail "AC tolerance=1e-6 submit not accepted"; return 1; }
  local code; code="$(get_result "$LAST_TID" "$REGB_LOG_DIR/s3-c1")"
  if [ "$LAST_ST" = "SUCCEEDED" ] && [ "$code" = "200" ] && python3 "$COMPARE" --compare-result "$LAST_RES" --baseline "$IEEE_DIR/ieee30-ac-baseline.json" --case IEEE_30 --mode AC --trace-id "REGB-S3-C1-${RUN_ID}" --result-path "$LAST_RES" >/dev/null; then pass "IEEE_30 AC tolerance=1e-6 matches rebuilt baseline within 1e-4 (result=$LAST_RES)"; else fail "IEEE_30 AC baseline compare failed status=$LAST_ST http=$code result=$LAST_RES"; fi
  local tol; tol="$(jget "$LAST_TASK" parameters.tolerance)"
  if python3 -c 'import sys; sys.exit(0 if abs(float(sys.argv[1])-1e-6)<=1e-12 else 1)' "${tol:-nan}" 2>/dev/null; then pass "task parameters.tolerance=$tol"; else fail "task parameters.tolerance=${tol:-missing} expected 1e-6"; fi
}
group_c_s3_2() {
  PLABEL="C-S3-2"; preflight_444 || return 1; login_core || return 1
  local mo="$REGB_LOG_DIR/s3-c2-model.json" mid; mid="$(instantiate_case IEEE_30 "$mo")" || { fail "instantiate IEEE_30 failed"; return 1; }
  local p; p="$(n1_params)"
  submit_and_wait "REGB S3 C-S3-2 N1 40" N1_SECURITY_ANALYSIS "$mid" "$p" "$REGB_LOG_DIR/s3-c2-n1" || { fail "N-1 40 submit not accepted"; return 1; }
  local code; code="$(get_result "$LAST_TID" "$REGB_LOG_DIR/s3-c2-n1")"
  if [ "$LAST_ST" = "SUCCEEDED" ] && [ "$code" = "200" ] && python3 "$VERIFY" --check-n1-result "$LAST_RES" --contingencies "$N1_DIR/ieee30-n1-40-contingencies.json" >/dev/null; then pass "N-1 40 counts/violationId/8.4 severity self-consistent (result=$LAST_RES)"; else fail "N-1 40 self-consistency failed status=$LAST_ST http=$code result=$LAST_RES"; fi
  local sf="$REGB_LOG_DIR/s3-c2-samples-${RUN_ID}.txt" i t0 t1; : > "$sf"
  for i in $(seq 1 "$REGB_S3_SAMPLES"); do t0="$(now_ms)"; submit_and_wait "REGB S3 C-S3-2 sample $i" N1_SECURITY_ANALYSIS "$mid" "$p" "$REGB_LOG_DIR/s3-c2-s$i" || { fail "N-1 sample $i not accepted"; break; }; [ "$LAST_ST" = "SUCCEEDED" ] || { fail "N-1 sample $i status=$LAST_ST"; break; }; t1="$(now_ms)"; echo $((t1-t0)) >> "$sf"; done
  local p95n; p95n="$(p95 "$sf")"
  if python3 -c 'import sys; sys.exit(0 if float(sys.argv[1])<=8000.0 and float(sys.argv[1])<=5552.0*1.2 else 1)' "${p95n/EMPTY/999999}" 2>/dev/null; then pass "N-1 P95=${p95n}ms <=8000ms and <=4.4.3(5.552s)+20% (raw=$sf)"; else fail "N-1 P95=${p95n}ms exceeds 8000ms or 6.6624s (raw=$sf)"; fi
  local i2; for i2 in 1 2; do ( submit_task "REGB S3 det $i2" LOAD_FLOW "$mid" '{"mode":"AC"}' "$REGB_LOG_DIR/s3-c2-det$i2-sub.json" > "$REGB_LOG_DIR/s3-c2-det$i2.id" 2>/dev/null ) & done; wait
  local tid1 tid2 ok=1; tid1="$(cat "$REGB_LOG_DIR/s3-c2-det1.id" 2>/dev/null)"; tid2="$(cat "$REGB_LOG_DIR/s3-c2-det2.id" 2>/dev/null)"
  if [ -n "$tid1" ] && [ -n "$tid2" ]; then
    poll_task "$tid1" "$REGB_LOG_DIR/s3-c2-det1-task.json" >/dev/null || ok=0; poll_task "$tid2" "$REGB_LOG_DIR/s3-c2-det2-task.json" >/dev/null || ok=0
    get_result "$tid1" "$REGB_LOG_DIR/s3-c2-det1" >/dev/null; get_result "$tid2" "$REGB_LOG_DIR/s3-c2-det2" >/dev/null
    if [ "$ok" = "1" ] && json_close "$REGB_LOG_DIR/s3-c2-det1-res.json" "$REGB_LOG_DIR/s3-c2-det2-res.json" 1e-4 loadFlow >/dev/null; then pass "dual-replica concurrent AC results identical within 1e-4 (sha=$(sha256sum "$REGB_LOG_DIR/s3-c2-det1-res.json" "$REGB_LOG_DIR/s3-c2-det2-res.json" | awk '{print $1}' | tr '\n' ' '))"; else fail "dual-replica concurrent AC results differ beyond 1e-4"; fi
  else fail "dual-replica concurrent AC submit failed"; fi
  [ "$(jget "$REGB_LOG_DIR/s3-c2-n1-res.json" securityAnalysis.baseCase.converged)" = "True" ] && pass "baseCase converged=true; variant/parse checks delegated to C-S3-9 static scan" || fail "baseCase converged not true"
}
group_c_s3_3() {
  PLABEL="C-S3-3"; preflight_444 || return 1; login_core || return 1
  local mo="$REGB_LOG_DIR/s3-c3-model.json" mid; mid="$(instantiate_case IEEE_30 "$mo")" || { fail "instantiate IEEE_30 failed"; return 1; }
  submit_and_wait "REGB S3 C-S3-3 base" LOAD_FLOW "$mid" '{"mode":"AC"}' "$REGB_LOG_DIR/s3-c3-base" || { fail "base AC not accepted"; return 1; }
  get_result "$LAST_TID" "$REGB_LOG_DIR/s3-c3-base" >/dev/null; mkdir -p "$REGB_LOG_DIR/s3-c3"; rm -f "$REGB_LOG_DIR"/s3-c3/b-*.json; local i
  for i in $(seq 1 25); do ( submit_task "REGB S3 burst $i" LOAD_FLOW "$mid" '{"mode":"AC"}' "$REGB_LOG_DIR/s3-c3/b-$i.json" > "$REGB_LOG_DIR/s3-c3/b-$i.id" 2>/dev/null ) & done; wait
  local n429=0 acc=0 rej=0 f sc
  for f in "$REGB_LOG_DIR"/s3-c3/b-*.json; do sc="$(jget "$f" simulationErrorCode)"; if [ -n "$sc" ]; then rej=$((rej+1)); [ "$sc" = "SIM-429-001" ] && n429=$((n429+1)); else acc=$((acc+1)); fi; done
  if [ "$n429" -ge 1 ] && [ "$n429" = "$rej" ]; then pass "capacity saturation produced $n429/25 429 + SIM-429-001 (accepted=$acc)"; else fail "expected 429 + SIM-429-001 under 25-task burst: n429=$n429 rejected=$rej accepted=$acc (rate limit off or capacity wrong)"; fi
  local ok=0 f2 id
  for f2 in "$REGB_LOG_DIR"/s3-c3/b-*.id; do id="$(cat "$f2" 2>/dev/null)"; [ -z "$id" ] && continue; poll_task "$id" "$REGB_LOG_DIR/s3-c3/t-$id.json" >/dev/null || true; get_result "$id" "$REGB_LOG_DIR/s3-c3/r-$id" >/dev/null; if json_close "$REGB_LOG_DIR/s3-c3-base-res.json" "$REGB_LOG_DIR/s3-c3/r-$id-res.json" 1e-4 loadFlow >/dev/null; then ok=$((ok+1)); else break; fi; done
  if [ "$ok" -ge 1 ] && [ "$ok" = "$acc" ]; then pass "accepted task results match pre-saturation baseline within 1e-4 ($ok/$acc)"; else fail "accepted task results affected by 429 window ($ok/$acc)"; fi
  local qf=0; for f in "$REGB_LOG_DIR"/s3-c3/t-*.json; do [ -f "$f" ] || continue; [ "$(jget "$f" error.code)" = "SIM-429-001" ] && [ "$(jget "$f" error.reason)" = "QUEUE_FULL" ] && qf=$((qf+1)); done
  [ "$qf" -ge 1 ] && pass "QUEUE_FULL terminal observed ($qf) with SIM-429-001/QUEUE_FULL" || fail "QUEUE_FULL terminal not observed in burst; re-run with saturated queue to validate AC-14-4"
}
group_c_s3_4() {
  PLABEL="C-S3-4"; preflight_444 || return 1; login_core || return 1
  local mo="$REGB_LOG_DIR/s3-c4-model.json" mid; mid="$(instantiate_case IEEE_30 "$mo")" || { fail "instantiate IEEE_30 failed"; return 1; }
  local typ code svg
  for typ in SLD NAD; do
    submit_and_wait "REGB S3 C-S3-4 $typ" LOAD_FLOW "$mid" "{\"mode\":\"AC\",\"generateDiagram\":true,\"diagramType\":\"$typ\"}" "$REGB_LOG_DIR/s3-c4-$typ" || { fail "$typ task not accepted"; continue; }
    code="$(get_result "$LAST_TID" "$REGB_LOG_DIR/s3-c4-$typ")"; svg="$REGB_LOG_DIR/s3-c4-$typ.svg"; http GET "$REGB_CORE_URL/api/simulation/tasks/${LAST_TID}/diagram?type=$typ" "$svg" "$TOKEN" "" >/dev/null
    if [ "$code" = "200" ] && python3 "$VERIFY" --check-svg "$svg" >/dev/null 2>&1; then pass "$typ SVG passes --check-svg (zero XSS, result=$LAST_RES)"; else fail "$typ SVG zero-XSS check failed (result=$LAST_RES)"; fi
  done
  local h1 h2 s1="$REGB_LOG_DIR/s3-c4-SLD.svg"
  submit_and_wait "REGB S3 C-S3-4 repeat" LOAD_FLOW "$mid" '{"mode":"AC","generateDiagram":true,"diagramType":"SLD"}' "$REGB_LOG_DIR/s3-c4-repeat" || fail "repeat SLD task not accepted"
  http GET "$REGB_CORE_URL/api/simulation/tasks/${LAST_TID}/diagram?type=SLD" "$REGB_LOG_DIR/s3-c4-SLD-2.svg" "$TOKEN" "" >/dev/null
  h1="$(sha256sum "$s1" | awk '{print $1}')"; h2="$(sha256sum "$REGB_LOG_DIR/s3-c4-SLD-2.svg" | awk '{print $1}')"
  [ "$h1" = "$h2" ] && pass "SVG generation deterministic sha256=$h1" || fail "SVG not deterministic h1=$h1 h2=$h2"
  [ "$h1" = "$(jget "$REGB_LOG_DIR/s3-c4-SLD-res.json" diagram.sha256)" ] && pass "GET diagram sha256 equals result.diagram.sha256" || fail "GET diagram sha256 differs from result.diagram.sha256"
}
group_c_s3_5() {
  PLABEL="C-S3-5"; preflight_444 || return 1; login_core || return 1
  local f="$REGB_LOG_DIR/s3-c5-login-${RUN_ID}.txt" i t0 t1 code p; : > "$f"
  p="$(python3 -c 'import json,sys; print(json.dumps({"username":sys.argv[1],"password":sys.argv[2]}))' "$REGB_SIM_USER" "$REGB_SIM_PASS")"
  for i in $(seq 1 "$REGB_S3_SAMPLES"); do t0="$(now_ms)"; code="$(http POST "$REGB_CORE_URL/api/auth/login" "$REGB_LOG_DIR/s3-c5-l.json" "" "" "$p")"; t1="$(now_ms)"; [ "$code" = "200" ] && echo $((t1-t0)) >> "$f"; done
  local p95l; p95l="$(p95 "$f")"; if python3 -c 'import sys; sys.exit(0 if float(sys.argv[1])<=500.0 else 1)' "${p95l/EMPTY/999999}" 2>/dev/null; then pass "login P95=${p95l}ms <=500ms"; else fail "login P95=${p95l}ms >500ms"; fi
  local mo="$REGB_LOG_DIR/s3-c5-model.json" mid; mid="$(instantiate_case IEEE_30 "$mo")" || { fail "instantiate IEEE_30 failed"; return 1; }
  local fa="$REGB_LOG_DIR/s3-c5-ac-${RUN_ID}.txt"; : > "$fa"
  for i in $(seq 1 "$REGB_S3_SAMPLES"); do t0="$(now_ms)"; submit_and_wait "REGB S3 C-S3-5 AC $i" LOAD_FLOW "$mid" '{"mode":"AC"}' "$REGB_LOG_DIR/s3-c5-ac$i" || { fail "AC sample $i not accepted"; break; }; [ "$LAST_ST" = "SUCCEEDED" ] || { fail "AC sample $i status=$LAST_ST"; break; }; t1="$(now_ms)"; echo $((t1-t0)) >> "$fa"; done
  local p95a; p95a="$(p95 "$fa")"; if python3 -c 'import sys; sys.exit(0 if float(sys.argv[1])<=2000.0 else 1)' "${p95a/EMPTY/999999}" 2>/dev/null; then pass "IEEE_30 AC P95=${p95a}ms <=2s"; else fail "IEEE_30 AC P95=${p95a}ms >2s"; fi
  local fr="$REGB_LOG_DIR/s3-c5-rest-${RUN_ID}.txt"; : > "$fr"
  for i in $(seq 1 50); do t0="$(now_ms)"; code="$(http GET "$REGB_CORE_URL/api/simulation/tasks?page=0&size=10" "$REGB_LOG_DIR/s3-c5-list.json" "$TOKEN" "")"; t1="$(now_ms)"; [ "$code" = "200" ] && echo $((t1-t0)) >> "$fr"; done
  local p95r; p95r="$(p95 "$fr")"; if python3 -c 'import sys; sys.exit(0 if float(sys.argv[1])<=200.0 else 1)' "${p95r/EMPTY/999999}" 2>/dev/null; then pass "non-solve REST P95=${p95r}ms <=200ms (n=$(wc -l < "$fr"))"; else fail "non-solve REST P95=${p95r}ms >200ms n=$(wc -l < "$fr")"; fi
  local burst="$REGB_LOG_DIR/s3-c5-ramp"; mkdir -p "$burst"; local n j
  for n in 1 12 24 48; do rm -f "$burst"/b-*.json; for j in $(seq 1 "$n"); do ( submit_task "REGB S3 ramp $n-$j" LOAD_FLOW "$mid" '{"mode":"AC"}' "$burst/b-$j.json" > "$burst/b-$j.id" 2>/dev/null ) & done; wait; done
  if command -v docker >/dev/null 2>&1; then local oom; oom="$(docker inspect -f '{{.State.OOMKilled}}' simulation-service-1 simulation-service-2 2>/dev/null | grep -c -i false || true)"; [ "${oom:-0}" -ge 2 ] && pass "ramp 1/12/24/48: both replicas OOMKilled=false" || fail "ramp OOMKilled check failed (false_count=${oom:-0})"; else fail "docker CLI unavailable: OOMKilled/resource sampling NOT_EXECUTED (not passed)"; fi
  local prom act q; prom="$(curl -sS --max-time 5 "$REGB_INTERNAL_URL/actuator/prometheus" 2>/dev/null)"
  act="$(printf '%s\n' "$prom" | grep -E '^executor_active_threads' | awk '{s+=$NF} END{print s+0}')"; q="$(printf '%s\n' "$prom" | grep -E '^executor_queued_tasks' | awk '{s+=$NF} END{print s+0}')"
  if printf '%s' "$prom" | grep -q 'executor_active_threads' && [ "${act:-99}" -le 2 ] && [ "${q:-99}" -le 10 ]; then pass "executor metrics bounded active=${act}<=2 queued=${q}<=10"; else fail "executor metrics missing/over limit active=${act:-missing} queued=${q:-missing}"; fi
}
group_c_s3_6() {
  PLABEL="C-S3-6"; preflight_444 || return 1
  command -v docker >/dev/null 2>&1 || { fail "docker CLI unavailable: memory/quotas NOT_EXECUTED (not passed)"; return 1; }
  local name lim cpu oom ok=1
  for name in simulation-service-1 simulation-service-2; do lim="$(docker inspect -f '{{.HostConfig.Memory}}' "$name" 2>/dev/null || echo 0)"; cpu="$(docker inspect -f '{{.HostConfig.NanoCpus}}' "$name" 2>/dev/null || echo 0)"; oom="$(docker inspect -f '{{.State.OOMKilled}}' "$name" 2>/dev/null || echo true)"; python3 -c 'import sys; sys.exit(0 if 0<int(sys.argv[1])<=int(1.5*1024**3) and 0<int(sys.argv[2])<=2_000_000_000 and sys.argv[3]=="false" else 1)' "${lim:-0}" "${cpu:-0}" "$oom" || ok=0; done
  [ "$ok" = "1" ] && pass "both replicas mem_limit<=1.5GiB, cpus<=2, OOMKilled=false" || fail "replica quota/OOM inspect check failed"
  local prom; prom="$(curl -sS --max-time 5 "$REGB_INTERNAL_URL/actuator/prometheus" 2>/dev/null)"
  if printf '%s' "$prom" | grep -q 'jvm_memory_used_bytes' && printf '%s' "$prom" | grep -q 'executor_active_threads' && printf '%s' "$prom" | grep -q 'executor_queued_tasks'; then pass "prometheus exposes jvm_memory_used_bytes + executor_active_threads + executor_queued_tasks"; else fail "required Micrometer metric families missing"; fi
  local hb ha; hb="$(printf '%s\n' "$prom" | grep -E '^jvm_memory_used_bytes' | grep 'area="heap"' | awk '{s+=$NF} END{print s+0}')"
  login_core || return 1; local mo="$REGB_LOG_DIR/s3-c6-model.json" mid; mid="$(instantiate_case IEEE_30 "$mo")" || { fail "instantiate failed"; return 1; }
  mkdir -p "$REGB_LOG_DIR/s3-c6"; local i2; for i2 in $(seq 1 24); do ( submit_task "REGB S3 mem $i2" LOAD_FLOW "$mid" '{"mode":"AC"}' "$REGB_LOG_DIR/s3-c6/m-$i2.json" > "$REGB_LOG_DIR/s3-c6/m-$i2.id" 2>/dev/null ) & done; wait
  sleep "${REGB_S3_REST_SECONDS}"
  ha="$(curl -sS --max-time 5 "$REGB_INTERNAL_URL/actuator/prometheus" 2>/dev/null | grep -E '^jvm_memory_used_bytes' | grep 'area="heap"' | awk '{s+=$NF} END{print s+0}')"
  if python3 -c 'import sys; b=float(sys.argv[1]); a=float(sys.argv[2]); sys.exit(0 if b>0 and (a-b)/b<=0.15 else 1)' "${hb:-0}" "${ha:-0}" 2>/dev/null; then pass "heap growth <=15% after 24 tasks + ${REGB_S3_REST_SECONDS}s rest (before=${hb} after=${ha})"; else fail "heap growth >15% or samples missing (before=${hb:-0} after=${ha:-0})"; fi
}
group_c_s3_7() {
  PLABEL="C-S3-7"; preflight_444 || return 1; login_core || return 1
  local mo="$REGB_LOG_DIR/s3-c7-model.json" mid; mid="$(instantiate_case IEEE_30 "$mo")" || { fail "instantiate failed"; return 1; }
  local i tmo=0; for i in $(seq 1 10); do submit_and_wait "REGB S3 C-S3-7 normal $i" LOAD_FLOW "$mid" '{"mode":"AC"}' "$REGB_LOG_DIR/s3-c7-n$i" || { fail "normal task $i not accepted"; return 1; }; [ "$LAST_ST" = "TIMEOUT" ] && tmo=$((tmo+1)); [ "$LAST_ST" = "SUCCEEDED" ] || fail "normal task $i status=$LAST_ST"; done
  [ "$tmo" = "0" ] && pass "10 normal runs TIMEOUT=0 (all SUCCEEDED)" || fail "normal load produced $tmo TIMEOUT (expected 0)"
  submit_and_wait "REGB S3 C-S3-7 timeout" LOAD_FLOW "$mid" '{"mode":"AC"}' "$REGB_LOG_DIR/s3-c7-to" || { fail "timeout probe task not accepted"; return 1; }
  local ec; ec="$(jget "$LAST_TASK" error.code)"
  [ "$LAST_ST" = "TIMEOUT" ] && [ "$ec" = "SIM-408-001" ] && pass "TIMEOUT carries SIM-408-001" || fail "queued timeout probe status=$LAST_ST error.code=${ec:-none} (SIM-408-001 expected under saturated timeout)"
}
group_c_s3_8() {
  PLABEL="C-S3-8"; preflight_444 || return 1; login_core || return 1
  local mo="$REGB_LOG_DIR/s3-c8-model.json" mid; mid="$(instantiate_case IEEE_30 "$mo")" || { fail "instantiate failed"; return 1; }
  submit_and_wait "REGB S3 C-S3-8 severity" N1_SECURITY_ANALYSIS "$mid" "$(n1_params 50.0)" "$REGB_LOG_DIR/s3-c8" || { fail "N-1 severity task not accepted"; return 1; }
  local code; code="$(get_result "$LAST_TID" "$REGB_LOG_DIR/s3-c8")"
  if [ "$LAST_ST" = "SUCCEEDED" ] && [ "$code" = "200" ] && python3 "$VERIFY" --check-n1-result "$LAST_RES" --contingencies "$N1_DIR/ieee30-n1-40-contingencies.json" >/dev/null; then pass "section 8.4 boundary severity recompute matches result (3 types x 3 tiers, result=$LAST_RES)"; else fail "section 8.4 severity recompute mismatch status=$LAST_ST http=$code result=$LAST_RES"; fi
}
group_c_s3_9() {
  PLABEL="C-S3-9"; preflight_444 || return 1
  local root="$REGB_REPO_ROOT/deliverable"; [ -d "$root/productservices" ] || { fail "static scan blocked: $root/productservices not readable (tester container does not mount deliverable/)"; return 1; }
  local out="$REGB_LOG_DIR/s3-c9-static-${RUN_ID}.log"
  if python3 - "$root" > "$out" 2>&1 <<'PY'
import os,re,sys
root=sys.argv[1]; ps=os.path.join(root,"productservices"); errs=[]; nn=0; pa=0; va=0; lh=[]
for dp,_,fs in os.walk(ps):
    if "/target/" in dp or "/test/" in dp: continue
    for fn in fs:
        if not fn.endswith(".java"): continue
        p=os.path.join(dp,fn); ls=open(p,encoding="utf-8",errors="replace").read().splitlines(); src="\n".join(ls)
        nn+=src.count("new Network("); pa+=len(re.findall(r"Network\.read\b|IeeeCdfImporter|MatPowerImporter|NetworkFactory",src)); va+=len(re.findall(r"createVariant|cloneVariant|VariantManager|setWorkingVariant",src))
        depth=0; lp=[]
        for ln in ls:
            if re.search(r"\b(for|while)\s*\(",ln): lp.append(depth)
            if lp and re.search(r"Network\.read\b|new Network\(|IeeeCdfImporter|MatPowerImporter",ln): lh.append(p)
            depth+=ln.count("{")-ln.count("}")
            while lp and depth<=lp[-1]: lp.pop()
if nn: errs.append("new Network=%d expected 0"%nn)
if lh: errs.append("loop-body parse/new Network=%d"%len(lh))
if va<1: errs.append("VariantManager reuse=0")
for dp,_,fs in os.walk(os.path.join(root,"core")):
    if "/target/" in dp: continue
    for fn in fs:
        if fn.endswith((".java",".xml",".gradle")) and "powsybl" in open(os.path.join(dp,fn),encoding="utf-8",errors="replace").read().lower(): errs.append("core powsybl: "+fn)
sp=os.path.join(ps,"src","pom.xml"); st=open(sp,encoding="utf-8",errors="replace").read().lower() if os.path.isfile(sp) else ""
for b in ("postgresql","mysql","mariadb","cassandra","mongodb","redis","hikaricp"):
    if b in st: errs.append("simulation DB driver "+b)
for dp,ds,_ in os.walk(root):
    if os.path.basename(dp)=="src" and "test" in ds: errs.append("src/test/ at "+dp)
if os.path.isdir(os.path.join(ps,"simulation-service")): errs.append("simulation-service dir forbidden")
if not os.path.isdir(os.path.join(root,"connectivity")): errs.append("connectivity missing")
print("new_network=%d parse_calls=%d variant_calls=%d loop_hits=%d"%(nn,pa,va,len(lh)))
if errs: print("\n".join("VIOLATION: "+e for e in errs)); sys.exit(1)
PY
  then pass "static anti-pattern scan: loop parse/new Network=0, VariantManager reuse present, core no powsybl, simulation no DB driver (log=$out)"; else cat "$out"; fail "static anti-pattern scan violations (log=$out)"; fi
}
group_c_s3_10() {
  PLABEL="C-S3-10"; local f2="$REGB_LOG_DIR/s3-c10-s2-${RUN_ID}.log" f1="$REGB_LOG_DIR/s3-c10-s1-${RUN_ID}.log"
  if bash "$S2_RUN" > "$f2" 2>&1; then pass "Sprint 2 track C full rerun exit 0 (NOT_EXECUTED rerun, log=$f2)"; else tail -n 8 "$f2"; fail "Sprint 2 track C full rerun red exit!=0 (log=$f2)"; fi
  if [ -n "$REGB_INTERNAL_TOKEN" ]; then if bash "$S1_RUN" > "$f1" 2>&1; then pass "Sprint 1 PowSyBl baseline full rerun exit 0 (log=$f1)"; else tail -n 8 "$f1"; fail "Sprint 1 PowSyBl baseline rerun red (log=$f1)"; fi; else fail "Sprint 1 full rerun NOT_EXECUTED: REGB_INTERNAL_TOKEN unset"; fi
  local ne="$REGB_LOG_DIR/s3-not-executed-${RUN_ID}.md"
  [ -f "$ne" ] && grep -q -E 'TC-REGB|NOT_EXECUTED' "$ne" && pass "NOT_EXECUTED list archived ($ne)" || fail "NOT_EXECUTED list not archived at $ne (TC/reason/re-run command/owner required)"
}
group_c_s3_11() {
  PLABEL="C-S3-11"; preflight_444 || return 1
  command -v docker >/dev/null 2>&1 || { fail "docker CLI unavailable: container-internal SVG checks NOT_EXECUTED (not passed)"; return 1; }
  local fc; fc="$(docker exec simulation-service-1 sh -lc 'fc-list 2>/dev/null | wc -l' 2>/dev/null || echo 0)"
  [ "${fc:-0}" -ge 1 ] && pass "container fc-list records=${fc} >=1 (no headless font starvation)" || fail "container fc-list records=${fc} (expected >=1)"
  local logs; logs="$(docker logs simulation-service-1 2>&1 | grep -c -E 'HeadlessException|FontConfiguration' || true)"
  [ "${logs:-0}" = "0" ] && pass "simulation-service-1 logs Headless/FontConfiguration errors=0" || fail "simulation-service-1 logs contain ${logs} headless/font error(s)"
  local a="$REGB_LOG_DIR/s3-c4-SLD.svg" b="$REGB_LOG_DIR/s3-c4-SLD-2.svg"
  if [ -f "$a" ] && [ -f "$b" ]; then
    docker cp "$a" simulation-service-1:/tmp/s3-a.svg >/dev/null 2>&1 || true; docker cp "$b" simulation-service-1:/tmp/s3-b.svg >/dev/null 2>&1 || true
    local uniq; uniq="$(docker exec simulation-service-1 sh -lc 'sha256sum /tmp/s3-a.svg /tmp/s3-b.svg 2>/dev/null | awk "{print \$1}" | sort -u | wc -l' 2>/dev/null || echo 0)"
    [ "${uniq:-0}" = "1" ] && pass "container-internal SVG comparison (sha256 identical inside container, C-S2-6 alignment, hanging item 4)" || fail "container-internal SVG compare failed or files missing (uniq=${uniq:-0})"
  else fail "no generated SVG pair available for container-internal compare (run C-S3-4 first)"; fi
}
run_group() {
  case "$1" in
    C-S3-1) group_c_s3_1 || true ;; C-S3-2) group_c_s3_2 || true ;; C-S3-3) group_c_s3_3 || true ;;
    C-S3-4) group_c_s3_4 || true ;; C-S3-5) group_c_s3_5 || true ;; C-S3-6) group_c_s3_6 || true ;;
    C-S3-7) group_c_s3_7 || true ;; C-S3-8) group_c_s3_8 || true ;; C-S3-9) group_c_s3_9 || true ;;
    C-S3-10) group_c_s3_10 || true ;; C-S3-11) group_c_s3_11 || true ;;
    all) local g; for g in $(seq 1 11); do run_group "C-S3-$g"; done ;;
    *) echo "ERROR: unknown group '$1' (use C-S3-1..C-S3-11 or all)" >&2; exit 2 ;;
  esac
}
MODE="all"
while [ $# -gt 0 ]; do
  case "$1" in
    --fixtures-only) MODE="fixtures"; shift ;;
    --group) [ $# -lt 2 ] && { echo "ERROR: --group requires value" >&2; exit 2; }; SEL_GROUPS+=("$2"); MODE="group"; shift 2 ;;
    --group=*) SEL_GROUPS+=("${1#*=}"); MODE="group"; shift ;;
    --list) list_groups; exit 0 ;;
    -h|--help) usage; exit 0 ;;
    *) echo "ERROR: unknown argument: $1" >&2; usage >&2; exit 2 ;;
  esac
done
echo "=== regb-s3 run $(date -u +%FT%TZ) mode=$MODE repo=$REGB_REPO_ROOT log=$LOG_FILE"
echo "=== core=$REGB_CORE_URL internal=$REGB_INTERNAL_URL internal2=$REGB_INTERNAL_URL_2"
["$REGB_INTERNAL_TOKEN" ] && echo "=== REGB_INTERNAL_TOKEN=***set***" || echo "=== REGB_INTERNAL_TOKEN=unset"
if [ "$MODE" = "fixtures" ]; then
  check_offline
  echo "=== regb-s3 summary mode=fixtures PASS=$PASS_COUNT FAIL=$FAIL_COUNT SKIP=$SKIP_COUNT log=$LOG_FILE"
  if [ "$FAIL_COUNT" -gt 0 ]; then echo "=== regb-s3 result=FAIL exit=1"; exit 1; fi
  echo "=== regb-s3 result=PASS exit=0"; exit 0
fi
check_offline
if [ "$MODE" = "group" ]; then for g in "${SEL_GROUPS[@]}"; do run_group "$g"; done; else run_group all; fi
echo "=== regb-s3 summary mode=$MODE PASS=$PASS_COUNT FAIL=$FAIL_COUNT SKIP=$SKIP_COUNT log=$LOG_FILE"
if [ "$FAIL_COUNT" -gt 0 ]; then echo "=== regb-s3 result=FAIL exit=1"; exit 1; fi
echo "=== regb-s3 result=PASS exit=0"; exit 0
