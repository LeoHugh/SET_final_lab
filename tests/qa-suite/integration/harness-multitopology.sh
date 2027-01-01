#!/usr/bin/env bash
# harness-multitopology.sh — Sprint 3 拓扑维度执行入口（轨道 A / tester-int 资产）
#
# 目的
#   把「部署拓扑」当作测试维度执行，而不是性能参数。
#     single（默认）= 1 WebUI × 1 core × 2 仿真副本（仓库既有编排，本脚本不做任何变更）
#     multi         = 2 WebUI × 2 core × 2 仿真副本
#   multi 拓扑服务于 TC-SIMINT-645（限流容量全局语义）、TC-SIMINT-646（入口幂等键）、
#   TC-SIMINT-647（撤权跨实例生效）：共享状态从「单入口串行化变量」变成真正的并发共享资源。
#
# 边界
#   - 不修改 script/deploy/ 下任何文件；多实例编排全部来自测试侧 overlay
#     tests/qa-suite/integration/topology/compose.topo-multi.yml；
#   - 不修改冻结契约基线；容量作用域与入口幂等键属 ba 待补契约缺项；
#   - 凭据只从环境变量读取，不进命令行参数、不回显、不落日志；
#   - 本脚本只产生执行事实（命令、退出码、计数），判定与缺陷单由执行者按
#     templates/交付与度量模板集.md 第 2.5 / 3 节写入 reports/sprint3/。
#
# 用法
#   bash harness-multitopology.sh --topology multi  --action up
#   bash harness-multitopology.sh --topology multi  --action status
#   bash harness-multitopology.sh --topology multi  --action probe
#   bash harness-multitopology.sh --topology multi  --action submit --count 13
#   bash harness-multitopology.sh --topology multi  --action down
#   bash harness-multitopology.sh --topology single --action status
#
# 环境变量（可按需覆盖）
#   CORE_URL_1 / CORE_URL_2       两个 core 入口，默认 http://localhost:28280 / http://localhost:28380
#   WEB_URL_1  / WEB_URL_2         两个 webconsole 入口，默认 http://localhost:28000 / http://localhost:28110
#   SIM_USER / SIM_PASS            仿真工程师账号（由测试配置注入，脚本不打印）
#   SIM_AUTH_URL                   登录路径，默认 /api/auth/login
#   SIM_TASK_PATH                  任务提交路径，默认 /api/simulation/tasks
#   SIM_MODEL_ID                   任务使用的模型 ID（LOAD_FLOW 内置算例），由测试配置注入
#   SIM_IDEM_HEADER                幂等键请求头名，默认 Idempotency-Key（契约缺项，登记后以其为准）
#   SIM_WAIT_SECONDS               health 等待上限，默认 180
#   HARNESS_OUT                    证据目录，默认 ${TMPDIR:-/tmp}/sim-topo-logs

set -uo pipefail

TOPO="single"
ACTION="status"
COUNT=13

# 脚本位于 <repo>/tests/qa-suite/integration/，向上三级即仓库根（compose 相对路径以仓库根为基准）。
REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../.." && pwd)"
BASE_COMPOSE="script/deploy/compose.yml"
TOPOLOGY_OVERLAY="tests/qa-suite/integration/topology/compose.topo-multi.yml"

CORE_URL_1="${CORE_URL_1:-http://localhost:28280}"
CORE_URL_2="${CORE_URL_2:-http://localhost:28380}"
WEB_URL_1="${WEB_URL_1:-http://localhost:28000}"
WEB_URL_2="${WEB_URL_2:-http://localhost:28110}"

SIM_AUTH_URL="${SIM_AUTH_URL:-/api/auth/login}"
SIM_TASK_PATH="${SIM_TASK_PATH:-/api/simulation/tasks}"
SIM_IDEM_HEADER="${SIM_IDEM_HEADER:-Idempotency-Key}"
SIM_WAIT_SECONDS="${SIM_WAIT_SECONDS:-180}"
HARNESS_OUT="${HARNESS_OUT:-${TMPDIR:-/tmp}/sim-topo-logs}"

die() { echo "[HARNESS][FAIL] $*" >&2; exit 1; }
say() { echo "[HARNESS] $*"; }

usage() {
  sed -n '1,40p' "${BASH_SOURCE[0]}" | sed -n 's/^# \{0,1\}//p'
  exit 0
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --topology) TOPO="${2:-}"; shift 2 ;;
    --action)   ACTION="${2:-}"; shift 2 ;;
    --count)    COUNT="${2:-}"; shift 2 ;;
    -h|--help)  usage ;;
    *) die "unknown argument: $1" ;;
  esac
