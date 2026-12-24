#!/usr/bin/env bash
# EC1 准入冒烟门禁（SConnect 4.4.4 / Sprint 3 升级；tester-reg-a 落盘）
#
#   tests/qa-suite/ec1/smoke.sh                  # 完整模式：E-1 ~ E-14 真实阻断断言
#   tests/qa-suite/ec1/smoke.sh --fixtures-only  # 校验 10 项 IEEE 夹具 + ec1-sample.xiidm
#
# 完整模式断言（templates/交付与度量模板集.md 第 2 节 / 手册表 2）：
#   E-1 core / simulation-service（含 KLU 自检）/ webconsole / connectivity / edge 健康；
#       docker 运行镜像含 sconnect/simulation:4.4.4 且无 :latest
#   E-2 10 项 IEEE 夹具 + ec1-sample.xiidm；tenant@sconnect.org 登录；webconsole 200；
#       SIMULATION_ENGINEER 登录（默认 sim@sconnect.org/simulation，EC1_SIM_USER/PASSWORD 覆盖）；
#       GET /api/simulation/models/built-in 含 IEEE_14/30/118；实例化 IEEE_14；
#       AC 潮流 totalLossMw=13.393272±1e-4；CUSTOMER_USER 403 + SIM-403-001
#   E-3 GET /internal/simulation/v1/engine（EC1_SIM_INTERNAL_URL + EC1_INTERNAL_TOKEN；
#       未提供则 [skip] 并以健康检查回退）：serviceVersion=4.4.4，features 5 字段全 true
#   E-4 POST /api/simulation/models 上传 ec1-sample.xiidm -> 201，sourceType=UPLOAD，sha256 一致
#   E-5 以上传模型提交 LOAD_FLOW/AC -> 202 至 SUCCEEDED，modelSourceType=UPLOAD
#   E-6 IEEE_30 实例化模型提交 N1_SECURITY_ANALYSIS（3 条 BRANCH 故障）-> 202 至 SUCCEEDED，
#       contingencyCount=3
#   E-7 generateDiagram=true 任务 -> GET .../diagram -> 200 + image/svg+xml，非空，无 <script
#   E-8 对已 SUCCEEDED 任务 POST .../cancel -> 409 + SIM-409-001（终态不回退）
#   E-9 branchLoadingLimitPercent=50.0 越限任务 -> SUCCEEDED，GET /api/alarms 新增告警数
#       等于 violations 长度且 > 0
#   E-10 汇总 PASS/FAIL 与总耗时（<=180s），全过 exit 0，否则 exit 1 阻断流水线
#   E-11 双副本 simulation-service-1/-2 容器 running/healthy + 健康 200 UP 含 KLU 自检 +
#       消费组 simulation-service 成员 2 且分区分配 + sim.task.req 分区 >=2 +
#       三镜像 sconnect/{simulation,app,webconsole}:4.4.4 且无 :latest
#   E-12 simulation-service-1/-2 与 core 的 11 项冻结开关（SC_SIM_RATE_LIMIT_ENABLED=true、
#       SC_SIM_ALERT_STUB=false 等）；25 并发 IEEE_30 N-1 提交至少 1 次 429 + SIM-429-001
#       （7 字段齐全，无 501，无侧效应），已受理任务全部到达冻结终态
#   E-13 Ops 聚合（默认 /api/admin/simulation/ops，EC1_OPS_URL 覆盖）：TENANT_ADMIN 200
#       含 simulation-service-1/-2 5 项指标；CUSTOMER_USER / SIMULATION_ENGINEER 403 +
#       SIM-403-001；未登录 401 + SIM-401-001；两副本 /actuator/prometheus 指标族与空载上限
#   E-14 角色治理：授予 SIMULATION_ENGINEER <=5s 生效（GET models 200 + POST task 202）；
#       撤销后旧 JWT 全部 403 + SIM-403-001；授予+撤销审计 >= 2 条
#
# 退出码：全部通过 -> 0；任一断言失败 -> 1（--fixtures-only 在 IEEE 夹具目录存在时严格校验 10 项，
#   目录缺失仅提示；ec1-sample.xiidm 始终严格校验）。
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
#   EC1_SYSADMIN_USER / EC1_SYSADMIN_PASSWORD  SYS_ADMIN      默认 admin@sconnect.org / sysadmin
#   EC1_SIM_HEALTH_URL        simulation-service health URL  默认空（回退 docker 容器健康检查）
#   EC1_SIM_INTERNAL_URL      引擎内部端点基地址             默认空（E-3 标 skip 并健康检查回退）
#   EC1_INTERNAL_TOKEN        引擎内部令牌                   默认空（E-3 标 skip 并健康检查回退）
#   EC1_IEEE_FIXTURES_DIR     IEEE 夹具目录覆盖              默认 $repo/tests/qa-suite/regression-powsybl/ieee
#   EC1_SAMPLE_XIIDM          上传样本覆盖                   默认 $repo/tests/qa-suite/ec1/fixtures/ec1-sample.xiidm
#   EC1_SIM1_CONTAINER / EC1_SIM2_CONTAINER  双副本容器名    默认 simulation-service-1 / simulation-service-2
#   EC1_SIM1_HEALTH_URL / EC1_SIM2_HEALTH_URL / EC1_SIM1_METRICS_URL / EC1_SIM2_METRICS_URL  逐副本端点覆盖
#   EC1_KAFKA_CONTAINER       Kafka 容器名覆盖               默认按 docker ps 自动发现（含 kafka）
#   EC1_OPS_URL               Ops 聚合路径覆盖               默认 $core_url/api/admin/simulation/ops
#   EC1_AUDIT_URL             审计查询路径覆盖               默认依次尝试 /api/admin/audit-logs 等
#   EC1_GOV_URL / EC1_GOV_GRANT_URL / EC1_GOV_REVOKE_URL / EC1_GOV_GRANT_METHOD / EC1_GOV_REVOKE_METHOD
#   EC1_GOV_TARGET_USER / EC1_GOV_TARGET_PASSWORD / EC1_GOV_TARGET_USER_ID  治理目标用户与覆盖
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
sysadmin_user="${EC1_SYSADMIN_USER:-admin@sconnect.org}"
sysadmin_password="${EC1_SYSADMIN_PASSWORD:-sysadmin}"
sim_health_url="${EC1_SIM_HEALTH_URL:-}"
sim_internal_url="${EC1_SIM_INTERNAL_URL:-}"
internal_token="${EC1_INTERNAL_TOKEN:-}"
ieee_dir="${EC1_IEEE_FIXTURES_DIR:-$repo_root/tests/qa-suite/regression-powsybl/ieee}"
sample_xiidm="${EC1_SAMPLE_XIIDM:-$repo_root/tests/qa-suite/ec1/fixtures/ec1-sample.xiidm}"

