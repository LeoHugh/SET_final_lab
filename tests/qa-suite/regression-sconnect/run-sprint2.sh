#!/usr/bin/env bash
# Sprint 2（4.4.3）Stage 2 累积回归与 EC1 门禁（轨道 B：tester-reg-a）
#
#   tests/qa-suite/regression-sconnect/run-sprint2.sh                    # 全量 B-S2-1 ~ B-S2-6
#   tests/qa-suite/regression-sconnect/run-sprint2.sh --group B-S2-2    # 只运行指定组
#   tests/qa-suite/regression-sconnect/run-sprint2.sh --list             # 列出组与 TC 编号
#   tests/qa-suite/regression-sconnect/run-sprint2.sh --fixtures-only    # 静态夹具/用例自检
#
# 测试先行静态自检（--fixtures-only，全部通过 exit 0，任一失败 exit 1）：
#   - test-cases-sprint2.md 的 TC 行均为 7 列；
#   - TC-REGA-032..057（26 条）与 TC-EC1-018..048（31 条）连续、无重号、无缺号；
#   - ec1/fixtures/ec1-sample.xiidm 存在且含 iidm:network；
#   - ec1/smoke.sh 与本脚本纯 LF、bash -n 通过、无大写递归 grep 标志。
#
# 完整模式组（未就绪或 4.4.2 仿真基线未真实通过一律真实 [FAIL] 并 exit 1）：
#   B-S2-1 4.4.1 原功能回归：调用 regression-sconnect/run.sh 全量 B-1 ~ B-8
#   B-S2-2 4.4.2 仿真基线回归：SIMULATION_ENGINEER 登录 / 内置算例 / AC+DC 潮流 /
#          任务分页 / WS / CUSTOMER_USER 越权 / 跨租户 403-002 / 篡改 JWT 401-001 / 四角色
#   B-S2-3 累积汇总：退出码记录全 0、日志非空无 [FAIL]、connectivity 基线哈希可复算一致
#   B-S2-4 调用 ec1/smoke.sh 完整模式（默认连续 3 次），每次 exit 0 且 wall-clock <= 180s
#   B-S2-5 sconnect-edge-1 容器/健康复核：容器 running/healthy、边缘健康 200 UP、
#          sconnect_edge 独立库表数 >= 1 且 public.queue 存在、smoke.sh 含边缘健康断言
#   B-S2-6 SC_SIM_ALERT_STUB=false 原告警链路隔离：ruleChains/alarms/calculatedFields 200，
#          只读复用 script/deploy/scenarios.py alarm exit 0，越限新增告警 1:1 且不串扰
#
# 退出码：全部通过 -> 0；任一检查失败 -> 1（阻断流水线）。
# 日志：默认写到 ${TMPDIR:-/tmp}/rega-s2-logs/sprint2-<timestamp>.log。
#
# 环境变量（全部可覆盖，带默认值）：
#   REGA_S2_CORE_URL           core 基地址                  默认 {REGA_CORE_URL:-http://localhost:28280}
#   REGA_S2_FRONTEND_URL       webconsole 基地址            默认 {REGA_FRONTEND_URL:-http://localhost:28200}
#   REGA_S2_HTTP_TRANSPORT_URL connectivity HTTP 传输       默认 {REGA_HTTP_TRANSPORT_URL:-http://localhost:28281}
#   REGA_S2_EDGE_URL           edgeruntime 基地址           默认 http://localhost:28290
#   REGA_S2_LOG_DIR            日志与退出码目录             默认 ${TMPDIR:-/tmp}/rega-s2-logs
#   REGA_SIM_USER/PASSWORD     SIMULATION_ENGINEER          默认 sim@sconnect.org / simulation
#   REGA_TENANT_B_USER/PASSWORD 第二租户仿真账号            默认 tenant-b-sim@sconnect.org / tenant-b
#   REGA_S2_SMOKE_RUNS         B-S2-4 连续执行次数          默认 3
#   REGA_S2_EDGE_CONTAINER     边缘容器名                   默认 sconnect-edge-1
#   REGA_S2_EDGE_DB            边缘独立库名                 默认 sconnect_edge
#   REGA_PG_HOST/PORT/USER/PASS/K DB 连接                   默认 localhost / 28250 / postgres / postgres
set -uo pipefail

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../.." && pwd)"

core_url="${REGA_S2_CORE_URL:-${REGA_CORE_URL:-http://localhost:28280}}"
frontend_url="${REGA_S2_FRONTEND_URL:-${REGA_FRONTEND_URL:-http://localhost:28200}}"
http_transport_url="${REGA_S2_HTTP_TRANSPORT_URL:-${REGA_HTTP_TRANSPORT_URL:-http://localhost:28281}}"
edge_url="${REGA_S2_EDGE_URL:-${REGA_EDGE_URL:-http://localhost:28290}}"
tenant_user="${REGA_TENANT_USER:-tenant@sconnect.org}"
tenant_pass="${REGA_TENANT_PASS:-tenant}"
sysadmin_user="${REGA_SYSADMIN_USER:-admin@sconnect.org}"
sysadmin_pass="${REGA_SYSADMIN_PASS:-admin}"
customer_user="${REGA_CUSTOMER_USER:-customer@sconnect.org}"
customer_pass="${REGA_CUSTOMER_PASS:-customer}"
sim_user="${REGA_SIM_USER:-sim@sconnect.org}"
sim_pass="${REGA_SIM_PASSWORD:-simulation}"
tenant_b_user="${REGA_TENANT_B_USER:-tenant-b-sim@sconnect.org}"
tenant_b_pass="${REGA_TENANT_B_PASSWORD:-tenant-b}"
log_dir="${REGA_S2_LOG_DIR:-${TMPDIR:-/tmp}/rega-s2-logs}"
smoke_runs="${REGA_S2_SMOKE_RUNS:-3}"
edge_container="${REGA_S2_EDGE_CONTAINER:-sconnect-edge-1}"
edge_db="${REGA_S2_EDGE_DB:-sconnect_edge}"
pg_host="${REGA_PG_HOST:-localhost}"
pg_port="${REGA_PG_PORT:-28250}"
pg_user="${REGA_PG_USER:-postgres}"
pg_pass="${REGA_PG_PASS:-postgres}"

tc_md="$repo_root/tests/qa-suite/regression-sconnect/test-cases-sprint2.md"
sample_xiidm="$repo_root/tests/qa-suite/ec1/fixtures/ec1-sample.xiidm"
smoke_sh="$repo_root/tests/qa-suite/ec1/smoke.sh"

SEL_GROUPS=("B-S2-1" "B-S2-2" "B-S2-3" "B-S2-4" "B-S2-5" "B-S2-6")
group="all"
fixtures_only=0

usage() {
  sed -n '2,32p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//'
}

