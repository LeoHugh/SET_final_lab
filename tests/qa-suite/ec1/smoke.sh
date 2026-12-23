#!/usr/bin/env bash
# EC1 准入冒烟门禁（SConnect 4.4.3 / Sprint 2 升级；tester-reg-a 落盘）
#
#   tests/qa-suite/ec1/smoke.sh                  # 完整模式：E-1 ~ E-10 真实阻断断言
#   tests/qa-suite/ec1/smoke.sh --fixtures-only  # 仅严格校验 10 项 IEEE 夹具 + ec1-sample.xiidm
#
# 完整模式断言（templates/交付与度量模板集.md 第 2 节 / 手册表 2）：
#   E-1 core / simulation-service（含 KLU 自检）/ webconsole / connectivity / edge 健康；
#       docker 运行镜像含 sconnect/simulation:4.4.3 且无 :latest
#   E-2 10 项 IEEE 夹具 + ec1-sample.xiidm；tenant@sconnect.org 登录；webconsole 200；
#       SIMULATION_ENGINEER 登录（默认 sim@sconnect.org/simulation，EC1_SIM_USER/PASSWORD 覆盖）；
#       GET /api/simulation/models/built-in 含 IEEE_14/30/118；实例化 IEEE_14；
#       AC 潮流 totalLossMw=13.393272±1e-4；CUSTOMER_USER 403 + SIM-403-001
#   E-3 GET /internal/simulation/v1/engine（EC1_SIM_INTERNAL_URL + EC1_INTERNAL_TOKEN；
#       未提供则 [skip] 并以健康检查回退）：serviceVersion=4.4.3，features 5 字段全 true
#   E-4 POST /api/simulation/models 上传 ec1-sample.xiidm -> 201，sourceType=UPLOAD，sha256 一致
#   E-5 以上传模型提交 LOAD_FLOW/AC -> 202 至 SUCCEEDED，modelSourceType=UPLOAD
#   E-6 IEEE_30 实例化模型提交 N1_SECURITY_ANALYSIS（3 条 BRANCH 故障）-> 202 至 SUCCEEDED，
#       contingencyCount=3
#   E-7 generateDiagram=true 任务 -> GET .../diagram -> 200 + image/svg+xml，非空，无 <script
#   E-8 对已 SUCCEEDED 任务 POST .../cancel -> 409 + SIM-409-001（终态不回退）
#   E-9 branchLoadingLimitPercent=50.0 越限任务 -> SUCCEEDED，GET /api/alarms 新增告警数
#       等于 violations 长度且 > 0
#   E-10 汇总 PASS/FAIL 与总耗时（<=180s），全过 exit 0，否则 exit 1 阻断流水线
#
# 退出码：全部通过 -> 0；任一断言失败 / 夹具缺失 -> 1。
# 临时文件：响应体、SVG、告警快照写入 ${TMPDIR:-/tmp} 并在 EXIT trap 清理，不在仓库目录留临时文件。
#
# 环境变量（全部可覆盖，带默认值）：
#   EC1_CORE_URL              core 基地址                    默认 http://localhost:28280
#   EC1_FRONTEND_URL          webconsole 基地址              默认 http://localhost:28200
#   EC1_HTTP_TRANSPORT_URL    connectivity HTTP 传输基地址   默认 http://localhost:28281
#   EC1_EDGE_URL              edgeruntime 基地址             默认 http://localhost:28290
#   EC1_TENANT_USER/CUSTOMER_PASSWORD  租户管理员账号/口令   默认 tenant@sconnect.org / tenant
#   EC1_SIM_USER / EC1_SIM_PASSWORD    SIMULATION_ENGINEER   默认 sim@sconnect.org / simulation
#   EC1_CUSTOMER_USER / EC1_CUSTOMER_PASSWORD  CUSTOMER_USER  默认 customer@sconnect.org / customer
#   EC1_SIM_HEALTH_URL        simulation-service health URL  默认空（回退 docker 容器健康检查）
#   EC1_SIM_INTERNAL_URL      引擎内部端点基地址             默认空（E-3 标 skip 并健康检查回退）
#   EC1_INTERNAL_TOKEN        引擎内部令牌                   默认空（E-3 标 skip 并健康检查回退）
#   EC1_IEEE_FIXTURES_DIR     IEEE 夹具目录覆盖              默认 $repo/tests/qa-suite/regression-powsybl/ieee
#   EC1_SAMPLE_XIIDM          上传样本覆盖                   默认 $repo/tests/qa-suite/ec1/fixtures/ec1-sample.xiidm
set -uo pipefail

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../.." && pwd)"
core_url="${EC1_CORE_URL:-http://localhost:28280}"
frontend_url="${EC1_FRONTEND_URL:-http://localhost:28200}"
http_transport_url="${EC1_HTTP_TRANSPORT_URL:-http://localhost:28281}"
edge_url="${EC1_EDGE_URL:-http://localhost:28290}"
tenant_user="${EC1_TENANT_USER:-tenant@sconnect.org}"
tenant_password="${EC1_TENANT_PASSWORD:-tenant}"
sim_user="${EC1_SIM_USER:-sim@sconnect.org}"
sim_password="${EC1_SIM_PASSWORD:-simulation}"
customer_user="${EC1_CUSTOMER_USER:-customer@sconnect.org}"
customer_password="${EC1_CUSTOMER_PASSWORD:-customer}"
sim_health_url="${EC1_SIM_HEALTH_URL:-}"
sim_internal_url="${EC1_SIM_INTERNAL_URL:-}"
internal_token="${EC1_INTERNAL_TOKEN:-}"
ieee_dir="${EC1_IEEE_FIXTURES_DIR:-$repo_root/tests/qa-suite/regression-powsybl/ieee}"
sample_xiidm="${EC1_SAMPLE_XIIDM:-$repo_root/tests/qa-suite/ec1/fixtures/ec1-sample.xiidm}"