fixtures_only=0
case "${1:-}" in
  --fixtures-only) fixtures_only=1 ;;
  -h|--help)
    sed -n '2,61p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//'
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

# 夹具校验：ec1-sample.xiidm 始终严格（存在且 1..5120 字节）；
# IEEE 10 项在目录存在时严格逐项校验，目录缺失时 lenient 模式仅提示（strict 模式失败）
check_fixtures() {
  local label="$1" mode="${2:-strict}" name sz
  if [[ ! -d "$ieee_dir" ]]; then
    if [[ "$mode" == "lenient" ]]; then
      note "$label IEEE fixtures directory absent: $ieee_dir (lenient: strict 10-file check skipped)"
    else
      fail "$label IEEE fixtures directory missing: $ieee_dir"
    fi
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
  echo "== EC1 fixtures (10 IEEE fixtures when dir exists + ec1-sample.xiidm strict)"
  check_fixtures "fixtures" lenient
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

echo "== EC1 smoke gate (4.4.4 full mode E-1 ~ E-14)"
echo "   core=$core_url frontend=$frontend_url transport-http=$http_transport_url edge=$edge_url"
echo

# ---------------------------------------------------------------------------
# E-1 服务/容器健康 + KLU 自检 + 镜像 4.4.4 且无 latest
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

# 镜像 Tag：4.4.4 且无 latest
if have docker && docker info >/dev/null 2>&1; then
  images="$(docker ps --format '{{.Image}}' 2>/dev/null || true)"
  if [[ -z "$images" ]]; then
    fail "E-1 no running containers found via docker ps; cannot verify 4.4.4 / non-latest image tags"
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
    if printf '%s\n' "$images" | grep -Eq '(^|/)sconnect/simulation:4\.4\.4$'; then
      pass "E-1 sconnect/simulation:4.4.4 image present among running containers"
    else
      fail "E-1 sconnect/simulation:4.4.4 image not found among running containers ($(printf '%s' "$images" | tr '\n' ' '))"
    fi
  fi
else
  fail "E-1 docker CLI/daemon unavailable: cannot verify sconnect/simulation:4.4.4 image and non-latest tags"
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
if ver != "4.4.4":
    problems.append("serviceVersion expected 4.4.4 got %r" % (ver,))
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
      pass "E-3 engine 200 serviceVersion=4.4.4, features 5 fields all true"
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
# E-11 双副本容器 / 健康与 KLU / 消费组与分区 / 三镜像 4.4.4
# ---------------------------------------------------------------------------
echo
echo "== E-11 dual replicas, health/KLU, consumer group, 4.4.4 images"
sim1_name="${EC1_SIM1_CONTAINER:-simulation-service-1}"
sim2_name="${EC1_SIM2_CONTAINER:-simulation-service-2}"

sim_http_get() { # $1 container, $2 path, $3 outfile -> prints http code-like marker
  local c="$1" p="$2" out="$3"
  if docker exec "$c" sh -lc "if command -v curl >/dev/null 2>&1; then for port in 8080 28193 80; do curl -fsS --max-time 3 \"http://127.0.0.1:\$port$p\" 2>/dev/null && exit 0; done; fi; if command -v wget >/dev/null 2>&1; then for port in 8080 28193 80; do wget -qO- --timeout=3 \"http://127.0.0.1:\$port$p\" 2>/dev/null && exit 0; done; fi; exit 1" > "$out" 2>/dev/null; then
    printf '200'
  else
    printf '000'
  fi
}

kafka_container() {
  local c=""
  c="$(docker ps --format '{{.Names}}' 2>/dev/null | grep -i kafka | head -n1 || true)"
  if [[ -z "$c" ]]; then
    c="${EC1_KAFKA_CONTAINER:-}"
  fi
  printf '%s' "$c"
}

kafka_cmd() { # $1 container, $2 tool suffix (consumer-groups|topics), rest args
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

if ! have docker || ! docker info >/dev/null 2>&1; then
  fail "E-11 docker CLI/daemon unavailable: cannot verify dual replicas, consumer group, images"
else
  for replica in "$sim1_name" "$sim2_name"; do
    st="$(docker inspect --format '{{.State.Status}}/{{if .State.Health}}{{.State.Health.Status}}{{else}}none{{end}}' "$replica" 2>/dev/null || true)"
    if [[ "$st" == "running/healthy" ]]; then
      pass "E-11 container $replica state=$st"
    else
      fail "E-11 container $replica expected running/healthy, got '${st:-missing}'"
    fi
  done

  for pair in "1:$sim1_name" "2:$sim2_name"; do
    idx="${pair%%:*}"
    cname="${pair#*:}"
    url_var="EC1_SIM${idx}_HEALTH_URL"
    hurl="${!url_var:-}"
    if [[ -n "$hurl" ]]; then
      code="$(api GET "$hurl" "")"
      status="$(bget status)"
      klu="$(klu_selfcheck "$body_file")"
    else
      code="$(sim_http_get "$cname" "/actuator/health" "$body_file")"
      status="$(bget status)"
      klu="$(klu_selfcheck "$body_file")"
    fi
    if [[ "$code" == "200" && "$status" == "UP" && "$klu" == "yes" ]]; then
      pass "E-11 $cname health 200 UP with KLU self-check"
    else
      fail "E-11 $cname health/KLU invalid (http=${code:-none} status=${status:-none} klu=${klu:-no})"
    fi
  done

  kc="$(kafka_container)"
  if [[ -z "$kc" ]]; then
    fail "E-11 kafka container not found; cannot verify consumer group and sim.task.req partitions"
  else
    cg_file="$(tmp_file cg)"
    tp_file="$(tmp_file topic)"
    if kafka_cmd "$kc" consumer-groups --bootstrap-server "${EC1_KAFKA_BOOTSTRAP:-kafka-1:29092}" --describe --group simulation-service > "$cg_file" 2>/dev/null; then
      cg_problem="$(python3 - "$cg_file" <<'PY'
import sys
from collections import defaultdict
assign = defaultdict(int)
hosts = defaultdict(int)
topic_seen = set()
for line in open(sys.argv[1], encoding="utf-8", errors="replace"):
    parts = line.split()
    if len(parts) < 8:
        continue
    if parts[0] != "simulation-service":
        continue
    cid = parts[6]
    host = parts[7] if len(parts) > 7 else parts[6]
    if cid in ("", "-"):
        continue
    assign[cid] += 1
    hosts[host] += 1
    topic_seen.add(parts[1])
p = []
if "sim.task.req" not in topic_seen:
    p.append("sim.task.req not assigned in group")
if len(hosts) < 2 and len(assign) < 2:
    p.append("consumer members expected >=2 (hosts=%d consumer-ids=%d)" % (len(hosts), len(assign)))
for cid, n in sorted(assign.items()):
    if n < 1:
        p.append("consumer %s has 0 partitions" % cid)
print("; ".join(p))
PY
)"
      if [[ -z "$cg_problem" ]]; then
        pass "E-11 consumer group simulation-service members=2 with partitions on sim.task.req"
      else
        fail "E-11 consumer group invalid: $cg_problem"
      fi
    else
      fail "E-11 kafka-consumer-groups --describe --group simulation-service failed in $kc"
    fi

    if kafka_cmd "$kc" topics --bootstrap-server "${EC1_KAFKA_BOOTSTRAP:-kafka-1:29092}" --describe --topic sim.task.req > "$tp_file" 2>/dev/null; then
      tp_problem="$(python3 - "$tp_file" <<'PY'
import re, sys
raw = open(sys.argv[1], encoding="utf-8", errors="replace").read()
parts = None
for line in raw.splitlines():
    if "sim.task.req" not in line:
        continue
    vals = [int(x) for x in re.findall(r"PartitionCount:\s*(\d+)", line)]
    if vals:
        parts = max(vals)
if parts is None:
    m = re.search(r"PartitionCount:\s*(\d+)", raw)
    parts = int(m.group(1)) if m else None
if parts is None:
    print("PartitionCount not found")
elif parts < 2:
    print("PartitionCount expected >=2 got %d" % parts)
PY
)"
      if [[ -z "$tp_problem" ]]; then
        pass "E-11 topic sim.task.req partitions >= 2"
      else
        fail "E-11 topic sim.task.req invalid: $tp_problem"
      fi
    else
      fail "E-11 kafka-topics --describe --topic sim.task.req failed in $kc"
    fi
    rm -f "$cg_file" "$tp_file" 2>/dev/null || true
  fi

  images="$(docker ps --format '{{.Image}}' 2>/dev/null || true)"
  if [[ -z "$images" ]]; then
    fail "E-11 no running containers via docker ps; cannot verify 4.4.4 image tags"
  else
    bad_images="$(printf '%s\n' "$images" | awk '{
      last = $0;
      sub(/^.*\//, "", last);
      if (last !~ /:/ || last ~ /:latest$/) print $0;
    }')"
    if [[ -z "$bad_images" ]]; then
      pass "E-11 running container images all tagged (no :latest)"
    else
      fail "E-11 container image latest/untagged: $(printf '%s' "$bad_images" | tr '\n' ' ')"
    fi
    img_problem="$(printf '%s\n' "$images" | python3 -c '