list_groups() {
  cat <<'EOF'
B-S2-1  4.4.1 原功能回归（run.sh 全量）        TC-REGA-032 ~ TC-REGA-036
B-S2-2  4.4.2 仿真基线回归                     TC-REGA-037 ~ TC-REGA-049
B-S2-3  累积汇总（日志/退出码/连接层基线）     TC-REGA-048, TC-REGA-049
B-S2-4  EC1 冒烟（ec1/smoke.sh 连续 3 次）     TC-REGA-050 ~ TC-REGA-051
B-S2-5  sconnect-edge-1 容器与独立库复核       TC-REGA-052 ~ TC-REGA-053
B-S2-6  原设备告警链路隔离（Stub=false）       TC-REGA-054 ~ TC-REGA-057
all     全部组 B-S2-1 ~ B-S2-6
EOF
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --group)
      [[ $# -ge 2 ]] || { echo "run-sprint2.sh: --group requires a value" >&2; exit 2; }
      group="$2"; shift 2 ;;
    --group=*)
      group="${1#*=}"; shift ;;
    --fixtures-only)
      fixtures_only=1; shift ;;
    --list)
      list_groups; exit 0 ;;
    -h|--help)
      usage; exit 0 ;;
    *)
      echo "run-sprint2.sh: unknown argument: $1" >&2
      usage >&2
      exit 2 ;;
  esac
done

if (( ! fixtures_only )) && [[ "$group" != "all" ]]; then
  valid=0
  for g in "${SEL_GROUPS[@]}"; do
    [[ "$g" == "$group" ]] && valid=1
  done
  if (( ! valid )); then
    echo "run-sprint2.sh: unknown group: $group (expected B-S2-1..B-S2-6 or all)" >&2
    exit 2
  fi
fi

failures=0
pass() { printf '  [ok]   %s\n' "$1"; }
fail() {
  printf '  [FAIL] %s\n' "$1"
  failures=$((failures + 1))
}
note() { printf '  [note] %s\n' "$1"; }
section() { printf '\n== %s\n' "$1"; }

have() { command -v "$1" >/dev/null 2>&1; }

# ---------------------------------------------------------------------------
# --fixtures-only 静态自检
# ---------------------------------------------------------------------------
check_md_cases() {
  local md_out md_status
  if [[ ! -f "$tc_md" ]]; then
    fail "test-cases-sprint2.md missing: $tc_md"
    return
  fi
  md_out="$(python3 - "$tc_md" <<'PY'
import re, sys
path = sys.argv[1]
try:
    lines = open(path, encoding="utf-8").read().splitlines()
except Exception as exc:
    print("PROBLEM\tcannot read: %s" % exc)
    raise SystemExit(0)
rega_rows, ec1_rows, col_problems = [], [], []
for raw in lines:
    s = raw.strip()
    m = re.match(r"^\|\s*(TC-REGA-\d+)\s*\|", s)
    if m:
        cells = s.strip("|").split("|")
        if len(cells) != 7:
            col_problems.append("%s:%d" % (m.group(1), len(cells)))
        rega_rows.append(m.group(1)[-3:])
        continue
    m = re.match(r"^\|\s*(TC-EC1-\d+)\s*\|", s)
    if m:
        cells = s.strip("|").split("|")
        if len(cells) != 7:
            col_problems.append("%s:%d" % (m.group(1), len(cells)))
        ec1_rows.append(m.group(1)[-3:])
problems = []
if col_problems:
    problems.append("column-count!=7: " + ",".join(col_problems[:8]))
def check_ids(rows, start, end, label):
    expected = [("%03d" % i) for i in range(start, end + 1)]
    if len(rows) != len(set(rows)):
        problems.append(label + " duplicate ids")
    missing = [x for x in expected if x not in rows]
    extra = [x for x in rows if x not in expected]
    if missing:
        problems.append(label + " missing " + ",".join(missing))
    if extra:
        problems.append(label + " unexpected " + ",".join(extra))
    if not missing and not extra and rows != expected:
        problems.append(label + " out of order")
check_ids(rega_rows, 32, 57, "TC-REGA")
check_ids(ec1_rows, 18, 48, "TC-EC1")
if problems:
    print("PROBLEM\t" + " ; ".join(problems))
else:
    print("OK\tTC-REGA-032..057=%d TC-EC1-018..048=%d" % (len(rega_rows), len(ec1_rows)))
PY
)"
  md_status="$(printf '%s' "$md_out" | sed -n '1p')"
  case "$md_status" in
    OK*)
      pass "test-cases-sprint2.md 7-column TC rows and continuous ids (${md_status#OK	})" ;;
    PROBLEM*)
      fail "test-cases-sprint2.md invalid: ${md_status#PROBLEM	}" ;;
    *)
      fail "test-cases-sprint2.md validation produced unexpected output: ${md_out:-empty}" ;;
  esac
}

check_script_hygiene() { # $1 label, $2 path
  local label="$1" path="$2" cr
  if [[ ! -f "$path" ]]; then
    fail "$label missing: $path"
    return
  fi
  cr="$(LC_ALL=C tr -cd '\r' < "$path" | wc -c | tr -d ' ')"
  if [[ "$cr" == "0" ]]; then
    pass "$label pure LF (0 CR bytes)"
  else
    fail "$label contains CR bytes ($cr)"
  fi
  if bash -n "$path" 2>/dev/null; then
    pass "$label bash -n ok"
  else
    fail "$label bash -n failed"
  fi
  if python3 - "$path" <<'PY'
import re, sys
data = open(sys.argv[1], "rb").read()
pat = re.compile(rb"grep\s+-[A-Za-z]*R(?![A-Za-z])")
sys.exit(1 if pat.search(data) else 0)
PY
  then
    pass "$label no uppercase recursive grep flag"
  else
    fail "$label uses uppercase recursive grep flag"
  fi
}

fixtures_check() {
  section "Sprint 2 static self-check (test-cases / fixtures / script hygiene)"
  check_md_cases

  if [[ ! -f "$sample_xiidm" ]]; then
    fail "ec1-sample.xiidm missing: $sample_xiidm"
  elif grep -q 'iidm:network' "$sample_xiidm"; then
    sz="$(wc -c < "$sample_xiidm" 2>/dev/null | tr -d ' ')"
    pass "ec1-sample.xiidm contains iidm:network (${sz} bytes)"
  else
    fail "ec1-sample.xiidm does not contain iidm:network ($sample_xiidm)"
  fi

  check_script_hygiene "ec1/smoke.sh" "$smoke_sh"
  check_script_hygiene "run-sprint2.sh" "${BASH_SOURCE[0]}"
}

if (( fixtures_only )); then
  echo "== Sprint 2 fixtures-only self-check (tester-reg-a)"
  fixtures_check
  echo
  if (( failures > 0 )); then
    echo "run-sprint2: $failures check(s) failed (fixtures-only)"
    exit 1
  fi
  echo "run-sprint2: fixtures-only self-check passed"
  exit 0
fi

mkdir -p "$log_dir" || { echo "run-sprint2.sh: cannot create log dir $log_dir" >&2; exit 2; }
stamp="$(date +%Y%m%d-%H%M%S)"
log_file="$log_dir/sprint2-$stamp.log"
exit_file="$log_dir/exit-codes-$stamp.txt"
: > "$exit_file"