fixtures_only=0
case "${1:-}" in
  --fixtures-only) fixtures_only=1 ;;
  -h|--help)
    sed -n '2,42p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//'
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
skips=0
failed_items=()
pass() { printf '  [ok]   %s\n' "$1"; }
fail() {
  printf '  [FAIL] %s\n' "$1"
  failures=$((failures + 1))
  failed_items+=("$1")
}
skip() { printf '  [skip] %s\n' "$1"; skips=$((skips + 1)); }
note() { printf '  [note] %s\n' "$1"; }

have() { command -v "$1" >/dev/null 2>&1; }

tmp_root="${TMPDIR:-/tmp}"
tmp_file() {
  local name="$1" f
  f="$(mktemp "${tmp_root%/}/ec1-smoke-${name}.XXXXXX" 2>/dev/null || true)"
  if [[ -z "$f" ]]; then
    f="${tmp_root%/}/ec1-smoke-${name}.$$"
    : > "$f"
  fi
  printf '%s' "$f"
}
body_file="$(tmp_file body)"
diag_header_file="$(tmp_file diag.hdr)"
svg_file="$(tmp_file diagram.svg)"
alarms_before_file="$(tmp_file alarms-before.json)"
alarms_after_file="$(tmp_file alarms-after.json)"
cleanup() {
  rm -f "$body_file" "$diag_header_file" "$svg_file" "$alarms_before_file" "$alarms_after_file" 2>/dev/null || true
}
trap cleanup EXIT

http_code() {
  curl -s -o /dev/null -w '%{http_code}' --connect-timeout 3 --max-time 10 "$@" 2>/dev/null || true
}

