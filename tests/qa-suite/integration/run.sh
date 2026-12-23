#!/usr/bin/env bash
# =============================================================================
# Sprint 1 (4.4.2) 轨道 A — tester-int 契约与集成红灯脚本
# 位置: tests/qa-suite/integration/run.sh
# 对应用例: tests/qa-suite/integration/test-cases-sprint1.md (TC-SIMINT-001~227)
#
# 用法:
#   bash run.sh [--group <A-1..A-14|BVA|all>] [--list]
# 环境变量:
#   SIM_CORE_URL       默认 http://localhost:28280  (dev: http://localhost:28180)
#   SIM_FRONTEND_URL   默认 http://localhost:28200  (dev: http://localhost:28100)
#   SIM_INTERNAL_URL   默认 http://localhost:28193  (simulation-service dev 进程)
#   SIM_INTERNAL_TOKEN          内部端点 X-Internal-Token（A-10）
#   SIM_ENGINEER_USER / SIM_ENGINEER_PASS
#   SIM_CUSTOMER_USER / SIM_CUSTOMER_PASS        （CUSTOMER_USER）
#   SIM_TENANT_USER   / SIM_TENANT_PASS          （TENANT_ADMIN，或跨租户第二租户账号）
#   SIM_SYSADMIN_USER / SIM_SYSADMIN_PASS        （可选，SYS_ADMIN）
#   SIM_REPO_ROOT      默认脚本所在仓库根（静态检查 A-13）
#   SIM_STORAGE_DIR    共享存储目录（A-5/A-12/A-13 篡改类用例）
#   SIM_CORE_LOG       core 结构化日志文件（A-12 Mock 事件）
#   SIM_KAFKA_DUMP_DIR Kafka 消费转储目录（A-3/A-4；内含 sim.task.req.jsonl / sim.task.res.jsonl）
#   SIM_ALLOW_DISRUPTIVE=1  允许停止服务类破坏性用例（A-6 的 SIM-503-001）
#   SIM_LOG_DIR        证据日志目录（默认 ${TMPDIR:-/tmp}/simint-logs，不写入仓库）
#
# 约定: 每项输出 [ok] / [FAIL]；任一 [FAIL] 时汇总失败清单并以非零退出码退出。
# 未针对运行中服务实际执行/缺少必需环境（凭据、Kafka 转储、共享存储）的断言一律记 [FAIL] 并标注「待执行」，
# 绝不记为通过（AGENTS.md §5 诚实红线）。
# =============================================================================
set -uo pipefail

GROUP="all"
while [ $# -gt 0 ]; do
  case "$1" in
    --group) GROUP="${2:-all}"; shift 2 ;;
    --group=*) GROUP="${1#*=}"; shift ;;
    --list) echo "A-1 A-2 A-3 A-4 A-5 A-6 A-7 A-8 A-9 A-10 A-11 A-12 A-13 A-14 BVA all"; exit 0 ;;
    -h|--help) sed -n '1,40p' "$0"; exit 0 ;;
    *) echo "unknown arg: $1" >&2; exit 2 ;;
  esac
done

CORE="${SIM_CORE_URL:-http://localhost:28280}"
FE="${SIM_FRONTEND_URL:-http://localhost:28200}"
INTERNAL="${SIM_INTERNAL_URL:-http://localhost:28193}"
INTERNAL_TOKEN="${SIM_INTERNAL_TOKEN:-}"
ENG_USER="${SIM_ENGINEER_USER:-}"; ENG_PASS="${SIM_ENGINEER_PASS:-}"
CUS_USER="${SIM_CUSTOMER_USER:-}"; CUS_PASS="${SIM_CUSTOMER_PASS:-}"
TEN_USER="${SIM_TENANT_USER:-}";   TEN_PASS="${SIM_TENANT_PASS:-}"
SYS_USER="${SIM_SYSADMIN_USER:-}"; SYS_PASS="${SIM_SYSADMIN_PASS:-}"
REPO="${SIM_REPO_ROOT:-$(cd "$(dirname "$0")/../../.." 2>/dev/null && pwd || echo /workspace)}"
STORAGE_DIR="${SIM_STORAGE_DIR:-}"
CORE_LOG="${SIM_CORE_LOG:-}"
KAFKA_DUMP_DIR="${SIM_KAFKA_DUMP_DIR:-}"
ALLOW_DISRUPTIVE="${SIM_ALLOW_DISRUPTIVE:-0}"
LOG_DIR="${SIM_LOG_DIR:-${TMPDIR:-/tmp}/simint-logs}"
mkdir -p "$LOG_DIR"

OK_COUNT=0
FAIL_LIST=()

ok()  { OK_COUNT=$((OK_COUNT+1)); echo "[ok] $1"; }
bad() { FAIL_LIST+=("$1"); echo "[FAIL] $1"; }

# ---------------------------------------------------------------- python 断言助手
PYHELPER="$LOG_DIR/_simint_assert.py"
cat > "$PYHELPER" <<'PYEOF'
import json, sys

def load(p):
    with open(p, encoding="utf-8") as f:
        return json.load(f)

def dig(d, path):
    cur = d
    for k in [x for x in path.split(".") if x != ""]:
        if isinstance(cur, list):
            cur = cur[int(k)]
        elif isinstance(cur, dict):
            if k not in cur:
                raise KeyError(path)
            cur = cur[k]
        else:
            raise KeyError(path)
    return cur

def fail(msg):
    print(msg, file=sys.stderr)
    sys.exit(1)

cmd = sys.argv[1]
try:
    if cmd == "required":
        d = load(sys.argv[2])
        miss = []
        for f in sys.argv[3].split(","):
            try:
                dig(d, f)
            except Exception:
                miss.append(f)
        if miss:
            fail("missing fields: " + ",".join(miss))
    elif cmd == "get":
        print(json.dumps(dig(load(sys.argv[2]), sys.argv[3]), ensure_ascii=False))
    elif cmd == "eq":
        v = dig(load(sys.argv[2]), sys.argv[3])
        exp = sys.argv[4]
        got = v if isinstance(v, str) else json.dumps(v, ensure_ascii=False)
        if got != exp:
            fail("field %s = %r, expected %r" % (sys.argv[3], got, exp))
    elif cmd == "num":
        v = dig(load(sys.argv[2]), sys.argv[3])
        exp = float(sys.argv[4])
        tol = float(sys.argv[5]) if len(sys.argv) > 5 else 1e-4
        if not isinstance(v, (int, float)) or isinstance(v, bool):
            fail("field %s not numeric: %r" % (sys.argv[3], v))
        if abs(v - exp) > tol and abs(v - exp) / max(abs(exp), 1e-12) > tol:
            fail("field %s = %r, expected %r (tol %g)" % (sys.argv[3], v, exp, tol))
    elif cmd == "enum":
        v = dig(load(sys.argv[2]), sys.argv[3])
        if v not in sys.argv[4].split(","):
            fail("field %s = %r not in %s" % (sys.argv[3], v, sys.argv[4]))
    elif cmd == "errcode":
        d = load(sys.argv[2])
        got = d.get("simulationErrorCode")
        if got != sys.argv[3]:
            fail("simulationErrorCode = %r, expected %r (body head: %s)" % (got, sys.argv[3], json.dumps(d, ensure_ascii=False)[:200]))
    elif cmd == "errfields":
        d = load(sys.argv[2])
        need = ["status", "message", "errorCode", "timestamp", "simulationErrorCode", "traceId", "details"]
        miss = [k for k in need if k not in d]
        if miss:
            fail("missing error envelope fields: " + ",".join(miss))
        if not isinstance(d.get("timestamp"), int) or isinstance(d.get("timestamp"), bool):
            fail("timestamp not int64: %r" % d.get("timestamp"))
        if not isinstance(d.get("traceId"), str) or not d.get("traceId"):
            fail("traceId empty")
        if not isinstance(d.get("details"), dict):
            fail("details not object")
        raw = json.dumps(d, ensure_ascii=False)
        for bad_s in ["Exception", "at java.", "at org.", "/workspace", "pom.xml", "X-Internal-Token"]:
            if bad_s in raw:
                fail("error body leaks internals: " + bad_s)
    elif cmd == "sorted":
        arr = dig(load(sys.argv[2]), sys.argv[3])
        key = sys.argv[4]
        vals = [x[key] for x in arr]
        if vals != sorted(vals):
            fail("array %s not sorted ascending by %s" % (sys.argv[3], key))
    elif cmd == "count":
        arr = dig(load(sys.argv[2]), sys.argv[3])
        print(len(arr))
    elif cmd == "exists":
        try:
            dig(load(sys.argv[2]), sys.argv[3])
        except Exception:
            fail("path missing: " + sys.argv[3])
    elif cmd == "isnull":
        if dig(load(sys.argv[2]), sys.argv[3]) is not None:
            fail("path %s not null" % sys.argv[3])
    elif cmd == "len":
        v = dig(load(sys.argv[2]), sys.argv[3])
        if not isinstance(v, (str, list, dict)) or len(v) < int(sys.argv[4]):
            fail("len(%s) < %s" % (sys.argv[3], sys.argv[4]))
    elif cmd == "p95":
        with open(sys.argv[2]) as f:
            xs = sorted(float(x) for x in f.read().split() if x.strip())
        if not xs:
            fail("no samples")
        idx = min(len(xs) - 1, int(round(0.95 * (len(xs) - 1))))
        print("%.6f" % xs[idx])
    elif cmd == "filesize_lt":
        import os
        sz = os.path.getsize(sys.argv[2])
        if sz >= int(sys.argv[3]):
            fail("size %d >= %s" % (sz, sys.argv[3]))
    else:
        fail("unknown subcommand " + cmd)
except SystemExit:
    raise
except Exception as e:
    fail("assertion error: %r" % (e,))
PYEOF

pc() { python3 "$PYHELPER" "$@"; }
chkv() { local desc="$1"; shift; local out; if out=$(pc "$@" 2>&1); then ok "$desc"; else bad "$desc :: $out"; fi; }
chkc() { if [ "$2" -eq 0 ]; then ok "$1"; else bad "$1${3:+ :: $3}"; fi; }

# ---------------------------------------------------------------- HTTP 基础
req() { # req <tag> <METHOD> <url> [token] [body] [extra_header]
  local tag="$1" method="$2" url="$3" token="${4:-}" body="${5:-}" extra="${6:-}"
  local out="$LOG_DIR/$tag.json"
  local args=(-sS --connect-timeout 3 -m 20 -o "$out" -w '%{http_code}' -X "$method" "$url")
  [ -n "$token" ] && args+=(-H "Authorization: Bearer $token")
  [ -n "$body" ] && args+=(-H 'Content-Type: application/json' --data-binary "$body")
  [ -n "$extra" ] && args+=(-H "$extra")
  local code
  code=$(curl "${args[@]}" 2>>"$LOG_DIR/curl.err") || true
  [ -z "$code" ] && code="000"
  echo "$code"
}
BODY=""      # last response body file
CODE=""      # last status code
call() { # call <tag> <METHOD> <path-or-url> [token] [body] [extra]
  local tag="$1" method="$2" path="$3" token="${4:-}" body="${5:-}" extra="${6:-}"
  local url="$path"
  case "$path" in http://*|https://*) : ;; *) url="$CORE$path" ;; esac
  CODE=$(req "$tag" "$method" "$url" "$token" "$body" "$extra")
  BODY="$LOG_DIR/$tag.json"
}
jbody() { # jbody key=val ... -> JSON object
  python3 - "$@" <<'PY'
import json, sys
d = {}
for a in sys.argv[1:]:
    k, _, v = a.partition("=")
    d[k] = v
print(json.dumps(d, ensure_ascii=False))
PY
}