import sys
imgs = [l.strip() for l in sys.stdin.read().splitlines() if l.strip()]
need = ["sconnect/simulation:4.4.4", "sconnect/app:4.4.4", "sconnect/webconsole:4.4.4"]
p = []
for n in need:
    if not any(i == n or i.endswith("/" + n) for i in imgs):
        p.append(n + " missing")
print("; ".join(p))
')"
    if [[ -z "$img_problem" ]]; then
      pass "E-11 images sconnect/simulation:4.4.4, sconnect/app:4.4.4, sconnect/webconsole:4.4.4 present"
    else
      fail "E-11 required running images invalid: $img_problem"
    fi
  fi
fi

# ---------------------------------------------------------------------------
# E-12 限流开关 SC_SIM_RATE_LIMIT_ENABLED=true 与 429 冒烟
# ---------------------------------------------------------------------------
echo
echo "== E-12 rate limit flags and 429 (SC_SIM_RATE_LIMIT_ENABLED=true)"
if ! have docker || ! docker info >/dev/null 2>&1; then
  fail "E-12 docker CLI/daemon unavailable: cannot verify rate-limit env flags"
else
  core_cid="$(docker ps --format '{{.Names}}\t{{.Label "com.docker.compose.service"}}' 2>/dev/null | awk -F'\t' '$2 == "core" {print $1; exit}')"
  if [[ -z "$core_cid" ]]; then
    core_cid="$(docker ps --format '{{.Names}}' 2>/dev/null | grep -Ei '(^|-)core(-|$)' | head -n1 || true)"
  fi
  for cname in "$sim1_name" "$sim2_name" "${core_cid:-core}"; do
    env_file="$(tmp_file env)"
    if ! docker inspect --format '{{range .Config.Env}}{{println .}}{{end}}' "$cname" > "$env_file" 2>/dev/null || [[ ! -s "$env_file" ]]; then
      fail "E-12 cannot inspect container env: $cname"
      rm -f "$env_file" 2>/dev/null || true
      continue
    fi
    env_problem="$(python3 - "$env_file" <<'PY'
