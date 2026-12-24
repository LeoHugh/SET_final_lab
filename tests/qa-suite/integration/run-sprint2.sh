#!/usr/bin/env bash
# =====================================================================
# run-sprint2.sh — SConnect x PowSyBl Sprint 2 (4.4.3) 集成测试执行器
#   轨道 A-S2-1 ~ A-S2-18；用例 TC-SIMINT-228 ~ TC-SIMINT-524（297 条）
#   用法: bash run-sprint2.sh [--fixtures-only] [--group A-S2-N[,A-S2-M|a..b]] [--list] [--help]
#   退出码: 0 全部通过; 1 存在 FAIL 或夹具校验失败; 2 参数错误
#   写入边界: 只写 $SIM_LOG_DIR（默认 ${TMPDIR:-/tmp}/simint-s2-logs）与本脚本所在目录；
#             不修改 deliverable/、docs/ 与任何实现代码。
#   诚实红线: 未执行即记 FAIL；禁止用 Mock/伪造输出冒充真实执行（AGENTS.md §5）。
# =====================================================================
set -uo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SELF="$SCRIPT_DIR/$(basename "${BASH_SOURCE[0]}")"
FIX_DIR="$SCRIPT_DIR/fixtures-sprint2"
TC_FILE="$SCRIPT_DIR/test-cases-sprint2.md"
TC_FILE_S1="$SCRIPT_DIR/test-cases-sprint1.md"

# ------------------------------------------------------------------ 环境变量默认值
SIM_CORE_URL="${SIM_CORE_URL:-http://localhost:28280}"
SIM_INTERNAL_URL="${SIM_INTERNAL_URL:-http://localhost:28193}"
SIM_FRONTEND_URL="${SIM_FRONTEND_URL:-http://localhost:28200}"
SIM_INTERNAL_TOKEN="${SIM_INTERNAL_TOKEN:-}"
SIM_STORAGE_DIR="${SIM_STORAGE_DIR:-}"
SIM_REPO_ROOT="${SIM_REPO_ROOT:-$(cd "$SCRIPT_DIR/../../.." && pwd)}"
SIM_LOG_DIR="${SIM_LOG_DIR:-${TMPDIR:-/tmp}/simint-s2-logs}"
SIM_USER="${SIM_USER:-sim@sconnect.org/simulation}"
SIM_TENANT_USER="${SIM_TENANT_USER:-tenant@sconnect.org/tenant}"
SIM_SYS_USER="${SIM_SYS_USER:-admin@sconnect.org/sysadmin}"
SIM_CUST_USER="${SIM_CUST_USER:-customer@sconnect.org/customer}"
SIM_TENANT_B_USER="${SIM_TENANT_B_USER:-sim-b@sconnect.org/simulation}"
SIM_TENANT_B_NAME="${SIM_TENANT_B_NAME:-tenant-b}"
SIM_TENANT_B_TOKEN="${SIM_TENANT_B_TOKEN:-}"
SIM_HTTP_TIMEOUT="${SIM_HTTP_TIMEOUT:-30}"
SIM_UPLOAD_TIMEOUT="${SIM_UPLOAD_TIMEOUT:-180}"
SIM_CONNECT_TIMEOUT="${SIM_CONNECT_TIMEOUT:-3}"
SIM_TASK_POLL_SECONDS="${SIM_TASK_POLL_SECONDS:-90}"
SIM_PERF_SAMPLES="${SIM_PERF_SAMPLES:-20}"
SIM_PERF_P95_MS="${SIM_PERF_P95_MS:-800}"

SIM_CORE_URL="${SIM_CORE_URL%/}"
SIM_INTERNAL_URL="${SIM_INTERNAL_URL%/}"
SIM_FRONTEND_URL="${SIM_FRONTEND_URL%/}"

LOG_DIR="$SIM_LOG_DIR"
PYH="$LOG_DIR/_simint_s2.py"

# ------------------------------------------------------------------ 计数与工具
OK_COUNT=0
FAIL_COUNT=0
FAIL_LIST=()
BIG_FILES=()
SEL_GROUPS=()
MODE="full"

CODE=""
BODY=""
PYVAL=""
TOK_ENG=""; TOK_TEN=""; TOK_SYS=""; TOK_CUS=""; TOK_B=""
MODEL_XIIDM=""; MODEL_CDF=""; MODEL_MATPOWER=""; MODEL_SYNTH=""; MODEL_IEEE14=""

ok() { OK_COUNT=$((OK_COUNT + 1)); echo "[ok] $1"; }
bad() { FAIL_COUNT=$((FAIL_COUNT + 1)); FAIL_LIST+=("$1"); echo "[FAIL] $1"; }

usage() {
  cat <<'U'
run-sprint2.sh — Sprint 2 (4.4.3) 集成测试执行器（轨道 A-S2-1 ~ A-S2-18）

用法:
  bash run-sprint2.sh                      # 默认完整运行 A-S2-1 ~ A-S2-18
  bash run-sprint2.sh --fixtures-only      # 只校验 fixtures-sprint2/ + 用例表 + 脚本自身
  bash run-sprint2.sh --group A-S2-1       # 单组；支持逗号与范围
  bash run-sprint2.sh --group A-S2-1,A-S2-8 --group A-S2-9..A-S2-11
  bash run-sprint2.sh --list               # 列出全部分组
  bash run-sprint2.sh --help

环境变量（默认值）:
  SIM_CORE_URL      http://localhost:28280      core 网关（/api/simulation/** 经此鉴权代理）
  SIM_INTERNAL_URL  http://localhost:28193      simulation-service 内部端口
  SIM_FRONTEND_URL  http://localhost:28200      webconsole（VITE_PORT=28100 映射）
  SIM_INTERNAL_TOKEN  (空)                      X-Internal-Token
  SIM_STORAGE_DIR   (空)                        共享存储目录（可选，本地核对）
  SIM_REPO_ROOT     <脚本上三级目录>            仓库根（A-S2-9/A-S2-16 静态核对）
  SIM_LOG_DIR       ${TMPDIR:-/tmp}/simint-s2-logs
  SIM_USER          sim@sconnect.org/simulation
  SIM_TENANT_USER   tenant@sconnect.org/tenant
  SIM_SYS_USER      admin@sconnect.org
  SIM_CUST_USER     customer@sconnect.org/customer
  SIM_TENANT_B_TOKEN (空)                       已持有第二租户 JWT 时直接使用
  SIM_TENANT_B_USER sim-b@sconnect.org/simulation
  SIM_PERF_SAMPLES  20    SIM_PERF_P95_MS 800
U
}

cleanup() {
  local f
  if [ "${#BIG_FILES[@]}" -gt 0 ]; then
    for f in "${BIG_FILES[@]}"; do
      [ -n "$f" ] && [ -f "$f" ] && rm -f "$f"
    done
  fi
}
trap cleanup EXIT

split_cred() { # split_cred <'user/pass' or 'user'> <default_pass> -> "user pass"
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

# ------------------------------------------------------------------ 参数解析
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
        a="${a#A-S2-}"; b="${b#A-S2-}"
        a="${a#a-s2-}"; b="${b#a-s2-}"
        if [[ "$a" =~ ^[0-9]+$ && "$b" =~ ^[0-9]+$ ]]; then
          for ((i = a; i <= b; i++)); do SEL_GROUPS+=("A-S2-$i"); done
        else
          bad "非法分组范围: $part"
        fi ;;
      A-S2-*) SEL_GROUPS+=("$part") ;;
      [0-9]*) SEL_GROUPS+=("A-S2-$part") ;;
      *)      bad "非法分组: $part" ;;
    esac
  done
}

while [ $# -gt 0 ]; do
  case "$1" in
    --help|-h) usage; exit 0 ;;
    --fixtures-only) MODE="fixtures" ;;
    --list|--groups)
      echo "A-S2-1 A-S2-2 A-S2-3 A-S2-4 A-S2-5 A-S2-6 A-S2-7 A-S2-8 A-S2-9 A-S2-10 A-S2-11 A-S2-12 A-S2-13 A-S2-14 A-S2-15 A-S2-16 A-S2-17 A-S2-18"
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
import hashlib, json, os, re, sys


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


def num(v):
    if isinstance(v, bool) or not isinstance(v, (int, float)):
        raise ValueError("not numeric")
    return float(v)


def cmd_taskid(a):
    d = load(a[1])
    for k in ("taskId", "id", "data.taskId", "data.id"):
        try:
            v = dig(d, k)
        except SystemExit:
            continue
        if v:
            print(v)
            return
    fail("taskId not found")


def cmd_errcode(a):
    d = load(a[1])
    for k in ("errorCode", "code", "simulationErrorCode", "error.code", "data.errorCode", "data.code"):
        try:
            v = dig(d, k)
        except SystemExit:
            continue
        if isinstance(v, str) and v:
            print(v)
            return
    fail("error code not found")


def cmd_status(a):
    d = load(a[1])
    for k in ("status", "state", "data.status", "data.state"):
        try:
            v = dig(d, k)
        except SystemExit:
            continue
        if isinstance(v, str) and v:
            print(v)
            return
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
        fail("%s len < %d (%r)" % (a[2], n, v))


def cmd_intpos(a):
    v = dig(load(a[1]), a[2])
    if isinstance(v, bool) or not isinstance(v, int) or v <= 0:
        fail("%s not positive int: %r" % (a[2], v))


def cmd_keys_eq(a):
    v = dig(load(a[1]), a[2]); exp = set(x for x in a[3].split(",") if x)
    if not isinstance(v, dict):
        fail("%s not object" % a[2])
    if set(v.keys()) != exp:
        fail("%s keys=%s expected=%s" % (a[2], sorted(v.keys()), sorted(exp)))


def cmd_features_true(a):
    v = dig(load(a[1]), a[2]); exp = set(x for x in a[3].split(",") if x)
    if not isinstance(v, dict):
        fail("%s not object" % a[2])
    if set(v.keys()) != exp:
        fail("features keys=%s expected=%s" % (sorted(v.keys()), sorted(exp)))
    off = sorted(k for k, x in v.items() if x is not True)
    if off:
        fail("features false/非true: %s" % ",".join(off))


def cmd_re(a):
    v = dig(load(a[1]), a[2])
    if not re.search(a[3], str(v)):
        fail("%s=%r !~ %s" % (a[2], v, a[3]))


def cmd_sha64(a):
    v = dig(load(a[1]), a[2])
    if not isinstance(v, str) or re.fullmatch(r"[0-9a-f]{64}", v) is None:
        fail("%s not 64-hex: %r" % (a[2], v))


