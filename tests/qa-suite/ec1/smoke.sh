#!/usr/bin/env bash
# EC1 准入冒烟门禁（SConnect 4.4.2 / Sprint 1 PBI-06；tester-reg-a 落盘）
#
#   tests/qa-suite/ec1/smoke.sh                  # 完整模式：E-1 ~ E-9 真实阻断断言
#   tests/qa-suite/ec1/smoke.sh --fixtures-only  # 仅严格校验 10 项 IEEE 夹具（缺失即 FAIL + exit 1）
#
# 完整模式断言（docs/02-requirements/sprint1-backlog.md §4.3）：
#   E-1 服务/容器健康：core /actuator/health=UP、connectivity HTTP 传输 health、
#       simulation-service 健康（EC1_SIM_HEALTH_URL 或 docker 容器健康）、镜像非 latest
#   E-2 既有基线：10 项 IEEE 夹具 + core health + tenant@sconnect.org 登录 + webconsole 200
#   E-3 SIMULATION_ENGINEER 登录（EC1_SIM_USER / EC1_SIM_PASSWORD），JWT payload 含该角色
#   E-4 GET /api/simulation/models/built-in -> 200，含 IEEE_14/30/118（busCount 14/30/118）
#   E-5 POST /api/simulation/models/built-in/IEEE_14/instantiate -> 201，sourceType=BUILT_IN，id=UUID
#   E-6 POST /api/simulation/tasks（LOAD_FLOW / AC / modelId）-> 202，轮询至 SUCCEEDED（≤60s）
#   E-7 GET /api/simulation/tasks/{taskId}/result -> 200，totalLossMw=13.393272±1e-4，
#       busCount=14、branchCount=20
#   E-8 CUSTOMER_USER 直调 GET /api/simulation/models/built-in -> 403 + SIM-403-001
#   E-9 汇总失败项与失败数，wall-clock ≤ 180s，任一失败 exit 1 阻断流水线
#
# 退出码：全部通过 -> 0；任一断言失败 / 夹具缺失 -> 1。
# 临时文件：响应体写入 ${TMPDIR:-/tmp} 并在退出时清理，不在仓库目录留临时文件。
#
# 环境变量（全部可覆盖，带默认值）：
#   EC1_CORE_URL              core 基地址                    默认 http://localhost:28280
#   EC1_FRONTEND_URL          webconsole 基地址              默认 http://localhost:28200
#   EC1_HTTP_TRANSPORT_URL    connectivity HTTP 传输基地址   默认 http://localhost:28281
#   EC1_TENANT_USER           租户管理员账号                 默认 tenant@sconnect.org
#   EC1_TENANT_PASSWORD       租户管理员口令                 默认 tenant
#   EC1_SIM_USER              SIMULATION_ENGINEER 账号       默认 simulation@sconnect.org
#   EC1_SIM_PASSWORD          SIMULATION_ENGINEER 口令       默认 simulation
#   EC1_CUSTOMER_USER         CUSTOMER_USER 账号             默认 customer@sconnect.org
#   EC1_CUSTOMER_PASSWORD     CUSTOMER_USER 口令             默认 customer
#   EC1_SIM_HEALTH_URL        simulation-service health URL  默认空（未设置时回退 docker 容器健康检查）
#   EC1_IEEE_FIXTURES_DIR     夹具目录覆盖（可选）           默认 $repo/tests/qa-suite/regression-powsybl/ieee
set -uo pipefail

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../.." && pwd)"
core_url="${EC1_CORE_URL:-http://localhost:28280}"
frontend_url="${EC1_FRONTEND_URL:-http://localhost:28200}"
http_transport_url="${EC1_HTTP_TRANSPORT_URL:-http://localhost:28281}"
tenant_user="${EC1_TENANT_USER:-tenant@sconnect.org}"
tenant_password="${EC1_TENANT_PASSWORD:-tenant}"
sim_user="${EC1_SIM_USER:-simulation@sconnect.org}"
sim_password="${EC1_SIM_PASSWORD:-simulation}"
customer_user="${EC1_CUSTOMER_USER:-customer@sconnect.org}"
customer_password="${EC1_CUSTOMER_PASSWORD:-customer}"
sim_health_url="${EC1_SIM_HEALTH_URL:-}"
ieee_dir="${EC1_IEEE_FIXTURES_DIR:-$repo_root/tests/qa-suite/regression-powsybl/ieee}"