import sys
expected = {
    "SC_SIM_CUSTOM_MODEL_ENABLED": "true",
    "SC_SIM_ADJUSTMENTS_ENABLED": "true",
    "SC_SIM_N1_ENABLED": "true",
    "SC_SIM_DIAGRAM_ENABLED": "true",
    "SC_SIM_CANCEL_ENABLED": "true",
    "SC_SIM_TIMEOUT_ENABLED": "true",
    "SC_SIM_ALERT_STUB": "false",
    "SC_SIM_RATE_LIMIT_ENABLED": "true",
    "SC_SIM_MAX_CONCURRENT": "2",
    "SC_SIM_QUEUE_CAPACITY": "10",
    "SC_SIM_TASK_TIMEOUT_SECONDS": "60",
}
env = {}
for line in open(sys.argv[1], encoding="utf-8", errors="replace"):
    line = line.strip()
    if "=" in line:
        k, v = line.split("=", 1)
        env[k] = v
bad = []
for k, want in sorted(expected.items()):
    got = env.get(k)
    if got != want:
        bad.append("%s expected %s got %s" % (k, want, got if got is not None else "unset"))
print("; ".join(bad))
PY
)"
    if [[ -z "$env_problem" ]]; then
      pass "E-12 $cname 11 frozen switches match (RATE_LIMIT=true, ALERT_STUB=false)"
    else
      fail "E-12 $cname env invalid: $env_problem"
    fi
    rm -f "$env_file" 2>/dev/null || true
  done
fi

if [[ -z "$sim_token" || -z "$model14_id" ]]; then
  fail "E-12 429 smoke blocked: SIMULATION_ENGINEER token or IEEE_14 modelId unavailable"
elif ! have python3; then
  fail "E-12 429 smoke requires python3 for JSON payload construction"
else
  code="$(api POST "$core_url/api/simulation/models/built-in/IEEE_30/instantiate" "$sim_token" "")"
  rl_model30="$(bget id)"
  rl_branches=""
  if [[ "$code" == "201" && -n "$rl_model30" ]]; then
    lf_body="{\"name\":\"ec1-rl-lf-$(date +%Y%m%d%H%M%S)\",\"taskType\":\"LOAD_FLOW\",\"modelId\":\"$rl_model30\",\"parameters\":{\"mode\":\"AC\"}}"
    code="$(api POST "$core_url/api/simulation/tasks" "$sim_token" "$lf_body")"
    rl_lf_id="$(bget id)"
    if [[ "$code" == "202" && -n "$rl_lf_id" ]] && poll_task "$rl_lf_id" "$sim_token" 60; then
      code="$(api GET "$core_url/api/simulation/tasks/$rl_lf_id/result" "$sim_token")"
      if [[ "$code" == "200" ]]; then
        rl_branches="$(python3 - "$body_file" <<'PY'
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
for i in ids[:40]:
    print(i)
PY
)"
      fi
    fi
  fi
  if [[ -z "$rl_branches" ]]; then
    fail "E-12 429 smoke blocked: cannot derive IEEE_30 BRANCH elementIds"
  else
    rl_payload="$(python3 - "$rl_model30" "$rl_branches" <<'PY'
import json, sys
model = sys.argv[1]
branches = [b for b in sys.argv[2].splitlines() if b.strip()]
conts = [{"contingencyId": "RL-%03d" % (i + 1), "elementType": "BRANCH", "elementId": b} for i, b in enumerate(branches[:40])]
print(json.dumps({"name": "ec1-rl-placeholder", "taskType": "N1_SECURITY_ANALYSIS", "modelId": model, "parameters": {"mode": "AC", "contingencies": conts}}))
PY
)" 2>/dev/null || true
    if [[ -z "$rl_payload" ]]; then
      fail "E-12 429 smoke: failed to build N-1 payload"
    else
      rl_dir="$(mktemp -d "${tmp_root%/}/ec1-rl.XXXXXX" 2>/dev/null || true)"
      if [[ -z "$rl_dir" ]]; then
        fail "E-12 429 smoke: cannot create temp dir under $tmp_root"
      else
        rl_prefix="ec1-rl-$(date +%s)"
        i=1
        while (( i <= 25 )); do
          body_i="$(printf '%s' "$rl_payload" | python3 -c 'import json,sys; d=json.load(sys.stdin); d["name"]=sys.argv[1]; print(json.dumps(d))' "$rl_prefix-$i" 2>/dev/null || true)"
          (
            c_i="$(api_to POST "$core_url/api/simulation/tasks" "$sim_token" "$body_i" "$rl_dir/$i.body")"
            printf '%s' "$c_i" > "$rl_dir/$i.code"
          ) &
          i=$((i + 1))
        done
        wait
        rl_summary="$(python3 - "$rl_dir" "$rl_prefix" <<'PY'