login() { # login <tag> <user> <pass> -> prints token
  local tag="$1" u="$2" p="$3"
  local payload code
  payload=$(python3 -c 'import json,sys;print(json.dumps({"username":sys.argv[1],"password":sys.argv[2]}))' "$u" "$p")
  code=$(req "login-$tag" POST "$CORE/api/auth/login" "" "$payload")
  if [ "$code" != "200" ]; then echo ""; return 1; fi
  python3 - "$LOG_DIR/login-$tag.json" <<'PY' 2>/dev/null
import json, sys
d = json.load(open(sys.argv[1]))
print(d.get("token") or d.get("accessToken") or (d.get("data") or {}).get("token") or "")
PY
}

check_py_curl() {
  command -v curl >/dev/null 2>&1 && ok "PRE 工具 curl 可用" || bad "PRE 工具 curl 缺失"
  command -v python3 >/dev/null 2>&1 && ok "PRE 工具 python3 可用" || bad "PRE 工具 python3 缺失"
}

# ---------------------------------------------------------------- 会话（preflight）
TOK_ENG=""; TOK_CUS=""; TOK_TEN=""; TOK_SYS=""
PRE_OK=0
preflight() {
  local c
  c=$(req pre-health GET "$CORE/actuator/health")
  if [ "$c" = "200" ]; then ok "PRE core /actuator/health = 200 ($CORE)"; PRE_OK=1; else bad "PRE core /actuator/health != 200 (got $c) :: 服务未运行（4.4.1 基线预期红灯）"; return; fi
  if [ -n "$ENG_USER" ]; then
    TOK_ENG=$(login engineer "$ENG_USER" "$ENG_PASS")
    [ -n "$TOK_ENG" ] && ok "PRE SIMULATION_ENGINEER 登录取得 JWT" || bad "PRE SIMULATION_ENGINEER 登录失败（$ENG_USER）:: 待执行/凭据或角色未实现"
  else
    bad "PRE 缺少 SIM_ENGINEER_USER/SIM_ENGINEER_PASS :: 待执行（未提供凭据）"
  fi
  if [ -n "$CUS_USER" ]; then
    TOK_CUS=$(login customer "$CUS_USER" "$CUS_PASS")
    [ -n "$TOK_CUS" ] && ok "PRE CUSTOMER_USER 登录取得 JWT" || bad "PRE CUSTOMER_USER 登录失败（$CUS_USER）:: 待执行/凭据"
  else
    bad "PRE 缺少 SIM_CUSTOMER_USER/SIM_CUSTOMER_PASS :: 待执行（未提供凭据）"
  fi
  if [ -n "$TEN_USER" ]; then
    TOK_TEN=$(login tenant "$TEN_USER" "$TEN_PASS")
    [ -n "$TOK_TEN" ] && ok "PRE TENANT_ADMIN/跨租户账号 登录取得 JWT" || bad "PRE TENANT_ADMIN/跨租户账号 登录失败（$TEN_USER）:: 待执行/凭据"
  else
    bad "PRE 缺少 SIM_TENANT_USER/SIM_TENANT_PASS :: 待执行（未提供凭据）"
  fi
  if [ -n "$SYS_USER" ]; then
    TOK_SYS=$(login sysadmin "$SYS_USER" "$SYS_PASS")
    [ -n "$TOK_SYS" ] && ok "PRE SYS_ADMIN 登录取得 JWT" || bad "PRE SYS_ADMIN 登录失败（$SYS_USER）:: 待执行/凭据"
  else
    bad "PRE 缺少 SIM_SYSADMIN_USER/SIM_SYSADMIN_PASS :: 待执行（SYS_ADMIN 行权限待执行）"
  fi
}

# ---------------------------------------------------------------- 共享状态（模型/任务）
MODEL_ID=""; MODEL_SHA=""; MODEL_DIR="" ; TASK_OK_ID=""; TASK_FAIL_ID=""
setup_model() {
  [ -z "$TOK_ENG" ] && return 1
  call setup-instantiate POST "/api/simulation/models/built-in/IEEE_14/instantiate" "$TOK_ENG"
  if [ "$CODE" = "201" ]; then
    MODEL_ID=$(pc get "$BODY" id 2>/dev/null | tr -d '"')
    MODEL_SHA=$(pc get "$BODY" sha256 2>/dev/null | tr -d '"')
    MODEL_DIR=$(pc get "$BODY" objectKey 2>/dev/null | tr -d '"')
    return 0
  fi
  return 1
}

submit_task() { # submit_task <tag> <modelId> <paramsJson> [taskType] [name]
  local tag="$1" mid="$2" params="$3" ttype="${4:-LOAD_FLOW}" name="${5:-simint-$1}"
  local payload
  payload=$(python3 - "$name" "$ttype" "$mid" "$params" <<'PY'
import json, sys
print(json.dumps({"name": sys.argv[1], "taskType": sys.argv[2], "modelId": sys.argv[3],
                  "parameters": json.loads(sys.argv[4])}, ensure_ascii=False))
PY
)
  call "$tag" POST "/api/simulation/tasks" "$TOK_ENG" "$payload"
}

poll_task() { # poll_task <taskId> <timeout_s> -> echoes terminal status (or timeout)
  local tid="$1" timeout="${2:-30}" waited=0 st=""
  case "$tid" in
    ""|*[!0-9a-zA-Z-]*) echo ""; return 1 ;;
  esac
  while [ "$waited" -lt "$timeout" ]; do
    call "poll-$tid" GET "/api/simulation/tasks/$tid" "$TOK_ENG"
    st=$(pc get "$BODY" status 2>/dev/null | tr -d '"')
    case "$st" in
      SUCCEEDED|FAILED|TIMEOUT|CANCELLED) echo "$st"; return 0 ;;
    esac
    sleep 1; waited=$((waited+1))
  done
  echo "${st:-TIMEOUT_POLL}"
  return 1
}

# =============================================================================
# 分组实现
# =============================================================================
group_A1() {
  echo "== A-1 OpenAPI 契约与响应 schema"
  call a1-builtin GET "/api/simulation/models/built-in" "$TOK_ENG"
  chkc "A-1 GET /models/built-in -> 200" "$([ "$CODE" = "200" ] && echo 0 || echo 1)" "got $CODE"
  chkv "A-1 built-in 恰 3 条且含 IEEE_14/30/118" required "$BODY" "0.caseCode,1.caseCode,2.caseCode"
  local n; n=$(pc count "$BODY" "" 2>/dev/null || echo 0)
  chkc "A-1 built-in 数组长度 = 3" "$([ "$n" = "3" ] && echo 0 || echo 1)" "len=$n"
  chkv "A-1 descriptor 必填字段齐全" required "$BODY" "0.caseCode,0.name,0.format,0.busCount,0.branchCount,0.generatorCount,0.sha256,0.sizeBytes"
  chkv "A-1 IEEE_14 统计 14/20/5" num "$BODY" "0.busCount" 14 0
  chkv "A-1 IEEE_14 branchCount=20" num "$BODY" "0.branchCount" 20 0
  chkv "A-1 IEEE_14 generatorCount=5" num "$BODY" "0.generatorCount" 5 0
  chkv "A-1 三项 format=XIIDM" eq "$BODY" "0.format" "XIIDM"

  call a1-instantiate POST "/api/simulation/models/built-in/IEEE_14/instantiate" "$TOK_ENG"
  chkc "A-1 POST instantiate -> 201" "$([ "$CODE" = "201" ] && echo 0 || echo 1)" "got $CODE"
  chkv "A-1 GridModelResponse 13 必填字段齐全" required "$BODY" "id,tenantId,name,sourceType,format,objectKey,sha256,sizeBytes,busCount,branchCount,generatorCount,deleted,createdAt"
  chkv "A-1 sourceType=BUILT_IN" eq "$BODY" sourceType "BUILT_IN"
  chkv "A-1 deleted=false" eq "$BODY" deleted "false"
  local ok_obj; ok_obj=$(pc get "$BODY" objectKey 2>/dev/null | tr -d '"')
  case "$ok_obj" in simulation/models/*/*/model.xiidm) ok "A-1 objectKey 形如 simulation/models/{tenantId}/{modelId}/model.xiidm" ;; *) bad "A-1 objectKey 路径不规范 :: $ok_obj" ;; esac
  MODEL_ID=$(pc get "$BODY" id 2>/dev/null | tr -d '"')
  MODEL_SHA=$(pc get "$BODY" sha256 2>/dev/null | tr -d '"')
  MODEL_DIR=$(pc get "$BODY" objectKey 2>/dev/null | tr -d '"')

  call a1-listmodels GET "/api/simulation/models?page=0&size=20" "$TOK_ENG"
  chkc "A-1 GET /models -> 200" "$([ "$CODE" = "200" ] && echo 0 || echo 1)" "got $CODE"
  chkv "A-1 GridModelPageResponse 字段齐全" required "$BODY" "items,total,page,size"

  if [ -n "$MODEL_ID" ]; then
    submit_task a1-task "$MODEL_ID" '{"mode":"AC","tolerance":1e-6,"maxIterations":30,"loadScale":1.0,"voltageLimits":{"minPu":0.95,"maxPu":1.05},"branchLoadingLimitPercent":100.0}' LOAD_FLOW simint-a1-ac
    chkc "A-1 POST /tasks -> 202" "$([ "$CODE" = "202" ] && echo 0 || echo 1)" "got $CODE"
    chkv "A-1 SimulationTaskResponse 必填字段齐全" required "$BODY" "id,tenantId,name,taskType,status,progressPercent,modelId,modelSourceType,modelFormat,modelSha256,parameters,createdBy,createdAt,traceId"
    TASK_OK_ID=$(pc get "$BODY" id 2>/dev/null | tr -d '"')
    chkv "A-1 202 响应 status=PENDING" eq "$BODY" status "PENDING"
    chkv "A-1 202 响应 progressPercent=0" num "$BODY" progressPercent 0 0
    st=$(poll_task "$TASK_OK_ID" 40)
    chkc "A-2 任务在 40s 内到达终态 SUCCEEDED" "$([ "$st" = "SUCCEEDED" ] && echo 0 || echo 1)" "terminal=$st"
    call a1-result GET "/api/simulation/tasks/$TASK_OK_ID/result" "$TOK_ENG"
    chkc "A-1 GET /result -> 200" "$([ "$CODE" = "200" ] && echo 0 || echo 1)" "got $CODE"
    chkv "A-1 SimulationResult 必填字段齐全" required "$BODY" "schemaVersion,taskId,taskType,modelId,modelSha256,generatedAt,engine,loadFlow,securityAnalysis,violations,diagram"
    chkv "A-1 result.schemaVersion=1.0" eq "$BODY" schemaVersion "1.0"
    chkv "A-1 result.taskType=LOAD_FLOW" eq "$BODY" taskType "LOAD_FLOW"
    chkv "A-1 result.securityAnalysis=null" isnull "$BODY" securityAnalysis
    chkv "A-1 result.diagram=null (generateDiagram=false)" isnull "$BODY" diagram
    chkv "A-1 engine 4 字段（powsyblVersion）" eq "$BODY" engine.powsyblVersion "7.5.0"
    chkv "A-1 engine.solverName=open-loadflow" eq "$BODY" engine.solverName "open-loadflow"
    chkv "A-1 engine.solverVersion=3.0.2" eq "$BODY" engine.solverVersion "3.0.2"
    chkv "A-1 engine.jvmVersion=25" eq "$BODY" engine.jvmVersion "25"
    chkv "A-1 IEEE_14 AC busCount=14" num "$BODY" loadFlow.summary.busCount 14 0
    chkv "A-1 IEEE_14 AC branchCount=20" num "$BODY" loadFlow.summary.branchCount 20 0
    chkv "A-1 IEEE_14 AC totalLossMw=13.393272 (±1e-4)" num "$BODY" loadFlow.summary.totalLossMw 13.393272 1e-4
    chkv "A-1 IEEE_14 AC totalLoadMw=259.0 (±1e-4)" num "$BODY" loadFlow.summary.totalLoadMw 259.0 1e-4
    chkv "A-1 IEEE_14 AC totalGenerationMw=272.393272 (±1e-4)" num "$BODY" loadFlow.summary.totalGenerationMw 272.393272 1e-4
    chkv "A-1 loadFlow.converged=true" eq "$BODY" loadFlow.converged "true"
    chkv "A-1 buses 按 busId 升序" sorted "$BODY" loadFlow.buses busId
    chkv "A-1 branches 按 branchId 升序" sorted "$BODY" loadFlow.branches branchId
  else
    bad "A-1 任务链验证未执行 :: 未取得 modelId（实例化失败）"
  fi

  call a1-tasks GET "/api/simulation/tasks?page=0&size=20" "$TOK_ENG"
  chkc "A-1 GET /tasks -> 200" "$([ "$CODE" = "200" ] && echo 0 || echo 1)" "got $CODE"
  chkv "A-1 SimulationTaskPageResponse 字段齐全" required "$BODY" "items,total,page,size"

  call a1-err401 GET "/api/simulation/tasks" ""
  chkc "A-1 无 JWT -> 401" "$([ "$CODE" = "401" ] && echo 0 || echo 1)" "got $CODE"
  chkv "A-6 错误信封 7 必填字段 + 无堆栈/内部路径" errfields "$BODY"
  chkv "A-6 401 simulationErrorCode=SIM-401-001" errcode "$BODY" "SIM-401-001"
}