body_file="$log_dir/last-body-$stamp.json"
diag_header_file="$log_dir/last-diagram-header-$stamp.txt"
alarms_before_file="$log_dir/alarms-before-$stamp.json"
alarms_after_file="$log_dir/alarms-after-$stamp.json"
: > "$body_file"
: > "$diag_header_file"
: > "$alarms_before_file"
: > "$alarms_after_file"
cleanup_tmp() {
  rm -f "$body_file" "$diag_header_file" "$alarms_before_file" "$alarms_after_file" 2>/dev/null || true
}
trap cleanup_tmp EXIT

record_exit() { # $1 label $2 rc
  printf '%s exit=%s\n' "$1" "$2" >> "$exit_file"
}

recorded_exit() { # $1 label -> 打印该组最后一次记录的状态码
  if [[ -f "$exit_file" ]]; then
    awk -v k="$1" '$1 == k {v = $2; sub(/^exit=/, "", v)} END {print v}' "$exit_file"
  fi
}

http_code() {
  curl -s -o /dev/null -w '%{http_code}' --connect-timeout 3 --max-time 10 "$@" 2>/dev/null || true
}

api_to() { # method url [token] [json] [outfile]
  local method="$1" url="$2" tok="${3:-}" data="${4:-}" out="${5:-$body_file}"
  local args=(-s --connect-timeout 3 --max-time 10 -o "$out" -w '%{http_code}' -X "$method" "$url")
  if [[ -n "$tok" ]]; then
    args+=(-H "X-Authorization: Bearer $tok" -H "Authorization: Bearer $tok")
  fi
  if [[ -n "$data" ]]; then
    args+=(-H 'Content-Type: application/json' -d "$data")
  fi
  curl "${args[@]}" 2>/dev/null || true
}
api() { api_to "$1" "$2" "${3:-}" "${4:-}" "$body_file"; }

fetch_to() { # url token outfile
  curl -s --connect-timeout 3 --max-time 10 -o "$3" -w '%{http_code}' \
    -H "X-Authorization: Bearer $2" -H "Authorization: Bearer $2" "$1" 2>/dev/null || true
}

json_escape() {
  python3 -c 'import json,sys;print(json.dumps(sys.argv[1]))' "$1"
}

jget() {
  local path="$1"
  python3 -c '
import json, sys
raw = sys.stdin.read()
try:
    d = json.loads(raw)
except Exception:
    sys.exit(0)
for part in sys.argv[1].split("."):
    if isinstance(d, dict):
        d = d.get(part)
    elif isinstance(d, list):
        try:
            d = d[int(part)]
        except Exception:
            d = None
    else:
        d = None
    if d is None:
        break
if d is None:
    print("")
elif isinstance(d, (dict, list)):
    print(json.dumps(d))
else:
    print(d)
' "$path"
}
fget() { jget "$1" < "$2"; }
bget() { jget "$1" < "$body_file"; }

approx() {
  python3 -c '
import sys
try:
    a = float(sys.argv[1]); b = float(sys.argv[2])
except Exception:
    print("no"); sys.exit(0)
diff = abs(a - b)
ok = diff <= 1e-4 or (abs(b) > 0 and diff / abs(b) <= 1e-4)
print("yes" if ok else "no")
' "$1" "$2" 2>/dev/null
}

is_uuid() {
  printf '%s' "$1" | grep -Eq '^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$'
}

jwt_payload_json() {
  local jwt="$1" payload
  payload="${jwt#*.}"
  payload="${payload%%.*}"
  python3 - "$payload" <<'PY'
import base64, json, sys
p = sys.argv[1]
p += "=" * (-len(p) % 4)
p = p.replace("-", "+").replace("_", "/")
try:
    print(json.dumps(json.loads(base64.b64decode(p).decode("utf-8", "replace"))))
except Exception:
    sys.exit(1)
PY
}

login_code=""
login_token=""
do_login() { # user pass
  local ub
  ub="{\"username\":$(json_escape "$1"),\"password\":$(json_escape "$2")}"
  login_code="$(api POST "$core_url/api/auth/login" "" "$ub")"
  login_token="$(bget token)"
}

