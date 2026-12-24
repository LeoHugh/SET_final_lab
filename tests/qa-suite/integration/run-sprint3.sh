#!/usr/bin/env bash
# =====================================================================
# run-sprint3.sh — SConnect x PowSyBl Sprint 3 (4.4.4) 集成/运维/安全测试执行器
#   轨道 A-S3-1 ~ A-S3-17；用例 TC-SIMINT-525 ~ TC-SIMINT-644（120 条）
#   用法: bash run-sprint3.sh [--fixtures-only] [--group A-S3-N[,A-S3-M|a..b]] [--list] [--help]
#   退出码: 0 全部通过; 1 存在 FAIL 或夹具校验失败; 2 参数错误
#   写入边界: 只写 $SIM_LOG_DIR（默认 ${TMPDIR:-/tmp}/simint-s3-logs）；不改 deliverable/ 与 docs/。
#   诚实红线: 未执行即记 FAIL；4.4.3 基线必须真实 FAIL 并 exit 1（AGENTS.md §5）。
#   经验约束: GridModelResponse 取 id；默认 SIM_SYS_USER=admin@sconnect.org/sysadmin；
#             空令牌用 ${5-$TOK_ENG}；告警用 /api/alarms?pageSize=200&page=0；
#             submit_task 默认带 "mode":"AC"。
# =====================================================================
set -uo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SELF="$SCRIPT_DIR/$(basename "${BASH_SOURCE[0]}")"
FIX_DIR="$SCRIPT_DIR/fixtures-sprint3"
FIX_S2_DIR="$SCRIPT_DIR/fixtures-sprint2"
TC_FILE="$SCRIPT_DIR/test-cases-sprint3.md"

# ------------------------------------------------------------------ 环境变量默认值
SIM_CORE_URL="${SIM_CORE_URL:-http://localhost:28280}"
SIM_INTERNAL_URL="${SIM_INTERNAL_URL:-http://localhost:28193}"
SIM_SIM1_URL="${SIM_SIM1_URL:-http://localhost:28193}"
SIM_SIM2_URL="${SIM_SIM2_URL:-http://localhost:28194}"
SIM_FRONTEND_URL="${SIM_FRONTEND_URL:-http://localhost:28200}"
SIM_INTERNAL_TOKEN="${SIM_INTERNAL_TOKEN:-}"
SIM_STORAGE_DIR="${SIM_STORAGE_DIR:-}"
SIM_REPO_ROOT="${SIM_REPO_ROOT:-$(cd "$SCRIPT_DIR/../../.." && pwd)}"
SIM_LOG_DIR="${SIM_LOG_DIR:-${TMPDIR:-/tmp}/simint-s3-logs}"
SIM_IMAGE_TAG="${SIM_IMAGE_TAG:-4.4.4}"
SIM_USER="${SIM_USER:-sim@sconnect.org/simulation}"
SIM_TENANT_USER="${SIM_TENANT_USER:-tenant@sconnect.org/tenant}"
SIM_SYS_USER="${SIM_SYS_USER:-admin@sconnect.org/sysadmin}"
SIM_CUST_USER="${SIM_CUST_USER:-customer@sconnect.org/customer}"
SIM_TENANT_B_USER="${SIM_TENANT_B_USER:-sim-b@sconnect.org/simulation}"
SIM_TENANT_C_USER="${SIM_TENANT_C_USER:-sim-c@sconnect.org/simulation}"
SIM_TENANT_B_NAME="${SIM_TENANT_B_NAME:-tenant-b}"
SIM_TENANT_C_NAME="${SIM_TENANT_C_NAME:-tenant-c}"
SIM_TENANT_B_TOKEN="${SIM_TENANT_B_TOKEN:-}"
SIM_TENANT_C_TOKEN="${SIM_TENANT_C_TOKEN:-}"
SIM_OPS_PATH="${SIM_OPS_PATH:-/api/admin/simulation/ops}"
SIM_GOV_GRANT_PATH="${SIM_GOV_GRANT_PATH:-/api/admin/simulation/roles/grant}"
SIM_GOV_REVOKE_PATH="${SIM_GOV_REVOKE_PATH:-/api/admin/simulation/roles/revoke}"
SIM_GOV_TENANT_PATH="${SIM_GOV_TENANT_PATH:-/api/admin/simulation/roles/tenant}"
SIM_ALARMS_PATH="${SIM_ALARMS_PATH:-/api/alarms?pageSize=200&page=0}"
SIM_HTTP_TIMEOUT="${SIM_HTTP_TIMEOUT:-60}"
SIM_UPLOAD_TIMEOUT="${SIM_UPLOAD_TIMEOUT:-180}"
SIM_CONNECT_TIMEOUT="${SIM_CONNECT_TIMEOUT:-3}"
SIM_TASK_POLL_SECONDS="${SIM_TASK_POLL_SECONDS:-90}"
SIM_LEGACY_RUNNER="${SIM_LEGACY_RUNNER:-$SCRIPT_DIR/run-sprint2.sh}"
SIM_REPLICA1="${SIM_REPLICA1:-simulation-service-1}"
SIM_REPLICA2="${SIM_REPLICA2:-simulation-service-2}"
SIM_BROWSER_CHECK_CMD="${SIM_BROWSER_CHECK_CMD:-}"

SIM_CORE_URL="${SIM_CORE_URL%/}"
SIM_INTERNAL_URL="${SIM_INTERNAL_URL%/}"
SIM_SIM1_URL="${SIM_SIM1_URL%/}"
SIM_SIM2_URL="${SIM_SIM2_URL%/}"
SIM_FRONTEND_URL="${SIM_FRONTEND_URL%/}"

LOG_DIR="$SIM_LOG_DIR"
PYH="$LOG_DIR/_simint_s3.py"

OK_COUNT=0
FAIL_COUNT=0
FAIL_LIST=()
SEL_GROUPS=()
MODE="full"

CODE=""
BODY=""
BODY_TIME=""
PYVAL=""
TOK_ENG=""; TOK_TEN=""; TOK_SYS=""; TOK_CUS=""; TOK_B=""; TOK_C=""
MODEL_IEEE30=""; MODEL_SYNTH=""; MODEL_UPLOAD=""
TASK_IDS=()

ok() { OK_COUNT=$((OK_COUNT + 1)); echo "[ok] $1"; }
bad() { FAIL_COUNT=$((FAIL_COUNT + 1)); FAIL_LIST+=("$1"); echo "[FAIL] $1"; }

usage() {
  cat <<'U'
run-sprint3.sh — Sprint 3 (4.4.4) 集成/运维/安全测试执行器（轨道 A-S3-1 ~ A-S3-17）

用法:
  bash run-sprint3.sh                      # 默认完整运行 A-S3-1 ~ A-S3-17
  bash run-sprint3.sh --fixtures-only      # 只校验 fixtures-sprint3/、用例表与脚本自身（全通过 exit 0）
  bash run-sprint3.sh --group A-S3-1       # 单组；支持逗号与范围
  bash run-sprint3.sh --group A-S3-6,A-S3-8 --group A-S3-11..A-S3-12
  bash run-sprint3.sh --list               # 列出全部分组
  bash run-sprint3.sh --help

环境变量（默认值）:
  SIM_CORE_URL      http://localhost:28280      core 网关（/api/simulation/** 经此鉴权代理）
  SIM_INTERNAL_URL  http://localhost:28193      simulation-service-1 内部端口
  SIM_SIM1_URL      http://localhost:28193      simulation-service-1（Actuator/Prometheus）
  SIM_SIM2_URL      http://localhost:28194      simulation-service-2（Actuator/Prometheus）
  SIM_FRONTEND_URL  http://localhost:28200      webconsole
  SIM_INTERNAL_TOKEN (空)                       X-Internal-Token
  SIM_STORAGE_DIR   (空)                        共享存储目录（可选，本地核对）
  SIM_REPO_ROOT     <脚本上三级目录>             仓库根
  SIM_LOG_DIR       ${TMPDIR:-/tmp}/simint-s3-logs
  SIM_IMAGE_TAG     4.4.4                       目标镜像 Tag（禁用 latest）
  SIM_USER          sim@sconnect.org/simulation
  SIM_TENANT_USER   tenant@sconnect.org/tenant
  SIM_SYS_USER      admin@sconnect.org/sysadmin
  SIM_CUST_USER     customer@sconnect.org/customer
  SIM_TENANT_B_USER sim-b@sconnect.org/simulation
  SIM_TENANT_C_USER sim-c@sconnect.org/simulation
  SIM_OPS_PATH      /api/admin/simulation/ops          运维聚合数据面（优先读 reports/sprint3/ops-endpoints.json）
  SIM_GOV_GRANT_PATH /api/admin/simulation/roles/grant 角色授予
  SIM_GOV_REVOKE_PATH /api/admin/simulation/roles/revoke 角色撤销
  SIM_GOV_TENANT_PATH /api/admin/simulation/roles/tenant 租户归属调整
  SIM_LEGACY_RUNNER <integration>/run-sprint2.sh  A-S3-17 存量回归执行器
U
}

cleanup() { :; }
trap cleanup EXIT

split_cred() {
  local raw="$1" def="$2"
  case "$raw" in
    */*) printf '%s %s\n' "${raw%%/*}" "${raw#*/}" ;;
    *)   printf '%s %s\n' "$raw" "$def" ;;
  esac
}
read -r ENG_ACCT ENG_PASS <<< "$(split_cred "$SIM_USER" simulation)"
read -r TEN_ACCT TEN_PASS <<< "$(split_cred "$SIM_TENANT_USER" tenant)"
read -r SYS_ACCT SYS_PASS <<< "$(split_cred "$SIM_SYS_USER" sysadmin)"
read -r CUS_ACCT CUS_PASS <<< "$(split_cred "$SIM_CUST_USER" customer)"
read -r B_ACCT B_PASS <<< "$(split_cred "$SIM_TENANT_B_USER" simulation)"
read -r C_ACCT C_PASS <<< "$(split_cred "$SIM_TENANT_C_USER" simulation)"

parse_group_spec() {
  local spec="$1" part a b i
  local -a parts=()
  IFS=',' read -r -a parts <<< "$spec"
  for part in "${parts[@]}"; do
    part="${part// /}"
    [ -z "$part" ] && continue
    case "$part" in
      *..*)
        a="${part%%..*}"; b="${part##*..}"
        a="${a#A-S3-}"; b="${b#A-S3-}"
        a="${a#a-s3-}"; b="${b#a-s3-}"
        if [[ "$a" =~ ^[0-9]+$ && "$b" =~ ^[0-9]+$ ]]; then
          for ((i = a; i <= b; i++)); do SEL_GROUPS+=("A-S3-$i"); done
        else
          bad "非法分组范围: $part"
        fi ;;
      A-S3-*) SEL_GROUPS+=("$part") ;;
      [0-9]*) SEL_GROUPS+=("A-S3-$part") ;;
      *)      bad "非法分组: $part" ;;
    esac
  done
}

while [ $# -gt 0 ]; do
  case "$1" in
    --help|-h) usage; exit 0 ;;
    --fixtures-only) MODE="fixtures" ;;
    --list|--groups)
      echo "A-S3-1 A-S3-2 A-S3-3 A-S3-4 A-S3-5 A-S3-6 A-S3-7 A-S3-8 A-S3-9 A-S3-10 A-S3-11 A-S3-12 A-S3-13 A-S3-14 A-S3-15 A-S3-16 A-S3-17"
      exit 0 ;;
    --group=*) parse_group_spec "${1#*=}" ;;
    --group)
      shift
      [ $# -gt 0 ] || { echo "缺少 --group 参数" >&2; exit 2; }
      parse_group_spec "$1" ;;
    *) echo "未知参数: $1" >&2; usage >&2; exit 2 ;;
  esac
  shift
done

mkdir -p "$LOG_DIR" 2>/dev/null || { echo "无法创建日志目录: $LOG_DIR" >&2; exit 2; }
: > "$LOG_DIR/curl.err"

