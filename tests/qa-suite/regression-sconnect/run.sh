#!/usr/bin/env bash
# SConnect 4.4.1 原功能回归（Sprint 1 / 4.4.2 门禁，轨道 B：tester-reg-a）
#
#   tests/qa-suite/regression-sconnect/run.sh                 # 运行全部回归组 B-1 ~ B-8
#   tests/qa-suite/regression-sconnect/run.sh --group B-2     # 只运行指定组
#   tests/qa-suite/regression-sconnect/run.sh --list          # 列出组与 TC 编号
#
# 退出码：所有检查通过 -> 0；任一检查失败 -> 1（阻断流水线）。
# 日志：默认写到 ${TMPDIR:-/tmp}/rega-logs/regression-<timestamp>.log（不在仓库目录留临时文件）。
#
# 环境变量（全部可覆盖，带默认值）：
#   REGA_CORE_URL          core 基地址               默认 http://localhost:28280（容器 demo；dev 为 28180）
#   REGA_FRONTEND_URL      webconsole 基地址         默认 http://localhost:28200
#   REGA_TENANT_USER       租户管理员账号           默认 tenant@sconnect.org
#   REGA_TENANT_PASS       租户管理员口令           默认 tenant
#   REGA_SYSADMIN_USER     系统管理员账号           默认 admin@sconnect.org
#   REGA_SYSADMIN_PASS     系统管理员口令           默认 admin
#   REGA_CUSTOMER_USER     普通用户账号             默认 customer@sconnect.org
#   REGA_CUSTOMER_PASS     普通用户口令             默认 customer
#   REGA_LOG_DIR           日志与基线目录           默认 ${TMPDIR:-/tmp}/rega-logs
#   REGA_HTTP_TRANSPORT_URL connectivity HTTP 传输   默认 http://localhost:28281
#   REGA_SWAGGER_URL       Swagger UI 基地址         默认 http://localhost:28288
#   REGA_EDGE_URL          edgeruntime 基地址        默认 http://localhost:28290
#   REGA_EXECUTOR_URL      integration-executor      默认 http://localhost:28291
#   REGA_REPORT_URL        report 服务基地址         默认 http://localhost:28292
#   REGA_MQTT_HOST/PORT    MQTT 传输监听             默认 127.0.0.1 / 28260（dev 为 1883）
#   REGA_COAP_PORT/LWM2M_PORT/SNMP_PORT UDP 监听     默认 5683 / 5685 / 1620
#   REGA_PG_HOST/PORT/DB/USER/PASS PostgreSQL        默认 localhost / 28250 / sconnect / postgres / postgres
#   REGA_MIGRATE_CMD       B-7 迁移幂等检查命令（连续执行两次，均须 exit 0）
#   REGA_CONNECTIVITY_BASELINE 连接层只读基线文件路径（默认 $REGA_LOG_DIR/connectivity-baseline.sha256）
#
# 只读复用：script/deploy/scenarios.py（如 alarm/rulechain 场景）与时序查询端点保持只读引用，不修改原脚本。
set -uo pipefail

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../.." && pwd)"

core_url="${REGA_CORE_URL:-http://localhost:28280}"
frontend_url="${REGA_FRONTEND_URL:-http://localhost:28200}"
tenant_user="${REGA_TENANT_USER:-tenant@sconnect.org}"
tenant_pass="${REGA_TENANT_PASS:-tenant}"
sysadmin_user="${REGA_SYSADMIN_USER:-admin@sconnect.org}"
sysadmin_pass="${REGA_SYSADMIN_PASS:-admin}"
customer_user="${REGA_CUSTOMER_USER:-customer@sconnect.org}"
customer_pass="${REGA_CUSTOMER_PASS:-customer}"
log_dir="${REGA_LOG_DIR:-${TMPDIR:-/tmp}/rega-logs}"
http_transport_url="${REGA_HTTP_TRANSPORT_URL:-http://localhost:28281}"
swagger_url="${REGA_SWAGGER_URL:-http://localhost:28288}"
edge_url="${REGA_EDGE_URL:-http://localhost:28290}"
executor_url="${REGA_EXECUTOR_URL:-http://localhost:28291}"
report_url="${REGA_REPORT_URL:-http://localhost:28292}"
mqtt_host="${REGA_MQTT_HOST:-127.0.0.1}"
mqtt_port="${REGA_MQTT_PORT:-28260}"
coap_port="${REGA_COAP_PORT:-5683}"
lwm2m_port="${REGA_LWM2M_PORT:-5685}"
snmp_port="${REGA_SNMP_PORT:-1620}"
pg_host="${REGA_PG_HOST:-localhost}"
pg_port="${REGA_PG_PORT:-28250}"
pg_db="${REGA_PG_DB:-sconnect}"
pg_user="${REGA_PG_USER:-postgres}"
pg_pass="${REGA_PG_PASS:-postgres}"
migrate_cmd="${REGA_MIGRATE_CMD:-}"