body_snippet() {
  local raw
  raw="$(cat "$body_file" 2>/dev/null | tr '\n' ' ')"
  if (( ${#raw} > 180 )); then printf '%s...' "${raw:0:180}"; else printf '%s' "$raw"; fi
}

poll_task() { # taskId token timeoutSeconds -> TASK_STATUS
  local tid="$1" tok="$2" tmo="$3" st="" deadline
  TASK_STATUS=""
  deadline=$(( $(date +%s) + tmo ))
  while :; do
    api GET "$core_url/api/simulation/tasks/$tid" "$tok" >/dev/null
    st="$(bget status)"
    case "$st" in
      SUCCEEDED) TASK_STATUS="SUCCEEDED"; return 0 ;;
      FAILED|CANCELLED|TIMEOUT) TASK_STATUS="$st"; return 1 ;;
    esac
    if (( $(date +%s) >= deadline )); then
      TASK_STATUS="${st:-timeout}"
      return 1
    fi
    sleep 1
  done
}

pg_query_db() { # db sql
  PGPASSWORD="$pg_pass" psql -h "$pg_host" -p "$pg_port" -U "$pg_user" -d "$1" -tAc "$2" 2>/dev/null
}

# ---------------------------------------------------------------------------
# B-S2-1 4.4.1 原功能回归（调用 run.sh）
# ---------------------------------------------------------------------------
group_b_s2_1() {
  section "B-S2-1 4.4.1 原功能回归（run.sh 全量 B-1 ~ B-8）"
  local run_sh="$repo_root/tests/qa-suite/regression-sconnect/run.sh" lf rc
  if [[ ! -f "$run_sh" ]]; then
    fail "B-S2-1 run.sh missing: $run_sh"
    record_exit "B-S2-1" "1"
    return
  fi
  lf="$log_dir/b-s2-1-run-$stamp.log"
  REGA_CORE_URL="$core_url" \
  REGA_FRONTEND_URL="$frontend_url" \
  REGA_HTTP_TRANSPORT_URL="$http_transport_url" \
  REGA_TENANT_USER="$tenant_user" REGA_TENANT_PASS="$tenant_pass" \
  REGA_SYSADMIN_USER="$sysadmin_user" REGA_SYSADMIN_PASS="$sysadmin_pass" \
  REGA_CUSTOMER_USER="$customer_user" REGA_CUSTOMER_PASS="$customer_pass" \
  bash "$run_sh" > "$lf" 2>&1
  rc=$?
  record_exit "B-S2-1" "$rc"
  if [[ "$rc" == "0" ]]; then
    pass "B-S2-1 run.sh full regression exit 0 (log=$lf)"
  else
    fail "B-S2-1 run.sh full regression exit $rc (log=$lf)"
  fi
  if grep -q '\[FAIL\]' "$lf" 2>/dev/null; then
    fail "B-S2-1 run.sh log contains [FAIL] entries (log=$lf)"
  else
    pass "B-S2-1 run.sh log contains no [FAIL] (log=$lf)"
  fi
}

# ---------------------------------------------------------------------------
# B-S2-2 4.4.2 仿真基线回归（TC-REGA-037 ~ TC-REGA-047）
# ---------------------------------------------------------------------------
group_b_s2_2() {
  section "B-S2-2 4.4.2 仿真基线回归（TC-REGA-037 ~ TC-REGA-047）"
  local sim_token="" code payload model14="" task_id="" rc base="$failures"

  do_login "$sim_user" "$sim_pass"
  sim_token="$login_token"
  if [[ "$login_code" != "200" || -z "$sim_token" ]]; then
    fail "B-S2-2 TC-REGA-037 SIMULATION_ENGINEER login ($sim_user) expected 200+token, got http=${login_code:-none}"
    sim_token=""
  else
    if printf '%s' "$sim_token" | grep -Eq '^[^.]+\.[^.]+\.[^.]+$'; then
      payload="$(jwt_payload_json "$sim_token" 2>/dev/null || true)"
      if printf '%s' "$payload" | grep -q 'SIMULATION_ENGINEER'; then
        code="$(api GET "$core_url/api/auth/user" "$sim_token")"
        if [[ "$code" == "200" ]]; then
          pass "B-S2-2 TC-REGA-037 SIMULATION_ENGINEER login + JWT role + /api/auth/user 200"
        else
          fail "B-S2-2 TC-REGA-037 /api/auth/user expected 200, got http=${code:-none}"
        fi
      else
        fail "B-S2-2 TC-REGA-037 JWT payload missing SIMULATION_ENGINEER role"
        sim_token=""
      fi
    else
      fail "B-S2-2 TC-REGA-037 token is not a 3-segment JWT"
      sim_token=""
    fi
  fi

  if [[ -z "$sim_token" ]]; then
    fail "B-S2-2 TC-REGA-038..047 blocked: SIMULATION_ENGINEER token unavailable"
    record_exit "B-S2-2" "1"
    return
  fi

  # TC-REGA-038 built-in list
  code="$(api GET "$core_url/api/simulation/models/built-in" "$sim_token")"
  if [[ "$code" != "200" ]]; then
    fail "B-S2-2 TC-REGA-038 built-in list expected 200, got http=${code:-none}"
  else
    builtin_problem="$(python3 - "$body_file" <<'PY'
import json, sys
expected = {"IEEE_14": 14, "IEEE_30": 30, "IEEE_118": 118}
try:
    data = json.load(open(sys.argv[1]))
except Exception as exc:
    print("invalid-json: %s" % exc); raise SystemExit(0)
items = data if isinstance(data, list) else (data.get("items") or data.get("content") or data.get("data") or [])
found = {}
for it in items:
    if isinstance(it, dict):
        c = it.get("caseCode") or it.get("code") or it.get("id")
        if c:
            found[c] = (it.get("busCount"), it.get("format"))
problems = []
for c, b in expected.items():
    if c not in found:
        problems.append("%s missing" % c)
    else:
        if found[c][0] != b:
            problems.append("%s busCount expected %s got %s" % (c, b, found[c][0]))
        if found[c][1] not in (None, "XIIDM"):
            problems.append("%s format expected XIIDM got %s" % (c, found[c][1]))
print("; ".join(problems))
PY
)"
    if [[ -z "$builtin_problem" ]]; then
      pass "B-S2-2 TC-REGA-038 built-in list 200 with IEEE_14/30/118"
    else
      fail "B-S2-2 TC-REGA-038 built-in list invalid: $builtin_problem"
    fi
  fi

  # TC-REGA-039 instantiate IEEE_14
  code="$(api POST "$core_url/api/simulation/models/built-in/IEEE_14/instantiate" "$sim_token" "")"
  model14="$(bget id)"
  if [[ "$code" == "201" ]] && is_uuid "$model14" && [[ "$(bget sourceType)" == "BUILT_IN" ]]; then
    pass "B-S2-2 TC-REGA-039 instantiate IEEE_14 -> 201 BUILT_IN modelId=$model14"
  else
    fail "B-S2-2 TC-REGA-039 instantiate IEEE_14 expected 201 BUILT_IN UUID, got http=${code:-none} body=$(body_snippet)"
    model14=""
  fi

  # TC-REGA-040 AC load flow
  task_id=""
  if [[ -z "$model14" ]]; then
    fail "B-S2-2 TC-REGA-040 blocked: IEEE_14 modelId unavailable"
  else
    code="$(api POST "$core_url/api/simulation/tasks" "$sim_token" \
      "{\"name\":\"s2-ac-$(date +%Y%m%d%H%M%S)\",\"taskType\":\"LOAD_FLOW\",\"modelId\":\"$model14\",\"parameters\":{\"mode\":\"AC\"}}")"
    task_id="$(bget id)"
    if [[ "$code" != "202" || -z "$task_id" ]]; then
      fail "B-S2-2 TC-REGA-040 POST tasks expected 202+id, got http=${code:-none}"
      task_id=""
    elif ! poll_task "$task_id" "$sim_token" 60; then
      fail "B-S2-2 TC-REGA-040 AC task did not reach SUCCEEDED (last=${TASK_STATUS:-none})"
      task_id=""
    else
      code="$(api GET "$core_url/api/simulation/tasks/$task_id/result" "$sim_token")"
      if [[ "$code" != "200" ]]; then
        fail "B-S2-2 TC-REGA-040 result expected 200, got http=${code:-none}"
      else
        ac_metrics="$(python3 - "$body_file" <<'PY'
import json, sys
try:
    d = json.load(open(sys.argv[1]))
except Exception:
    print("ERR"); raise SystemExit(0)
lf = d.get("loadFlow") or {}
s = lf.get("summary") or {}
print("%s\t%s\t%s" % (s.get("totalLossMw"), s.get("busCount"), s.get("branchCount")))
PY
)"
        loss="$(printf '%s' "$ac_metrics" | cut -f1)"
        bc="$(printf '%s' "$ac_metrics" | cut -f2)"
        brc="$(printf '%s' "$ac_metrics" | cut -f3)"
        if [[ -n "$loss" && "$(approx "$loss" 13.393272)" == "yes" && "$bc" == "14" && "$brc" == "20" ]]; then
          pass "B-S2-2 TC-REGA-040 AC result totalLossMw=$loss busCount=14 branchCount=20"
        else
          fail "B-S2-2 TC-REGA-040 AC result mismatch (loss=${loss:-none} bus=${bc:-none} branch=${brc:-none})"
        fi
      fi
    fi
  fi

  # TC-REGA-041 DC load flow
  if [[ -z "$model14" ]]; then
    fail "B-S2-2 TC-REGA-041 blocked: IEEE_14 modelId unavailable"
  else
    code="$(api POST "$core_url/api/simulation/tasks" "$sim_token" \
      "{\"name\":\"s2-dc-$(date +%Y%m%d%H%M%S)\",\"taskType\":\"LOAD_FLOW\",\"modelId\":\"$model14\",\"parameters\":{\"mode\":\"DC\"}}")"
    dc_id="$(bget id)"
    if [[ "$code" != "202" || -z "$dc_id" ]]; then
      fail "B-S2-2 TC-REGA-041 POST DC task expected 202+id, got http=${code:-none}"
    elif ! poll_task "$dc_id" "$sim_token" 60; then
      fail "B-S2-2 TC-REGA-041 DC task did not reach SUCCEEDED (last=${TASK_STATUS:-none})"
    else
      code="$(api GET "$core_url/api/simulation/tasks/$dc_id/result" "$sim_token")"
      if [[ "$code" != "200" ]]; then
        fail "B-S2-2 TC-REGA-041 DC result expected 200, got http=${code:-none}"
      else
        dc_problem="$(python3 - "$body_file" <<'PY'