# api_to <method> <url> [token] [json-body] [outfile] -> 打印 HTTP 状态码；响应体写 outfile
# 鉴权头同时携带 X-Authorization 与 Authorization（兼容既有客户端与契约 BearerAuth）。
api_to() {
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

json_escape() {
  if have python3; then
    python3 -c 'import json,sys;print(json.dumps(sys.argv[1]))' "$1"
  else
    printf '"%s"' "$(printf '%s' "$1" | sed 's/\\/\\\\/g; s/"/\\"/g')"
  fi
}

# jget <dotted.path>（从 stdin 读 JSON）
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
fget() { jget "$1" < "$2"; }
bget() { jget "$1" < "$body_file"; }

approx() {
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

jwt_payload_json() {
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

# KLU 自检：健康 JSON 中存在包含 klu 的组件/指标且状态为 UP/true
klu_selfcheck() { # $1 file
  if have python3; then
    python3 - "$1" <<'PY'
import json, sys
try:
    d = json.load(open(sys.argv[1]))
except Exception:
    print("no"); raise SystemExit(0)
def walk(o):
    if isinstance(o, dict):
        for k, v in o.items():
            if "klu" in str(k).lower():
                if isinstance(v, dict):
                    st = str(v.get("status") or v.get("state") or "").upper()
                    if st == "UP" or v.get("up") is True:
                        return True
                elif v is True or str(v).upper() == "UP":
                    return True
            if walk(v):
                return True
    elif isinstance(o, list):
        return any(walk(x) for x in o)
    return False
print("yes" if walk(d) else "no")
PY
  else
    if grep -qi 'klu' "$1" 2>/dev/null && grep -qi '"status"[[:space:]]*:[[:space:]]*"UP"' "$1" 2>/dev/null; then
      echo yes
    else
      echo no
    fi
  fi
}

login_code=""
login_token=""
do_login() { # $1 user, $2 pass
  local ub
  ub="{\"username\":$(json_escape "$1"),\"password\":$(json_escape "$2")}"
  login_code="$(api POST "$core_url/api/auth/login" "" "$ub")"
  login_token="$(bget token)"
}

poll_task() { # $1 taskId, $2 token, $3 timeoutSeconds -> 设置 TASK_STATUS
  local tid="$1" tok="$2" tmo="$3" st="" code="" deadline
  TASK_STATUS=""
  deadline=$(( $(date +%s) + tmo ))
  while :; do
    code="$(api GET "$core_url/api/simulation/tasks/$tid" "$tok")"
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

fetch_to() { # $1 url $2 token $3 outfile -> 打印 status code
  curl -s --connect-timeout 3 --max-time 10 -o "$3" -w '%{http_code}' \
    -H "X-Authorization: Bearer $2" -H "Authorization: Bearer $2" "$1" 2>/dev/null || true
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

# 夹具校验为严格阻断：10 项 IEEE 夹具 + ec1-sample.xiidm（存在且 1..5120 字节）
check_fixtures() {
  local label="$1" name sz
  if [[ ! -d "$ieee_dir" ]]; then
    fail "$label IEEE fixtures directory missing: $ieee_dir"
  else
    for name in "${fixture_names[@]}"; do
      if [[ -f "$ieee_dir/$name" ]]; then
        pass "$label fixture present: $name"
      else
        fail "$label fixture missing: $ieee_dir/$name"
      fi
    done
  fi
  if [[ ! -f "$sample_xiidm" ]]; then
    fail "$label ec1 sample fixture missing: $sample_xiidm"
  else
    sz="$(wc -c < "$sample_xiidm" 2>/dev/null | tr -d ' ')"
    if [[ "$sz" =~ ^[0-9]+$ ]] && (( sz >= 1 && sz <= 5120 )); then
      pass "$label ec1-sample.xiidm present (${sz} bytes, within 1..5120)"
    else
      fail "$label ec1-sample.xiidm size invalid (${sz:-0} bytes, expected 1..5120)"
    fi
  fi
}

if (( fixtures_only )); then
  echo "== EC1 fixtures (strict: 10 IEEE fixtures + ec1-sample.xiidm)"
  check_fixtures "fixtures"
  echo
  if (( failures > 0 )); then
    echo "ec1-smoke: $failures check(s) failed (fixtures-only):"
    for item in "${failed_items[@]}"; do
      echo "  - $item"
    done
    exit 1
  fi
  echo "ec1-smoke: fixtures ok (10/10 IEEE + ec1-sample.xiidm)"
  exit 0
fi

echo "== EC1 smoke gate (4.4.3 full mode E-1 ~ E-10)"
echo "   core=$core_url frontend=$frontend_url transport-http=$http_transport_url edge=$edge_url"
echo

# ---------------------------------------------------------------------------
# E-1 服务/容器健康 + KLU 自检 + 镜像 4.4.3 且无 latest
# ---------------------------------------------------------------------------
echo "== E-1 service/container health (KLU self-check) and image tags"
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

code="$(http_code "$frontend_url/")"
if [[ "$code" == "200" ]]; then
  pass "E-1 webconsole health 200 ($frontend_url/)"
else
  fail "E-1 webconsole health expected 200, got ${code:-none} ($frontend_url/)"
fi

code="$(api GET "$edge_url/actuator/health" "")"
status="$(bget status)"
if [[ "$code" == "200" && "$status" == "UP" ]]; then
  pass "E-1 edge health 200 UP ($edge_url/actuator/health)"
else
  fail "E-1 edge health expected 200 UP, got http=${code:-none} status=${status:-none} ($edge_url/actuator/health)"
fi

if have docker && docker info >/dev/null 2>&1; then
  edge_state="$(docker inspect --format '{{.State.Status}}/{{if .State.Health}}{{.State.Health.Status}}{{else}}none{{end}}' sconnect-edge-1 2>/dev/null || true)"
  if [[ "$edge_state" == "running/healthy" || "$edge_state" == "running/none" ]]; then
    pass "E-1 edge container sconnect-edge-1 state=$edge_state"
  else
    fail "E-1 edge container sconnect-edge-1 state expected running/(healthy|none), got '${edge_state:-missing}'"
  fi
else
  note "E-1 docker CLI/daemon unavailable: sconnect-edge-1 container state not observable here"
fi

# simulation-service 健康 + KLU 自检：优先 EC1_SIM_HEALTH_URL，否则 docker 容器健康检查
if [[ -n "$sim_health_url" ]]; then
  code="$(api GET "$sim_health_url" "")"
  status="$(bget status)"
  if [[ "$code" == "200" && "$status" == "UP" ]]; then
    pass "E-1 simulation-service health 200 UP ($sim_health_url)"
  else
    fail "E-1 simulation-service health expected 200 UP at $sim_health_url, got http=${code:-none} status=${status:-none}"
  fi
  klu="$(klu_selfcheck "$body_file")"
  if [[ "$klu" == "yes" ]]; then
    pass "E-1 simulation-service KLU self-check UP in health body"
  else
    fail "E-1 simulation-service KLU self-check missing/not UP in health body ($sim_health_url)"
  fi
elif have docker && docker info >/dev/null 2>&1; then
  sim_cid="$(docker ps --format '{{.Names}}\t{{.Label "com.docker.compose.service"}}' 2>/dev/null \
    | awk -F'\t' '$2 == "simulation-service" {print $1; exit}')"
  if [[ -z "$sim_cid" ]]; then
    sim_cid="$(docker ps --format '{{.Names}}' 2>/dev/null | grep -i 'simulation' | head -n1 || true)"
  fi
  if [[ -z "$sim_cid" ]]; then
    fail "E-1 simulation-service container not found (docker ps; set EC1_SIM_HEALTH_URL to probe HTTP health)"
  else
    sim_state="$(docker inspect --format '{{if .State.Health}}{{.State.Health.Status}}{{else}}{{.State.Status}}{{end}}' "$sim_cid" 2>/dev/null || true)"
    if [[ "$sim_state" == "healthy" || "$sim_state" == "running" ]]; then
      pass "E-1 simulation-service container $sim_cid state=$sim_state"
    else
      fail "E-1 simulation-service container $sim_cid not healthy (state=${sim_state:-none})"
    fi
    if docker exec "$sim_cid" sh -lc 'if command -v curl >/dev/null 2>&1; then for p in 8080 28193 80; do curl -fsS --max-time 3 "http://127.0.0.1:$p/actuator/health" 2>/dev/null && exit 0; done; fi; if command -v wget >/dev/null 2>&1; then for p in 8080 28193 80; do wget -qO- --timeout=3 "http://127.0.0.1:$p/actuator/health" 2>/dev/null && exit 0; done; fi; exit 1' > "$body_file" 2>/dev/null; then
      status="$(bget status)"
      klu="$(klu_selfcheck "$body_file")"
      if [[ "$status" == "UP" && "$klu" == "yes" ]]; then
        pass "E-1 simulation-service health UP and KLU self-check UP (docker exec $sim_cid)"
      else
        fail "E-1 simulation-service health/KLU check failed via docker exec (status=${status:-none}, klu=${klu:-no})"
      fi
    else
      fail "E-1 simulation-service KLU self-check not observable via docker exec (set EC1_SIM_HEALTH_URL)"
    fi
  fi
else
  fail "E-1 simulation-service health not observable: set EC1_SIM_HEALTH_URL (e.g. http://localhost:28193/actuator/health) or ensure docker daemon is reachable"
fi

# 镜像 Tag：4.4.3 且无 latest
if have docker && docker info >/dev/null 2>&1; then
  images="$(docker ps --format '{{.Image}}' 2>/dev/null || true)"
  if [[ -z "$images" ]]; then
    fail "E-1 no running containers found via docker ps; cannot verify 4.4.3 / non-latest image tags"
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
    if printf '%s\n' "$images" | grep -Eq '(^|/)sconnect/simulation:4\.4\.3$'; then
      pass "E-1 sconnect/simulation:4.4.3 image present among running containers"
    else
      fail "E-1 sconnect/simulation:4.4.3 image not found among running containers ($(printf '%s' "$images" | tr '\n' ' '))"
    fi
  fi
else
  fail "E-1 docker CLI/daemon unavailable: cannot verify sconnect/simulation:4.4.3 image and non-latest tags"
fi

# ---------------------------------------------------------------------------
# E-2 夹具 + 认证 + 内置算例 + IEEE_14 AC 潮流 + 越权负向
# ---------------------------------------------------------------------------
echo
echo "== E-2 fixtures, auth, built-in models, IEEE_14 AC load flow, RBAC"
check_fixtures "E-2"

do_login "$tenant_user" "$tenant_password"
tenant_token=""
if [[ "$login_code" == "200" && -n "$login_token" ]]; then
  tenant_token="$login_token"
  pass "E-2 tenant login 200 with token ($tenant_user)"
else
  fail "E-2 tenant login ($tenant_user) expected 200+token, got http=${login_code:-none}"
fi

code="$(http_code "$frontend_url/")"
if [[ "$code" == "200" ]]; then
  pass "E-2 webconsole 200 ($frontend_url/)"
else
  fail "E-2 webconsole expected 200, got ${code:-none} ($frontend_url/)"
fi

sim_token=""
do_login "$sim_user" "$sim_password"
if [[ "$login_code" != "200" || -z "$login_token" ]]; then
  fail "E-2 SIMULATION_ENGINEER login ($sim_user) expected 200+token, got http=${login_code:-none}"
elif ! printf '%s' "$login_token" | grep -Eq '^[^.]+\.[^.]+\.[^.]+$'; then
  fail "E-2 SIMULATION_ENGINEER login token is not a 3-segment JWT"
else
  payload_json="$(jwt_payload_json "$login_token" 2>/dev/null || true)"
  if [[ -n "$payload_json" ]] && printf '%s' "$payload_json" | grep -q 'SIMULATION_ENGINEER'; then
    sim_token="$login_token"
    pass "E-2 SIMULATION_ENGINEER login 200, JWT payload contains SIMULATION_ENGINEER ($sim_user)"
  else
    fail "E-2 JWT payload missing SIMULATION_ENGINEER role (payload=${payload_json:0:180})"
  fi
fi

model14_id=""
if [[ -z "$sim_token" ]]; then
  fail "E-2 blocked: SIMULATION_ENGINEER token unavailable"
else
  code="$(api GET "$core_url/api/simulation/models/built-in" "$sim_token")"
  if [[ "$code" != "200" ]]; then
    fail "E-2 GET /api/simulation/models/built-in expected 200, got http=${code:-none} body=$(body_snippet)"
  elif have python3; then
    builtin_problem="$(python3 - "$body_file" <<'PY'
import json, sys
expected = {"IEEE_14": 14, "IEEE_30": 30, "IEEE_118": 118}
try:
    data = json.load(open(sys.argv[1]))
except Exception as exc:
    print("invalid-json: %s" % exc)
    raise SystemExit(0)
items = data if isinstance(data, list) else (data.get("items") or data.get("content") or data.get("data") or [])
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
      pass "E-2 built-in list 200 with IEEE_14(14), IEEE_30(30), IEEE_118(118)"
    else
      fail "E-2 built-in list invalid: $builtin_problem"
    fi
  else
    builtin_ok=1
    for pair in IEEE_14:14 IEEE_30:30 IEEE_118:118; do
      case_code="${pair%%:*}"
      bus="${pair#*:}"
      if ! grep -Eq "\"caseCode\"[[:space:]]*:[[:space:]]*\"$case_code\"[^}]*\"busCount\"[[:space:]]*:[[:space:]]*$bus([^0-9]|$)" "$body_file" 2>/dev/null; then
        builtin_ok=0
        fail "E-2 built-in list missing/invalid $case_code busCount=$bus (python3 unavailable, regex fallback)"
      fi
    done
    if (( builtin_ok )); then
      pass "E-2 built-in list 200 with IEEE_14(14), IEEE_30(30), IEEE_118(118)"
    fi
  fi

  code="$(api POST "$core_url/api/simulation/models/built-in/IEEE_14/instantiate" "$sim_token" "")"
  source_type="$(bget sourceType)"
  model14_id="$(bget id)"
  if [[ "$code" != "201" ]]; then
    fail "E-2 instantiate IEEE_14 expected 201, got http=${code:-none} body=$(body_snippet)"
    model14_id=""
  elif [[ "$source_type" != "BUILT_IN" ]]; then
    fail "E-2 instantiate sourceType expected BUILT_IN, got '${source_type:-none}'"
    model14_id=""
  elif ! is_uuid "$model14_id"; then
    fail "E-2 instantiate id expected UUID, got '${model14_id:-none}'"
    model14_id=""
  else
    pass "E-2 instantiate IEEE_14 -> 201 sourceType=BUILT_IN modelId=$model14_id"
  fi
fi

task14_id=""
if [[ -z "$sim_token" || -z "$model14_id" ]]; then
  fail "E-2 AC load flow blocked: SIMULATION_ENGINEER token or IEEE_14 modelId unavailable"
else
  task_name="ec1-ieee14-ac-$(date +%Y%m%d%H%M%S)"
  task_body="{\"name\":\"$task_name\",\"taskType\":\"LOAD_FLOW\",\"modelId\":\"$model14_id\",\"parameters\":{\"mode\":\"AC\"}}"
  code="$(api POST "$core_url/api/simulation/tasks" "$sim_token" "$task_body")"
  task_id="$(bget id)"
  if [[ "$code" != "202" || -z "$task_id" ]]; then
    fail "E-2 POST /api/simulation/tasks expected 202+id, got http=${code:-none} body=$(body_snippet)"
  else
    pass "E-2 LOAD_FLOW/AC task accepted 202 taskId=$task_id"
    if poll_task "$task_id" "$sim_token" 60; then
      pass "E-2 LOAD_FLOW/AC task SUCCEEDED (taskId=$task_id)"
      task14_id="$task_id"
      code="$(api GET "$core_url/api/simulation/tasks/$task_id/result" "$sim_token")"
      if [[ "$code" != "200" ]]; then
        fail "E-2 GET task result expected 200, got http=${code:-none} body=$(body_snippet)"
      else
        loss=""
        if have python3; then
          loss="$(python3 - "$body_file" <<'PY'
import json, sys
try:
    d = json.load(open(sys.argv[1]))
except Exception:
    print(""); raise SystemExit(0)
lf = d.get("loadFlow") or {}
summary = lf.get("summary") or d.get("summary") or {}
v = summary.get("totalLossMw")
print("" if v is None else v)
PY
)"
        else
          loss="$(grep -o '"totalLossMw"[[:space:]]*:[[:space:]]*[^,}]*' "$body_file" 2>/dev/null | head -n1 | sed 's/.*:[[:space:]]*//')"
        fi
        if [[ -n "$loss" && "$(approx "$loss" 13.393272)" == "yes" ]]; then
          pass "E-2 loadFlow.summary.totalLossMw=$loss (expected 13.393272 ± 1e-4)"
        else
          fail "E-2 loadFlow.summary.totalLossMw expected 13.393272 ± 1e-4, got '${loss:-none}'"
        fi
      fi
    else
      fail "E-2 LOAD_FLOW/AC task did not reach SUCCEEDED within 60s (last status=${TASK_STATUS:-none})"
    fi
  fi
fi

do_login "$customer_user" "$customer_password"
customer_token="$login_token"
if [[ "$login_code" != "200" || -z "$customer_token" ]]; then
  fail "E-2 CUSTOMER_USER login ($customer_user) expected 200+token, got http=${login_code:-none}"
else
  code="$(api GET "$core_url/api/simulation/models/built-in" "$customer_token")"
  sim_err="$(bget simulationErrorCode)"
  if [[ "$code" == "403" && "$sim_err" == "SIM-403-001" ]]; then
    pass "E-2 CUSTOMER_USER GET built-in -> 403 SIM-403-001"
  else
    fail "E-2 CUSTOMER_USER expected 403 + SIM-403-001, got http=${code:-none} simulationErrorCode=${sim_err:-none} body=$(body_snippet)"
  fi
fi

# ---------------------------------------------------------------------------
# E-3 引擎能力发现（内部端点；未提供则 skip + 健康检查回退）
# ---------------------------------------------------------------------------
echo
echo "== E-3 engine capabilities (/internal/simulation/v1/engine)"
if [[ -z "$sim_internal_url" || -z "$internal_token" ]]; then
  skip "E-3 skipped: EC1_SIM_INTERNAL_URL and/or EC1_INTERNAL_TOKEN not provided; falling back to health check"
  if [[ -n "$sim_health_url" ]]; then
    code="$(api GET "$sim_health_url" "")"
    status="$(bget status)"
    klu="$(klu_selfcheck "$body_file")"
    if [[ "$code" == "200" && "$status" == "UP" && "$klu" == "yes" ]]; then
      pass "E-3 fallback health check 200 UP with KLU self-check ($sim_health_url)"
    else
      fail "E-3 fallback health check failed (http=${code:-none} status=${status:-none} klu=${klu:-no})"
    fi
  elif have docker && docker info >/dev/null 2>&1; then
    sim_cid="$(docker ps --format '{{.Names}}\t{{.Label "com.docker.compose.service"}}' 2>/dev/null \
      | awk -F'\t' '$2 == "simulation-service" {print $1; exit}')"
    if [[ -n "$sim_cid" ]]; then
      sim_state="$(docker inspect --format '{{if .State.Health}}{{.State.Health.Status}}{{else}}{{.State.Status}}{{end}}' "$sim_cid" 2>/dev/null || true)"
      if [[ "$sim_state" == "healthy" || "$sim_state" == "running" ]]; then
        pass "E-3 fallback container health $sim_cid state=$sim_state"
      else
        fail "E-3 fallback container health $sim_cid failed (state=${sim_state:-none})"
      fi
    else
      fail "E-3 fallback health check failed: simulation-service container not found"
    fi
  else
    fail "E-3 fallback health check failed: no EC1_SIM_HEALTH_URL and docker unavailable"
  fi
else
  engine_url="${sim_internal_url%/}"
  if [[ "$engine_url" != */internal/simulation/v1/engine ]]; then
    engine_url="$engine_url/internal/simulation/v1/engine"
  fi
  code="$(curl -s --connect-timeout 3 --max-time 10 -o "$body_file" -w '%{http_code}' \
    -H "X-Internal-Token: $internal_token" -H "X-Authorization: Bearer $internal_token" \
    -H "Authorization: Bearer $internal_token" "$engine_url" 2>/dev/null || true)"
  if [[ "$code" != "200" ]]; then
    fail "E-3 GET $engine_url expected 200, got http=${code:-none} body=$(body_snippet)"
  else
    eng_problem="$(python3 - "$body_file" <<'PY'
import json, sys
expected = {"customModelUpload", "loadFlow", "n1SecurityAnalysis", "diagram", "cancel"}
try:
    d = json.load(open(sys.argv[1]))
except Exception as exc:
    print("invalid-json: %s" % exc); raise SystemExit(0)
problems = []
ver = d.get("serviceVersion")
if ver != "4.4.3":
    problems.append("serviceVersion expected 4.4.3 got %r" % (ver,))
feat = d.get("features")
if not isinstance(feat, dict):
    problems.append("features missing/not object")
else:
    keys = set(feat.keys())
    missing = sorted(expected - keys)
    extra = sorted(keys - expected)
    if missing:
        problems.append("features missing: %s" % ",".join(missing))
    if extra:
        problems.append("features unexpected: %s" % ",".join(extra))
    bad = [k for k in sorted(keys & expected) if feat.get(k) is not True]
    if bad:
        problems.append("features not true: %s" % ",".join(bad))
print("; ".join(problems))
PY
)"
    if [[ -z "$eng_problem" ]]; then
      pass "E-3 engine 200 serviceVersion=4.4.3, features 5 fields all true"
    else
      fail "E-3 engine invalid: $eng_problem"
    fi
  fi
fi

# ---------------------------------------------------------------------------
# E-4 上传 ec1-sample.xiidm
# ---------------------------------------------------------------------------
echo
echo "== E-4 upload ec1-sample.xiidm"
upload_model_id=""
upload_sha=""
upload_sha="$(sha256sum "$sample_xiidm" 2>/dev/null | awk '{print $1}')"
if [[ -z "$sim_token" ]]; then
  fail "E-4 blocked: SIMULATION_ENGINEER token unavailable"
elif [[ ! -f "$sample_xiidm" ]]; then
  fail "E-4 blocked: sample fixture missing ($sample_xiidm)"
else
  code="$(curl -s --connect-timeout 3 --max-time 30 -o "$body_file" -w '%{http_code}' -X POST \
    -H "X-Authorization: Bearer $sim_token" -H "Authorization: Bearer $sim_token" \
    -F "file=@$sample_xiidm;type=application/xml" -F "name=ec1-sample" \
    "$core_url/api/simulation/models" 2>/dev/null || true)"
  source_type="$(bget sourceType)"
  upload_model_id="$(bget id)"
  resp_sha="$(bget sha256)"
  if [[ "$code" != "201" ]]; then
    fail "E-4 POST /api/simulation/models expected 201, got http=${code:-none} body=$(body_snippet)"
    upload_model_id=""
  elif [[ "$source_type" != "UPLOAD" ]]; then
    fail "E-4 upload sourceType expected UPLOAD, got '${source_type:-none}'"
    upload_model_id=""
  elif ! is_uuid "$upload_model_id"; then
    fail "E-4 upload id expected UUID, got '${upload_model_id:-none}'"
    upload_model_id=""
  elif [[ "$resp_sha" != "$upload_sha" ]]; then
    fail "E-4 upload sha256 mismatch (expected $upload_sha, got '${resp_sha:-none}')"
    upload_model_id=""
  else
    pass "E-4 upload -> 201 sourceType=UPLOAD modelId=$upload_model_id sha256=$resp_sha"
  fi
fi

# ---------------------------------------------------------------------------
# E-5 上传模型 LOAD_FLOW/AC
# ---------------------------------------------------------------------------
echo
echo "== E-5 LOAD_FLOW/AC on uploaded model"
if [[ -z "$sim_token" || -z "$upload_model_id" ]]; then
  fail "E-5 blocked: SIMULATION_ENGINEER token or uploaded modelId unavailable"
else
  task_body="{\"name\":\"ec1-upload-ac-$(date +%Y%m%d%H%M%S)\",\"taskType\":\"LOAD_FLOW\",\"modelId\":\"$upload_model_id\",\"parameters\":{\"mode\":\"AC\"}}"
  code="$(api POST "$core_url/api/simulation/tasks" "$sim_token" "$task_body")"
  task_id="$(bget id)"
  if [[ "$code" != "202" || -z "$task_id" ]]; then
    fail "E-5 POST task expected 202+id, got http=${code:-none} body=$(body_snippet)"
  else
    pass "E-5 upload load-flow task accepted 202 taskId=$task_id"
    if poll_task "$task_id" "$sim_token" 60; then
      src="$(bget modelSourceType)"
      if [[ "$src" == "UPLOAD" ]]; then
        pass "E-5 task SUCCEEDED with modelSourceType=UPLOAD (taskId=$task_id)"
      else
        fail "E-5 task modelSourceType expected UPLOAD, got '${src:-none}'"
      fi
    else
      fail "E-5 upload task did not reach SUCCEEDED within 60s (last status=${TASK_STATUS:-none})"
    fi
  fi
fi

# ---------------------------------------------------------------------------
# E-6 IEEE_30 N1_SECURITY_ANALYSIS（3 条 BRANCH 故障）
# ---------------------------------------------------------------------------
echo
echo "== E-6 N1_SECURITY_ANALYSIS on IEEE_30 (3 BRANCH contingencies)"
if [[ -z "$sim_token" ]]; then
  fail "E-6 blocked: SIMULATION_ENGINEER token unavailable"
else
  code="$(api POST "$core_url/api/simulation/models/built-in/IEEE_30/instantiate" "$sim_token" "")"
  model30_id="$(bget id)"
  if [[ "$code" != "201" || -z "$model30_id" ]]; then
    fail "E-6 instantiate IEEE_30 expected 201+id, got http=${code:-none} body=$(body_snippet)"
  else
    pass "E-6 instantiate IEEE_30 -> 201 modelId=$model30_id"
    task_body="{\"name\":\"ec1-ieee30-lf-$(date +%Y%m%d%H%M%S)\",\"taskType\":\"LOAD_FLOW\",\"modelId\":\"$model30_id\",\"parameters\":{\"mode\":\"AC\"}}"
    code="$(api POST "$core_url/api/simulation/tasks" "$sim_token" "$task_body")"
    lf_task_id="$(bget id)"
    if [[ "$code" != "202" || -z "$lf_task_id" ]]; then
      fail "E-6 IEEE_30 LOAD_FLOW submit expected 202+id, got http=${code:-none} body=$(body_snippet)"
    elif ! poll_task "$lf_task_id" "$sim_token" 60; then
      fail "E-6 IEEE_30 LOAD_FLOW did not reach SUCCEEDED (last status=${TASK_STATUS:-none})"
    else
      code="$(api GET "$core_url/api/simulation/tasks/$lf_task_id/result" "$sim_token")"
      branch_ids=""
      if [[ "$code" == "200" ]]; then
        branch_ids="$(python3 - "$body_file" <<'PY'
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
      else
        fail "E-6 GET IEEE_30 load-flow result expected 200, got http=${code:-none}"
      fi
      b1="$(printf '%s\n' "$branch_ids" | sed -n '1p')"
      b2="$(printf '%s\n' "$branch_ids" | sed -n '2p')"
      b3="$(printf '%s\n' "$branch_ids" | sed -n '3p')"
      if [[ -z "$b1" || -z "$b2" || -z "$b3" ]]; then
        fail "E-6 cannot derive 3 branchIds from IEEE_30 load-flow result (got: $(printf '%s' "$branch_ids" | tr '\n' ','))"
      else
        n1_body="{\"name\":\"ec1-ieee30-n1-$(date +%Y%m%d%H%M%S)\",\"taskType\":\"N1_SECURITY_ANALYSIS\",\"modelId\":\"$model30_id\",\"parameters\":{\"mode\":\"AC\",\"contingencies\":[{\"contingencyId\":\"C-001\",\"elementType\":\"BRANCH\",\"elementId\":\"$b1\"},{\"contingencyId\":\"C-002\",\"elementType\":\"BRANCH\",\"elementId\":\"$b2\"},{\"contingencyId\":\"C-003\",\"elementType\":\"BRANCH\",\"elementId\":\"$b3\"}]}}"
        code="$(api POST "$core_url/api/simulation/tasks" "$sim_token" "$n1_body")"
        n1_task_id="$(bget id)"
        if [[ "$code" != "202" || -z "$n1_task_id" ]]; then
          fail "E-6 N1 submit expected 202+id, got http=${code:-none} body=$(body_snippet)"
        else
          pass "E-6 N1 task accepted 202 taskId=$n1_task_id (3 BRANCH contingencies)"
          if poll_task "$n1_task_id" "$sim_token" 60; then
            code="$(api GET "$core_url/api/simulation/tasks/$n1_task_id/result" "$sim_token")"
            if [[ "$code" != "200" ]]; then
              fail "E-6 N1 result expected 200, got http=${code:-none}"
            else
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
                pass "E-6 N1 SUCCEEDED with contingencyCount=3"
              else
                fail "E-6 N1 contingencyCount expected 3, got '${cc:-none}'"
              fi
            fi
          else
            fail "E-6 N1 task did not reach SUCCEEDED within 60s (last status=${TASK_STATUS:-none})"
          fi
        fi
      fi
    fi
  fi
fi

# ---------------------------------------------------------------------------
# E-7 图形生成（SVG 端到端 + 内容安全）
# ---------------------------------------------------------------------------
echo
echo "== E-7 diagram generation (generateDiagram=true -> SVG)"
if [[ -z "$sim_token" || -z "$model14_id" ]]; then
  fail "E-7 blocked: SIMULATION_ENGINEER token or IEEE_14 modelId unavailable"
else
  diag_body="{\"name\":\"ec1-diagram-$(date +%Y%m%d%H%M%S)\",\"taskType\":\"LOAD_FLOW\",\"modelId\":\"$model14_id\",\"parameters\":{\"mode\":\"AC\",\"generateDiagram\":true,\"diagramType\":\"SLD\"}}"
  code="$(api POST "$core_url/api/simulation/tasks" "$sim_token" "$diag_body")"
  diag_task_id="$(bget id)"
  if [[ "$code" != "202" || -z "$diag_task_id" ]]; then
    fail "E-7 diagram task submit expected 202+id, got http=${code:-none} body=$(body_snippet)"
  elif ! poll_task "$diag_task_id" "$sim_token" 60; then
    fail "E-7 diagram task did not reach SUCCEEDED (last status=${TASK_STATUS:-none})"
  else
    pass "E-7 diagram task SUCCEEDED (taskId=$diag_task_id)"
    code="$(curl -s --connect-timeout 3 --max-time 15 -D "$diag_header_file" -o "$svg_file" -w '%{http_code}' \
      -H "X-Authorization: Bearer $sim_token" -H "Authorization: Bearer $sim_token" \
      "$core_url/api/simulation/tasks/$diag_task_id/diagram?type=SLD" 2>/dev/null || true)"
    if [[ "$code" != "200" ]]; then
      fail "E-7 GET diagram expected 200, got http=${code:-none}"
    else
      if grep -qi '^content-type:.*image/svg+xml' "$diag_header_file" 2>/dev/null; then
        pass "E-7 diagram 200 Content-Type image/svg+xml"
      else
        fail "E-7 diagram Content-Type expected image/svg+xml, got: $(grep -i '^content-type:' "$diag_header_file" 2>/dev/null | tr -d '\r' | head -n1)"
      fi
      svg_bytes="$(wc -c < "$svg_file" 2>/dev/null | tr -d ' ')"
      if [[ "$svg_bytes" =~ ^[0-9]+$ ]] && (( svg_bytes >= 1 )); then
        pass "E-7 diagram non-empty (${svg_bytes} bytes)"
      else
        fail "E-7 diagram empty (${svg_bytes:-0} bytes)"
      fi
      svg_problem="$(python3 - "$svg_file" <<'PY'
import sys
raw = open(sys.argv[1], "rb").read().decode("utf-8", "replace")
low = raw.lower()
bad = []
for tok in ("<script", "onload=", "javascript:", "foreignobject"):
    if tok in low:
        bad.append(tok)
if "<svg" not in low:
    bad.append("missing-<svg>")
if bad:
    print(",".join(bad))
PY
)"
      if [[ -z "$svg_problem" ]]; then
        pass "E-7 diagram SVG contains <svg> and no <script>/onload=/javascript:/foreignObject"
      else
        fail "E-7 diagram SVG content unsafe/invalid: $svg_problem"
      fi
    fi
  fi
fi

# ---------------------------------------------------------------------------
# E-8 终态任务取消 -> 409 SIM-409-001
# ---------------------------------------------------------------------------
echo
echo "== E-8 cancel SUCCEEDED task -> 409 + SIM-409-001"
cancel_target="${task14_id:-}"
if [[ -z "$sim_token" || -z "$cancel_target" ]]; then
  fail "E-8 blocked: SIMULATION_ENGINEER token or SUCCEEDED taskId unavailable"
else
  code="$(api POST "$core_url/api/simulation/tasks/$cancel_target/cancel" "$sim_token" "")"
  sim_err="$(bget simulationErrorCode)"
  if [[ "$code" == "409" && "$sim_err" == "SIM-409-001" ]]; then
    pass "E-8 cancel SUCCEEDED task $cancel_target -> 409 SIM-409-001"
  else
    fail "E-8 cancel expected 409 + SIM-409-001, got http=${code:-none} simulationErrorCode=${sim_err:-none} body=$(body_snippet)"
  fi
  code="$(api GET "$core_url/api/simulation/tasks/$cancel_target" "$sim_token")"
  st="$(bget status)"
  if [[ "$code" == "200" && "$st" == "SUCCEEDED" ]]; then
    pass "E-8 task status remains SUCCEEDED after rejected cancel"
  else
    fail "E-8 task status expected SUCCEEDED after rejected cancel, got http=${code:-none} status=${st:-none}"
  fi
fi

# ---------------------------------------------------------------------------
# E-9 越限任务 -> 平台告警新增数 == violations 长度 > 0
# ---------------------------------------------------------------------------
echo
echo "== E-9 overload task (branchLoadingLimitPercent=50.0) -> alarms 1:1"
alarm_token="${tenant_token:-$sim_token}"
if [[ -z "$sim_token" || -z "$model14_id" || -z "$alarm_token" ]]; then
  fail "E-9 blocked: SIMULATION_ENGINEER token, IEEE_14 modelId, or alarms token unavailable"
else
  alarms_url="$core_url/api/alarms?pageSize=1000&page=0"
  code="$(fetch_to "$alarms_url" "$alarm_token" "$alarms_before_file")"
  if [[ "$code" != "200" ]]; then
    fail "E-9 pre-task GET /api/alarms expected 200, got http=${code:-none}"
  else
    ol_body="{\"name\":\"ec1-overload-$(date +%Y%m%d%H%M%S)\",\"taskType\":\"LOAD_FLOW\",\"modelId\":\"$model14_id\",\"parameters\":{\"mode\":\"AC\",\"branchLoadingLimitPercent\":50.0}}"
    code="$(api POST "$core_url/api/simulation/tasks" "$sim_token" "$ol_body")"
    ol_task_id="$(bget id)"
    if [[ "$code" != "202" || -z "$ol_task_id" ]]; then
      fail "E-9 overload task submit expected 202+id, got http=${code:-none} body=$(body_snippet)"
    elif ! poll_task "$ol_task_id" "$sim_token" 60; then
      fail "E-9 overload task did not reach SUCCEEDED (last status=${TASK_STATUS:-none})"
    else
      pass "E-9 overload task SUCCEEDED (taskId=$ol_task_id)"
      code="$(api GET "$core_url/api/simulation/tasks/$ol_task_id/result" "$sim_token")"
      if [[ "$code" != "200" ]]; then
        fail "E-9 overload result expected 200, got http=${code:-none}"
      else
        violations_len="$(python3 - "$body_file" <<'PY'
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
        if [[ "$violations_len" =~ ^[0-9]+$ ]] && (( violations_len > 0 )); then
          pass "E-9 result violations length=$violations_len (> 0)"
          code="$(fetch_to "$alarms_url" "$alarm_token" "$alarms_after_file")"
          if [[ "$code" != "200" ]]; then
            fail "E-9 post-task GET /api/alarms expected 200, got http=${code:-none}"
          else
            alarm_stats="$(python3 - "$alarms_before_file" "$alarms_after_file" <<'PY'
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
            new_cnt="$(printf '%s' "$alarm_stats" | cut -f1)"
            removed_cnt="$(printf '%s' "$alarm_stats" | cut -f2)"
            if [[ "$new_cnt" == "$violations_len" ]]; then
              pass "E-9 new platform alarms=$new_cnt equals violations length=$violations_len"
            else
              fail "E-9 new platform alarms expected $violations_len (violations 1:1), got '${new_cnt:-none}' (stats=$alarm_stats)"
            fi
            if [[ "$removed_cnt" == "0" ]]; then
              pass "E-9 existing alarms unchanged (removed=0)"
            else
              fail "E-9 existing alarms modified/removed during task (removed=${removed_cnt:-none})"
            fi
          fi
        else
          fail "E-9 result violations expected non-empty array, got '${violations_len:-none}'"
        fi
      fi
    fi
  fi
fi

# ---------------------------------------------------------------------------
# E-10 汇总与退出码
# ---------------------------------------------------------------------------
echo
echo "== E-10 summary and exit code"
elapsed=$(( $(date +%s) - start_s ))
if (( elapsed > 180 )); then
  fail "E-10 wall-clock ${elapsed}s exceeds 180s limit"
else
  pass "E-10 wall-clock ${elapsed}s <= 180s"
fi

echo
if (( failures > 0 )); then
  echo "ec1-smoke: $failures check(s) failed (skips=$skips):"
  for item in "${failed_items[@]}"; do
    echo "  - $item"
  done
  echo "ec1-smoke: wall-clock ${elapsed}s, exit 1 (pipeline blocked)"
  exit 1
fi
echo "ec1-smoke: all checks passed (E-1 ~ E-10, skips=$skips, wall-clock ${elapsed}s)"
exit 0