done

case "$TOPO" in
  single|multi) ;;
  *) die "--topology must be single or multi (got: $TOPO)" ;;
esac
case "$ACTION" in
  up|down|status|probe|submit|all) ;;
  *) die "--action must be up|down|status|probe|submit|all (got: $ACTION)" ;;
esac

mkdir -p "$HARNESS_OUT" || die "cannot create HARNESS_OUT=$HARNESS_OUT"

docker_ok() { command -v docker >/dev/null 2>&1 && docker info >/dev/null 2>&1; }

compose_multi() {
  # 第一个 -f 必须是 script/deploy/compose.yml：工程名与相对路径（.generated/env/*）以它为准。
  ( cd "$REPO_ROOT" && docker compose -f "$BASE_COMPOSE" -f "$TOPOLOGY_OVERLAY" "$@" )
}

http_code() {
  # 只回状态码，正文丢弃，避免把令牌或业务数据写进日志。
  curl -s -o /dev/null -w '%{http_code}' --max-time "${2:-10}" "$1" 2>/dev/null || echo "000"
}

wait_health() {
  local url="$1" label="$2" waited=0
  while (( waited < SIM_WAIT_SECONDS )); do
    if [[ "$(http_code "${url}/actuator/health")" == "200" ]]; then
      say "$label health=200 (after ${waited}s)"
      return 0
    fi
    sleep 5; waited=$((waited + 5))
  done
  say "$label health wait exceeded ${SIM_WAIT_SECONDS}s"
  return 1
}

act_up() {
  if [[ "$TOPO" == "single" ]]; then
    say "single 拓扑沿用仓库既有编排，无需追加实例；若尚未起栈，请先执行 script/xinfra.sh 与 script/xcontainers.sh"
    return 0
  fi
  docker_ok || die "docker unavailable: multi 拓扑无法编排（执行记录请如实写 BLOCKED 并附本命令）"
  [[ -f "$REPO_ROOT/$TOPOLOGY_OVERLAY" ]] || die "overlay not found: $TOPOLOGY_OVERLAY"
  say "compose up (overlay: $TOPOLOGY_OVERLAY)"
  compose_multi up -d core-2 webconsole-2 || die "compose up core-2 webconsole-2 failed"
  wait_health "$CORE_URL_1" "core-1" || die "core-1 not healthy"
  wait_health "$CORE_URL_2" "core-2" || die "core-2 not healthy"
  say "multi 拓扑就绪：2 WebUI × 2 core × 2 仿真副本"
}

act_down() {
  if [[ "$TOPO" == "single" ]]; then
    say "single 拓扑下本脚本不停止任何容器"
    return 0
  fi
  docker_ok || die "docker unavailable: cannot tear down overlay"
  compose_multi rm -sf core-2 webconsole-2 || say "overlay teardown returned non-zero"
  say "overlay 实例已移除（shared volume 与 core-1/webconsole-1 不受影响）"
}

act_status() {
  say "topology=$TOPO"
  say "core-1     $(http_code "${CORE_URL_1}/actuator/health")  ${CORE_URL_1}"
  say "web-1      $(http_code "${WEB_URL_1}/")  ${WEB_URL_1}"
  if [[ "$TOPO" == "multi" ]]; then
    say "core-2     $(http_code "${CORE_URL_2}/actuator/health")  ${CORE_URL_2}"
    say "web-2      $(http_code "${WEB_URL_2}/")  ${WEB_URL_2}"
  fi
  if docker_ok; then
    say "containers:"
    docker ps --format '{{.Names}}\t{{.Image}}\t{{.Status}}' 2>/dev/null | grep -E 'core|webconsole|simulation' || true
  else
    say "docker unavailable: container 状态不可观测"
  fi
}

# 登录并只把令牌放进临时文件（0600），不打印、不进命令行。
login_token() {
  local url="$1" out="$2"
  [[ -n "${SIM_USER:-}" && -n "${SIM_PASS:-}" ]] || return 2
  local body
  body="$(printf '{"username":"%s","password":"%s"}' "$SIM_USER" "$SIM_PASS")"
  curl -s --max-time 15 -H 'Content-Type: application/json' -d "$body" "${url}${SIM_AUTH_URL}" \
    | sed -n 's/.*"token"[[:space:]]*:[[:space:]]*"\([^"]*\)".*/\1/p' > "$out" 2>/dev/null
  chmod 600 "$out" 2>/dev/null || true
  [[ -s "$out" ]]
}