import json, sys
try:
    d = json.load(open(sys.argv[1]))
except Exception as exc:
    print("invalid-json: %s" % exc); raise SystemExit(0)
lf = d.get("loadFlow") or {}
s = lf.get("summary") or {}
p = []
if lf.get("mode") != "DC":
    p.append("mode=%r" % lf.get("mode"))
if lf.get("converged") is not True:
    p.append("converged=%r" % lf.get("converged"))
if s.get("busCount") != 14:
    p.append("busCount=%r" % s.get("busCount"))
print("; ".join(p))
PY
)"
        if [[ -z "$dc_problem" ]]; then
          pass "B-S2-2 TC-REGA-041 DC result mode=DC converged=true busCount=14"
        else
          fail "B-S2-2 TC-REGA-041 DC result invalid: $dc_problem"
        fi
      fi
    fi
  fi

  # TC-REGA-042 tasks pagination
  code="$(api GET "$core_url/api/simulation/tasks?page=0&size=5" "$sim_token")"
  if [[ "$code" != "200" ]]; then
    fail "B-S2-2 TC-REGA-042 GET tasks expected 200, got http=${code:-none}"
  else
    page_problem="$(python3 - "$body_file" <<'PY'
import json, sys
try:
    d = json.load(open(sys.argv[1]))
except Exception as exc:
    print("invalid-json: %s" % exc); raise SystemExit(0)
items = d.get("items") if isinstance(d, dict) else None
if items is None and isinstance(d, dict):
    items = d.get("data")
total = d.get("total", d.get("totalElements")) if isinstance(d, dict) else None
p = []
if not isinstance(items, list):
    p.append("items/data array missing")
if not isinstance(total, int):
    p.append("total/totalElements integer missing")
print("; ".join(p))
PY
)"
    if [[ -z "$page_problem" ]]; then
      pass "B-S2-2 TC-REGA-042 tasks page structure items+total ok"
    else
      fail "B-S2-2 TC-REGA-042 tasks page invalid: $page_problem"
    fi
  fi

  # TC-REGA-043 websocket handshake
  code="$(curl -s -o /dev/null -w '%{http_code}' --connect-timeout 3 --max-time 5 --http1.1 \
    -H 'Connection: Upgrade' -H 'Upgrade: websocket' \
    -H 'Sec-WebSocket-Version: 13' -H 'Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==' \
    "$core_url/api/ws" 2>/dev/null || true)"
  if [[ "$code" == "101" ]]; then
    pass "B-S2-2 TC-REGA-043 /api/ws websocket handshake 101"
  else
    fail "B-S2-2 TC-REGA-043 /api/ws handshake expected 101, got ${code:-none}"
  fi

  # TC-REGA-044 CUSTOMER_USER 403 SIM-403-001
  do_login "$customer_user" "$customer_pass"
  local customer_token="$login_token"
  if [[ "$login_code" != "200" || -z "$customer_token" ]]; then
    fail "B-S2-2 TC-REGA-044 CUSTOMER_USER login failed (http=${login_code:-none})"
  else
    local ep
    for ep in "/api/simulation/models/built-in" "/api/simulation/tasks"; do
      code="$(api GET "$core_url$ep" "$customer_token")"
      err_code="$(bget simulationErrorCode)"
      if [[ "$code" == "403" && "$err_code" == "SIM-403-001" ]]; then
        pass "B-S2-2 TC-REGA-044 CUSTOMER_USER $ep -> 403 SIM-403-001"
      else
        fail "B-S2-2 TC-REGA-044 CUSTOMER_USER $ep expected 403 SIM-403-001, got http=${code:-none} code=${err_code:-none}"
      fi
    done
  fi

  # TC-REGA-045 tenant-b cross-tenant 403 SIM-403-002
  if [[ -z "$task_id" ]]; then
    fail "B-S2-2 TC-REGA-045 blocked: owned taskId unavailable"
  else
    do_login "$tenant_b_user" "$tenant_b_pass"
    local tenant_b_token="$login_token"
    if [[ "$login_code" != "200" || -z "$tenant_b_token" ]]; then
      fail "B-S2-2 TC-REGA-045 tenant-b login ($tenant_b_user) expected 200+token, got http=${login_code:-none}"
    else
      code="$(api GET "$core_url/api/simulation/tasks/$task_id" "$tenant_b_token")"
      err_code="$(bget simulationErrorCode)"
      if [[ "$code" == "403" && "$err_code" == "SIM-403-002" ]]; then
        pass "B-S2-2 TC-REGA-045 tenant-b cross-tenant task -> 403 SIM-403-002"
      else
        fail "B-S2-2 TC-REGA-045 tenant-b expected 403 SIM-403-002, got http=${code:-none} code=${err_code:-none}"
      fi
      code="$(api GET "$core_url/api/simulation/tasks/$task_id" "$sim_token")"
      if [[ "$code" == "200" ]]; then
        pass "B-S2-2 TC-REGA-045 own-tenant task access still 200"
      else
        fail "B-S2-2 TC-REGA-045 own-tenant task access expected 200, got http=${code:-none}"
      fi
    fi
  fi

  # TC-REGA-046 tampered JWT / no token 401 SIM-401-001
  code="$(api GET "$core_url/api/simulation/tasks" "${sim_token}tampered")"
  err_code="$(bget simulationErrorCode)"
  if [[ "$code" == "401" && "$err_code" == "SIM-401-001" ]]; then
    pass "B-S2-2 TC-REGA-046 tampered JWT -> 401 SIM-401-001"
  else
    fail "B-S2-2 TC-REGA-046 tampered JWT expected 401 SIM-401-001, got http=${code:-none} code=${err_code:-none}"
  fi
  code="$(api GET "$core_url/api/simulation/tasks" "")"
  err_code="$(bget simulationErrorCode)"
  if [[ "$code" == "401" && "$err_code" == "SIM-401-001" ]]; then
    pass "B-S2-2 TC-REGA-046 no Authorization -> 401 SIM-401-001"
  else
    fail "B-S2-2 TC-REGA-046 no Authorization expected 401 SIM-401-001, got http=${code:-none} code=${err_code:-none}"
  fi

  # TC-REGA-047 four roles on built-in
  local role_spec want u p t
  for role_spec in "SIMULATION_ENGINEER:$sim_user:$sim_pass" "TENANT_ADMIN:$tenant_user:$tenant_pass" "SYS_ADMIN:$sysadmin_user:$sysadmin_pass" "CUSTOMER_USER:$customer_user:$customer_pass"; do
    want="${role_spec%%:*}"; rest="${role_spec#*:}"
    u="${rest%%:*}"; p="${rest#*:}"
    do_login "$u" "$p"
    t="$login_token"
    if [[ -z "$t" ]]; then
      fail "B-S2-2 TC-REGA-047 role $want login failed (http=${login_code:-none})"
      continue
    fi
    code="$(api GET "$core_url/api/simulation/models/built-in" "$t")"
    err_code="$(bget simulationErrorCode)"
    if [[ "$want" == "CUSTOMER_USER" ]]; then
      if [[ "$code" == "403" && "$err_code" == "SIM-403-001" ]]; then
        pass "B-S2-2 TC-REGA-047 CUSTOMER_USER built-in -> 403 SIM-403-001"
      else
        fail "B-S2-2 TC-REGA-047 CUSTOMER_USER built-in expected 403 SIM-403-001, got http=${code:-none} code=${err_code:-none}"
      fi
    else
      if [[ "$code" == "200" ]]; then
        pass "B-S2-2 TC-REGA-047 $want built-in -> 200"
      else
        fail "B-S2-2 TC-REGA-047 $want built-in expected 200, got http=${code:-none} code=${err_code:-none}"
      fi
    fi
  done

  if (( failures == base )); then
    record_exit "B-S2-2" "0"
    printf 'B-S2-2 simulation baseline passed (failures=0)\n' > "$log_dir/b-s2-2-$stamp.log"
  else
    record_exit "B-S2-2" "1"
    printf '[FAIL] B-S2-2 simulation baseline had %d failed check(s)\n' "$(( failures - base ))" > "$log_dir/b-s2-2-$stamp.log"
  fi
}