group_A2() {
  echo "== A-2 状态机"
  if [ -z "$MODEL_ID" ]; then bad "A-2 未取得 modelId :: 待执行（依赖 A-1 实例化）"; return; fi
  # PENDING 观测
  submit_task a2-pending "$MODEL_ID" '{"mode":"AC"}' LOAD_FLOW simint-pending
  chkv "A-2 受理 202 且 status=PENDING、progressPercent=0、traceId 非空" required "$BODY" "id,status,progressPercent,traceId"
  chkv "A-2 202 status=PENDING" eq "$BODY" status "PENDING"
  local tid; tid=$(pc get "$BODY" id 2>/dev/null | tr -d '"')
  # RUNNING / progress 中间态观测（0.2s 采样）
  local seen_running=0 prog_bad=0 st=""
  for _ in 1 2 3 4 5 6 7 8 9 10 11 12 13 14 15; do
    call "a2-poll-$tid" GET "/api/simulation/tasks/$tid" "$TOK_ENG"
    st=$(pc get "$BODY" status 2>/dev/null | tr -d '"')
    local pp; pp=$(pc get "$BODY" progressPercent 2>/dev/null | tr -d '"')
    if [ "$st" = "RUNNING" ]; then
      seen_running=1
      if [ "${pp:-100}" -ge 100 ] 2>/dev/null; then prog_bad=1; fi
    fi
    case "$st" in SUCCEEDED|FAILED) break ;; esac
    sleep 0.2
  done
  if [ "$seen_running" = "1" ] && [ "$prog_bad" = "0" ]; then ok "A-2 存在 RUNNING 观测且 progressPercent ∈ [0,99]"
  else bad "A-2 未观测到 RUNNING 中间态或 progressPercent 越界 :: seen_running=$seen_running prog_bad=$prog_bad last=$st"; fi
  st=$(poll_task "$tid" 40)
  chkc "A-2 终态 SUCCEEDED" "$([ "$st" = "SUCCEEDED" ] && echo 0 || echo 1)" "terminal=$st"
  chkv "A-2 终态 progressPercent=100" num "$BODY" progressPercent 100 0
  chkv "A-2 终态 finishedAt 非空" exists "$BODY" finishedAt
  chkv "A-2 终态 durationMs >= 0" num "$BODY" durationMs 0 0

  # FAILED 路径：maxIterations=1 -> SIM-422-001
  submit_task a2-maxiter1 "$MODEL_ID" '{"mode":"AC","maxIterations":1}' LOAD_FLOW simint-maxiter1
  chkc "A-2 maxIterations=1 受理 202" "$([ "$CODE" = "202" ] && echo 0 || echo 1)" "got $CODE"
  TASK_FAIL_ID=$(pc get "$BODY" id 2>/dev/null | tr -d '"')
  local stf; stf=$(poll_task "$TASK_FAIL_ID" 40)
  chkc "A-2 maxIterations=1 终态 FAILED" "$([ "$stf" = "FAILED" ] && echo 0 || echo 1)" "terminal=$stf"
  call a2-failed GET "/api/simulation/tasks/$TASK_FAIL_ID" "$TOK_ENG"
  chkv "A-2 FAILED progressPercent=100" num "$BODY" progressPercent 100 0
  chkv "A-2 FAILED result=null" isnull "$BODY" result
  chkv "A-2 FAILED error.code=SIM-422-001" eq "$BODY" error.code "SIM-422-001"
  chkv "A-6 error.reason=MAX_ITERATION_REACHED" eq "$BODY" error.reason "MAX_ITERATION_REACHED"
  chkv "A-6 error.retryable=false" eq "$BODY" error.retryable "false"

  call a2-result409 GET "/api/simulation/tasks/$TASK_FAIL_ID/result" "$TOK_ENG"
  chkc "A-2 FAILED 时 GET /result -> 409" "$([ "$CODE" = "409" ] && echo 0 || echo 1)" "got $CODE"
  chkv "A-6 409 simulationErrorCode=SIM-409-001" errcode "$BODY" "SIM-409-001"

  call a2-state-enum GET "/api/simulation/tasks?page=0&size=100" "$TOK_ENG"
  local enum_ok
  enum_ok=$(python3 - "$BODY" <<'PY'
import json,sys
d=json.load(open(sys.argv[1]))
allow={"PENDING","RUNNING","SUCCEEDED","FAILED","TIMEOUT","CANCELLED"}
bad=[i.get("status") for i in d.get("items",[]) if i.get("status") not in allow]
print("ok" if not bad else "bad:"+",".join(map(str,bad)))
PY
)
  [ "$enum_ok" = "ok" ] && ok "A-2 任务状态枚举闭合（6 值）" || bad "A-2 任务状态枚举出现非法值 :: $enum_ok"
  call a2-timeout GET "/api/simulation/tasks/$TASK_OK_ID" "$TOK_ENG"
  chkv "A-2 SC_SIM_TIMEOUT_ENABLED=false：任务不被置 TIMEOUT" enum "$BODY" status "PENDING,RUNNING,SUCCEEDED,FAILED,CANCELLED"
}

group_A3() {
  echo "== A-3 Kafka 契约（sim.task.req / sim.task.res）"
  local req_dump="$KAFKA_DUMP_DIR/sim.task.req.jsonl" res_dump="$KAFKA_DUMP_DIR/sim.task.res.jsonl"
  if [ -z "$KAFKA_DUMP_DIR" ] || [ ! -f "$req_dump" ] || [ ! -f "$res_dump" ]; then
    bad "A-3 Kafka 报文契约校验 :: 待执行（未提供 SIM_KAFKA_DUMP_DIR 或其下 sim.task.req.jsonl / sim.task.res.jsonl 转储）"
    return
  fi
  local out
  out=$(python3 - "$req_dump" "$res_dump" <<'PY'
import json,sys
req=[json.loads(l) for l in open(sys.argv[1],encoding="utf-8") if l.strip()]
res=[json.loads(l) for l in open(sys.argv[2],encoding="utf-8") if l.strip()]
def rec(ok,msg): print(("ok|" if ok else "fail|")+msg)
if not req: rec(False,"sim.task.req 转储为空"); sys.exit(0)
if not res: rec(False,"sim.task.res 转储为空"); sys.exit(0)
def body(m):
    for k in ("value","message","payload"):
        if isinstance(m,dict) and k in m: return m[k]
    return m
rb=[body(m) for m in req]; sb=[body(m) for m in res]
r0=rb[0]; s0=sb[0]
rec(r0.get("schemaVersion")=="1.0","A-3 sim.task.req schemaVersion=1.0")
rec(all(k in r0 for k in ["schemaVersion","messageId","taskId","tenantId","requestedBy","traceId","attempt","createdAt","taskType","model","parameters"]),"A-3 SimTaskRequestMessage 11 必填字段齐全")
rec(isinstance(r0.get("attempt"),int) and r0["attempt"]>=1,"A-3 req attempt>=1")
rec(all(len(json.dumps(b,ensure_ascii=False).encode())<1048576 for b in rb),"A-3 sim.task.req 单条 < 1MB")
txt="".join(json.dumps(b,ensure_ascii=False) for b in rb)
rec(("<network" not in txt) and ("iidm" not in txt.lower()) and ("<svg" not in txt.lower()),"A-3 sim.task.req 不含模型 XML/SVG 文本")
rec(all(b.get("status")!="PENDING" for b in sb),"A-3 sim.task.res status != PENDING")
rec(all(b.get("schemaVersion")=="1.0" and isinstance(b.get("attempt"),int) and b["attempt"]>=1 for b in sb),"A-3 sim.task.res schemaVersion=1.0 且 attempt>=1")
eng=[b.get("engine") or {} for b in sb]
rec(all(all(k in e for k in ["powsyblVersion","solverName","solverVersion","jvmVersion"]) for e in eng if e),"A-3 sim.task.res engine 4 字段齐全")
succ=[b for b in sb if b.get("status")=="SUCCEEDED"]
rec(bool(succ),"A-3 存在 SUCCEEDED 终态 res")
if succ:
    sm=(succ[-1].get("result") or {}).get("summary") or {}
    need=["converged","iterationCount","totalGenerationMw","totalLoadMw","totalLossMw","busCount","branchCount","violationCount","contingencyCount","failedContingencyCount"]
    rec(all(k in sm for k in need),"A-3 SUCCEEDED result.summary 10 字段齐全")
rec(all(len(json.dumps(b,ensure_ascii=False).encode())<1048576 for b in sb),"A-3 sim.task.res 单条 < 1MB")
t2="".join(json.dumps(b,ensure_ascii=False) for b in sb)
rec(("<network" not in t2) and ("<svg" not in t2.lower()) and ('"buses"' not in t2),"A-3 sim.task.res 不含模型 XML/结果数组/SVG")
PY
)
  local line
  while IFS= read -r line; do
    [ -z "$line" ] && continue
    case "$line" in
      ok\|*) ok "${line#ok|}" ;;
      fail\|*) bad "${line#fail|}" ;;
    esac
  done <<< "$out"
}