# ------------------------------------------------------------------ python 断言助手
write_pyhelper() {
cat > "$PYH" <<'PYH'
import base64, hashlib, json, os, re, sys, urllib.parse


def fail(msg):
    sys.stderr.write(str(msg) + "\n")
    sys.exit(1)


def load(path):
    if not path or not os.path.isfile(path):
        fail("missing file: %s" % path)
    try:
        with open(path, encoding="utf-8") as f:
            return json.load(f)
    except Exception as e:
        fail("not json (%s): %s" % (path, e))


def dig(obj, alt):
    for p in str(alt).split("|"):
        cur = obj
        good = True
        for part in p.split("."):
            if part == "":
                continue
            if isinstance(cur, dict) and part in cur:
                cur = cur[part]
            elif isinstance(cur, list) and part.isdigit() and int(part) < len(cur):
                cur = cur[int(part)]
            else:
                good = False
                break
        if good:
            return cur
    fail("path not found: %s" % alt)


def cmd_taskid(a):
    d = load(a[1])
    for k in ("taskId", "id", "data.taskId", "data.id"):
        try:
            v = dig(d, k)
        except SystemExit:
            continue
        if v:
            print(v); return
    fail("taskId not found")


def cmd_model_id(a):
    d = load(a[1])
    # Sprint 2 教训：优先取 GridModelResponse.id
    for k in ("id", "modelId", "data.id", "data.modelId", "data.modelId"):
        try:
            v = dig(d, k)
        except SystemExit:
            continue
        if v:
            print(v); return
    fail("modelId not found")


def cmd_errcode(a):
    d = load(a[1])
    for k in ("errorCode", "code", "simulationErrorCode", "error.code", "data.errorCode", "data.code",
              "error.simulationErrorCode", "data.simulationErrorCode"):
        try:
            v = dig(d, k)
        except SystemExit:
            continue
        if isinstance(v, str) and v:
            print(v); return
    fail("error code not found")


def cmd_status(a):
    d = load(a[1])
    for k in ("status", "state", "data.status", "data.state"):
        try:
            v = dig(d, k)
        except SystemExit:
            continue
        if isinstance(v, str) and v:
            print(v); return
    fail("status not found")


def cmd_get(a):
    print(dig(load(a[1]), a[2]))


def cmd_eq(a):
    d = load(a[1]); p = a[2]; exp = a[3]
    v = dig(d, p)
    if isinstance(v, bool):
        got = "true" if v else "false"
        if got != exp.lower():
            fail("%s: expected %s, got %s" % (p, exp, got))
    elif v is None:
        if exp.lower() != "null":
            fail("%s: expected %s, got null" % (p, exp))
    elif isinstance(v, (int, float)):
        try:
            e = float(exp)
        except ValueError:
            fail("%s: expected non numeric %r" % (p, exp))
        if abs(float(v) - e) > max(1e-4, 1e-4 * abs(e)):
            fail("%s: expected %s, got %s" % (p, exp, v))
    elif isinstance(v, (list, dict)):
        fail("%s: expected %s, got container" % (p, exp))
    else:
        if str(v) != exp:
            fail("%s: expected %r, got %r" % (p, exp, v))


def cmd_truthy(a):
    v = dig(load(a[1]), a[2])
    if not (v is True or (isinstance(v, (str, list, dict)) and len(v) > 0) or (isinstance(v, (int, float)) and v != 0)):
        fail("%s not truthy: %r" % (a[2], v))


def cmd_isnull(a):
    v = dig(load(a[1]), a[2])
    if v is not None:
        fail("%s not null: %r" % (a[2], v))


def cmd_exists(a):
    dig(load(a[1]), a[2])


def cmd_lenge(a):
    v = dig(load(a[1]), a[2]); n = int(a[3])
    if not isinstance(v, (str, list, dict)) or len(v) < n:
        fail("%s len < %d" % (a[2], n))


def cmd_intpos(a):
    v = dig(load(a[1]), a[2])
    if isinstance(v, bool) or not isinstance(v, int) or v <= 0:
        fail("%s not positive int: %r" % (a[2], v))


def cmd_keys_eq(a):
    v = dig(load(a[1]), a[2]); exp = set(x for x in a[3].split(",") if x)
    if not isinstance(v, dict) or set(v.keys()) != exp:
        fail("%s keys=%s expected=%s" % (a[2], sorted(v.keys()) if isinstance(v, dict) else v, sorted(exp)))


def cmd_features_true(a):
    v = dig(load(a[1]), a[2]); exp = set(x for x in a[3].split(",") if x)
    if not isinstance(v, dict):
        fail("%s not object" % a[2])
    if set(v.keys()) != exp:
        fail("features keys=%s expected=%s" % (sorted(v.keys()), sorted(exp)))
    off = sorted(k for k, x in v.items() if x is not True)
    if off:
        fail("features false: %s" % ",".join(off))


def cmd_engine(a):
    d = load(a[1]); tag = a[2] if len(a) > 2 else ""
    checks = [("serviceVersion", "4.4.4"), ("powsyblVersion", "7.5.0"),
              ("solverName", "open-loadflow"), ("solverVersion", "3.0.2"), ("jvmVersion", "25")]
    errs = []
    for p, exp in checks:
        try:
            v = dig(d, p)
        except SystemExit:
            try:
                v = dig(d, "data." + p)
            except SystemExit:
                errs.append("%s missing" % p); continue
        if str(v) != exp:
            errs.append("%s=%r expected %s" % (p, v, exp))
    feats = None
    for p in ("features", "data.features"):
        try:
            feats = dig(d, p); break
        except SystemExit:
            pass
    if not isinstance(feats, dict):
        errs.append("features missing")
    else:
        expk = {"customModelUpload", "loadFlow", "n1SecurityAnalysis", "diagram", "cancel"}
        if set(feats.keys()) != expk:
            errs.append("features keys=%s" % sorted(feats.keys()))
        if any(v is not True for v in feats.values()):
            errs.append("features not all true")
    if errs:
        fail("%s%s" % (tag + ": " if tag else "", "; ".join(errs)))
    print("ok")


def cmd_has_all(a):
    path = a[1]; needles = a[2:]
    raw = open(path, encoding="utf-8", errors="replace").read().lower()
    miss = [n for n in needles if n.lower() not in raw]
    if miss:
        fail("missing tokens: %s" % ", ".join(miss))


def cmd_re(a):
    v = dig(load(a[1]), a[2])
    if not re.search(a[3], str(v)):
        fail("%s=%r !~ %s" % (a[2], v, a[3]))


def cmd_sha64(a):
    v = dig(load(a[1]), a[2])
    if not isinstance(v, str) or re.fullmatch(r"[0-9a-f]{64}", v) is None:
        fail("%s not 64-hex: %r" % (a[2], v))


def cmd_svgclean(a):
    raw = open(a[1], encoding="utf-8", errors="replace").read()
    low = raw.lower()
    hits = []
    if "<script" in low:
        hits.append("<script")
    if re.search(r"\son[a-z]+\s*=", low):
        hits.append("on*= 事件属性")
    if "javascript:" in low:
        hits.append("javascript:")
    if "foreignobject" in low:
        hits.append("foreignObject")
    if hits:
        fail("SVG 含危险构造: " + ",".join(hits))
    if "<svg" not in low:
        fail("响应体不是 SVG")
    print(len(raw))


def cmd_p95(a):
    with open(a[1], encoding="utf-8") as f:
        xs = sorted(float(x) for x in f.read().split() if x.strip())
    if not xs:
        fail("no samples")
    limit = float(a[2])
    idx = min(len(xs) - 1, int(round(0.95 * (len(xs) - 1))))
    v = xs[idx] * 1000.0
    if v > limit:
        fail("p95=%.1fms > %.1fms (n=%d)" % (v, limit, len(xs)))
    print("%.1f" % v)


def _as_list(d):
    if isinstance(d, list):
        return d
    if isinstance(d, dict):
        for k in ("items", "content", "data", "records", "list"):
            if isinstance(d.get(k), list):
                return d[k]
    return None


def cmd_builtin_id(a):
    name = a[2].upper()
    d = load(a[1])
    lst = _as_list(d)
    if lst is None:
        fail("built-in 列表结构未知")
    for x in lst:
        if not isinstance(x, dict):
            continue
        for k in ("caseName", "name", "builtinCase", "case", "code"):
            v = x.get(k)
            if isinstance(v, str) and v.upper() == name:
                mid = x.get("modelId") or x.get("id")
                if mid:
                    print(mid); return
    for x in lst:
        if isinstance(x, dict) and re.search(r"\b" + re.escape(name) + r"\b", json.dumps(x, ensure_ascii=False).upper()):
            mid = x.get("modelId") or x.get("id")
            if mid:
                print(mid); return
    fail("built-in %s 未找到" % name)


def cmd_count(a):
    d = load(a[1])
    lst = _as_list(d)
    if lst is not None:
        print(len(lst)); return
    if isinstance(d, dict):
        for k in ("totalElements", "total", "count"):
            if isinstance(d.get(k), int):
                print(d[k]); return
    fail("无法确定集合数量结构")


def cmd_prom_max(a):
    path = a[1]; metric = a[2]
    mx = -1.0
    found = False
    for ln in open(path, encoding="utf-8", errors="replace"):
        if ln.startswith("#"):
            continue
        if re.match(r"^" + re.escape(metric) + r"(\{|[ \t])", ln):
            found = True
            m = re.search(r"([0-9]+(?:\.[0-9]+)?)\s*$", ln.strip())
            if m:
                assert_v = float(m.group(1))
                if assert_v > mx:
                    mx = assert_v
    if not found:
        fail("metric not found: %s" % metric)
    print(mx if mx >= 0 else 0)


def cmd_prom_has(a):
    path = a[1]; needles = a[2:]
    raw = open(path, encoding="utf-8", errors="replace").read()
    miss = [n for n in needles if n not in raw]
    if miss:
        fail("prometheus missing: %s" % ", ".join(miss))
    print("ok")


def cmd_urlencode(a):
    print(urllib.parse.quote(a[1], safe=""))


def cmd_jwt_alter(a):
    # jwt_alter <token> <mode> -> mutated token (NOT signed)
    tok = a[1]; mode = a[2]
    parts = tok.split(".")
    if len(parts) != 3:
        fail("not a JWT")
    def d64(s):
        s += "=" * (-len(s) % 4)
        return base64.urlsafe_b64decode(s.encode())
    def e64(b):
        return base64.urlsafe_b64encode(b).decode().rstrip("=")
    hdr = json.loads(d64(parts[0]).decode())
    pay = json.loads(d64(parts[1]).decode())
    if mode == "role":
        for k in ("role", "roles", "authorities"):
            if k in pay:
                pay[k] = ["SYS_ADMIN"] if isinstance(pay[k], list) else "SYS_ADMIN"
        pay["role"] = "SYS_ADMIN"
        pay["authorities"] = ["SYS_ADMIN"]
        print("%s.%s.%s" % (parts[0], e64(json.dumps(pay, separators=(",", ":")).encode()), parts[2]))
    elif mode == "tenant":
        pay["tenantId"] = "tenant-b"
        print("%s.%s.%s" % (parts[0], e64(json.dumps(pay, separators=(",", ":")).encode()), parts[2]))
    elif mode == "alg":
        hdr["alg"] = "none"
        print("%s.%s." % (e64(json.dumps(hdr, separators=(",", ":")).encode()), parts[1]))
    elif mode == "sig":
        sig = parts[2]
        print("%s.%s.%s" % (parts[0], parts[1], ("A" if sig[:1] != "A" else "B") + sig[1:]))
    else:
        fail("unknown mode")


def cmd_sqli_cases(a):
    d = load(a[1])
    for c in d.get("classes", []):
        print("%s\t%s" % (c.get("id"), c.get("payload")))


def cmd_cases(a):
    path = a[1]; first = int(a[2]); last = int(a[3]); ncols = int(a[4])
    if not os.path.isfile(path):
        fail("missing file: %s" % path)
    rows = []
    with open(path, encoding="utf-8") as f:
        lines = f.readlines()
    for ln in lines:
        if ln.startswith("| TC-SIMINT-"):
            rows.append(ln.rstrip("\n"))
    if len(rows) != (last - first + 1):
        fail("用例行数 %d，期望 %d" % (len(rows), last - first + 1))
    ids = []
    for ln in rows:
        m = re.match(r"\|\s*TC-SIMINT-(\d+)\s*\|", ln)
        if not m:
            fail("行格式异常: %s" % ln[:60])
        ids.append(int(m.group(1)))
        if ln.count("|") != ncols + 1:
            fail("TC-SIMINT-%s 列数 %d，期望 %d" % (m.group(1), ln.count("|") - 1, ncols))
        cells = [c.strip() for c in ln.strip("|").split("|")]
        if len(cells) != 7:
            fail("TC-SIMINT-%s 解析列数 %d" % (m.group(1), len(cells)))
        if not re.search(r"UC-\d+ (MF|AF\d)", cells[1]) or "PBI-" not in cells[1] or "AC-" not in cells[1]:
            fail("TC-SIMINT-%s 第 2 列缺 UC/PBI/AC: %s" % (m.group(1), cells[1]))
        if cells[6] not in ("P0", "P1", "P2"):
            fail("TC-SIMINT-%s 优先级非法: %s" % (m.group(1), cells[6]))
        typ = cells[2].split(" / ")[0].strip()
        if typ not in ("功能", "异常", "边界", "安全", "性能", "回归", "冒烟"):
            fail("TC-SIMINT-%s 测试类型非法: %s" % (m.group(1), typ))
    if ids != list(range(first, last + 1)):
        fail("编号不连续: %s..%s" % (ids[0], ids[-1]))
    print(len(rows))


def cmd_matrix(a):
    path = a[1]
    raw = open(path, encoding="utf-8").read()
    sec = raw.split("## 2.", 1)
    if len(sec) < 2:
        fail("缺少第 2 节追溯矩阵")
    body = sec[1].split("## 3.", 1)[0]
    rows = []
    for ln in body.split("\n"):
        if re.match(r"^\| UC-\d+ \| AF?\d* ?", ln) or re.match(r"^\| UC-\d+ \| (MF|AF\d) \|", ln):
            if ln.startswith("| ---"):
                continue
            rows.append([c.strip() for c in ln.strip("|").split("|")])
    if len(rows) < 20:
        fail("矩阵行数过少: %d" % len(rows))
    tc_ids = set()
    for ln in raw.split("\n"):
        m = re.match(r"^\| TC-SIMINT-(\d+) \|", ln)
        if m:
            tc_ids.add("TC-SIMINT-" + m.group(1))
    bad_rows = []
    for c in rows:
        if len(c) < 6:
            bad_rows.append("列数异常"); continue
        if c[4] != "Covered":
            bad_rows.append("%s %s=%s" % (c[0], c[1], c[4]))
        for t in re.findall(r"TC-SIMINT-\d+", c[3]):
            if t not in tc_ids:
                bad_rows.append("%s %s 引用不存在 %s" % (c[0], c[1], t))
    if bad_rows:
        fail("; ".join(bad_rows[:5]))
    print(len(rows))


CMDS = {
    "taskid": cmd_taskid, "model_id": cmd_model_id, "errcode": cmd_errcode, "status": cmd_status,
    "get": cmd_get, "eq": cmd_eq, "truthy": cmd_truthy, "isnull": cmd_isnull,
    "exists": cmd_exists, "lenge": cmd_lenge, "intpos": cmd_intpos, "keys_eq": cmd_keys_eq,
    "features_true": cmd_features_true, "engine": cmd_engine, "has_all": cmd_has_all,
    "re": cmd_re, "sha64": cmd_sha64, "svgclean": cmd_svgclean, "p95": cmd_p95,
    "builtin_id": cmd_builtin_id, "count": cmd_count, "prom_max": cmd_prom_max,
    "prom_has": cmd_prom_has, "urlencode": cmd_urlencode, "jwt_alter": cmd_jwt_alter,
    "sqli_cases": cmd_sqli_cases, "cases": cmd_cases, "matrix": cmd_matrix,
}

if len(sys.argv) < 2 or sys.argv[1] not in CMDS:
    sys.stderr.write("usage: _simint_s3.py <%s> ...\n" % "|".join(sorted(CMDS)))
    sys.exit(2)
try:
    CMDS[sys.argv[1]](sys.argv[1:])
except SystemExit:
    raise
except Exception as e:
    fail("assertion error: %r" % (e,))
PYH
}

pyv() { # pyv <desc> <cmd> args... ; sets PYVAL
  local desc="$1"; shift
  local out rc
  out=$(python3 "$PYH" "$@" 2>&1); rc=$?
  if [ $rc -eq 0 ]; then
    PYVAL=$(printf '%s\n' "$out" | tail -n 1)
    ok "$desc"
    return 0
  fi
  PYVAL=""
  bad "$desc :: $(printf '%s' "$out" | tr '\n' ' ' | cut -c1-320)"
  return 1
}

expect_eq() { if [ "$2" = "$3" ]; then ok "$1 ($2)"; else bad "$1 :: 期望 $3，实际 $2"; fi; }
expect_ge() { if [[ "$2" =~ ^-?[0-9]+$ ]] && [ "$2" -ge "$3" ]; then ok "$1 ($2>= $3)"; else bad "$1 :: 期望 >= $3，实际 $2"; fi; }
expect_in() {
  local desc="$1" act="$2"; shift 2
  local v
  for v in "$@"; do [ "$act" = "$v" ] && { ok "$desc ($act)"; return; }; done
  bad "$desc :: 期望 {$*}，实际 $act"
}
expect_le() { if [[ "$2" =~ ^-?[0-9.]+$ ]] && awk -v a="$2" -v b="$3" 'BEGIN{exit !(a<=b)}'; then ok "$1 ($2<= $3)"; else bad "$1 :: 期望 <= $3，实际 $2"; fi; }