# ---------------------------------------------------------------------------
# B-S2-3 累积汇总
# ---------------------------------------------------------------------------
group_b_s2_3() {
  section "B-S2-3 累积汇总（退出码 / 日志 / connectivity 基线）"
  local tag rc lf_list
  for tag in B-S2-1 B-S2-2; do
    rc="$(recorded_exit "$tag")"
    if [[ "$rc" == "0" ]]; then
      pass "B-S2-3 exit code record for $tag is 0"
    else
      fail "B-S2-3 exit code record for $tag missing or non-zero (got '${rc:-missing}')"
    fi
    case "$tag" in
      B-S2-1) lf_list="$log_dir/b-s2-1-run-$stamp.log" ;;
      B-S2-2) lf_list="$log_dir/b-s2-2-$stamp.log" ;;
    esac
    if [[ -f "$lf_list" && -s "$lf_list" ]]; then
      if grep -q '\[FAIL\]' "$lf_list" 2>/dev/null; then
        fail "B-S2-3 $tag log contains [FAIL] entries ($lf_list)"
      else
        pass "B-S2-3 $tag log present, non-empty, no [FAIL] ($lf_list)"
      fi
    else
      fail "B-S2-3 $tag log missing or empty ($lf_list)"
    fi
  done

  local conn_dir="$repo_root/deliverable/connectivity"
  local baseline="${REGA_CONNECTIVITY_BASELINE:-$log_dir/connectivity-baseline.sha256}"
  if [[ ! -d "$conn_dir" ]]; then
    fail "B-S2-3 deliverable/connectivity not present at $conn_dir"
  else
    local digest want
    digest="$(cd "$repo_root" && find deliverable/connectivity -type f -print0 | sort -z | xargs -0 sha256sum 2>/dev/null | sha256sum | awk '{print $1}')"
    if [[ -f "$baseline" ]]; then
      want="$(awk '{print $1}' "$baseline")"
      if [[ -n "$digest" && "$digest" == "$want" ]]; then
        pass "B-S2-3 connectivity baseline matches (sha256=$digest)"
      else
        fail "B-S2-3 connectivity baseline mismatch (expected=$want actual=$digest)"
      fi
    else
      fail "B-S2-3 connectivity baseline file missing: $baseline (run B-S2-1 / run.sh B-3 first)"
    fi
  fi

  local fail_count
  fail_count="$(grep -r --exclude-dir=node_modules --exclude-dir=.pnpm-store --exclude-dir=dist --exclude-dir=target --exclude-dir=.git -c '\[FAIL\]' "$log_dir" 2>/dev/null | awk -F: '{s += $2} END {print s + 0}')"
  if [[ "$fail_count" == "0" ]]; then
    pass "B-S2-3 rega-s2-logs [FAIL] count = 0"
  else
    fail "B-S2-3 rega-s2-logs contains $fail_count [FAIL] line(s)"
  fi
}

# ---------------------------------------------------------------------------
# B-S2-4 EC1 冒烟（默认连续 3 次）
# ---------------------------------------------------------------------------
group_b_s2_4() {
  section "B-S2-4 EC1 冒烟（ec1/smoke.sh，连续 ${smoke_runs} 次）"
  if [[ ! -f "$smoke_sh" ]]; then
    fail "B-S2-4 ec1/smoke.sh missing: $smoke_sh"
    record_exit "B-S2-4" "1"
    return
  fi
  if ! [[ "$smoke_runs" =~ ^[0-9]+$ ]] || (( smoke_runs < 1 )); then
    fail "B-S2-4 invalid REGA_S2_SMOKE_RUNS='$smoke_runs'"
    record_exit "B-S2-4" "1"
    return
  fi
  local i lf t0 t1 dur rc base="$failures"
  for (( i = 1; i <= smoke_runs; i++ )); do
    lf="$log_dir/ec1-smoke-run${i}-$stamp.log"
    t0="$(date +%s)"
    EC1_CORE_URL="$core_url" EC1_FRONTEND_URL="$frontend_url" \
    EC1_HTTP_TRANSPORT_URL="$http_transport_url" EC1_EDGE_URL="$edge_url" \
    bash "$smoke_sh" > "$lf" 2>&1
    rc=$?
    t1="$(date +%s)"
    dur=$(( t1 - t0 ))
    if [[ "$rc" == "0" ]]; then
      pass "B-S2-4 smoke run #$i exit 0 (log=$lf)"
    else
      fail "B-S2-4 smoke run #$i exit $rc (log=$lf)"
    fi
    if (( dur <= 180 )); then
      pass "B-S2-4 smoke run #$i wall-clock ${dur}s <= 180s"
    else
      fail "B-S2-4 smoke run #$i wall-clock ${dur}s exceeds 180s"
    fi
  done
  record_exit "B-S2-4" "$(( failures > base ? 1 : 0 ))"
}

