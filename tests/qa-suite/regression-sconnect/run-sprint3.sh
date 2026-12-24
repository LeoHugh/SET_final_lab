#!/usr/bin/env bash
# Sprint 3（4.4.4）Stage 3 累积回归、HA/降级演练与 EC1 终验（轨道 B：tester-reg-a）
#
#   tests/qa-suite/regression-sconnect/run-sprint3.sh                    # 全量 B-S3-1 ~ B-S3-12
#   tests/qa-suite/regression-sconnect/run-sprint3.sh --group B-S3-5    # 只运行指定组
#   tests/qa-suite/regression-sconnect/run-sprint3.sh --list            # 列出组与 TC 编号
#   tests/qa-suite/regression-sconnect/run-sprint3.sh --fixtures-only   # python3 离线严格自检
#   tests/qa-suite/regression-sconnect/run-sprint3.sh --help
#
# --fixtures-only（全部通过 exit 0，任一失败 exit 1；不触碰任何服务）：
#   - test-cases-sprint3.md 存在；第 1 节每条 TC 行严格 7 列；
#   - TC-REGA-058..121（64 条）与 TC-EC1-049..064（16 条）连续、无重号、无缺号；
#   - 第 2 节覆盖矩阵全部 Covered（无 Gap / Blocked），引用 TC 均存在于第 1 节，
#     且第 1 节每条 TC 至少被矩阵回链一次；
#   - ec1/smoke.sh 与本脚本纯 LF、bash -n 通过、无大写 -R 递归 grep 标志。
#
# 组（未就绪或 4.4.3 基线一律真实 [FAIL] 并 exit 1）：
#   B-S3-1  4.4.1/4.4.2/4.4.3 累积回归（run.sh B-1 ~ B-8）+ 4.4.4 版本/镜像    TC-REGA-058 ~ 064
#   B-S3-2  4.4.2 仿真基线：登录/内置算例/AC+DC 潮流/分页/WS/越权/401/跨租户   TC-REGA-065 ~ 073
#   B-S3-3  4.4.3 增量：上传/XXE/参数校验/N-1/SVG/告警/取消/越限/无误报         TC-REGA-074 ~ 095
#   B-S3-4  累积全量证据：run.sh 与 run-sprint2.sh 均 exit 0 且日志无 [FAIL]      TC-REGA-096
#   B-S3-5  双副本 HA：编排契约 + 消费组 + 强杀 simulation-service-1 ×3 MTTR     TC-REGA-097 ~ 102
#   B-S3-6  恢复与自动入组：成员数回到 2、10 个任务全终态、无重复                TC-REGA-103 ~ 104
#   B-S3-7  降级：双副本全停 503+SIM-503-001 <=2s，connectivity/告警零回归        TC-REGA-105 ~ 108
#   B-S3-8  角色治理：授予<=5s 生效、撤销后旧 JWT 403+SIM-403-001、审计>=2        TC-REGA-109 ~ 111
#   B-S3-9  挂账项 2：xinfra.sh seed ×2 幂等、sconnect_edge=95 表、public.queue   TC-REGA-112 ~ 113
#   B-S3-10 原链路隔离：设备告警零变化 + scenarios.py alarm 只读复用              TC-REGA-114
#   B-S3-11 EC1 冒烟：ec1/smoke.sh 连续 3 次 exit 0、<=180s、覆盖 E-1 ~ E-14      TC-REGA-115 ~ 116
#   B-S3-12 终验：EC1 3×、HA MTTR、降级零回归、95 表、内存零 OOM、交付核对        TC-REGA-117 ~ 121
#
# 退出码：全部通过 0；任一 [FAIL] 1（阻断流水线）；参数错误 2。
# 日志：默认 ${TMPDIR:-/tmp}/rega-s3-logs/sprint3-<timestamp>.log（不在仓库留临时文件）。
#
# 环境变量（可覆盖，带默认值）：
#   REGA_CORE_URL / REGA_FRONTEND_URL / REGA_HTTP_TRANSPORT_URL / REGA_EDGE_URL
#   REGA_SYSADMIN_USER / REGA_SYSADMIN_PASS     默认 admin@sconnect.org / sysadmin
#   REGA_TENANT_USER / REGA_TENANT_PASS         默认 tenant@sconnect.org / tenant
#   REGA_SIM_USER / REGA_SIM_PASSWORD           默认 sim@sconnect.org / simulation
#   REGA_CUSTOMER_USER / REGA_CUSTOMER_PASS     默认 customer@sconnect.org / customer
#   REGA_TENANT_B_USER / REGA_TENANT_B_PASSWORD 默认 tenant-b-sim@sconnect.org / tenant-b
#   REGA_S3_OPS_URL      Ops 聚合覆盖           默认 {core}/api/admin/simulation/ops
#   REGA_S3_GOV_URL / REGA_S3_GOV_GRANT_URL / REGA_S3_GOV_REVOKE_URL
#   REGA_S3_GOV_GRANT_METHOD / REGA_S3_GOV_REVOKE_METHOD
#   REGA_S3_GOV_TARGET_USER / REGA_S3_GOV_TARGET_PASS / REGA_S3_GOV_TARGET_USER_ID
#   REGA_S3_GOV_FOREIGN_USER_ID  跨租户目标用户（TC-REGA-111 必需）
#   REGA_S3_SMOKE_RUNS 默认 3   REGA_S3_HA_ROUNDS 默认 3   REGA_S3_HA_INTERVAL 默认 60
#   REGA_S3_DEGRADE_SECONDS 默认 300（降级保持时长）
#   REGA_S3_EDGE_DB 默认 sconnect_edge   REGA_S3_EDGE_TABLES 默认 95
#   REGA_S3_CLEAN_VOLUME=1 才执行 TC-REGA-113 干净卷 reset（默认如实 [FAIL]）
#   REGA_S3_LOG_DIR 默认 ${TMPDIR:-/tmp}/rega-s3-logs
#   REGA_PG_HOST/PORT/USER/PASS 与 REGA_PG_CONTAINER（无 psql 时回退 docker exec）
set -uo pipefail

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../.." && pwd)"

core_url="${REGA_CORE_URL:-http://localhost:28280}"
frontend_url="${REGA_FRONTEND_URL:-http://localhost:28200}"
http_transport_url="${REGA_HTTP_TRANSPORT_URL:-http://localhost:28281}"
edge_url="${REGA_EDGE_URL:-http://localhost:28290}"
sysadmin_user="${REGA_SYSADMIN_USER:-admin@sconnect.org}"
sysadmin_pass="${REGA_SYSADMIN_PASS:-sysadmin}"
tenant_user="${REGA_TENANT_USER:-tenant@sconnect.org}"
tenant_pass="${REGA_TENANT_PASS:-tenant}"
sim_user="${REGA_SIM_USER:-sim@sconnect.org}"
sim_pass="${REGA_SIM_PASSWORD:-simulation}"
customer_user="${REGA_CUSTOMER_USER:-customer@sconnect.org}"
customer_pass="${REGA_CUSTOMER_PASS:-customer}"
tenant_b_user="${REGA_TENANT_B_USER:-tenant-b-sim@sconnect.org}"
tenant_b_pass="${REGA_TENANT_B_PASSWORD:-tenant-b}"
ops_url="${REGA_S3_OPS_URL:-$core_url/api/admin/simulation/ops}"
gov_base="${REGA_S3_GOV_URL:-$core_url}"
gov_grant_url="${REGA_S3_GOV_GRANT_URL:-$gov_base/api/admin/users/\{userId\}/roles/SIMULATION_ENGINEER}"
gov_revoke_url="${REGA_S3_GOV_REVOKE_URL:-$gov_base/api/admin/users/\{userId\}/roles/SIMULATION_ENGINEER}"
gov_grant_method="${REGA_S3_GOV_GRANT_METHOD:-POST}"
gov_revoke_method="${REGA_S3_GOV_REVOKE_METHOD:-DELETE}"
gov_target_user="${REGA_S3_GOV_TARGET_USER:-$customer_user}"
gov_target_pass="${REGA_S3_GOV_TARGET_PASS:-$customer_pass}"
gov_target_id="${REGA_S3_GOV_TARGET_USER_ID:-}"
gov_foreign_id="${REGA_S3_GOV_FOREIGN_USER_ID:-}"
smoke_runs="${REGA_S3_SMOKE_RUNS:-3}"
ha_rounds="${REGA_S3_HA_ROUNDS:-3}"
ha_interval="${REGA_S3_HA_INTERVAL:-60}"
degrade_seconds="${REGA_S3_DEGRADE_SECONDS:-300}"
edge_db="${REGA_S3_EDGE_DB:-sconnect_edge}"
edge_tables_expected="${REGA_S3_EDGE_TABLES:-95}"
log_dir="${REGA_S3_LOG_DIR:-${TMPDIR:-/tmp}/rega-s3-logs}"
sim1_name="${REGA_S3_SIM1_CONTAINER:-simulation-service-1}"
sim2_name="${REGA_S3_SIM2_CONTAINER:-simulation-service-2}"
edge_container="${REGA_S3_EDGE_CONTAINER:-sconnect-edge-1}"
pg_host="${REGA_PG_HOST:-localhost}"
pg_port="${REGA_PG_PORT:-28250}"
pg_user="${REGA_PG_USER:-postgres}"
pg_pass="${REGA_PG_PASS:-postgres}"

tc_md="$repo_root/tests/qa-suite/regression-sconnect/test-cases-sprint3.md"
smoke_sh="$repo_root/tests/qa-suite/ec1/smoke.sh"
sample_xiidm="$repo_root/tests/qa-suite/ec1/fixtures/ec1-sample.xiidm"
run_sh="$repo_root/tests/qa-suite/regression-sconnect/run.sh"
run_sprint2_sh="$repo_root/tests/qa-suite/regression-sconnect/run-sprint2.sh"
scenarios_py="$repo_root/script/deploy/scenarios.py"

SEL_GROUPS=("B-S3-1" "B-S3-2" "B-S3-3" "B-S3-4" "B-S3-5" "B-S3-6" "B-S3-7" "B-S3-8" "B-S3-9" "B-S3-10" "B-S3-11" "B-S3-12")
group="all"
fixtures_only=0

usage() {
  awk 'NR > 1 { if ($0 ~ /^set -uo pipefail/) exit; sub(/^# ?/, ""); print }' "${BASH_SOURCE[0]}"
}

list_groups() {
  cat <<'EOF'
B-S3-1  4.4.1/4.4.2/4.4.3 累积回归 + 4.4.4 版本/镜像   TC-REGA-058 ~ TC-REGA-064
B-S3-2  4.4.2 仿真基线回归                            TC-REGA-065 ~ TC-REGA-073
B-S3-3  4.4.3 增量回归（上传/XXE/N-1/SVG/告警/取消）   TC-REGA-074 ~ TC-REGA-095
B-S3-4  累积全量证据（run.sh + run-sprint2.sh）         TC-REGA-096
B-S3-5  双副本 HA 演练（强杀 ×3，MTTR <= 30s）          TC-REGA-097 ~ TC-REGA-102
B-S3-6  恢复与自动入组                                 TC-REGA-103 ~ TC-REGA-104
B-S3-7  降级演练（双副本全停，主业务零受阻）            TC-REGA-105 ~ TC-REGA-108
B-S3-8  角色治理回归（授予/撤销/跨租户）                TC-REGA-109 ~ TC-REGA-111
B-S3-9  挂账项 2 与干净卷复现                          TC-REGA-112 ~ TC-REGA-113
B-S3-10 原链路隔离（设备告警零串扰）                    TC-REGA-114
B-S3-11 EC1 冒烟升级（ec1/smoke.sh 连续 3 次）          TC-REGA-115 ~ TC-REGA-116
B-S3-12 终验汇总（EC1/HA/降级/95 表/内存/交付核对）     TC-REGA-117 ~ TC-REGA-121
all     全部组 B-S3-1 ~ B-S3-12
EOF
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --group)
      [[ $# -ge 2 ]] || { echo "run-sprint3.sh: --group requires a value" >&2; exit 2; }
      group="$2"; shift 2 ;;
    --group=*)
      group="${1#*=}"; shift ;;
    --fixtures-only) fixtures_only=1; shift ;;
    --list) list_groups; exit 0 ;;
    -h|--help) usage; exit 0 ;;
    *) echo "run-sprint3.sh: unknown argument: $1" >&2; exit 2 ;;
  esac
done

