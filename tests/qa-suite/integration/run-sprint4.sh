#!/usr/bin/env bash
# =====================================================================
# run-sprint4.sh — SConnect Sprint 4 (4.4.5) 轨道 A 集成/安全测试入口
#   用例: test-cases-sprint4.md (TC-CLINT-0001 ~ TC-CLINT-0007)
#   用法:
#     bash run-sprint4.sh --fixtures-only          # 离线夹具/用例库自检 (exit 0)
#     bash run-sprint4.sh --topology <topology.json>  # 校验宿主导出的 compose config JSON
#     bash run-sprint4.sh --live                   # 经网关执行实时断言（需环境变量）
#   退出码: 0 通过; 1 失败/拓扑契约缺口; 2 BLOCKED 或参数错误
#   写入边界: 仅本目录；live 证据写 $SC_EVIDENCE_DIR（默认 ${TMPDIR:-/tmp}/sprint4-int-evidence）
#   诚实红线: 不伪造结果；网络不可达记 FAIL；缺少必需环境变量记 BLOCKED 并非零退出。
# =====================================================================
set -eu

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
CHECKER="$SCRIPT_DIR/sprint4_checks.py"

if ! command -v python3 >/dev/null 2>&1; then
  echo "[FAIL] python3 not found; stdlib only" >&2
  exit 1
fi

case "${1:-}" in
  --fixtures-only|--topology|--live)
    exec python3 "$CHECKER" "$@"
    ;;
  -h|--help|"")
    sed -n '2,13p' "$0"
    [ -n "${1:-}" ] && exit 0 || exit 2
    ;;
  *)
    echo "unknown argument: $1" >&2
    echo "usage: bash run-sprint4.sh [--fixtures-only | --topology <json> | --live]" >&2
    exit 2
    ;;
esac