# ---------------------------------------------------------------------------
# B-S2-5 sconnect-edge-1 容器 / 健康 / 独立库
# ---------------------------------------------------------------------------
group_b_s2_5() {
  section "B-S2-5 sconnect-edge-1 容器与独立库复核（TC-REGA-052 ~ TC-REGA-053）"
  local code state tables queue sf base="$failures"

  # TC-REGA-052 容器状态
  if have docker && docker info >/dev/null 2>&1; then
    state="$(docker inspect --format '{{.State.Status}}|{{if .State.Health}}{{.State.Health.Status}}{{else}}none{{end}}' "$edge_container" 2>/dev/null || true)"
    if [[ "$state" == "running|healthy" || "$state" == "running|none" ]]; then
      pass "B-S2-5 TC-REGA-052 container $edge_container state=$state"
    else
      fail "B-S2-5 TC-REGA-052 container $edge_container expected running/healthy, got '${state:-missing}'"
    fi
  else
    fail "B-S2-5 TC-REGA-052 docker unavailable: container $edge_container not inspectable"
  fi

  # TC-EC1-023 边缘健康端点
  code="$(api GET "$edge_url/actuator/health" "")"
  if [[ "$code" == "200" && "$(bget status)" == "UP" ]]; then
    pass "B-S2-5 edge health 200 UP ($edge_url/actuator/health)"
  else
    fail "B-S2-5 edge health expected 200 UP, got http=${code:-none} status=$(bget status)"
  fi

  # TC-REGA-053 边缘独立库初始化
  if ! have psql; then
    fail "B-S2-5 TC-REGA-053 psql not installed; cannot verify edge DB $edge_db"
  else
    tables="$(pg_query_db "$edge_db" "SELECT count(*) FROM information_schema.tables WHERE table_schema='public' AND table_type='BASE TABLE';")"
    queue="$(pg_query_db "$edge_db" "SELECT to_regclass('public.queue');")"
    if [[ "$tables" =~ ^[0-9]+$ ]] && (( tables >= 1 )) && [[ -n "$queue" ]]; then
      pass "B-S2-5 TC-REGA-053 edge DB $edge_db tables=$tables, public.queue=$queue"
    else
      fail "B-S2-5 TC-REGA-053 edge DB $edge_db invalid (tables=${tables:-query-failed} public.queue=${queue:-missing})"
    fi
  fi

  # smoke.sh 含边缘健康断言
  if [[ -f "$smoke_sh" ]] && grep -q 'EC1_EDGE_URL' "$smoke_sh"; then
    pass "B-S2-5 ec1/smoke.sh contains edge health assertion"
  else
    fail "B-S2-5 ec1/smoke.sh missing edge health assertion"
  fi
  record_exit "B-S2-5" "$(( failures > base ? 1 : 0 ))"
}

# ---------------------------------------------------------------------------
# B-S2-6 SC_SIM_ALERT_STUB=false 原设备告警链路隔离
# ---------------------------------------------------------------------------
group_b_s2_6() {
  section "B-S2-6 原设备告警链路隔离（SC_SIM_ALERT_STUB=false）"
  local token code plan_scenarios i base="$failures"

  # 部署环境核对：SC_SIM_ALERT_STUB=false
  if have docker && docker info >/dev/null 2>&1; then
    local sim_cid stub
    sim_cid="$(docker ps --format '{{.Names}}\t{{.Label "com.docker.compose.service"}}' 2>/dev/null \
      | awk -F'\t' '$2 == "simulation-service" {print $1; exit}')"
    if [[ -z "$sim_cid" ]]; then
      sim_cid="$(docker ps --format '{{.Names}}' 2>/dev/null | grep -i 'simulation' | head -n1 || true)"
    fi
    if [[ -z "$sim_cid" ]]; then
      fail "B-S2-6 SC_SIM_ALERT_STUB=false check: simulation-service container not found"
    else
      stub="$(docker inspect --format '{{range .Config.Env}}{{println .}}{{end}}' "$sim_cid" 2>/dev/null | awk -F= '$1 == "SC_SIM_ALERT_STUB" {print $2; exit}')"
      if [[ "$stub" == "false" ]]; then
        pass "B-S2-6 simulation-service SC_SIM_ALERT_STUB=false ($sim_cid)"
      else
        fail "B-S2-6 simulation-service SC_SIM_ALERT_STUB expected false, got '${stub:-unset}' ($sim_cid)"
      fi
    fi
  else
    note "B-S2-6 docker unavailable: SC_SIM_ALERT_STUB deployment env not observable here"
  fi

  do_login "$tenant_user" "$tenant_pass"
  token="$login_token"
  if [[ -z "$token" ]]; then
    fail "B-S2-6 TC-REGA-054 blocked: tenant login failed (http=${login_code:-none})"
    record_exit "B-S2-6" "1"
    return
  fi

  # TC-REGA-054 原告警与规则链端点
  local ep
  for ep in "/api/ruleChains?pageSize=5&page=0" "/api/alarms?pageSize=5&page=0" "/api/calculatedFields?pageSize=5&page=0"; do
    code="$(api GET "$core_url$ep" "$token")"
    if [[ "$code" == "200" ]] && grep -q '"data"' "$body_file" 2>/dev/null; then
      pass "B-S2-6 TC-REGA-054 GET $ep -> 200 with data"
    else
      fail "B-S2-6 TC-REGA-054 GET $ep expected 200 with data, got http=${code:-none}"
    fi
  done

  # TC-REGA-056 只读复用 scenarios.py alarm
  plan_scenarios="$repo_root/script/deploy/scenarios.py"
  if [[ ! -f "$plan_scenarios" ]]; then
    fail "B-S2-6 TC-REGA-056 script/deploy/scenarios.py missing"
  else
    local scen_log="$log_dir/scenarios-alarm-$stamp.log" rc
    CORE_URL="$core_url" HTTP_TRANSPORT_URL="$http_transport_url" \
      python3 "$plan_scenarios" alarm > "$scen_log" 2>&1
    rc=$?
    if [[ "$rc" == "0" ]] && grep -q 'all checks passed' "$scen_log" 2>/dev/null; then
      pass "B-S2-6 TC-REGA-056 scenarios.py alarm exit 0, all checks passed (log=$scen_log)"
    else
      fail "B-S2-6 TC-REGA-056 scenarios.py alarm failed (rc=$rc, log=$scen_log)"
    fi
  fi

  # TC-REGA-055 / TC-REGA-057 / TC-EC1-044/045 仿真告警 1:1 且不串扰原设备告警
  local sim_token="" model14="" ol_id="" vl="" stats new_cnt removed_cnt trace_problem
  do_login "$sim_user" "$sim_pass"
  sim_token="$login_token"
  if [[ -z "$sim_token" ]]; then
    fail "B-S2-6 TC-REGA-055 blocked: SIMULATION_ENGINEER login failed (http=${login_code:-none})"
    record_exit "B-S2-6" "$(( failures > base ? 1 : 0 ))"
    return
  fi
  code="$(api POST "$core_url/api/simulation/models/built-in/IEEE_14/instantiate" "$sim_token" "")"
  model14="$(bget id)"
  if [[ "$code" != "201" || -z "$model14" ]]; then
    fail "B-S2-6 TC-REGA-055 blocked: instantiate IEEE_14 failed (http=${code:-none})"
    record_exit "B-S2-6" "$(( failures > base ? 1 : 0 ))"
    return
  fi
  code="$(fetch_to "$core_url/api/alarms?pageSize=1000&page=0" "$token" "$alarms_before_file")"
  if [[ "$code" != "200" ]]; then
    fail "B-S2-6 TC-REGA-055 pre-task alarms query expected 200, got http=${code:-none}"
  else
    code="$(api POST "$core_url/api/simulation/tasks" "$sim_token" \
      "{\"name\":\"s2-overload-$(date +%Y%m%d%H%M%S)\",\"taskType\":\"LOAD_FLOW\",\"modelId\":\"$model14\",\"parameters\":{\"mode\":\"AC\",\"branchLoadingLimitPercent\":50.0}}")"
    ol_id="$(bget id)"
    if [[ "$code" != "202" || -z "$ol_id" ]]; then
      fail "B-S2-6 TC-REGA-055 overload task submit expected 202+id, got http=${code:-none}"
    elif ! poll_task "$ol_id" "$sim_token" 60; then
      fail "B-S2-6 TC-REGA-055 overload task did not reach SUCCEEDED (last=${TASK_STATUS:-none})"
    else
      code="$(api GET "$core_url/api/simulation/tasks/$ol_id/result" "$sim_token")"
      if [[ "$code" != "200" ]]; then
        fail "B-S2-6 TC-REGA-055 overload result expected 200, got http=${code:-none}"
      else
        vl="$(python3 - "$body_file" <<'PY'
import json, sys
try:
    d = json.load(open(sys.argv[1]))
except Exception:
    print(""); raise SystemExit(0)
v = d.get("violations")
if v is None:
    v = (d.get("loadFlow") or {}).get("violations")
print(len(v) if isinstance(v, list) else "")
PY
)"
        if [[ "$vl" =~ ^[0-9]+$ ]] && (( vl > 0 )); then
          pass "B-S2-6 TC-REGA-055 result violations length=$vl (> 0)"
          code="$(fetch_to "$core_url/api/alarms?pageSize=1000&page=0" "$token" "$alarms_after_file")"
          if [[ "$code" != "200" ]]; then
            fail "B-S2-6 TC-REGA-055 post-task alarms query expected 200, got http=${code:-none}"
          else
            stats="$(python3 - "$alarms_before_file" "$alarms_after_file" <<'PY'