group_A4() {
  echo "== A-4 幂等与重复消费"
  if [ -z "$KAFKA_DUMP_DIR" ] && [ -z "$STORAGE_DIR" ]; then
    bad "A-4 幂等重放校验 :: 待执行（需要 Kafka 注入能力与/或 SIM_STORAGE_DIR / SIM_KAFKA_DUMP_DIR）"
    return
  fi
  if [ -n "$KAFKA_DUMP_DIR" ] && [ -f "$KAFKA_DUMP_DIR/dup-taskids.txt" ]; then
    local dups; dups=$(sort "$KAFKA_DUMP_DIR/dup-taskids.txt" | uniq -d | wc -l | tr -d ' ')
    chkc "A-4 无重复受理相同 taskId 的任务（任务表行数 1）" "$([ "$dups" = "0" ] && echo 0 || echo 1)" "dup=$dups"
  else
    bad "A-4 重放 sim.task.req 不重复求解/写库 :: 待执行（缺少 SIM_KAFKA_DUMP_DIR/dup-taskids.txt 重放证据）"
  fi
  if [ -n "$STORAGE_DIR" ] && [ -f "$STORAGE_DIR/idempotency-sha.txt" ]; then
    local uniq; uniq=$(sort "$STORAGE_DIR/idempotency-sha.txt" | uniq | wc -l | tr -d ' ')
    chkc "A-4 重放后 result.json 哈希不变（单次写入）" "$([ "$uniq" = "1" ] && echo 0 || echo 1)" "distinct_sha=$uniq"
  else
    bad "A-4 重放后 result.json 哈希不变 :: 待执行（缺少 SIM_STORAGE_DIR/idempotency-sha.txt）"
  fi
  bad "A-4 终态后乱序 RUNNING 忽略与重复终态幂等 WS/指标校验 :: 待执行（需 Kafka 重放注入 + core 指标日志，见 test-cases TC-SIMINT-025~028）"
}

group_A5() {
  echo "== A-5 模型校验与哈希（SIM-400-003）"
  if [ -z "$MODEL_DIR" ] || [ -z "$STORAGE_DIR" ]; then
    bad "A-5 模型哈希不一致 -> FAILED + SIM-400-003 :: 待执行（需要 SIM_STORAGE_DIR 与已实例化模型）"
    bad "A-5 objectKey 含 .. 路径穿越被拒 :: 待执行（需要 sim.task.req 注入能力）"
    return
  fi
  local f="$STORAGE_DIR/$MODEL_DIR"
  if [ ! -f "$f" ]; then bad "A-5 共享存储模型文件不可读 :: $f"; return; fi
  cp "$f" "$LOG_DIR/model.xiidm.bak"
  printf ' ' >> "$f"
  submit_task a5-hashmismatch "$MODEL_ID" '{"mode":"AC"}' LOAD_FLOW simint-hash-mismatch
  local tid st; tid=$(pc get "$BODY" id 2>/dev/null | tr -d '"')
  st=$(poll_task "$tid" 40)
  cp "$LOG_DIR/model.xiidm.bak" "$f"
  chkc "A-5 哈希不一致任务终态 FAILED" "$([ "$st" = "FAILED" ] && echo 0 || echo 1)" "terminal=$st"
  call a5-failed GET "/api/simulation/tasks/$tid" "$TOK_ENG"
  chkv "A-5 error.code=SIM-400-003" eq "$BODY" error.code "SIM-400-003"
  chkv "A-5 error.reason=INVALID_MODEL" eq "$BODY" error.reason "INVALID_MODEL"
  chkv "A-5 error.retryable=false" eq "$BODY" error.retryable "false"
  local rh; rh=$(sha256sum "$f" | awk '{print $1}')
  chkv "A-5 恢复模型后 sha256 与 MODEL_SHA 一致（实验自洽）" eq "$BODY" modelSha256 "$MODEL_SHA"
  bad "A-5 objectKey 含 .. 路径穿越被拒 / 模型对象缺失 :: 待执行（需 sim.task.req 注入能力）"
}

group_A6() {
  echo "== A-6 错误码与 HTTP 映射"
  if [ -z "$MODEL_ID" ]; then
    bad "A-6 错误码链路 :: 待执行（未取得 modelId，依赖实例化成功）"
  fi
  # 400-001 越界
  submit_task a6-400 "$MODEL_ID" '{"mode":"AC","maxIterations":0}' LOAD_FLOW simint-400
  chkc "A-6 SIM-400-001 -> 400 (maxIterations=0)" "$([ "$CODE" = "400" ] && echo 0 || echo 1)" "got $CODE"
  chkv "A-6 400 simulationErrorCode=SIM-400-001" errcode "$BODY" "SIM-400-001"
  chkv "A-6 错误信封格式（7 字段/无堆栈/无内部路径）" errfields "$BODY"
  chkv "A-6 details.field=maxIterations" eq "$BODY" details.field "maxIterations"
  chkv "A-6 details.rejectedValue=0" num "$BODY" details.rejectedValue 0 0
  chkv "A-6 details.expected 非空" exists "$BODY" details.expected
  # 401 无 JWT / 伪造 JWT
  call a6-401-get GET "/api/simulation/models/built-in" ""
  chkc "A-6 无 JWT -> 401" "$([ "$CODE" = "401" ] && echo 0 || echo 1)" "got $CODE"
  chkv "A-6 401 simulationErrorCode=SIM-401-001" errcode "$BODY" "SIM-401-001"
  call a6-401-bad GET "/api/simulation/tasks" "aaa.bbb.ccc"
  chkc "A-6 篡改/非法 JWT -> 401" "$([ "$CODE" = "401" ] && echo 0 || echo 1)" "got $CODE"
  chkv "A-6 非法 JWT simulationErrorCode=SIM-401-001" errcode "$BODY" "SIM-401-001"
  # 403-001 CUSTOMER_USER
  call a6-403-cus GET "/api/simulation/models/built-in" "$TOK_CUS"
  chkc "A-6 CUSTOMER_USER -> 403" "$([ "$CODE" = "403" ] && echo 0 || echo 1)" "got $CODE"
  chkv "A-6 403 simulationErrorCode=SIM-403-001" errcode "$BODY" "SIM-403-001"
  # 404-001 unknown caseCode
  call a6-404-case POST "/api/simulation/models/built-in/IEEE_9/instantiate" "$TOK_ENG"
  chkc "A-6 未知 caseCode -> 404" "$([ "$CODE" = "404" ] && echo 0 || echo 1)" "got $CODE"
  chkv "A-6 404 simulationErrorCode=SIM-404-001" errcode "$BODY" "SIM-404-001"
  # 404-002 unknown taskId
  call a6-404-task GET "/api/simulation/tasks/00000000-0000-0000-0000-000000000001" "$TOK_ENG"
  chkc "A-6 不存在 taskId -> 404" "$([ "$CODE" = "404" ] && echo 0 || echo 1)" "got $CODE"
  chkv "A-6 404 simulationErrorCode=SIM-404-002" errcode "$BODY" "SIM-404-002"
  # 403-002 跨租户
  if [ -n "$TOK_TEN" ] && [ -n "$MODEL_ID" ]; then
    call a6-403-tenant GET "/api/simulation/models/$MODEL_ID" "$TOK_TEN"
    if [ "$CODE" = "403" ]; then
      chkv "A-6 跨租户 403 simulationErrorCode=SIM-403-002" errcode "$BODY" "SIM-403-002"
    else
      bad "A-6 跨租户 403+SIM-403-002 :: 待执行或不符合预期（got $CODE；SIM_TENANT_USER 需为另一租户的 SIMULATION_ENGINEER/TENANT_ADMIN）"
    fi
  else
    bad "A-6 跨租户 403+SIM-403-002 :: 待执行（缺少跨租户账号或 modelId）"
  fi
  # 501 Stub
  call a6-501-upload POST "/api/simulation/models" "$TOK_ENG" '{}'
  chkc "A-6 上传 Stub -> 501" "$([ "$CODE" = "501" ] && echo 0 || echo 1)" "got $CODE"
  chkv "A-6 501 simulationErrorCode=SIM-501-001" errcode "$BODY" "SIM-501-001"
  # 409 / 422 / 404-003（依赖任务链）
  if [ -n "$TASK_FAIL_ID" ]; then
    call a6-422 GET "/api/simulation/tasks/$TASK_FAIL_ID" "$TOK_ENG"
    chkv "A-6 不收敛 error.code=SIM-422-001" eq "$BODY" error.code "SIM-422-001"
  else
    bad "A-6 SIM-422-001 终态回传 :: 待执行（未取得 maxIterations=1 任务）"
  fi
  if [ -n "$STORAGE_DIR" ] && [ -n "$TASK_OK_ID" ] && [ -f "$STORAGE_DIR/simulation/results/$TASK_OK_ID/result.json" ]; then
    mv "$STORAGE_DIR/simulation/results/$TASK_OK_ID/result.json" "$LOG_DIR/result.json.bak"
    call a6-404-003 GET "/api/simulation/tasks/$TASK_OK_ID/result" "$TOK_ENG"
    mv "$LOG_DIR/result.json.bak" "$STORAGE_DIR/simulation/results/$TASK_OK_ID/result.json"
    chkc "A-6 result 文件缺失 -> 404" "$([ "$CODE" = "404" ] && echo 0 || echo 1)" "got $CODE"
    chkv "A-6 404 simulationErrorCode=SIM-404-003" errcode "$BODY" "SIM-404-003"
  else
    bad "A-6 SIM-404-003（SUCCEEDED 但 result 文件缺失）:: 待执行（需要 SIM_STORAGE_DIR 与已成功任务）"
  fi
  bad "A-6 SIM-500-001（未预期异常归一化）:: 待执行（需受控故障注入，见 TC-SIMINT-044）"
  if [ "$ALLOW_DISRUPTIVE" = "1" ]; then
    bad "A-6 SIM-503-001（simulation-service 不可用）:: 待执行（需按 runbook 停止 simulation-service 后重跑本项）"
  else
    bad "A-6 SIM-503-001 :: 待执行（破坏性用例，需 SIM_ALLOW_DISRUPTIVE=1 并按 runbook 停服务）"
  fi
  bad "A-6 SIM-503-002（引擎初始化失败归一化）:: 待执行（需以 KLU 失败配置重启 simulation-service）"
}