import glob, json, os, sys
d, prefix = sys.argv[1], sys.argv[2]
codes = {}
bodies = {}
for f in sorted(glob.glob(os.path.join(d, "*.code"))):
    idx = os.path.basename(f).split(".")[0]
    try:
        codes[idx] = open(f, encoding="utf-8", errors="replace").read().strip()
    except Exception:
        codes[idx] = ""
for f in glob.glob(os.path.join(d, "*.body")):
    idx = os.path.basename(f).split(".")[0]
    bodies[idx] = open(f, encoding="utf-8", errors="replace").read()
accepted = [idx for idx, c in codes.items() if c == "202"]
rejected = [idx for idx, c in codes.items() if c == "429"]
other = [(idx, c) for idx, c in sorted(codes.items()) if c not in ("202", "429")]
p = []
if len(codes) != 25:
    p.append("expected 25 responses got %d" % len(codes))
if len(rejected) < 1:
    p.append("no HTTP 429 observed (202=%d)" % len(accepted))
if other:
    p.append("unexpected statuses: %s" % ",".join("%s:%s" % (i, c) for i, c in other[:5]))
if codes and any(c == "501" for c in codes.values()):
    p.append("501 returned in production config")
if rejected:
    idx = rejected[0]
    try:
        b = json.loads(bodies.get(idx, "{}"))
    except Exception:
        b = {}
    fields = ["status", "message", "errorCode", "timestamp", "simulationErrorCode", "traceId", "details"]
    missing = [k for k in fields if k not in b]
    if missing:
        p.append("429 body missing fields: %s" % ",".join(missing))
    if b.get("simulationErrorCode") != "SIM-429-001":
        p.append("429 simulationErrorCode expected SIM-429-001 got %r" % (b.get("simulationErrorCode"),))
    if b.get("status") not in (429, "429"):
        p.append("429 body status expected 429 got %r" % (b.get("status"),))
    if not str(b.get("message") or "").strip():
        p.append("429 message empty")
    if not str(b.get("traceId") or "").strip():
        p.append("429 traceId empty")
task_ids = []
for idx in accepted:
    try:
        obj = json.loads(bodies.get(idx, "{}"))
        tid = obj.get("id") or (obj.get("data") or {}).get("id")
        if tid:
            task_ids.append(str(tid))
    except Exception:
        pass
print("PROBLEM\t%s" % "; ".join(p) if p else "OK\t%d\t%d\t%d\t%s" % (len(accepted), len(rejected), len(other), ",".join(task_ids)))
PY
)"
        rl_tag="${rl_summary%%$'\t'*}"
        if [[ "$rl_tag" == "OK" ]]; then
          rest="${rl_summary#OK$'\t'}"
          rl_acc="$(printf '%s' "$rest" | cut -f1)"
          rl_rej="$(printf '%s' "$rest" | cut -f2)"
          rl_other="$(printf '%s' "$rest" | cut -f3)"
          rl_task_ids="$(printf '%s' "$rest" | cut -f4)"
          pass "E-12 25 concurrent N-1 submits: 202=$rl_acc 429=$rl_rej other=$rl_other, 429 body 7 fields + SIM-429-001 + traceId"
        else
          rl_problem="$(printf '%s' "$rl_summary" | sed 's/^PROBLEM\t//')"
          fail "E-12 429 smoke invalid: $rl_problem"
          rl_acc="0"
          rl_task_ids=""
        fi

        # 无侧效应：被拒请求不产生任务行（按唯一 name 前缀核验）
        if [[ -n "$rl_acc" && "$rl_acc" =~ ^[0-9]+$ && -n "$rl_task_ids" ]]; then
          code="$(api GET "$core_url/api/simulation/tasks?page=0&size=100" "$sim_token")"
          if [[ "$code" == "200" ]]; then
            rl_rows="$(python3 - "$body_file" "$rl_prefix" <<'PY'
import json, sys
try:
    d = json.load(open(sys.argv[1]))
except Exception:
    print("ERR"); raise SystemExit(0)
items = d if isinstance(d, list) else (d.get("items") or d.get("data") or d.get("content") or [])
prefix = sys.argv[2]
cnt = 0
for it in items:
    if isinstance(it, dict) and str(it.get("name") or "").startswith(prefix + "-"):
        cnt += 1