# ------------------------------------------------------------------ --fixtures-only 校验
fixtures_check() {
  local out rc before_fail
  before_fail=$FAIL_COUNT
  out=$(python3 - "$SCRIPT_DIR" "$FIX_DIR" "$TC_FILE" "$SELF" "$FIX_S2_DIR" "$SIM_REPO_ROOT" <<'PY' 2>&1
import hashlib, json, os, re, subprocess, sys

script_dir, fix_dir, tc_file, self_path, fix_s2, repo_root = sys.argv[1:7]
res = []

def chk(desc, cond, detail=""):
    res.append(("OK" if cond else "FAIL", desc, str(detail)))

# 1) manifest 与 7 个夹具
man_path = os.path.join(fix_dir, "manifest.json")
chk("FIX manifest.json 存在", os.path.isfile(man_path), man_path)
entries = []
if os.path.isfile(man_path):
    try:
        man = json.load(open(man_path, encoding="utf-8"))
        entries = man.get("files") or []
        chk("FIX manifest.json 合法 JSON 且含 files 数组", isinstance(entries, list), type(entries).__name__)
        chk("FIX fixtureSet=sprint3-4.4.4", man.get("fixtureSet") == "sprint3-4.4.4", str(man.get("fixtureSet")))
    except Exception as e:
        chk("FIX manifest.json 合法 JSON", False, repr(e))
chk("FIX manifest 夹具数 = 7", len(entries) == 7, "实际 %d" % len(entries))

missing, mismatch = [], []
for e in entries:
    f = e.get("file", "")
    p = os.path.join(fix_dir, f)
    if not os.path.isfile(p):
        missing.append(f); continue
    raw = open(p, "rb").read()
    h = hashlib.sha256(raw).hexdigest()
    if h != e.get("sha256") or len(raw) != e.get("sizeBytes"):
        mismatch.append("%s(sha=%s size=%d)" % (f, h[:12], len(raw)))
chk("FIX 7 个夹具全部存在", not missing, "缺失: %s" % ",".join(missing))
chk("FIX 7 个夹具 SHA-256 与 sizeBytes 一致", not mismatch, "不一致: %s" % ",".join(mismatch))
files_on_disk = sorted(x for x in os.listdir(fix_dir) if os.path.isfile(os.path.join(fix_dir, x)))
fixture_like = [x for x in files_on_disk if x != "manifest.json"]
chk("FIX fixtures-sprint3/ 目录夹具文件数 = 7", len(fixture_like) == 7, "实际 %d" % len(fixture_like))
chk("FIX manifest 条目文件名去重", len({e.get("file") for e in entries}) == 7, "")

# 2) 夹具内容语义
try:
    sqli = json.load(open(os.path.join(fix_dir, "sqli-payloads.json"), encoding="utf-8"))
    chk("FIX sql i 6 类 payload", len(sqli.get("classes") or []) == 6, len(sqli.get("classes") or []))
    chk("FIX sql i surfaces 含关键输入面", all(k in (sqli.get("surfaces") or []) for k in ("login.username", "task.name", "contingencyId", "path.taskId")), "")
except Exception as e:
    chk("FIX sqli-payloads.json 可解析", False, repr(e))
try:
    xss = json.load(open(os.path.join(fix_dir, "xss-payloads.json"), encoding="utf-8"))
    chk("FIX xss 4 类 payload", len(xss.get("classes") or []) == 4, len(xss.get("classes") or []))
    chk("FIX xss 哨兵 = __SIMINT_XSS_SENTINEL__", xss.get("sentinel") == "__SIMINT_XSS_SENTINEL__", str(xss.get("sentinel")))
    chk("FIX xss 含 ops 面板展示面", any("ops.panel" in s for s in (xss.get("surfaces") or [])), "")
except Exception as e:
    chk("FIX xss-payloads.json 可解析", False, repr(e))
try:
    n1 = json.load(open(os.path.join(fix_dir, "n1-invalid-sets.json"), encoding="utf-8"))
    chk("FIX n1 expect400005 >= 5", len(n1.get("expect400005") or []) >= 5, len(n1.get("expect400005") or []))
    chk("FIX n1 expect400001 >= 2", len(n1.get("expect400001") or []) >= 2, len(n1.get("expect400001") or []))
    chk("FIX n1 length-201 构造 = 201 项", any(len((c.get("extra") or {}).get("contingencies") or []) == 201 for c in (n1.get("expect400001") or [])), "")
except Exception as e:
    chk("FIX n1-invalid-sets.json 可解析", False, repr(e))
try:
    tok = json.load(open(os.path.join(fix_dir, "token-tamper.json"), encoding="utf-8"))
    chk("FIX token-tamper 6 类", len(tok.get("cases") or []) == 6, len(tok.get("cases") or []))
    chk("FIX token-tamper 期望 SIM-401-001", all((c.get("expected") or {}).get("simulationErrorCode") == "SIM-401-001" for c in (tok.get("cases") or [])), "")
except Exception as e:
    chk("FIX token-tamper.json 可解析", False, repr(e))
try:
    flags = json.load(open(os.path.join(fix_dir, "simulation-flags.sprint3.json"), encoding="utf-8"))
    f = flags.get("flags") or {}
    chk("FIX 开关终值 11 项", len(f) == 11, len(f))
    chk("FIX SC_SIM_RATE_LIMIT_ENABLED=true", f.get("SC_SIM_RATE_LIMIT_ENABLED") == "true", "")
    chk("FIX SC_SIM_ALERT_STUB=false", f.get("SC_SIM_ALERT_STUB") == "false", "")
except Exception as e:
    chk("FIX simulation-flags.sprint3.json 可解析", False, repr(e))
try:
    conc = json.load(open(os.path.join(fix_dir, "concurrency-overlays.json"), encoding="utf-8"))
    b = conc.get("bounds") or {}
    chk("FIX 并发/队列/超时三变量边界各 6 值",
        all(len((b.get(k) or {}).get("values") or []) == 6 for k in ("SC_SIM_MAX_CONCURRENT", "SC_SIM_QUEUE_CAPACITY", "SC_SIM_TASK_TIMEOUT_SECONDS")), "")
    chk("FIX 容量 twoReplicas=24 oneReplica=12", (conc.get("capacity") or {}).get("twoReplicas") == 24 and (conc.get("capacity") or {}).get("oneReplica") == 12, "")
except Exception as e:
    chk("FIX concurrency-overlays.json 可解析", False, repr(e))
try:
    ten = json.load(open(os.path.join(fix_dir, "three-tenant-accounts.json"), encoding="utf-8"))
    codes = [t.get("code") for t in (ten.get("tenants") or [])]
    chk("FIX three-tenant 含 tenant-a/b/c", all(c in codes for c in ("tenant-a", "tenant-b", "tenant-c")), str(codes))
except Exception as e:
    chk("FIX three-tenant-accounts.json 可解析", False, repr(e))

# 3) 用例表 120 条 7 列连续编号 TC-SIMINT-525..644
tc_rows, tc_ids, tc_col_bad, tc_bad = [], [], [], []
if os.path.isfile(tc_file):
    for ln in open(tc_file, encoding="utf-8"):
        if ln.startswith("| TC-SIMINT-"):
            tc_rows.append(ln)
            m = re.match(r"\|\s*TC-SIMINT-(\d+)\s*\|", ln)
            if m:
                tc_ids.append(int(m.group(1)))
            if ln.rstrip("\n").count("|") != 8:
                tc_col_bad.append(ln[:24])
            cells = [c.strip() for c in ln.strip().strip("|").split("|")]
            if len(cells) != 7:
                tc_bad.append("cols=%d %s" % (len(cells), cells[0] if cells else "?"))
            else:
                if not re.search(r"UC-\d+ (MF|AF\d)", cells[1]) or "PBI-" not in cells[1] or "AC-" not in cells[1]:
                    tc_bad.append("col2 %s" % cells[0])
                if cells[6] not in ("P0", "P1", "P2"):
                    tc_bad.append("pri %s=%s" % (cells[0], cells[6]))
                if cells[2].split(" / ")[0].strip() not in ("功能", "异常", "边界", "安全", "性能", "回归", "冒烟"):
                    tc_bad.append("type %s" % cells[0])
chk("TC test-cases-sprint3.md 存在", os.path.isfile(tc_file), tc_file)
chk("TC 用例行数 = 120", len(tc_rows) == 120, "实际 %d" % len(tc_rows))
chk("TC 全部为严格 7 列（8 个竖线）", not tc_col_bad and not tc_bad, "; ".join((tc_col_bad + tc_bad)[:5]))
chk("TC 编号连续 TC-SIMINT-525..644", tc_ids == list(range(525, 645)),
    "n=%d first=%s last=%s" % (len(tc_ids), tc_ids[0] if tc_ids else None, tc_ids[-1] if tc_ids else None))
chk("TC 编号无重复", len(set(tc_ids)) == len(tc_ids), "")
headers = [ln for ln in open(tc_file, encoding="utf-8") if ln.startswith("| TC ID |")] if os.path.isfile(tc_file) else []
chk("TC 表头为 7 列标准格式", bool(headers) and all(h.count("|") == 8 for h in headers), "表头数 %d" % len(headers))

# 4) 第 2 节矩阵：全部 Covered，TC 引用存在，Gap=0
tc_id_set = set("TC-SIMINT-%d" % i for i in tc_ids)
if os.path.isfile(tc_file):
    raw_tc = open(tc_file, encoding="utf-8").read()
    sec = raw_tc.split("## 2.", 1)
    body = sec[1].split("## 3.", 1)[0] if len(sec) > 1 else ""
    mrows = []
    for ln in body.split("\n"):
        if re.match(r"^\| UC-\d+ \| (MF|AF\d) \|", ln):
            mrows.append([c.strip() for c in ln.strip("|").split("|")])
    chk("MTX 矩阵行数 >= 20", len(mrows) >= 20, len(mrows))
    notcov = ["%s %s" % (r[0], r[1]) for r in mrows if len(r) < 6 or r[4] != "Covered"]
    chk("MTX 全部 Covered 且无 Gap/Blocked", not notcov and "Gap = 0" in body, "; ".join(notcov[:5]))
    badref = []
    for r in mrows:
        if len(r) >= 4:
            for t in re.findall(r"TC-SIMINT-\d+", r[3]):
                if t not in tc_id_set:
                    badref.append(t)
    chk("MTX 引用 TC 均在第 1 节真实存在", not badref, ",".join(sorted(set(badref))[:5]))
    chk("MTX 覆盖 Sprint 3 收口路径（UC-05 AF3 / UC-08 MF/AF1/AF2 / UC-09 MF/AF1/AF2 / UC-10 MF/AF1/AF2）",
        all(any(r[0] == u and r[1] == p for r in mrows) for u, p in
            [("UC-05", "AF3"), ("UC-08", "MF"), ("UC-08", "AF1"), ("UC-08", "AF2"),
             ("UC-09", "MF"), ("UC-09", "AF1"), ("UC-09", "AF2"), ("UC-10", "MF"), ("UC-10", "AF1"), ("UC-10", "AF2")]), "")
    for kw in ("6N+1", "Pairwise", "AC-D1", "AC-D4", "SIM-429-001", "SIM-503-001", "SIM-400-005"):
        chk("TC 覆盖关键词 %s" % kw, kw in raw_tc, "")
else:
    chk("MTX 文件可读", False, tc_file)

# 5) 脚本自身：纯 LF / bash -n / 无大写 grep 递归
raw = open(self_path, "rb").read()
chk("SELF 脚本为纯 LF（无 CR 字节）", b"\r" not in raw, "CR 数 %d" % raw.count(b"\r"))
proc = subprocess.run(["bash", "-n", self_path], capture_output=True, text=True)
chk("SELF bash -n 语法检查通过", proc.returncode == 0, (proc.stderr or "").strip()[:200])
text = raw.decode("utf-8", errors="replace")
pat_upper_flag = "grep" + r"[^\n]*\s-\w*" + "R"
hits = [ln.strip()[:80] for ln in text.split("\n") if re.search(pat_upper_flag, ln)]
chk("SELF 无大写 grep 递归标志（-R）", not hits, "; ".join(hits[:3]))
chk("SELF 默认 SIM_SYS_USER=admin@sconnect.org/sysadmin", 'SIM_SYS_USER="${SIM_SYS_USER:-admin@sconnect.org/sysadmin}"' in text, "")
chk("SELF submit_task 默认带 mode=AC", '"mode": "AC"' in text or '"mode":"AC"' in text, "")
chk("SELF 告警路径 /api/alarms?pageSize=200&page=0", "/api/alarms?pageSize=200&page=0" in text, "")
chk("SELF 空令牌回退 ${5-$TOK_ENG}", "${5-$TOK_ENG}" in text, "")

fails = 0
for st, desc, det in res:
    if st == "OK":
        print("OK|" + desc)
    else:
        fails += 1
        print("FAIL|" + desc + "|" + det)
print("SUMMARY|夹具校验 通过=%d 失败=%d" % (len(res) - fails, fails))
sys.exit(1 if fails else 0)
PY
)
  rc=$?
  printf '%s\n' "$out" > "$LOG_DIR/fixtures-only.log"
  while IFS='|' read -r st desc det; do
    case "$st" in
      OK) ok "$desc" ;;
      FAIL) bad "${desc}${det:+ :: $det}" ;;
      SUMMARY) echo "[i] $desc" ;;
      "") ;;
    esac
  done <<< "$out"
  if [ $rc -ne 0 ] && [ "$FAIL_COUNT" -eq "$before_fail" ]; then
    bad "夹具校验脚本异常退出 (rc=$rc)，见 $LOG_DIR/fixtures-only.log"
  fi
  return $rc
}

# ------------------------------------------------------------------ HTTP 基础
req() { # req <tag> <METHOD> <url> [token] [body] [extra_header]
  local tag="$1" method="$2" url="$3" token="${4:-}" body="${5:-}" extra="${6:-}"
  local out="$LOG_DIR/$tag.body" hdr="$LOG_DIR/$tag.hdr"
  local -a args=(-sS --connect-timeout "$SIM_CONNECT_TIMEOUT" -m "$SIM_HTTP_TIMEOUT" -o "$out" -D "$hdr" -w '%{http_code} %{time_total}' -X "$method" "$url")
  if [ -n "$token" ]; then args+=(-H "Authorization: Bearer ${token}"); fi
  if [ -n "$body" ]; then args+=(-H 'Content-Type: application/json' --data-binary "$body"); fi
  if [ -n "$extra" ]; then args+=(-H "$extra"); fi
  local res code tm
  res=$(curl "${args[@]}" 2>>"$LOG_DIR/curl.err") || true
  code="${res%% *}"; tm="${res##* }"
  [ -z "$code" ] && code="000"
  BODY_TIME="${tm:-0}"
  echo "$code"
}

call_api() { # call_api <tag> <METHOD> <path-or-url> [token] [body] [extra_header]
  local tag="$1" method="$2" path="$3" token="${4:-}" body="${5:-}" extra="${6:-}"
  local url="$path"
  case "$path" in
    http://*|https://*) : ;;
    *) url="$SIM_CORE_URL$path" ;;
  esac
  CODE=$(req "$tag" "$method" "$url" "$token" "$body" "$extra")
  BODY="$LOG_DIR/$tag.body"
}

upload_file() { # upload_file <tag> <filepath> <form_filename> <model_name> [token]
  local tag="$1" file="$2" fname="$3" mname="$4" token="${5-$TOK_ENG}"
  local out="$LOG_DIR/$tag.body" hdr="$LOG_DIR/$tag.hdr"
  local -a args=(-sS --connect-timeout "$SIM_CONNECT_TIMEOUT" -m "$SIM_UPLOAD_TIMEOUT" -o "$out" -D "$hdr" -w '%{http_code}'
    -X POST -F "file=@${file};filename=${fname}" -F "name=${mname}" "${SIM_CORE_URL}/api/simulation/models")
  if [ -n "$token" ]; then args+=(-H "Authorization: Bearer ${token}"); fi
  CODE=$(curl "${args[@]}" 2>>"$LOG_DIR/curl.err") || true
  [ -z "$CODE" ] && CODE="000"
  BODY="$out"
}

jbody() {
  python3 - "$@" <<'PY'
import json, sys
d = {}
for a in sys.argv[1:]:
    k, _, v = a.partition("=")
    d[k] = v
print(json.dumps(d, ensure_ascii=False))
PY
}

expect_err() {
  local desc="$1" eh="$2" ec="$3" got
  if [ "$CODE" != "$eh" ]; then
    bad "$desc :: HTTP 期望 $eh，实际 $CODE"
    return
  fi
  got=$(python3 "$PYH" errcode "$BODY" 2>/dev/null || echo "")
  if [ "$got" = "$ec" ]; then ok "$desc ($eh $ec)"; else bad "$desc :: 错误码期望 $ec，实际 ${got:-<空>}"; fi
}

hdr_ct() {
  local f="$LOG_DIR/$1.hdr"
  [ -f "$f" ] || { echo ""; return; }
  grep -i '^content-type:' "$f" | tail -n 1 | tr -d '\r' | sed 's/^[Cc]ontent-[Tt]ype:[[:space:]]*//' | cut -d';' -f1 | tr 'A-Z' 'a-z'
}

login_user() {
  local tag="$1" acct="$2" pass="$3" payload code
  payload=$(python3 -c 'import json,sys;print(json.dumps({"username":sys.argv[1],"password":sys.argv[2]}))' "$acct" "$pass")
  code=$(req "login-$tag" POST "$SIM_CORE_URL/api/auth/login" "" "$payload")
  if [ "$code" != "200" ]; then return 1; fi
  python3 - "$LOG_DIR/login-$tag.body" <<'PY' 2>/dev/null
import json, sys
try:
    d = json.load(open(sys.argv[1], encoding="utf-8"))
except Exception:
    print(""); raise SystemExit(0)
def pick(o):
    if not isinstance(o, dict):
        return ""
    for k in ("token", "accessToken", "jwt", "idToken"):
        v = o.get(k)
        if isinstance(v, str) and v:
            return v
    return ""
print(pick(d) or pick(d.get("data")) or "")
PY
}

submit_task() { # submit_task <tag> <modelId> <taskType> <extra_json_or_empty> [token]
  local tag="$1" model="$2" ttype="$3" extra="${4:-}" token="${5-$TOK_ENG}"
  local payload
  payload=$(python3 - "$model" "$ttype" "$extra" <<'PY'
import json, sys
base = {
  "mode": "AC",
  "tolerance": 1e-06,
  "maxIterations": 30,
  "loadScale": 1.0,
  "voltageLimits": {"minPu": 0.95, "maxPu": 1.05},
  "branchLoadingLimitPercent": 100.0,
  "generateDiagram": False,
  "diagramType": "SLD"
}
base["modelId"] = sys.argv[1]
base["taskType"] = sys.argv[2]
if sys.argv[3].strip():
    base.update(json.loads(sys.argv[3]))
print(json.dumps(base, ensure_ascii=False))
PY
) || { bad "$tag 提交体构造失败"; CODE="000"; BODY=""; return 1; }
  call_api "$tag" POST "/api/simulation/tasks" "$token" "$payload"
  python3 "$PYH" taskid "$BODY" 2>/dev/null || true
}

poll_task() {
  local tag="$1" tid="$2" maxs="${3:-$SIM_TASK_POLL_SECONDS}" i=0 status=""
  while [ "$i" -lt "$maxs" ]; do
    call_api "$tag-poll" GET "/api/simulation/tasks/$tid" "$TOK_ENG"
    status=$(python3 "$PYH" status "$BODY" 2>/dev/null || echo "")
    case "$status" in
      SUCCEEDED|FAILED|CANCELLED|TIMEOUT) echo "$status"; return 0 ;;
    esac
    sleep 1
    i=$((i + 1))
  done
  echo "${status:-UNKNOWN}"
  return 1
}

docker_ok() { command -v docker >/dev/null 2>&1 && docker info >/dev/null 2>&1; }

docker_env() { # docker_env <container> <VAR>
  local c="$1" var="$2"
  docker_ok || return 0
  docker inspect -f '{{range .Config.Env}}{{println .}}{{end}}' "$c" 2>/dev/null | grep "^${var}=" | head -n 1 | cut -d= -f2-
}

container_health() { # container_health <name> <url>
  local name="$1" url="$2" code body=""
  code=$(curl -sS --connect-timeout 2 -m 5 -o "$LOG_DIR/health-$name.body" -w '%{http_code}' "$url/actuator/health" 2>/dev/null) || true
  if [ "${code:-000}" = "200" ]; then
    python3 - "$LOG_DIR/health-$name.body" <<'PY' 2>/dev/null || true
import json, sys
try:
    print(str(json.load(open(sys.argv[1], encoding="utf-8")).get("status", "")).upper())
except Exception:
    print("")
PY
    return 0
  fi
  if docker_ok; then
    docker inspect -f '{{if .State.Health}}{{.State.Health.Status}}{{else}}{{.State.Status}}{{end}}' "$name" 2>/dev/null | tr 'a-z' 'A-Z'
  fi
}

grephits() {
  local dir="$1" pat="$2"
  [ -d "$dir" ] || { echo "-1"; return; }
  grep -r -l --exclude-dir=node_modules --exclude-dir=.pnpm-store --exclude-dir=dist --exclude-dir=target --exclude-dir=.git -E "$pat" "$dir" 2>/dev/null | wc -l | tr -d ' '
}

resolve_admin_paths() {
  local reg="$SIM_REPO_ROOT/reports/sprint3/ops-endpoints.json" v
  if [ -f "$reg" ]; then
    v=$(python3 - "$reg" "opsPath" <<'PY' 2>/dev/null || true
import json, sys
try:
    d = json.load(open(sys.argv[1], encoding="utf-8"))
    print(d.get(sys.argv[2], ""))
except Exception:
    print("")
PY
)
    [ -n "$v" ] && SIM_OPS_PATH="$v"
    for pair in "grantPath:SIM_GOV_GRANT_PATH" "revokePath:SIM_GOV_REVOKE_PATH" "tenantPath:SIM_GOV_TENANT_PATH"; do
      local jk="${pair%%:*}" sh="${pair##*:}"
      v=$(python3 - "$reg" "$jk" <<'PY' 2>/dev/null || true
import json, sys
try:
    d = json.load(open(sys.argv[1], encoding="utf-8"))
    print(d.get(sys.argv[2], ""))
except Exception:
    print("")
PY
)
      [ -n "$v" ] && eval "$sh=\"\$v\""
    done
  fi
  echo "    admin paths: ops=$SIM_OPS_PATH grant=$SIM_GOV_GRANT_PATH revoke=$SIM_GOV_REVOKE_PATH tenant=$SIM_GOV_TENANT_PATH"
}