fixtures_only=0
case "${1:-}" in
  --fixtures-only) fixtures_only=1 ;;
  -h|--help)
    sed -n '2,35p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//'
    exit 0
    ;;
  "") ;;
  *)
    echo "smoke.sh: unknown argument: $1" >&2
    exit 2
    ;;
esac

start_s="$(date +%s)"
failures=0
failed_items=()
pass() { printf '  [ok]   %s\n' "$1"; }
fail() {
  printf '  [FAIL] %s\n' "$1"
  failures=$((failures + 1))
  failed_items+=("$1")
}
note() { printf '  [note] %s\n' "$1"; }

tmp_root="${TMPDIR:-/tmp}"
body_file="$(mktemp "${tmp_root%/}/ec1-smoke-body.XXXXXX" 2>/dev/null || true)"
if [[ -z "$body_file" ]]; then
  body_file="${tmp_root%/}/ec1-smoke-body.$$"
  : > "$body_file"
fi
cleanup() { rm -f "$body_file" 2>/dev/null || true; }
trap cleanup EXIT

have() { command -v "$1" >/dev/null 2>&1; }

# curl 统一超时：--connect-timeout 3 --max-time 10
http_code() {
  curl -s -o /dev/null -w '%{http_code}' --connect-timeout 3 --max-time 10 "$@" 2>/dev/null || true
}

# api <method> <url> [token] [json-body] -> 打印 HTTP 状态码；响应体写 $body_file
# 鉴权头同时携带 X-Authorization 与 Authorization（兼容既有客户端与契约 BearerAuth）。
api() {
  local method="$1" url="$2" tok="${3:-}" data="${4:-}"
  local args=(-s --connect-timeout 3 --max-time 10 -o "$body_file" -w '%{http_code}' -X "$method" "$url")
  if [[ -n "$tok" ]]; then
    args+=(-H "X-Authorization: Bearer $tok" -H "Authorization: Bearer $tok")
  fi
  if [[ -n "$data" ]]; then
    args+=(-H 'Content-Type: application/json' -d "$data")
  fi
  curl "${args[@]}" 2>/dev/null || true
}

json_escape() {
  if have python3; then
    python3 -c 'import json,sys;print(json.dumps(sys.argv[1]))' "$1"
  else
    printf '"%s"' "$(printf '%s' "$1" | sed 's/\\/\\\\/g; s/"/\\"/g')"
  fi
}

# jget <dotted.path>（从 stdin 读 JSON）；优先 python3，无 python3 时回退轻量正则提取顶层字段
jget() {
  local path="$1"
  if have python3; then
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
  else
    local raw
    raw="$(cat)"
    if [[ "$path" == *.* ]]; then
      printf '%s' "$raw" | grep -o "\"${path##*.}\"[[:space:]]*:[[:space:]]*\(\"[^\"]*\"\|[^,}]*\)" 2>/dev/null \
        | head -n1 | sed 's/^[^:]*:[[:space:]]*//; s/^"//; s/"$//'
    else
      printf '%s' "$raw" | grep -o "\"$path\"[[:space:]]*:[[:space:]]*\(\"[^\"]*\"\|[^,}]*\)" 2>/dev/null \
        | head -n1 | sed 's/^[^:]*:[[:space:]]*//; s/^"//; s/"$//'
    fi
  fi
}

bget() { jget "$1" < "$body_file"; }

approx() { # $1 actual, $2 expected, 容差 1e-4（绝对或相对）
  if have python3; then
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
  else
    awk -v a="$1" -v b="$2" 'BEGIN{
      d = a - b; if (d < 0) d = -d;
      r = (b < 0 ? -b : b);
      if (d <= 1e-4 || (r > 0 && d / r <= 1e-4)) print "yes"; else print "no"
    }'
  fi
}