if (( ! fixtures_only )) && [[ "$group" != "all" ]]; then
  valid=0
  for g in "${SEL_GROUPS[@]}"; do [[ "$g" == "$group" ]] && valid=1; done
  if (( ! valid )); then
    echo "run-sprint3.sh: unknown group: $group (expected B-S3-1..B-S3-12 or all)" >&2
    exit 2
  fi
fi

failures=0
failed_items=()
pass() { printf '  [ok]   %s\n' "$1"; }
fail() {
  printf '  [FAIL] %s\n' "$1"
  failures=$((failures + 1))
  failed_items+=("$1")
}
note() { printf '  [note] %s\n' "$1"; }
section() { printf '\n== %s\n' "$1"; }
have() { command -v "$1" >/dev/null 2>&1; }

# ---------------------------------------------------------------------------
# --fixtures-only：python3 离线严格自检（用例 / 矩阵 / 脚本卫生）
# ---------------------------------------------------------------------------
check_md_cases() {
  local out tag detail
  if [[ ! -f "$tc_md" ]]; then
    fail "test-cases-sprint3.md missing: $tc_md"
    return
  fi
  if ! have python3; then
    fail "python3 not available: cannot strictly validate test-cases-sprint3.md"
    return
  fi
  out="$(python3 - "$tc_md" <<'PY'
import re, sys
path = sys.argv[1]
try:
    lines = open(path, encoding="utf-8").read().splitlines()
except Exception as exc:
    print("PROBLEM\tcannot read: %s" % exc)
    raise SystemExit(0)
sec, s1, refs, problems = None, [], [], []
for raw in lines:
    s = raw.strip()
    if s.startswith("## 第 1 节"):
        sec = 1; continue
    if s.startswith("## 第 2 节"):
        sec = 2; continue
    if s.startswith("## "):
        sec = None; continue
    if sec == 1:
        m = re.match(r"^\|\s*(TC-[A-Za-z0-9-]+)\s*\|", s)
        if m:
            cells = s.strip("|").split("|")
            if len(cells) != 7:
                problems.append("section1 column-count!=7: %s -> %d" % (m.group(1), len(cells)))
            s1.append(m.group(1))
    elif sec == 2:
        if s.startswith("|") and re.match(r"^\|\s*(UC-|PBI-)", s):
            cells = [c.strip() for c in s.strip("|").split("|")]
            if len(cells) != 6:
                problems.append("matrix column-count!=6: %s" % s[:48]); continue
            tcs = re.findall(r"TC-(?:REGA|EC1)-\d+", cells[3])
            if not tcs:
                problems.append("matrix row without TC id: %s %s" % (cells[0], cells[1]))
            status = cells[4]
            if status != "Covered":
                problems.append("matrix status not Covered: %s %s -> %s" % (cells[0], cells[1], status))
            refs.extend(tcs)
def check_ids(ids, start, end, label):
    got = [x[-3:] for x in ids if x.startswith("TC-%s-" % label)]
    dup = sorted({x for x in got if got.count(x) > 1})
    if dup:
        problems.append("%s duplicate ids: %s" % (label, ",".join(dup)))
    missing = ["%03d" % i for i in range(start, end + 1) if "%03d" % i not in got]
    extra = sorted({x for x in got if not (start <= int(x) <= end)})
    if missing:
        problems.append("%s missing: %s" % (label, ",".join(missing)))
    if extra:
        problems.append("%s unexpected: %s" % (label, ",".join(extra)))
    if not dup and not missing and not extra:
        seq = ["%03d" % i for i in range(start, end + 1)]
        ordered = [x for x in got]
        if ordered != seq:
            problems.append("%s out of order" % label)
    return got
rega = check_ids(s1, 58, 121, "REGA")
ec1 = check_ids(s1, 49, 64, "EC1")
all_ids = set(rega and ["TC-REGA-" + x for x in rega] + ["TC-EC1-" + x for x in ec1])
unknown = sorted(set(refs) - all_ids)
if unknown:
    problems.append("matrix references unknown TC: %s" % ",".join(unknown[:8]))
unlinked = sorted(all_ids - set(refs))
if unlinked:
    problems.append("section1 TC not linked by matrix: %s" % ",".join(unlinked[:8]))
if problems:
    print("PROBLEM\t" + " ; ".join(problems))
else:
    print("OK\tTC-REGA-058..121=%d TC-EC1-049..064=%d matrix_rows=%d" % (len(rega), len(ec1), len(refs)))
PY
)"
  tag="${out%%$'\t'*}"
  detail="${out#*$'\t'}"
  case "$tag" in
    OK)
      pass "test-cases-sprint3.md section1 7 columns + continuous ids + matrix all Covered (${detail})" ;;
    PROBLEM)
      fail "test-cases-sprint3.md invalid: $detail" ;;
    *)
      fail "test-cases-sprint3.md validation produced unexpected output: ${out:-empty}" ;;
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
    fail "$label uses uppercase -R recursive grep flag"
  fi
}

if (( fixtures_only )); then
  echo "== Sprint 3 fixtures-only strict self-check (tester-reg-a)"
  check_md_cases
  check_script_hygiene "ec1/smoke.sh" "$smoke_sh"
  check_script_hygiene "run-sprint3.sh" "${BASH_SOURCE[0]}"
  echo
  if (( failures > 0 )); then
    echo "run-sprint3: $failures check(s) failed (fixtures-only)"
    exit 1
  fi
  echo "run-sprint3: fixtures-only strict self-check passed"
  exit 0
fi

# ---------------------------------------------------------------------------
# 运行期：日志、临时文件、通用助手
# ---------------------------------------------------------------------------
mkdir -p "$log_dir" || { echo "run-sprint3.sh: cannot create log dir $log_dir" >&2; exit 2; }
stamp="$(date +%Y%m%d-%H%M%S)"
log_file="$log_dir/sprint3-$stamp.log"
exit_file="$log_dir/exit-codes-$stamp.txt"
: > "$exit_file"
tmp_dir="$log_dir/tmp-$stamp"
mkdir -p "$tmp_dir"
body_file="$tmp_dir/body.json"
: > "$body_file"
cleanup() { rm -rf "$tmp_dir" 2>/dev/null || true; }
trap cleanup EXIT

record_exit() { printf '%s exit=%s\n' "$1" "$2" >> "$exit_file"; }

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

json_escape() { python3 -c 'import json,sys;print(json.dumps(sys.argv[1]))' "$1"; }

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
bget() { jget "$1" < "$body_file"; }

approx() {
  python3 -c '
import sys
try:
    a = float(sys.argv[1]); b = float(sys.argv[2])
except Exception:
    print("no"); sys.exit(0)
diff = abs(a - b)
print("yes" if diff <= 1e-4 or (abs(b) > 0 and diff / abs(b) <= 1e-4) else "no")
' "$1" "$2" 2>/dev/null
}

is_uuid() { printf '%s' "$1" | grep -Eq '^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$'; }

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