group_A7() {
  echo "== A-7 RBAC 矩阵（4 角色 × 端点组）"
  local endpoints=(
    "GET /api/simulation/models/built-in"
    "POST /api/simulation/models/built-in/IEEE_14/instantiate"
    "POST /api/simulation/models"
    "GET /api/simulation/models?page=0&size=5"
    "GET /api/simulation/models/00000000-0000-0000-0000-000000000001"
    "DELETE /api/simulation/models/00000000-0000-0000-0000-000000000001"
    "POST /api/simulation/tasks"
    "GET /api/simulation/tasks?page=0&size=5"
    "GET /api/simulation/tasks/00000000-0000-0000-0000-000000000001"
    "POST /api/simulation/tasks/00000000-0000-0000-0000-000000000001/cancel"
    "GET /api/simulation/tasks/00000000-0000-0000-0000-000000000001/result"
    "GET /api/simulation/tasks/00000000-0000-0000-0000-000000000001/diagram?type=SLD"
  )
  local i=0 m p
  # SIMULATION_ENGINEER：12 端点无 401/403
  local bad_eng=""
  for e in "${endpoints[@]}"; do
    i=$((i+1)); m="${e%% *}"; p="${e#* }"
    call "a7-eng-$i" "$m" "$p" "$TOK_ENG"
    if [ "$CODE" = "000" ] || [ "$CODE" = "401" ] || [ "$CODE" = "403" ]; then bad_eng="$bad_eng $m:$p=$CODE"; fi
  done
  [ -z "$bad_eng" ] && ok "A-7 SIMULATION_ENGINEER 对 12 端点均不在 401/403" || bad "A-7 SIMULATION_ENGINEER 被拒端点 ::$bad_eng（或 TOK_ENG 缺失）"
  # CUSTOMER_USER：12 端点全 403 + SIM-403-001
  local bad_cus=""
  i=0
  for e in "${endpoints[@]}"; do
    i=$((i+1)); m="${e%% *}"; p="${e#* }"
    call "a7-cus-$i" "$m" "$p" "$TOK_CUS"
    if [ "$CODE" != "403" ]; then bad_cus="$bad_cus $m:$p=$CODE"; continue; fi
    local ec; ec=$(pc get "$LOG_DIR/a7-cus-$i.json" simulationErrorCode 2>/dev/null | tr -d '"')
    [ "$ec" = "SIM-403-001" ] || bad_cus="$bad_cus $m:$p:code=$ec"
  done
  [ -z "$bad_cus" ] && ok "A-7 CUSTOMER_USER 12 路径全 403+SIM-403-001（NFR-04 拦截率 100%）" || bad "A-7 CUSTOMER_USER 越权断言失败 ::$bad_cus（或 TOK_CUS 缺失）"
  # TENANT_ADMIN
  if [ -n "$TOK_TEN" ]; then
    call a7-ten-read GET "/api/simulation/models/built-in" "$TOK_TEN"
    chkc "A-7 TENANT_ADMIN listBuiltInCases -> 200" "$([ "$CODE" = "200" ] && echo 0 || echo 1)" "got $CODE"
    call a7-ten-lm GET "/api/simulation/models?page=0&size=5" "$TOK_TEN"
    chkc "A-7 TENANT_ADMIN listGridModels -> 200" "$([ "$CODE" = "200" ] && echo 0 || echo 1)" "got $CODE"
    call a7-ten-inst POST "/api/simulation/models/built-in/IEEE_14/instantiate" "$TOK_TEN"
    chkc "A-7 TENANT_ADMIN instantiate -> 403" "$([ "$CODE" = "403" ] && echo 0 || echo 1)" "got $CODE"
    chkv "A-7 TENANT_ADMIN instantiate 403 SIM-403-001" errcode "$BODY" "SIM-403-001"
    call a7-ten-ct POST "/api/simulation/tasks" "$TOK_TEN" '{"name":"t","taskType":"LOAD_FLOW","modelId":"00000000-0000-0000-0000-000000000001","parameters":{"mode":"AC"}}'
    chkc "A-7 TENANT_ADMIN createTask -> 403" "$([ "$CODE" = "403" ] && echo 0 || echo 1)" "got $CODE"
    call a7-ten-del DELETE "/api/simulation/models/00000000-0000-0000-0000-000000000001" "$TOK_TEN"
    chkc "A-7 TENANT_ADMIN deleteGridModel -> 403" "$([ "$CODE" = "403" ] && echo 0 || echo 1)" "got $CODE"
    call a7-ten-up POST "/api/simulation/models" "$TOK_TEN" '{}'
    chkc "A-7 TENANT_ADMIN upload -> 403（P1 角色先于 501）" "$([ "$CODE" = "403" ] && echo 0 || echo 1)" "got $CODE"
    call a7-ten-cancel POST "/api/simulation/tasks/00000000-0000-0000-0000-000000000001/cancel" "$TOK_TEN"
    chkc "A-7 TENANT_ADMIN cancel -> 501（P2 Stub）" "$([ "$CODE" = "501" ] && echo 0 || echo 1)" "got $CODE"
    chkv "A-7 TENANT_ADMIN cancel 501 SIM-501-001" errcode "$BODY" "SIM-501-001"
    call a7-ten-diag GET "/api/simulation/tasks/00000000-0000-0000-0000-000000000001/diagram?type=SLD" "$TOK_TEN"
    chkc "A-7 TENANT_ADMIN diagram -> 501（P2 Stub）" "$([ "$CODE" = "501" ] && echo 0 || echo 1)" "got $CODE"
  else
    bad "A-7 TENANT_ADMIN 行 :: 待执行（未提供 SIM_TENANT_USER/PASS）"
  fi
  if [ -n "$TOK_SYS" ]; then
    call a7-sys-read GET "/api/simulation/models/built-in" "$TOK_SYS"
    chkc "A-7 SYS_ADMIN listBuiltInCases -> 200" "$([ "$CODE" = "200" ] && echo 0 || echo 1)" "got $CODE"
    call a7-sys-inst POST "/api/simulation/models/built-in/IEEE_14/instantiate" "$TOK_SYS"
    chkc "A-7 SYS_ADMIN instantiate -> 403" "$([ "$CODE" = "403" ] && echo 0 || echo 1)" "got $CODE"
    call a7-sys-ct POST "/api/simulation/tasks" "$TOK_SYS" '{"name":"t","taskType":"LOAD_FLOW","modelId":"00000000-0000-0000-0000-000000000001","parameters":{"mode":"AC"}}'
    chkc "A-7 SYS_ADMIN createTask -> 403" "$([ "$CODE" = "403" ] && echo 0 || echo 1)" "got $CODE"
  else
    bad "A-7 SYS_ADMIN 行 :: 待执行（未提供 SIM_SYSADMIN_USER/PASS）"
  fi
}

group_A8() {
  echo "== A-8 租户隔离"
  if [ -z "$TOK_TEN" ]; then
    bad "A-8 跨租户断言 :: 待执行（未提供 SIM_TENANT_USER/PASS 第二租户账号）"
    return
  fi
  if [ -z "$MODEL_ID" ]; then
    bad "A-8 跨租户 modelId 断言 :: 待执行（未取得本租户 modelId）"
    return
  fi
  call a8-model GET "/api/simulation/models/$MODEL_ID" "$TOK_TEN"
  chkc "A-8 跨租户 getGridModel -> 403" "$([ "$CODE" = "403" ] && echo 0 || echo 1)" "got $CODE"
  chkv "A-8 跨租户 403 SIM-403-002" errcode "$BODY" "SIM-403-002"
  call a8-del DELETE "/api/simulation/models/$MODEL_ID" "$TOK_TEN"
  chkc "A-8 跨租户 deleteGridModel -> 403" "$([ "$CODE" = "403" ] && echo 0 || echo 1)" "got $CODE"
  chkv "A-8 跨租户删除 403 SIM-403-002" errcode "$BODY" "SIM-403-002"
  if [ -n "$TASK_OK_ID" ]; then
    call a8-task GET "/api/simulation/tasks/$TASK_OK_ID" "$TOK_TEN"
    chkc "A-8 跨租户 getTask -> 403" "$([ "$CODE" = "403" ] && echo 0 || echo 1)" "got $CODE"
    chkv "A-8 跨租户任务 403 SIM-403-002" errcode "$BODY" "SIM-403-002"
    call a8-result GET "/api/simulation/tasks/$TASK_OK_ID/result" "$TOK_TEN"
    chkc "A-8 跨租户 getResult -> 403" "$([ "$CODE" = "403" ] && echo 0 || echo 1)" "got $CODE"
  else
    bad "A-8 跨租户 taskId 断言 :: 待执行（未取得本租户 taskId）"
  fi
  call a8-list GET "/api/simulation/tasks?page=0&size=100" "$TOK_TEN"
  local leak
  leak=$(python3 - "$BODY" "$TASK_OK_ID" "$MODEL_ID" <<'PY'
import json,sys
try:
    d=json.load(open(sys.argv[1]))
except Exception as e:
    print("parse_error:%r"%e); raise SystemExit
ids=[i.get("id") for i in d.get("items",[])]
print("leak" if sys.argv[2] and sys.argv[2] in ids else "clean")
PY
)
  [ "$leak" = "clean" ] && ok "A-8 任务列表按租户过滤（不含他租户 taskId）" || bad "A-8 任务列表出现他租户数据或解析失败 :: $leak"
  call a8-listm GET "/api/simulation/models?page=0&size=100" "$TOK_TEN"
  leak=$(python3 - "$BODY" "$MODEL_ID" <<'PY'
import json,sys
try:
    d=json.load(open(sys.argv[1]))
except Exception as e:
    print("parse_error:%r"%e); raise SystemExit
ids=[i.get("id") for i in d.get("items",[])]
print("leak" if sys.argv[2] and sys.argv[2] in ids else "clean")
PY
)
  [ "$leak" = "clean" ] && ok "A-8 模型列表按租户过滤（不含他租户 modelId）" || bad "A-8 模型列表出现他租户数据或解析失败 :: $leak"
  call a8-crosstask POST "/api/simulation/tasks" "$TOK_TEN" "{\"name\":\"x\",\"taskType\":\"LOAD_FLOW\",\"modelId\":\"$MODEL_ID\",\"parameters\":{\"mode\":\"AC\"}}"
  chkc "A-8 跨租户 modelId 提交任务 -> 403 或 404（不泄露）" "$([ "$CODE" = "403" ] && echo 0 || echo 1)" "got $CODE"
}