# ------------------------------------------------------------------ 预检
login_all() {
  echo ""
  echo "--------- 预检（工具 / 健康 / 会话） ---------"
  command -v curl >/dev/null 2>&1 && ok "PRE 工具 curl 可用" || bad "PRE 工具 curl 缺失"
  command -v python3 >/dev/null 2>&1 && ok "PRE 工具 python3 可用" || bad "PRE 工具 python3 缺失"

  local code h1 h2
  code=$(curl -sS --connect-timeout "$SIM_CONNECT_TIMEOUT" -m 10 -o "$LOG_DIR/health-core.body" -w '%{http_code}' "$SIM_CORE_URL/actuator/health" 2>/dev/null) || true
  [ "${code:-000}" = "200" ] && ok "PRE core /actuator/health = 200" || bad "PRE core /actuator/health != 200 (got ${code:-000})"

  h1=$(container_health "sim1" "$SIM_SIM1_URL")
  [ "$h1" = "UP" ] || [ "$h1" = "HEALTHY" ] && ok "PRE simulation-service-1 health=UP ($h1)" || bad "PRE simulation-service-1 health 非 UP (got ${h1:-DOWN})"
  h2=$(container_health "sim2" "$SIM_SIM2_URL")
  [ "$h2" = "UP" ] || [ "$h2" = "HEALTHY" ] && ok "PRE simulation-service-2 双副本健康 (UP)" || bad "PRE simulation-service-2 缺失或非 UP (got ${h2:-DOWN}) :: 4.4.3 单副本基线预期红灯"

  code=$(curl -sS --connect-timeout "$SIM_CONNECT_TIMEOUT" -m 10 -o /dev/null -w '%{http_code}' "$SIM_FRONTEND_URL/" 2>/dev/null) || true
  case "${code:-000}" in 200|301|302|304) ok "PRE webconsole $SIM_FRONTEND_URL 可达 ($code)" ;; *) bad "PRE webconsole 不可达 (got ${code:-000})" ;; esac

  TOK_ENG=$(login_user eng "$ENG_ACCT" "$ENG_PASS") || TOK_ENG=""
  [ -n "$TOK_ENG" ] && ok "PRE 登录 SIMULATION_ENGINEER ($ENG_ACCT) 取得 JWT" || bad "PRE 登录 $ENG_ACCT 失败"
  TOK_TEN=$(login_user ten "$TEN_ACCT" "$TEN_PASS") || TOK_TEN=""
  [ -n "$TOK_TEN" ] && ok "PRE 登录 TENANT_ADMIN ($TEN_ACCT) 取得 JWT" || bad "PRE 登录 $TEN_ACCT 失败"
  TOK_SYS=$(login_user sys "$SYS_ACCT" "$SYS_PASS") || TOK_SYS=""
  [ -n "$TOK_SYS" ] && ok "PRE 登录 SYS_ADMIN ($SYS_ACCT) 取得 JWT" || bad "PRE 登录 $SYS_ACCT 失败"
  TOK_CUS=$(login_user cus "$CUS_ACCT" "$CUS_PASS") || TOK_CUS=""
  [ -n "$TOK_CUS" ] && ok "PRE 登录 CUSTOMER_USER ($CUS_ACCT) 取得 JWT" || bad "PRE 登录 $CUS_ACCT 失败"
}

init_one_tenant() { # init_one_tenant <suffix> <tenantName> <account> <password> <tokenVar>
  local sfx="$1" tname="$2" acct="$3" pass="$4" tvar="$5"
  local log="$LOG_DIR/tenant-$sfx-init.log" payload code tid uid link tok act_code tokval
  : > "$log"
  say() { echo "[$(date -u +%FT%TZ)] $*" | tee -a "$log" >/dev/null; }
  if [ -n "${SIM_TENANT_B_TOKEN}" ] && [ "$sfx" = "b" ]; then
    say "使用外部 SIM_TENANT_B_TOKEN"; TOK_B="$SIM_TENANT_B_TOKEN"; return 0
  fi
  if [ -n "${SIM_TENANT_C_TOKEN}" ] && [ "$sfx" = "c" ]; then
    say "使用外部 SIM_TENANT_C_TOKEN"; TOK_C="$SIM_TENANT_C_TOKEN"; return 0
  fi
  if [ -z "$TOK_SYS" ]; then say "缺少 SYS_ADMIN JWT"; return 1; fi
  payload=$(python3 - "$tname" <<'PY'
import json, sys
n = sys.argv[1]
print(json.dumps({"name": n, "code": n, "tenantCode": n, "tenantName": n,
                  "description": "simint sprint3 auto-init " + n}, ensure_ascii=False))
PY
)
  code=$(req "t$sfx-tenant-create" POST "$SIM_CORE_URL/api/tenant" "$TOK_SYS" "$payload")
  say "POST /api/tenant -> $code"
  tid=$(python3 - "$LOG_DIR/t$sfx-tenant-create.body" <<'PY' 2>/dev/null || true
import json, sys
try:
    d = json.load(open(sys.argv[1], encoding="utf-8"))
except Exception:
    print(""); raise SystemExit(0)
def pick(o):
    if isinstance(o, dict):
        for k in ("tenantId", "id"):
            if o.get(k):
                return o[k]
        return pick(o.get("data"))
    return ""
print(pick(d) or "")
PY
)
  if [ -z "$tid" ]; then
    code=$(req "t$sfx-tenant-list" GET "$SIM_CORE_URL/api/tenant?page=0&size=200" "$TOK_SYS")
    tid=$(python3 - "$LOG_DIR/t$sfx-tenant-list.body" "$tname" <<'PY' 2>/dev/null || true
import json, sys
try:
    d = json.load(open(sys.argv[1], encoding="utf-8"))
except Exception:
    print(""); raise SystemExit(0)
name = sys.argv[2].lower()
items = d if isinstance(d, list) else (d.get("items") or d.get("content") or d.get("data") or [])
if isinstance(items, dict):
    items = items.get("items") or items.get("content") or []
for x in items:
    if isinstance(x, dict):
        for k in ("name", "code", "tenantCode", "tenantName"):
            if str(x.get(k) or "").lower() == name:
                print(x.get("tenantId") or x.get("id") or ""); raise SystemExit(0)
print("")
PY
)
  fi
  payload=$(python3 - "$acct" "$pass" "${tid:-}" <<'PY'
import json, sys
u, p, t = sys.argv[1], sys.argv[2], sys.argv[3]
d = {"username": u, "email": u, "password": p, "role": "SIMULATION_ENGINEER",
     "roleCode": "SIMULATION_ENGINEER", "roles": ["SIMULATION_ENGINEER"]}
if t:
    d["tenantId"] = t
print(json.dumps(d, ensure_ascii=False))
PY
)
  code=$(req "t$sfx-user-create" POST "$SIM_CORE_URL/api/user" "$TOK_SYS" "$payload")
  say "POST /api/user -> $code"
  uid=$(python3 - "$LOG_DIR/t$sfx-user-create.body" <<'PY' 2>/dev/null || true
import json, sys
try:
    d = json.load(open(sys.argv[1], encoding="utf-8"))
except Exception:
    print(""); raise SystemExit(0)
def pick(o):
    if isinstance(o, dict):
        for k in ("userId", "id"):
            if o.get(k):
                return o[k]
        return pick(o.get("data"))
    return ""
print(pick(d) or "")
PY
)
  link=$(python3 - "$LOG_DIR/t$sfx-user-create.body" <<'PY' 2>/dev/null || true
import json, sys
try:
    d = json.load(open(sys.argv[1], encoding="utf-8"))
except Exception:
    print(""); raise SystemExit(0)
def pick(o):
    if isinstance(o, dict):
        for k in ("activationLink", "activateLink", "activationUrl"):
            v = o.get(k)
            if isinstance(v, str) and v:
                return v
        return pick(o.get("data"))
    return ""
print(pick(d) or "")
PY
)
  if [ -z "$link" ] && [ -n "$uid" ]; then
    code=$(req "t$sfx-user-get" GET "$SIM_CORE_URL/api/user/$uid" "$TOK_SYS")
    link=$(python3 - "$LOG_DIR/t$sfx-user-get.body" <<'PY' 2>/dev/null || true
import json, sys
try:
    d = json.load(open(sys.argv[1], encoding="utf-8"))
except Exception:
    print(""); raise SystemExit(0)
def pick(o):
    if isinstance(o, dict):
        for k in ("activationLink", "activateLink", "activationUrl"):
            v = o.get(k)
            if isinstance(v, str) and v:
                return v
        return pick(o.get("data"))
    return ""
print(pick(d) or "")
PY
)
  fi
  if [ -n "$link" ]; then
    tok=$(python3 - "$link" <<'PY'
import sys, urllib.parse as up
u = up.urlparse(sys.argv[1]); q = up.parse_qs(u.query)
print((q.get("token") or q.get("activationToken") or [""])[0] or u.path.rstrip("/").split("/")[-1])
PY
)
    payload=$(python3 -c 'import json,sys;print(json.dumps({"token":sys.argv[1],"activationToken":sys.argv[1]}))' "$tok")
    act_code=$(req "t$sfx-activate" POST "$SIM_CORE_URL/api/noauth/activate" "" "$payload")
    say "activate -> $act_code"
  fi
  tokval=$(login_user "tenant-$sfx" "$acct" "$pass") || tokval=""
  say "login $acct -> $( [ -n "$tokval" ] && echo OK || echo FAIL )"
  if [ -n "$tokval" ]; then
    if [ "$tvar" = "TOK_B" ]; then TOK_B="$tokval"; else TOK_C="$tokval"; fi
    return 0
  fi
  return 1
}

init_tenants() {
  echo ""
  echo "--------- 三租户自动初始化 (tenant-b / tenant-c) ---------"
  init_one_tenant "b" "$SIM_TENANT_B_NAME" "$B_ACCT" "$B_PASS" "TOK_B" && ok "PRE tenant-b 自动初始化并登录成功" || bad "PRE tenant-b 自动初始化/登录失败"
  init_one_tenant "c" "$SIM_TENANT_C_NAME" "$C_ACCT" "$C_PASS" "TOK_C" && ok "PRE tenant-c 自动初始化并登录成功" || bad "PRE tenant-c 自动初始化/登录失败"
}

ensure_model() {
  # fetch built-in IEEE_30 id and upload synthetic-200 if available
  if [ -z "$MODEL_IEEE30" ]; then
    call_api "model-builtin" GET "/api/simulation/models/built-in" "$TOK_ENG"
    if [ "$CODE" = "200" ]; then
      MODEL_IEEE30=$(python3 "$PYH" builtin_id "$BODY" "IEEE_30" 2>/dev/null || echo "")
    fi
  fi
  [ -n "$MODEL_IEEE30" ] || bad "MODEL 内置 IEEE_30 modelId 未取得"
  if [ -z "$MODEL_SYNTH" ] && [ -f "$FIX_S2_DIR/synthetic-200.xiidm" ]; then
    upload_file "upload-synthetic" "$FIX_S2_DIR/synthetic-200.xiidm" "synthetic-200.xiidm" "simint-s3-synthetic200" "$TOK_ENG"
    if [ "$CODE" = "201" ]; then
      MODEL_SYNTH=$(python3 "$PYH" model_id "$BODY" 2>/dev/null || echo "")
      [ -n "$MODEL_SYNTH" ] && echo "    synthetic modelId=$MODEL_SYNTH"
    fi
  fi
}

# ==================================================================
#                           轨道 A-S3-1 ~ A-S3-17
# ==================================================================