body_snippet() {
  local raw
  raw="$(tr '\n' ' ' < "$body_file" 2>/dev/null)"
  if (( ${#raw} > 180 )); then printf '%s...' "${raw:0:180}"; else printf '%s' "$raw"; fi
}

login_code=""
login_token=""
do_login() { # user pass -> login_code login_token
  local ub
  ub="{\"username\":$(json_escape "$1"),\"password\":$(json_escape "$2")}"
  login_code="$(api POST "$core_url/api/auth/login" "" "$ub")"
  login_token="$(bget token)"
}

login_as() { # label user pass varname [jwtNeedle] -> 0/1
  local label="$1" user="$2" pass="$3" var="$4" needle="${5:-}" payload
  printf -v "$var" ''
  do_login "$user" "$pass"
  if [[ "$login_code" != "200" || -z "$login_token" ]]; then
    fail "$label login ($user) expected 200+token, got http=${login_code:-none}"
    return 1
  fi
  if [[ -n "$needle" ]]; then
    payload="$(jwt_payload_json "$login_token" 2>/dev/null || true)"
    if [[ -z "$payload" ]] || ! printf '%s' "$payload" | grep -q "$needle"; then
      fail "$label JWT payload missing $needle ($user)"
      return 1
    fi
  fi
  printf -v "$var" '%s' "$login_token"
  pass "$label login 200 + JWT ok ($user)"
  return 0
}

poll_task() { # taskId token timeoutSeconds -> 0 if SUCCEEDED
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
    if (( $(date +%s) >= deadline )); then TASK_STATUS="${st:-timeout}"; return 1; fi
    sleep 1
  done
}

TASK_ID=""
instantiate() { # label caseCode varname -> 0/1
  local label="$1" cc="$2" var="$3" code id
  printf -v "$var" ''
  code="$(api POST "$core_url/api/simulation/models/built-in/$cc/instantiate" "$tok_sim" "")"
  id="$(bget id)"
  if [[ "$code" == "201" ]] && is_uuid "$id"; then
    printf -v "$var" '%s' "$id"
    pass "$label instantiate $cc -> 201 modelId=$id"
    return 0
  fi
  fail "$label instantiate $cc expected 201+uuid, got http=${code:-none} body=$(body_snippet)"
  return 1
}

submit_task() { # label token json -> 0/1, sets TASK_ID
  local label="$1" tok="$2" payload="$3" code
  TASK_ID=""
  code="$(api POST "$core_url/api/simulation/tasks" "$tok" "$payload")"
  TASK_ID="$(bget id)"
  if [[ "$code" != "202" || -z "$TASK_ID" ]]; then
    fail "$label POST /api/simulation/tasks expected 202+id, got http=${code:-none} body=$(body_snippet)"
    TASK_ID=""
    return 1
  fi
  pass "$label task accepted 202 taskId=$TASK_ID"
  return 0
}

wait_task() { # label taskId token timeout
  local label="$1" tid="$2" tok="$3" tmo="${4:-60}"
  if poll_task "$tid" "$tok" "$tmo"; then
    pass "$label task $tid SUCCEEDED"
    return 0
  fi
  fail "$label task $tid did not reach SUCCEEDED in ${tmo}s (last=${TASK_STATUS:-none})"
  return 1
}

task_total() { # token -> prints total int or empty
  local tok="$1" code
  code="$(api GET "$core_url/api/simulation/tasks?page=0&size=1" "$tok")"
  [[ "$code" == "200" ]] || return 0
  python3 - "$body_file" <<'PY'
import json, sys
try:
    d = json.load(open(sys.argv[1]))
except Exception:
    raise SystemExit(0)
if isinstance(d, dict):
    for k in ("total", "totalElements", "totalCount"):
        if isinstance(d.get(k), int):
            print(d[k]); raise SystemExit(0)
PY
}

alarm_stats() { # mode(all|device) before after -> "new<TAB>removed"
  python3 - "$1" "$2" "$3" <<'PY'
import json, sys
mode = sys.argv[1]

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

def ids(rows):
    out = set()
    for a in rows:
        if not isinstance(a, dict):
            out.add(str(a)); continue
        if mode == "device":
            det = a.get("alarmDetails") if isinstance(a.get("alarmDetails"), dict) else {}
            if a.get("taskId") or det.get("taskId"):
                continue
        i = a.get("id")
        out.add(str(i.get("id") if isinstance(i, dict) else i))
    return out

b, a = load(sys.argv[2]), load(sys.argv[3])
if b is None or a is None:
    print("ERR\tERR"); raise SystemExit(0)
bs, as_ = ids(b), ids(a)
print("%d\t%d" % (len(as_ - bs), len(bs - as_)))
PY
}

docker_ok() { have docker && docker info >/dev/null 2>&1; }

kafka_container() {
  local c=""
  if docker_ok; then
    c="$(docker ps --format '{{.Names}}' 2>/dev/null | grep -i kafka | head -n1 || true)"
  fi
  [[ -n "$c" ]] || c="${REGA_S3_KAFKA_CONTAINER:-}"
  printf '%s' "$c"
}

kafka_cmd() { # $1 container, $2 tool (topics|consumer-groups), rest args
  local c="$1" tool="$2"
  shift 2
  docker exec "$c" sh -lc '
    tool="$1"; shift
    bin=""
    if command -v "kafka-$tool.sh" >/dev/null 2>&1; then
      bin="kafka-$tool.sh"
    else
      for d in /opt/kafka/bin /opt/bitnami/kafka/bin /usr/local/kafka/bin /kafka/bin; do
        if [ -x "$d/kafka-$tool.sh" ]; then bin="$d/kafka-$tool.sh"; break; fi
      done
    fi
    [ -n "$bin" ] || exit 127
    exec "$bin" "$@"' sh "$tool" "$@"
}

consumer_members() { # kafka container -> member count (empty on failure)
  local kc="$1" out
  out="$(kafka_cmd "$kc" consumer-groups --bootstrap-server localhost:9092 --describe --group simulation-service 2>/dev/null || true)"
  printf '%s\n' "$out" | python3 -c '
import sys
ids = set()
for line in sys.stdin:
    p = line.split()
    if len(p) < 8 or p[0] != "simulation-service":
        continue
    if p[6] in ("", "-"):
        continue
    ids.add(p[6])
print(len(ids))
'
}

sim_up() { # $1 container -> 0 if health UP
  local c="$1"
  docker exec "$c" sh -lc 'if command -v curl >/dev/null 2>&1; then for p in 8080 28193 80; do curl -fsS --max-time 3 "http://127.0.0.1:$p/actuator/health" 2>/dev/null && exit 0; done; fi; if command -v wget >/dev/null 2>&1; then for p in 8080 28193 80; do wget -qO- --timeout=3 "http://127.0.0.1:$p/actuator/health" 2>/dev/null && exit 0; done; fi; exit 1' > "$body_file" 2>/dev/null && [[ "$(bget status)" == "UP" ]]
}

pg_query_db() { # db sql
  if have psql; then
    PGPASSWORD="$pg_pass" psql -h "$pg_host" -p "$pg_port" -U "$pg_user" -d "$1" -tAc "$2" 2>/dev/null
    return 0
  fi
  local c="${REGA_PG_CONTAINER:-}"
  if [[ -z "$c" ]] && docker_ok; then
    c="$(docker ps --format '{{.Names}}' 2>/dev/null | grep -Ei 'postgres|timescale' | head -n1 || true)"
  fi
  [[ -n "$c" ]] || return 0
  docker exec "$c" sh -lc "psql -U $pg_user -d $1 -tAc \"$2\"" 2>/dev/null
}

# ---------------------------------------------------------------------------
# 共享检查：4.4.4 版本/镜像、smoke 3×、HA 强杀、降级、边缘库、内存、交付
# ---------------------------------------------------------------------------
chk_no_latest() { # $1 label
  local label="$1" images bad
  if ! docker_ok; then
    fail "$label docker unavailable: image tags not verifiable"
    return
  fi
  images="$(docker ps --format '{{.Image}}' 2>/dev/null || true)"
  if [[ -z "$images" ]]; then
    fail "$label no running containers: cannot verify image tags"
    return
  fi
  bad="$(printf '%s\n' "$images" | awk '{last = $0; sub(/^.*\//, "", last); if (last !~ /:/ || last ~ /:latest$/) print $0}')"
  if [[ -z "$bad" ]]; then
    pass "$label running container images all tagged (no :latest)"
  else
    fail "$label :latest/untagged container images: $(printf '%s' "$bad" | tr '\n' ' ')"
  fi
}

chk_version_444() { # $1 label
  local label="$1" code images need
  code="$(api GET "$core_url/actuator/health" "")"
  if [[ "$code" == "200" && "$(bget status)" == "UP" ]]; then
    pass "$label core health 200 UP ($core_url/actuator/health)"
  else
    fail "$label core health expected 200 UP, got http=${code:-none} status=$(bget status)"
  fi
  if ! docker_ok; then
    fail "$label docker unavailable: cannot verify 4.4.4 image tags"
    return
  fi
  chk_no_latest "$label"
  images="$(docker ps --format '{{.Image}}' 2>/dev/null || true)"
  for need in sconnect/app:4.4.4 sconnect/simulation:4.4.4 sconnect/webconsole:4.4.4; do
    if printf '%s\n' "$images" | grep -Fq "$need"; then
      pass "$label running image $need present"
    else
      fail "$label running image $need missing (running: $(printf '%s' "$images" | tr '\n' ' '))"
    fi
  done
}

chk_smoke_runs() { # $1 label, $2 runs
  local label="$1" runs="${2:-3}" i lf t0 t1 dur rc e miss
  if [[ ! -f "$smoke_sh" ]]; then
    fail "$label ec1/smoke.sh missing: $smoke_sh"
    return
  fi
  if ! [[ "$runs" =~ ^[0-9]+$ ]] || (( runs < 1 )); then
    fail "$label invalid REGA_S3_SMOKE_RUNS='$runs'"
    return
  fi
  for (( i = 1; i <= runs; i++ )); do
    lf="$log_dir/ec1-smoke-r${i}-$stamp.log"
    t0="$(date +%s)"
    EC1_CORE_URL="$core_url" EC1_FRONTEND_URL="$frontend_url" \
    EC1_HTTP_TRANSPORT_URL="$http_transport_url" EC1_EDGE_URL="$edge_url" \
    EC1_OPS_URL="$ops_url" \
    EC1_GOV_URL="$gov_base" EC1_GOV_GRANT_URL="$gov_grant_url" EC1_GOV_REVOKE_URL="$gov_revoke_url" \
    EC1_GOV_GRANT_METHOD="$gov_grant_method" EC1_GOV_REVOKE_METHOD="$gov_revoke_method" \
    EC1_GOV_TARGET_USER="$gov_target_user" EC1_GOV_TARGET_PASSWORD="$gov_target_pass" \
    EC1_GOV_TARGET_USER_ID="$gov_target_id" \
    EC1_TENANT_USER="$tenant_user" EC1_TENANT_PASSWORD="$tenant_pass" \
    EC1_SYSADMIN_USER="$sysadmin_user" EC1_SYSADMIN_PASSWORD="$sysadmin_pass" \
    EC1_SIM_USER="$sim_user" EC1_SIM_PASSWORD="$sim_pass" \
    EC1_CUSTOMER_USER="$customer_user" EC1_CUSTOMER_PASSWORD="$customer_pass" \
    bash "$smoke_sh" > "$lf" 2>&1
    rc=$?
    t1="$(date +%s)"
    dur=$(( t1 - t0 ))
    if [[ "$rc" == "0" ]]; then
      pass "$label smoke #$i exit 0 (log=$lf)"
    else
      fail "$label smoke #$i exit $rc (log=$lf)"
    fi
    if (( dur <= 180 )); then
      pass "$label smoke #$i wall-clock ${dur}s <= 180s"
    else
      fail "$label smoke #$i wall-clock ${dur}s exceeds 180s"
    fi
    if grep -q '\[FAIL\]' "$lf" 2>/dev/null; then
      fail "$label smoke #$i log contains [FAIL] ($lf)"
    else
      pass "$label smoke #$i log 0 [FAIL]"
    fi
    if grep -q '\[skip\]' "$lf" 2>/dev/null; then
      fail "$label smoke #$i log contains [skip] ($lf)"
    else
      pass "$label smoke #$i log 0 [skip]"
    fi
    miss=""
    for e in 1 2 3 4 5 6 7 8 9 10 11 12 13 14; do
      grep -q "^== E-$e " "$lf" 2>/dev/null || miss="$miss E-$e"
    done
    if [[ -z "$miss" ]]; then
      pass "$label smoke #$i covers E-1 ~ E-14"
    else
      fail "$label smoke #$i missing steps:$miss"
    fi
  done
}

chk_consumer_contract() { # $1 label
  local label="$1" kc parts tp cg
  if ! docker_ok; then
    fail "$label docker unavailable: consumer group / partition contract not verifiable"
    return
  fi
  kc="$(kafka_container)"
  if [[ -z "$kc" ]]; then
    fail "$label kafka container not found: consumer group / sim.task.req partitions not verifiable"
    return
  fi
  tp="$tmp_dir/topic.txt"
  if kafka_cmd "$kc" topics --bootstrap-server localhost:9092 --describe --topic sim.task.req > "$tp" 2>/dev/null; then
    parts="$(python3 - "$tp" <<'PY'
import re, sys
raw = open(sys.argv[1], encoding="utf-8", errors="replace").read()
vals = [int(x) for x in re.findall(r"PartitionCount:\s*(\d+)", raw)]
print(max(vals) if vals else "")
PY
)"
    if [[ "$parts" =~ ^[0-9]+$ ]] && (( parts >= 2 )); then
      pass "$label topic sim.task.req PartitionCount=$parts (>= 2)"
    else
      fail "$label topic sim.task.req PartitionCount expected >= 2, got '${parts:-none}'"
    fi
  else
    fail "$label kafka-topics --describe --topic sim.task.req failed in $kc"
  fi
  cg="$(consumer_members "$kc")"
  if [[ "$cg" == "2" ]]; then
    pass "$label consumer group simulation-service members=2"
  else
    fail "$label consumer group simulation-service members expected 2, got '${cg:-none}'"
  fi
}

chk_ha_kill_round() { # $1 label, $2 round -> 0 when MTTR <= 30s
  local label="$1" round="$2" kc st t0 t1 mttr_ms up=0 members=""
  if ! docker_ok; then
    fail "$label round#$round docker unavailable: HA kill drill not executable"
    return 1
  fi
  kc="$(kafka_container)"
  if [[ -z "$kc" ]]; then
    fail "$label round#$round kafka container not found: rebalance membership not observable"
    return 1
  fi
  st="$(docker inspect --format '{{.State.Status}}/{{if .State.Health}}{{.State.Health.Status}}{{else}}none{{end}}' "$sim1_name" 2>/dev/null || true)"
  if [[ "$st" != "running/healthy" && "$st" != "running/none" ]]; then
    fail "$label round#$round pre-condition $sim1_name state='${st:-missing}' (expected running/healthy)"
    return 1
  fi
  t0="$(date +%s%N)"
  if ! docker kill "$sim1_name" >/dev/null 2>&1; then
    fail "$label round#$round docker kill $sim1_name failed"
    return 1
  fi
  while :; do
    if sim_up "$sim1_name"; then
      members="$(consumer_members "$kc")"
      if [[ "$members" == "2" ]]; then up=1; break; fi
    fi
    if (( ($(date +%s%N) - t0) / 1000000000 >= 60 )); then break; fi
    sleep 1
  done
  t1="$(date +%s%N)"
  mttr_ms=$(( (t1 - t0) / 1000000 ))
  if (( up )); then
    if (( mttr_ms <= 30000 )); then
      pass "$label round#$round MTTR=${mttr_ms}ms <= 30000ms (health UP + consumers=2)"
      return 0
    fi
    fail "$label round#$round MTTR=${mttr_ms}ms exceeds 30000ms"
    return 1
  fi
  fail "$label round#$round not recovered within 60s (health UP + consumers=2; members='${members:-none}')"
  return 1
}

chk_rejoin_and_tasks() { # $1 label, $2 taskCount
  local label="$1" count="${2:-10}" kc i members="" ok=0 code tok="$tok_sim" id
  if ! docker_ok; then
    fail "$label docker unavailable: auto rejoin / post-recovery tasks not verifiable"
    return
  fi
  kc="$(kafka_container)"
  for (( i = 0; i < 60; i++ )); do
    if sim_up "$sim2_name" && sim_up "$sim1_name"; then
      if [[ -n "$kc" ]]; then
        members="$(consumer_members "$kc")"
        [[ "$members" == "2" ]] && { ok=1; break; }
      else
        ok=1; break
      fi
    fi
    sleep 1
  done
  if (( ok )); then
    pass "$label replicas recovered without manual intervention (health UP, consumers=2)"
  else
    fail "$label replicas did not auto rejoin within 60s (consumers='${members:-none}')"
    return
  fi

  local seq="s3-rejoin-$stamp" accepted=0 failed=0
  for (( i = 1; i <= count; i++ )); do
    if submit_task "$label" "$tok" "{\"name\":\"$seq-$i\",\"taskType\":\"LOAD_FLOW\",\"modelId\":\"$model14_rec\",\"parameters\":{\"mode\":\"AC\"}}" >/dev/null; then
      accepted=$((accepted + 1))
      if ! wait_task "$label" "$TASK_ID" "$tok" 60 >/dev/null; then failed=$((failed + 1)); fi
    else
      failed=$((failed + 1))
    fi
  done
  if (( failed == 0 )); then
    pass "$label post-recovery $count/$count tasks reached SUCCEEDED (no permanent PENDING)"
  else
    fail "$label post-recovery $accepted/$count accepted, $failed failed"
  fi
  code="$(api GET "$core_url/api/simulation/tasks?page=0&size=100" "$tok")"
  if [[ "$code" == "200" ]]; then
    local rows
    rows="$(python3 - "$body_file" "$seq" <<'PY'
import json, sys
try:
    d = json.load(open(sys.argv[1]))
except Exception:
    print("ERR"); raise SystemExit(0)
items = d if isinstance(d, list) else (d.get("items") or d.get("data") or d.get("content") or [])
print(sum(1 for it in items if isinstance(it, dict) and str(it.get("name") or "").startswith(sys.argv[2] + "-")))
PY
)"
    if [[ "$rows" == "$count" ]]; then
      pass "$label no duplicate task rows after rejoin (rows=$rows)"
    else
      fail "$label task rows for rejoin prefix expected $count, got '${rows:-none}'"
    fi
  else
    fail "$label task list after rejoin expected 200, got http=${code:-none}"
  fi
  id="$TASK_ID"
  note "$label last completed taskId=$id"
}

chk_degraded_isolation() { # $1 label
  local label="$1" code before_total after_total ms t0 t1 st1 st2 sc rc lf base
  if ! docker_ok; then
    fail "$label docker unavailable: degradation drill not executable"
    return
  fi
  login_as "$label degraded-sim" "$sim_user" "$sim_pass" tok_sim SIMULATION_ENGINEER || return 0
  login_as "$label degraded-tenant" "$tenant_user" "$tenant_pass" tok_tenant || return 0
  if ! instantiate "$label degraded" IEEE_14 model14_deg; then
    return 0
  fi
  local ok_model="$model14_deg"
  before_total="$(task_total "$tok_sim")"
  docker stop "$sim1_name" "$sim2_name" >/dev/null 2>&1 || fail "$label docker stop $sim1_name $sim2_name failed"
  sleep 2
  st1="$(docker inspect --format '{{.State.Status}}' "$sim1_name" 2>/dev/null || true)"
  st2="$(docker inspect --format '{{.State.Status}}' "$sim2_name" 2>/dev/null || true)"
  if [[ "$st1" == "exited" && "$st2" == "exited" ]]; then
    pass "$label both replicas stopped (exited)"
  else
    fail "$label both replicas expected exited, got $sim1_name='${st1:-none}' $sim2_name='${st2:-none}'"
  fi

  t0="$(date +%s%N)"
  code="$(api POST "$core_url/api/simulation/tasks" "$tok_sim" "{\"name\":\"s3-degraded-$stamp\",\"taskType\":\"LOAD_FLOW\",\"modelId\":\"$ok_model\",\"parameters\":{\"mode\":\"AC\"}}")"
  t1="$(date +%s%N)"
  ms=$(( (t1 - t0) / 1000000 ))
  local sim_err
  sim_err="$(bget simulationErrorCode)"
  if [[ "$code" == "503" && "$sim_err" == "SIM-503-001" ]]; then
    pass "$label degraded POST /api/simulation/tasks -> 503 SIM-503-001"
  else
    fail "$label degraded POST expected 503 + SIM-503-001, got http=${code:-none} simulationErrorCode=${sim_err:-none} body=$(body_snippet)"
  fi
  if (( ms <= 2000 )); then
    pass "$label degraded POST wall-clock ${ms}ms <= 2000ms"
  else
    fail "$label degraded POST wall-clock ${ms}ms exceeds 2000ms"
  fi
  after_total="$(task_total "$tok_sim")"
  if [[ -n "$before_total" && "$before_total" == "$after_total" ]]; then
    pass "$label degraded 503 created 0 task rows (total=$after_total)"
  else
    fail "$label degraded 503 task rows changed (before='${before_total:-none}' after='${after_total:-none}')"
  fi

  # 降级期：connectivity / 告警 / 规则链零回归
  code="$(http_code "$http_transport_url/actuator/health")"
  if [[ "$code" == "200" ]]; then
    pass "$label degraded connectivity HTTP transport health 200"
  else
    fail "$label degraded connectivity HTTP transport health expected 200, got ${code:-none}"
  fi
  code="$(api GET "$edge_url/actuator/health" "")"
  if [[ "$code" == "200" && "$(bget status)" == "UP" ]]; then
    pass "$label degraded edge health 200 UP"
  else
    fail "$label degraded edge health expected 200 UP, got http=${code:-none} status=$(bget status)"
  fi
  for ep in "/api/alarms?pageSize=20&page=0" "/api/ruleChains?pageSize=20&page=0"; do
    code="$(api GET "$core_url$ep" "$tok_tenant")"
    if [[ "$code" == "200" ]]; then
      pass "$label degraded GET $ep -> 200"
    else
      fail "$label degraded GET $ep expected 200, got ${code:-none}"
    fi
  done
  if [[ -f "$scenarios_py" ]]; then
    lf="$log_dir/scenarios-alarm-degraded-$stamp.log"
    CORE_URL="$core_url" HTTP_TRANSPORT_URL="$http_transport_url" python3 "$scenarios_py" alarm > "$lf" 2>&1
    rc=$?
    if [[ "$rc" == "0" ]] && grep -q 'all checks passed' "$lf" 2>/dev/null; then
      pass "$label degraded scenarios.py alarm exit 0 (all checks passed, log=$lf)"
    else
      fail "$label degraded scenarios.py alarm exit $rc or missing 'all checks passed' (log=$lf)"
    fi
  else
    fail "$label degraded script/deploy/scenarios.py missing: $scenarios_py"
  fi

  if (( degrade_seconds > 0 )); then
    note "$label degrading for ${degrade_seconds}s (REGA_S3_DEGRADE_SECONDS) before restoring replicas"
    sleep "$degrade_seconds"
  fi
  docker start "$sim1_name" "$sim2_name" >/dev/null 2>&1 || fail "$label docker start $sim1_name $sim2_name failed"
  local i up1=0 up2=0
  for (( i = 0; i < 60; i++ )); do
    sim_up "$sim1_name" && up1=1
    sim_up "$sim2_name" && up2=1
    (( up1 && up2 )) && break
    sleep 1
  done
  if (( up1 && up2 )); then
    pass "$label replicas restored and health UP"
  else
    fail "$label replicas not healthy within 60s after restore (up1=$up1 up2=$up2)"
  fi
  base="$model14_deg"
  note "$label degraded-drill modelId=$base"
}

chk_edge_tables() { # $1 label, $2 expected
  local label="$1" exp="${2:-95}" tables queue
  tables="$(pg_query_db "$edge_db" "SELECT count(*) FROM information_schema.tables WHERE table_schema='public' AND table_type='BASE TABLE';" | tr -d '[:space:]')"
  queue="$(pg_query_db "$edge_db" "SELECT to_regclass('public.queue');" | tr -d '[:space:]')"
  if [[ "$tables" == "$exp" ]]; then
    pass "$label $edge_db tables=$tables (expected $exp)"
  else
    fail "$label $edge_db tables expected $exp, got '${tables:-query-failed}'"
  fi
  if [[ -n "$queue" ]]; then
    pass "$label $edge_db public.queue present"
  else
    fail "$label $edge_db public.queue missing"
  fi
}

chk_memory_no_oom() { # $1 label
  local label="$1" c oom core_cid stats perc
  if ! docker_ok; then
    fail "$label docker unavailable: OOMKilled / memory usage not observable"
    return
  fi
  core_cid="$(docker ps --format '{{.Names}}\t{{.Label "com.docker.compose.service"}}' 2>/dev/null | awk -F'\t' '$2 == "core" {print $1; exit}')"
  [[ -n "$core_cid" ]] || core_cid="$(docker ps --format '{{.Names}}' 2>/dev/null | grep -Ei '(^|-)core(-|$)' | head -n1 || true)"
  for c in "$sim1_name" "$sim2_name" "${core_cid:-core}" "$edge_container"; do
    oom="$(docker inspect --format '{{.State.OOMKilled}}' "$c" 2>/dev/null || true)"
    if [[ -z "$oom" ]]; then
      fail "$label container $c not inspectable (OOMKilled unknown)"
    elif [[ "$oom" == "false" ]]; then
      pass "$label $c OOMKilled=false"
    else
      fail "$label $c OOMKilled=$oom"
    fi
  done
  stats="$(docker stats --no-stream --format '{{.Name}}\t{{.MemPerc}}' 2>/dev/null || true)"
  if [[ -z "$stats" ]]; then
    fail "$label docker stats unavailable: memory peak not observable"
    return
  fi
  perc="$(printf '%s\n' "$stats" | awk -F'\t' -v n="$sim1_name" '$1 == n {gsub(/%/, "", $2); print $2; exit}')"
  if [[ -n "$perc" ]] && awk -v p="$perc" 'BEGIN { exit !(p <= 95) }'; then
    pass "$label $sim1_name MemPerc=${perc}% <= 95%"
  else
    fail "$label $sim1_name MemPerc='${perc:-none}' exceeds 95% or unreadable"
  fi
}

chk_deliverables() { # $1 label
  local label="$1" img dig missing=""
  if ! docker_ok; then
    fail "$label docker unavailable: 4.4.4 images and digests not verifiable"
    return
  fi
  for img in sconnect/app:4.4.4 sconnect/simulation:4.4.4 sconnect/webconsole:4.4.4; do
    if docker image inspect "$img" >/dev/null 2>&1; then
      dig="$(docker image inspect --format '{{index .RepoDigests 0}}' "$img" 2>/dev/null || true)"
      if [[ "$dig" == *@sha256:* ]]; then
        pass "$label image $img present with digest"
      else
        fail "$label image $img has no sha256 digest (got '${dig:-none}')"
      fi
    else
      missing="$missing $img"
    fi
  done
  if [[ -n "$missing" ]]; then
    fail "$label required 4.4.4 images missing:$missing"
  fi
  chk_no_latest "$label"
}

chk_build_boundary() { # $1 label（TC-REGA-120 目录与依赖边界）
  local label="$1" problem
  problem="$(python3 - "$repo_root" <<'PY'
import os, sys
root = sys.argv[1]
p = []
deliv = os.path.join(root, "deliverable")
if not os.path.isdir(deliv):
    p.append("deliverable/ not present in workspace: build boundary not verifiable here")
    print("; ".join(p)); raise SystemExit(0)
pom = os.path.join(deliv, "productservices", "src", "pom.xml")
if not os.path.isfile(pom):
    p.append("missing deliverable/productservices/src/pom.xml")
else:
    txt = open(pom, encoding="utf-8", errors="replace").read()
    if "<artifactId>simulation</artifactId>" not in txt:
        p.append("productservices pom artifactId != simulation")
if os.path.isdir(os.path.join(deliv, "productservices", "simulation-service")):
    p.append("forbidden dir deliverable/productservices/simulation-service/ exists")
src_test = []
for base, dirs, files in os.walk(root):
    parts = set(base.split(os.sep))
    dirs[:] = [d for d in dirs if d not in (".git", "node_modules", "target", "dist")]
    if parts & {".git", "node_modules"}:
        continue
    if base.rstrip("/").endswith(os.sep + "src" + os.sep + "test"):
        src_test.append(os.path.relpath(base, root))
if src_test:
    p.append("forbidden src/test/ dirs: " + ",".join(sorted(src_test)[:3]))
core_pom = os.path.join(deliv, "core", "pom.xml")
if os.path.isfile(core_pom) and "powsybl" in open(core_pom, encoding="utf-8", errors="replace").read().lower():
    p.append("deliverable/core/pom.xml references powsybl")
print("; ".join(p))
PY
)"
  if [[ -z "$problem" ]]; then
    pass "$label build/layout boundary ok (artifactId=simulation, no simulation-service dir, no src/test/, core pom powsybl-free)"
  else
    fail "$label build/layout boundary invalid: $problem"
  fi
}