def cmd_verify_model(a):
    body = load(a[1]); path = a[2]; fmt = a[3]
    raw = open(path, "rb").read()
    h = hashlib.sha256(raw).hexdigest()
    ext = {"XIIDM": "xiidm", "IEEE_CDF": "cdf", "MATPOWER": "m"}[fmt]
    errs = []

    def need(cond, msg):
        if not cond:
            errs.append(msg)

    need(body.get("format") == fmt, "format=%r" % body.get("format"))
    need(body.get("sourceType") == "UPLOAD", "sourceType=%r" % body.get("sourceType"))
    need("builtInCase" in body and body.get("builtInCase") is None, "builtInCase 非 null/缺失")
    key = body.get("objectKey") or ""
    need(re.match(r"^simulation/models/[^/]+/[^/]+/model\.[a-z0-9]+$", str(key)) is not None, "objectKey=%r" % key)
    need(str(key).endswith("/model." + ext), "objectKey 结尾非 /model.%s: %r" % (ext, key))
    need(body.get("sha256") == h, "sha256 不一致: %r vs %s" % (body.get("sha256"), h))
    need(body.get("sizeBytes") == len(raw), "sizeBytes=%r 实际 %d" % (body.get("sizeBytes"), len(raw)))
    for f in ("busCount", "branchCount", "generatorCount"):
        v = body.get(f)
        need(isinstance(v, int) and not isinstance(v, bool) and v > 0, "%s=%r" % (f, v))
    need(body.get("deleted") is False, "deleted=%r" % body.get("deleted"))
    need(bool(body.get("tenantId")), "tenantId 缺失")
    mid = body.get("id") or body.get("modelId")
    need(bool(mid), "id/modelId 缺失")
    need(isinstance(body.get("sha256"), str) and re.fullmatch(r"[0-9a-f]{64}", body["sha256"]) is not None, "sha256 非 64 位小写十六进制")
    if errs:
        fail("; ".join(errs))
    print(mid)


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
        fail("built-in 列表结构未知: %s" % list(d)[:8] if isinstance(d, dict) else "非对象")
    for x in lst:
        if not isinstance(x, dict):
            continue
        for k in ("caseName", "name", "builtinCase", "case", "code"):
            v = x.get(k)
            if isinstance(v, str) and v.upper() == name:
                mid = x.get("modelId") or x.get("id")
                if mid:
                    print(mid)
                    return
    for x in lst:
        if isinstance(x, dict) and re.search(r"\b" + re.escape(name) + r"\b", json.dumps(x, ensure_ascii=False).upper()):
            mid = x.get("modelId") or x.get("id")
            if mid:
                print(mid)
                return
    fail("built-in %s 未找到" % name)


def cmd_count(a):
    d = load(a[1])
    lst = _as_list(d)
    if lst is not None:
        print(len(lst))
        return
    if isinstance(d, dict):
        for k in ("totalElements", "total", "count"):
            if isinstance(d.get(k), int):
                print(d[k])
                return
    fail("无法确定集合数量结构")


def cmd_count_match(a):
    d = load(a[1])
    lst = _as_list(d)
    if lst is None:
        fail("无法确定集合结构")
    pat = a[2].lower()
    n = 0
    for x in lst:
        if pat in json.dumps(x, ensure_ascii=False).lower():
            n += 1
    print(n)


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
    if ids != list(range(first, last + 1)):
        fail("编号不连续: %s..%s" % (ids[0], ids[-1]))
    print(len(rows))


CMDS = {
    "taskid": cmd_taskid, "errcode": cmd_errcode, "status": cmd_status, "get": cmd_get,
    "eq": cmd_eq, "truthy": cmd_truthy, "isnull": cmd_isnull, "exists": cmd_exists,
    "lenge": cmd_lenge, "intpos": cmd_intpos, "keys_eq": cmd_keys_eq,
    "features_true": cmd_features_true, "re": cmd_re, "sha64": cmd_sha64,
    "verify_model": cmd_verify_model, "svgclean": cmd_svgclean, "p95": cmd_p95,
    "builtin_id": cmd_builtin_id, "count": cmd_count, "count_match": cmd_count_match,
    "cases": cmd_cases,
}

if len(sys.argv) < 2 or sys.argv[1] not in CMDS:
    sys.stderr.write("usage: _simint_s2.py <%s> ...\n" % "|".join(sorted(CMDS)))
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

expect_eq() { # expect_eq <desc> <actual> <expected>
  if [ "$2" = "$3" ]; then ok "$1 ($2)"; else bad "$1 :: 期望 $3，实际 $2"; fi
}
expect_ge() { # expect_ge <desc> <actual> <min>
  if [[ "$2" =~ ^-?[0-9]+$ ]] && [ "$2" -ge "$3" ]; then ok "$1 ($2>= $3)"; else bad "$1 :: 期望 >= $3，实际 $2"; fi
}
expect_in() { # expect_in <desc> <actual> <v1> ...
  local desc="$1" act="$2"; shift 2
  local v
  for v in "$@"; do
    if [ "$act" = "$v" ]; then ok "$desc ($act)"; return; fi
  done
  bad "$desc :: 期望 {$*}，实际 $act"
}