group="all"
body_file=""

usage() {
  sed -n '2,33p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//'
}

list_groups() {
  cat <<'EOF'
B-1  认证与账号          TC-REGA-001 ~ TC-REGA-005
B-2  设备与遥测          TC-REGA-006 ~ TC-REGA-010
B-3  协议接入与只读保护  TC-REGA-011 ~ TC-REGA-014
B-4  规则链与平台告警    TC-REGA-015 ~ TC-REGA-017
B-5  看板前端与原 WS     TC-REGA-018 ~ TC-REGA-022
B-6  边缘与后台服务      TC-REGA-023 ~ TC-REGA-025
B-7  数据库与初始化      TC-REGA-026 ~ TC-REGA-028
B-8  部署入口与健康检查  TC-REGA-029 ~ TC-REGA-031
all  全部组 B-1 ~ B-8
EOF
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --group)
      [[ $# -ge 2 ]] || { echo "run.sh: --group requires a value" >&2; exit 2; }
      group="$2"; shift 2 ;;
    --group=*)
      group="${1#*=}"; shift ;;
    --list)
      list_groups; exit 0 ;;
    -h|--help)
      usage; exit 0 ;;
    *)
      echo "run.sh: unknown argument: $1" >&2; usage >&2; exit 2 ;;
  esac
done

case "$group" in
  B-1|B-2|B-3|B-4|B-5|B-6|B-7|B-8|all) ;;
  *) echo "run.sh: unknown group: $group (expected B-1..B-8 or all)" >&2; exit 2 ;;
esac

mkdir -p "$log_dir" || { echo "run.sh: cannot create log dir $log_dir" >&2; exit 2; }
stamp="$(date +%Y%m%d-%H%M%S)"
log_file="$log_dir/regression-$stamp.log"
body_file="$log_dir/last-body-$stamp.json"

failures=0
pass() { printf '  [ok]   %s\n' "$1"; }
fail() { printf '  [FAIL] %s\n' "$1"; failures=$((failures + 1)); }
section() { printf '\n== %s\n' "$1"; }

# curl 统一超时：--connect-timeout 3 --max-time 10
# api <method> <url> [bearer] [json-body]  -> 打印 HTTP 状态码，响应体写入 $body_file
api() {
  local method="$1" url="$2" tok="${3:-}" data="${4:-}"
  local args=(-s --connect-timeout 3 --max-time 10 -o "$body_file" -w '%{http_code}' -X "$method" "$url")
  if [[ -n "$tok" ]]; then args+=(-H "X-Authorization: Bearer $tok"); fi
  if [[ -n "$data" ]]; then args+=(-H 'Content-Type: application/json' -d "$data"); fi
  curl "${args[@]}" 2>/dev/null
}

http_code() {
  curl -s -o /dev/null -w '%{http_code}' --connect-timeout 3 --max-time 10 "$@" 2>/dev/null
}

jget() { # $1 = dotted path（从 stdin 读 JSON）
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
' "$1"
}