# ---------------------------------------------------------------------------
# 分组实现
# ---------------------------------------------------------------------------
group_b_s3_1() {
  section "B-S3-1 4.4.1/4.4.2/4.4.3 累积回归 + 4.4.4 版本检查（TC-REGA-058 ~ TC-REGA-064）"
  local base="$failures" lf rc
  if [[ ! -f "$run_sh" ]]; then
    fail "B-S3-1 TC-REGA-058 run.sh missing: $run_sh"
  else
    lf="$log_dir/b-s3-1-run-$stamp.log"
    REGA_CORE_URL="$core_url" REGA_FRONTEND_URL="$frontend_url" \
    REGA_HTTP_TRANSPORT_URL="$http_transport_url" REGA_EDGE_URL="$edge_url" \
    REGA_LOG_DIR="$log_dir" \
    REGA_TENANT_USER="$tenant_user" REGA_TENANT_PASS="$tenant_pass" \
    REGA_SYSADMIN_USER="$sysadmin_user" REGA_SYSADMIN_PASS="$sysadmin_pass" \
    REGA_CUSTOMER_USER="$customer_user" REGA_CUSTOMER_PASS="$customer_pass" \
    bash "$run_sh" > "$lf" 2>&1
    rc=$?
    if [[ "$rc" == "0" ]]; then
      pass "B-S3-1 TC-REGA-058..064 run.sh B-1 ~ B-8 exit 0 (log=$lf)"
    else
      fail "B-S3-1 TC-REGA-058..064 run.sh B-1 ~ B-8 exit $rc (log=$lf)"
    fi
    if grep -q '\[FAIL\]' "$lf" 2>/dev/null; then
      fail "B-S3-1 run.sh log contains [FAIL] entries (log=$lf)"
    else
      pass "B-S3-1 run.sh log contains no [FAIL]"
    fi
  fi
  chk_version_444 "B-S3-1 4.4.4"
  record_exit "B-S3-1" "$(( failures > base ? 1 : 0 ))"
}