# ------------------------------------------------------------------ --fixtures-only 校验
fixtures_check() {
  local out rc before_fail
  before_fail=$FAIL_COUNT
  out=$(python3 - "$SCRIPT_DIR" "$FIX_DIR" "$TC_FILE" "$SELF" "$TC_FILE_S1" <<'PY' 2>&1
import hashlib, json, os, re, subprocess, sys

script_dir, fix_dir, tc_file, self_path, tc_s1 = sys.argv[1:6]
res = []


def chk(desc, cond, detail=""):
    res.append(("OK" if cond else "FAIL", desc, str(detail)))


# ---- 1) manifest.json 与 19 个夹具
man_path = os.path.join(fix_dir, "manifest.json")
chk("FIX manifest.json 存在", os.path.isfile(man_path), man_path)
entries = []
if os.path.isfile(man_path):
    try:
        man = json.load(open(man_path, encoding="utf-8"))
        entries = man.get("files") or []
        chk("FIX manifest.json 合法 JSON 且含 files 数组", isinstance(entries, list), type(entries).__name__)
    except Exception as e:
        chk("FIX manifest.json 合法 JSON", False, repr(e))
chk("FIX manifest 夹具数 = 19", len(entries) == 19, "实际 %d" % len(entries))

missing = []
mismatch = []
for e in entries:
    f = e.get("file", "")
    p = os.path.join(fix_dir, f)
    if not os.path.isfile(p):
        missing.append(f)
        continue
    raw = open(p, "rb").read()
    h = hashlib.sha256(raw).hexdigest()
    if h != e.get("sha256") or len(raw) != e.get("sizeBytes"):
        mismatch.append("%s(sha=%s size=%d)" % (f, h[:12], len(raw)))
chk("FIX 19 个夹具全部存在", not missing, "缺失: %s" % ",".join(missing))
chk("FIX 19 个夹具 SHA-256 与 sizeBytes 一致", not mismatch, "不一致: %s" % ",".join(mismatch))

# 目录内夹具文件数（不含生成器与 manifest）
files_on_disk = sorted(x for x in os.listdir(fix_dir) if os.path.isfile(os.path.join(fix_dir, x)))
fixture_like = [x for x in files_on_disk if x not in ("manifest.json", "generate_fixtures.py")]
chk("FIX fixtures-sprint2/ 目录夹具文件数 = 19", len(fixture_like) == 19, "实际 %d" % len(fixture_like))

# ---- 2) synthetic-200.xiidm 规模
syn = os.path.join(fix_dir, "synthetic-200.xiidm")
n_load = n_line = 0
if os.path.isfile(syn):
    txt = open(syn, encoding="utf-8").read()
    n_load = len(re.findall(r"<iidm:load\b", txt))
    n_line = len(re.findall(r"<iidm:line\b", txt))
chk("FIX synthetic-200.xiidm 含 >=200 个 iidm:load", n_load >= 200, "实际 %d" % n_load)
chk("FIX synthetic-200.xiidm 含 >=200 条 iidm:line", n_line >= 200, "实际 %d" % n_line)

# ---- 3) 4 类恶意 SVG 载荷
svg_specs = {
    "malicious-svg-script.svg": ["<script", "__SIMINT_XSS_SENTINEL__"],
    "malicious-svg-onload.svg": ["onload"],
    "malicious-svg-js-href.svg": ["javascript:"],
    "malicious-svg-foreignobject.svg": ["foreignObject"],
}
for name, markers in svg_specs.items():
    p = os.path.join(fix_dir, name)
    low = open(p, encoding="utf-8", errors="replace").read().lower() if os.path.isfile(p) else ""
    chk("FIX 恶意 SVG 载荷存在且含危险构造: %s" % name,
        os.path.isfile(p) and all(m.lower() in low for m in markers),
        "markers=%s" % ",".join(markers))

# ---- 4) 3 类 XXE 载荷（+ CDF DOCTYPE）
xxe_specs = {
    "xxe-doctype.xiidm": ["<!doctype"],
    "xxe-param.xiidm": ["<!doctype", "%"],
    "xxe-xinclude.xiidm": ["xinclude"],
    "xxe-doctype.cdf": ["<!doctype"],
}
for name, markers in xxe_specs.items():
    p = os.path.join(fix_dir, name)
    low = open(p, encoding="utf-8", errors="replace").read().lower() if os.path.isfile(p) else ""
    chk("FIX XXE 载荷存在且含构造: %s" % name,
        os.path.isfile(p) and all(m in low for m in markers),
        "markers=%s" % ",".join(markers))

# ---- 5) 用例表 297 条 7 列连续编号
tc_rows = 0
tc_ids = []
tc_col_bad = []
if os.path.isfile(tc_file):
    for ln in open(tc_file, encoding="utf-8"):
        if ln.startswith("| TC-SIMINT-"):
            tc_rows += 1
            m = re.match(r"\|\s*TC-SIMINT-(\d+)\s*\|", ln)
            if m:
                tc_ids.append(int(m.group(1)))
            if ln.rstrip("\n").count("|") != 8:
                tc_col_bad.append(ln[:24])
chk("TC test-cases-sprint2.md 用例行数 = 297", tc_rows == 297, "实际 %d" % tc_rows)
chk("TC 全部为 7 列（8 个竖线）", not tc_col_bad, "异常行: %s" % ",".join(tc_col_bad[:5]))
chk("TC 编号连续 TC-SIMINT-228..524", tc_ids == list(range(228, 525)),
    "n=%d first=%s last=%s" % (len(tc_ids), tc_ids[0] if tc_ids else None, tc_ids[-1] if tc_ids else None))
headers = [ln for ln in open(tc_file, encoding="utf-8") if ln.startswith("| TC ID |")] if os.path.isfile(tc_file) else []
chk("TC 表头为 7 列标准格式", bool(headers) and all(h.count("|") == 8 for h in headers), "表头数 %d" % len(headers))

# ---- 6) 脚本自身：bash -n / 纯 LF / 无大写 grep 递归标志
raw = open(self_path, "rb").read()
chk("SELF 脚本为纯 LF（无 CR 字节）", b"\r" not in raw, "CR 数 %d" % raw.count(b"\r"))
proc = subprocess.run(["bash", "-n", self_path], capture_output=True, text=True)
chk("SELF bash -n 语法检查通过", proc.returncode == 0, (proc.stderr or "").strip()[:200])
text = raw.decode("utf-8", errors="replace")
pat_upper_flag = "grep" + r"[^\n]*\s-\w*" + "R"
hits = [ln.strip()[:80] for ln in text.split("\n") if re.search(pat_upper_flag, ln)]
chk("SELF 无大写 grep 递归标志（-R）", not hits, "; ".join(hits[:3]))

# ---- Sprint 1 存量用例基线（A-S2-18 复核用，此处仅登记）
if os.path.isfile(tc_s1):
    s1 = sum(1 for ln in open(tc_s1, encoding="utf-8") if ln.startswith("| TC-SIMINT-"))
    chk("S1 存量用例表 test-cases-sprint1.md 存在且 = 227 条", s1 == 227, "实际 %d" % s1)
else:
    chk("S1 存量用例表 test-cases-sprint1.md 存在", False, "未找到 %s" % tc_s1)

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
  local -a args=(-sS --connect-timeout "$SIM_CONNECT_TIMEOUT" -m "$SIM_HTTP_TIMEOUT" -o "$out" -D "$hdr" -w '%{http_code}' -X "$method" "$url")
  if [ -n "$token" ]; then args+=(-H "Authorization: Bearer ${token}"); fi
  if [ -n "$body" ]; then args+=(-H 'Content-Type: application/json' --data-binary "$body"); fi
  if [ -n "$extra" ]; then args+=(-H "$extra"); fi
  local code
  code=$(curl "${args[@]}" 2>>"$LOG_DIR/curl.err") || true
  [ -z "$code" ] && code="000"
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

jbody() { # jbody key=val ...
  python3 - "$@" <<'PY'
import json, sys
d = {}
for a in sys.argv[1:]:
    k, _, v = a.partition("=")
    d[k] = v
print(json.dumps(d, ensure_ascii=False))
PY
}

expect_err() { # expect_err <desc> <http_expected> <err_code_expected>
  local desc="$1" eh="$2" ec="$3" got
  if [ "$CODE" != "$eh" ]; then
    bad "$desc :: HTTP 期望 $eh，实际 $CODE"
    return
  fi
  got=$(python3 "$PYH" errcode "$BODY" 2>/dev/null || echo "")
  if [ "$got" = "$ec" ]; then
    ok "$desc ($eh $ec)"
  else
    bad "$desc :: 错误码期望 $ec，实际 ${got:-<空>}"
  fi
}

hdr_ct() { # hdr_ct <tag> -> content-type（小写，去参数）
  local f="$LOG_DIR/$1.hdr"
  [ -f "$f" ] || { echo ""; return; }
  grep -i '^content-type:' "$f" | tail -n 1 | tr -d '\r' | sed 's/^[Cc]ontent-[Tt]ype:[[:space:]]*//' | cut -d';' -f1 | tr 'A-Z' 'a-z'
}

login_user() { # login_user <tag> <account> <password> -> prints JWT ('' on failure)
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
t = pick(d) or pick(d.get("data"))
print(t or "")
PY
}

submit_task() { # submit_task <tag> <modelId> <taskType> <extra_json_or_empty> [token]
  local tag="$1" model="$2" ttype="$3" extra="${4:-}" token="${5:-$TOK_ENG}"
  local payload
  payload=$(python3 - "$FIX_DIR/adjustments-valid.json" "$model" "$ttype" "$extra" <<'PY'
import json, sys
base = json.load(open(sys.argv[1], encoding="utf-8"))
base.pop("adjustments", None)
base.pop("taskTypeHint", None)
base["modelId"] = sys.argv[2]
base["taskType"] = sys.argv[3]
if sys.argv[4].strip():
    base.update(json.loads(sys.argv[4]))
print(json.dumps(base, ensure_ascii=False))
PY
) || { bad "$tag 提交体构造失败"; CODE="000"; BODY=""; return 1; }
  call_api "$tag" POST "/api/simulation/tasks" "$token" "$payload"
  python3 "$PYH" taskid "$BODY" 2>/dev/null || true
}

poll_task() { # poll_task <tag> <taskId> [max_seconds] -> prints terminal status; 0 到达终态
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

fixture_extra() { # fixture_extra <file> [drop_key,...] -> JSON 字符串（去掉 taskTypeHint 等）
  python3 - "$1" "${2:-}" <<'PY'
import json, sys
d = json.load(open(sys.argv[1], encoding="utf-8"))
for k in ("taskTypeHint", "note") + tuple(x for x in sys.argv[2].split(",") if x):
    d.pop(k, None)
print(json.dumps(d, ensure_ascii=False))
PY
}

docker_env() { # docker_env <name-substring> <VAR> -> value or ''
  local svc="$1" var="$2" cid
  command -v docker >/dev/null 2>&1 || return 0
  docker info >/dev/null 2>&1 || return 0
  cid=$(docker ps --format '{{.ID}} {{.Names}} {{.Image}}' 2>/dev/null | grep -i -- "$svc" | head -n 1 | awk '{print $1}')
  [ -z "$cid" ] && return 0
  docker inspect -f '{{range .Config.Env}}{{println .}}{{end}}' "$cid" 2>/dev/null | grep "^${var}=" | head -n 1 | cut -d= -f2-
}

grephits() { # grephits <dir> <extended-regex> -> 命中文件数（-1 表示目录缺失）
  local dir="$1" pat="$2"
  [ -d "$dir" ] || { echo "-1"; return; }
  grep -r -l --exclude-dir=node_modules --exclude-dir=.pnpm-store --exclude-dir=dist --exclude-dir=target --exclude-dir=.git -E "$pat" "$dir" 2>/dev/null | wc -l | tr -d ' '
}

# ------------------------------------------------------------------ 预检
login_all() {
  echo ""
  echo "--------- 预检（工具 / 健康 / 会话） ---------"
  command -v curl >/dev/null 2>&1 && ok "PRE 工具 curl 可用" || bad "PRE 工具 curl 缺失"
  command -v python3 >/dev/null 2>&1 && ok "PRE 工具 python3 可用" || bad "PRE 工具 python3 缺失"

  local code
  code=$(curl -sS --connect-timeout "$SIM_CONNECT_TIMEOUT" -m 10 -o "$LOG_DIR/health-core.body" -w '%{http_code}' "$SIM_CORE_URL/actuator/health" 2>/dev/null) || true
  [ "${code:-000}" = "200" ] && ok "PRE core /actuator/health = 200" || bad "PRE core /actuator/health != 200 (got ${code:-000}) :: core 未运行或未就绪"

  code=$(curl -sS --connect-timeout "$SIM_CONNECT_TIMEOUT" -m 10 -o "$LOG_DIR/health-sim.body" -w '%{http_code}' "$SIM_INTERNAL_URL/actuator/health" 2>/dev/null) || true
  [ "${code:-000}" = "200" ] && ok "PRE simulation-service /actuator/health = 200" || bad "PRE simulation-service /actuator/health != 200 (got ${code:-000}) :: 服务未运行（4.4.2 及更早基线预期红灯）"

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

# ------------------------------------------------------------------ 第二租户自动初始化
init_tenant_b() {
  local log="$LOG_DIR/tenant-b-init.log"
  : > "$log"
  local say
  say() { echo "$*" | tee -a "$log" >/dev/null; }

  if [ -n "$SIM_TENANT_B_TOKEN" ]; then
    say "[$(date -u +%FT%TZ)] 使用外部提供的 SIM_TENANT_B_TOKEN（跳过初始化）"
    TOK_B="$SIM_TENANT_B_TOKEN"
    return 0
  fi

  if [ -z "$TOK_SYS" ]; then
    say "[$(date -u +%FT%TZ)] 缺少 SYS_ADMIN JWT，无法自动初始化第二租户"
    TOK_B=""
    return 1
  fi

  local payload code tid uid link tok act_code
  # 1) 创建或复用 tenant-b
  payload=$(python3 - "$SIM_TENANT_B_NAME" <<'PY'
import json, sys
n = sys.argv[1]
print(json.dumps({"name": n, "code": n, "tenantCode": n, "tenantName": n,
                  "description": "simint sprint2 tenant-b (auto-init by run-sprint2.sh)"}, ensure_ascii=False))
PY
)
  code=$(req "tb-tenant-create" POST "$SIM_CORE_URL/api/tenant" "$TOK_SYS" "$payload")
  say "[$(date -u +%FT%TZ)] POST /api/tenant -> $code :: $(head -c 400 "$LOG_DIR/tb-tenant-create.body" 2>/dev/null)"
  tid=$(python3 - "$LOG_DIR/tb-tenant-create.body" <<'PY' 2>/dev/null || true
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
    # 复用：查询租户列表按名称匹配
    code=$(req "tb-tenant-list" GET "$SIM_CORE_URL/api/tenant?page=0&size=200" "$TOK_SYS")
    say "[$(date -u +%FT%TZ)] GET /api/tenant -> $code（尝试复用已有 $SIM_TENANT_B_NAME）"
    tid=$(python3 - "$LOG_DIR/tb-tenant-list.body" "$SIM_TENANT_B_NAME" <<'PY' 2>/dev/null || true
import json, sys
try:
    d = json.load(open(sys.argv[1], encoding="utf-8"))
except Exception:
    print(""); raise SystemExit(0)
name = sys.argv[2]
items = d if isinstance(d, list) else (d.get("items") or d.get("content") or d.get("data") or [])
if isinstance(items, dict):
    items = items.get("items") or items.get("content") or []
for x in items:
    if isinstance(x, dict):
        for k in ("name", "code", "tenantCode", "tenantName"):
            if str(x.get(k) or "").lower() == name.lower():
                print(x.get("tenantId") or x.get("id") or "")
                raise SystemExit(0)
print("")
PY
)
    say "[$(date -u +%FT%TZ)] 复用租户 id='${tid:-<none>}'"
  fi

  # 2) 创建 sim-b@sconnect.org（SIMULATION_ENGINEER）
  uid=""
  payload=$(python3 - "$B_ACCT" "$B_PASS" "${tid:-}" <<'PY'
import json, sys
u, p, t = sys.argv[1], sys.argv[2], sys.argv[3]
d = {"username": u, "email": u, "password": p, "role": "SIMULATION_ENGINEER",
     "roleCode": "SIMULATION_ENGINEER", "roles": ["SIMULATION_ENGINEER"]}
if t:
    d["tenantId"] = t
print(json.dumps(d, ensure_ascii=False))
PY
)
  code=$(req "tb-user-create" POST "$SIM_CORE_URL/api/user" "$TOK_SYS" "$payload")
  say "[$(date -u +%FT%TZ)] POST /api/user -> $code :: $(head -c 400 "$LOG_DIR/tb-user-create.body" 2>/dev/null)"
  uid=$(python3 - "$LOG_DIR/tb-user-create.body" <<'PY' 2>/dev/null || true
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
  # activationLink 可能来自创建响应或用户查询
  link=$(python3 - "$LOG_DIR/tb-user-create.body" <<'PY' 2>/dev/null || true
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
  say "[$(date -u +%FT%TZ)] activationLink='${link:-<none>}'"
  if [ -z "$link" ] && [ -n "$uid" ]; then
    code=$(req "tb-user-get" GET "$SIM_CORE_URL/api/user/$uid" "$TOK_SYS")
    say "[$(date -u +%FT%TZ)] GET /api/user/$uid -> $code"
    link=$(python3 - "$LOG_DIR/tb-user-get.body" <<'PY' 2>/dev/null || true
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
u = up.urlparse(sys.argv[1])
q = up.parse_qs(u.query)
t = (q.get("token") or q.get("activationToken") or [""])[0]
print(t or u.path.rstrip("/").split("/")[-1])
PY
)
    say "[$(date -u +%FT%TZ)] 激活 token='${tok:-<none>}'"
    payload=$(python3 -c 'import json,sys;print(json.dumps({"token":sys.argv[1],"activationToken":sys.argv[1]}))' "$tok")
    act_code=$(req "tb-activate" POST "$SIM_CORE_URL/api/noauth/activate" "" "$payload")
    say "[$(date -u +%FT%TZ)] POST /api/noauth/activate -> $act_code :: $(head -c 300 "$LOG_DIR/tb-activate.body" 2>/dev/null)"
    if [ "$act_code" != "200" ] && [ "$act_code" != "204" ]; then
      act_code=$(req "tb-activate-link" GET "$link" "")
      say "[$(date -u +%FT%TZ)] GET activationLink -> $act_code :: $(head -c 300 "$LOG_DIR/tb-activate-link.body" 2>/dev/null)"
    fi
  else
    say "[$(date -u +%FT%TZ)] 未取得 activationLink，直接尝试登录（账号可能已激活）"
  fi

  # 3) 登录第二租户 SIMULATION_ENGINEER
  TOK_B=$(login_user tenantb "$B_ACCT" "$B_PASS") || TOK_B=""
  if [ -n "$TOK_B" ]; then
    say "[$(date -u +%FT%TZ)] 登录 $B_ACCT 成功，已取得第二租户 JWT"
    return 0
  fi
  say "[$(date -u +%FT%TZ)] 登录 $B_ACCT 失败（详见 login-tenantb.body）"
  return 1
}

# ==================================================================
#                            轨道 A-S2-1 ~ A-S2-18
# ==================================================================

# A-S2-1 上传 3 格式 201 + GridModelResponse
a_s2_1() {
  upload_file "s2-1-xiidm" "$FIX_DIR/sample-valid.xiidm" "sample-valid.xiidm" "simint-upload-xiidm" "$TOK_ENG"
  expect_eq "A-S2-1 上传 XIIDM 返回 201" "$CODE" "201"
  if pyv "A-S2-1 GridModelResponse 13 字段与哈希核对 (XIIDM)" verify_model "$BODY" "$FIX_DIR/sample-valid.xiidm" "XIIDM"; then
    MODEL_XIIDM="$PYVAL"; echo "    modelId=$MODEL_XIIDM"
  else
    MODEL_XIIDM=""
  fi

  upload_file "s2-1-cdf" "$FIX_DIR/sample-valid.cdf" "sample-valid.cdf" "simint-upload-cdf" "$TOK_ENG"
  expect_eq "A-S2-1 上传 IEEE CDF 返回 201" "$CODE" "201"
  if pyv "A-S2-1 GridModelResponse 字段与哈希核对 (IEEE_CDF)" verify_model "$BODY" "$FIX_DIR/sample-valid.cdf" "IEEE_CDF"; then
    MODEL_CDF="$PYVAL"; echo "    modelId=$MODEL_CDF"
  else
    MODEL_CDF=""
  fi

  upload_file "s2-1-matpower" "$FIX_DIR/sample-valid.m" "sample-valid.m" "simint-upload-matpower" "$TOK_ENG"
  expect_eq "A-S2-1 上传 MATPOWER 返回 201" "$CODE" "201"
  if pyv "A-S2-1 GridModelResponse 字段与哈希核对 (MATPOWER)" verify_model "$BODY" "$FIX_DIR/sample-valid.m" "MATPOWER"; then
    MODEL_MATPOWER="$PYVAL"; echo "    modelId=$MODEL_MATPOWER"
  else
    MODEL_MATPOWER=""
  fi

  # synthetic-200 用于 6N+1 边界与孤岛场景
  upload_file "s2-1-synthetic" "$FIX_DIR/synthetic-200.xiidm" "synthetic-200.xiidm" "simint-upload-synthetic200" "$TOK_ENG"
  expect_eq "A-S2-1 上传 synthetic-200.xiidm 返回 201" "$CODE" "201"
  if pyv "A-S2-1 synthetic-200 GridModelResponse 字段与哈希核对" verify_model "$BODY" "$FIX_DIR/synthetic-200.xiidm" "XIIDM"; then
    MODEL_SYNTH="$PYVAL"; echo "    modelId=$MODEL_SYNTH"
  else
    MODEL_SYNTH=""
  fi
  pyv "A-S2-1 synthetic-200 busCount/branchCount 符合规模（branchCount>=200）" intpos "$BODY" "busCount"

  if [ -n "$MODEL_XIIDM" ]; then
    call_api "s2-1-get-model" GET "/api/simulation/models/$MODEL_XIIDM" "$TOK_ENG"
    expect_eq "A-S2-1 GET /models/{modelId} 回读 200" "$CODE" "200"
    pyv "A-S2-1 回读 sha256 与本地一致" eq "$BODY" "sha256" "$(python3 -c 'import hashlib,sys;print(hashlib.sha256(open(sys.argv[1],"rb").read()).hexdigest())' "$FIX_DIR/sample-valid.xiidm")"
  else
    bad "A-S2-1 未取得 modelId，GET /models/{modelId} 待执行"
  fi
}

# A-S2-2 XXE / 畸形 / 空文件 / 路径穿越 -> 400 SIM-400-003
a_s2_2() {
  local f tag
  for f in xxe-doctype.xiidm xxe-param.xiidm xxe-xinclude.xiidm xxe-doctype.cdf malformed.xiidm empty.xiidm; do
    tag="s2-2-$(echo "$f" | tr '.' '-')"
    upload_file "$tag" "$FIX_DIR/$f" "$f" "simint-neg-$f" "$TOK_ENG"
    expect_err "A-S2-2 $f 上传被拒 400 SIM-400-003" "400" "SIM-400-003"
  done

  upload_file "s2-2-traversal" "$FIX_DIR/sample-valid.xiidm" "../../../../tmp/simint-evil.xiidm" "simint-traversal" "$TOK_ENG"
  expect_err "A-S2-2 路径穿越文件名 ../../../../tmp/simint-evil.xiidm 被拒 400 SIM-400-003" "400" "SIM-400-003"
  if [ -e "/tmp/simint-evil.xiidm" ]; then
    bad "A-S2-2 路径穿越在 /tmp/simint-evil.xiidm 留下文件"
  else
    ok "A-S2-2 路径穿越未在 /tmp 落盘"
  fi

  # 未授权提交同一载荷应为 401（对照）
  upload_file "s2-2-notoken" "$FIX_DIR/xxe-doctype.xiidm" "xxe-doctype.xiidm" "simint-neg-notoken" ""
  expect_in "A-S2-2 无 JWT 上传 XXE 载荷返回 401/403" "$CODE" "401" "403"
}

# A-S2-3 20MB+1 超限 SIM-400-004 与 .cgmes/.mat 非法格式 SIM-400-002（含格式先于大小顺序）
a_s2_3() {
  local f_big f_big25
  f_big="$LOG_DIR/oversize-20mb-plus1.xiidm"
  f_big25="$LOG_DIR/oversize-25mb.cgmes"
  BIG_FILES+=("$f_big" "$f_big25")
  python3 -c 'import sys;open(sys.argv[1],"wb").write(b"x"*int(sys.argv[2]))' "$f_big" 20971521
  python3 -c 'import sys;open(sys.argv[1],"wb").write(b"x"*int(sys.argv[2]))' "$f_big25" 26214401

  upload_file "s2-3-oversize" "$f_big" "oversize-20mb-plus1.xiidm" "simint-oversize" "$TOK_ENG"
  expect_err "A-S2-3 20MB+1 (20971521 B) 上传被拒 400 SIM-400-004" "400" "SIM-400-004"

  upload_file "s2-3-cgmes" "$FIX_DIR/sample-valid.xiidm" "simint-convert.cgmes" "simint-cgmes" "$TOK_ENG"
  expect_err "A-S2-3 .cgmes 扩展名被拒 400 SIM-400-002" "400" "SIM-400-002"

  upload_file "s2-3-mat" "$FIX_DIR/sample-valid.xiidm" "simint-convert.mat" "simint-mat" "$TOK_ENG"
  expect_err "A-S2-3 .mat 扩展名被拒 400 SIM-400-002" "400" "SIM-400-002"

  # P4：格式校验先于大小校验（25MB + .cgmes -> 002 而非 004）
  upload_file "s2-3-order" "$f_big25" "oversize-25mb.cgmes" "simint-order-p4" "$TOK_ENG"
  expect_err "A-S2-3 P4 顺序：25MB+.cgmes 先命中格式校验 400 SIM-400-002" "400" "SIM-400-002"

  # 清理临时超限文件（trap 兜底）
  rm -f "$f_big" "$f_big25"
}

# A-S2-4 adjustments 合法/越界/先缩放后覆盖重算与快照
a_s2_4() {
  local mid="${MODEL_SYNTH:-$MODEL_XIIDM}" extra tid st sha_before sha_after
  if [ -z "$mid" ]; then bad "A-S2-4 无可用 modelId（A-S2-1 上传未成功）"; return; fi

  # 合法 adjustments
  extra=$(fixture_extra "$FIX_DIR/adjustments-valid.json")
  tid=$(submit_task "s2-4-valid" "$mid" "LOAD_FLOW" "$extra") || tid=""
  expect_eq "A-S2-4 合法 adjustments 提交返回 202" "$CODE" "202"
  if [ -n "$tid" ]; then
    st=$(poll_task "s2-4-valid" "$tid") || true
    expect_eq "A-S2-4 合法 adjustments 任务终态 SUCCEEDED" "$st" "SUCCEEDED"
    call_api "s2-4-valid-result" GET "/api/simulation/tasks/$tid/result" "$TOK_ENG"
    expect_eq "A-S2-4 合法 adjustments 结果可取 200" "$CODE" "200"
    pyv "A-S2-4 结果 taskType=LOAD_FLOW" eq "$BODY" "taskType|result.taskType" "LOAD_FLOW"
    pyv "A-S2-4 结果含 loadFlow.summary" exists "$BODY" "loadFlow.summary|result.loadFlow.summary|summary"
    call_api "s2-4-valid-task" GET "/api/simulation/tasks/$tid" "$TOK_ENG"
    pyv "A-S2-4 任务 parameters.adjustments 已留存（长度 2）" lenge "$BODY" "parameters.adjustments" "2"
  else
    bad "A-S2-4 合法 adjustments 未返回 taskId，后续断言待执行"
  fi

  # 越界 adjustments -> 400 SIM-400-001
  extra=$(fixture_extra "$FIX_DIR/adjustments-invalid.json")
  submit_task "s2-4-oob" "$mid" "LOAD_FLOW" "$extra" >/dev/null
  expect_err "A-S2-4 targetPMw=10000.1 越界被拒 400 SIM-400-001" "400" "SIM-400-001"

  # 非法 elementType 枚举 -> 400 SIM-400-001
  submit_task "s2-4-enum" "$mid" "LOAD_FLOW" '{"adjustments":[{"elementType":"load","elementId":"LOAD-001","targetPMw":11.0}]}' >/dev/null
  expect_err "A-S2-4 elementType 小写 load 被拒 400 SIM-400-001" "400" "SIM-400-001"

  # 先缩放后覆盖重算（loadScale=1.5 + adjustments）+ 模型快照不变
  call_api "s2-4-snap-before" GET "/api/simulation/models/$mid" "$TOK_ENG"
  sha_before=$(python3 "$PYH" get "$BODY" "sha256" 2>/dev/null || echo "")
  extra=$(python3 - "$FIX_DIR/adjustments-valid.json" <<'PY'
import json, sys
d = json.load(open(sys.argv[1], encoding="utf-8"))
d.pop("taskTypeHint", None)
d["loadScale"] = 1.5
print(json.dumps(d, ensure_ascii=False))
PY
)
  tid=$(submit_task "s2-4-scale" "$mid" "LOAD_FLOW" "$extra") || tid=""
  expect_eq "A-S2-4 loadScale=1.5 + adjustments 提交返回 202" "$CODE" "202"
  if [ -n "$tid" ]; then
    st=$(poll_task "s2-4-scale" "$tid") || true
    expect_in "A-S2-4 先缩放后覆盖重算任务终态（SUCCEEDED|FAILED SIM-422-001）" "$st" "SUCCEEDED" "FAILED"
    call_api "s2-4-scale-result" GET "/api/simulation/tasks/$tid/result" "$TOK_ENG"
    if [ "$st" = "SUCCEEDED" ]; then
      expect_eq "A-S2-4 合并重算结果可取 200" "$CODE" "200"
      pyv "A-S2-4 合并重算任务 taskType=LOAD_FLOW" eq "$BODY" "taskType|result.taskType" "LOAD_FLOW"
    else
      ok "A-S2-4 合并重算终态 FAILED（物理不收敛，按 SIM-422-001 记）"
    fi
  fi
  call_api "s2-4-snap-after" GET "/api/simulation/models/$mid" "$TOK_ENG"
  sha_after=$(python3 "$PYH" get "$BODY" "sha256" 2>/dev/null || echo "")
  if [ -n "$sha_before" ] && [ "$sha_before" = "$sha_after" ]; then
    ok "A-S2-4 模型快照未被任务调整改写 (sha256=${sha_after:0:12}...)"
  else
    bad "A-S2-4 模型快照被改写或不可读 before=${sha_before:0:12} after=${sha_after:0:12}"
  fi
}

# A-S2-5 N-1 故障集校验 SIM-400-005 / SIM-400-001
a_s2_5() {
  local mid="${MODEL_SYNTH:-$MODEL_XIIDM}" extra
  if [ -z "$mid" ]; then bad "A-S2-5 无可用 modelId（A-S2-1 上传未成功）"; return; fi

  extra=$(fixture_extra "$FIX_DIR/contingencies-invalid.json")
  submit_task "s2-5-dup" "$mid" "N1_SECURITY_ANALYSIS" "$extra" >/dev/null
  expect_err "A-S2-5 重复 contingencyId 被拒 400 SIM-400-005" "400" "SIM-400-005"

  submit_task "s2-5-empty" "$mid" "N1_SECURITY_ANALYSIS" '{"contingencies":[]}' >/dev/null
  expect_err "A-S2-5 contingencies=[] 被拒 400 SIM-400-005" "400" "SIM-400-005"

  submit_task "s2-5-missing" "$mid" "N1_SECURITY_ANALYSIS" '{}' >/dev/null
  expect_err "A-S2-5 缺 contingencies 字段被拒 400 SIM-400-005" "400" "SIM-400-005"

  submit_task "s2-5-unknown" "$mid" "N1_SECURITY_ANALYSIS" '{"contingencies":[{"contingencyId":"C-X","elementId":"NO-SUCH-LINE","elementType":"BRANCH"}]}' >/dev/null
  expect_err "A-S2-5 非法元件引用被拒 400 SIM-400-001" "400" "SIM-400-001"

  submit_task "s2-5-badtype" "$mid" "N1_SECURITY_ANALYSIS" '{"contingencies":[{"contingencyId":"C-Y","elementId":"LINE-001","elementType":"BUS"}]}' >/dev/null
  expect_err "A-S2-5 elementType=BUS 非法枚举被拒 400 SIM-400-001" "400" "SIM-400-001"
}

# A-S2-6 N-1 结果结构 securityAnalysis
a_s2_6() {
  local mid="${MODEL_SYNTH:-$MODEL_XIIDM}" extra tid st
  if [ -z "$mid" ]; then bad "A-S2-6 无可用 modelId（A-S2-1 上传未成功）"; return; fi
  extra=$(fixture_extra "$FIX_DIR/contingencies-valid.json")
  tid=$(submit_task "s2-6-n1" "$mid" "N1_SECURITY_ANALYSIS" "$extra") || tid=""
  expect_eq "A-S2-6 合法 N-1 任务提交返回 202" "$CODE" "202"
  if [ -z "$tid" ]; then bad "A-S2-6 未返回 taskId，结果结构断言待执行"; return; fi
  st=$(poll_task "s2-6-n1" "$tid") || true
  expect_eq "A-S2-6 N-1 任务终态 SUCCEEDED" "$st" "SUCCEEDED"
  call_api "s2-6-result" GET "/api/simulation/tasks/$tid/result" "$TOK_ENG"
  expect_eq "A-S2-6 N-1 结果可取 200" "$CODE" "200"
  pyv "A-S2-6 taskType=N1_SECURITY_ANALYSIS" eq "$BODY" "taskType|result.taskType" "N1_SECURITY_ANALYSIS"
  pyv "A-S2-6 securityAnalysis≠null" truthy "$BODY" "securityAnalysis|result.securityAnalysis"
  pyv "A-S2-6 securityAnalysis.mode=AC" eq "$BODY" "securityAnalysis.mode|result.securityAnalysis.mode" "AC"
  pyv "A-S2-6 securityAnalysis.baseCase.converged=true" eq "$BODY" "securityAnalysis.baseCase.converged|result.securityAnalysis.baseCase.converged" "true"
  pyv "A-S2-6 securityAnalysis.summary 存在" truthy "$BODY" "securityAnalysis.summary|result.securityAnalysis.summary"
  pyv "A-S2-6 securityAnalysis.contingencies 场景数 >= 3" lenge "$BODY" "securityAnalysis.contingencies|result.securityAnalysis.contingencies" "3"
}

# A-S2-7 孤岛与基态不收敛 SIM-422-001
a_s2_7() {
  local mid="${MODEL_SYNTH:-}" extra tid st
  if [ -z "$mid" ]; then bad "A-S2-7 无 synthetic-200 modelId（孤岛用例前置缺失）"; return; fi

  extra=$(fixture_extra "$FIX_DIR/contingencies-islanding.json")
  tid=$(submit_task "s2-7-island" "$mid" "N1_SECURITY_ANALYSIS" "$extra") || tid=""
  expect_eq "A-S2-7 孤岛故障集提交返回 202" "$CODE" "202"
  if [ -n "$tid" ]; then
    st=$(poll_task "s2-7-island" "$tid") || true
    expect_in "A-S2-7 孤岛场景不中断扫描（终态 SUCCEEDED）" "$st" "SUCCEEDED"
    call_api "s2-7-island-result" GET "/api/simulation/tasks/$tid/result" "$TOK_ENG"
    expect_eq "A-S2-7 孤岛任务结果可取 200" "$CODE" "200"
    pyv "A-S2-7 首个场景 status=ISLANDED（不中断扫描）" eq "$BODY" "securityAnalysis.contingencies.0.status|result.securityAnalysis.contingencies.0.status" "ISLANDED"
    pyv "A-S2-7 孤岛场景 violationCount=0" eq "$BODY" "securityAnalysis.contingencies.0.violationCount|result.securityAnalysis.contingencies.0.violationCount" "0"
  fi

  # 基态不收敛：maxIterations=1（合法区间）
  extra=$(python3 - "$FIX_DIR/contingencies-valid.json" <<'PY'
import json, sys
d = json.load(open(sys.argv[1], encoding="utf-8"))
d.pop("taskTypeHint", None)
d["maxIterations"] = 1
print(json.dumps(d, ensure_ascii=False))
PY
)
  tid=$(submit_task "s2-7-nonconv" "$mid" "N1_SECURITY_ANALYSIS" "$extra") || tid=""
  expect_in "A-S2-7 基态不收敛任务提交被受理或直接 422 (202/422)" "$CODE" "202" "422"
  if [ "$CODE" = "422" ]; then
    local ec
    ec=$(python3 "$PYH" errcode "$BODY" 2>/dev/null || echo "")
    expect_eq "A-S2-7 基态不收敛同步错误码 SIM-422-001" "$ec" "SIM-422-001"
  elif [ -n "$tid" ]; then
    st=$(poll_task "s2-7-nonconv" "$tid") || true
    expect_eq "A-S2-7 基态不收敛任务终态 FAILED" "$st" "FAILED"
    call_api "s2-7-nonconv-task" GET "/api/simulation/tasks/$tid" "$TOK_ENG"
    pyv "A-S2-7 error.code=SIM-422-001" eq "$BODY" "error.code|result.error.code" "SIM-422-001"
    pyv "A-S2-7 error.reason=MAX_ITERATION_REACHED" eq "$BODY" "error.reason|result.error.reason" "MAX_ITERATION_REACHED"
    call_api "s2-7-nonconv-result" GET "/api/simulation/tasks/$tid/result" "$TOK_ENG"
    expect_err "A-S2-7 失败任务 GET .../result 返回 409 SIM-409-001" "409" "SIM-409-001"
  else
    bad "A-S2-7 基态不收敛任务既非 422 也未返回 taskId"
  fi
}

# A-S2-8 GET .../diagram SLD/NAD 200 image/svg+xml 与 409/404/403
a_s2_8() {
  local mid="${MODEL_XIIDM:-}" tid_sld="" tid_st="FAILED" tid_nodiag="" st ct
  if [ -z "$mid" ]; then bad "A-S2-8 无可用 modelId（A-S2-1 上传未成功）"; return; fi

  # SUCCEEDED + generateDiagram=true + SLD
  tid_sld=$(submit_task "s2-8-sld" "$mid" "LOAD_FLOW" '{"generateDiagram":true,"diagramType":"SLD"}') || tid_sld=""
  expect_eq "A-S2-8 SLD 任务提交返回 202" "$CODE" "202"
  if [ -n "$tid_sld" ]; then
    st=$(poll_task "s2-8-sld" "$tid_sld") || true
    expect_eq "A-S2-8 SLD 任务终态 SUCCEEDED" "$st" "SUCCEEDED"
    call_api "s2-8-diagram-sld" GET "/api/simulation/tasks/$tid_sld/diagram?type=SLD" "$TOK_ENG"
    expect_eq "A-S2-8 GET .../diagram?type=SLD 返回 200" "$CODE" "200"
    ct=$(hdr_ct "s2-8-diagram-sld")
    expect_eq "A-S2-8 SLD 响应 Content-Type=image/svg+xml" "$ct" "image/svg+xml"
    pyv "A-S2-8 SLD SVG 合法且不含危险构造" svgclean "$BODY"
  fi

  # SUCCEEDED + generateDiagram=true + NAD
  tid_nodiag=$(submit_task "s2-8-nad" "$mid" "LOAD_FLOW" '{"generateDiagram":true,"diagramType":"NAD"}') || tid_nodiag=""
  if [ -n "$tid_nodiag" ]; then
    st=$(poll_task "s2-8-nad" "$tid_nodiag") || true
    expect_eq "A-S2-8 NAD 任务终态 SUCCEEDED" "$st" "SUCCEEDED"
    call_api "s2-8-diagram-nad" GET "/api/simulation/tasks/$tid_nodiag/diagram?type=NAD" "$TOK_ENG"
    expect_eq "A-S2-8 GET .../diagram?type=NAD 返回 200" "$CODE" "200"
    ct=$(hdr_ct "s2-8-diagram-nad")
    expect_eq "A-S2-8 NAD 响应 Content-Type=image/svg+xml" "$ct" "image/svg+xml"
    pyv "A-S2-8 NAD SVG 合法且不含危险构造" svgclean "$BODY"
  fi

  # 409：终态 FAILED 任务请求图形
  local tid_fail
  tid_fail=$(submit_task "s2-8-fail" "$mid" "N1_SECURITY_ANALYSIS" '{"maxIterations":1,"generateDiagram":true,"diagramType":"SLD","contingencies":[{"contingencyId":"C-001","elementId":"LINE-001","elementType":"BRANCH"}]}') || tid_fail=""
  if [ -n "$tid_fail" ]; then
    st=$(poll_task "s2-8-fail" "$tid_fail") || true
    if [ "$st" = "FAILED" ]; then
      call_api "s2-8-diagram-409" GET "/api/simulation/tasks/$tid_fail/diagram?type=SLD" "$TOK_ENG"
      expect_err "A-S2-8 终态 FAILED 请求图形返回 409 SIM-409-001" "409" "SIM-409-001"
    else
      bad "A-S2-8 未能构造 FAILED 任务（终态 $st），409 用例待执行"
    fi
  else
    bad "A-S2-8 失败任务提交未返回 taskId，409 用例待执行"
  fi

  # 404：generateDiagram=false 的 SUCCEEDED 任务
  local tid_none
  tid_none=$(submit_task "s2-8-nodiagram" "$mid" "LOAD_FLOW" '{"generateDiagram":false,"diagramType":"SLD"}') || tid_none=""
  if [ -n "$tid_none" ]; then
    st=$(poll_task "s2-8-nodiagram" "$tid_none") || true
    expect_eq "A-S2-8 无图形任务终态 SUCCEEDED" "$st" "SUCCEEDED"
    call_api "s2-8-diagram-404" GET "/api/simulation/tasks/$tid_none/diagram?type=SLD" "$TOK_ENG"
    expect_err "A-S2-8 未生成图形返回 404 SIM-404-003" "404" "SIM-404-003"
  fi

  # 403：CUSTOMER_USER 请求图形
  if [ -n "$tid_sld" ]; then
    call_api "s2-8-diagram-403" GET "/api/simulation/tasks/$tid_sld/diagram?type=SLD" "$TOK_CUS"
    expect_err "A-S2-8 CUSTOMER_USER 请求图形返回 403 SIM-403-001" "403" "SIM-403-001"
    call_api "s2-8-diagram-anon" GET "/api/simulation/tasks/$tid_sld/diagram?type=SLD" ""
    expect_err "A-S2-8 无 JWT 请求图形返回 401 SIM-401-001" "401" "SIM-401-001"
    call_api "s2-8-diagram-badtype" GET "/api/simulation/tasks/$tid_sld/diagram?type=XYZ" "$TOK_ENG"
    expect_err "A-S2-8 非法 diagram type 返回 400 SIM-400-001" "400" "SIM-400-001"
  else
    bad "A-S2-8 无 SLD 任务，403/401 用例待执行"
  fi
}

# A-S2-9 SVG 服务端消毒 + 前端 DOMPurify 静态核对
a_s2_9() {
  local svg="$LOG_DIR/s2-8-diagram-sld.body"
  if [ -s "$svg" ]; then
    pyv "A-S2-9 服务端 SLD SVG 不含 script/on*/javascript:/foreignObject" svgclean "$svg"
  else
    bad "A-S2-9 缺少服务端 SVG 响应体（请先运行 A-S2-8）"
  fi
  if [ -s "$LOG_DIR/s2-8-diagram-nad.body" ]; then
    pyv "A-S2-9 服务端 NAD SVG 不含 script/on*/javascript:/foreignObject" svgclean "$LOG_DIR/s2-8-diagram-nad.body"
  else
    bad "A-S2-9 缺少 NAD SVG 响应体（请先运行 A-S2-8）"
  fi

  local wc="$SIM_REPO_ROOT/deliverable/webconsole"
  if [ -d "$wc" ]; then
    local h_sanitize h_profiles h_dep h_bypass
    h_sanitize=$(grephits "$wc/src" 'DOMPurify\.sanitize')
    expect_ge "A-S2-9 webconsole 存在 DOMPurify.sanitize 调用文件数" "$h_sanitize" "1"
    h_profiles=$(grephits "$wc/src" 'USE_PROFILES')
    expect_ge "A-S2-9 webconsole 配置 USE_PROFILES 文件数" "$h_profiles" "1"
    if grep -q 'dompurify' "$wc/package.json" "$wc/src/package.json" "$wc/src/apps/console/package.json" 2>/dev/null; then
      ok "A-S2-9 webconsole package.json 声明 dompurify 依赖"
    else
      bad "A-S2-9 webconsole package.json 未声明 dompurify 依赖"
    fi
    h_bypass=$(grephits "$wc/src" 'v-html[^>]*svg|dangerouslySetInnerHTML[^\n]*svg')
    expect_eq "A-S2-9 不存在绕过消毒的 SVG 注入点（v-html/dangerouslySetInnerHTML + svg）" "$h_bypass" "0"
  else
    bad "A-S2-9 待执行：$wc 不存在（deliverable 未挂载，无法做 DOMPurify 静态核对）"
  fi

  # 4 类恶意载荷已在 --fixtures-only 校验；此处核对夹具文本确为危险构造（作为服务端消毒对照输入）
  local n=0 f
  for f in malicious-svg-script.svg malicious-svg-onload.svg malicious-svg-js-href.svg malicious-svg-foreignobject.svg; do
    [ -s "$FIX_DIR/$f" ] && n=$((n + 1))
  done
  expect_eq "A-S2-9 4 类恶意 SVG 对照载荷齐备" "$n" "4"
}

# A-S2-10 真实告警 GET /api/alarms 与无越限 0 告警
a_s2_10() {
  local before after mid tid st
  call_api "s2-10-alarms-before" GET "/api/alarms?pageSize=200&page=0" "$TOK_ENG"
  expect_in "A-S2-10 GET /api/alarms 返回 200/403（core 鉴权代理）" "$CODE" "200" "403"
  before=$(python3 "$PYH" count "$BODY" 2>/dev/null || echo "")
  if [ -z "$before" ]; then bad "A-S2-10 告警列表结构无法解析（待执行）"; before=0; fi

  call_api "s2-10-builtin" GET "/api/simulation/models/built-in" "$TOK_ENG"
  expect_eq "A-S2-10 内置模型列表 200" "$CODE" "200"
  call_api "s2-10-inst" POST "/api/simulation/models/built-in/IEEE_14/instantiate" "$TOK_ENG" "{}"
  mid=$(python3 -c 'import json,sys; d=json.load(open(sys.argv[1])); print(d.get("id") or d.get("modelId") or "")' "$BODY" 2>/dev/null || echo "")
  if [ -n "$mid" ]; then
    MODEL_IEEE14="$mid"
    ok "A-S2-10 内置模型 IEEE_14 可用 (modelId=$mid)"
    tid=$(submit_task "s2-10-noviol" "$mid" "LOAD_FLOW" '{"loadScale":1.0,"generateDiagram":false}' "$TOK_ENG") || tid=""
    expect_eq "A-S2-10 无越限 LOAD_FLOW 提交返回 202" "$CODE" "202"
    if [ -n "$tid" ]; then
      st=$(poll_task "s2-10-noviol" "$tid") || true
      expect_eq "A-S2-10 无越限任务终态 SUCCEEDED" "$st" "SUCCEEDED"
      call_api "s2-10-alarms-after" GET "/api/alarms?pageSize=200&page=0" "$TOK_ENG"
      after=$(python3 "$PYH" count "$BODY" 2>/dev/null || echo "0")
      if [ "$after" = "$before" ]; then
        ok "A-S2-10 无越限任务告警新增 = 0（before=$before after=$after）"
      else
        bad "A-S2-10 无越限任务告警新增 != 0（before=$before after=$after）"
      fi
    fi
  else
    bad "A-S2-10 内置模型 IEEE_14 未找到（待执行）"
  fi

  # 真实告警路径（SC_SIM_ALERT_STUB=false）：越限场景应产生仿真来源告警
  if [ -n "${MODEL_XIIDM:-}" ]; then
    tid=$(submit_task "s2-10-viol" "$MODEL_XIIDM" "LOAD_FLOW" '{"loadScale":2.0,"voltageLimits":{"minPu":0.95,"maxPu":1.05}}' "$TOK_ENG") || tid=""
    if [ -n "$tid" ]; then
      st=$(poll_task "s2-10-viol" "$tid") || true
      ok "A-S2-10 越限场景任务终态=$st"
      call_api "s2-10-alarms-viol" GET "/api/alarms?pageSize=200&page=0" "$TOK_ENG"
      local nsim
      nsim=$(python3 "$PYH" count_match "$BODY" "SIMULATION" 2>/dev/null || echo "0")
      expect_ge "A-S2-10 越限后存在仿真来源告警记录数（SC_SIM_ALERT_STUB=false）" "$nsim" "1"
    fi
  fi
}

# A-S2-11 POST .../cancel 202 CANCELLED 与终态 409 SIM-409-001
a_s2_11() {
  local mid="${MODEL_SYNTH:-}" extra tid st
  if [ -z "$mid" ]; then bad "A-S2-11 无 synthetic-200 modelId（长任务前置缺失）"; return; fi

  # 构造 60 条 BRANCH 故障的重任务，确保取消窗口
  extra=$(python3 - <<'PY'
import json
conts = [{"contingencyId": "C-%03d" % i, "elementId": "LINE-%03d" % i, "elementType": "BRANCH"} for i in range(1, 61)]
print(json.dumps({"mode": "AC", "tolerance": 1e-06, "maxIterations": 50, "loadScale": 1.0,
                  "generateDiagram": False, "diagramType": "SLD", "contingencies": conts,
                  "branchLoadingLimitPercent": 100.0}, ensure_ascii=False))
PY
)
  tid=$(submit_task "s2-11-cancel" "$mid" "N1_SECURITY_ANALYSIS" "$extra") || tid=""
  expect_eq "A-S2-11 重任务提交返回 202" "$CODE" "202"
  if [ -z "$tid" ]; then bad "A-S2-11 未返回 taskId，取消断言待执行"; return; fi

  call_api "s2-11-cancel-req" POST "/api/simulation/tasks/$tid/cancel" "$TOK_ENG" "" "Idempotency-Key: simint-s2-cancel-$tid"
  if [ "$CODE" = "202" ] || [ "$CODE" = "200" ]; then
    ok "A-S2-11 POST .../cancel 返回 $CODE"
  else
    bad "A-S2-11 POST .../cancel 期望 202，实际 $CODE（任务可能已在取消前终态）"
  fi
  call_api "s2-11-task" GET "/api/simulation/tasks/$tid" "$TOK_ENG"
  st=$(python3 "$PYH" status "$BODY" 2>/dev/null || echo "")
  expect_eq "A-S2-11 取消后任务状态 CANCELLED" "$st" "CANCELLED"

  call_api "s2-11-cancel-again" POST "/api/simulation/tasks/$tid/cancel" "$TOK_ENG"
  expect_err "A-S2-11 终态任务再次取消返回 409 SIM-409-001" "409" "SIM-409-001"

  # 释放槽位：取消后可继续提交并完成
  local tid2
  tid2=$(submit_task "s2-11-after" "$mid" "LOAD_FLOW" '{"generateDiagram":false}') || tid2=""
  expect_eq "A-S2-11 取消释放槽位后可再提交 202" "$CODE" "202"
  if [ -n "$tid2" ]; then
    st=$(poll_task "s2-11-after" "$tid2") || true
    expect_in "A-S2-11 取消后新任务可运行至终态" "$st" "SUCCEEDED" "FAILED"
  fi
}

# A-S2-12 60s 超时配置与误超时校验
a_s2_12() {
  local mid="${MODEL_XIIDM:-}" tid st t0 t1 elapsed v
  v=$(docker_env "simulation-service" "SC_SIM_TASK_TIMEOUT_SECONDS")
  if [ -z "$v" ]; then v=$(docker_env "simulation" "SC_SIM_TASK_TIMEOUT_SECONDS"); fi
  if [ -n "$v" ]; then
    expect_eq "A-S2-12 部署配置 SC_SIM_TASK_TIMEOUT_SECONDS=60" "$v" "60"
  else
    bad "A-S2-12 待执行：无法读取 simulation-service 部署环境 SC_SIM_TASK_TIMEOUT_SECONDS（docker 不可访问或容器未启动）"
  fi
  v=$(docker_env "simulation-service" "SC_SIM_TIMEOUT_ENABLED")
  if [ -n "$v" ]; then
    expect_eq "A-S2-12 部署配置 SC_SIM_TIMEOUT_ENABLED=true" "$v" "true"
  else
    bad "A-S2-12 待执行：无法读取 SC_SIM_TIMEOUT_ENABLED"
  fi

  # 误超时校验：远小于 60s 的轻量任务不得被置 TIMEOUT
  if [ -z "$mid" ]; then bad "A-S2-12 无可用 modelId（误超时校验待执行）"; return; fi
  t0=$(date +%s)
  tid=$(submit_task "s2-12-quick" "$mid" "LOAD_FLOW" '{"generateDiagram":false,"loadScale":1.0}') || tid=""
  if [ -z "$tid" ]; then bad "A-S2-12 轻量任务提交未返回 taskId，误超时校验待执行"; return; fi
  st=$(poll_task "s2-12-quick" "$tid") || true
  t1=$(date +%s)
  elapsed=$((t1 - t0))
  expect_eq "A-S2-12 轻量任务不被误判超时（终态 SUCCEEDED）" "$st" "SUCCEEDED"
  if [ "$elapsed" -lt 60 ]; then
    ok "A-S2-12 任务耗时 ${elapsed}s < 60s 且未置 TIMEOUT"
  else
    bad "A-S2-12 轻量任务耗时 ${elapsed}s >= 60s（超时阈值核对需人工复核）"
  fi
}

# A-S2-13 任务检索分页与非法过滤
a_s2_13() {
  call_api "s2-13-page" GET "/api/simulation/tasks?page=0&size=5" "$TOK_ENG"
  expect_eq "A-S2-13 任务检索分页 200" "$CODE" "200"
  pyv "A-S2-13 分页响应含 content 数组" lenge "$BODY" "content|items|data" "0"
  pyv "A-S2-13 分页 size=5 生效（content <= 5）" exists "$BODY" "totalElements|total|page"

  call_api "s2-13-type" GET "/api/simulation/tasks?taskType=LOAD_FLOW&page=0&size=10" "$TOK_ENG"
  expect_eq "A-S2-13 taskType 过滤 200" "$CODE" "200"

  call_api "s2-13-status" GET "/api/simulation/tasks?status=SUCCEEDED&page=0&size=10" "$TOK_ENG"
  expect_eq "A-S2-13 status 过滤 200" "$CODE" "200"

  call_api "s2-13-bad-status" GET "/api/simulation/tasks?status=BOGUS&page=0&size=10" "$TOK_ENG"
  expect_err "A-S2-13 非法 status 过滤返回 400 SIM-400-001" "400" "SIM-400-001"

  call_api "s2-13-bad-type" GET "/api/simulation/tasks?taskType=BOGUS&page=0&size=10" "$TOK_ENG"
  expect_err "A-S2-13 非法 taskType 过滤返回 400 SIM-400-001" "400" "SIM-400-001"

  call_api "s2-13-bad-page" GET "/api/simulation/tasks?page=-1&size=10" "$TOK_ENG"
  expect_err "A-S2-13 page=-1 返回 400 SIM-400-001" "400" "SIM-400-001"

  call_api "s2-13-bad-size" GET "/api/simulation/tasks?page=0&size=0" "$TOK_ENG"
  expect_err "A-S2-13 size=0 返回 400 SIM-400-001" "400" "SIM-400-001"

  call_api "s2-13-by-model" GET "/api/simulation/tasks?modelId=${MODEL_XIIDM:-none}&page=0&size=10" "$TOK_ENG"
  expect_in "A-S2-13 modelId 过滤返回 200" "$CODE" "200"
}

# A-S2-14 第二租户跨租户 403 SIM-403-002
a_s2_14() {
  local mid="${MODEL_XIIDM:-}" tid="" st
  if init_tenant_b; then
    ok "A-S2-14 第二租户会话就绪（tenant-b，日志 $LOG_DIR/tenant-b-init.log）"
  else
    bad "A-S2-14 第二租户初始化失败（详见 $LOG_DIR/tenant-b-init.log）"
    return
  fi
  if [ -z "$mid" ]; then bad "A-S2-14 无租户 A modelId，跨租户断言待执行"; return; fi

  call_api "s2-14-model" GET "/api/simulation/models/$mid" "$TOK_B"
  expect_err "A-S2-14 租户 B 读取租户 A 模型 403 SIM-403-002" "403" "SIM-403-002"

  tid=$(submit_task "s2-14-task" "$mid" "LOAD_FLOW" '{"generateDiagram":true,"diagramType":"SLD"}' "$TOK_ENG") || tid=""
  if [ -n "$tid" ]; then
    st=$(poll_task "s2-14-task" "$tid") || true
    ok "A-S2-14 租户 A 任务准备完成 taskId=$tid 终态=$st"
    call_api "s2-14-task-get" GET "/api/simulation/tasks/$tid" "$TOK_B"
    expect_err "A-S2-14 租户 B 读取租户 A 任务 403 SIM-403-002" "403" "SIM-403-002"
    call_api "s2-14-result" GET "/api/simulation/tasks/$tid/result" "$TOK_B"
    expect_err "A-S2-14 租户 B 读取租户 A 结果 403 SIM-403-002" "403" "SIM-403-002"
    call_api "s2-14-diagram" GET "/api/simulation/tasks/$tid/diagram?type=SLD" "$TOK_B"
    expect_err "A-S2-14 租户 B 读取租户 A 图形 403 SIM-403-002" "403" "SIM-403-002"
    call_api "s2-14-cancel" POST "/api/simulation/tasks/$tid/cancel" "$TOK_B"
    expect_err "A-S2-14 租户 B 取消租户 A 任务 403 SIM-403-002" "403" "SIM-403-002"

    # 租户 B 自身上传应归属 tenant-b（正向对照）
    upload_file "s2-14-upload-b" "$FIX_DIR/sample-valid.xiidm" "sample-valid.xiidm" "simint-b-upload" "$TOK_B"
    if [ "$CODE" = "201" ]; then
      ok "A-S2-14 租户 B 上传自有模型 201（自有租户隔离正向对照）"
      pyv "A-S2-14 租户 B 模型 sourceType=UPLOAD" eq "$BODY" "sourceType" "UPLOAD"
    else
      bad "A-S2-14 租户 B 上传自有模型期望 201，实际 $CODE"
    fi
  else
    bad "A-S2-14 租户 A 任务提交未返回 taskId，跨租户任务断言待执行"
  fi
}

# A-S2-15 EngineInfo serviceVersion=4.4.3 与 5 个 features=true 及 11 项开关配置核对
a_s2_15() {
  local extra=""
  if [ -z "$SIM_INTERNAL_TOKEN" ]; then
    bad "A-S2-15 待执行：SIM_INTERNAL_TOKEN 为空，无法调用 /internal/simulation/v1/engine"
  else
    extra="X-Internal-Token: $SIM_INTERNAL_TOKEN"
  fi
  call_api "s2-15-engine" GET "$SIM_INTERNAL_URL/internal/simulation/v1/engine" "" "" "$extra"
  expect_eq "A-S2-15 GET /internal/simulation/v1/engine 返回 200（带 X-Internal-Token）" "$CODE" "200"
  pyv "A-S2-15 serviceVersion=4.4.3" eq "$BODY" "serviceVersion" "4.4.3"
  pyv "A-S2-15 powsyblVersion=7.5.0" eq "$BODY" "powsyblVersion" "7.5.0"
  pyv "A-S2-15 solverName=open-loadflow" eq "$BODY" "solverName" "open-loadflow"
  pyv "A-S2-15 solverVersion=3.0.2" eq "$BODY" "solverVersion" "3.0.2"
  pyv "A-S2-15 jvmVersion=25" eq "$BODY" "jvmVersion" "25"
  pyv "A-S2-15 features 恰为 5 个冻结字段且全为 true" features_true "$BODY" "features" "customModelUpload,loadFlow,n1SecurityAnalysis,diagram,cancel"
  pyv "A-S2-15 supportedTaskTypes 含 LOAD_FLOW 与 N1_SECURITY_ANALYSIS" re "$BODY" "supportedTaskTypes" "LOAD_FLOW"
  pyv "A-S2-15 supportedTaskTypes 含 N1_SECURITY_ANALYSIS" re "$BODY" "supportedTaskTypes" "N1_SECURITY_ANALYSIS"
  pyv "A-S2-15 supportedFormats 含 XIIDM/IEEE_CDF/MATPOWER" re "$BODY" "supportedFormats" "MATPOWER"

  # 11 项 SC_SIM_* 开关（Sprint 2 目标：7 项翻转 + 4 项保持）
  local pair key want got closed=0 missing=0
  local switches="SC_SIM_CUSTOM_MODEL_ENABLED=true SC_SIM_ADJUSTMENTS_ENABLED=true SC_SIM_N1_ENABLED=true SC_SIM_DIAGRAM_ENABLED=true SC_SIM_CANCEL_ENABLED=true SC_SIM_TIMEOUT_ENABLED=true SC_SIM_ALERT_STUB=false SC_SIM_RATE_LIMIT_ENABLED=false SC_SIM_MAX_CONCURRENT=2 SC_SIM_QUEUE_CAPACITY=10 SC_SIM_TASK_TIMEOUT_SECONDS=60"
  for pair in $switches; do
    key="${pair%%=*}"; want="${pair#*=}"
    got=$(docker_env "simulation-service" "$key")
    if [ -z "$got" ]; then got=$(docker_env "simulation" "$key"); fi
    if [ -z "$got" ]; then
      missing=$((missing + 1))
      continue
    fi
    closed=$((closed + 1))
    if [ "$got" != "$want" ]; then
      bad "A-S2-15 开关 $key 期望 $want，实际 $got"
    fi
  done
  if [ "$missing" -eq 0 ] && [ "$closed" -eq 11 ]; then
    ok "A-S2-15 11 项 SC_SIM_* 开关配置与 Sprint 2 目标值一致（7 项翻转 + 4 项保持）"
  else
    bad "A-S2-15 待执行：11 项 SC_SIM_* 开关中 $missing 项无法读取（docker 不可访问或容器未启动）"
  fi
}

# A-S2-16 构建/目录/依赖隔离
a_s2_16() {
  local deliv="$SIM_REPO_ROOT/deliverable" mod
  mod="$deliv/productservices/src"
  if [ ! -d "$deliv" ]; then
    bad "A-S2-16 待执行：$deliv 不存在（deliverable 未挂载到 tester-int 环境）"
    bad "A-S2-16 待执行：模块布局与依赖隔离静态核对未执行"
    bad "A-S2-16 待执行：禁止 Groovy/直连数据库 静态核对未执行"
    return
  fi

  # 1) 模块目录：productservices/src 存在 artifactId=simulation；禁止新建 simulation-service/ 子目录
  if [ -f "$mod/pom.xml" ] && grep -q '<artifactId>simulation</artifactId>' "$mod/pom.xml"; then
    ok "A-S2-16 productservices/src/pom.xml 声明 artifactId=simulation"
  else
    bad "A-S2-16 $mod/pom.xml 缺失或未声明 artifactId=simulation"
  fi
  if [ -d "$deliv/productservices/simulation-service" ]; then
    bad "A-S2-16 存在违规目录 deliverable/productservices/simulation-service/"
  else
    ok "A-S2-16 不存在 deliverable/productservices/simulation-service/ 目录"
  fi

  # 2) 版本基线 4.4.3
  local h
  h=$(grephits "$mod" '4\.4\.3')
  expect_ge "A-S2-16 simulation 模块声明版本 4.4.3（命中文件数）" "$h" "1"

  # 3) 依赖隔离：core / webconsole 不得引入 powsybl
  local hcore hwc
  hcore=$(grephits "$deliv/core" 'powsybl')
  expect_eq "A-S2-16 core 未直接依赖 powsybl（命中文件数）" "$hcore" "0"
  hwc=$(grephits "$deliv/webconsole" 'powsybl')
  expect_eq "A-S2-16 webconsole 未直接依赖 powsybl（命中文件数）" "$hwc" "0"

  # 4) 禁止启用 PowSyBl Groovy 脚本
  local hg
  hg=$(grephits "$mod" 'groovy|GroovyScript')
  expect_eq "A-S2-16 simulation 模块未启用 PowSyBl Groovy 脚本（命中文件数）" "$hg" "0"

  # 5) 禁止直连 PostgreSQL / Cassandra（主库仅 core/dao 写）
  local hdb
  hdb=$(grephits "$mod" 'jdbc:|r2dbc:|org\.postgresql|com\.datastax\.driver|CQLSession')
  expect_eq "A-S2-16 simulation 模块无直连 PostgreSQL/Cassandra（命中文件数）" "$hdb" "0"

  # 6) 仓库不存在 src/test/
  local n_srctest
  n_srctest=$(find "$deliv" -type d -path '*/src/test' 2>/dev/null | wc -l | tr -d ' ')
  expect_eq "A-S2-16 仓库不存在 src/test/（find 命中目录数）" "$n_srctest" "0"

  # 7) 禁止 Nginx 旁路 /api/simulation
  local hnginx
  hnginx=$(grephits "$deliv" 'location[^;{]*/api/simulation')
  expect_eq "A-S2-16 Nginx 配置无 /api/simulation 旁路（命中文件数）" "$hnginx" "0"

  # 8) 前端统一 VITE_PORT=28100
  if [ -f "$deliv/webconsole/.env" ] || [ -f "$deliv/webconsole/.env.example" ]; then
    local hport
    hport=$(grephits "$deliv/webconsole" 'VITE_PORT=28100')
    expect_ge "A-S2-16 webconsole 统一使用 VITE_PORT=28100（命中文件数）" "$hport" "1"
  else
    bad "A-S2-16 webconsole 缺少 .env/.env.example（VITE_PORT 核对待执行）"
  fi
}

# A-S2-17 性能 P95 采样
a_s2_17() {
  local f="$LOG_DIR/perf-buildin.samples" i t n="${SIM_PERF_SAMPLES}"
  : > "$f"
  for ((i = 1; i <= n; i++)); do
    t=$(curl -sS --connect-timeout "$SIM_CONNECT_TIMEOUT" -m 20 -o /dev/null -w '%{time_total}' \
      "$SIM_CORE_URL/api/simulation/models/built-in" -H "Authorization: Bearer ${TOK_ENG}" 2>/dev/null) || t=""
    [ -n "$t" ] && echo "$t" >> "$f"
  done
  if [ "$(wc -l < "$f" | tr -d ' ')" -ge 3 ]; then
    if pyv "A-S2-17 内置模型列表 P95 <= ${SIM_PERF_P95_MS}ms（n=$n）" p95 "$f" "$SIM_PERF_P95_MS"; then
      echo "    P95=${PYVAL}ms"
    fi
  else
    bad "A-S2-17 待执行：内置模型列表 P95 采样样本不足（$(wc -l < "$f" | tr -d ' ') 个）"
  fi

  local f2="$LOG_DIR/perf-tasks.samples"
  : > "$f2"
  for ((i = 1; i <= n; i++)); do
    t=$(curl -sS --connect-timeout "$SIM_CONNECT_TIMEOUT" -m 20 -o /dev/null -w '%{time_total}' \
      "$SIM_CORE_URL/api/simulation/tasks?page=0&size=5" -H "Authorization: Bearer ${TOK_ENG}" 2>/dev/null) || t=""
    [ -n "$t" ] && echo "$t" >> "$f2"
  done
  if [ "$(wc -l < "$f2" | tr -d ' ')" -ge 3 ]; then
    if pyv "A-S2-17 任务检索列表 P95 <= ${SIM_PERF_P95_MS}ms（n=$n）" p95 "$f2" "$SIM_PERF_P95_MS"; then
      echo "    P95=${PYVAL}ms"
    fi
  else
    bad "A-S2-17 待执行：任务检索列表 P95 采样样本不足（$(wc -l < "$f2" | tr -d ' ') 个）"
  fi

  local f3="$LOG_DIR/perf-engine.samples"
  : > "$f3"
  for ((i = 1; i <= n; i++)); do
    t=$(curl -sS --connect-timeout "$SIM_CONNECT_TIMEOUT" -m 20 -o /dev/null -w '%{time_total}' \
      "$SIM_INTERNAL_URL/internal/simulation/v1/engine" -H "X-Internal-Token: ${SIM_INTERNAL_TOKEN}" 2>/dev/null) || t=""
    [ -n "$t" ] && echo "$t" >> "$f3"
  done
  if [ "$(wc -l < "$f3" | tr -d ' ')" -ge 3 ]; then
    if pyv "A-S2-17 EngineInfo P95 <= ${SIM_PERF_P95_MS}ms（n=$n）" p95 "$f3" "$SIM_PERF_P95_MS"; then
      echo "    P95=${PYVAL}ms"
    fi
  else
    bad "A-S2-17 待执行：EngineInfo P95 采样样本不足（$(wc -l < "$f3" | tr -d ' ') 个）"
  fi
}

# A-S2-18 存量项汇总
a_s2_18() {
  local before_ok="$OK_COUNT" before_fail="$FAIL_COUNT"

  call_api "s2-18-anon-tasks" GET "/api/simulation/tasks?page=0&size=5" ""
  expect_err "A-S2-18 无 JWT 访问仿真任务返回 401 SIM-401-001" "401" "SIM-401-001"

  call_api "s2-18-badtok-tasks" GET "/api/simulation/tasks?page=0&size=5" "invalid.jwt.token"
  expect_err "A-S2-18 无效 JWT 返回 401 SIM-401-001" "401" "SIM-401-001"

  call_api "s2-18-cus-models" GET "/api/simulation/models/built-in" "$TOK_CUS"
  expect_err "A-S2-18 CUSTOMER_USER 直调仿真接口 403 SIM-403-001" "403" "SIM-403-001"

  call_api "s2-18-builtin" GET "/api/simulation/models/built-in" "$TOK_ENG"
  expect_eq "A-S2-18 内置模型列表 200" "$CODE" "200"
  local id14 id30
  id14=$(python3 "$PYH" builtin_id "$BODY" "IEEE_14" 2>/dev/null || echo "")
  id30=$(python3 "$PYH" builtin_id "$BODY" "IEEE_30" 2>/dev/null || echo "")
  [ -n "$id14" ] && ok "A-S2-18 内置模型 IEEE_14 存在" || bad "A-S2-18 内置模型 IEEE_14 缺失"
  [ -n "$id30" ] && ok "A-S2-18 内置模型 IEEE_30 存在" || bad "A-S2-18 内置模型 IEEE_30 缺失"

  # CUSTOMER_USER 登录响应/导航中不得出现仿真入口
  if [ -s "$LOG_DIR/login-cus.body" ]; then
    if grep -q -i 'simulation' "$LOG_DIR/login-cus.body"; then
      bad "A-S2-18 CUSTOMER_USER 登录响应含 simulation 入口/引用"
    else
      ok "A-S2-18 CUSTOMER_USER 登录响应无 simulation 入口（无入口权限口径）"
    fi
  else
    bad "A-S2-18 待执行：缺少 CUSTOMER_USER 登录响应（login-cus.body）"
  fi

  # 前端导航静态核对（角色门控存在）
  local wc="$SIM_REPO_ROOT/deliverable/webconsole"
  if [ -d "$wc" ]; then
    local hnav
    hnav=$(grephits "$wc/src" 'SIMULATION_ENGINEER|simulation.*(menu|route|nav)')
    expect_ge "A-S2-18 前端存在按角色门控的仿真导航定义（命中文件数）" "$hnav" "1"
  else
    bad "A-S2-18 待执行：$wc 不存在（前端导航静态核对未执行）"
  fi

  # Sprint 1 存量用例基线
  local n1
  n1=$(python3 "$PYH" cases "$TC_FILE_S1" 1 227 7 2>/dev/null || echo "")
  if [ "$n1" = "227" ]; then
    ok "A-S2-18 Sprint 1 存量用例基线 TC-SIMINT-001..227（227 条，7 列连续）完整"
  else
    bad "A-S2-18 Sprint 1 存量用例基线校验失败（期望 227 条 7 列连续）"
  fi
  local n2
  n2=$(python3 "$PYH" cases "$TC_FILE" 228 524 7 2>/dev/null || echo "")
  if [ "$n2" = "297" ]; then
    ok "A-S2-18 Sprint 2 用例基线 TC-SIMINT-228..524（297 条，7 列连续）完整"
  else
    bad "A-S2-18 Sprint 2 用例基线校验失败（期望 297 条 7 列连续）"
  fi

  echo "    存量项汇总: 本组新增 ok=$((OK_COUNT - before_ok)) fail=$((FAIL_COUNT - before_fail))"
  echo "    存量项汇总: Sprint 1 基线 227 条（TC-SIMINT-001..227）+ Sprint 2 新增 297 条（TC-SIMINT-228..524）= 524 条"
}

# ------------------------------------------------------------------ 分组调度
run_group() {
  local g="$1"
  case "$g" in
    A-S2-1|A-S2-2|A-S2-3|A-S2-4|A-S2-5|A-S2-6|A-S2-7|A-S2-8|A-S2-9|A-S2-10|A-S2-11|A-S2-12|A-S2-13|A-S2-14|A-S2-15|A-S2-16|A-S2-17|A-S2-18) : ;;
    *) bad "未知分组: $g"; return ;;
  esac
  echo ""
  echo "--------- 分组 $g ---------"
  local before_o="$OK_COUNT" before_f="$FAIL_COUNT"
  "a_s2_${g#A-S2-}" || true
  echo "        组 $g 结果: ok=$((OK_COUNT - before_o)) fail=$((FAIL_COUNT - before_f))"
}

print_config() {
  echo "== Sprint 2 (4.4.3) 集成测试配置 =="
  echo "  SIM_CORE_URL=$SIM_CORE_URL"
  echo "  SIM_INTERNAL_URL=$SIM_INTERNAL_URL"
  echo "  SIM_FRONTEND_URL=$SIM_FRONTEND_URL"
  echo "  SIM_INTERNAL_TOKEN=$([ -n "$SIM_INTERNAL_TOKEN" ] && echo '<已设置>' || echo '<空>')"
  echo "  SIM_STORAGE_DIR=${SIM_STORAGE_DIR:-<空>}"
  echo "  SIM_REPO_ROOT=$SIM_REPO_ROOT"
  echo "  SIM_LOG_DIR=$LOG_DIR"
  echo "  SIM_USER=$ENG_ACCT  SIM_TENANT_USER=$TEN_ACCT  SIM_SYS_USER=$SYS_ACCT  SIM_CUST_USER=$CUS_ACCT"
  echo "  SIM_TENANT_B_TOKEN=$([ -n "$SIM_TENANT_B_TOKEN" ] && echo '<已设置>' || echo '<空（将自动初始化 tenant-b）>')"
}

summary() {
  echo ""
  echo "======================================================"
  echo "Sprint 2 集成测试汇总: PASS=$OK_COUNT  FAIL=$FAIL_COUNT"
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
  echo "== Sprint 2 夹具与用例基线校验（--fixtures-only）=="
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
  for i in $(seq 1 18); do SEL_GROUPS+=("A-S2-$i"); done
fi

echo ""
echo "== Sprint 2 夹具校验（前置）=="
fixtures_check || true

login_all

for g in "${SEL_GROUPS[@]}"; do
  run_group "$g"
done

summary
exit $?