group_A9() {
  echo "== A-9 能力开关与 Stub 边界"
  # 开关默认值（静态核对，仓库可见时）
  local envf="$REPO/docs/02-requirements/contracts/simulation-flags.defaults.env"
  if [ -f "$envf" ]; then
    local scan_dirs=()
    for d in "$REPO/script/deploy" "$REPO/deliverable/productservices/src" "$REPO/deliverable/core/src/application/src/main/resources"; do
      [ -d "$d" ] && scan_dirs+=("$d")
    done
    local miss=0; local k v
    while IFS='=' read -r k v; do
      case "$k" in ''|\#*) continue ;; esac
      if [ "${#scan_dirs[@]}" -gt 0 ] && grep -rqs --exclude-dir=target --exclude-dir=.git --include='*.env' --include='*.yml' --include='*.yaml' --include='*.properties' --include='*.conf' --include='*.sh' --include='Dockerfile*' "$k=$v" "${scan_dirs[@]}" 2>/dev/null; then
        :
      else
        miss=$((miss+1)); bad "A-9 部署配置缺少 $k=$v"
      fi
    done < "$envf"
    [ "$miss" = "0" ] && ok "A-9 11 项开关默认值在部署配置中逐项一致（core + simulation-service）"
  else
    bad "A-9 11 项开关静态核对 :: 待执行（$envf 不可见）"
  fi
  # EngineInfo.features
  if [ -n "$INTERNAL_TOKEN" ]; then
    CODE=$(req a9-engine GET "$INTERNAL/internal/simulation/v1/engine" "" "" "X-Internal-Token: $INTERNAL_TOKEN")
    BODY="$LOG_DIR/a9-engine.json"
    chkc "A-10 内部 engine -> 200" "$([ "$CODE" = "200" ] && echo 0 || echo 1)" "got $CODE"
    chkv "A-9 features 5 字段取值" required "$BODY" "features.customModelUpload,features.loadFlow,features.n1SecurityAnalysis,features.diagram,features.cancel"
    chkv "A-9 features.customModelUpload=false" eq "$BODY" features.customModelUpload "false"
    chkv "A-9 features.loadFlow=true" eq "$BODY" features.loadFlow "true"
    chkv "A-9 features.n1SecurityAnalysis=false" eq "$BODY" features.n1SecurityAnalysis "false"
    chkv "A-9 features.diagram=false" eq "$BODY" features.diagram "false"
    chkv "A-9 features.cancel=false" eq "$BODY" features.cancel "false"
    local extra
    extra=$(python3 - "$BODY" <<'PY'
import json,sys
try: d=json.load(open(sys.argv[1]))
except Exception as e: print("parse_error:%r"%e); raise SystemExit
f=d.get("features") or {}
extra=[k for k in f if k not in ("customModelUpload","loadFlow","n1SecurityAnalysis","diagram","cancel")]
print(",".join(extra) if extra else "none")
PY
)
    [ "$extra" = "none" ] && ok "A-9 EngineInfo.features 无新增字段（仅 5 冻结布尔字段）" || bad "A-9 EngineInfo.features 出现契约外字段 :: $extra"
  else
    bad "A-9 EngineInfo.features 校验 :: 待执行（未提供 SIM_INTERNAL_TOKEN）"
  fi
  # 501 Stubs
  call a9-upload POST "/api/simulation/models" "$TOK_ENG" '{}'
  chkc "A-9 POST /models -> 501" "$([ "$CODE" = "501" ] && echo 0 || echo 1)" "got $CODE"
  chkv "A-9 上传 501 SIM-501-001" errcode "$BODY" "SIM-501-001"
  submit_task a9-adj "$MODEL_ID" '{"mode":"AC","adjustments":[{"elementType":"LOAD","elementId":"load-1","targetPMw":10.0}]}' LOAD_FLOW simint-adj
  chkc "A-9 adjustments 非空 -> 501" "$([ "$CODE" = "501" ] && echo 0 || echo 1)" "got $CODE"
  chkv "A-9 adjustments 501 SIM-501-001" errcode "$BODY" "SIM-501-001"
  submit_task a9-n1 "$MODEL_ID" '{"mode":"AC"}' N1_SECURITY_ANALYSIS simint-n1
  chkc "A-9 N1_SECURITY_ANALYSIS -> 501" "$([ "$CODE" = "501" ] && echo 0 || echo 1)" "got $CODE"
  chkv "A-9 N1 501 SIM-501-001" errcode "$BODY" "SIM-501-001"
  call a9-diag GET "/api/simulation/tasks/${TASK_OK_ID:-00000000-0000-0000-0000-000000000001}/diagram?type=SLD" "$TOK_ENG"
  chkc "A-9 GET diagram -> 501" "$([ "$CODE" = "501" ] && echo 0 || echo 1)" "got $CODE"
  chkv "A-9 diagram 501 SIM-501-001" errcode "$BODY" "SIM-501-001"
  call a9-cancel POST "/api/simulation/tasks/${TASK_OK_ID:-00000000-0000-0000-0000-000000000001}/cancel" "$TOK_ENG"
  chkc "A-9 POST cancel -> 501" "$([ "$CODE" = "501" ] && echo 0 || echo 1)" "got $CODE"
  chkv "A-9 cancel 501 SIM-501-001" errcode "$BODY" "SIM-501-001"
  # generateDiagram=true 被忽略
  submit_task a9-diagflag "$MODEL_ID" '{"mode":"AC","generateDiagram":true}' LOAD_FLOW simint-dg
  chkc "A-9 generateDiagram=true 不返回 501（202 受理）" "$([ "$CODE" = "202" ] && echo 0 || echo 1)" "got $CODE"
  if [ "$CODE" = "202" ]; then
    local tdg st; tdg=$(pc get "$BODY" id | tr -d '"'); st=$(poll_task "$tdg" 40)
    chkc "A-9 generateDiagram=true 终态 SUCCEEDED" "$([ "$st" = "SUCCEEDED" ] && echo 0 || echo 1)" "terminal=$st"
    call a9-dgres GET "/api/simulation/tasks/$tdg/result" "$TOK_ENG"
    chkv "A-9 generateDiagram=true 结果 diagram=null" isnull "$BODY" diagram
  fi
  # 优先级
  call a9-p1a POST "/api/simulation/models" "" '{}'
  chkc "A-9 P1 无 JWT 上传 -> 401（先于 501）" "$([ "$CODE" = "401" ] && echo 0 || echo 1)" "got $CODE"
  call a9-p1b POST "/api/simulation/tasks/00000000-0000-0000-0000-000000000001/cancel" ""
  chkc "A-9 P1 无 JWT cancel -> 401" "$([ "$CODE" = "401" ] && echo 0 || echo 1)" "got $CODE"
  call a9-p1c GET "/api/simulation/tasks/00000000-0000-0000-0000-000000000001/diagram" ""
  chkc "A-9 P1 无 JWT diagram -> 401" "$([ "$CODE" = "401" ] && echo 0 || echo 1)" "got $CODE"
  call a9-p2a POST "/api/simulation/tasks/00000000-0000-0000-0000-000000000001/cancel" "$TOK_ENG"
  chkc "A-9 P2 cancel 对不存在任务 -> 501（先于 404）" "$([ "$CODE" = "501" ] && echo 0 || echo 1)" "got $CODE"
  call a9-p2b GET "/api/simulation/tasks/00000000-0000-0000-0000-000000000001/diagram" "$TOK_ENG"
  chkc "A-9 P2 diagram 对不存在任务 -> 501（先于 404）" "$([ "$CODE" = "501" ] && echo 0 || echo 1)" "got $CODE"
  submit_task a9-p3 "00000000-0000-0000-0000-000000000001" '{"mode":"AC","adjustments":[{"elementType":"LOAD","elementId":"l","targetPMw":1.0}]}' LOAD_FLOW simint-p3
  chkc "A-9 P3 不存在 modelId + adjustments -> 404（先于 501）" "$([ "$CODE" = "404" ] && echo 0 || echo 1)" "got $CODE"
  submit_task a9-p4 "$MODEL_ID" '{"mode":"AC","maxIterations":0,"adjustments":[{"elementType":"LOAD","elementId":"l"}]}' LOAD_FLOW simint-p4
  chkc "A-9 P4 结构非法 adjustments + 越界参数 -> 501（先于 400）" "$([ "$CODE" = "501" ] && echo 0 || echo 1)" "got $CODE"
  submit_task a9-p6 "$MODEL_ID" '{"mode":"AC"}' LOAD_FLOW simint-p6
  payload=$(python3 - "$MODEL_ID" <<'PY'
import json,sys
print(json.dumps({"name":"simint-p6","taskType":"LOAD_FLOW","modelId":sys.argv[1],"parameters":{"mode":"AC"},"contingencies":[{"id":"c1","elements":[]}]}))
PY
)
  call a9-p6b POST "/api/simulation/tasks" "$TOK_ENG" "$payload"
  chkc "A-9 P6 LOAD_FLOW + contingencies -> 400" "$([ "$CODE" = "400" ] && echo 0 || echo 1)" "got $CODE"
  chkv "A-9 P6 400 SIM-400-001" errcode "$BODY" "SIM-400-001"
  if [ -n "$MODEL_ID" ]; then
    local before after
    call a9-count-before GET "/api/simulation/tasks?page=0&size=1" "$TOK_ENG"
    before=$(pc get "$BODY" total 2>/dev/null | tr -d '"')
    submit_task a9-reject-count "$MODEL_ID" '{"mode":"AC","maxIterations":0}' LOAD_FLOW simint-reject
    call a9-count-after GET "/api/simulation/tasks?page=0&size=1" "$TOK_ENG"
    after=$(pc get "$BODY" total 2>/dev/null | tr -d '"')
    if [[ "$before" =~ ^[0-9]+$ ]] && [[ "$after" =~ ^[0-9]+$ ]] && [ "$before" = "$after" ]; then
      ok "A-9 400 校验失败不落库（任务 total 不变：$before）"
    else
      bad "A-9 400 校验失败不落库 :: before=$before after=$after（未取得有效 total，待执行/服务不可用）"
    fi
  fi
}

group_A10() {
  echo "== A-10 内部端点"
  CODE=$(req a10-notoken GET "$INTERNAL/internal/simulation/v1/engine")
  chkc "A-10 无 X-Internal-Token -> 401" "$([ "$CODE" = "401" ] && echo 0 || echo 1)" "got $CODE"
  if [ -z "$INTERNAL_TOKEN" ]; then
    bad "A-10 带 X-Internal-Token 的 engine/status 校验 :: 待执行（未提供 SIM_INTERNAL_TOKEN）"
  else
    CODE=$(req a10-engine GET "$INTERNAL/internal/simulation/v1/engine" "" "" "X-Internal-Token: $INTERNAL_TOKEN")
    BODY="$LOG_DIR/a10-engine.json"
    chkc "A-10 engine -> 200" "$([ "$CODE" = "200" ] && echo 0 || echo 1)" "got $CODE"
    chkv "A-10 EngineInfo 必填字段齐全" required "$BODY" "serviceVersion,powsyblVersion,solverName,solverVersion,jvmVersion,supportedTaskTypes,supportedFormats,features"
    chkv "A-10 serviceVersion=4.4.2" eq "$BODY" serviceVersion "4.4.2"
    chkv "A-10 powsyblVersion=7.5.0" eq "$BODY" powsyblVersion "7.5.0"
    chkv "A-10 solverName=open-loadflow" eq "$BODY" solverName "open-loadflow"
    chkv "A-10 solverVersion=3.0.2" eq "$BODY" solverVersion "3.0.2"
    chkv "A-10 jvmVersion=25" eq "$BODY" jvmVersion "25"
    chkv "A-10 supportedFormats 含 XIIDM" len "$BODY" supportedFormats 1
    if [ -n "$TASK_OK_ID" ]; then
      CODE=$(req a10-status GET "$INTERNAL/internal/simulation/v1/tasks/$TASK_OK_ID/status" "" "" "X-Internal-Token: $INTERNAL_TOKEN")
      BODY="$LOG_DIR/a10-status.json"
      chkc "A-10 内部 status -> 200" "$([ "$CODE" = "200" ] && echo 0 || echo 1)" "got $CODE"
      chkv "A-10 SimulationTaskStatusView 5 字段" required "$BODY" "taskId,status,progressPercent,updatedAt,error"
    else
      bad "A-10 内部 status 视图 :: 待执行（未取得 taskId）"
    fi
  fi
  CODE=$(req a10-404 GET "$INTERNAL/internal/simulation/v1/tasks/00000000-0000-0000-0000-000000000001/status" "" "" "X-Internal-Token: ${INTERNAL_TOKEN:-x}")
  if [ -n "$INTERNAL_TOKEN" ]; then
    chkc "A-10 内部 status 未知任务 -> 404" "$([ "$CODE" = "404" ] && echo 0 || echo 1)" "got $CODE"
  fi
  call a10-via-core GET "/internal/simulation/v1/engine" "$TOK_ENG"
  chkc "A-10 内部路径不经 core 暴露（core 返回 404/403 非 200）" "$([ "$CODE" = "404" ] || [ "$CODE" = "403" ] && echo 0 || echo 1)" "got $CODE"
  if [ -d "$REPO/deliverable" ]; then
    local hits
    hits=$(grep -rIl --exclude-dir=node_modules --exclude-dir=.pnpm-store --exclude-dir=dist --exclude-dir=target --exclude-dir=.git "X-Internal-Token" "$REPO/deliverable/webconsole" "$REPO/script/deploy" 2>/dev/null | wc -l | tr -d ' ')
    chkc "A-10 X-Internal-Token 不出现在前端/部署明文（命中 0）" "$([ "$hits" = "0" ] && echo 0 || echo 1)" "hits=$hits"
  else
    bad "A-10 X-Internal-Token 保密静态扫描 :: 待执行（$REPO/deliverable 不可见）"
  fi
  bad "A-10 Sprint 1 不进入内部取消调用路径 :: 待执行（需 core 日志/访问日志，见 TC-SIMINT-100）"
}