group_b_s3_2() {
  section "B-S3-2 4.4.2 仿真基线回归（TC-REGA-065 ~ TC-REGA-073）"
  local base="$failures" code problem
  login_as "B-S3-2 TC-REGA-065" "$sim_user" "$sim_pass" tok_sim SIMULATION_ENGINEER || {
    record_exit "B-S3-2" 1
    return
  }
  code="$(api GET "$core_url/api/auth/user" "$tok_sim")"
  if [[ "$code" == "200" ]]; then
    pass "TC-REGA-065 GET /api/auth/user -> 200"
  else
    fail "TC-REGA-065 GET /api/auth/user expected 200, got ${code:-none}"
  fi

  code="$(api GET "$core_url/api/simulation/models/built-in" "$tok_sim")"
  if [[ "$code" != "200" ]]; then
    fail "TC-REGA-066 GET /api/simulation/models/built-in expected 200, got ${code:-none}"
  else
    problem="$(python3 - "$body_file" <<'PY'
import json, sys
expected = {"IEEE_14": 14, "IEEE_30": 30, "IEEE_118": 118}
try:
    d = json.load(open(sys.argv[1]))
except Exception as exc:
    print("invalid-json: %s" % exc); raise SystemExit(0)
items = d if isinstance(d, list) else (d.get("items") or d.get("content") or d.get("data") or [])
if isinstance(items, dict):
    items = items.get("items") or []
found = {}
for it in items:
    if isinstance(it, dict):
        c = it.get("caseCode") or it.get("code") or it.get("id")
        if c:
            found[c] = it.get("busCount")
bad = []
for k, v in sorted(expected.items()):
    if k not in found:
        bad.append("%s missing" % k)
    elif found[k] != v:
        bad.append("%s busCount %s != %s" % (k, found[k], v))
print("; ".join(bad))
PY
)"
    if [[ -z "$problem" ]]; then
      pass "TC-REGA-066 built-in list 200 with IEEE_14/30/118 busCount 14/30/118"
    else
      fail "TC-REGA-066 built-in list invalid: $problem"
    fi
  fi

  local model14="" task_ac=""
  if instantiate "TC-REGA-067" IEEE_14 model14; then
    if submit_task "TC-REGA-067" "$tok_sim" "{\"name\":\"s3-ieee14-ac-$stamp\",\"taskType\":\"LOAD_FLOW\",\"modelId\":\"$model14\",\"parameters\":{\"mode\":\"AC\"}}"; then
      task_ac="$TASK_ID"
      if wait_task "TC-REGA-067" "$TASK_ID" "$tok_sim" 60; then
        code="$(api GET "$core_url/api/simulation/tasks/$TASK_ID/result" "$tok_sim")"
        problem="$(python3 - "$body_file" <<'PY'
import json, sys
try:
    d = json.load(open(sys.argv[1]))
except Exception as exc:
    print("invalid-json: %s" % exc); raise SystemExit(0)
lf = d.get("loadFlow") or {}
s = lf.get("summary") or d.get("summary") or {}
v = s.get("totalLossMw")
print("" if v is None else v)
PY
)"
        if [[ "$code" == "200" && -n "$problem" && "$(approx "$problem" 13.393272)" == "yes" ]]; then
          pass "TC-REGA-067 AC SUCCEEDED totalLossMw=$problem (13.393272 ± 1e-4)"
        else
          fail "TC-REGA-067 AC totalLossMw expected 13.393272 ± 1e-4, got '${problem:-none}' (http=${code:-none})"
        fi
      fi
    fi
  fi

  if [[ -n "$model14" ]] && submit_task "TC-REGA-068" "$tok_sim" "{\"name\":\"s3-ieee14-dc-$stamp\",\"taskType\":\"LOAD_FLOW\",\"modelId\":\"$model14\",\"parameters\":{\"mode\":\"DC\"}}"; then
    if wait_task "TC-REGA-068" "$TASK_ID" "$tok_sim" 60; then
      code="$(api GET "$core_url/api/simulation/tasks/$TASK_ID/result" "$tok_sim")"
      problem="$(python3 - "$body_file" <<'PY'
import json, sys
try:
    d = json.load(open(sys.argv[1]))
except Exception as exc:
    print("invalid-json: %s" % exc); raise SystemExit(0)
lf = d.get("loadFlow") or d
s = lf.get("summary") or {}
p = []
if str(lf.get("mode") or "").upper() != "DC":
    p.append("mode=%r" % (lf.get("mode"),))
if lf.get("converged") is not True:
    p.append("converged=%r" % (lf.get("converged"),))
if s.get("busCount") != 14:
    p.append("busCount=%r" % (s.get("busCount"),))
if s.get("branchCount") != 20:
    p.append("branchCount=%r" % (s.get("branchCount"),))
print("; ".join(p))
PY
)"
      if [[ "$code" == "200" && -z "$problem" ]]; then
        pass "TC-REGA-068 DC SUCCEEDED mode=DC converged=true busCount=14 branchCount=20"
      else
        fail "TC-REGA-068 DC result invalid: ${problem:-none} (http=${code:-none})"
      fi
    fi
  fi

  code="$(api GET "$core_url/api/simulation/tasks?page=0&size=5" "$tok_sim")"
  if [[ "$code" != "200" ]]; then
    fail "TC-REGA-069 task pagination expected 200, got ${code:-none}"
  else
    problem="$(python3 - "$body_file" <<'PY'
import json, sys
try:
    d = json.load(open(sys.argv[1]))
except Exception as exc:
    print("invalid-json: %s" % exc); raise SystemExit(0)
if isinstance(d, list):
    print("" if d is not None else "no items"); raise SystemExit(0)
items = None
for k in ("items", "data", "content"):
    if isinstance(d.get(k), list):
        items = d[k]
total = None
for k in ("total", "totalElements", "totalCount"):
    if isinstance(d.get(k), int):
        total = d[k]
p = []
if items is None:
    p.append("items array missing")
if total is None:
    p.append("total integer missing")
print("; ".join(p))
PY
)"
    if [[ -z "$problem" ]]; then
      pass "TC-REGA-069 GET /api/simulation/tasks?page=0&size=5 -> 200 with items + total"
    else
      fail "TC-REGA-069 pagination payload invalid: $problem"
    fi
  fi

  code="$(curl -s -o /dev/null -w '%{http_code}' --http1.1 --connect-timeout 3 --max-time 8 \
    -H 'Connection: Upgrade' -H 'Upgrade: websocket' -H 'Sec-WebSocket-Version: 13' \
    -H 'Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==' \
    -H "X-Authorization: Bearer $tok_sim" -H "Authorization: Bearer $tok_sim" \
    "$core_url/api/ws" 2>/dev/null || true)"
  if [[ "$code" == "101" ]]; then
    pass "TC-REGA-070 GET /api/ws websocket handshake -> 101"
  else
    fail "TC-REGA-070 /api/ws handshake expected 101, got ${code:-none}"
  fi

  if login_as "TC-REGA-071" "$customer_user" "$customer_pass" tok_customer; then
    for ep in "/api/simulation/models/built-in" "/api/simulation/tasks"; do
      code="$(api GET "$core_url$ep" "$tok_customer")"
      if [[ "$code" == "403" && "$(bget simulationErrorCode)" == "SIM-403-001" ]]; then
        pass "TC-REGA-071 CUSTOMER_USER GET $ep -> 403 SIM-403-001"
      else
        fail "TC-REGA-071 CUSTOMER_USER GET $ep expected 403 SIM-403-001, got http=${code:-none} simulationErrorCode=$(bget simulationErrorCode)"
      fi
    done
  fi

  code="$(api GET "$core_url/api/simulation/tasks" "${tok_sim}x")"
  if [[ "$code" == "401" && "$(bget simulationErrorCode)" == "SIM-401-001" ]]; then
    pass "TC-REGA-072 tampered JWT -> 401 SIM-401-001"
  else
    fail "TC-REGA-072 tampered JWT expected 401 SIM-401-001, got http=${code:-none} simulationErrorCode=$(bget simulationErrorCode)"
  fi
  code="$(api GET "$core_url/api/simulation/tasks" "")"
  if [[ "$code" == "401" && "$(bget simulationErrorCode)" == "SIM-401-001" ]]; then
    pass "TC-REGA-072 missing token -> 401 SIM-401-001"
  else
    fail "TC-REGA-072 missing token expected 401 SIM-401-001, got http=${code:-none} simulationErrorCode=$(bget simulationErrorCode)"
  fi

  if [[ -z "$task_ac" ]]; then
    fail "TC-REGA-073 cross-tenant check blocked: no tenant-A taskId captured"
  elif login_as "TC-REGA-073" "$tenant_b_user" "$tenant_b_pass" tok_tenant_b; then
    code="$(api GET "$core_url/api/simulation/tasks/$task_ac" "$tok_tenant_b")"
    if [[ "$code" == "403" && "$(bget simulationErrorCode)" == "SIM-403-002" ]]; then
      pass "TC-REGA-073 cross-tenant GET task detail -> 403 SIM-403-002"
    else
      fail "TC-REGA-073 cross-tenant expected 403 SIM-403-002, got http=${code:-none} simulationErrorCode=$(bget simulationErrorCode)"
    fi
    code="$(api GET "$core_url/api/simulation/tasks/$task_ac" "$tok_sim")"
    if [[ "$code" == "200" ]]; then
      pass "TC-REGA-073 owner GET task detail -> 200"
    else
      fail "TC-REGA-073 owner GET task detail expected 200, got ${code:-none}"
    fi
  fi
  record_exit "B-S3-2" "$(( failures > base ? 1 : 0 ))"
}