approx() { # $1 actual, $2 expected, tolerance 1e-4（绝对或相对）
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

login_token() { # $1 user, $2 pass -> token（也写入 $body_file）
  api POST "$core_url/api/auth/login" "" "{\"username\":\"$1\",\"password\":\"$2\"}" >/dev/null
  jget token < "$body_file"
}

group_b1() {
  section "B-1 认证与账号 (TC-REGA-001 ~ TC-REGA-005)"
  local code body token

  # TC-REGA-001 租户账号登录 200 并返回 token
  code="$(api POST "$core_url/api/auth/login" "" "{\"username\":\"$tenant_user\",\"password\":\"$tenant_pass\"}")"
  body="$(cat "$body_file" 2>/dev/null)"
  token="$(printf '%s' "$body" | jget token)"
  if [[ "$code" == "200" && -n "$token" ]]; then
    pass "[B-1] TC-REGA-001 tenant login 200 with token ($tenant_user)"
  else
    fail "[B-1] TC-REGA-001 tenant login expected 200+token, got http=${code:-none}"
  fi

  # TC-REGA-002 登录响应含 refreshToken 且 token 可访问 /api/auth/user
  local refresh
  refresh="$(printf '%s' "$body" | jget refreshToken)"
  local user_code
  user_code="$(api GET "$core_url/api/auth/user" "$token")"
  if [[ -n "$refresh" && "$user_code" == "200" ]]; then
    pass "[B-1] TC-REGA-002 refreshToken present and /api/auth/user 200"
  else
    fail "[B-1] TC-REGA-002 refreshToken/user check failed (refreshToken=${refresh:+present}, /api/auth/user=${user_code:-none})"
  fi

  # TC-REGA-003 三个既有角色登录与 authority
  local role
  for role in "SYS_ADMIN:$sysadmin_user:$sysadmin_pass" "TENANT_ADMIN:$tenant_user:$tenant_pass" "CUSTOMER_USER:$customer_user:$customer_pass"; do
    local want="${role%%:*}"
    local rest="${role#*:}"
    local u="${rest%%:*}"
    local p="${rest#*:}"
    local t
    t="$(login_token "$u" "$p")"
    local auth=""
    if [[ -n "$t" ]]; then
      api GET "$core_url/api/auth/user" "$t" >/dev/null
      auth="$(jget authority < "$body_file")"
    fi
    if [[ -n "$t" && "$auth" == *"$want"* ]]; then
      pass "[B-1] TC-REGA-003 role $want login ok, authority=$auth"
    else
      fail "[B-1] TC-REGA-003 role $want login/authority failed (token=${t:+present}, authority=${auth:-none})"
    fi
  done

  # TC-REGA-004 错误口令不签发令牌
  code="$(api POST "$core_url/api/auth/login" "" "{\"username\":\"$tenant_user\",\"password\":\"definitely-wrong-password\"}")"
  local bad_token
  bad_token="$(jget token < "$body_file")"
  if [[ "$code" == "401" || "$code" == "400" ]] && [[ -z "$bad_token" ]]; then
    pass "[B-1] TC-REGA-004 wrong password rejected (http=$code, no token)"
  else
    fail "[B-1] TC-REGA-004 wrong password expected 401/400 without token, got http=${code:-none} token=${bad_token:+present}"
  fi

  # TC-REGA-005 管理侧账号列表（TENANT_ADMIN / SYS_ADMIN）
  local admin_role
  for admin_role in "TENANT_ADMIN:$tenant_user:$tenant_pass" "SYS_ADMIN:$sysadmin_user:$sysadmin_pass"; do
    local want="${admin_role%%:*}" rest="${admin_role#*:}" u="${rest%%:*}" p="${rest#*:}"
    local t
    t="$(login_token "$u" "$p")"
    code="$(api GET "$core_url/api/users?pageSize=5&page=0" "$t")"
    if [[ "$code" == "200" ]] && grep -q '"data"' "$body_file" 2>/dev/null; then
      pass "[B-1] TC-REGA-005 $want can list users (/api/users 200)"
    else
      fail "[B-1] TC-REGA-005 $want /api/users expected 200 with data, got http=${code:-none}"
    fi
  done
}

group_b2() {
  section "B-2 设备与遥测 (TC-REGA-006 ~ TC-REGA-010)"
  local token
  token="$(login_token "$tenant_user" "$tenant_pass")"
  if [[ -z "$token" ]]; then
    fail "[B-2] TC-REGA-006..010 blocked: tenant login failed ($core_url/api/auth/login)"
    return
  fi

  local dev_name="rega-device-$(date +%s)-$$"
  local code device_id creds

  # TC-REGA-006 设备创建
  code="$(api POST "$core_url/api/device" "$token" "{\"name\":\"$dev_name\",\"type\":\"default\"}")"
  device_id="$(jget id.id < "$body_file")"
  if [[ "$code" == "200" && -n "$device_id" ]]; then
    pass "[B-2] TC-REGA-006 device created ($device_id)"
  else
    fail "[B-2] TC-REGA-006 device create expected 200+id, got http=${code:-none}"
    return
  fi

  # TC-REGA-007 设备凭证
  code="$(api GET "$core_url/api/device/$device_id/credentials" "$token")"
  creds="$(jget credentialsId < "$body_file")"
  if [[ "$code" == "200" && -n "$creds" ]]; then
    pass "[B-2] TC-REGA-007 device credentials present"
  else
    fail "[B-2] TC-REGA-007 device credentials expected 200+credentialsId, got http=${code:-none}"
    return
  fi

  # TC-REGA-008 HTTP 网关遥测上报 temperature=42
  code="$(api POST "$http_transport_url/api/v1/$creds/telemetry" "" '{"temperature":42}')"
  if [[ "$code" == "200" ]]; then
    pass "[B-2] TC-REGA-008 HTTP telemetry accepted (temperature=42)"
  else
    fail "[B-2] TC-REGA-008 HTTP telemetry expected 200, got http=${code:-none} ($http_transport_url)"
  fi

  # TC-REGA-009 core 回读 temperature=42
  local value="" i
  for i in 1 2 3 4 5 6 7 8 9 10; do
    sleep 1
    code="$(api GET "$core_url/api/plugins/telemetry/DEVICE/$device_id/values/timeseries?keys=temperature" "$token")"
    value="$(jget temperature.0.value < "$body_file")"
    [[ -n "$value" ]] && break
  done
  if [[ -n "$value" && "$(approx "$value" 42)" == "yes" ]]; then
    pass "[B-2] TC-REGA-009 core readback temperature=$value (expected 42)"
  else
    fail "[B-2] TC-REGA-009 core readback expected 42, got '${value:-empty}' (http=${code:-none})"
  fi

  # TC-REGA-010 时序窗口查询
  local now_ms start_ms end_ms
  now_ms="$(date +%s%3N 2>/dev/null || echo 0)"
  if [[ "$now_ms" == "0" ]]; then
    now_ms="$(python3 -c 'import time;print(int(time.time()*1000))')"
  fi
  start_ms=$((now_ms - 300000))
  end_ms=$((now_ms + 5000))
  code="$(api GET "$core_url/api/plugins/telemetry/DEVICE/$device_id/values/timeseries?keys=temperature&startTs=$start_ms&endTs=$end_ms&limit=100" "$token")"
  if [[ "$code" == "200" ]] && grep -q '"temperature"' "$body_file" 2>/dev/null; then
    pass "[B-2] TC-REGA-010 time-window timeseries query returned points"
  else
    fail "[B-2] TC-REGA-010 time-window query expected 200 with temperature points, got http=${code:-none}"
  fi
}

group_b3() {
  section "B-3 协议接入与只读保护 (TC-REGA-011 ~ TC-REGA-014)"

  # TC-REGA-011 HTTP 传输健康
  local code
  code="$(http_code "$http_transport_url/actuator/health")"
  if [[ "$code" == "200" ]]; then
    pass "[B-3] TC-REGA-011 connectivity HTTP transport health 200"
  else
    fail "[B-3] TC-REGA-011 connectivity HTTP transport health expected 200, got ${code:-none} ($http_transport_url/actuator/health)"
  fi

  # TC-REGA-012 MQTT 监听
  if timeout 3 bash -c "exec 3<>/dev/tcp/$mqtt_host/$mqtt_port" 2>/dev/null; then
    pass "[B-3] TC-REGA-012 MQTT listener reachable ($mqtt_host:$mqtt_port)"
  else
    fail "[B-3] TC-REGA-012 MQTT listener unreachable ($mqtt_host:$mqtt_port)"
  fi

  # TC-REGA-013 connectivity 只读保护（文件树哈希基线）
  local conn_dir="$repo_root/deliverable/connectivity"
  local baseline="${REGA_CONNECTIVITY_BASELINE:-$log_dir/connectivity-baseline.sha256}"
  if [[ -d "$conn_dir" ]]; then
    local digest
    digest="$(cd "$repo_root" && find deliverable/connectivity -type f -print0 | sort -z | xargs -0 sha256sum 2>/dev/null | sha256sum | awk '{print $1}')"
    if [[ -f "$baseline" ]]; then
      local want
      want="$(awk '{print $1}' "$baseline")"
      if [[ -n "$digest" && "$digest" == "$want" ]]; then
        pass "[B-3] TC-REGA-013 deliverable/connectivity unchanged (sha256=$digest)"
      else
        fail "[B-3] TC-REGA-013 deliverable/connectivity changed (expected=$want actual=$digest)"
      fi
    else
      printf '%s  deliverable/connectivity\n' "$digest" > "$baseline"
      pass "[B-3] TC-REGA-013 deliverable/connectivity baseline recorded (sha256=$digest, file=$baseline)"
    fi
  else
    fail "[B-3] TC-REGA-013 deliverable/connectivity not present at $conn_dir"
  fi

  # TC-REGA-014 CoAP / LwM2M / SNMP UDP 监听
  if ! command -v ss >/dev/null 2>&1; then
    fail "[B-3] TC-REGA-014 ss unavailable, cannot check UDP listeners ($coap_port/$lwm2m_port/$snmp_port)"
    return
  fi
  local udp_out proto port
  udp_out="$(ss -lun 2>/dev/null || true)"
  for proto in "coap:$coap_port" "lwm2m:$lwm2m_port" "snmp:$snmp_port"; do
    port="${proto#*:}"
    if printf '%s\n' "$udp_out" | grep -qE "[:.]${port}[[:space:]]"; then
      pass "[B-3] TC-REGA-014 ${proto%%:*} listener on udp/$port"
    else
      fail "[B-3] TC-REGA-014 ${proto%%:*} listener missing on udp/$port"
    fi
  done
}

group_b4() {
  section "B-4 规则链与平台告警 (TC-REGA-015 ~ TC-REGA-017)"
  local token code
  token="$(login_token "$tenant_user" "$tenant_pass")"
  if [[ -z "$token" ]]; then
    fail "[B-4] TC-REGA-015..017 blocked: tenant login failed"
    return
  fi

  # TC-REGA-015 规则链列表
  code="$(api GET "$core_url/api/ruleChains?pageSize=5&page=0" "$token")"
  if [[ "$code" == "200" ]] && grep -q '"data"' "$body_file" 2>/dev/null; then
    pass "[B-4] TC-REGA-015 ruleChains list 200"
  else
    fail "[B-4] TC-REGA-015 ruleChains list expected 200 with data, got http=${code:-none}"
  fi

  # TC-REGA-016 告警列表
  code="$(api GET "$core_url/api/alarms?pageSize=5&page=0" "$token")"
  if [[ "$code" == "200" ]] && grep -q '"data"' "$body_file" 2>/dev/null; then
    pass "[B-4] TC-REGA-016 alarms list 200"
  else
    fail "[B-4] TC-REGA-016 alarms list expected 200 with data, got http=${code:-none}"
  fi

  # TC-REGA-017 告警规则/计算字段列表
  code="$(api GET "$core_url/api/calculatedFields?pageSize=5&page=0" "$token")"
  if [[ "$code" == "200" ]] && grep -q '"data"' "$body_file" 2>/dev/null; then
    pass "[B-4] TC-REGA-017 calculatedFields (alarm rules) list 200"
  else
    fail "[B-4] TC-REGA-017 calculatedFields list expected 200 with data, got http=${code:-none}"
  fi
}

group_b5() {
  section "B-5 看板前端与原 WS (TC-REGA-018 ~ TC-REGA-022)"
  local code token
  token="$(login_token "$tenant_user" "$tenant_pass")"

  # TC-REGA-018 控制台前门
  code="$(http_code "$frontend_url/")"
  if [[ "$code" == "200" ]]; then
    pass "[B-5] TC-REGA-018 webconsole front door 200 ($frontend_url)"
  else
    fail "[B-5] TC-REGA-018 webconsole front door expected 200, got ${code:-none} ($frontend_url)"
  fi

  # TC-REGA-019 前端健康端点
  code="$(http_code "$frontend_url/healthz-web")"
  if [[ "$code" == "200" ]]; then
    pass "[B-5] TC-REGA-019 webconsole /healthz-web 200"
  else
    fail "[B-5] TC-REGA-019 webconsole /healthz-web expected 200, got ${code:-none}"
  fi

  # TC-REGA-020 前端 /api 代理到 core
  code="$(http_code "$frontend_url/api/noauth/system/development")"
  if [[ "$code" == "200" ]]; then
    pass "[B-5] TC-REGA-020 webconsole /api proxy reaches core (200)"
  else
    fail "[B-5] TC-REGA-020 webconsole /api proxy expected 200, got ${code:-none}"
  fi

  # TC-REGA-021 既有看板列表
  if [[ -z "$token" ]]; then
    fail "[B-5] TC-REGA-021 blocked: tenant login failed"
  else
    code="$(api GET "$core_url/api/dashboards?pageSize=5&page=0" "$token")"
    if [[ "$code" == "200" ]] && grep -q '"data"' "$body_file" 2>/dev/null; then
      pass "[B-5] TC-REGA-021 dashboards list 200"
    else
      fail "[B-5] TC-REGA-021 dashboards list expected 200 with data, got http=${code:-none}"
    fi
  fi

  # TC-REGA-022 原 /api/ws 通道握手 101
  code="$(curl -s -o /dev/null -w '%{http_code}' --connect-timeout 3 --max-time 5 --http1.1 \
    -H 'Connection: Upgrade' -H 'Upgrade: websocket' \
    -H 'Sec-WebSocket-Version: 13' -H 'Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==' \
    "$core_url/api/ws" 2>/dev/null)"
  if [[ "$code" == "101" ]]; then
    pass "[B-5] TC-REGA-022 /api/ws websocket handshake 101"
  else
    fail "[B-5] TC-REGA-022 /api/ws expected 101, got ${code:-none}"
  fi
}

group_b6() {
  section "B-6 边缘与后台服务 (TC-REGA-023 ~ TC-REGA-025)"
  local code

  # TC-REGA-023 edgeruntime 健康
  code="$(http_code "$edge_url/actuator/health")"
  if [[ "$code" == "200" ]]; then
    pass "[B-6] TC-REGA-023 edgeruntime health 200 ($edge_url)"
  else
    fail "[B-6] TC-REGA-023 edgeruntime health expected 200, got ${code:-none} ($edge_url)"
  fi

  # TC-REGA-024 integration-executor 健康
  code="$(http_code "$executor_url/actuator/health")"
  if [[ "$code" == "200" ]]; then
    pass "[B-6] TC-REGA-024 integration-executor health 200 ($executor_url)"
  else
    fail "[B-6] TC-REGA-024 integration-executor health expected 200, got ${code:-none} ($executor_url)"
  fi

  # TC-REGA-025 report 服务健康
  code="$(http_code "$report_url/actuator/health")"
  if [[ "$code" == "200" ]]; then
    pass "[B-6] TC-REGA-025 report service health 200 ($report_url)"
  else
    fail "[B-6] TC-REGA-025 report service health expected 200, got ${code:-none} ($report_url)"
  fi
}

pg_query() {
  PGPASSWORD="$pg_pass" psql -h "$pg_host" -p "$pg_port" -U "$pg_user" -d "$pg_db" -tAc "$1" 2>/dev/null
}

group_b7() {
  section "B-7 数据库与初始化 (TC-REGA-026 ~ TC-REGA-028)"
  if ! command -v psql >/dev/null 2>&1; then
    fail "[B-7] TC-REGA-026..028 blocked: psql not installed (expected postgresql client for $pg_host:$pg_port/$pg_db)"
  else
    # TC-REGA-026 109 张表基线与既有核心表
    local tables core_tables
    tables="$(pg_query "SELECT count(*) FROM information_schema.tables WHERE table_schema='public' AND table_type='BASE TABLE';")"
    core_tables="$(pg_query "SELECT count(*) FROM information_schema.tables WHERE table_schema='public' AND table_name IN ('device','tenant','alarm','rule_chain');")"
    if [[ "$tables" =~ ^[0-9]+$ && "$tables" -ge 109 && "$core_tables" == "4" ]]; then
      pass "[B-7] TC-REGA-026 base tables=$tables (>=109) and 4 core tables present"
    else
      fail "[B-7] TC-REGA-026 expected tables>=109 and 4 core tables, got tables=${tables:-query-failed} core_tables=${core_tables:-query-failed}"
    fi

    # TC-REGA-027 迁移幂等（连续两次 exit 0）
    if [[ -z "$migrate_cmd" ]]; then
      fail "[B-7] TC-REGA-027 REGA_MIGRATE_CMD not set (e.g. migrator command run twice must exit 0)"
    else
      local rc1 rc2
      eval "$migrate_cmd" >/dev/null 2>&1; rc1=$?
      eval "$migrate_cmd" >/dev/null 2>&1; rc2=$?
      if [[ "$rc1" == "0" && "$rc2" == "0" ]]; then
        pass "[B-7] TC-REGA-027 migration idempotent (run1=0, run2=0)"
      else
        fail "[B-7] TC-REGA-027 migration idempotency failed (run1=$rc1, run2=$rc2)"
      fi
    fi

    # TC-REGA-028 种子数据未被迁移破坏
    local tenants devices alarms
    tenants="$(pg_query "SELECT count(*) FROM tenant;")"
    devices="$(pg_query "SELECT count(*) FROM device;")"
    alarms="$(pg_query "SELECT count(*) FROM alarm;")"
    if [[ "$tenants" =~ ^[0-9]+$ && "$tenants" -ge 1 && "$devices" =~ ^[0-9]+$ && "$alarms" =~ ^[0-9]+$ ]]; then
      pass "[B-7] TC-REGA-028 seed counts readable (tenant=$tenants device=$devices alarm=$alarms)"
    else
      fail "[B-7] TC-REGA-028 seed count query failed (tenant=${tenants:-none} device=${devices:-none} alarm=${alarms:-none})"
    fi
  fi
}

group_b8() {
  section "B-8 部署入口与健康检查 (TC-REGA-029 ~ TC-REGA-031)"
  local code status

  # TC-REGA-029 core 健康 UP
  code="$(api GET "$core_url/actuator/health" "")"
  status="$(jget status < "$body_file")"
  if [[ "$code" == "200" && "$status" == "UP" ]]; then
    pass "[B-8] TC-REGA-029 core health 200 UP ($core_url)"
  else
    fail "[B-8] TC-REGA-029 core health expected 200 UP, got http=${code:-none} status=${status:-none}"
  fi

  # TC-REGA-030 Swagger UI
  code="$(http_code "$swagger_url/")"
  if [[ "$code" == "200" ]]; then
    pass "[B-8] TC-REGA-030 Swagger UI 200 ($swagger_url)"
  else
    fail "[B-8] TC-REGA-030 Swagger UI expected 200, got ${code:-none} ($swagger_url)"
  fi

  # TC-REGA-031 script/xcontainers.sh smoke 入口
  local script="$repo_root/script/xcontainers.sh"
  if [[ -f "$script" ]] && bash -n "$script" 2>/dev/null && grep -q 'smoke)' "$script"; then
    pass "[B-8] TC-REGA-031 script/xcontainers.sh smoke entry present and syntax ok"
  else
    fail "[B-8] TC-REGA-031 script/xcontainers.sh smoke entry missing or invalid ($script)"
  fi
}

main() {
  echo "== SConnect 4.4.1 regression (tester-reg-a) group=$group"
  echo "   core=$core_url frontend=$frontend_url http-transport=$http_transport_url"
  echo "   log=$log_file"

  case "$group" in
    B-1) group_b1 ;;
    B-2) group_b2 ;;
    B-3) group_b3 ;;
    B-4) group_b4 ;;
    B-5) group_b5 ;;
    B-6) group_b6 ;;
    B-7) group_b7 ;;
    B-8) group_b8 ;;
    all)
      group_b1; group_b2; group_b3; group_b4
      group_b5; group_b6; group_b7; group_b8
      ;;
  esac

  echo
  if (( failures > 0 )); then
    echo "rega-regression: $failures check(s) failed (group=$group)"
    return 1
  fi
  echo "rega-regression: all checks passed (group=$group)"
  return 0
}

main 2>&1 | tee "$log_file"
rc="${PIPESTATUS[0]}"
rm -f "$body_file" 2>/dev/null || true
exit "$rc"