print(cnt)
PY
)"
            if [[ "$rl_rows" == "$rl_acc" ]]; then
              pass "E-12 rejected 429 requests created 0 task rows (tasks with prefix=$rl_rows equals accepted=$rl_acc)"
            else
              fail "E-12 429 side-effect check failed: tasks with prefix=$rl_rows expected accepted=$rl_acc"
            fi
          else
            fail "E-12 task list for side-effect check expected 200, got http=${code:-none}"
          fi

          # 终态收敛：全部已受理任务到达冻结终态，永久 PENDING = 0
          rl_pending=0
          rl_nonterminal=0
          rl_deadline=$(( $(date +%s) + 90 ))
          for tid in $(printf '%s' "$rl_task_ids" | tr ',' ' '); do
            [[ -z "$tid" ]] && continue
            settled=0
            while :; do
              api GET "$core_url/api/simulation/tasks/$tid" "$sim_token" >/dev/null
              st="$(bget status)"
              case "$st" in
                SUCCEEDED|FAILED|CANCELLED|TIMEOUT) settled=1; break ;;
              esac
              if (( $(date +%s) >= rl_deadline )); then
                break
              fi
              sleep 1
            done
            if (( ! settled )); then
              rl_nonterminal=$((rl_nonterminal + 1))
              if [[ "$st" == "PENDING" ]]; then rl_pending=$((rl_pending + 1)); fi
            fi
          done
          if (( rl_nonterminal == 0 )); then
            pass "E-12 all accepted tasks reached frozen terminal states (pending=0)"
          else
            fail "E-12 $rl_nonterminal accepted task(s) not terminal within 90s (permanent PENDING=$rl_pending)"
          fi
        fi
        rm -rf "$rl_dir" 2>/dev/null || true
      fi
    fi
  fi
fi

# ---------------------------------------------------------------------------
# E-13 Ops 聚合数据面（TENANT_ADMIN 200 / 角色 403 / 未登录 401 / Prometheus）
# ---------------------------------------------------------------------------
echo
echo "== E-13 Ops aggregate data plane and Prometheus metrics"
ops_url="${EC1_OPS_URL:-$core_url/api/admin/simulation/ops}"
ops_token="${tenant_token:-}"
if [[ -z "$ops_token" ]]; then
  do_login "tenant@sconnect.org" "tenant"
  ops_token="$login_token"
fi
if [[ -z "$ops_token" ]]; then
  fail "E-13 blocked: TENANT_ADMIN token unavailable"
else
  code="$(api GET "$ops_url" "$ops_token")"
  if [[ "$code" != "200" ]]; then
    fail "E-13 GET $ops_url (TENANT_ADMIN) expected 200, got http=${code:-none} body=$(body_snippet)"
  else
    ops_problem="$(python3 - "$body_file" <<'PY'
import json, sys
try:
    d = json.load(open(sys.argv[1]))
except Exception as exc:
    print("invalid-json: %s" % exc); raise SystemExit(0)

def find_replica(o, name):
    if isinstance(o, dict):
        for k, v in o.items():
            if str(k) == name:
                return v
            r = find_replica(v, name)
            if r is not None:
                return r
    elif isinstance(o, list):
        for x in o:
            if isinstance(x, dict):
                ident = str(x.get("replicaName") or x.get("name") or x.get("instance") or x.get("service") or "")
                if ident == name:
                    return x
            r = find_replica(x, name)
            if r is not None:
                return r
    return None

def flatten(o):
    keys, text = [], []
    if isinstance(o, dict):
        for k, v in o.items():
            keys.append(str(k).lower())
            if isinstance(v, (dict, list)):
                k2, t2 = flatten(v)
                keys.extend(k2); text.extend(t2)
            else:
                text.append(str(v))
    elif isinstance(o, list):
        for x in o:
            k2, t2 = flatten(x)
            keys.extend(k2); text.extend(t2)
    else:
        text.append(str(o))
    return keys, text

p = []
for name in ("simulation-service-1", "simulation-service-2"):
    node = find_replica(d, name)
    if node is None:
        p.append("%s missing" % name)
        continue
    keys, _ = flatten(node)
    blob = " ".join(keys)
    need = {
        "health": ("health", "status", "up"),
        "activeThreads": ("active",),
        "queueDepth": ("queue", "queued"),
        "p95": ("p95",),
        "jvmHeap": ("heap", "memory", "jvm"),
    }
    for label, pats in need.items():
        if not any(any(t in k for t in pats) for k in keys):
            p.append("%s missing %s metric" % (name, label))
print("; ".join(p))
PY
)"
    if [[ -z "$ops_problem" ]]; then
      pass "E-13 GET $ops_url 200 with simulation-service-1/-2 5 metrics"
    else
      fail "E-13 ops aggregate invalid: $ops_problem"
    fi
  fi
fi

for pair in "CUSTOMER_USER:$customer_token" "SIMULATION_ENGINEER:$sim_token"; do
  role="${pair%%:*}"
  tok="${pair#*:}"
  if [[ -z "$tok" ]]; then
    if [[ "$role" == "CUSTOMER_USER" ]]; then
      do_login "$customer_user" "$customer_password"
    else
      do_login "$sim_user" "$sim_password"
    fi
    tok="$login_token"
  fi
  if [[ -z "$tok" ]]; then
    fail "E-13 $role token unavailable; cannot verify 403 on ops"
    continue
  fi
  code="$(api GET "$ops_url" "$tok")"
  sim_err="$(bget simulationErrorCode)"
  if [[ "$code" == "403" && "$sim_err" == "SIM-403-001" ]]; then
    pass "E-13 $role GET ops -> 403 SIM-403-001"
  else
    fail "E-13 $role GET ops expected 403 SIM-403-001, got http=${code:-none} simulationErrorCode=${sim_err:-none}"
  fi
done

code="$(api GET "$ops_url" "")"
sim_err="$(bget simulationErrorCode)"
if [[ "$code" == "401" && "$sim_err" == "SIM-401-001" ]]; then
  pass "E-13 no-token GET ops -> 401 SIM-401-001"