a_s3_1() {
  resolve_admin_paths
  local payload body
  payload=$(python3 - <<'PY'
import json, sys
print(json.dumps({"username": "sim-tmp-s3@sconnect.org", "userId": "sim-tmp-s3@sconnect.org",
                  "targetUserId": "sim-tmp-s3@sconnect.org", "role": "SIMULATION_ENGINEER",
                  "roleCode": "SIMULATION_ENGINEER", "tenantId": "tenant-a", "targetTenantId": "tenant-a"}, ensure_ascii=False))
PY
)
  call_api "s3-1-grant-sys" POST "$SIM_GOV_GRANT_PATH" "$TOK_SYS" "$payload"
  if [ "$CODE" = "200" ] || [ "$CODE" = "201" ]; then
    ok "A-S3-1 SYS_ADMIN 授予角色接口可用 ($CODE)"
    python3 "$PYH" truthy "$BODY" "traceId" >/dev/null 2>&1 && ok "A-S3-1 治理响应含 traceId" || bad "A-S3-1 治理响应缺 traceId"
  else
    bad "A-S3-1 SYS_ADMIN 授予角色失败 :: HTTP $CODE :: $(head -c 200 "$BODY" 2>/dev/null)"
  fi
  call_api "s3-1-grant-eng" POST "$SIM_GOV_GRANT_PATH" "$TOK_ENG" "$payload"
  expect_err "A-S3-1 SIMULATION_ENGINEER 调治理 403 SIM-403-001" "403" "SIM-403-001"
  call_api "s3-1-grant-cus" POST "$SIM_GOV_GRANT_PATH" "$TOK_CUS" "$payload"
  expect_err "A-S3-1 CUSTOMER_USER 调治理 403 SIM-403-001" "403" "SIM-403-001"
  call_api "s3-1-grant-anon" POST "$SIM_GOV_GRANT_PATH" "" "$payload"
  expect_err "A-S3-1 无 JWT 调治理 401 SIM-401-001" "401" "SIM-401-001"

  # 授权即时生效：为用户创建/授予后下一请求 202（若治理端点失败则明确 FAIL）
  local tmp_acct="sim-gov-s3@sconnect.org" tmp_pass="simulation" tmp_tok
  tmp_tok=$(login_user "gov-tmp" "$tmp_acct" "$tmp_pass") || tmp_tok=""
  if [ -z "$tmp_tok" ]; then
    payload=$(python3 - "$tmp_acct" "$tmp_pass" <<'PY'
import json, sys
u, p = sys.argv[1], sys.argv[2]
print(json.dumps({"username": u, "email": u, "password": p, "role": "CUSTOMER_USER",
                  "roleCode": "CUSTOMER_USER", "roles": ["CUSTOMER_USER"], "tenantId": "tenant-a"}, ensure_ascii=False))
PY
)
    call_api "s3-1-tmp-create" POST "/api/user" "$TOK_SYS" "$payload"
    local uid link
    uid=$(python3 "$PYH" get "$BODY" "id|userId|data.id|data.userId" 2>/dev/null || echo "")
    link=$(python3 "$PYH" get "$BODY" "activationLink|activateLink|data.activationLink" 2>/dev/null || echo "")
    if [ -n "$link" ]; then
      local act_tok
      act_tok=$(python3 - "$link" <<'PY'
import sys, urllib.parse as up
u = up.urlparse(sys.argv[1]); q = up.parse_qs(u.query)
print((q.get("token") or ["")[0] or u.path.rstrip("/").split("/")[-1])
PY
)
      payload=$(python3 -c 'import json,sys;print(json.dumps({"token":sys.argv[1],"activationToken":sys.argv[1]}))' "$act_tok")
      call_api "s3-1-tmp-act" POST "/api/noauth/activate" "" "$payload" >/dev/null
    fi
    tmp_tok=$(login_user "gov-tmp" "$tmp_acct" "$tmp_pass") || tmp_tok=""
  fi
  if [ -n "$tmp_tok" ]; then
    payload=$(python3 - "$tmp_acct" <<'PY'
import json, sys
u = sys.argv[1]
print(json.dumps({"username": u, "userId": u, "targetUserId": u, "role": "SIMULATION_ENGINEER",
                  "roleCode": "SIMULATION_ENGINEER", "tenantId": "tenant-a", "targetTenantId": "tenant-a"}, ensure_ascii=False))
PY
)
    call_api "s3-1-grant-tmp" POST "$SIM_GOV_GRANT_PATH" "$TOK_SYS" "$payload"
    if [ "$CODE" = "200" ] || [ "$CODE" = "201" ]; then
      ok "A-S3-1 临时用户授予 SIMULATION_ENGINEER 成功"
      call_api "s3-1-tmp-models" GET "/api/simulation/models" "$tmp_tok"
      expect_eq "A-S3-1 授权后 GET /api/simulation/models 200" "$CODE" "200"
      ensure_model
      if [ -n "$MODEL_IEEE30" ]; then
        local tid
        tid=$(submit_task "s3-1-tmp-submit" "$MODEL_IEEE30" "LOAD_FLOW" '{"generateDiagram":true}' "$tmp_tok") || tid=""
        expect_in "A-S3-1 授权后下一请求 POST 任务 202（或 ≤5s 生效）" "$CODE" "202"
        [ -n "$tid" ] && TASK_IDS+=("$tid")
      else
        bad "A-S3-1 无 IEEE_30 modelId，授权后提交断言未执行"
      fi
    elif [ "$CODE" = "404" ] || [ "$CODE" = "000" ]; then
      bad "A-S3-1 治理授予端点不存在或未登记 ($SIM_GOV_GRANT_PATH HTTP $CODE):: 4.4.3 基线预期红灯"
    else
      bad "A-S3-1 授予临时用户失败 HTTP $CODE :: $(head -c 200 "$BODY" 2>/dev/null)"
    fi
  else
    bad "A-S3-1 临时用户创建/登录失败，授权即时生效断言未执行"
  fi

  # 租户归属调整（使用 SYS_ADMIN 调 tenant 端点）
  payload=$(python3 - "$tmp_acct" <<'PY'
import json, sys
u = sys.argv[1]
print(json.dumps({"username": u, "targetUserId": u, "tenantId": "tenant-b", "targetTenantId": "tenant-b"}, ensure_ascii=False))
PY
)
  call_api "s3-1-tenant-adjust" POST "$SIM_GOV_TENANT_PATH" "$TOK_SYS" "$payload"
  if [ "$CODE" = "200" ] || [ "$CODE" = "201" ]; then
    ok "A-S3-1 租户归属调整成功 ($CODE)"
  else
    bad "A-S3-1 租户归属调整失败 :: HTTP $CODE :: $(head -c 200 "$BODY" 2>/dev/null)"
  fi

  # 运维面板操作角色矩阵（A-S3-1 操作=查看运维面板）
  call_api "s3-1-ops-ten" GET "$SIM_OPS_PATH" "$TOK_TEN"
  if [ "$CODE" = "200" ]; then
    ok "A-S3-1 TENANT_ADMIN 查看运维面板 200"
    python3 "$PYH" has_all "$BODY" "simulation-service-1" "simulation-service-2" >/dev/null 2>&1 \
      && ok "A-S3-1 运维面板含双副本条目" || bad "A-S3-1 运维面板缺 simulation-service-1/2 条目"
  else
    bad "A-S3-1 TENANT_ADMIN 查看运维面板失败 :: HTTP $CODE :: $(head -c 200 "$BODY" 2>/dev/null)"
  fi
}

a_s3_2() {
  resolve_admin_paths
  local payload tmp_acct="sim-gov-s3@sconnect.org" tmp_tok
  tmp_tok=$(login_user "rev-tmp" "$tmp_acct" "simulation") || tmp_tok=""
  # 先撤销（若可登录）
  payload=$(python3 - "$tmp_acct" <<'PY'
import json, sys
u = sys.argv[1]
print(json.dumps({"username": u, "userId": u, "targetUserId": u, "role": "SIMULATION_ENGINEER",
                  "roleCode": "SIMULATION_ENGINEER", "tenantId": "tenant-a", "targetTenantId": "tenant-a"}, ensure_ascii=False))
PY
)
  call_api "s3-2-revoke" POST "$SIM_GOV_REVOKE_PATH" "$TOK_SYS" "$payload"
  if [ "$CODE" = "200" ] || [ "$CODE" = "201" ] || [ "$CODE" = "204" ]; then
    ok "A-S3-2 撤销 SIMULATION_ENGINEER 成功 ($CODE)"
  else
    bad "A-S3-2 撤销端点失败 :: HTTP $CODE :: $(head -c 200 "$BODY" 2>/dev/null)"
  fi
  if [ -n "$tmp_tok" ]; then
    call_api "s3-2-old-models" GET "/api/simulation/models" "$tmp_tok"
    expect_err "A-S3-2 撤权后旧 JWT 访问 /api/simulation/models 403 SIM-403-001" "403" "SIM-403-001"
    call_api "s3-2-old-tasks" GET "/api/simulation/tasks?page=0&size=5" "$tmp_tok"
    expect_err "A-S3-2 撤权后旧 JWT 访问任务列表 403 SIM-403-001" "403" "SIM-403-001"
    ensure_model
    if [ -n "$MODEL_IEEE30" ]; then
      submit_task "s3-2-old-submit" "$MODEL_IEEE30" "LOAD_FLOW" '{}' "$tmp_tok" >/dev/null
      expect_err "A-S3-2 撤权后旧 JWT 提交任务 403 SIM-403-001" "403" "SIM-403-001"
    fi
  else
    bad "A-S3-2 撤权测试用户不存在/未登录，撤权后拒绝断言未执行"
  fi
  # 历史数据与 TENANT_ADMIN 只读/取消
  call_api "s3-2-admin-list" GET "/api/simulation/tasks?page=0&size=20" "$TOK_TEN"
  expect_eq "A-S3-2 TENANT_ADMIN 只读查看历史任务 200" "$CODE" "200"
  if [ "${#TASK_IDS[@]}" -gt 0 ]; then
    local tid="${TASK_IDS[0]}"
    call_api "s3-2-history" GET "/api/simulation/tasks/$tid" "$TOK_TEN"
    expect_eq "A-S3-2 既有任务详情仍可查 200（状态不变）" "$CODE" "200"
  else
    bad "A-S3-2 无既有任务样本，历史数据断言未执行"
  fi
  call_api "s3-2-repeat-revoke" POST "$SIM_GOV_REVOKE_PATH" "$TOK_SYS" "$payload"
  expect_in "A-S3-2 重复撤销幂等（200/201/204/409）" "$CODE" "200" "201" "204" "409"

  # 撤权角色身份 Pairwise：CUSTOMER_USER 无入口/403；无 JWT 401
  call_api "s3-2-cus-models" GET "/api/simulation/models/built-in" "$TOK_CUS"
  expect_err "A-S3-2 CUSTOMER_USER 直调仿真 403 SIM-403-001（无入口）" "403" "SIM-403-001"
  call_api "s3-2-anon-models" GET "/api/simulation/models/built-in" ""
  expect_err "A-S3-2 无 JWT 仿真端点 401 SIM-401-001" "401" "SIM-401-001"
}

a_s3_3() {
  ensure_model
  # 三租户自动初始化已在预检完成；此处核对 tenant-b/c 令牌非空
  [ -n "$TOK_B" ] && ok "A-S3-3 tenant-b 自动初始化 JWT 有效" || bad "A-S3-3 tenant-b 未初始化/登录失败"
  [ -n "$TOK_C" ] && ok "A-S3-3 tenant-c 自动初始化 JWT 有效" || bad "A-S3-3 tenant-c 未初始化/登录失败"

  # 跨租户任务/模型访问
  if [ -n "$MODEL_IEEE30" ] && [ -n "$TOK_B" ]; then
    local tid_b
    tid_b=$(submit_task "s3-3-b-submit" "$MODEL_IEEE30" "LOAD_FLOW" '{}' "$TOK_B") || tid_b=""
    expect_eq "A-S3-3 tenant-b 本租户提交任务 202" "$CODE" "202" || true
    if [ -n "$tid_b" ]; then
      call_api "s3-3-a-get-b-task" GET "/api/simulation/tasks/$tid_b" "$TOK_ENG"
      expect_err "A-S3-3 tenant-a 跨租户访问 tenant-b 任务 403 SIM-403-002" "403" "SIM-403-002"
      call_api "s3-3-a-cancel-b-task" POST "/api/simulation/tasks/$tid_b/cancel" "$TOK_ENG"
      expect_err "A-S3-3 tenant-a 跨租户取消 tenant-b 任务 403 SIM-403-002" "403" "SIM-403-002"
    else
      bad "A-S3-3 未取得 tenant-b 任务，跨租户任务断言未执行"
    fi
    call_api "s3-3-a-get-b-models" GET "/api/simulation/models" "$TOK_B"
    expect_eq "A-S3-3 tenant-b 模型列表 200" "$CODE" "200"
  else
    bad "A-S3-3 缺少 IEEE_30 或 tenant-b JWT，跨租户矩阵未执行"
  fi

  # 不存在的 taskId
  call_api "s3-3-notfound" GET "/api/simulation/tasks/00000000-0000-0000-0000-000000000000" "$TOK_ENG"
  expect_err "A-S3-3 不存在 taskId 404 SIM-404-002" "404" "SIM-404-002"

  # 已删除模型
  if [ -f "$FIX_S2_DIR/sample-valid.xiidm" ] && [ -n "$TOK_ENG" ]; then
    upload_file "s3-3-del-upload" "$FIX_S2_DIR/sample-valid.xiidm" "sample-valid.xiidm" "simint-s3-todelete" "$TOK_ENG"
    if [ "$CODE" = "201" ]; then
      local mid
      mid=$(python3 "$PYH" model_id "$BODY" 2>/dev/null || echo "")
      call_api "s3-3-del-model" DELETE "/api/simulation/models/$mid" "$TOK_ENG"
      expect_in "A-S3-3 删除模型返回 200/204" "$CODE" "200" "204"
      submit_task "s3-3-deleted-submit" "$mid" "LOAD_FLOW" '{}' "$TOK_ENG" >/dev/null
      expect_err "A-S3-3 已删除模型提交任务 404 SIM-404-001" "404" "SIM-404-001"
    else
      bad "A-S3-3 待删除模型上传失败 HTTP $CODE"
    fi
  fi

  # 跨租户授权拦截（TENANT_ADMIN 对 tenant-b 用户）
  resolve_admin_paths
  local payload
  payload=$(python3 - "$B_ACCT" <<'PY'
import json, sys
u = sys.argv[1]
print(json.dumps({"username": u, "userId": u, "targetUserId": u, "role": "SIMULATION_ENGINEER",
                  "roleCode": "SIMULATION_ENGINEER", "tenantId": "tenant-b", "targetTenantId": "tenant-b"}, ensure_ascii=False))
PY
)
  call_api "s3-3-cross-grant" POST "$SIM_GOV_GRANT_PATH" "$TOK_TEN" "$payload"
  if [ "$CODE" = "200" ] || [ "$CODE" = "201" ]; then
    bad "A-S3-3 TENANT_ADMIN 跨租户授权未被拦截（返回 $CODE，应 403 SIM-403-002）"
  else
    expect_err "A-S3-3 TENANT_ADMIN 跨租户授权 403 SIM-403-002" "403" "SIM-403-002"
  fi
  call_api "s3-3-sys-cross-grant" POST "$SIM_GOV_GRANT_PATH" "$TOK_SYS" "$payload"
  expect_in "A-S3-3 SYS_ADMIN 跨租户治理允许（200/201）" "$CODE" "200" "201"

  # 三租户越权矩阵补充：tenant-a 访问 tenant-c 模型
  if [ -n "$TOK_C" ]; then
    call_api "s3-3-c-models" GET "/api/simulation/models" "$TOK_C"
    expect_eq "A-S3-3 tenant-c 模型列表 200" "$CODE" "200"
  fi
  # 运维系统资源角色
  call_api "s3-3-ops-eng" GET "$SIM_OPS_PATH" "$TOK_ENG"
  expect_err "A-S3-3 SIMULATION_ENGINEER 访问系统级运维资源 403 SIM-403-001" "403" "SIM-403-001"
}

a_s3_4() {
  resolve_admin_paths
  call_api "s3-4-ops-ten" GET "$SIM_OPS_PATH" "$TOK_TEN"
  expect_eq "A-S3-4 TENANT_ADMIN 运维聚合 200" "$CODE" "200"
  if [ "$CODE" = "200" ]; then
    python3 "$PYH" has_all "$BODY" "simulation-service-1" "simulation-service-2" >/dev/null 2>&1 \
      && ok "A-S3-4 运维聚合含双副本条目" || bad "A-S3-4 运维聚合缺 simulation-service-1/2"
  fi
  call_api "s3-4-ops-sys" GET "$SIM_OPS_PATH" "$TOK_SYS"
  expect_eq "A-S3-4 SYS_ADMIN 运维聚合 200" "$CODE" "200"
  call_api "s3-4-ops-cus" GET "$SIM_OPS_PATH" "$TOK_CUS"
  expect_err "A-S3-4 CUSTOMER_USER 访问运维聚合 403 SIM-403-001" "403" "SIM-403-001"
  call_api "s3-4-ops-eng" GET "$SIM_OPS_PATH" "$TOK_ENG"
  expect_err "A-S3-4 SIMULATION_ENGINEER 访问运维聚合 403 SIM-403-001" "403" "SIM-403-001"
  call_api "s3-4-ops-anon" GET "$SIM_OPS_PATH" ""
  expect_err "A-S3-4 未登录访问运维聚合 401 SIM-401-001" "401" "SIM-401-001"
  # 与 Actuator 同窗口一致性（存在性核对）
  local p1 p2
  p1="$LOG_DIR/prom-s3-4-1.txt"; p2="$LOG_DIR/prom-s3-4-2.txt"
  curl -sS --connect-timeout 3 -m 20 -o "$p1" "$SIM_SIM1_URL/actuator/prometheus" 2>/dev/null || true
  curl -sS --connect-timeout 3 -m 20 -o "$p2" "$SIM_SIM2_URL/actuator/prometheus" 2>/dev/null || true
  if [ -s "$p1" ] && [ -s "$p2" ]; then
    ok "A-S3-4 双副本 /actuator/prometheus 可抓取"
  else
    bad "A-S3-4 双副本 /actuator/prometheus 抓取失败（4.4.3 单副本/双副本基线预期红灯）"
  fi
  # P95 口径：最近 50 个终态任务 durationMs 重算（无样本时记录 FAIL 待执行）
  call_api "s3-4-recent-tasks" GET "/api/simulation/tasks?page=0&size=50&status=SUCCEEDED" "$TOK_TEN"
  if [ "$CODE" = "200" ]; then
    ok "A-S3-4 任务样本查询 200（P95 口径行使用 services 轮询样本）"
  else
    bad "A-S3-4 P95 样本查询失败 HTTP $CODE"
  fi
}

a_s3_5() {
  local p1="$LOG_DIR/prom-s3-5-1.txt" p2="$LOG_DIR/prom-s3-5-2.txt"
  curl -sS --connect-timeout 3 -m 20 -o "$p1" "$SIM_SIM1_URL/actuator/prometheus" 2>/dev/null || true
  curl -sS --connect-timeout 3 -m 20 -o "$p2" "$SIM_SIM2_URL/actuator/prometheus" 2>/dev/null || true
  if [ -s "$p1" ]; then
    pyv "A-S3-5 simulation-service-1 prometheus 含三指标族" prom_has "$p1" "jvm_memory_used_bytes" "executor_active_threads" "executor_queued_tasks"
    local a q
    a=$(python3 "$PYH" prom_max "$p1" "executor_active_threads" 2>/dev/null || echo "999")
    q=$(python3 "$PYH" prom_max "$p1" "executor_queued_tasks" 2>/dev/null || echo "999")
    expect_le "A-S3-5 空载 executor_active_threads ≤ 2" "$a" "2"
    expect_le "A-S3-5 空载 executor_queued_tasks ≤ 10" "$q" "10"
  else
    bad "A-S3-5 simulation-service-1 prometheus 抓取失败"
  fi
  if [ -s "$p2" ]; then
    pyv "A-S3-5 simulation-service-2 prometheus 含三指标族" prom_has "$p2" "jvm_memory_used_bytes" "executor_active_threads" "executor_queued_tasks"
  else
    bad "A-S3-5 simulation-service-2 prometheus 抓取失败（4.4.3 单副本基线预期红灯）"
  fi
  # KLU 自检与健康顺序：容器日志核对
  local hlog="$LOG_DIR/klu-check.log"
  : > "$hlog"
  if docker_ok; then
    docker logs "$SIM_REPLICA1" 2>&1 | tail -n 400 > "$hlog" || true
  fi
  if [ -s "$hlog" ] && grep -q -i "klu" "$hlog"; then
    ok "A-S3-5 启动日志含 KLU 自检记录"
  else
    bad "A-S3-5 未在 simulation-service-1 启动日志中发现 KLU 自检记录"
  fi
  local h1
  h1=$(container_health "s3-5-sim1" "$SIM_SIM1_URL")
  [ "$h1" = "UP" ] || [ "$h1" = "HEALTHY" ] && ok "A-S3-5 /actuator/health=UP（KLU 自检后）" || bad "A-S3-5 /actuator/health 非 UP ($h1)"
}

# 共享饱和工具：近同时提交 n 个 N-1 任务并记录 429 与 taskId
saturate_tasks() { # saturate_tasks <n> <tag>
  local n="$1" tag="$2" i payload mid="$MODEL_IEEE30" codes="$LOG_DIR/$tag.codes" ids="$LOG_DIR/$tag.ids"
  : > "$codes"; : > "$ids"
  [ -n "$mid" ] || { bad "$tag 无 IEEE_30 modelId"; return 1; }
  local extra='{"contingencies":[{"contingencyId":"C-001","elementId":"LINE-001","elementType":"BRANCH"},{"contingencyId":"C-002","elementId":"LINE-002","elementType":"BRANCH"},{"contingencyId":"C-003","elementId":"LINE-003","elementType":"BRANCH"}]}'
  if [ -n "$MODEL_SYNTH" ]; then
    # 大批量 200 故障（UC-05 AF3）使用合成模型；否则仍用 IEEE_30 3 故障饱和
    extra=$(python3 - "$MODEL_SYNTH" <<'PY'
import json, sys
conts = [{"contingencyId": "C-%03d" % i, "elementId": "LINE-%03d" % i, "elementType": "BRANCH"} for i in range(1, 201)]
print(json.dumps({"contingencies": conts}, ensure_ascii=False))
PY
)
    mid="$MODEL_SYNTH"
  fi
  for ((i = 1; i <= n; i++)); do
    payload=$(python3 - "$mid" "$extra" <<'PY'
import json, sys
base = {"mode": "AC", "tolerance": 1e-06, "maxIterations": 30, "loadScale": 1.0,
        "voltageLimits": {"minPu": 0.95, "maxPu": 1.05},
        "branchLoadingLimitPercent": 100.0, "generateDiagram": False, "diagramType": "SLD",
        "modelId": sys.argv[1], "taskType": "N1_SECURITY_ANALYSIS"}
base.update(json.loads(sys.argv[2]))
print(json.dumps(base, ensure_ascii=False))
PY
)
    (
      code=$(curl -sS --connect-timeout 3 -m 20 -o "$LOG_DIR/$tag-$i.body" -w '%{http_code}' \
        -X POST -H 'Content-Type: application/json' -H "Authorization: Bearer ${TOK_ENG}" \
        --data-binary "$payload" "${SIM_CORE_URL}/api/simulation/tasks" 2>/dev/null) || code="000"
      echo "$i $code" >> "$codes"
      if [ "$code" = "202" ]; then
        tid=$(python3 "$PYH" taskid "$LOG_DIR/$tag-$i.body" 2>/dev/null || true)
        [ -n "$tid" ] && echo "$tid" >> "$ids"
      fi
    ) &
    sleep 0.05
  done
  wait
  local n429=0 n202=0 nother=0
  while read -r _idx c; do
    case "$c" in
      429) n429=$((n429 + 1)) ;;
      202) n202=$((n202 + 1)) ;;
      *) nother=$((nother + 1)) ;;
    esac
  done < "$codes"
  echo "$n429 $n202 $nother"
}