group_b_s3_3() {
  section "B-S3-3 4.4.3 增量回归（TC-REGA-074 ~ TC-REGA-095）"
  local base="$failures" code sha up_id problem before_total after_total i
  note "B-S3-3 自动化覆盖：074/075/076/077/078/081/082/084/085/086/087/088/095；079/080/083/089/090/091/092/093/094 需专用故障算例/长时任务/Kafka 重放/浏览器夹具，见 test-cases-sprint3.md 第 1.3 节人工与探针口径"
  login_as "B-S3-3" "$sim_user" "$sim_pass" tok_sim SIMULATION_ENGINEER || {
    record_exit "B-S3-3" 1
    return
  }
  if [[ ! -f "$sample_xiidm" ]]; then
    fail "B-S3-3 TC-REGA-074 sample fixture missing: $sample_xiidm"
    record_exit "B-S3-3" 1
    return
  fi
  sha="$(sha256sum "$sample_xiidm" | awk '{print $1}')"
  code="$(curl -s --connect-timeout 3 --max-time 30 -o "$body_file" -w '%{http_code}' -X POST \
    -H "X-Authorization: Bearer $tok_sim" -H "Authorization: Bearer $tok_sim" \
    -F "file=@$sample_xiidm;type=application/xml" -F "name=s3-upload" \
    "$core_url/api/simulation/models" 2>/dev/null || true)"
  up_id="$(bget id)"
  if [[ "$code" == "201" && "$(bget sourceType)" == "UPLOAD" && "$(bget sha256)" == "$sha" ]] && is_uuid "$up_id"; then
    pass "TC-REGA-074 upload model -> 201 sourceType=UPLOAD sha256 match modelId=$up_id"
  else
    fail "TC-REGA-074 upload expected 201 UPLOAD sha256=$sha, got http=${code:-none} sourceType=$(bget sourceType) sha256=$(bget sha256) id=${up_id:-none}"
    up_id=""
  fi

  printf 'not-a-network\n' > "$tmp_dir/bad.txt"
  code="$(curl -s --connect-timeout 3 --max-time 20 -o "$body_file" -w '%{http_code}' -X POST \
    -H "X-Authorization: Bearer $tok_sim" -H "Authorization: Bearer $tok_sim" \
    -F "file=@$tmp_dir/bad.txt" -F "name=s3-bad-suffix" \
    "$core_url/api/simulation/models" 2>/dev/null || true)"
  if [[ "$code" == "400" && "$(bget simulationErrorCode)" == "SIM-400-002" ]]; then
    pass "TC-REGA-075 non-whitelisted suffix -> 400 SIM-400-002"
  else
    fail "TC-REGA-075 non-whitelisted suffix expected 400 SIM-400-002, got http=${code:-none} simulationErrorCode=$(bget simulationErrorCode)"
  fi

  printf '%s\n' '<?xml version="1.0" encoding="UTF-8"?>' \
    '<!DOCTYPE iidm [<!ENTITY xxe SYSTEM "file:///etc/passwd">]>' \
    '<iidm:network xmlns:iidm="http://www.powsybl.org/schema/iidm/1_0" id="xxe">&xxe;</iidm:network>' > "$tmp_dir/xxe.xiidm"
  code="$(curl -s --connect-timeout 3 --max-time 20 -o "$body_file" -w '%{http_code}' -X POST \
    -H "X-Authorization: Bearer $tok_sim" -H "Authorization: Bearer $tok_sim" \
    -F "file=@$tmp_dir/xxe.xiidm" -F "name=s3-xxe" \
    "$core_url/api/simulation/models" 2>/dev/null || true)"
  if [[ "$code" == "400" && "$(bget simulationErrorCode)" == "SIM-400-003" ]]; then
    pass "TC-REGA-076 XXE upload -> 400 SIM-400-003"
  else
    fail "TC-REGA-076 XXE upload expected 400 SIM-400-003, got http=${code:-none} simulationErrorCode=$(bget simulationErrorCode)"
  fi

  local model14="" model30=""
  instantiate "TC-REGA-078" IEEE_14 model14 >/dev/null 2>&1 || instantiate "TC-REGA-078" IEEE_14 model14
  if [[ -n "$model14" ]]; then
    before_total="$(task_total "$tok_sim")"
    code="$(api POST "$core_url/api/simulation/tasks" "$tok_sim" "{\"name\":\"s3-bad-mode-$stamp\",\"taskType\":\"LOAD_FLOW\",\"modelId\":\"$model14\",\"parameters\":{\"mode\":\"INVALID\"}}")"
    after_total="$(task_total "$tok_sim")"
    if [[ "$code" == "400" && "$(bget simulationErrorCode)" == "SIM-400-001" ]]; then
      pass "TC-REGA-078 LOAD_FLOW mode=INVALID -> 400 SIM-400-001"
    else
      fail "TC-REGA-078 mode=INVALID expected 400 SIM-400-001, got http=${code:-none} simulationErrorCode=$(bget simulationErrorCode)"
    fi
    if [[ -n "$before_total" && "$before_total" == "$after_total" ]]; then
      pass "TC-REGA-078 rejected submit created 0 task rows (total=$after_total)"
    else
      fail "TC-REGA-078 rejected submit changed task rows (before='${before_total:-none}' after='${after_total:-none}')"
    fi

    if submit_task "TC-REGA-077" "$tok_sim" "{\"name\":\"s3-softdel-$stamp\",\"taskType\":\"LOAD_FLOW\",\"modelId\":\"$model14\",\"parameters\":{\"mode\":\"AC\"}}"; then
      wait_task "TC-REGA-077" "$TASK_ID" "$tok_sim" 60 >/dev/null
      code="$(api DELETE "$core_url/api/simulation/models/$model14" "$tok_sim" "")"
      if [[ "$code" == "204" ]]; then
        pass "TC-REGA-077 DELETE /api/simulation/models/$model14 -> 204"
      else
        fail "TC-REGA-077 DELETE model expected 204, got ${code:-none}"
      fi
      code="$(api GET "$core_url/api/simulation/models/$model14" "$tok_sim")"
      if [[ "$code" == "200" && "$(bget deleted)" == "True" ]]; then
        pass "TC-REGA-077 model soft-deleted (deleted=true)"
      else
        fail "TC-REGA-077 model expected deleted=true, got http=${code:-none} deleted=$(bget deleted)"
      fi
    fi
  else
    fail "TC-REGA-078 blocked: IEEE_14 model could not be instantiated"
  fi

  if instantiate "TC-REGA-081" IEEE_30 model30 >/dev/null 2>&1 || instantiate "TC-REGA-081" IEEE_30 model30; then
    : # model30 已就绪（instantiate 已打印 pass）
  fi
  if [[ -n "$model30" ]] && submit_task "TC-REGA-081" "$tok_sim" "{\"name\":\"s3-ieee30-lf-$stamp\",\"taskType\":\"LOAD_FLOW\",\"modelId\":\"$model30\",\"parameters\":{\"mode\":\"AC\"}}"; then
    if wait_task "TC-REGA-081" "$TASK_ID" "$tok_sim" 60; then
      code="$(api GET "$core_url/api/simulation/tasks/$TASK_ID/result" "$tok_sim")"
      local branches=""
      if [[ "$code" == "200" ]]; then
        branches="$(python3 - "$body_file" <<'PY'
import json, sys
try:
    d = json.load(open(sys.argv[1]))
except Exception:
    raise SystemExit(0)
lf = d.get("loadFlow") or {}
br = lf.get("branches") or d.get("branches") or []
ids = []
for b in br:
    if isinstance(b, dict):
        v = b.get("branchId") or b.get("elementId") or b.get("id") or b.get("name")
        if v:
            ids.append(str(v))
    elif isinstance(b, str):
        ids.append(b)
print("\n".join(ids[:3]))
PY
)"
      fi
      local b1 b2 b3
      b1="$(printf '%s\n' "$branches" | sed -n '1p')"
      b2="$(printf '%s\n' "$branches" | sed -n '2p')"
      b3="$(printf '%s\n' "$branches" | sed -n '3p')"
      if [[ -z "$b1" || -z "$b2" || -z "$b3" ]]; then
        fail "TC-REGA-081 cannot derive 3 IEEE_30 BRANCH elementIds"
      else
        if submit_task "TC-REGA-081" "$tok_sim" "{\"name\":\"s3-n1-$stamp\",\"taskType\":\"N1_SECURITY_ANALYSIS\",\"modelId\":\"$model30\",\"parameters\":{\"mode\":\"AC\",\"contingencies\":[{\"contingencyId\":\"C-001\",\"elementType\":\"BRANCH\",\"elementId\":\"$b1\"},{\"contingencyId\":\"C-002\",\"elementType\":\"BRANCH\",\"elementId\":\"$b2\"},{\"contingencyId\":\"C-003\",\"elementType\":\"BRANCH\",\"elementId\":\"$b3\"}]}}"; then
          if wait_task "TC-REGA-081" "$TASK_ID" "$tok_sim" 60; then
            code="$(api GET "$core_url/api/simulation/tasks/$TASK_ID/result" "$tok_sim")"
            local cc
            cc="$(python3 - "$body_file" <<'PY'
import json, sys
try:
    d = json.load(open(sys.argv[1]))
except Exception:
    print(""); raise SystemExit(0)
sa = d.get("securityAnalysis") or d
for cand in (sa.get("contingencyCount"), (sa.get("summary") or {}).get("contingencyCount"), d.get("contingencyCount")):
    if cand is not None:
        print(cand); break
PY
)"
            if [[ "$cc" == "3" ]]; then
              pass "TC-REGA-081 N-1 SUCCEEDED contingencyCount=3"
            else
              fail "TC-REGA-081 N-1 contingencyCount expected 3, got '${cc:-none}'"
            fi
          fi
        fi
        code="$(api POST "$core_url/api/simulation/tasks" "$tok_sim" "{\"name\":\"s3-n1-empty-$stamp\",\"taskType\":\"N1_SECURITY_ANALYSIS\",\"modelId\":\"$model30\",\"parameters\":{\"mode\":\"AC\",\"contingencies\":[]}}")"
        if [[ "$code" == "400" && "$(bget simulationErrorCode)" == "SIM-400-005" ]]; then
          pass "TC-REGA-082 empty contingencies -> 400 SIM-400-005"
        else
          fail "TC-REGA-082 empty contingencies expected 400 SIM-400-005, got http=${code:-none} simulationErrorCode=$(bget simulationErrorCode)"
        fi
      fi
    fi
  else
    fail "TC-REGA-081 blocked: IEEE_30 model unavailable"
  fi

  if [[ -n "$model14" ]]; then
    local diag_task
    if submit_task "TC-REGA-084" "$tok_sim" "{\"name\":\"s3-diagram-$stamp\",\"taskType\":\"LOAD_FLOW\",\"modelId\":\"$model14\",\"parameters\":{\"mode\":\"AC\",\"generateDiagram\":true,\"diagramType\":\"SLD\"}}"; then
      diag_task="$TASK_ID"
      if wait_task "TC-REGA-084" "$diag_task" "$tok_sim" 60; then
        code="$(curl -s --connect-timeout 3 --max-time 15 -o "$tmp_dir/diagram.svg" -w '%{http_code}' \
          -H "X-Authorization: Bearer $tok_sim" -H "Authorization: Bearer $tok_sim" \
          "$core_url/api/simulation/tasks/$diag_task/diagram?type=SLD" 2>/dev/null || true)"
        problem="$(python3 - "$tmp_dir/diagram.svg" <<'PY'
import sys
try:
    raw = open(sys.argv[1], "rb").read().decode("utf-8", "replace")
except Exception as exc:
    print("unreadable: %s" % exc); raise SystemExit(0)
low = raw.lower()
bad = []
if "<svg" not in low:
    bad.append("missing-<svg>")
if not raw.strip():
    bad.append("empty")
for tok in ("<script", "onload=", "javascript:", "foreignobject"):
    if tok in low:
        bad.append(tok)
print(",".join(bad))
PY
)"
        if [[ "$code" == "200" && -z "$problem" ]]; then
          pass "TC-REGA-084/085 diagram 200 non-empty SVG, safe (no <script>/onload=/javascript:/foreignObject)"
        else
          fail "TC-REGA-084/085 diagram expected 200 safe SVG, got http=${code:-none} problems=${problem:-none}"
        fi
      fi
    fi

    local alarms_before="$tmp_dir/alarms-before.json" alarms_after="$tmp_dir/alarms-after.json"
    code="$(fetch_to "$core_url/api/alarms?pageSize=1000&page=0" "$tok_tenant" "$alarms_before")"
    if [[ "$code" != "200" ]]; then
      fail "TC-REGA-086 pre-task GET /api/alarms expected 200, got ${code:-none}"
    elif submit_task "TC-REGA-086" "$tok_sim" "{\"name\":\"s3-overload-$stamp\",\"taskType\":\"LOAD_FLOW\",\"modelId\":\"$model14\",\"parameters\":{\"mode\":\"AC\",\"branchLoadingLimitPercent\":50.0}}"; then
      local ol_task="$TASK_ID"
      if wait_task "TC-REGA-086" "$ol_task" "$tok_sim" 60; then
        code="$(api GET "$core_url/api/simulation/tasks/$ol_task/result" "$tok_sim")"
        local vlen
        vlen="$(python3 - "$body_file" <<'PY'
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
        code="$(fetch_to "$core_url/api/alarms?pageSize=1000&page=0" "$tok_tenant" "$alarms_after")"
        if [[ "$code" != "200" ]]; then
          fail "TC-REGA-086 post-task GET /api/alarms expected 200, got ${code:-none}"
        else
          local stats new_cnt removed_cnt
          stats="$(alarm_stats all "$alarms_before" "$alarms_after")"
          new_cnt="$(printf '%s' "$stats" | cut -f1)"
          removed_cnt="$(printf '%s' "$stats" | cut -f2)"
          if [[ "$vlen" =~ ^[0-9]+$ ]] && (( vlen > 0 )) && [[ "$new_cnt" == "$vlen" ]]; then
            pass "TC-REGA-086 new alarms=$new_cnt equals violations=$vlen"
          else
            fail "TC-REGA-086 new alarms expected violations=$vlen, got '${new_cnt:-none}' (violations='${vlen:-none}')"
          fi
          if [[ "$removed_cnt" == "0" ]]; then
            pass "TC-REGA-086 existing alarms unchanged (removed=0)"
          else
            fail "TC-REGA-086 existing alarms changed (removed=${removed_cnt:-none})"
          fi
        fi
        code="$(api POST "$core_url/api/simulation/tasks/$ol_task/cancel" "$tok_sim" "")"
        if [[ "$code" == "409" && "$(bget simulationErrorCode)" == "SIM-409-001" ]]; then
          pass "TC-REGA-087 cancel SUCCEEDED task -> 409 SIM-409-001"
        else
          fail "TC-REGA-087 cancel expected 409 SIM-409-001, got http=${code:-none} simulationErrorCode=$(bget simulationErrorCode)"
        fi
      fi
    fi

    if submit_task "TC-REGA-088" "$tok_sim" "{\"name\":\"s3-noviolation-$stamp\",\"taskType\":\"LOAD_FLOW\",\"modelId\":\"$model14\",\"parameters\":{\"mode\":\"AC\",\"branchLoadingLimitPercent\":150.0}}" && wait_task "TC-REGA-088" "$TASK_ID" "$tok_sim" 60; then
      code="$(fetch_to "$core_url/api/alarms?pageSize=1000&page=0" "$tok_tenant" "$alarms_after")"
      local stats2 new2
      stats2="$(alarm_stats all "$alarms_before" "$alarms_after")"
      new2="$(printf '%s' "$stats2" | cut -f1)"
      if [[ "$code" == "200" && "$new2" == "0" ]]; then
        pass "TC-REGA-088 no-violation task added 0 alarms"
      else
        fail "TC-REGA-088 no-violation task expected 0 new alarms, got '${new2:-none}' (http=${code:-none})"
      fi
    fi
  else
    fail "TC-REGA-084/085/086/088 blocked: IEEE_14 model unavailable"
  fi

  # TC-REGA-095 限流合流：饱和提交须返回 429 + SIM-429-001 且无侧效应
  local rl_dir="$tmp_dir/rl"
  mkdir -p "$rl_dir"
  local rl_prefix="s3-rl-$stamp" rl_payload i body_i
  rl_payload="{\"name\":\"$rl_prefix\",\"taskType\":\"LOAD_FLOW\",\"modelId\":\"${model14:-00000000-0000-0000-0000-000000000000}\",\"parameters\":{\"mode\":\"AC\"}}"
  for (( i = 1; i <= 25; i++ )); do
    body_i="${rl_payload/$rl_prefix/$rl_prefix-$i}"
    ( api_to POST "$core_url/api/simulation/tasks" "$tok_sim" "$body_i" "$rl_dir/$i.body" > "$rl_dir/$i.code" ) &
  done
  wait
  problem="$(python3 - "$rl_dir" <<'PY'