import json, sys
def load(p):
    try:
        d = json.load(open(p))
    except Exception:
        return None
    if isinstance(d, list):
        return d
    for k in ("data", "items", "content", "alarms"):
        if isinstance(d.get(k), list):
            return d[k]
    return []
def id_of(a):
    if not isinstance(a, dict):
        return str(a)
    i = a.get("id")
    if isinstance(i, dict):
        return str(i.get("id") or i)
    if i is not None:
        return str(i)
    return json.dumps(a, sort_keys=True)
b = load(sys.argv[1]); af = load(sys.argv[2])
if b is None or af is None:
    print("ERR"); raise SystemExit(0)
bs = {id_of(x) for x in b}; as_ = {id_of(x) for x in af}
print("%d\t%d\t%d" % (len(as_ - bs), len(bs - as_), len(af)))
PY
)"
            new_cnt="$(printf '%s' "$stats" | cut -f1)"
            removed_cnt="$(printf '%s' "$stats" | cut -f2)"
            if [[ "$new_cnt" == "$vl" ]]; then
              pass "B-S2-6 TC-REGA-055 new alarms=$new_cnt equals violations length=$vl"
            else
              fail "B-S2-6 TC-REGA-055 new alarms expected $vl, got '${new_cnt:-none}' (stats=$stats)"
            fi
            if [[ "$removed_cnt" == "0" ]]; then
              pass "B-S2-6 TC-REGA-055 original device alarms unchanged (removed=0)"
            else
              fail "B-S2-6 TC-REGA-055 original alarms modified/removed (removed=${removed_cnt:-none})"
            fi
            trace_problem="$(python3 - "$alarms_before_file" "$alarms_after_file" "$ol_id" <<'PY'
import json, sys
def load(p):
    try:
        d = json.load(open(p))
    except Exception:
        return []
    if isinstance(d, list):
        return d
    for k in ("data", "items", "content", "alarms"):
        if isinstance(d.get(k), list):
            return d[k]
    return []
def id_of(a):
    if not isinstance(a, dict):
        return str(a)
    i = a.get("id")
    if isinstance(i, dict):
        return str(i.get("id") or i)
    if i is not None:
        return str(i)
    return json.dumps(a, sort_keys=True)
b = {id_of(x) for x in load(sys.argv[1])}
task_id = sys.argv[3]
new = [a for a in load(sys.argv[2]) if id_of(a) not in b]
bad = []
for a in new:
    if not isinstance(a, dict):
        bad.append("non-object alarm"); continue
    raw = json.dumps(a)
    msg = a.get("message") or ""
    if not str(msg).strip():
        bad.append("empty-message")
    has_task = task_id in raw
    has_viol = ("violationId" in a) or ("violation_id" in a) or ("violationId" in raw)
    if not (has_task and has_viol):
        bad.append("missing-taskId-or-violationId")
print(",".join(sorted(set(bad))))
PY
)"
            if [[ -z "$trace_problem" ]]; then
              pass "B-S2-6 TC-REGA-057 new alarms traceable to taskId=$ol_id and violationId with non-empty message"
            else
              fail "B-S2-6 TC-REGA-057 new alarm traceability invalid: $trace_problem"
            fi
          fi
        else
          fail "B-S2-6 TC-REGA-055 result violations expected > 0, got '${vl:-none}'"
        fi
      fi
    fi
  fi

  # 日志中不得出现 Mock 告警落点
  local mock_hits=0
  local sim_logs
  sim_logs="$(grep -r --exclude-dir=node_modules --exclude-dir=.pnpm-store --exclude-dir=dist --exclude-dir=target --exclude-dir=.git -l -i 'mock.*alert\|alert.*stub' "$log_dir" 2>/dev/null || true)"
  if [[ -z "$sim_logs" ]]; then
    pass "B-S2-6 no mock alert stub markers in logs"
  else
    fail "B-S2-6 mock alert stub markers found in logs: $(printf '%s' "$sim_logs" | tr '\n' ' ')"
  fi
  record_exit "B-S2-6" "$(( failures > base ? 1 : 0 ))"
}

main() {
  echo "== SConnect 4.4.3 Sprint 2 regression (tester-reg-a) group=$group"
  echo "   core=$core_url frontend=$frontend_url http-transport=$http_transport_url edge=$edge_url"
  echo "   log=$log_file exit-codes=$exit_file"

  case "$group" in
    B-S2-1) group_b_s2_1 ;;
    B-S2-2) group_b_s2_2 ;;
    B-S2-3) group_b_s2_3 ;;
    B-S2-4) group_b_s2_4 ;;
    B-S2-5) group_b_s2_5 ;;
    B-S2-6) group_b_s2_6 ;;
    all)
      group_b_s2_1
      group_b_s2_2
      group_b_s2_3
      group_b_s2_4
      group_b_s2_5
      group_b_s2_6
      ;;
  esac

  echo
  if (( failures > 0 )); then
    echo "rega-sprint2: $failures check(s) failed (group=$group)"
    return 1
  fi
  echo "rega-sprint2: all checks passed (group=$group)"
  return 0
}

main 2>&1 | tee "$log_file"
rc="${PIPESTATUS[0]}"
exit "$rc"