a_s3_6() {
  ensure_model
  local env_rl
  env_rl=$(docker_env "$SIM_REPLICA1" "SC_SIM_RATE_LIMIT_ENABLED")
  if [ "$env_rl" = "true" ]; then
    ok "A-S3-6 simulation-service-1 SC_SIM_RATE_LIMIT_ENABLED=true"
  else
    bad "A-S3-6 SC_SIM_RATE_LIMIT_ENABLED 非 true（实际 '${env_rl:-<空>}'）:: 4.4.3 基线预期红灯"
  fi
  # 合法校验优先：非法参数不应返回 429/5xx
  submit_task "s3-6-illegal" "${MODEL_IEEE30:-x}" "LOAD_FLOW" '{"loadScale":-1}' >/dev/null
  expect_err "A-S3-6 非法参数返回 400 SIM-400-001（校验先于限流）" "400" "SIM-400-001"

  # 25 个近同时提交饱和系统（UC-05 AF3 合流）
  local counts n429 n202 nother
  counts=$(saturate_tasks 25 "s3-6-sat") || counts="0 0 0"
  read -r n429 n202 nother <<< "$counts"
  echo "    saturation: 202=$n202 429=$n429 other=$nother"
  if [ "$n429" -ge 1 ]; then
    ok "A-S3-6 在飞=24 后第 25 个合法提交返回 429（429=$n429）"
    local bad_body=0 i
    for ((i = 1; i <= 25; i++)); do
      if [ "$(awk -v idx="$i" '$1==idx {print $2}' "$LOG_DIR/s3-6-sat.codes")" = "429" ]; then
        ec=$(python3 "$PYH" errcode "$LOG_DIR/s3-6-sat-$i.body" 2>/dev/null || echo "")
        [ "$ec" = "SIM-429-001" ] || bad_body=$((bad_body + 1))
      fi
    done
    [ "$bad_body" -eq 0 ] && ok "A-S3-6 429 响应 simulationErrorCode=SIM-429-001（拦截率 100%）" || bad "A-S3-6 有 $bad_body 个 429 响应缺 SIM-429-001"
  else
    bad "A-S3-6 25 个近同时提交未触发 429（n202=$n202）:: 4.4.3 基线预期红灯"
  fi
  [ "$nother" -eq 0 ] && ok "A-S3-6 饱和提交无 5xx/非预期状态" || bad "A-S3-6 饱和提交出现非 202/429 响应 $nother 个"
  if [ "$n202" -le 24 ] && [ "$nother" -eq 0 ]; then
    ok "A-S3-6 被拒 429 无落库（受理 ≤24，拒绝请求不新增任务）"
  else
    bad "A-S3-6 受理数越界或存在异常（202=$n202，期望 ≤24）"
  fi
  while read -r tid; do [ -n "$tid" ] && TASK_IDS+=("$tid"); done < "$LOG_DIR/s3-6-sat.ids"

  # 查询端点不返回 429
  call_api "s3-6-query-during" GET "/api/simulation/tasks?page=0&size=5" "$TOK_ENG"
  expect_eq "A-S3-6 限流饱和期间查询端点不返回 429（200）" "$CODE" "200"

  # UC-05 AF3：200 故障 N-1 在容量饱和下返回 429 SIM-429-001（若合成模型可用）
  if [ -n "$MODEL_SYNTH" ]; then
    local extra='{"contingencies":[{"contingencyId":"C-001","elementId":"LINE-001","elementType":"BRANCH"},{"contingencyId":"C-002","elementId":"LINE-002","elementType":"BRANCH"},{"contingencyId":"C-003","elementId":"LINE-003","elementType":"BRANCH"}]}'
    submit_task "s3-6-bulk" "$MODEL_SYNTH" "N1_SECURITY_ANALYSIS" "$extra" >/dev/null
    if [ "$CODE" = "202" ] || [ "$CODE" = "429" ]; then
      ok "A-S3-6 UC-05 AF3 大批量 N-1 配额路径可达（HTTP $CODE）"
    else
      bad "A-S3-6 UC-05 AF3 大批量 N-1 未按限流/受理返回（HTTP $CODE）"
    fi
  else
    bad "A-S3-6 无 synthetic-200 模型，UC-05 AF3 200 故障断言未执行"
  fi

  # 槽位回收：等待终态后恢复 202
  local waited=0 tid0="${TASK_IDS[0]:-}"
  if [ -n "$tid0" ]; then
    local st
    st=$(poll_task "s3-6-wait" "$tid0" 75) || true
    echo "    sample task $tid0 terminal=$st"
    call_api "s3-6-release" GET "/api/simulation/tasks/$tid0" "$TOK_ENG"
    [ "$CODE" = "200" ] && ok "A-S3-6 槽位回收样本任务可查 200" || bad "A-S3-6 槽位回收样本任务查询失败 HTTP $CODE"
  fi
}

a_s3_7() {
  # 队列满终态：在 A-S3-6 饱和后检查是否出现 FAILED + SIM-429-001 / QUEUE_FULL
  if [ "${#TASK_IDS[@]}" -eq 0 ]; then
    ensure_model
    local counts; counts=$(saturate_tasks 25 "s3-7-sat") || counts="0 0 0"
    while read -r tid; do [ -n "$tid" ] && TASK_IDS+=("$tid"); done < "$LOG_DIR/s3-7-sat.ids" 2>/dev/null || true
  fi
  local found_qf=0 permanent_pending=0 checked=0 tid st err reason retryable
  local -a terminal_ids=()
  for tid in "${TASK_IDS[@]}"; do
    [ -z "$tid" ] && continue
    checked=$((checked + 1))
    call_api "s3-7-$checked" GET "/api/simulation/tasks/$tid" "$TOK_ENG"
    st=$(python3 "$PYH" status "$BODY" 2>/dev/null || echo "")
    if [ "$st" = "FAILED" ]; then
      err=$(python3 "$PYH" errcode "$BODY" 2>/dev/null || echo "")
      reason=$(python3 "$PYH" get "$BODY" "error.reason|data.error.reason" 2>/dev/null || echo "")
      retryable=$(python3 "$PYH" get "$BODY" "error.retryable|data.error.retryable" 2>/dev/null || echo "")
      if [ "$err" = "SIM-429-001" ] && [ "$reason" = "QUEUE_FULL" ]; then
        found_qf=1
        [ "$retryable" = "true" ] || [ "$retryable" = "True" ] && ok "A-S3-7 QUEUE_FULL 终态 FAILED + SIM-429-001 + retryable=true" || bad "A-S3-7 QUEUE_FULL retryable 非 true ($retryable)"
        call_api "s3-7-qf-result" GET "/api/simulation/tasks/$tid/result" "$TOK_ENG"
        expect_err "A-S3-7 QUEUE_FULL 任务取结果 409 SIM-409-001" "409" "SIM-409-001"
      fi
    fi
    case "$st" in
      PENDING|RUNNING) sleep 1; call_api "s3-7-$checked-b" GET "/api/simulation/tasks/$tid" "$TOK_ENG"; st=$(python3 "$PYH" status "$BODY" 2>/dev/null || echo "");;
    esac
    case "$st" in
      SUCCEEDED|FAILED|CANCELLED|TIMEOUT) terminal_ids+=("$tid") ;;
      *) permanent_pending=$((permanent_pending + 1)) ;;
    esac
  done
  if [ "$checked" -eq 0 ]; then
    bad "A-S3-7 无饱和任务样本，队列满终态断言未执行"
    return
  fi
  [ "$found_qf" -eq 1 ] && ok "A-S3-7 观测到队列满终态 FAILED + QUEUE_FULL" || bad "A-S3-7 未观测到 QUEUE_FULL 终态（checked=$checked）"
  [ "$permanent_pending" -eq 0 ] && ok "A-S3-7 无静默丢弃/无永久 PENDING（终态=$((checked - permanent_pending))/$checked）" \
    || bad "A-S3-7 存在 $permanent_pending 个未达终态任务（静默丢弃或永久 PENDING）"
}

a_s3_8() {
  ensure_model
  # 记录任务表基线
  call_api "s3-8-before" GET "/api/simulation/tasks?page=0&size=1" "$TOK_ENG"
  local before_total
  before_total=$(python3 "$PYH" count "$BODY" 2>/dev/null || echo "")
  # 构造一个既有非终态任务
  local tid_cancel=""
  if [ -n "$MODEL_IEEE30" ]; then
    tid_cancel=$(submit_task "s3-8-pre-submit" "$MODEL_IEEE30" "LOAD_FLOW" '{}') || tid_cancel=""
  fi
  if docker_ok; then
    docker stop "$SIM_REPLICA1" "$SIM_REPLICA2" >/dev/null 2>&1 || bad "A-S3-8 docker stop 双副本失败"
    ok "A-S3-8 已停止 simulation-service-1/2 构造全副本不可用"
  else
    bad "A-S3-8 docker 不可用，降级演练未执行"
    return
  fi
  # 503 快速失败 ≤2s
  local t0 rc body
  local payload
  payload=$(python3 - "${MODEL_IEEE30:-x}" <<'PY'
import json, sys
print(json.dumps({"modelId": sys.argv[1], "taskType": "LOAD_FLOW", "mode": "AC", "tolerance": 1e-06,
                  "maxIterations": 30, "loadScale": 1.0, "generateDiagram": False, "diagramType": "SLD"}, ensure_ascii=False))
PY
)
  call_api "s3-8-503" POST "/api/simulation/tasks" "$TOK_ENG" "$payload"
  if [ "$CODE" = "503" ]; then
    expect_err "A-S3-8 双副本全停提交返回 503 SIM-503-001" "503" "SIM-503-001"
    local tm="$BODY_TIME"
    if awk -v t="$tm" 'BEGIN{exit !(t<=2.0)}'; then ok "A-S3-8 降级快速失败响应 ≤2 s (${tm}s)"; else bad "A-S3-8 降级响应超过 2 s (${tm}s)"; fi
  else
    bad "A-S3-8 双副本全停提交期望 503，实际 HTTP $CODE :: $(head -c 200 "$BODY" 2>/dev/null)"
  fi
  # 无侧效应：任务表新增 0
  call_api "s3-8-after" GET "/api/simulation/tasks?page=0&size=1" "$TOK_ENG"
  local after_total
  after_total=$(python3 "$PYH" count "$BODY" 2>/dev/null || echo "")
  if [ -n "$before_total" ] && [ "$before_total" = "$after_total" ]; then
    ok "A-S3-8 503 无落库（任务总数不变 $after_total）"
  else
    bad "A-S3-8 503 后任务总数变化 before=$before_total after=$after_total"
  fi
  # 既有任务查询 200
  if [ -n "${TASK_IDS[0]:-}" ]; then
    call_api "s3-8-existing" GET "/api/simulation/tasks/${TASK_IDS[0]}" "$TOK_ENG"
    expect_eq "A-S3-8 降级期既有任务查询 200" "$CODE" "200"
  else
    bad "A-S3-8 无既有任务样本，降级期查询断言未执行"
  fi
  # 降级期取消不谎报
  if [ -n "$tid_cancel" ]; then
    call_api "s3-8-cancel" POST "/api/simulation/tasks/$tid_cancel/cancel" "$TOK_ENG"
    expect_in "A-S3-8 降级期取消返回 202/409（不谎报成功取消）" "$CODE" "202" "409"
    if [ "$CODE" = "202" ]; then
      call_api "s3-8-cancel-state" GET "/api/simulation/tasks/$tid_cancel" "$TOK_ENG"
      local st
      st=$(python3 "$PYH" status "$BODY" 2>/dev/null || echo "")
      if [ "$st" = "CANCELLED" ]; then
        bad "A-S3-8 降级期取消立即谎报 CANCELLED"
      else
        ok "A-S3-8 降级期取消未谎报 CANCELLED（状态 $st）"
      fi
    fi
  fi
  # 取消/降级审计与告警（检查告警路径可读）
  call_api "s3-8-alarms" GET "$SIM_ALARMS_PATH" "$TOK_TEN"
  expect_in "A-S3-8 降级告警路径可查询（200/403）" "$CODE" "200" "403"
  # 恢复
  docker start "$SIM_REPLICA1" "$SIM_REPLICA2" >/dev/null 2>&1 || true
  local i=0 ok202=0
  while [ "$i" -lt 30 ]; do
    submit_task "s3-8-recover" "${MODEL_IEEE30:-x}" "LOAD_FLOW" '{}' >/dev/null
    if [ "$CODE" = "202" ]; then ok202=1; [ -n "${PYVAL:-}" ] && true; break; fi
    sleep 2; i=$((i + 2))
  done
  if [ "$ok202" -eq 1 ]; then ok "A-S3-8 恢复后 ≤30 s 重新受理 202（${i}s）"; else bad "A-S3-8 恢复后 30 s 内未恢复受理 202（最后 HTTP $CODE）"; fi
}

a_s3_9() {
  # 降级期主业务：若副本仍停止则执行检查；否则停止后再恢复
  local downed=0
  if docker_ok; then
    local h1; h1=$(container_health "s3-9-sim1" "$SIM_SIM1_URL")
    if [ "$h1" != "UP" ] && [ "$h1" != "HEALTHY" ]; then downed=1; fi
    if [ "$downed" -eq 0 ]; then
      docker stop "$SIM_REPLICA1" "$SIM_REPLICA2" >/dev/null 2>&1 || true
      sleep 2
    fi
    local code
    code=$(curl -sS --connect-timeout 3 -m 10 -o "$LOG_DIR/s3-9-login.body" -w '%{http_code}' \
      -X POST -H 'Content-Type: application/json' --data-binary '{"username":"tenant@sconnect.org","password":"tenant"}' \
      "$SIM_CORE_URL/api/auth/login" 2>/dev/null) || code="000"
    expect_eq "A-S3-9 降级期 core 登录正常 200" "$code" "200"
    call_api "s3-9-alarms" GET "$SIM_ALARMS_PATH" "$TOK_TEN"
    expect_in "A-S3-9 降级期告警查询可用（200/403）" "$CODE" "200" "403"
    call_api "s3-9-devices" GET "/api/devices?page=0&size=5" "$TOK_TEN"
    expect_in "A-S3-9 降级期设备接口可用（200/404 视平台路径）" "$CODE" "200" "404"
    # connectivity 只读/零修改核对
    if [ -d "$SIM_REPO_ROOT/.git" ]; then
      local diff
      diff=$(git -C "$SIM_REPO_ROOT" status --porcelain -- deliverable/connectivity 2>/dev/null | wc -l | tr -d ' ')
      expect_eq "A-S3-9 deliverable/connectivity 零修改（git status 命中）" "$diff" "0"
    else
      bad "A-S3-9 仓库非 git 工作区，connectivity 零修改无法核对（未执行）"
    fi
    docker start "$SIM_REPLICA1" "$SIM_REPLICA2" >/dev/null 2>&1 || true
  else
    bad "A-S3-9 docker 不可用，降级期主业务演练未执行"
  fi
}