is_uuid() {
  printf '%s' "$1" | grep -Eq '^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$'
}

jwt_payload_json() { # $1 = JWT；Base64URL 解码 payload；优先 python3，回退 base64
  local jwt="$1" payload
  payload="${jwt#*.}"
  payload="${payload%%.*}"
  if have python3; then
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
  else
    local padded="$payload"
    while (( ${#padded} % 4 != 0 )); do padded="${padded}="; done
    printf '%s' "$padded" | tr '_-' '/+' | base64 -d 2>/dev/null
  fi
}

body_snippet() {
  local raw
  raw="$(cat "$body_file" 2>/dev/null | tr '\n' ' ')"
  if (( ${#raw} > 180 )); then
    printf '%s...' "${raw:0:180}"
  else
    printf '%s' "$raw"
  fi
}

fixture_names=(
  manifest.json
  ieee14cdf.txt
  ieee30cdf.txt
  ieee118cdf.txt
  ieee14-ac-baseline.json
  ieee14-dc-baseline.json
  ieee30-ac-baseline.json
  ieee30-dc-baseline.json
  ieee118-ac-baseline.json
  ieee118-dc-baseline.json
)

# 夹具校验为严格阻断：目录缺失或任意 1 项缺失均 [FAIL]（--fixtures-only 与完整模式同口径）
check_fixtures() {
  local label="$1" name
  if [[ ! -d "$ieee_dir" ]]; then
    fail "$label IEEE fixtures directory missing: $ieee_dir"
    return
  fi
  for name in "${fixture_names[@]}"; do
    if [[ -f "$ieee_dir/$name" ]]; then
      pass "$label fixture present: $name"
    else
      fail "$label fixture missing: $ieee_dir/$name"
    fi
  done
}

if (( fixtures_only )); then
  echo "== IEEE fixtures (strict, 10 files)"
  check_fixtures "fixtures"
  echo
  if (( failures > 0 )); then
    echo "ec1-smoke: $failures check(s) failed (fixtures-only):"
    for item in "${failed_items[@]}"; do
      echo "  - $item"
    done
    exit 1
  fi
  echo "ec1-smoke: fixtures ok (10/10)"
  exit 0
fi

echo "== EC1 smoke gate (full mode E-1 ~ E-9)"
echo "   core=$core_url frontend=$frontend_url transport-http=$http_transport_url"
echo

# ---------------------------------------------------------------------------
# E-1 环境与镜像
# ---------------------------------------------------------------------------
echo "== E-1 service/container health and image tags"
code="$(api GET "$core_url/actuator/health" "")"
status="$(bget status)"
if [[ "$code" == "200" && "$status" == "UP" ]]; then
  pass "E-1 core health 200 UP ($core_url/actuator/health)"
else
  fail "E-1 core health expected 200 UP, got http=${code:-none} status=${status:-none}"
fi

code="$(http_code "$http_transport_url/actuator/health")"
if [[ "$code" == "200" ]]; then
  pass "E-1 connectivity HTTP transport health 200 ($http_transport_url/actuator/health)"
else
  fail "E-1 connectivity HTTP transport health expected 200, got ${code:-none} ($http_transport_url/actuator/health)"
fi

# simulation-service 健康：优先 EC1_SIM_HEALTH_URL；未提供则回退 docker 容器健康（若 docker 可用）
if [[ -n "$sim_health_url" ]]; then
  code="$(api GET "$sim_health_url" "")"
  status="$(bget status)"
  if [[ "$code" == "200" && "$status" == "UP" ]]; then
    pass "E-1 simulation-service health 200 UP ($sim_health_url)"
  else
    fail "E-1 simulation-service health expected 200 UP at $sim_health_url, got http=${code:-none} status=${status:-none}"
  fi
elif have docker && docker info >/dev/null 2>&1; then
  sim_cid="$(docker ps --format '{{.Names}}\t{{.Label "com.docker.compose.service"}}' 2>/dev/null \
    | awk -F'\t' '$2 == "simulation-service" {print $1; exit}')"
  if [[ -z "$sim_cid" ]]; then
    sim_cid="$(docker ps --format '{{.Names}}' 2>/dev/null | grep -i 'simulation' | head -n1 || true)"
  fi
  if [[ -z "$sim_cid" ]]; then
    fail "E-1 simulation-service container not found (docker ps; set EC1_SIM_HEALTH_URL to probe HTTP health instead)"
  else
    sim_state="$(docker inspect --format '{{if .State.Health}}{{.State.Health.Status}}{{else}}{{.State.Status}}{{end}}' "$sim_cid" 2>/dev/null || true)"
    if [[ "$sim_state" == "healthy" || "$sim_state" == "running" ]]; then
      pass "E-1 simulation-service container $sim_cid state=$sim_state"
    else
      fail "E-1 simulation-service container $sim_cid not healthy (state=${sim_state:-none})"
    fi
  fi
else
  fail "E-1 simulation-service health not observable: set EC1_SIM_HEALTH_URL (e.g. http://localhost:28193/actuator/health) or ensure the docker daemon is reachable"
fi

# 镜像 Tag 非 latest（若 docker 可用）；docker 不可用时输出明确可观测方式说明
if have docker && docker info >/dev/null 2>&1; then
  images="$(docker ps --format '{{.Image}}' 2>/dev/null || true)"
  if [[ -z "$images" ]]; then
    fail "E-1 no running containers found via docker ps; cannot verify non-latest image tags"
  else
    bad_images="$(printf '%s\n' "$images" | awk '{
      last = $0;
      sub(/^.*\//, "", last);
      if (last !~ /:/ || last ~ /:latest$/) print $0;
    }')"
    if [[ -z "$bad_images" ]]; then
      pass "E-1 running container images all tagged (no :latest)"
    else
      fail "E-1 container image tag is latest/untagged: $(printf '%s' "$bad_images" | tr '\n' ' ')"
    fi
    if printf '%s\n' "$images" | grep -Eq '^sconnect/simulation:[^[:space:]]+$' \
      && ! printf '%s\n' "$images" | grep -Eq '^sconnect/simulation:latest$'; then
      pass "E-1 sconnect/simulation image present with non-latest tag"
    else
      fail "E-1 sconnect/simulation:<version> (non-latest) image not found among running containers"
    fi
  fi
else
  note "E-1 docker CLI/daemon unavailable: image tag check not executable here; on deployment host run: docker ps --format '{{.Image}}' and assert sconnect/simulation:<version> without :latest"
fi

# ---------------------------------------------------------------------------
# E-2 既有基线断言
# ---------------------------------------------------------------------------
echo
echo "== E-2 existing baseline (IEEE fixtures + core health + tenant login + webconsole)"
check_fixtures "E-2"

code="$(api GET "$core_url/actuator/health" "")"
status="$(bget status)"
if [[ "$code" == "200" && "$status" == "UP" ]]; then
  pass "E-2 core health 200 UP"
else
  fail "E-2 core health expected 200 UP, got http=${code:-none} status=${status:-none}"
fi

login_body="{\"username\":$(json_escape "$tenant_user"),\"password\":$(json_escape "$tenant_password")}"
code="$(api POST "$core_url/api/auth/login" "" "$login_body")"
tenant_token="$(bget token)"
if [[ "$code" == "200" && -n "$tenant_token" ]]; then
  pass "E-2 tenant login 200 with token ($tenant_user)"
else
  fail "E-2 tenant login ($tenant_user) expected 200+token, got http=${code:-none}"
fi

code="$(http_code "$frontend_url/")"
if [[ "$code" == "200" ]]; then
  pass "E-2 webconsole 200 ($frontend_url/)"
else
  fail "E-2 webconsole expected 200, got ${code:-none} ($frontend_url/)"
fi

# ---------------------------------------------------------------------------
# E-3 SIMULATION_ENGINEER 登录与 JWT payload 角色校验
# ---------------------------------------------------------------------------
echo
echo "== E-3 SIMULATION_ENGINEER login"
sim_token=""
login_body="{\"username\":$(json_escape "$sim_user"),\"password\":$(json_escape "$sim_password")}"
code="$(api POST "$core_url/api/auth/login" "" "$login_body")"
sim_token="$(bget token)"
if [[ "$code" != "200" || -z "$sim_token" ]]; then
  fail "E-3 SIMULATION_ENGINEER login ($sim_user) expected 200+token, got http=${code:-none}"
  sim_token=""
elif ! printf '%s' "$sim_token" | grep -Eq '^[^.]+\.[^.]+\.[^.]+$'; then
  fail "E-3 login response token is not a 3-segment JWT"
  sim_token=""
else
  payload_json="$(jwt_payload_json "$sim_token" 2>/dev/null || true)"
  if [[ -z "$payload_json" ]]; then
    fail "E-3 JWT payload decode failed (token is not decodable Base64URL JSON)"
    sim_token=""
  elif printf '%s' "$payload_json" | grep -q 'SIMULATION_ENGINEER'; then
    pass "E-3 SIMULATION_ENGINEER login ok, JWT payload contains SIMULATION_ENGINEER"
  else
    fail "E-3 JWT payload missing SIMULATION_ENGINEER role (payload=${payload_json:0:180})"
    sim_token=""
  fi
fi

# ---------------------------------------------------------------------------
# E-4 内置算例列表
# ---------------------------------------------------------------------------
echo
echo "== E-4 built-in models"
if [[ -z "$sim_token" ]]; then
  fail "E-4 blocked: SIMULATION_ENGINEER token unavailable"
else
  code="$(api GET "$core_url/api/simulation/models/built-in" "$sim_token")"
  if [[ "$code" != "200" ]]; then
    fail "E-4 GET /api/simulation/models/built-in expected 200, got http=${code:-none} body=$(body_snippet)"
  elif have python3; then
    builtin_problem="$(python3 - "$body_file" <<'PY'
import json, sys
expected = {"IEEE_14": 14, "IEEE_30": 30, "IEEE_118": 118}
try:
    data = json.load(open(sys.argv[1]))
except Exception as exc:
    print("invalid-json: %s" % exc)
    raise SystemExit(0)
items = data if isinstance(data, list) else (data.get("items") or data.get("content") or [])
found = {}
for item in items:
    if isinstance(item, dict):
        code = item.get("caseCode") or item.get("code") or item.get("id")
        if code:
            found[code] = item.get("busCount")
problems = []
for code, bus in expected.items():
    if code not in found:
        problems.append("%s missing" % code)
    elif found[code] != bus:
        problems.append("%s busCount expected %s got %s" % (code, bus, found[code]))
print("; ".join(problems))
PY
)"
    if [[ -z "$builtin_problem" ]]; then
      pass "E-4 built-in list 200 with IEEE_14(14), IEEE_30(30), IEEE_118(118)"
    else
      fail "E-4 built-in list invalid: $builtin_problem"
    fi
  else
    builtin_ok=1
    for pair in IEEE_14:14 IEEE_30:30 IEEE_118:118; do
      case_code="${pair%%:*}"
      bus="${pair#*:}"
      if ! grep -Eq "\"caseCode\"[[:space:]]*:[[:space:]]*\"$case_code\"[^}]*\"busCount\"[[:space:]]*:[[:space:]]*$bus([^0-9]|$)" "$body_file" 2>/dev/null; then
        builtin_ok=0
        fail "E-4 built-in list missing/invalid $case_code busCount=$bus (python3 unavailable, regex fallback)"
      fi
    done
    if (( builtin_ok )); then
      pass "E-4 built-in list 200 with IEEE_14(14), IEEE_30(30), IEEE_118(118)"
    fi
  fi
fi

# ---------------------------------------------------------------------------
# E-5 实例化 IEEE_14
# ---------------------------------------------------------------------------
echo
echo "== E-5 instantiate IEEE_14"
model_id=""
if [[ -z "$sim_token" ]]; then
  fail "E-5 blocked: SIMULATION_ENGINEER token unavailable"
else
  code="$(api POST "$core_url/api/simulation/models/built-in/IEEE_14/instantiate" "$sim_token" "")"
  source_type="$(bget sourceType)"
  model_id="$(bget id)"
  if [[ "$code" != "201" ]]; then
    fail "E-5 instantiate expected 201, got http=${code:-none} body=$(body_snippet)"
    model_id=""
  elif [[ "$source_type" != "BUILT_IN" ]]; then
    fail "E-5 instantiate sourceType expected BUILT_IN, got '${source_type:-none}'"
    model_id=""
  elif ! is_uuid "$model_id"; then
    fail "E-5 instantiate id expected UUID, got '${model_id:-none}'"
    model_id=""
  else
    pass "E-5 instantiate IEEE_14 -> 201 sourceType=BUILT_IN modelId=$model_id"
  fi
fi

# ---------------------------------------------------------------------------
# E-6 提交 AC 潮流任务并轮询至 SUCCEEDED
# ---------------------------------------------------------------------------
echo
echo "== E-6 LOAD_FLOW AC task to SUCCEEDED (<= 60s)"
task_id=""
task_status=""
if [[ -z "$sim_token" || -z "$model_id" ]]; then
  fail "E-6 blocked: SIMULATION_ENGINEER token or modelId unavailable"
else
  task_name="ec1-ieee14-ac-$(date +%Y%m%d%H%M%S)"
  task_body="{\"name\":\"$task_name\",\"taskType\":\"LOAD_FLOW\",\"modelId\":\"$model_id\",\"parameters\":{\"mode\":\"AC\"}}"
  code="$(api POST "$core_url/api/simulation/tasks" "$sim_token" "$task_body")"
  task_id="$(bget id)"
  if [[ "$code" != "202" || -z "$task_id" ]]; then
    fail "E-6 POST /api/simulation/tasks expected 202+id, got http=${code:-none} body=$(body_snippet)"
    task_id=""
  else
    pass "E-6 task accepted 202 taskId=$task_id"
    deadline=$(( $(date +%s) + 60 ))
    while :; do
      code="$(api GET "$core_url/api/simulation/tasks/$task_id" "$sim_token")"
      task_status="$(bget status)"
      case "$task_status" in
        SUCCEEDED)
          pass "E-6 task reached terminal SUCCEEDED (taskId=$task_id)"
          break
          ;;
        FAILED|CANCELLED|TIMEOUT)
          fail "E-6 task reached terminal $task_status (expected SUCCEEDED) body=$(body_snippet)"
          task_id=""
          break
          ;;
      esac
      if (( $(date +%s) >= deadline )); then
        fail "E-6 task not SUCCEEDED within 60s (last status=${task_status:-none}, http=${code:-none})"
        task_id=""
        break
      fi
      sleep 1
    done
  fi
fi

# ---------------------------------------------------------------------------
# E-7 结果与数值基线
# ---------------------------------------------------------------------------
echo
echo "== E-7 result baseline (totalLossMw=13.393272 ± 1e-4)"
if [[ -z "$sim_token" || -z "$task_id" ]]; then
  fail "E-7 blocked: taskId unavailable or task not SUCCEEDED"
else
  code="$(api GET "$core_url/api/simulation/tasks/$task_id/result" "$sim_token")"
  if [[ "$code" != "200" ]]; then
    fail "E-7 GET task result expected 200, got http=${code:-none} body=$(body_snippet)"
  else
    loss=""
    bus_count=""
    branch_count=""
    if have python3; then
      metrics="$(python3 - "$body_file" <<'PY'
import json, sys
try:
    d = json.load(open(sys.argv[1]))
except Exception as exc:
    print("ERR\tinvalid-json\t%s" % exc)
    raise SystemExit(0)
lf = d.get("loadFlow") or {}
summary = lf.get("summary") or d.get("summary") or {}
def val(x):
    return "" if x is None else str(x)
print("\t".join([val(summary.get("totalLossMw")), val(summary.get("busCount")), val(summary.get("branchCount"))]))
PY
)"
      loss="$(printf '%s' "$metrics" | cut -f1)"
      bus_count="$(printf '%s' "$metrics" | cut -f2)"
      branch_count="$(printf '%s' "$metrics" | cut -f3)"
    else
      loss="$(grep -o '"totalLossMw"[[:space:]]*:[[:space:]]*[^,}]*' "$body_file" 2>/dev/null | head -n1 | sed 's/.*:[[:space:]]*//')"
      bus_count="$(grep -o '"busCount"[[:space:]]*:[[:space:]]*[0-9]*' "$body_file" 2>/dev/null | head -n1 | sed 's/.*:[[:space:]]*//')"
      branch_count="$(grep -o '"branchCount"[[:space:]]*:[[:space:]]*[0-9]*' "$body_file" 2>/dev/null | head -n1 | sed 's/.*:[[:space:]]*//')"
    fi
    expected_loss="13.393272"
    loss_ok="$(approx "$loss" "$expected_loss")"
    if [[ -n "$loss" && "$loss_ok" == "yes" ]]; then
      pass "E-7 loadFlow.summary.totalLossMw=$loss (expected $expected_loss ± 1e-4)"
    else
      fail "E-7 loadFlow.summary.totalLossMw expected $expected_loss ± 1e-4, got '${loss:-none}'"
    fi
    if [[ "$bus_count" == "14" ]]; then
      pass "E-7 loadFlow.summary.busCount=14"
    else
      fail "E-7 loadFlow.summary.busCount expected 14, got '${bus_count:-none}'"
    fi
    if [[ "$branch_count" == "20" ]]; then
      pass "E-7 loadFlow.summary.branchCount=20"
    else
      fail "E-7 loadFlow.summary.branchCount expected 20, got '${branch_count:-none}'"
    fi
  fi
fi

# ---------------------------------------------------------------------------
# E-8 CUSTOMER_USER 越权负向
# ---------------------------------------------------------------------------
echo
echo "== E-8 CUSTOMER_USER denied on built-in models (403 + SIM-403-001)"
login_body="{\"username\":$(json_escape "$customer_user"),\"password\":$(json_escape "$customer_password")}"
code="$(api POST "$core_url/api/auth/login" "" "$login_body")"
customer_token="$(bget token)"
if [[ "$code" != "200" || -z "$customer_token" ]]; then
  fail "E-8 CUSTOMER_USER login ($customer_user) expected 200+token, got http=${code:-none}"
else
  code="$(api GET "$core_url/api/simulation/models/built-in" "$customer_token")"
  sim_err="$(bget simulationErrorCode)"
  if [[ "$code" == "403" && "$sim_err" == "SIM-403-001" ]]; then
    pass "E-8 CUSTOMER_USER GET built-in -> 403 SIM-403-001"
  else
    fail "E-8 CUSTOMER_USER expected 403 + SIM-403-001, got http=${code:-none} simulationErrorCode=${sim_err:-none} body=$(body_snippet)"
  fi
fi

# ---------------------------------------------------------------------------
# E-9 汇总与退出码
# ---------------------------------------------------------------------------
echo
echo "== E-9 summary and exit code"
elapsed=$(( $(date +%s) - start_s ))
if (( elapsed > 180 )); then
  fail "E-9 wall-clock ${elapsed}s exceeds 180s limit"
else
  pass "E-9 wall-clock ${elapsed}s <= 180s"
fi

echo
if (( failures > 0 )); then
  echo "ec1-smoke: $failures check(s) failed:"
  for item in "${failed_items[@]}"; do
    echo "  - $item"
  done
  echo "ec1-smoke: wall-clock ${elapsed}s, exit 1 (pipeline blocked)"
  exit 1
fi
echo "ec1-smoke: all checks passed (E-1 ~ E-9, wall-clock ${elapsed}s)"
exit 0