task_payload() {
  # 最小合法载荷：内置 IEEE_14 的 AC 潮流；模型 ID 由测试配置注入。
  printf '{"modelId":"%s","taskType":"LOAD_FLOW","parameters":{"mode":"AC"}}' "${SIM_MODEL_ID:-}"
}

# 无间隔并发提交：每个请求一个后台会话，同一毫秒级窗口发出。
# 与既有 <=200 ms 间隔的「近同时」不同，这里不做任何间隔控制。
submit_concurrent() {
  local url="$1" token_file="$2" n="$3" tag="$4" idem="${5:-}"
  local token; token="$(cat "$token_file")"
  local payload; payload="$(task_payload)"
  local i
  for (( i = 1; i <= n; i++ )); do
    (
      if [[ -n "$idem" ]]; then
        curl -s -o /dev/null -w '%{http_code}\n' --max-time 30 \
          -H "Authorization: Bearer ${token}" \
          -H 'Content-Type: application/json' \
          -H "${SIM_IDEM_HEADER}: ${idem}" \
          -d "$payload" "${url}${SIM_TASK_PATH}"
      else
        curl -s -o /dev/null -w '%{http_code}\n' --max-time 30 \
          -H "Authorization: Bearer ${token}" \
          -H 'Content-Type: application/json' \
          -d "$payload" "${url}${SIM_TASK_PATH}"
      fi
    ) >> "${HARNESS_OUT}/${tag}.codes" 2>/dev/null &
  done
  wait
}

tally() {
  # 输出 "<202 数> <429 数> <其他数>"，供执行者填入 Test Run 记录。
  local f="$1"
  awk '{ if ($1=="202") a++; else if ($1=="429") b++; else c++ } END { printf "%d %d %d\n", a+0, b+0, c+0 }' "$f" 2>/dev/null
}

act_probe() {
  [[ "$TOPO" == "multi" ]] || die "probe 只在 multi 拓扑下有意义（single 拓扑由既有 run-sprint3.sh 覆盖）"
  act_status
  if [[ -z "${SIM_MODEL_ID:-}" ]]; then
    say "SIM_MODEL_ID 未注入：645/646/647 的提交阶段不可执行，补测命令见用例前置条件"
    return 0
  fi
  local t1="${HARNESS_OUT}/token-core1.txt" t2="${HARNESS_OUT}/token-core2.txt"
  if ! login_token "$CORE_URL_1" "$t1" || ! login_token "$CORE_URL_2" "$t2"; then
    say "登录凭据未注入或登录失败：SIM_USER / SIM_PASS 由测试配置提供，脚本不打印凭据"
    return 0
  fi
  say "TC-SIMINT-645 前置：两入口令牌已取得（不打印）"
  : > "${HARNESS_OUT}/task-645-core1.codes"
  : > "${HARNESS_OUT}/task-645-core2.codes"
  say "TC-SIMINT-645 提交：core-1 与 core-2 各 ${COUNT} 个无间隔并发请求（共 $((COUNT * 2)) 个，全局容量 24）"
  submit_concurrent "$CORE_URL_1" "$t1" "$COUNT" "task-645-core1"
  submit_concurrent "$CORE_URL_2" "$t2" "$COUNT" "task-645-core2"
  cat "${HARNESS_OUT}/task-645-core1.codes" "${HARNESS_OUT}/task-645-core2.codes" > "${HARNESS_OUT}/task-645-all.codes"
  read -r a b c <<< "$(tally "${HARNESS_OUT}/task-645-all.codes")"
  say "645 观测：202=${a} 429=${b} 其他=${c}（断言：202=24 且 429=2，任一入口超发即判失败）"
  say "证据目录：${HARNESS_OUT}"
}

act_submit() {
  [[ "$TOPO" == "multi" ]] || die "submit 只在 multi 拓扑下使用（single 拓扑用 run-sprint3.sh）"
  act_probe
}

case "$ACTION" in
  up)     act_up ;;
  down)   act_down ;;
  status) act_status ;;
  probe)  act_probe ;;
  submit) act_submit ;;
  all)    act_up; act_status; act_probe ;;
esac

say "done: topology=$TOPO action=$ACTION"
exit 0