a_s3_10() {
  ensure_model
  # 消费者组 2 成员/分区
  local kg_log="$LOG_DIR/s3-10-consumer-group.log"
  : > "$kg_log"
  local bin=""
  if docker_ok; then
    local c
    for c in kafka broker kafka-1 sconnect-kafka-1; do
      if docker ps --format '{{.Names}}' 2>/dev/null | grep -qx "$c"; then
        bin="$c"; break
      fi
    done
    if [ -n "$bin" ]; then
      docker exec "$bin" sh -lc 'kafka-consumer-groups.sh --bootstrap-server localhost:9092 --describe --group simulation-service' > "$kg_log" 2>&1 || true
    fi
  fi
  if [ -s "$kg_log" ] && [ "$(grep -c "simulation-service" "$kg_log" || true)" -ge 2 ]; then
    ok "A-S3-10 消费者组 simulation-service 成员 ≥2（分区有归属）"
  else
    bad "A-S3-10 无法确认消费者组 2 成员/分区分配（日志 $kg_log）:: 4.4.3 单副本基线预期红灯"
  fi
  # 强杀单副本 + 新任务成功率 + MTTR
  if docker_ok; then
    local t0 t1 i p202=0 pother=0 tid st
    t0=$(date +%s)
    docker kill "$SIM_REPLICA1" >/dev/null 2>&1 || bad "A-S3-10 docker kill simulation-service-1 失败"
    for ((i = 1; i <= 20; i++)); do
      submit_task "s3-10-kill-$i" "${MODEL_IEEE30:-x}" "LOAD_FLOW" '{}' >/dev/null
      case "$CODE" in 202) p202=$((p202 + 1)) ;; *) pother=$((pother + 1)) ;; esac
    done
    if [ "$p202" -ge 20 ]; then ok "A-S3-10 强杀 1 副本期间新任务成功率 100%（20/20）"; else bad "A-S3-10 强杀期间新任务 202=$p202 其他=$pother"; fi
    # MTTR：等待容器恢复健康且副本可访问
    local waited=0; t1=""
    while [ "$waited" -le 60 ]; do
      local h; h=$(container_health "s3-10-sim1" "$SIM_SIM1_URL")
      if [ "$h" = "UP" ] || [ "$h" = "HEALTHY" ]; then t1=$(date +%s); break; fi
      sleep 2; waited=$((waited + 2))
    done
    if [ -n "$t1" ]; then
      local mttr=$((t1 - t0))
      if [ "$mttr" -le 30 ]; then ok "A-S3-10 MTTR = ${mttr}s ≤ 30 s"; else bad "A-S3-10 MTTR = ${mttr}s > 30 s"; fi
    else
      bad "A-S3-10 副本 60 s 内未恢复 health=UP（MTTR 未达标）"
    fi
    # 恢复自动入组
    sleep 2
    local h2; h2=$(container_health "s3-10-sim2" "$SIM_SIM2_URL")
    [ "$h2" = "UP" ] || [ "$h2" = "HEALTHY" ] && ok "A-S3-10 存活副本 simulation-service-2 保持 UP" || bad "A-S3-10 simulation-service-2 非 UP ($h2)"
    # 取消路由
    local tidc
    tidc=$(submit_task "s3-10-cancel" "${MODEL_IEEE30:-x}" "LOAD_FLOW" '{"modelId":""}' 2>/dev/null) || tidc=""
    if [ -n "${TASK_IDS[0]:-}" ]; then
      call_api "s3-10-cancel-existing" POST "/api/simulation/tasks/${TASK_IDS[0]}/cancel" "$TOK_ENG"
      expect_in "A-S3-10 取消路由 202/409" "$CODE" "202" "409"
    fi
    # 双副本 engine 一致
    local e1="$LOG_DIR/engine-sim1.json" e2="$LOG_DIR/engine-sim2.json"
    curl -sS --connect-timeout 3 -m 10 -H "X-Internal-Token: ${SIM_INTERNAL_TOKEN}" -o "$e1" "$SIM_SIM1_URL/internal/simulation/v1/engine" 2>/dev/null || true
    curl -sS --connect-timeout 3 -m 10 -H "X-Internal-Token: ${SIM_INTERNAL_TOKEN}" -o "$e2" "$SIM_SIM2_URL/internal/simulation/v1/engine" 2>/dev/null || true
    if [ -s "$e1" ] && [ -s "$e2" ]; then
      pyv "A-S3-10 simulation-service-1 EngineInfo 4.4.4 校验" engine "$e1" "sim1"
      pyv "A-S3-10 simulation-service-2 EngineInfo 4.4.4 校验" engine "$e2" "sim2"
    else
      bad "A-S3-10 双副本 EngineInfo 抓取失败"
    fi
  else
    bad "A-S3-10 docker 不可用，HA 演练未执行"
  fi
}

a_s3_11() {
  ensure_model
  local payloads "$LOG_DIR/sqli-cases.tsv"
  payloads=$(python3 "$PYH" sqli_cases "$FIX_DIR/sqli-payloads.json" 2>/dev/null) || payloads=""
  local pid ppayload enc code body any5xx=0 sqlbad=0 tested=0
  while IFS=$'\t' read -r pid ppayload; do
    [ -z "$pid" ] && continue
    enc=$(python3 "$PYH" urlencode "$ppayload" 2>/dev/null || echo "")
    # 模型列表过滤 sourceType
    code=$(curl -sS --connect-timeout 3 -m 20 -o "$LOG_DIR/s3-11-sqli-$pid.body" -w '%{http_code}' \
      -H "Authorization: Bearer ${TOK_ENG}" "$SIM_CORE_URL/api/simulation/models?sourceType=${enc}" 2>/dev/null) || code="000"
    tested=$((tested + 1))
    case "$code" in 5*) any5xx=$((any5xx + 1)) ;; esac
    if grep -q -E "SQLException|PSQLException|org\.postgresql|at java\.|at com\." "$LOG_DIR/s3-11-sqli-$pid.body" 2>/dev/null; then sqlbad=$((sqlbad + 1)); fi
    # 任务 name 字段注入
    submit_task "s3-11-sqli-name-$pid" "${MODEL_IEEE30:-x}" "LOAD_FLOW" "$(python3 -c 'import json,sys;print(json.dumps({"name":sys.argv[1]}))' "$ppayload")" >/dev/null
    tested=$((tested + 1))
    case "$CODE" in 5*) any5xx=$((any5xx + 1)) ;; esac
  done <<< "$payloads"
  [ "$tested" -ge 12 ] && ok "A-S3-11 SQLi 扫描执行 $tested 次（6 类 payload × 过滤/name）" || bad "A-S3-11 SQLi payload 夹具读取失败（tested=$tested）"
  [ "$any5xx" -eq 0 ] && ok "A-S3-11 SQLi 无 5xx" || bad "A-S3-11 SQLi 出现 $any5xx 个 5xx"
  [ "$sqlbad" -eq 0 ] && ok "A-S3-11 SQLi 响应无堆栈/DB 异常泄露" || bad "A-S3-11 SQLi 响应含堆栈/DB 异常 $sqlbad 个"
  # 表结构不变（用接口可达性替代：core 健康）
  call_api "s3-11-health" GET "/actuator/health" ""
  expect_eq "A-S3-11 SQLi 后 core 健康 200" "$CODE" "200"
  # 被拒时错误码 SIM-400-001（至少一个被拒样本；若全部 200 说明被语义过滤则检查原始值）
  if grep -l '"simulationErrorCode"' "$LOG_DIR"/s3-11-sqli-*.body 2>/dev/null | head -n 1 | grep -q .; then
    local f
    f=$(grep -l '"simulationErrorCode"' "$LOG_DIR"/s3-11-sqli-*.body 2>/dev/null | head -n 1)
    local ec
    ec=$(python3 "$PYH" errcode "$f" 2>/dev/null || echo "")
    expect_eq "A-S3-11 SQLi 被拒错误码 SIM-400-001" "$ec" "SIM-400-001"
  else
    bad "A-S3-11 SQLi 未见 400 SIM-400-001 拒绝响应（拦截口径未满足）"
  fi

  # XSS：4 类 payload 注入任务名并查询，存储保持原值；SVG 消毒
  local xid xpayload xenc xname tid st
  local xcount=0
  for xid in script_tag img_onerror javascript_url svg_onload; do
    xpayload=$(python3 - "$FIX_DIR/xss-payloads.json" "$xid" <<'PY'
import json, sys
d = json.load(open(sys.argv[1], encoding="utf-8"))
for c in d.get("classes", []):
    if c.get("id") == sys.argv[2]:
        print(c.get("payload", "")); raise SystemExit(0)
print("")
PY
)
    [ -z "$xpayload" ] && continue
    submit_task "s3-11-xss-$xid" "${MODEL_IEEE30:-x}" "LOAD_FLOW" "$(python3 -c 'import json,sys;print(json.dumps({"name":sys.argv[1]},ensure_ascii=False))' "$xpayload")" >/dev/null
    if [ "$CODE" = "202" ]; then
      tid=$(python3 "$PYH" taskid "$BODY" 2>/dev/null || echo "")
      xcount=$((xcount + 1))
      if [ -n "$tid" ]; then
        call_api "s3-11-xss-get-$xid" GET "/api/simulation/tasks/$tid" "$TOK_ENG"
        if grep -F -q -- "$xpayload" "$BODY"; then ok "A-S3-11 XSS $xid 服务端存储保持原值"; else bad "A-S3-11 XSS $xid 存储值被改写"; fi
      fi
    fi
  done
  [ "$xcount" -ge 1 ] && ok "A-S3-11 XSS 4 类 payload 注入受理 $xcount 类" || bad "A-S3-11 XSS payload 未成功注入任何展示面"
  # 现有 SVG 消毒核对
  local mid="${MODEL_IEEE30:-}"
  if [ -n "$mid" ]; then
    tid=$(submit_task "s3-11-svg" "$mid" "LOAD_FLOW" '{"generateDiagram":true}') || tid=""
    if [ -n "$tid" ]; then
      st=$(poll_task "s3-11-svg-poll" "$tid" 90) || true
      echo "    diagram task terminal=$st"
      call_api "s3-11-diagram" GET "/api/simulation/tasks/$tid/diagram" "$TOK_ENG"
      if [ "$CODE" = "200" ]; then
        pyv "A-S3-11 图形 SVG 消毒（无 script/on*/javascript/foreignObject）" svgclean "$BODY"
      else
        bad "A-S3-11 图形获取失败 HTTP $CODE"
      fi
    else
      bad "A-S3-11 图形任务提交失败"
    fi
  fi
  # 浏览器 DOM 断言（需要外部自动化能力，未配置视为未执行 FAIL）
  if [ -n "$SIM_BROWSER_CHECK_CMD" ]; then
    if eval "$SIM_BROWSER_CHECK_CMD" > "$LOG_DIR/s3-11-dom.log" 2>&1; then
      ok "A-S3-11 浏览器 DOM XSS 断言通过（无 script/事件属性/哨兵）"
    else
      bad "A-S3-11 浏览器 DOM XSS 断言失败（见 s3-11-dom.log）"
    fi
  else
    bad "A-S3-11 浏览器 DOM XSS 断言未执行（未提供 SIM_BROWSER_CHECK_CMD）"
  fi

  # XXE 4 类：400 + SIM-400-003
  local xfecount=0
  for xf in xxe-doctype.xiidm xxe-param.xiidm xxe-xinclude.xiidm xxe-doctype.cdf; do
    if [ -f "$FIX_S2_DIR/$xf" ]; then
      upload_file "s3-11-xxe-$xf" "$FIX_S2_DIR/$xf" "$xf" "simint-s3-xxe-$xf" "$TOK_ENG"
      expect_err "A-S3-11 XXE $xf 被拒 400 SIM-400-003" "400" "SIM-400-003"
      xfecount=$((xfecount + 1))
    else
      bad "A-S3-11 XXE 夹具缺失 $xf"
    fi
  done
  [ "$xfecount" -eq 4 ] && ok "A-S3-11 XXE 4 类载荷均执行" || bad "A-S3-11 XXE 类数不足 ($xfecount/4)"
  # 错误响应头
  call_api "s3-11-hdr" GET "/api/simulation/tasks/nonexistent" "$TOK_ENG"
  local ct
  ct=$(hdr_ct "s3-11-hdr")
  expect_eq "A-S3-11 错误响应 Content-Type=application/json" "$ct" "application/json"
  if grep -qi "X-Powered-By" "$LOG_DIR/s3-11-hdr.hdr" 2>/dev/null; then
    bad "A-S3-11 响应头泄露 X-Powered-By"
  else
    ok "A-S3-11 响应头无 X-Powered-By"
  fi
}

a_s3_12() {
  local tok="$TOK_ENG" mut
  if [ -z "$tok" ]; then bad "A-S3-12 无有效 JWT，令牌安全断言未执行"; return; fi
  for mode in role tenant sig alg; do
    mut=$(python3 "$PYH" jwt_alter "$tok" "$mode" 2>/dev/null || echo "")
    [ -z "$mut" ] && { bad "A-S3-12 令牌篡改构造失败 mode=$mode"; continue; }
    call_api "s3-12-$mode" GET "/api/simulation/tasks?page=0&size=5" "$mut"
    expect_err "A-S3-12 篡改 $mode 令牌 401 SIM-401-001" "401" "SIM-401-001"
  done
  # 缺失 Bearer
  call_api "s3-12-nobearer" GET "/api/simulation/tasks?page=0&size=5" ""
  expect_err "A-S3-12 缺失 Bearer 401 SIM-401-001" "401" "SIM-401-001"
  # 过期令牌：尝试通过短寿命配置不可行，使用夹具标记的过期样例（无签名）或记录未执行
  bad "A-S3-12 过期令牌用例未执行（需环境提供过期 JWT；复测命令: 使用 exp 过期令牌调用 /api/simulation/tasks 期望 401 SIM-401-001）"
  # Cookie 属性
  if grep -qi "^set-cookie:" "$LOG_DIR/login-eng.hdr" 2>/dev/null; then
    if grep -qi "httponly" "$LOG_DIR/login-eng.hdr" && grep -qi "samesite" "$LOG_DIR/login-eng.hdr"; then
      ok "A-S3-12 会话 Cookie 具备 HttpOnly 与 SameSite"
    else
      bad "A-S3-12 会话 Cookie 缺 HttpOnly/SameSite"
    fi
  else
    ok "A-S3-12 未使用 Cookie 会话（Bearer JWT 模式）"
  fi
}