import glob, json, os, sys
d = sys.argv[1]
codes = {}
for f in glob.glob(os.path.join(d, "*.code")):
    codes[os.path.basename(f).split(".")[0]] = open(f, encoding="utf-8", errors="replace").read().strip()
p = []
n429 = sum(1 for c in codes.values() if c == "429")
other = sorted({c for c in codes.values() if c not in ("202", "429")})
if len(codes) != 25:
    p.append("expected 25 responses got %d" % len(codes))
if n429 < 1:
    p.append("no HTTP 429 observed (202=%d)" % sum(1 for c in codes.values() if c == "202"))
if other:
    p.append("unexpected statuses: %s" % ",".join(other))
if n429:
    for f in glob.glob(os.path.join(d, "*.code")):
        if open(f, encoding="utf-8", errors="replace").read().strip() != "429":
            continue
        bf = f[:-5] + ".body"
        try:
            b = json.load(open(bf, encoding="utf-8", errors="replace"))
        except Exception:
            b = {}
        if b.get("simulationErrorCode") != "SIM-429-001":
            p.append("429 simulationErrorCode expected SIM-429-001 got %r" % (b.get("simulationErrorCode"),))
        break
print("; ".join(p))
PY
)"
  if [[ -z "$problem" ]]; then
    pass "TC-REGA-095 saturated submits returned 429 + SIM-429-001 (no 501)"
  else
    fail "TC-REGA-095 rate-limit confluence invalid: $problem"
  fi
  record_exit "B-S3-3" "$(( failures > base ? 1 : 0 ))"
}

group_b_s3_4() {
  section "B-S3-4 累积全量回归与证据（TC-REGA-096）"
  local base="$failures" lf rc
  if [[ ! -f "$run_sh" || ! -f "$run_sprint2_sh" ]]; then
    fail "B-S3-4 TC-REGA-096 runner missing (run.sh=$run_sh run-sprint2.sh=$run_sprint2_sh)"
    record_exit "B-S3-4" 1
    return
  fi
  lf="$log_dir/b-s3-4-run-$stamp.log"
  REGA_CORE_URL="$core_url" REGA_FRONTEND_URL="$frontend_url" \
  REGA_HTTP_TRANSPORT_URL="$http_transport_url" REGA_EDGE_URL="$edge_url" \
  REGA_LOG_DIR="$log_dir" \
  REGA_TENANT_USER="$tenant_user" REGA_TENANT_PASS="$tenant_pass" \
  REGA_SYSADMIN_USER="$sysadmin_user" REGA_SYSADMIN_PASS="$sysadmin_pass" \
  REGA_CUSTOMER_USER="$customer_user" REGA_CUSTOMER_PASS="$customer_pass" \
  REGA_SIM_USER="$sim_user" REGA_SIM_PASSWORD="$sim_pass" \
  bash "$run_sh" > "$lf" 2>&1
  rc=$?
  if [[ "$rc" == "0" ]] && ! grep -q '\[FAIL\]' "$lf" 2>/dev/null; then
    pass "TC-REGA-096 run.sh full exit 0 and no [FAIL] (log=$lf)"
  else
    fail "TC-REGA-096 run.sh full exit $rc or log contains [FAIL] (log=$lf)"
  fi
  lf="$log_dir/b-s3-4-run-sprint2-$stamp.log"
  REGA_CORE_URL="$core_url" REGA_FRONTEND_URL="$frontend_url" \
  REGA_HTTP_TRANSPORT_URL="$http_transport_url" REGA_EDGE_URL="$edge_url" \
  REGA_LOG_DIR="$log_dir" \
  REGA_TENANT_USER="$tenant_user" REGA_TENANT_PASS="$tenant_pass" \
  REGA_SYSADMIN_USER="$sysadmin_user" REGA_SYSADMIN_PASS="$sysadmin_pass" \
  REGA_CUSTOMER_USER="$customer_user" REGA_CUSTOMER_PASS="$customer_pass" \
  REGA_SIM_USER="$sim_user" REGA_SIM_PASSWORD="$sim_pass" \
  REGA_TENANT_B_USER="$tenant_b_user" REGA_TENANT_B_PASSWORD="$tenant_b_pass" \
  bash "$run_sprint2_sh" > "$lf" 2>&1
  rc=$?
  if [[ "$rc" == "0" ]] && ! grep -q '\[FAIL\]' "$lf" 2>/dev/null; then
    pass "TC-REGA-096 run-sprint2.sh full exit 0 and no [FAIL] (log=$lf)"
  else
    fail "TC-REGA-096 run-sprint2.sh full exit $rc or log contains [FAIL] (log=$lf)"
  fi
  if bash "${BASH_SOURCE[0]}" --list 2>/dev/null | grep -Eq '^B-S3-12 '; then
    pass "TC-REGA-096 run-sprint3.sh --list enumerates B-S3-1 ~ B-S3-12"
  else
    fail "TC-REGA-096 run-sprint3.sh --list does not enumerate B-S3-12"
  fi
  record_exit "B-S3-4" "$(( failures > base ? 1 : 0 ))"
}

group_b_s3_5() {
  section "B-S3-5 双副本 HA 演练（TC-REGA-097 ~ TC-REGA-102）"
  local base="$failures" r img1 img2 code
  if ! docker_ok; then
    fail "B-S3-5 TC-REGA-097 docker unavailable: compose contract not verifiable"
    fail "B-S3-5 TC-REGA-102 HA kill drill not executable"
    record_exit "B-S3-5" 1
    return
  fi
  img1="$(docker inspect --format '{{.Config.Image}}' "$sim1_name" 2>/dev/null || true)"
  img2="$(docker inspect --format '{{.Config.Image}}' "$sim2_name" 2>/dev/null || true)"
  if [[ -n "$img1" && "$img1" == "$img2" && "$img1" == *4.4.4* ]]; then
    pass "TC-REGA-097 both replicas share image $img1"
  else
    fail "TC-REGA-097 replicas image mismatch or not 4.4.4 ($sim1_name='${img1:-none}' $sim2_name='${img2:-none}')"
  fi
  chk_consumer_contract "TC-REGA-098"
  for (( r = 1; r <= ha_rounds; r++ )); do
    chk_ha_kill_round "TC-REGA-101/102" "$r" || true
    if (( r < ha_rounds )); then
      note "B-S3-5 waiting ${ha_interval}s for rebalance stability before next round"
      sleep "$ha_interval"
    fi
  done
  code="$(api GET "$core_url/actuator/health" "")"
  if [[ "$code" == "200" ]]; then
    pass "TC-REGA-099 core stays 200 during/after HA drill"
  else
    fail "TC-REGA-099 core health expected 200 after HA drill, got ${code:-none}"
  fi
  record_exit "B-S3-5" "$(( failures > base ? 1 : 0 ))"
}

group_b_s3_6() {
  section "B-S3-6 恢复与自动入组（TC-REGA-103 ~ TC-REGA-104）"
  local base="$failures"
  login_as "B-S3-6 TC-REGA-104" "$sim_user" "$sim_pass" tok_sim SIMULATION_ENGINEER || {
    record_exit "B-S3-6" 1
    return
  }
  if ! instantiate "B-S3-6 TC-REGA-104" IEEE_14 model14_rec; then
    record_exit "B-S3-6" 1
    return
  fi
  chk_rejoin_and_tasks "TC-REGA-103/104" 10
  record_exit "B-S3-6" "$(( failures > base ? 1 : 0 ))"
}

group_b_s3_7() {
  section "B-S3-7 降级演练（TC-REGA-105 ~ TC-REGA-108）"
  local base="$failures"
  chk_degraded_isolation "TC-REGA-105..108"
  record_exit "B-S3-7" "$(( failures > base ? 1 : 0 ))"
}

group_b_s3_8() {
  section "B-S3-8 角色治理回归（TC-REGA-109 ~ TC-REGA-111）"
  local base="$failures" code payload t0 now target_id="" grant_url revoke_url post_tok="" audit_urls au cnt checked=0 granted=0 revoked=0 miss
  login_as "B-S3-8 TC-REGA-109" "$gov_target_user" "$gov_target_pass" tok_gov_target
  if [[ -n "$gov_target_id" ]]; then
    target_id="$gov_target_id"
  else
    if login_as "B-S3-8 TC-REGA-109" "$gov_target_user" "$gov_target_pass" tok_gov_target; then
      code="$(api GET "$core_url/api/auth/user" "$tok_gov_target")"
      if [[ "$code" == "200" ]]; then
        target_id="$(python3 - "$body_file" <<'PY'
import json, sys
try:
    d = json.load(open(sys.argv[1]))
except Exception:
    raise SystemExit(0)
def pick(o):
    if isinstance(o, dict):
        for k in ("id", "userId", "user_id", "sub"):
            v = o.get(k)
            if isinstance(v, (str, int)) and str(v):
                return str(v)
        for v in o.values():
            r = pick(v)
            if r:
                return r
    elif isinstance(o, list):
        for x in o:
            r = pick(x)
            if r:
                return r
    return ""
print(pick(d))
PY
)"
      fi
    fi
  fi
  login_as "B-S3-8 TC-REGA-109" "$sysadmin_user" "$sysadmin_pass" tok_admin || login_as "B-S3-8 TC-REGA-109" "$tenant_user" "$tenant_pass" tok_admin
  if [[ -z "$target_id" || -z "$tok_admin" ]]; then
    fail "B-S3-8 TC-REGA-109 blocked: target userId='${target_id:-none}' admin token='${tok_admin:+yes}'"
    record_exit "B-S3-8" 1
    return
  fi
  grant_url="${gov_grant_url//\{userId\}/$target_id}"
  revoke_url="${gov_revoke_url//\{userId\}/$target_id}"

  code="$(api_to "$gov_grant_method" "$grant_url" "$tok_admin" "")"
  if [[ "$code" == "200" || "$code" == "201" || "$code" == "204" ]]; then
    granted=1
    pass "TC-REGA-109 grant SIMULATION_ENGINEER to $gov_target_user ok (http=$code)"
  else
    fail "TC-REGA-109 grant SIMULATION_ENGINEER expected 200/201/204, got http=${code:-none} body=$(body_snippet)"
  fi

  if (( granted )); then
    t0="$(date +%s)"
    miss=1
    while :; do
      if login_as "TC-REGA-109" "$gov_target_user" "$gov_target_pass" post_tok >/dev/null 2>&1; then
        code="$(api GET "$core_url/api/simulation/models" "$post_tok")"
        if [[ "$code" == "200" ]]; then
          miss=0
          break
        fi
      fi
      now="$(date +%s)"
      if (( now - t0 >= 5 )); then break; fi
      sleep 1
    done
    if (( miss == 0 )); then
      pass "TC-REGA-109 grant effective <=5s (target GET /api/simulation/models -> 200)"
    else
      fail "TC-REGA-109 grant not effective within 5s (last http=${code:-none})"
    fi
  fi

  code="$(api_to "$gov_revoke_method" "$revoke_url" "$tok_admin" "")"
  if [[ "$code" == "200" || "$code" == "201" || "$code" == "204" ]]; then
    revoked=1
    pass "TC-REGA-109/110 revoke SIMULATION_ENGINEER from $gov_target_user ok (http=$code)"
  else
    fail "TC-REGA-110 revoke SIMULATION_ENGINEER expected 200/201/204, got http=${code:-none} body=$(body_snippet)"
  fi

  if [[ -n "$post_tok" ]]; then
    for ep in "/api/simulation/models/built-in" "/api/simulation/tasks"; do
      code="$(api GET "$core_url$ep" "$post_tok")"
      if [[ "$code" == "403" && "$(bget simulationErrorCode)" == "SIM-403-001" ]]; then
        pass "TC-REGA-110 revoked old JWT GET $ep -> 403 SIM-403-001"
      else
        fail "TC-REGA-110 revoked old JWT GET $ep expected 403 SIM-403-001, got http=${code:-none} simulationErrorCode=$(bget simulationErrorCode)"
      fi
    done
  else
    fail "TC-REGA-110 blocked: no post-grant JWT captured for $gov_target_user"
  fi

  if [[ -n "$gov_foreign_id" ]]; then
    local foreign_url="${gov_grant_url//\{userId\}/$gov_foreign_id}"
    code="$(api_to "$gov_grant_method" "$foreign_url" "$tok_admin" "")"
    if [[ "$code" == "403" && "$(bget simulationErrorCode)" == "SIM-403-002" ]]; then
      pass "TC-REGA-111 cross-tenant grant -> 403 SIM-403-002"
    else
      fail "TC-REGA-111 cross-tenant grant expected 403 SIM-403-002, got http=${code:-none} simulationErrorCode=$(bget simulationErrorCode)"
    fi
  else
    fail "TC-REGA-111 cross-tenant denial not verified: set REGA_S3_GOV_FOREIGN_USER_ID to a tenant-b user id"
  fi

  audit_urls="$core_url/api/admin/audit-logs?pageSize=200