else
  fail "E-13 no-token GET ops expected 401 SIM-401-001, got http=${code:-none} simulationErrorCode=${sim_err:-none}"
fi

for pair in "1:$sim1_name" "2:$sim2_name"; do
  idx="${pair%%:*}"
  cname="${pair#*:}"
  url_var="EC1_SIM${idx}_METRICS_URL"
  murl="${!url_var:-}"
  if [[ -n "$murl" ]]; then
    code="$(api GET "$murl" "")"
  elif have docker && docker info >/dev/null 2>&1; then
    code="$(sim_http_get "$cname" "/actuator/prometheus" "$body_file")"
  else
    code="000"
  fi
  if [[ "$code" != "200" ]]; then
    fail "E-13 $cname /actuator/prometheus expected 200, got ${code:-none}"
    continue
  fi
  prom_problem="$(python3 - "$body_file" <<'PY'
import re, sys
raw = open(sys.argv[1], encoding="utf-8", errors="replace").read()
need = ["jvm_memory_used_bytes", "executor_active_threads", "executor_queued_tasks"]
p = []
for n in need:
    if not re.search(r"(^|\n)" + re.escape(n) + r"(\{|[ \t])", raw):
        p.append(n + " missing")
def total(metric):
    s = 0.0
    for line in raw.splitlines():
        if line.startswith("#") or not line.strip():
            continue
        if line.startswith(metric + "{") or line.startswith(metric + " "):
            try:
                s += float(line.split()[-1])
            except Exception:
                pass
    return s
if "executor_active_threads" in raw:
    act = total("executor_active_threads")
    if act > 2.0001:
        p.append("executor_active_threads=%s > 2" % act)
    if act < 0:
        p.append("executor_active_threads negative")
if "executor_queued_tasks" in raw:
    q = total("executor_queued_tasks")
    if q > 10.0001:
        p.append("executor_queued_tasks=%s > 10" % q)
    if q < 0:
        p.append("executor_queued_tasks negative")
print("; ".join(p))
PY
)"
  if [[ -z "$prom_problem" ]]; then
    pass "E-13 $cname prometheus has jvm_memory_used_bytes/executor_active_threads/executor_queued_tasks within idle limits"
  else
    fail "E-13 $cname prometheus invalid: $prom_problem"
  fi
done

# ---------------------------------------------------------------------------
# E-14 角色治理授予/撤销即时生效与审计
# ---------------------------------------------------------------------------
echo
echo "== E-14 governance grant/revoke immediate effect and audit"
gov_target_user="${EC1_GOV_TARGET_USER:-$customer_user}"
gov_target_pass="${EC1_GOV_TARGET_PASSWORD:-$customer_password}"
gov_target_id="${EC1_GOV_TARGET_USER_ID:-}"
gov_base="${EC1_GOV_URL:-$core_url}"
default_gov_grant_url="$gov_base/api/admin/users/__USER_ID__/roles/SIMULATION_ENGINEER"
default_gov_revoke_url="$gov_base/api/admin/users/__USER_ID__/roles/SIMULATION_ENGINEER"
gov_grant_url="${EC1_GOV_GRANT_URL:-$default_gov_grant_url}"
gov_revoke_url="${EC1_GOV_REVOKE_URL:-$default_gov_revoke_url}"
gov_grant_method="${EC1_GOV_GRANT_METHOD:-POST}"
gov_revoke_method="${EC1_GOV_REVOKE_METHOD:-DELETE}"
gov_grant_body="${EC1_GOV_GRANT_BODY:-}"
gov_revoke_body="${EC1_GOV_REVOKE_BODY:-}"

do_login "$gov_target_user" "$gov_target_pass"
pre_gov_token="$login_token"
if [[ -z "$gov_target_id" && -n "$pre_gov_token" ]]; then
  code="$(api GET "$core_url/api/auth/user" "$pre_gov_token")"
  if [[ "$code" == "200" ]]; then
    gov_target_id="$(python3 - "$body_file" <<'PY'
import json, sys
try:
    d = json.load(open(sys.argv[1]))
except Exception:
    raise SystemExit(0)
import re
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
def nested_uuid(o):
    if not isinstance(o, dict):
        return ""
    for holder in (o, o.get("data") if isinstance(o.get("data"), dict) else None):
        if not isinstance(holder, dict):
            continue
        v = holder.get("id")
        if isinstance(v, dict):
            iv = v.get("id")
            if isinstance(iv, str) and re.fullmatch(r"[0-9a-fA-F-]{36}", iv.strip()):
                return iv.strip()
            if isinstance(iv, str) and iv.strip():
                return iv.strip()
        elif isinstance(v, str) and re.fullmatch(r"[0-9a-fA-F-]{36}", v.strip()):
            return v.strip()
    return ""
print(nested_uuid(d) or pick(d))
PY
)"
  fi
fi

do_login "$sysadmin_user" "$sysadmin_password"
gov_admin_token="$login_token"
if [[ -z "$gov_admin_token" ]]; then
  gov_admin_token="${tenant_token:-}"
fi
if [[ -z "$gov_admin_token" ]]; then
  do_login "tenant@sconnect.org" "tenant"
  gov_admin_token="$login_token"
fi

if [[ -z "$gov_admin_token" || -z "$gov_target_id" ]]; then
  fail "E-14 blocked: admin token or target userId unavailable (admin=${gov_admin_token:+yes} userId=${gov_target_id:-none})"