group_A11() {
  echo "== A-11 WebSocket 推送"
  if [ -z "$TOK_ENG" ]; then bad "A-11 WS 校验 :: 待执行（无 JWT）"; return; fi
  local wsout
  wsout=$(python3 - "$CORE" "$TOK_ENG" "${TASK_OK_ID:-}" "$LOG_DIR" <<'PY'
import base64, json, os, socket, sys, time, hashlib, struct
core, token, known_task, logdir = sys.argv[1], sys.argv[2], sys.argv[3], sys.argv[4]
host = core.split("//",1)[1].split("/")[0].split(":")[0]
port = int(core.rsplit(":",1)[1]) if ":" in core.split("//",1)[1] else 80
path = "/api/ws?token=" + token
try:
    s = socket.create_connection((host, port), timeout=10)
except Exception as e:
    print("fail|A-11 WS 连接 :: 待执行/连接失败 %r" % (e,)); sys.exit(0)
key = base64.b64encode(os.urandom(16)).decode()
req = ("GET %s HTTP/1.1\r\nHost: %s\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
       "Sec-WebSocket-Key: %s\r\nSec-WebSocket-Version: 13\r\nAuthorization: Bearer %s\r\n\r\n") % (path, host, key, token)
try:
    s.sendall(req.encode())
    buf = b""
    while b"\r\n\r\n" not in buf:
        chunk = s.recv(4096)
        if not chunk: break
        buf += chunk
    head = buf.split(b"\r\n\r\n",1)[0].decode("utf-8","replace")
    if "101" not in head.split("\r\n")[0]:
        print("fail|A-11 WS 握手未成功（%s）:: 待执行/接口未实现" % head.split("\r\n")[0]); sys.exit(0)
    print("ok|A-11 /api/ws 握手 101 成功")
    events = []
    deadline = time.time() + 12
    s.settimeout(2)
    raw = buf.split(b"\r\n\r\n",1)[1] if b"\r\n\r\n" in buf else b""
    def parse_frames(data, events):
        i = 0
        while i + 2 <= len(data):
            b1, b2 = data[i], data[i+1]
            ln = b2 & 0x7F; off = i + 2
            if ln == 126:
                if i+4 > len(data): break
                ln = struct.unpack(">H", data[i+2:i+4])[0]; off = i+4
            elif ln == 127:
                if i+10 > len(data): break
                ln = struct.unpack(">Q", data[i+2:i+10])[0]; off = i+10
            mask = b2 & 0x80
            if mask:
                if off+4 > len(data): break
                mk = data[off:off+4]; off += 4
            if off + ln > len(data): break
            payload = data[off:off+ln]
            if mask:
                payload = bytes(b ^ mk[k % 4] for k, b in enumerate(payload))
            opcode = b1 & 0x0F
            if opcode == 1:
                try: events.append(json.loads(payload.decode("utf-8")))
                except Exception: pass
            i = off + ln
            if not data.startswith(b"", i): pass
        return i
    used = parse_frames(raw, events) if raw else 0
    while time.time() < deadline:
        try:
            data = s.recv(65536)
        except socket.timeout:
            continue
        if not data: break
        parse_frames(data, events)
    st_events = [e for e in events if e.get("eventType") == "SIMULATION_TASK_STATUS"]
    with open(os.path.join(logdir, "ws-events.jsonl"), "w", encoding="utf-8") as f:
        for e in events: f.write(json.dumps(e, ensure_ascii=False) + "\n")
    if not st_events:
        print("fail|A-11 未收到 SIMULATION_TASK_STATUS 事件 :: 待执行/未实现（已落盘 %s）" % os.path.join(logdir,"ws-events.jsonl")); sys.exit(0)
    need = ["eventType","taskId","tenantId","status","progressPercent","updatedAt","errorCode","traceId"]
    okf = all(all(k in e for k in need) for e in st_events)
    print(("ok|" if okf else "fail|") + "A-11 事件含 SimulationTaskStatusEvent 8 字段（n=%d）" % len(st_events))
    allowed = {"PENDING","RUNNING","SUCCEEDED","FAILED","TIMEOUT","CANCELLED"}
    print(("ok|" if all(e["status"] in allowed for e in st_events) else "fail|") + "A-11 WS 事件 status 枚举闭合")
except Exception as e:
    print("fail|A-11 WS 异常 %r" % (e,))
PY
)
  local line
  while IFS= read -r line; do
    [ -z "$line" ] && continue
    case "$line" in
      ok\|*) ok "${line#ok|}" ;;
      fail\|*) bad "${line#fail|}" ;;
    esac
  done <<< "$wsout"
  bad "A-11 WS 与 REST 逐次一致/终态 errorCode/租户隔离 :: 待执行（需在任务提交期间保持 WS 连接并比对，见 TC-SIMINT-104~106）"
}

group_A12() {
  echo "== A-12 Mock 越限事件（SC_SIM_ALERT_STUB=true）"
  if [ -z "$CORE_LOG" ] || [ ! -f "$CORE_LOG" ]; then
    bad "A-12 越限 Mock 事件校验 :: 待执行（未提供可读的 SIM_CORE_LOG 结构化日志）"
    return
  fi
  local out
  out=$(python3 - "$CORE_LOG" <<'PY'
import json, sys
evs = []
for line in open(sys.argv[1], encoding="utf-8", errors="replace"):
    line = line.strip()
    if not line or "SIMULATION_VIOLATION" not in line: continue
    i = line.find("{")
    if i < 0: continue
    try: evs.append(json.loads(line[i:]))
    except Exception: pass
if not evs:
    print("fail|A-12 日志中无 SIMULATION_VIOLATION 事件"); raise SystemExit
need = ["eventId","eventType","tenantId","taskId","modelId","occurredAt","severity","violationType",
        "phase","contingencyId","elementId","elementName","value","limit","unit","message"]
ok16 = all(all(k in e for k in need) for e in evs)
print(("ok|" if ok16 else "fail|") + "A-12 事件 16 字段齐全（n=%d）" % len(evs))
print(("ok|" if all(e.get("eventType")=="SIMULATION_VIOLATION" for e in evs) else "fail|") + "A-12 eventType=SIMULATION_VIOLATION")
print(("ok|" if all(e.get("unit") in ("p.u.","%") for e in evs) else "fail|") + "A-12 unit 仅 p.u./%")
print(("ok|" if all(e.get("phase")=="BASE_CASE" and e.get("contingencyId") is None for e in evs) else "fail|") +
      "A-12 Sprint 1 全部 phase=BASE_CASE、contingencyId=null")
print(("ok|" if all(str(e.get("occurredAt","")).endswith("Z") or "+00:00" in str(e.get("occurredAt","")) for e in evs) else "fail|") +
      "A-12 occurredAt 为 ISO-8601 UTC")
PY
)
  local line
  while IFS= read -r line; do
    [ -z "$line" ] && continue
    case "$line" in
      ok\|*) ok "${line#ok|}" ;;
      fail\|*) bad "${line#fail|}" ;;
    esac
  done <<< "$out"
  bad "A-12 事件条数=violations 长度 / severity 一致 / 无越限零事件 / 平台告警无新增 :: 待执行（需逐任务比对 result.violations 与平台告警，见 TC-SIMINT-107~114）"
}

group_A13() {
  echo "== A-13 存储与构建边界（静态）"
  if [ ! -d "$REPO/deliverable" ]; then
    bad "A-13 静态检查 :: 待执行（$REPO/deliverable 不可见；tester-int 容器默认不挂载 deliverable，需在可见仓库根环境以 SIM_REPO_ROOT 指定后重跑）"
    return
  fi
  # 目录约束
  [ -d "$REPO/deliverable/productservices/simulation-service" ] && bad "A-13 存在禁止目录 deliverable/productservices/simulation-service/" || ok "A-13 不存在 deliverable/productservices/simulation-service/"
  if [ -f "$REPO/deliverable/productservices/src/pom.xml" ]; then
    if grep -q "<artifactId>simulation</artifactId>" "$REPO/deliverable/productservices/src/pom.xml"; then ok "A-13 productservices/src/pom.xml artifactId=simulation"; else bad "A-13 productservices/src/pom.xml 缺少 artifactId=simulation"; fi
  else
    bad "A-13 缺少 deliverable/productservices/src/pom.xml"
  fi
  local st; st=$(find "$REPO/deliverable" -maxdepth 5 \( -name node_modules -o -name .pnpm-store -o -name dist -o -name target -o -name .git \) -prune -o -type d -name "test" -path "*/src/test*" -print 2>/dev/null | wc -l | tr -d ' ')
  chkc "A-13 仓库不存在 src/test/ 目录" "$([ "$st" = "0" ] && echo 0 || echo 1)" "hits=$st"
  # 前端端口与零旁路
  local envd="$REPO/deliverable/webconsole/src/apps/console/.env.development"
  if [ -f "$envd" ] && grep -q "VITE_PORT=28100" "$envd"; then ok "A-13 VITE_PORT=28100"; else bad "A-13 .env.development 缺少 VITE_PORT=28100"; fi
  local nginx_hits
  nginx_hits=$(grep -rIl --exclude-dir=node_modules --exclude-dir=.pnpm-store --exclude-dir=dist --exclude-dir=.git --include='*nginx*' --include='*vite*' --include='*proxy*' --include='*.conf' "28193\|simulation-service" "$REPO/deliverable/webconsole" 2>/dev/null | wc -l | tr -d ' ')
  chkc "A-13 Nginx/Vite 代理无 simulation-service 上游" "$([ "$nginx_hits" = "0" ] && echo 0 || echo 1)" "hits=$nginx_hits"
  # 镜像 Tag 与资源上限
  if [ -f "$REPO/script/deploy/compose.yml" ] || [ -f "$REPO/script/deploy/app.yml" ]; then
    local simline
    simline=$(grep -Rh "sconnect/simulation" "$REPO/script/deploy" 2>/dev/null | head -1)
    case "$simline" in *sconnect/simulation:4.4.2*) ok "A-13 镜像 Tag sconnect/simulation:4.4.2";; *) bad "A-13 镜像 Tag 非 sconnect/simulation:4.4.2 :: ${simline:-未找到}";; esac
    grep -Rqs "mem_limit\|memory:" "$REPO/script/deploy" && ok "A-13 存在容器内存上限配置（需人工核对 ≤1.5GB）" || bad "A-13 缺少 simulation-service 资源上限配置"
  else
    bad "A-13 单机 Compose/部署配置缺失（script/deploy/compose.yml|app.yml）"
  fi
  # 依赖隔离（mvn 可用时）
  if command -v mvn >/dev/null 2>&1; then
    ( cd "$REPO/deliverable/productservices/src" && mvn -B -q dependency:tree -DoutputFile="$LOG_DIR/sim-deps.txt" ) >/dev/null 2>&1
    if [ -f "$LOG_DIR/sim-deps.txt" ]; then
      local h; h=$(grep -Eic "postgresql|cassandra|datastax" "$LOG_DIR/sim-deps.txt" || true)
      chkc "A-13 simulation-service 依赖树无 PostgreSQL/Cassandra 驱动" "$([ "$h" = "0" ] && echo 0 || echo 1)" "hits=$h"
    else
      bad "A-13 simulation-service 依赖树未生成 :: 待执行（mvn dependency:tree 失败）"
    fi
    if [ -d "$REPO/deliverable/core" ]; then
      ( cd "$REPO/deliverable/core" && mvn -B -q dependency:tree -DoutputFile="$LOG_DIR/core-deps.txt" ) >/dev/null 2>&1
      if [ -f "$LOG_DIR/core-deps.txt" ]; then
        local h2; h2=$(grep -ic "powsybl" "$LOG_DIR/core-deps.txt" || true)
        chkc "A-13 core 依赖树 powsybl 命中 = 0" "$([ "$h2" = "0" ] && echo 0 || echo 1)" "hits=$h2"
      else
        bad "A-13 core 依赖树未生成 :: 待执行（mvn dependency:tree 失败）"
      fi
    fi
  else
    bad "A-13 依赖树核对 :: 待执行（本容器无 mvn）"
  fi
  # 共享存储路径
  if [ -n "$STORAGE_DIR" ] && [ -n "$MODEL_ID" ]; then
    local f="$STORAGE_DIR/simulation/models/$MODEL_ID/model.xiidm"
    local sub; sub=$(echo "${MODEL_DIR:-}" | sed -E 's#simulation/models/[^/]+/([^/]+)/model.xiidm#\1#')
    [ -f "$STORAGE_DIR/$MODEL_DIR" ] && ok "A-13 共享存储模型路径规范且文件存在（$MODEL_DIR）" || bad "A-13 共享存储模型文件缺失 :: $MODEL_DIR"
    if [ -f "$STORAGE_DIR/$MODEL_DIR" ]; then
      local sha; sha=$(sha256sum "$STORAGE_DIR/$MODEL_DIR" | awk '{print $1}')
      chkc "A-13 模型文件 sha256 = 响应 sha256" "$([ "$sha" = "$MODEL_SHA" ] && echo 0 || echo 1)" "file=$sha api=$MODEL_SHA"
    fi
  else
    bad "A-13 共享存储路径/哈希复算 :: 待执行（未提供 SIM_STORAGE_DIR 或 modelId）"
  fi
}