$core_url/api/admin/audits?pageSize=200
$core_url/api/audit-logs?pageSize=200
$core_url/api/audits?pageSize=200"
  cnt=""
  while IFS= read -r au; do
    [[ -z "$au" ]] && continue
    code="$(api GET "$au" "$tok_admin")"
    if [[ "$code" == "200" ]]; then
      checked=1
      cnt="$(python3 - "$body_file" "$target_id" "$gov_target_user" <<'PY'
import json, sys
uid, uname = sys.argv[2], sys.argv[3]
try:
    d = json.load(open(sys.argv[1]))
except Exception:
    print("0"); raise SystemExit(0)
items = d if isinstance(d, list) else (d.get("items") or d.get("data") or d.get("content") or d.get("records") or [])
cnt = 0
for it in items:
    raw = json.dumps(it, ensure_ascii=False)
    if (uid and uid in raw) or (uname and uname in raw):
        low = raw.lower()
        if "simulation_engineer" in low or "role" in low:
            cnt += 1
print(cnt)
PY
)"
      break
    fi
  done <<< "$audit_urls"
  if (( ! checked )); then
    fail "TC-REGA-110 audit query unavailable on default endpoints (set REGA_AUDIT_URL)"
  elif [[ "$cnt" =~ ^[0-9]+$ ]] && (( cnt >= 2 )); then
    pass "TC-REGA-110 audit records for grant+revoke >= 2 (count=$cnt)"
  else
    fail "TC-REGA-110 audit records expected >= 2 for $gov_target_user, got '${cnt:-none}'"
  fi
  record_exit "B-S3-8" "$(( failures > base ? 1 : 0 ))"
}

group_b_s3_9() {
  section "B-S3-9 挂账项 2 与干净卷复现（TC-REGA-112 ~ TC-REGA-113）"
  local base="$failures" i lf rc xinfra
  xinfra="$repo_root/script/xinfra.sh"
  if [[ ! -f "$xinfra" ]]; then
    fail "TC-REGA-112 script/xinfra.sh missing: $xinfra"
    record_exit "B-S3-9" 1
    return
  fi
  for i in 1 2; do
    lf="$log_dir/xinfra-seed-$i-$stamp.log"
    bash "$xinfra" seed > "$lf" 2>&1
    rc=$?
    if [[ "$rc" == "0" ]]; then
      pass "TC-REGA-112 xinfra.sh seed #$i exit 0 (log=$lf)"
    else
      fail "TC-REGA-112 xinfra.sh seed #$i exit $rc (log=$lf)"
    fi
  done
  chk_edge_tables "TC-REGA-112" "$edge_tables_expected"

  if [[ "${REGA_S3_CLEAN_VOLUME:-0}" == "1" ]]; then
    lf="$log_dir/clean-volume-$stamp.log"
    bash "$xinfra" reset --up --seed > "$lf" 2>&1
    rc=$?
    if [[ "$rc" == "0" ]]; then
      pass "TC-REGA-113 xinfra.sh reset --up --seed exit 0 (log=$lf)"
    else
      fail "TC-REGA-113 xinfra.sh reset --up --seed exit $rc (log=$lf)"
    fi
    lf="$log_dir/clean-volume-up-$stamp.log"
    bash "$repo_root/script/xcontainers.sh" up > "$lf" 2>&1
    rc=$?
    if [[ "$rc" == "0" ]]; then
      pass "TC-REGA-113 xcontainers.sh up exit 0 (log=$lf)"
    else
      fail "TC-REGA-113 xcontainers.sh up exit $rc (log=$lf)"
    fi
    chk_edge_tables "TC-REGA-113" "$edge_tables_expected"
  else
    fail "TC-REGA-113 clean-volume reproduction not executed: set REGA_S3_CLEAN_VOLUME=1 to run 'xinfra.sh reset --up --seed' + 'xcontainers.sh up'"
  fi
  record_exit "B-S3-9" "$(( failures > base ? 1 : 0 ))"
}

group_b_s3_10() {
  section "B-S3-10 原链路隔离（TC-REGA-114）"
  local base="$failures" code stats new_dev removed_dev stats_sim new_sim rc lf
  local alarms_before="$tmp_dir/b10-before.json" alarms_after="$tmp_dir/b10-after.json"
  login_as "B-S3-10" "$tenant_user" "$tenant_pass" tok_tenant || {
    record_exit "B-S3-10" 1
    return
  }
  login_as "B-S3-10" "$sim_user" "$sim_pass" tok_sim SIMULATION_ENGINEER || {
    record_exit "B-S3-10" 1
    return
  }
  code="$(fetch_to "$core_url/api/alarms?pageSize=1000&page=0" "$tok_tenant" "$alarms_before")"
  if [[ "$code" != "200" ]]; then
    fail "TC-REGA-114 pre-task GET /api/alarms expected 200, got ${code:-none}"
    record_exit "B-S3-10" 1
    return
  fi
  if instantiate "TC-REGA-114" IEEE_14 model14_iso; then
    if submit_task "TC-REGA-114" "$tok_sim" "{\"name\":\"s3-iso-$stamp\",\"taskType\":\"LOAD_FLOW\",\"modelId\":\"$model14_iso\",\"parameters\":{\"mode\":\"AC\",\"branchLoadingLimitPercent\":50.0}}"; then
      wait_task "TC-REGA-114" "$TASK_ID" "$tok_sim" 60 >/dev/null
    fi
    code="$(fetch_to "$core_url/api/alarms?pageSize=1000&page=0" "$tok_tenant" "$alarms_after")"
    stats="$(alarm_stats device "$alarms_before" "$alarms_after")"
    new_dev="$(printf '%s' "$stats" | cut -f1)"
    removed_dev="$(printf '%s' "$stats" | cut -f2)"
    if [[ "$code" == "200" && "$new_dev" == "0" && "$removed_dev" == "0" ]]; then
      pass "TC-REGA-114 device alarms unchanged by simulation overload (new=0 removed=0)"
    else
      fail "TC-REGA-114 device alarm isolation broken (new='${new_dev:-none}' removed='${removed_dev:-none}' http=${code:-none})"
    fi
    stats_sim="$(alarm_stats all "$alarms_before" "$alarms_after")"
    new_sim="$(printf '%s' "$stats_sim" | cut -f1)"
    if [[ "$new_sim" =~ ^[0-9]+$ ]] && (( new_sim > 0 )); then
      pass "TC-REGA-114 simulation overload still produced $new_sim new alarm(s)"
    else
      fail "TC-REGA-114 simulation overload produced no new alarms (got '${new_sim:-none}')"
    fi
  fi
  if [[ ! -f "$scenarios_py" ]]; then
    fail "TC-REGA-114 script/deploy/scenarios.py missing: $scenarios_py"
  else
    lf="$log_dir/scenarios-alarm-$stamp.log"
    CORE_URL="$core_url" HTTP_TRANSPORT_URL="$http_transport_url" python3 "$scenarios_py" alarm > "$lf" 2>&1
    rc=$?
    if [[ "$rc" == "0" ]] && grep -q 'all checks passed' "$lf" 2>/dev/null; then
      pass "TC-REGA-114 scenarios.py alarm exit 0 (all checks passed, log=$lf)"
    else
      fail "TC-REGA-114 scenarios.py alarm exit $rc or missing 'all checks passed' (log=$lf)"
    fi
  fi
  record_exit "B-S3-10" "$(( failures > base ? 1 : 0 ))"
}

group_b_s3_11() {
  section "B-S3-11 EC1 冒烟升级（TC-REGA-115 ~ TC-REGA-116）"
  local base="$failures"
  chk_smoke_runs "TC-REGA-115/116" "$smoke_runs"
  record_exit "B-S3-11" "$(( failures > base ? 1 : 0 ))"
}

group_b_s3_12() {
  section "B-S3-12 终验汇总（TC-REGA-117 ~ TC-REGA-121）"
  local base="$failures"
  chk_smoke_runs "TC-REGA-117 EC1" "$smoke_runs"
  chk_ha_kill_round "TC-REGA-117 HA" 1 || true
  chk_degraded_isolation "TC-REGA-117 degraded"
  chk_edge_tables "TC-REGA-117 edge" "$edge_tables_expected"
  chk_memory_no_oom "TC-REGA-118"
  chk_deliverables "TC-REGA-119"
  chk_build_boundary "TC-REGA-120"
  chk_smoke_runs "TC-REGA-121 self-heal" 1
  record_exit "B-S3-12" "$(( failures > base ? 1 : 0 ))"
}

main() {
  echo "== SConnect 4.4.4 Sprint 3 regression (tester-reg-a) group=$group"
  echo "   core=$core_url frontend=$frontend_url transport-http=$http_transport_url edge=$edge_url"
  echo "   log=$log_file exit-codes=$exit_file"
  case "$group" in
    B-S3-1) group_b_s3_1 ;;
    B-S3-2) group_b_s3_2 ;;
    B-S3-3) group_b_s3_3 ;;
    B-S3-4) group_b_s3_4 ;;
    B-S3-5) group_b_s3_5 ;;
    B-S3-6) group_b_s3_6 ;;
    B-S3-7) group_b_s3_7 ;;
    B-S3-8) group_b_s3_8 ;;
    B-S3-9) group_b_s3_9 ;;
    B-S3-10) group_b_s3_10 ;;
    B-S3-11) group_b_s3_11 ;;
    B-S3-12) group_b_s3_12 ;;
    all)
      group_b_s3_1
      group_b_s3_2
      group_b_s3_3
      group_b_s3_4
      group_b_s3_5
      group_b_s3_6
      group_b_s3_7
      group_b_s3_8
      group_b_s3_9
      group_b_s3_10
      group_b_s3_11
      group_b_s3_12
      ;;
  esac
  echo
  if (( failures > 0 )); then
    echo "rega-sprint3: $failures check(s) failed (group=$group):"
    for item in "${failed_items[@]}"; do
      echo "  - $item"
    done
    echo "rega-sprint3: exit 1 (pipeline blocked)"
    return 1
  fi
  echo "rega-sprint3: all checks passed (group=$group)"
  return 0
}

main 2>&1 | tee "$log_file"
rc="${PIPESTATUS[0]}"
exit "$rc"