else
  grant_url="$(python3 -c 'import sys; print(sys.argv[1].replace("{userId}", sys.argv[2]).replace("__USER_ID__", sys.argv[2]))' "$gov_grant_url" "$gov_target_id")"
  revoke_url="$(python3 -c 'import sys; print(sys.argv[1].replace("{userId}", sys.argv[2]).replace("__USER_ID__", sys.argv[2]))' "$gov_revoke_url" "$gov_target_id")"
  t_grant0="$(date +%s)"
  code="$(api_to "$gov_grant_method" "$grant_url" "$gov_admin_token" "$gov_grant_body")"
  if [[ "$code" == "200" || "$code" == "201" || "$code" == "204" ]]; then
    pass "E-14 grant SIMULATION_ENGINEER to $gov_target_user ok (http=$code)"
    grant_ok=1
  else
    fail "E-14 grant SIMULATION_ENGINEER expected 200/201/204, got http=${code:-none} body=$(body_snippet)"
    grant_ok=0
  fi

  post_grant_token=""
  if (( grant_ok )); then
    gov_task_ok=0
    while :; do
      do_login "$gov_target_user" "$gov_target_pass"
      if [[ "$login_code" == "200" && -n "$login_token" ]]; then
        post_grant_token="$login_token"
        code="$(api GET "$core_url/api/simulation/models" "$post_grant_token")"
        if [[ "$code" == "200" ]]; then
          if [[ -z "$model14_id" ]]; then
            code2="$(api POST "$core_url/api/simulation/models/built-in/IEEE_14/instantiate" "$post_grant_token" "")"
            model14_id="$(bget id)"
          fi
          t_body="{\"name\":\"ec1-gov-grant-$(date +%Y%m%d%H%M%S)\",\"taskType\":\"LOAD_FLOW\",\"modelId\":\"$model14_id\",\"parameters\":{\"mode\":\"AC\"}}"
          code="$(api POST "$core_url/api/simulation/tasks" "$post_grant_token" "$t_body")"
          if [[ "$code" == "202" ]]; then
            gov_task_ok=1
            break
          fi
        fi
      fi
      if (( $(date +%s) - t_grant0 >= 5 )); then
        break
      fi
      sleep 1
    done
    if (( gov_task_ok )); then
      pass "E-14 grant effective <=5s: target GET /api/simulation/models 200 and POST task 202"
    else
      fail "E-14 grant not effective within 5s: target cannot GET models 200 and POST task 202 (last http=${code:-none})"
    fi
  fi

  if [[ -z "$post_grant_token" && -n "$pre_gov_token" ]]; then
    post_grant_token="$pre_gov_token"
  fi

  code="$(api_to "$gov_revoke_method" "$revoke_url" "$gov_admin_token" "$gov_revoke_body")"
  if [[ "$code" == "200" || "$code" == "201" || "$code" == "204" ]]; then
    pass "E-14 revoke SIMULATION_ENGINEER from $gov_target_user ok (http=$code)"
    revoke_ok=1
  else
    fail "E-14 revoke SIMULATION_ENGINEER expected 200/201/204, got http=${code:-none} body=$(body_snippet)"
    revoke_ok=0
  fi

  if [[ -n "$post_grant_token" ]]; then
    for ep in "/api/simulation/models/built-in" "/api/simulation/tasks"; do
      code="$(api GET "$core_url$ep" "$post_grant_token")"
      sim_err="$(bget simulationErrorCode)"
      if [[ "$code" == "403" && "$sim_err" == "SIM-403-001" ]]; then
        pass "E-14 revoked old JWT GET $ep -> 403 SIM-403-001"
      else
        fail "E-14 revoked old JWT GET $ep expected 403 SIM-403-001, got http=${code:-none} simulationErrorCode=${sim_err:-none}"
      fi
    done
  else
    fail "E-14 revoked old JWT check blocked: no pre-revoke JWT captured"
  fi

  # 审计：本次授予 + 撤销至少 2 条
  audit_urls=""
  if [[ -n "${EC1_AUDIT_URL:-}" ]]; then
    audit_urls="$EC1_AUDIT_URL"
  else
    audit_urls="$core_url/api/admin/audit-logs?pageSize=200
$core_url/api/admin/audits?pageSize=200
$core_url/api/audit-logs?pageSize=200
$core_url/api/audits?pageSize=200"
  fi
  audit_checked=0
  audit_cnt=0
  while IFS= read -r au; do
    [[ -z "$au" ]] && continue
    code="$(api GET "$au" "$gov_admin_token")"
    if [[ "$code" == "200" ]]; then
      audit_checked=1
      audit_cnt="$(python3 - "$body_file" "$gov_target_id" "$gov_target_user" <<'PY'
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
    low = raw.lower()
    target_hit = bool(uid and uid in raw) or bool(uname and uname.lower() in low)
    action_hit = (
        "role_grant" in low
        or "role_revoke" in low
        or "role grant" in low
        or "role revoke" in low
    )
    if target_hit and action_hit:
        cnt += 1
print(cnt)
PY
)"
      break
    fi
  done <<< "$audit_urls"
  if (( ! audit_checked )); then
    fail "E-14 audit query unavailable on default endpoints (set EC1_AUDIT_URL to registered audit endpoint)"
  elif [[ "$audit_cnt" =~ ^[0-9]+$ ]] && (( audit_cnt >= 2 )); then
    pass "E-14 audit records for grant+revoke >= 2 (count=$audit_cnt)"
  else
    fail "E-14 audit records expected >= 2 for $gov_target_user, got '${audit_cnt:-none}'"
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
echo "ec1-smoke: all checks passed (E-1 ~ E-14, skips=$skips, wall-clock ${elapsed}s)"
exit 0