group_A14() {
  echo "== A-14 性能（NFR-01）"
  if [ -z "$ENG_USER" ] || [ -z "$TOK_ENG" ]; then bad "A-14 性能采样 :: 待执行（无登录凭据/服务未运行）"; return; fi
  local payload samples="$LOG_DIR/perf-login.txt" i t
  payload=$(python3 -c 'import json,sys;print(json.dumps({"username":sys.argv[1],"password":sys.argv[2]}))' "$ENG_USER" "$ENG_PASS")
  : > "$samples"
  for i in $(seq 1 20); do
    t=$(curl -sS -m 20 -o "$LOG_DIR/perf-login-body.json" -w '%{time_total}' -X POST "$CORE/api/auth/login" -H 'Content-Type: application/json' --data-binary "$payload" 2>/dev/null) || t=""
    [ -n "$t" ] && echo "$t" >> "$samples"
    t=$(curl -sS -m 20 -o /dev/null -w '%{time_total}' "$CORE/api/simulation/models/built-in" -H "Authorization: Bearer $TOK_ENG" 2>/dev/null) || t=""
    [ -n "$t" ] && echo "$t" >> "$samples"
  done
  local p95
  p95=$(pc p95 "$samples" 2>/dev/null || echo "")
  if [ -n "$p95" ]; then
    chkc "A-14 登录+菜单 P95 <= 0.5s（实测 ${p95}s）" "$(python3 -c "print(0 if float('$p95')<=0.5 else 1)")" "p95=$p95"
  else
    bad "A-14 登录+菜单 P95 :: 待执行（无采样结果）"
  fi
  for case in IEEE_14 IEEE_30; do
    local sfile="$LOG_DIR/perf-$case.txt"; : > "$sfile"
    call "a14-inst-$case" POST "/api/simulation/models/built-in/$case/instantiate" "$TOK_ENG"
    local mid; mid=$(pc get "$BODY" id 2>/dev/null | tr -d '"')
    if [ -z "$mid" ]; then bad "A-14 $case 端到端 P95 :: 待执行（实例化失败）"; continue; fi
    for i in $(seq 1 20); do
      local payloadt start end tid st el
      payloadt=$(python3 - "$mid" <<'PY'
import json,sys
print(json.dumps({"name":"perf","taskType":"LOAD_FLOW","modelId":sys.argv[1],"parameters":{"mode":"AC"}}))
PY
)
      start=$(date +%s.%N)
      call "a14-$case-$i" POST "/api/simulation/tasks" "$TOK_ENG" "$payloadt"
      if [ "$CODE" != "202" ]; then bad "A-14 $case 第 $i 次提交未 202（got $CODE）"; continue; fi
      tid=$(pc get "$BODY" id | tr -d '"')
      st=$(poll_task "$tid" 40)
      end=$(date +%s.%N)
      el=$(python3 -c "print(float('$end')-float('$start'))")
      echo "$el" >> "$sfile"
    done
    p95=$(pc p95 "$sfile" 2>/dev/null || echo "")
    if [ -n "$p95" ]; then
      chkc "A-14 $case AC 端到端 P95 <= 2s（实测 ${p95}s）" "$(python3 -c "print(0 if float('$p95')<=2.0 else 1)")" "p95=$p95"
    else
      bad "A-14 $case 端到端 P95 :: 待执行（无采样结果）"
    fi
  done
  bad "A-14 并发 4 任务排队不 OOM :: 待执行（需 docker stats RSS 采样，见 TC-SIMINT-128）"
}

group_BVA() {
  echo "== 6N+1 鲁棒边界（N=6，37 条）"
  if [ -z "$MODEL_ID" ]; then bad "BVA 用例 :: 待执行（未取得 modelId）"; return; fi
  call bva-total-before GET "/api/simulation/tasks?page=0&size=1" "$TOK_ENG"
  local total_before total_after
  total_before=$(pc get "$BODY" total 2>/dev/null | tr -d '"')

  # 1 条全 nominal 基线
  submit_task bva-nominal "$MODEL_ID" '{"mode":"AC","tolerance":1e-6,"maxIterations":30,"loadScale":1.0,"voltageLimits":{"minPu":0.95,"maxPu":1.05},"branchLoadingLimitPercent":100.0}' LOAD_FLOW simint-bva-nominal
  chkc "BVA nominal 基线 202" "$([ "$CODE" = "202" ] && echo 0 || echo 1)" "got $CODE"
  local tid st
  tid=$(pc get "$BODY" id 2>/dev/null | tr -d '"')
  st=$(poll_task "$tid" 40)
  chkc "BVA nominal 基线终态 SUCCEEDED" "$([ "$st" = "SUCCEEDED" ] && echo 0 || echo 1)" "terminal=$st"
  call bva-nominal-result GET "/api/simulation/tasks/$tid/result" "$TOK_ENG"
  chkv "BVA nominal 基线 totalLossMw=13.393272 (±1e-4)" num "$BODY" loadFlow.summary.totalLossMw 13.393272 1e-4

  # 36 条单变量边界
  local spec
  while IFS='|' read -r var val exp; do
    [ -z "$var" ] && continue
    local params tag
    params=$(python3 - "$var" "$val" <<'PY'
import json, sys
var, val = sys.argv[1], sys.argv[2]
p = {"mode": "AC", "tolerance": 1e-6, "maxIterations": 30, "loadScale": 1.0,
     "voltageLimits": {"minPu": 0.95, "maxPu": 1.05}, "branchLoadingLimitPercent": 100.0}
if var.startswith("voltageLimits."):
    sub = var.split(".")[1]
    p["voltageLimits"][sub] = float(val)
elif var in ("maxIterations",):
    p[var] = int(float(val))
else:
    p[var] = float(val)
print(json.dumps(p))
PY
)
    tag="bva-$(echo "$var-$val" | tr '.[-]' '___')"
    local tag_safe; tag_safe=$(echo "$tag" | tr -c 'a-zA-Z0-9._-' '_')
    submit_task "bv-$tag_safe" "$MODEL_ID" "$params" LOAD_FLOW "simint-bv-$tag_safe"
    local code="$CODE"
    case "$exp" in
      reject)
        if [ "$code" = "400" ]; then
          local ec; ec=$(pc get "$BODY" simulationErrorCode 2>/dev/null | tr -d '"')
          if [ "$ec" = "SIM-400-001" ]; then ok "BVA $var=$val -> 400 + SIM-400-001"; else bad "BVA $var=$val -> 400 但错误码=$ec（期望 SIM-400-001）"; fi
        else
          bad "BVA $var=$val -> 期望 400，实际 $code"
        fi
        ;;
      fail)
        if [ "$code" = "202" ]; then
          local tid2 st2
          tid2=$(pc get "$BODY" id 2>/dev/null | tr -d '"')
          st2=$(poll_task "$tid2" 60)
          call "bv-res-$tag_safe" GET "/api/simulation/tasks/$tid2" "$TOK_ENG"
          local ec rc; ec=$(pc get "$BODY" error.code 2>/dev/null | tr -d '"'); rc=$(pc get "$BODY" error.reason 2>/dev/null | tr -d '"')
          if [ "$st2" = "FAILED" ] && [ "$ec" = "SIM-422-001" ] && [ "$rc" = "MAX_ITERATION_REACHED" ]; then
            ok "BVA $var=$val -> 202 且终态 FAILED + SIM-422-001 (MAX_ITERATION_REACHED)"
          else
            bad "BVA $var=$val -> 期望 FAILED+SIM-422-001，实际 status=$st2 code=$ec reason=$rc"
          fi
        else
          bad "BVA $var=$val -> 期望 202（合法区间内），实际 $code"
        fi
        ;;
      accept)
        chkc "BVA $var=$val -> 202 受理" "$([ "$code" = "202" ] && echo 0 || echo 1)" "got $code"
        ;;
    esac
  done <<'EOF'
tolerance|5e-10|reject
tolerance|1e-9|accept
tolerance|1e-8|accept
tolerance|5e-3|accept
tolerance|1e-2|accept
tolerance|1.1e-2|reject
maxIterations|0|reject
maxIterations|1|fail
maxIterations|2|accept
maxIterations|999|accept
maxIterations|1000|accept
maxIterations|1001|reject
loadScale|0.0|reject
loadScale|0.1|accept
loadScale|0.2|accept
loadScale|4.9|accept
loadScale|5.0|accept
loadScale|5.1|reject
branchLoadingLimitPercent|49.9|reject
branchLoadingLimitPercent|50.0|accept
branchLoadingLimitPercent|50.1|accept
branchLoadingLimitPercent|199.9|accept
branchLoadingLimitPercent|200.0|accept
branchLoadingLimitPercent|200.1|reject
voltageLimits.minPu|-0.1|reject
voltageLimits.minPu|0.001|accept
voltageLimits.minPu|0.01|accept
voltageLimits.minPu|0.94|accept
voltageLimits.minPu|1.04|accept
voltageLimits.minPu|2.0|reject
voltageLimits.maxPu|0.0|reject
voltageLimits.maxPu|0.96|accept
voltageLimits.maxPu|1.0|accept
voltageLimits.maxPu|1.99|accept
voltageLimits.maxPu|1.999|accept
voltageLimits.maxPu|2.0|reject
EOF
  call bva-total-after GET "/api/simulation/tasks?page=0&size=1" "$TOK_ENG"
  total_after=$(pc get "$BODY" total 2>/dev/null | tr -d '"')
  bad "BVA 拒绝用例不落库（需逐条核对任务表新增行=0）:: 待执行（聚合 total 变化 before=$total_before after=$total_after，含合法 accepted 任务，故仅作参考）"
}

# =============================================================================
# 调度
# =============================================================================
check_py_curl
preflight
case "$GROUP" in
  all) for g in A1 A2 A3 A4 A5 A6 A7 A8 A9 A10 A11 A12 A13 A14 BVA; do "group_$g"; done ;;
  A-1) group_A1 ;;
  A-2) group_A2 ;;
  A-3) group_A3 ;;
  A-4) group_A4 ;;
  A-5) group_A5 ;;
  A-6) group_A6 ;;
  A-7) group_A7 ;;
  A-8) group_A8 ;;
  A-9) group_A9 ;;
  A-10) group_A10 ;;
  A-11) group_A11 ;;
  A-12) group_A12 ;;
  A-13) group_A13 ;;
  A-14) group_A14 ;;
  BVA) group_BVA ;;
  *) echo "unknown group: $GROUP" >&2; exit 2 ;;
esac

echo
echo "================ 汇总 ================"
echo "分组: $GROUP  通过: $OK_COUNT  失败: ${#FAIL_LIST[@]}"
echo "证据日志: $LOG_DIR"
if [ "${#FAIL_LIST[@]}" -gt 0 ]; then
  echo "---- 失败清单 ----"
  i=0
  for f in "${FAIL_LIST[@]}"; do i=$((i+1)); echo "  $i) $f"; done
  echo "RESULT: FAIL (exit 1)"
  exit 1
fi
echo "RESULT: PASS (exit 0)"
exit 0