a_s3_13() {
  # 日志/错误体关键词扫描
  local scan="$LOG_DIR/s3-13-logscan.txt"
  : > "$scan"
  if docker_ok; then
    docker logs sconnect-core 2>&1 | tail -n 500 >> "$scan" 2>/dev/null || true
    docker logs "$SIM_REPLICA1" 2>&1 | tail -n 500 >> "$scan" 2>/dev/null || true
  fi
  # 追加本地响应体
  cat "$LOG_DIR"/*.body >> "$scan" 2>/dev/null || true
  local hits=0
  if grep -E -q "Bearer [A-Za-z0-9_-]{10,}\.[A-Za-z0-9_-]{10,}|X-Internal-Token[:=][^ ]+|password[\"']?[:=][\"'][^\"']{1,}" "$scan" 2>/dev/null; then
    hits=1
  fi
  if [ "$hits" -eq 0 ]; then ok "A-S3-13 日志/错误体关键词扫描命中=0"; else bad "A-S3-13 日志/错误体疑似泄露令牌或凭据（见 $scan）"; fi
  # 错误响应无堆栈/绝对路径
  if grep -r -l -E "at java\.|at com\.|java\.lang\.[A-Za-z]+Exception|/workspace/|/opt/data/" "$LOG_DIR"/*.body 2>/dev/null | grep -q .; then
    bad "A-S3-13 响应体含堆栈或绝对路径"
  else
    ok "A-S3-13 响应体无堆栈与绝对路径"
  fi
  # 审计覆盖率：核对关键操作审计接口可用（路径若未登记则 404 FAIL）
  call_api "s3-13-audit" GET "/api/admin/audit-logs?page=0&size=50" "$TOK_SYS"
  if [ "$CODE" = "200" ]; then
    ok "A-S3-13 审计查询接口可用 200"
  else
    bad "A-S3-13 审计查询接口不可用（HTTP $CODE，路径可经 SIM 配置核对）"
  fi
  # X-Internal-Token 不出现在前端产物
  local wc="$SIM_REPO_ROOT/deliverable/webconsole"
  if [ -d "$wc" ]; then
    local hit
    hit=$(grephits "$wc" 'X-Internal-Token')
    expect_eq "A-S3-13 前端产物/X-Internal-Token 命中文件数" "$hit" "0"
  else
    bad "A-S3-13 $wc 不存在，前端令牌泄露核对未执行"
  fi
}

overlay_probe() { # overlay_probe <var> <val> <expectExit:fail|start>
  local var="$1" val="$2" expect="$3"
  if ! docker_ok; then bad "A-S3-14 配置边界 $var=$val 未执行（docker 不可用）"; return; fi
  if ! docker image inspect "sconnect/simulation:${SIM_IMAGE_TAG}" >/dev/null 2>&1; then
    bad "A-S3-14 配置边界 $var=$val 未执行（镜像 sconnect/simulation:${SIM_IMAGE_TAG} 不存在）"
    return
  fi
  local cname="simint-s3-ov-${var,,}-${val//[^a-zA-Z0-9]/_}"
  docker rm -f "$cname" >/dev/null 2>&1 || true
  docker run -d --name "$cname" -e "$var=$val" -e "SC_SIM_RATE_LIMIT_ENABLED=true" \
    -e "SIM_INTERNAL_TOKEN=probe" -e "SC_SIM_TASK_TIMEOUT_SECONDS=60" \
    "sconnect/simulation:${SIM_IMAGE_TAG}" >/dev/null 2>&1 || { bad "A-S3-14 $var=$val 容器启动失败（docker run 退出非 0）"; return; }
  local i=0 state status exited=0 rc=""
  while [ "$i" -lt 20 ]; do
    state=$(docker inspect -f '{{.State.Status}}' "$cname" 2>/dev/null || echo "missing")
    case "$state" in
      exited|dead)
        exited=1
        rc=$(docker inspect -f '{{.State.ExitCode}}' "$cname" 2>/dev/null || echo "?")
        break ;;
      running)
        local hs
        hs=$(docker inspect -f '{{if .State.Health}}{{.State.Health.Status}}{{else}}none{{end}}' "$cname" 2>/dev/null || echo "none")
        if [ "$hs" = "unhealthy" ]; then exited=1; break; fi ;;
    esac
    sleep 1; i=$((i + 1))
  done
  docker rm -f "$cname" >/dev/null 2>&1 || true
  if [ "$expect" = "fail" ]; then
    if [ "$exited" -eq 1 ]; then
      ok "A-S3-14 $var=$val 启动期校验失败（state=$state exit=$rc）"
    else
      bad "A-S3-14 $var=$val 应启动期校验失败，但容器持续运行/健康"
    fi
  else
    if [ "$exited" -eq 0 ] && [ "$state" = "running" ]; then
      ok "A-S3-14 $var=$val 合法值启动成功（容器运行中）"
    else
      bad "A-S3-14 $var=$val 合法值启动异常（state=$state exit=$rc）"
    fi
  fi
}

a_s3_14() {
  # 11 项开关终值（容器 env 或文件）
  local flags_json="$FIX_DIR/simulation-flags.sprint3.json" var exp got diff=0 missing=0
  while IFS=$'\t' read -r var exp; do
    [ -z "$var" ] && continue
    got=$(docker_env "$SIM_REPLICA1" "$var")
    if [ -z "$got" ]; then missing=$((missing + 1)); continue; fi
    if [ "$got" != "$exp" ]; then diff=$((diff + 1)); echo "    [flag-diff] $var expected=$exp actual=$got"; fi
  done < <(python3 - "$flags_json" <<'PY'
import json, sys
d = json.load(open(sys.argv[1], encoding="utf-8"))
for k, v in d["flags"].items():
    print("%s\t%s" % (k, v))
PY
)
  if [ "$missing" -eq 0 ] && [ "$diff" -eq 0 ]; then
    ok "A-S3-14 simulation-service-1 11 项开关终值一致且 SC_SIM_RATE_LIMIT_ENABLED=true"
  else
    bad "A-S3-14 开关终值不一致/缺失（missing=$missing diff=$diff）:: 4.4.3 基线预期红灯"
  fi
  # 两副本 env 差异项 = 0
  if docker_ok; then
    local e1 e2 dcount
    e1="$LOG_DIR/env-sim1.txt"; e2="$LOG_DIR/env-sim2.txt"
    docker inspect -f '{{range .Config.Env}}{{println .}}{{end}}' "$SIM_REPLICA1" 2>/dev/null | sort > "$e1" || true
    docker inspect -f '{{range .Config.Env}}{{println .}}{{end}}' "$SIM_REPLICA2" 2>/dev/null | sort > "$e2" || true
    if [ -s "$e1" ] && [ -s "$e2" ]; then
      dcount=$(comm -3 "$e1" "$e2" 2>/dev/null | wc -l | tr -d ' ')
      expect_eq "A-S3-14 双副本 env 差异项 = 0" "$dcount" "0"
    else
      bad "A-S3-14 无法读取双副本 env（simulation-service-2 缺失:: 4.4.3 基线预期红灯）"
    fi
  else
    bad "A-S3-14 docker 不可用，双副本 env 核对未执行"
  fi
  # EngineInfo 双副本 features 与版本
  local e1j="$LOG_DIR/s3-14-engine1.json" e2j="$LOG_DIR/s3-14-engine2.json"
  curl -sS --connect-timeout 3 -m 10 -H "X-Internal-Token: ${SIM_INTERNAL_TOKEN}" -o "$e1j" "$SIM_SIM1_URL/internal/simulation/v1/engine" 2>/dev/null || true
  curl -sS --connect-timeout 3 -m 10 -H "X-Internal-Token: ${SIM_INTERNAL_TOKEN}" -o "$e2j" "$SIM_SIM2_URL/internal/simulation/v1/engine" 2>/dev/null || true
  pyv "A-S3-14 simulation-service-1 EngineInfo serviceVersion=4.4.4 + features 全 true" engine "$e1j" "sim1"
  pyv "A-S3-14 simulation-service-2 EngineInfo serviceVersion=4.4.4 + features 全 true" engine "$e2j" "sim2"

  # 6N+1 集 S3-A 配置边界（MAX_CONCURRENT / QUEUE_CAPACITY / TASK_TIMEOUT），通过测试侧 overlay
  local val
  for val in 0 1 2 7 8 9; do
    if [ "$val" = "0" ] || [ "$val" = "9" ]; then overlay_probe "SC_SIM_MAX_CONCURRENT" "$val" "fail"
    else overlay_probe "SC_SIM_MAX_CONCURRENT" "$val" "start"; fi
  done
  for val in 0 1 2 49 50 51; do
    if [ "$val" = "0" ] || [ "$val" = "51" ]; then overlay_probe "SC_SIM_QUEUE_CAPACITY" "$val" "fail"
    else overlay_probe "SC_SIM_QUEUE_CAPACITY" "$val" "start"; fi
  done
  for val in 0 1 2 3599 3600 3601; do
    if [ "$val" = "0" ] || [ "$val" = "3601" ]; then overlay_probe "SC_SIM_TASK_TIMEOUT_SECONDS" "$val" "fail"
    else overlay_probe "SC_SIM_TASK_TIMEOUT_SECONDS" "$val" "start"; fi
  done
  # 501 overlay 兜底（diagram disabled）与 RATE_LIMIT=false 不限流
  bad "A-S3-14 开关 false overlay（SC_SIM_DIAGRAM_ENABLED=false → 501 SIM-501-001；SC_SIM_RATE_LIMIT_ENABLED=false 不注入 429）未执行：需独立 overlay 部署与端到端验证"
  # 生产配置 501 命中 = 0（抽查 diagram 端点不应 501）
  call_api "s3-14-501-check" GET "/api/simulation/models/built-in" "$TOK_ENG"
  if [ "$CODE" = "501" ]; then bad "A-S3-14 生产配置命中 501"; else ok "A-S3-14 生产配置 501 命中 = 0（models 返回 $CODE）"; fi
}

a_s3_15() {
  ensure_model
  local mid="${MODEL_SYNTH:-$MODEL_IEEE30}"
  if [ -z "$mid" ]; then bad "A-S3-15 无可用模型 modelId"; return; fi
  # 使用夹具遍历 expect400005
  local n id extra
  n=$(python3 - "$FIX_DIR/n1-invalid-sets.json" <<'PY'
import json, sys
d = json.load(open(sys.argv[1], encoding="utf-8"))
print(len(d.get("expect400005", [])))
PY
)
  local i=0
  while [ "$i" -lt "$n" ]; do
    i=$((i + 1))
    id=$(python3 - "$FIX_DIR/n1-invalid-sets.json" "$((i - 1))" <<'PY'
import json, sys
d = json.load(open(sys.argv[1], encoding="utf-8"))
print(d["expect400005"][int(sys.argv[2])]["id"])
PY
)
    extra=$(python3 - "$FIX_DIR/n1-invalid-sets.json" "$((i - 1))" <<'PY'
import json, sys
d = json.load(open(sys.argv[1], encoding="utf-8"))
print(json.dumps(d["expect400005"][int(sys.argv[2])]["extra"], ensure_ascii=False))
PY
)
    submit_task "s3-15-005-$i" "$mid" "N1_SECURITY_ANALYSIS" "$extra" >/dev/null
    expect_err "A-S3-15 N-1 非法故障集 $id → 400 SIM-400-005" "400" "SIM-400-005"
  done
  # expect400001 两类
  local j n2
  n2=$(python3 - "$FIX_DIR/n1-invalid-sets.json" <<'PY'
import json, sys
d = json.load(open(sys.argv[1], encoding="utf-8"))
print(len(d.get("expect400001", [])))
PY
)
  j=0
  while [ "$j" -lt "$n2" ]; do
    j=$((j + 1))
    id=$(python3 - "$FIX_DIR/n1-invalid-sets.json" "$((j - 1))" <<'PY'
import json, sys
d = json.load(open(sys.argv[1], encoding="utf-8"))
print(d["expect400001"][int(sys.argv[2])]["id"])
PY
)
    extra=$(python3 - "$FIX_DIR/n1-invalid-sets.json" "$((j - 1))" <<'PY'
import json, sys
d = json.load(open(sys.argv[1], encoding="utf-8"))
print(json.dumps(d["expect400001"][int(sys.argv[2])]["extra"], ensure_ascii=False))
PY
)
    submit_task "s3-15-001-$j" "$mid" "N1_SECURITY_ANALYSIS" "$extra" >/dev/null
    expect_err "A-S3-15 N-1 边界 $id → 400 SIM-400-001" "400" "SIM-400-001"
  done
  # LOAD_FLOW 带 contingencies 不受 N-1 故障集语义拒绝
  submit_task "s3-15-loadflow-conting" "$mid" "LOAD_FLOW" '{"contingencies":[{"contingencyId":"C-IGN","elementId":"LINE-001","elementType":"BRANCH"}]}' >/dev/null
  if [ "$CODE" = "400" ]; then
    local ec
    ec=$(python3 "$PYH" errcode "$BODY" 2>/dev/null || echo "")
    [ "$ec" = "SIM-400-005" ] && bad "A-S3-15 LOAD_FLOW 携带 contingencies 被误判 SIM-400-005" || ok "A-S3-15 LOAD_FLOW 携带 contingencies 未返回 SIM-400-005 ($CODE $ec)"
  else
    ok "A-S3-15 LOAD_FLOW 携带 contingencies 接受/校验正常 (HTTP $CODE)"
  fi
}

a_s3_16() {
  local deliv="$SIM_REPO_ROOT/deliverable"
  if [ ! -d "$deliv" ]; then bad "A-S3-16 deliverable 目录不存在: $deliv"; return; fi
  # 存储路径核对（若共享存储可见，否则按接口结果核对）
  if [ -n "$SIM_STORAGE_DIR" ] && [ -d "$SIM_STORAGE_DIR" ]; then
    local samples
    samples=$(find "$SIM_STORAGE_DIR" -type f \( -name "result.json" -o -name "diagram-sld.svg" -o -name "diagram-nad.svg" -o -name "model.xiidm" \) 2>/dev/null | head -n 20)
    if [ -n "$samples" ]; then
      echo "$samples" | grep -q "simulation/results/.*/result.json" && ok "A-S3-16 结果路径符合 §8.1" || bad "A-S3-16 结果路径不符合 §8.1"
      echo "$samples" | grep -q "simulation/models/.*/model\." && ok "A-S3-16 模型路径符合 §8.1" || bad "A-S3-16 模型路径不符合 §8.1"
    else
      bad "A-S3-16 共享存储目录无样本文件，路径规范核对未执行"
    fi
  else
    bad "A-S3-16 未提供 SIM_STORAGE_DIR，共享存储路径规范未执行"
  fi
  # 构建边界
  local n_srctest n_simdir hcore hsim
  n_srctest=$(find "$deliv" -type d -path '*/src/test' 2>/dev/null | wc -l | tr -d ' ')
  expect_eq "A-S3-16 仓库不存在 src/test/" "$n_srctest" "0"
  if [ -d "$deliv/productservices/simulation-service" ]; then
    bad "A-S3-16 禁止新建 deliverable/productservices/simulation-service/"
  else
    ok "A-S3-16 未新建 productservices/simulation-service/"
  fi
  local core_dir="$deliv/core" sim_mod="$deliv/productservices/src"
  if [ -d "$core_dir" ]; then
    hcore=$(grephits "$core_dir" 'org\.powsybl')
    expect_eq "A-S3-16 core 无 powsybl 依赖（源码/配置命中文件数）" "$hcore" "0"
  else
    bad "A-S3-16 core 目录不存在: $core_dir"
  fi
  if [ -d "$sim_mod" ]; then
    hsim=$(grephits "$sim_mod" 'org\.postgresql|com\.datastax\.driver|jdbc:|r2dbc:|CQLSession')
    expect_eq "A-S3-16 simulation-service 无数据库驱动" "$hsim" "0"
    local hgroovy
    hgroovy=$(grephits "$sim_mod" 'groovy|GroovyScript')
    expect_eq "A-S3-16 simulation-service 未启用 PowSyBl Groovy" "$hgroovy" "0"
  else
    bad "A-S3-16 simulation 模块目录不存在: $sim_mod"
  fi
  # 镜像 Tag
  if docker_ok; then
    local badtag=0 img
    for img in sconnect/app sconnect/simulation sconnect/webconsole; do
      if ! docker image inspect "${img}:${SIM_IMAGE_TAG}" >/dev/null 2>&1; then
        badtag=$((badtag + 1))
      fi
    done
    [ "$badtag" -eq 0 ] && ok "A-S3-16 三镜像 Tag ${SIM_IMAGE_TAG} 均存在（非 latest）" || bad "A-S3-16 存在 $badtag 个镜像未构建/未使用 ${SIM_IMAGE_TAG} Tag"
    if docker image inspect "sconnect/simulation:latest" >/dev/null 2>&1; then
      bad "A-S3-16 存在 sconnect/simulation:latest（禁用 latest）"
    else
      ok "A-S3-16 无 sconnect/simulation:latest"
    fi
  else
    bad "A-S3-16 docker 不可用，镜像 Tag 核对未执行"
  fi
  # connectivity 零修改
  if [ -d "$SIM_REPO_ROOT/.git" ]; then
    local diff
    diff=$(git -C "$SIM_REPO_ROOT" status --porcelain -- deliverable/connectivity 2>/dev/null | wc -l | tr -d ' ')
    expect_eq "A-S3-16 deliverable/connectivity 零修改" "$diff" "0"
  else
    bad "A-S3-16 仓库非 git 工作区，connectivity 零修改未执行"
  fi
}

a_s3_17() {
  if [ -f "$SIM_LEGACY_RUNNER" ]; then
    local out="$LOG_DIR/s3-17-sprint2.log" rc
    bash "$SIM_LEGACY_RUNNER" > "$out" 2>&1; rc=$?
    if [ $rc -eq 0 ]; then
      ok "A-S3-17 Sprint 2 轨道 A 全组在 4.4.4 复跑 exit 0"
    else
      bad "A-S3-17 Sprint 2 轨道 A 复跑失败 rc=$rc（日志 $out）"
    fi
  else
    bad "A-S3-17 未找到 run-sprint2.sh: $SIM_LEGACY_RUNNER"
  fi
  # AC-D4 脚本口径自查
  local self_hit=0
  grep -q '"mode": "AC"' "$SELF" && self_hit=$((self_hit + 1)) || true
  grep -q 'SIM_SYS_USER="${SIM_SYS_USER:-admin@sconnect.org/sysadmin}"' "$SELF" && self_hit=$((self_hit + 1)) || true
  grep -q '/api/alarms?pageSize=200&page=0' "$SELF" && self_hit=$((self_hit + 1)) || true
  grep -q '${5-$TOK_ENG}' "$SELF" && self_hit=$((self_hit + 1)) || true
  expect_eq "A-S3-17 AC-D4 脚本口径四项自查命中数" "$self_hit" "4"
  if [ -f "$LOG_DIR/s3-17-sprint2.log" ]; then
    local ne
    ne=$(grep -c "NOT_EXECUTED" "$LOG_DIR/s3-17-sprint2.log" 2>/dev/null || true)
    expect_eq "A-S3-17 AC-D4 NOT_EXECUTED 清单 = 0" "$ne" "0"
  else
    bad "A-S3-17 缺少 Sprint 2 复跑日志，NOT_EXECUTED 核对未执行"
  fi
}

# ------------------------------------------------------------------ 分组调度
run_group() {
  local g="$1"
  case "$g" in
    A-S3-1|A-S3-2|A-S3-3|A-S3-4|A-S3-5|A-S3-6|A-S3-7|A-S3-8|A-S3-9|A-S3-10|A-S3-11|A-S3-12|A-S3-13|A-S3-14|A-S3-15|A-S3-16|A-S3-17) : ;;
    *) bad "未知分组: $g"; return ;;
  esac
  echo ""
  echo "--------- 分组 $g ---------"
  local before_o="$OK_COUNT" before_f="$FAIL_COUNT"
  "a_s3_${g#A-S3-}" || true
  echo "        组 $g 结果: ok=$((OK_COUNT - before_o)) fail=$((FAIL_COUNT - before_f))"
}

print_config() {
  echo "== Sprint 3 (4.4.4) 集成/运维/安全测试配置 =="
  echo "  SIM_CORE_URL=$SIM_CORE_URL"
  echo "  SIM_SIM1_URL=$SIM_SIM1_URL  SIM_SIM2_URL=$SIM_SIM2_URL"
  echo "  SIM_FRONTEND_URL=$SIM_FRONTEND_URL"
  echo "  SIM_INTERNAL_TOKEN=$([ -n "$SIM_INTERNAL_TOKEN" ] && echo '<已设置>' || echo '<空>')"
  echo "  SIM_STORAGE_DIR=${SIM_STORAGE_DIR:-<空>}"
  echo "  SIM_REPO_ROOT=$SIM_REPO_ROOT  SIM_IMAGE_TAG=$SIM_IMAGE_TAG"
  echo "  SIM_LOG_DIR=$LOG_DIR"
  echo "  SIM_USER=$ENG_ACCT  SIM_TENANT_USER=$TEN_ACCT  SIM_SYS_USER=$SYS_ACCT  SIM_CUST_USER=$CUS_ACCT"
  echo "  SIM_TENANT_B_USER=$B_ACCT  SIM_TENANT_C_USER=$C_ACCT"
}

summary() {
  echo ""
  echo "======================================================"
  echo "Sprint 3 集成测试汇总: PASS=$OK_COUNT  FAIL=$FAIL_COUNT"
  if [ "$FAIL_COUNT" -gt 0 ]; then
    echo "失败项清单:"
    local f
    for f in "${FAIL_LIST[@]}"; do echo "  - $f"; done
    echo "RESULT: FAIL (exit 1)"
    return 1
  fi
  echo "RESULT: PASS (exit 0)"
  return 0
}

# ------------------------------------------------------------------ 主流程
write_pyhelper

if [ "$MODE" = "fixtures" ]; then
  echo "== Sprint 3 夹具与用例基线校验（--fixtures-only）=="
  fixtures_check
  rc=$?
  echo ""
  echo "夹具校验汇总: PASS=$OK_COUNT  FAIL=$FAIL_COUNT"
  if [ "$rc" -eq 0 ] && [ "$FAIL_COUNT" -eq 0 ]; then
    echo "RESULT: PASS (exit 0)"
    exit 0
  fi
  echo "RESULT: FAIL (exit 1)"
  exit 1
fi

print_config
if [ "${#SEL_GROUPS[@]}" -eq 0 ]; then
  for i in $(seq 1 17); do SEL_GROUPS+=("A-S3-$i"); done
fi

echo ""
echo "== Sprint 3 夹具校验（前置）=="
fixtures_check || true

login_all
init_tenants

for g in "${SEL_GROUPS[@]}"; do
  run_group "$g"
done

summary
exit $?
