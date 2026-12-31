#!/usr/bin/env python3
"""Sprint 4 (4.4.5) Track A integration/security checks (python3 stdlib only).

Modes:
  --fixtures-only        Offline self-check of fixtures, static TC library, script hygiene.
  --topology <json>      Validate host-exported `docker compose config --format json`
                         (only whitelisted fields are read). Exit 0 pass, 1 contract gap.
  --live                 Execute live assertions against SC_BASE_URL (gateway).
                         Missing env vars produce explicit BLOCKED and non-zero exit.

Honesty: never fabricates results; unreachable endpoints are FAIL (not PASS/BLOCKED).
"""
from __future__ import annotations

import argparse
import concurrent.futures
import datetime
import hashlib
import json
import os
import re
import shlex
import subprocess
import sys
import threading
import time
import urllib.error
import urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
FIX_DIR = os.path.join(HERE, "fixtures-sprint4")
TC_FILE = os.path.join(HERE, "test-cases-sprint4.md")
APP_SERVICES = ("gateway", "core", "webconsole", "simulation-service")
REQUIRED_SERVICES = ("gateway", "core", "webconsole", "simulation-service", "sim-redis")
TC_IDS = ["TC-CLINT-%04d" % i for i in range(1, 8)]
BANNED_TC_RE = re.compile(r"(待红灯|待执行|已通过|未通过|已执行|PASS|FAIL)")
WHITELIST_FIELDS = ("image", "deploy", "ports", "environment", "volumes", "container_name", "command")

RESULT_LOCK = threading.Lock()


def out(msg: str = "") -> None:
    print(msg, flush=True)


def parse_sim_replicas(default: int = 2):
    """Read SIM_REPLICAS scale target: default strictly 2, explicit must be a positive integer."""
    for name in ("SIM_REPLICAS", "SC_SIM_REPLICAS"):
        raw = os.environ.get(name)
        if raw is None:
            continue
        val = raw.strip()
        if not re.fullmatch(r"[1-9][0-9]*", val):
            return None, "%s 必须为正整数，当前值=%r" % (name, raw)
        return int(val), None
    return default, None


class Checker:
    def __init__(self) -> None:
        self.items = []  # (tc_id, name, verdict, detail)
        self.failed = 0
        self.ok = 0

    def record(self, tc_id: str, name: str, ok: bool, detail: str) -> None:
        verdict = "PASS" if ok else "FAIL"
        if ok:
            self.ok += 1
        else:
            self.failed += 1
        self.items.append({"tc": tc_id, "assertion": name, "verdict": verdict, "detail": detail})
        out("[%s] %s %s -- %s" % (verdict, tc_id, name, detail))

    def blocked(self, tc_id: str, name: str, detail: str) -> None:
        self.items.append({"tc": tc_id, "assertion": name, "verdict": "BLOCKED", "detail": detail})
        out("[BLOCKED] %s %s -- %s" % (tc_id, name, detail))


# ---------------------------------------------------------------- topology
def _as_list(v):
    if v is None:
        return []
    if isinstance(v, list):
        return v
    return [v]


def _published_ports(port_entries, expose_entries=None):
    pubs = []
    for p in _as_list(port_entries):
        if isinstance(p, dict):
            pub = p.get("published")
            if pub is not None and str(pub) != "":
                pubs.append(str(pub))
            elif p.get("mode") == "host":
                pubs.append(str(p.get("target")))
        elif isinstance(p, str):
            # "28200:80" / "127.0.0.1:28200:80/tcp" / "80"
            left = p.split("/")[0]
            parts = left.split(":")
            if len(parts) >= 2:
                pubs.append(parts[-2] if len(parts) >= 3 and not parts[-2].isdigit() is False else parts[-2])
    return pubs


def _image_tag(image: str):
    if not image:
        return None, "missing"
    img = image.split("@")[0]
    last = img.rsplit("/", 1)[-1]
    if ":" in last:
        return last.rsplit(":", 1)[1], image
    return None, image


def _is_bind_volume(v) -> bool:
    if isinstance(v, dict):
        vtype = str(v.get("type", "")).lower()
        source = str(v.get("source", ""))
        if vtype == "bind":
            return True
        if source.startswith("/") or source.startswith(".") or source.startswith("~"):
            return True
        return False
    if isinstance(v, str):
        first = v.split(":", 1)[0]
        return first.startswith("/") or first.startswith(".") or first.startswith("~")
    return False


def _has_aof(redis_svc: dict) -> bool:
    cmd = redis_svc.get("command")
    tokens = []
    if isinstance(cmd, list):
        tokens = [str(t).lower() for t in cmd]
    elif isinstance(cmd, str):
        tokens = re.split(r"\s+", cmd.lower())
    joined = " ".join(tokens)
    if "appendonly" in joined:
        for i, t in enumerate(tokens):
            if t == "--appendonly=yes" or t == "appendonly=yes":
                return True
            if t in ("--appendonly", "appendonly") and i + 1 < len(tokens) and tokens[i + 1] == "yes":
                return True
    if "appendonly yes" in joined:
        return True
    env = _as_list(redis_svc.get("environment"))
    for e in env:
        if isinstance(e, str) and re.match(r"^REDIS_APPENDONLY=yes$", e.strip(), re.I):
            return True
        if isinstance(e, dict) and str(e.get("REDIS_APPENDONLY", "")).lower() == "yes":
            return True
    return False


def validate_topology(path: str, sim_replicas=None) -> int:
    chk = Checker()
    if sim_replicas is None:
        sim_replicas, rep_err = parse_sim_replicas()
        if rep_err:
            out("[FAIL] 参数错误: %s" % rep_err)
            return 2
    try:
        with open(path, encoding="utf-8") as fh:
            raw = json.load(fh)
    except Exception as exc:  # noqa: BLE001
        out("[FAIL] TC-CLINT-0001..0003 topology JSON unreadable: %s (%s)" % (path, exc))
        return 1
    services = raw.get("services") if isinstance(raw, dict) else None
    if not isinstance(services, dict):
        out("[FAIL] TC-CLINT-0001 --topology JSON 缺少 services 对象: %s" % path)
        return 1
    # Whitelist projection only (never inspect other keys).
    svc = {}
    for name, body in services.items():
        if not isinstance(body, dict):
            continue
        svc[name] = {k: body.get(k) for k in WHITELIST_FIELDS if k in body}

    missing = [s for s in REQUIRED_SERVICES if s not in svc]
    legacy_sim = sorted(s for s in svc if re.match(r"^simulation-service-\d+$", s))
    if missing or legacy_sim:
        out("预期缺失（4.4.4 基线拓扑契约缺口）:")
        if "gateway" in missing:
            out("  - missing service 'gateway' : 唯一业务入口 :28200 缺失 -> 预期缺失 TC-CLINT-0001, TC-CLINT-0002, TC-CLINT-0004")
        if "sim-redis" in missing:
            out("  - missing service 'sim-redis' : Redis AOF 共享状态缺失 -> 预期缺失 TC-CLINT-0003, TC-CLINT-0006, TC-CLINT-0007")
        for s in missing:
            if s not in ("gateway", "sim-redis"):
                out("  - missing service '%s' -> 预期缺失 TC-CLINT-0001..0004" % s)
        if legacy_sim:
            out("  - legacy split services %s : 未使用单服务名 simulation-service + deploy.replicas -> 预期缺失 TC-CLINT-0003" % ", ".join(legacy_sim))
        # Also record per-TC failure lines for clarity.
        chk.record("TC-CLINT-0001", "gateway 唯一业务入口 :28200", False, "missing services=%s" % missing)
        chk.record("TC-CLINT-0002", "core/webconsole deploy.replicas", False, "gateway/core replicas 契约不完整")
        chk.record("TC-CLINT-0003", "simulation-service 单服务 replicas 与 sim-redis AOF", False,
                   "missing=%s legacy=%s" % (missing, legacy_sim))
        out("RESULT: FAIL (exit 1) -- topology contract gap, expected for 4.4.4 baseline")
        return 1

    # TC-CLINT-0001: gateway is sole external business entry on 28200.
    gw = svc["gateway"]
    gw_ports = _published_ports(gw.get("ports"))
    chk.record("TC-CLINT-0001", "gateway 发布宿主端口 28200", "28200" in gw_ports, "gateway published=%s" % gw_ports)
    other_pub = {}
    for name, body in svc.items():
        if name == "gateway":
            continue
        pubs = _published_ports(body.get("ports"))
        if pubs:
            other_pub[name] = pubs
    chk.record("TC-CLINT-0001", "其他服务无宿主发布端口（无 simulation-service 旁路）",
               len(other_pub) == 0, "published_others=%s" % other_pub)
    gateway_routes_sim = False
    gw_env = " ".join(str(x) for x in _as_list(gw.get("environment")))
    if re.search(r"(proxy_pass|upstream)[^\n]*simulation", gw_env, re.I):
        gateway_routes_sim = True
    chk.record("TC-CLINT-0001", "gateway environment 无 simulation 旁路线索",
               not gateway_routes_sim, "gateway env scanned")

    # TC-CLINT-0002: core/webconsole remain strictly 2 replicas.
    def replicas(name):
        dep = svc[name].get("deploy") or {}
        return dep.get("replicas") if isinstance(dep, dict) else None

    chk.record("TC-CLINT-0002", "core deploy.replicas == 2", replicas("core") == 2,
               "core.replicas=%s" % replicas("core"))
    chk.record("TC-CLINT-0002", "webconsole deploy.replicas == 2", replicas("webconsole") == 2,
               "webconsole.replicas=%s" % replicas("webconsole"))

    # TC-CLINT-0003: single simulation-service with replicas == SIM_REPLICAS target, sim-redis AOF, no bind mounts, pinned images.
    sim_rep = replicas("simulation-service")
    chk.record("TC-CLINT-0003", "simulation-service 单服务名且 deploy.replicas == %d（SIM_REPLICAS 目标）" % sim_replicas,
               sim_rep == sim_replicas and not legacy_sim,
               "expected=%d simulation-service.replicas=%s legacy=%s" % (sim_replicas, sim_rep, legacy_sim))
    redis = svc["sim-redis"]
    chk.record("TC-CLINT-0003", "sim-redis AOF appendonly yes", _has_aof(redis),
               "command=%r env_appendonly=%s" % (redis.get("command"), bool(re.search("appendonly", str(redis.get("environment")), re.I))))
    bind_hits = {}
    for name in APP_SERVICES:
        binds = [v for v in _as_list(svc[name].get("volumes")) if _is_bind_volume(v)]
        if binds:
            bind_hits[name] = binds
    chk.record("TC-CLINT-0003", "core/webconsole/simulation-service/gateway 无共享 bind 挂载",
               len(bind_hits) == 0, "bind_mounts=%s" % bind_hits)

    latest = []
    wrong_tag = []
    for name, body in svc.items():
        tag, image = _image_tag(body.get("image") or "")
        if tag is None or tag == "latest":
            latest.append("%s=%s" % (name, image))
    for name in APP_SERVICES:
        tag, image = _image_tag(svc[name].get("image") or "")
        if tag != "4.4.5":
            wrong_tag.append("%s=%s" % (name, image))
    chk.record("TC-CLINT-0003", "全拓扑镜像固定非 latest", len(latest) == 0, "latest_or_untagged=%s" % latest)
    chk.record("TC-CLINT-0003", "gateway/core/webconsole/simulation-service 镜像 Tag=4.4.5",
               len(wrong_tag) == 0, "wrong_tag=%s" % wrong_tag)

    # simulation-service dependency hygiene clues from env/command (static topology only).
    sim_blob = " ".join(str(x) for x in _as_list(svc["simulation-service"].get("environment")) + _as_list(svc["simulation-service"].get("command")))
    db_clue = bool(re.search(r"(postgres|postgresql|cassandra|groovy|jdbc:)", sim_blob, re.I))
    chk.record("TC-CLINT-0003", "simulation-service 配置无 PostgreSQL/Cassandra/Groovy 线索",
               not db_clue, "env/command scanned")

    if chk.failed:
        out("RESULT: FAIL (exit 1) -- topology assertions failed: %d" % chk.failed)
        return 1
    out("RESULT: PASS (exit 0) -- topology satisfies 4.4.5 Track A contract")
    return 0


# ---------------------------------------------------------------- fixtures-only
def fixtures_only() -> int:
    chk = Checker()
    # 1) manifest + sha256/size
    manifest_path = os.path.join(FIX_DIR, "manifest.json")
    try:
        with open(manifest_path, encoding="utf-8") as fh:
            manifest = json.load(fh)
    except Exception as exc:  # noqa: BLE001
        chk.record("TC-CLINT-0003", "manifest.json 可解析", False, str(exc))
        out("RESULT: FAIL (exit 1)")
        return 1
    files = manifest.get("files") or []
    listed = {f.get("file") for f in files}
    actual = {f for f in os.listdir(FIX_DIR) if f != "manifest.json"}
    chk.record("TC-CLINT-0003", "夹具清单与目录一致", listed == actual,
               "listed=%d actual=%d missing=%s extra=%s" % (len(listed), len(actual), sorted(listed - actual), sorted(actual - listed)))
    for entry in files:
        p = os.path.join(FIX_DIR, str(entry.get("file", "")))
        try:
            data = open(p, "rb").read()
        except OSError as exc:
            chk.record("TC-CLINT-0003", "夹具可读 %s" % entry.get("file"), False, str(exc))
            continue
        sha = hashlib.sha256(data).hexdigest()
        ok = sha == entry.get("sha256") and len(data) == entry.get("sizeBytes")
        chk.record("TC-CLINT-0003", "夹具哈希/大小 %s" % entry.get("file"), ok,
                   "sha256=%s size=%d" % (sha[:12] + "...", len(data)))

    # 2) TC library purity, 7 columns, sequential unique IDs, global uniqueness
    try:
        tc_text = open(TC_FILE, encoding="utf-8").read()
    except OSError as exc:
        chk.record("TC-CLINT-0001", "test-cases-sprint4.md 可读", False, str(exc))
        out("RESULT: FAIL (exit 1)")
        return 1
    rows = []
    bad_rows = []
    for line in tc_text.splitlines():
        s = line.strip()
        if s.startswith("| TC-CLINT-"):
            cols = [c.strip() for c in s.strip("|").split("|")]
            if len(cols) != 7:
                bad_rows.append((cols[0] if cols else "?", len(cols)))
            rows.append(cols)
    ids = [r[0] for r in rows]
    chk.record("TC-CLINT-0001", "用例表 7 列标准格式", len(bad_rows) == 0 and len(rows) > 0,
               "rows=%d bad_cols=%s" % (len(rows), bad_rows))
    chk.record("TC-CLINT-0001", "TC ID 连续 TC-CLINT-0001..0007", ids == TC_IDS, "ids=%s" % ids)
    other_ids = set()
    for fn in os.listdir(HERE):
        if fn.startswith("test-cases-") and fn.endswith(".md") and fn != os.path.basename(TC_FILE):
            try:
                txt = open(os.path.join(HERE, fn), encoding="utf-8").read()
            except OSError:
                continue
            other_ids.update(re.findall(r"TC-[A-Z0-9]+-\d+", txt))
    dup = sorted(set(ids) & other_ids)
    chk.record("TC-CLINT-0001", "与 Sprint 1~3 用例编号零重复", len(dup) == 0, "dups=%s" % dup)
    banned_hits = []
    for i, line in enumerate(tc_text.splitlines(), 1):
        if BANNED_TC_RE.search(line):
            banned_hits.append(i)
    chk.record("TC-CLINT-0001", "静态用例库无瞬时执行状态标记", len(banned_hits) == 0, "hit_lines=%s" % banned_hits)
    chk.record("TC-CLINT-0001", "用例表含 UC 追溯矩阵且每 TC 回链",
               "UC (MF/AF) × TC" in tc_text and all(t in tc_text.split("UC (MF/AF) × TC")[-1] for t in TC_IDS) and "Covered" in tc_text,
               "matrix section present")
    # every matrix path row covered
    matrix_ok = True
    for line in tc_text.splitlines():
        s = line.strip()
        if s.startswith("| UC-"):
            cols = [c.strip() for c in s.strip("|").split("|")]
            if len(cols) >= 7 and (cols[4] not in ("Covered", "Gap", "Blocked") or not cols[3]):
                matrix_ok = False
    chk.record("TC-CLINT-0001", "追溯矩阵覆盖状态枚举合法且 TC 非空", matrix_ok, "rows checked")

    # 3) LF-only hygiene for owned files
    targets = [TC_FILE, os.path.join(HERE, "run-sprint4.sh"), os.path.abspath(__file__)]
    targets += [os.path.join(FIX_DIR, f) for f in os.listdir(FIX_DIR) if f.endswith(".json")]
    cr_hits = [os.path.basename(t) for t in targets if os.path.isfile(t) and b"\r" in open(t, "rb").read()]
    chk.record("TC-CLINT-0003", "本轨脚本/用例/夹具纯 LF", len(cr_hits) == 0, "cr_files=%s" % cr_hits)

    # 4) offline topology self-check: 4.4.5 passes, 4.4.4 gaps exit 1
    probes = json.load(open(os.path.join(FIX_DIR, "cross-core-probes.json"), encoding="utf-8"))
    conc = probes.get("concurrency", {})
    chk.record("TC-CLINT-0006", "容量基线 2 副本=24、3 副本=36",
               conc.get("defaultSimulationReplicas", 0) * conc.get("expectedCapacityPerReplica", 0) == 24
               and conc.get("threeReplicaCapacity") == 36,
               "2replica=%s 3replica=%s" % (conc.get("defaultSimulationReplicas", 0) * conc.get("expectedCapacityPerReplica", 0),
                                            conc.get("threeReplicaCapacity")))
    target_path = os.path.join(FIX_DIR, "cluster-topology-4.4.5.json")
    base_path = os.path.join(FIX_DIR, "cluster-topology-4.4.4.json")
    # run validators quietly by capturing stdout
    import io
    import contextlib
    buf = io.StringIO()
    with contextlib.redirect_stdout(buf):
        rc_target = validate_topology(target_path, 2)
    chk.record("TC-CLINT-0001", "4.4.5 目标拓扑夹具通过拓扑契约", rc_target == 0, "validate_topology rc=%d" % rc_target)
    buf2 = io.StringIO()
    with contextlib.redirect_stdout(buf2):
        rc_base = validate_topology(base_path, 2)
    base_out = buf2.getvalue()
    ok_base = rc_base == 1 and "gateway" in base_out and "sim-redis" in base_out and "TC-CLINT-" in base_out
    chk.record("TC-CLINT-0001", "4.4.4 基线拓扑夹具明确输出预期缺失与 TC ID", ok_base, "rc=%d missing_reported" % rc_base)

    # 5) no :latest in fixtures
    latest_hits = []
    for fn in os.listdir(FIX_DIR):
        if fn.endswith(".json"):
            txt = open(os.path.join(FIX_DIR, fn), encoding="utf-8").read()
            if re.search(r'"[^"]*:latest"', txt):
                latest_hits.append(fn)
    chk.record("TC-CLINT-0003", "夹具拓扑无 :latest 镜像", len(latest_hits) == 0, "hits=%s" % latest_hits)

    out("")
    out("夹具自检汇总: PASS=%d FAIL=%d" % (chk.ok, chk.failed))
    if chk.failed == 0:
        out("RESULT: PASS (exit 0)")
        return 0
    out("RESULT: FAIL (exit 1)")
    return 1


# ---------------------------------------------------------------- live
class Live:
    def __init__(self, base_url: str, evidence_dir: str) -> None:
        self.base = base_url.rstrip("/")
        self.evidence = evidence_dir
        os.makedirs(self.evidence, exist_ok=True)
        self.chk = Checker()
        self.tracked_ids = set()
        self.probes = json.load(open(os.path.join(FIX_DIR, "cross-core-probes.json"), encoding="utf-8"))
        self.token = os.environ.get("SC_TOKEN", "")
        self.admin_token = os.environ.get("SC_ADMIN_TOKEN", "")
        self.customer_token = os.environ.get("SC_CUSTOMER_TOKEN", "")
        self.tenant_b_token = os.environ.get("SC_TENANT_B_TOKEN", "")
        self.model_id = os.environ.get("SC_MODEL_ID", "")
        self.eng_user_id = os.environ.get("SC_ENG_USER_ID", "")
        self.cross_task_id = os.environ.get("SC_CROSS_TENANT_TASK_ID", "")
        self.timeout = float(os.environ.get("SC_HTTP_TIMEOUT", "15"))
        self.connect_timeout = float(os.environ.get("SC_CONNECT_TIMEOUT", "3"))

    def req(self, method: str, path: str, token: str = "", body=None, headers=None):
        url = self.base + path
        hdrs = {"Accept": "application/json"}
        if token:
            hdrs["Authorization"] = "Bearer " + token
        if headers:
            hdrs.update(headers)
        data = None
        if isinstance(body, (bytes, bytearray)):
            data = bytes(body)
        elif body is not None:
            data = json.dumps(body).encode("utf-8")
            hdrs.setdefault("Content-Type", "application/json")
        r = urllib.request.Request(url, data=data, headers=hdrs, method=method)
        t0 = time.time()
        try:
            with urllib.request.urlopen(r, timeout=self.timeout) as resp:
                raw = resp.read()
                return resp.status, dict(resp.headers.items()), raw.decode("utf-8", "replace"), time.time() - t0
        except urllib.error.HTTPError as he:
            raw = he.read()
            return he.code, dict(he.headers.items()), raw.decode("utf-8", "replace"), time.time() - t0
        except Exception as exc:  # noqa: BLE001
            return None, {}, "NETWORK_ERROR: %s" % exc, time.time() - t0

    @staticmethod
    def header(headers: dict, name: str):
        for k, v in headers.items():
            if k.lower() == name.lower():
                return v
        return None

    @staticmethod
    def errcode(body: str) -> str:
        try:
            d = json.loads(body)
        except Exception:  # noqa: BLE001
            return ""
        return str(d.get("simulationErrorCode") or d.get("code") or "")

    @staticmethod
    def _tamper_jwt(token: str) -> str:
        """Tamper the FIRST character of the signature segment (deterministically different).

        The last base64url character of a signature can encode only padding bits, so it is
        replaced only on the leading character of segment 3 where real data bits change.
        """
        parts = token.split(".")
        if len(parts) != 3 or not parts[2]:
            return ""
        sig = parts[2]
        repl = "A" if sig[0] != "A" else "B"
        return "%s.%s.%s%s" % (parts[0], parts[1], repl, sig[1:])

    @staticmethod
    def _run_host_cmd(cmd: str):
        """Run exactly the host-injected command (shlex.split + subprocess.run, no shell)."""
        argv = shlex.split(cmd)
        if not argv:
            return None, "empty argv"
        try:
            cp = subprocess.run(argv, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                                text=True, timeout=180)
            return cp.returncode, (cp.stdout or "").strip()[-400:]
        except Exception as exc:  # noqa: BLE001
            return None, repr(exc)

    def drain_task_ids(self, ids, timeout):
        """Poll each taskId until it reaches a terminal state. Returns (ok, detail)."""
        terminal = {"SUCCEEDED", "FAILED", "TIMEOUT", "CANCELLED"}
        pending = set(str(i) for i in ids)
        t0 = time.time()
        deadline = t0 + float(timeout)
        last_err = None
        statuses = {}
        while True:
            if not pending:
                break
            for tid in sorted(pending):
                st, _, body, _ = self.req("GET", "/api/simulation/tasks/" + tid, self.token)
                if st != 200:
                    last_err = "GET /api/simulation/tasks/%s status=%s" % (tid, st)
                    continue
                try:
                    d = json.loads(body)
                    s = str(d.get("status") or "")
                    pp = d.get("progressPercent")
                except Exception as exc:  # noqa: BLE001
                    last_err = "task %s body parse error: %r" % (tid, exc)
                    continue
                statuses[tid] = s
                try:
                    if pp is not None and not (0 <= int(pp) <= 100):
                        last_err = "task %s progressPercent=%r out of [0,100]" % (tid, pp)
                except (TypeError, ValueError):
                    last_err = "task %s progressPercent=%r not numeric" % (tid, pp)
                if s in terminal:
                    pending.discard(tid)
            if not pending or time.time() >= deadline:
                break
            time.sleep(1.0)
        elapsed = time.time() - t0
        counts = {}
        for s in statuses.values():
            counts[s] = counts.get(s, 0) + 1
        ok = not pending and last_err is None
        detail = ("elapsed=%.1fs ids=%d terminal=%d pending=%d nonterminal=%s statusCounts=%s last_err=%s"
                  % (elapsed, len(ids), sum(1 for v in statuses.values() if v in terminal), len(pending),
                     sorted(pending)[:5], counts, last_err))
        return ok, detail

    def task_payload(self, name: str, invalid: bool = False):
        params = self.probes["loadFlowParametersInvalid"] if invalid else self.probes["loadFlowParameters"]
        return {
            "name": name,
            "taskType": "LOAD_FLOW",
            "modelId": self.model_id,
            "parameters": dict(params),
        }

    def save(self, name: str, content: str) -> str:
        safe = re.sub(r"[^A-Za-z0-9_.-]", "_", name)
        p = os.path.join(self.evidence, safe)
        with open(p, "w", encoding="utf-8") as fh:
            fh.write(content)
        return p

    # Each scenario returns list of missing env names; blocks if any.
    def require(self, tc: str, env_names) -> bool:
        missing = [n for n in env_names if not os.environ.get(n)]
        if missing:
            self.chk.blocked(tc, "required env missing", ", ".join(missing))
            return False
        return True

    def has_leak(self, headers: dict, body: str) -> bool:
        hdr_blob = " ".join("%s: %s" % (k, v) for k, v in headers.items())
        if re.search(r"X-Internal-Token\s*[:=]", hdr_blob, re.I):
            return True
        if "Bearer eyJ" in body:
            return True
        if re.search(r"password[\"']?\s*[:=]\s*[\"'][^\"']+", body):
            return True
        return False

    def tc_0001(self):
        tc = "TC-CLINT-0001"
        if not self.require(tc, ["SC_TOKEN"]):
            return
        expected_cores = int(os.environ.get("SC_EXPECTED_CORES", "2"))
        fake = self.probes["fakeHeaders"]
        sentinel = self.probes["forgedUpstreamSentinel"]
        poll_n = int(self.probes["concurrency"]["crossCorePollRequests"])

        # Phase A -- normal operation BEFORE any stop: gateway + real core observed via X-SC-Upstream.
        st_root, _, _, _ = self.req("GET", "/")
        self.chk.record(tc, "正常期 网关根路径 GET / 返回 200", st_root == 200, "status=%s" % st_root)
        st_n, hd_n, body_n, _ = self.req("GET", "/api/simulation/models/built-in", self.token, headers=dict(fake))
        up_n = self.header(hd_n, "X-SC-Upstream")
        self.chk.record(tc, "正常期 经网关 /api 返回 200 且含真实 X-SC-Upstream（非客户端伪造值）",
                       st_n == 200 and bool(up_n) and up_n != sentinel,
                       "status=%s upstream=%s forged_sentinel=%s" % (st_n, up_n, sentinel))
        self.chk.record(tc, "正常期 响应头/体无内部令牌/令牌/Cookie 泄露",
                       not self.has_leak(hd_n, body_n) and self.header(hd_n, "Set-Cookie") is None,
                       "leak_check")
        normal_ups = set()
        if up_n and up_n != sentinel:
            normal_ups.add(up_n)
        for _ in range(max(0, poll_n - 1)):
            if len(normal_ups) >= expected_cores:
                break
            st_i, hd_i, _, _ = self.req("GET", "/api/simulation/models/built-in", self.token)
            u = self.header(hd_i, "X-SC-Upstream")
            if st_i == 200 and u and u != sentinel:
                normal_ups.add(u)
        self.chk.record(tc, "正常期 X-SC-Upstream 去重 >= %d（故障注入前 core 实例在线）" % expected_cores,
                       len(normal_ups) >= expected_cores, "distinct=%s" % sorted(normal_ups))
        self.save("tc-0001-normal.json", json.dumps({"rootStatus": st_root, "apiStatus": st_n,
                                                    "normalUpstreams": sorted(normal_ups)}))

        # Phase B -- host-driven full core outage. Only the host-injected commands are executed.
        stop_cmd = (os.environ.get("SC_CORE_STOP_CMD") or "").strip()
        start_cmd = (os.environ.get("SC_CORE_START_CMD") or "").strip()
        if not stop_cmd or not start_cmd:
            missing = [n for n, v in (("SC_CORE_STOP_CMD", stop_cmd), ("SC_CORE_START_CMD", start_cmd)) if not v]
            self.chk.blocked(tc, "全停 core 故障注入", "宿主未注入停启命令，missing=%s" % ",".join(missing))
            return
        try:
            stop_rc, stop_out = self._run_host_cmd(stop_cmd)
            self.chk.record(tc, "宿主停止命令 SC_CORE_STOP_CMD 执行成功", stop_rc == 0,
                           "exit=%s out=%s" % (stop_rc, stop_out[:160]))
            if stop_rc == 0:
                settle = float(os.environ.get("SC_FAULT_SETTLE_SECONDS", "30"))
                t_end = time.time() + settle
                req_body = self.task_payload("clint-0001-core-down")
                submit_res = None
                while True:
                    st_f, hd_f, body_f, elapsed = self.req("POST", "/api/simulation/tasks", self.token, body=req_body)
                    ec_f = self.errcode(body_f)
                    up_f = self.header(hd_f, "X-SC-Upstream")
                    submit_res = (st_f, hd_f, body_f, elapsed, ec_f, up_f)
                    if st_f == 503 or time.time() >= t_end:
                        break
                    time.sleep(1.0)
                st_f, hd_f, body_f, elapsed, ec_f, up_f = submit_res
                self.chk.record(tc, "全停 core 期 POST /api/simulation/tasks 返回 503 SIM-503-001 且 ≤2s",
                               st_f == 503 and ec_f == "SIM-503-001" and elapsed <= 2.0,
                               "status=%s code=%s elapsed=%.2fs upstream=%s" % (st_f, ec_f, elapsed, up_f))
                self.chk.record(tc, "降级响应体不泄露内网地址/令牌",
                               not re.search(r"(127\.0\.0\.1|10\.\d+\.\d+\.\d+|172\.(1[6-9]|2\d|3[01])\.|192\.168\.|X-Internal-Token)", body_f)
                               and "Bearer " not in body_f, "leak_scan")
                # Real fault evidence from the actual HTTP reply headers of the gateway.
                st_d, hd_d, _, _ = self.req("GET", "/api/simulation/models/built-in", self.token)
                up_d = self.header(hd_d, "X-SC-Upstream")
                self.chk.record(tc, "全停 core 期 GET /api/simulation/models/built-in 非 200（真实故障）",
                               st_d is not None and st_d != 200,
                               "status=%s upstream=%s" % (st_d, up_d))
                self.chk.record(tc, "全停 core 期响应不再由故障前在线 core 承接（X-SC-Upstream 证据）",
                               up_d is None or up_d not in normal_ups,
                               "down_had=%s fault_upstream=%s" % (sorted(normal_ups), up_d))
                self.save("tc-0001-core-down.json", json.dumps({
                    "stopExit": stop_rc, "stopOutput": stop_out[:160],
                    "submitStatus": st_f, "simulationErrorCode": ec_f, "elapsedS": round(elapsed, 3),
                    "submitUpstream": up_f, "getStatus": st_d, "getUpstream": up_d,
                    "normalUpstreams": sorted(normal_ups)}))
        finally:
            # Unconditional restore of cores, then wait (<=90s) for real recovery evidence.
            start_rc, start_out = self._run_host_cmd(start_cmd)
            self.chk.record(tc, "宿主恢复命令 SC_CORE_START_CMD 执行成功", start_rc == 0,
                           "exit=%s out=%s" % (start_rc, start_out[:160]))
            recover_window = float(os.environ.get("SC_CORE_RECOVER_SECONDS", "90"))
            t0 = time.time()
            st_r, up_r = None, None
            while time.time() - t0 <= recover_window:
                st_r, hd_r, _, _ = self.req("GET", "/api/simulation/models/built-in", self.token)
                up_r = self.header(hd_r, "X-SC-Upstream")
                if st_r == 200 and up_r and up_r != sentinel:
                    break
                time.sleep(1.0)
            rec_elapsed = time.time() - t0
            self.chk.record(tc, "恢复后 ≤%ds /api 返回 200 且含真实 X-SC-Upstream" % int(recover_window),
                           st_r == 200 and bool(up_r) and up_r != sentinel,
                           "status=%s upstream=%s elapsed=%.1fs" % (st_r, up_r, rec_elapsed))
            self.save("tc-0001-restore.json", json.dumps({
                "startExit": start_rc, "startOutput": start_out[:160],
                "recoverStatus": st_r, "recoverUpstream": up_r, "recoverElapsedS": round(rec_elapsed, 1)}))

    def tc_0002(self):
        tc = "TC-CLINT-0002"
        if not self.require(tc, ["SC_TOKEN"]):
            return
        n = int(self.probes["concurrency"]["crossCorePollRequests"])
        ups = []
        statuses = []
        forged_ok = True
        fake = self.probes["fakeHeaders"]
        sentinel = self.probes["forgedUpstreamSentinel"]
        for i in range(n):
            hdrs = dict(fake) if i == 0 else None
            st, hd, body, _ = self.req("GET", "/api/simulation/models/built-in", self.token, headers=hdrs)
            statuses.append(st)
            u = self.header(hd, "X-SC-Upstream")
            if u:
                ups.append(u)
            if i == 0 and u == sentinel:
                forged_ok = False
        distinct = sorted(set(ups))
        self.chk.record(tc, "连续 %d 次请求全部 200" % n, all(s == 200 for s in statuses),
                       "statuses=%s" % sorted(set(statuses)))
        expected_cores = int(os.environ.get("SC_EXPECTED_CORES", "2"))
        self.chk.record(tc, "X-SC-Upstream 去重 >= %d 个 core 实例" % expected_cores,
                       len(distinct) >= expected_cores, "distinct=%s" % distinct)
        self.chk.record(tc, "客户端伪造 X-SC-Upstream 被覆盖", forged_ok,
                       "forged_sentinel=%s observed_on_first=%s" % (sentinel, ups[0] if ups else None))
        self.save("tc-0002-upstream.json", json.dumps({"distinctUpstreams": distinct, "requests": n}))

    def tc_0003(self):
        tc = "TC-CLINT-0003"
        topo = os.environ.get("SC_TOPOLOGY", "")
        if not topo:
            self.chk.blocked(tc, "required env missing", "SC_TOPOLOGY")
            return
        expected_rep, rep_err = parse_sim_replicas()
        if rep_err:
            self.chk.record(tc, "SIM_REPLICAS 参数校验", False, rep_err)
            return
        import io
        import contextlib
        buf = io.StringIO()
        with contextlib.redirect_stdout(buf):
            rc = validate_topology(topo, expected_rep)
        detail = buf.getvalue()
        self.save("tc-0003-topology.log", detail)
        self.chk.record(tc, "--topology 校验通过（simulation-service replicas=%d（SIM_REPLICAS 目标）、sim-redis AOF、无 bind、镜像 4.4.5）" % expected_rep,
                       rc == 0, "rc=%d log=%s" % (rc, os.path.join(self.evidence, "tc-0003-topology.log")))

    def tc_0004(self):
        tc = "TC-CLINT-0004"
        if not self.require(tc, ["SC_TOKEN"]):
            return
        expected_cores = int(os.environ.get("SC_EXPECTED_CORES", "2"))
        seen = {}
        for _ in range(int(self.probes["concurrency"]["crossCorePollRequests"])):
            st, hd, body, _ = self.req("GET", "/api/simulation/tasks?page=0&size=1", self.token)
            up = self.header(hd, "X-SC-Upstream") or "unknown"
            seen.setdefault(up, set()).add(st)
            if len(seen) >= expected_cores and all(v == {200} for v in seen.values()):
                break
        self.chk.record(tc, "同一 JWT 在两个 core 实例均返回 200（跨节点会话）",
                       len(seen) >= expected_cores and all(v == {200} for v in seen.values()),
                       "upstream_status=%s" % {k: sorted(v) for k, v in seen.items()})
        tampered = self._tamper_jwt(self.token)
        if tampered:
            st, hd, body, _ = self.req("GET", "/api/simulation/tasks", tampered)
            self.chk.record(tc, "篡改 JWT（签名段首字符换为确定不同字符）返回 401 SIM-401-001",
                           st == 401 and self.errcode(body) == "SIM-401-001",
                           "status=%s code=%s" % (st, self.errcode(body)))
        else:
            st, hd, body = None, {}, ""
            self.chk.record(tc, "篡改 JWT（签名段首字符换为确定不同字符）返回 401 SIM-401-001",
                           False, "SC_TOKEN 非三段式 JWS，无法构造签名段篡改样本")
        st2, hd2, body2, _ = self.req("GET", "/api/simulation/tasks", "")
        self.chk.record(tc, "缺失 JWT 返回 401 SIM-401-001", st2 == 401 and self.errcode(body2) == "SIM-401-001",
                       "status=%s code=%s" % (st2, self.errcode(body2)))
        self.chk.record(tc, "401 响应不回显令牌", self.token not in body and self.token not in body2 and not self.has_leak(hd, body),
                       "redaction_check")
        self.save("tc-0004-jwt.json", json.dumps({"upstream_status": {k: sorted(v) for k, v in seen.items()},
                                                  "tamperedStatus": st, "missingStatus": st2,
                                                  "tamperMode": "signature-first-char"}))

    def tc_0005(self):
        tc = "TC-CLINT-0005"
        need = ["SC_TOKEN", "SC_ADMIN_TOKEN", "SC_CUSTOMER_TOKEN", "SC_TENANT_B_TOKEN",
                "SC_ENG_USER_ID", "SC_CROSS_TENANT_TASK_ID"]
        if not self.require(tc, need):
            return
        st, hd, body, _ = self.req("GET", "/api/simulation/tasks", self.customer_token)
        self.chk.record(tc, "CUSTOMER_USER 直调仿真接口 403 SIM-403-001",
                       st == 403 and self.errcode(body) == "SIM-403-001",
                       "status=%s code=%s" % (st, self.errcode(body)))
        st, hd, body, _ = self.req("GET", "/api/simulation/tasks/" + self.cross_task_id, self.tenant_b_token)
        leak = bool(self.cross_task_id and re.search(r'"id"\s*:\s*"?' + re.escape(self.cross_task_id), body))
        self.chk.record(tc, "跨租户访问返回 403 SIM-403-002 且不泄露任务字段",
                       st == 403 and self.errcode(body) == "SIM-403-002" and not leak,
                       "status=%s code=%s leak=%s" % (st, self.errcode(body), leak))

        # Role management contract: /api/admin/users/{userId}/roles/SIMULATION_ENGINEER
        # DELETE revokes, POST grants. Existing SC_REVOKE_PATH / SC_GRANT_PATH are honoured
        # ({userId} / {uid} placeholders substituted); restore is unconditional in finally.
        role = "SIMULATION_ENGINEER"
        default_role_path = "/api/admin/users/{userId}/roles/" + role

        def role_path(env_name: str) -> str:
            raw = (os.environ.get(env_name) or "").strip()
            tmpl = raw or default_role_path
            return tmpl.replace("{userId}", self.eng_user_id).replace("{uid}", self.eng_user_id)

        revoke_path = role_path("SC_REVOKE_PATH")
        grant_path = role_path("SC_GRANT_PATH")
        st_r, _, body_r, _ = self.req("DELETE", revoke_path, self.admin_token, body=b"")
        self.chk.record(tc, "管理员 DELETE %s 撤销 %s 成功" % (revoke_path, role),
                       st_r in (200, 201, 202, 204),
                       "status=%s code=%s path=%s" % (st_r, self.errcode(body_r), revoke_path))
        denied_seen = {}
        t0 = time.time()
        elapsed = 0.0
        st_g = None
        try:
            deadline = t0 + float(os.environ.get("SC_REVOKE_DEADLINE", "5"))
            while time.time() <= deadline:
                st, hd, body, _ = self.req("GET", "/api/simulation/models/built-in", self.token)
                up = self.header(hd, "X-SC-Upstream") or "unknown"
                denied_seen.setdefault(up, set()).add((st, self.errcode(body)))
                if len(denied_seen) >= int(os.environ.get("SC_EXPECTED_CORES", "2")) and \
                        all(v == {(403, "SIM-403-001")} for v in denied_seen.values()):
                    break
                time.sleep(0.2)
        finally:
            elapsed = time.time() - t0
            st_g, _, body_g, _ = self.req("POST", grant_path, self.admin_token, body=b"")
            self.save("tc-0005-revoke.json", json.dumps({
                "revokeMethod": "DELETE", "revokePath": revoke_path, "revokeStatus": st_r,
                "grantMethod": "POST", "grantPath": grant_path, "grantRestoreStatus": st_g,
                "grantCode": self.errcode(body_g),
                "denied": {k: sorted(list(v)) for k, v in denied_seen.items()},
                "elapsedS": round(elapsed, 2)}, ensure_ascii=False))
        all_denied = len(denied_seen) >= int(os.environ.get("SC_EXPECTED_CORES", "2")) and \
            all(v == {(403, "SIM-403-001")} for v in denied_seen.values())
        self.chk.record(tc, "撤权后两 core ≤5s 返回 403 SIM-403-001", all_denied and elapsed <= 5.0,
                       "denied=%s elapsed=%.2fs" % ({k: sorted(list(v)) for k, v in denied_seen.items()}, elapsed))
        self.chk.record(tc, "角色恢复调用（POST %s）成功" % grant_path, st_g in (200, 201, 202, 204),
                       "status=%s code=%s" % (st_g, self.errcode(body_g)))
        # Restoration propagation window (<=5s) then assert not blocked any more.
        st_r2 = None
        t1 = time.time()
        while time.time() - t1 <= float(os.environ.get("SC_REVOKE_DEADLINE", "5")):
            st_r2, hd2, body2, _ = self.req("GET", "/api/simulation/tasks?page=0&size=1", self.token)
            if st_r2 != 403:
                break
            time.sleep(0.5)
        self.chk.record(tc, "恢复授权后不再被 403 拦截", st_r2 != 403,
                       "status=%s code=%s" % (st_r2, self.errcode(body2 if st_r2 is not None else "")))

    def tc_0006(self):
        tc = "TC-CLINT-0006"
        if not self.require(tc, ["SC_TOKEN", "SC_MODEL_ID"]):
            return
        total = int(os.environ.get("SC_RATE_LIMIT_PROBE_REQUESTS",
                                   str(self.probes["concurrency"]["rateLimitProbeRequests"])))
        replicas, rep_err = parse_sim_replicas(self.probes["concurrency"]["defaultSimulationReplicas"])
        if rep_err:
            self.chk.record(tc, "SIM_REPLICAS 参数合法", False, rep_err)
            return
        capacity = int(os.environ.get("SC_EXPECTED_CAPACITY",
                                      str(replicas * self.probes["concurrency"]["expectedCapacityPerReplica"])))

        def submit(i):
            body = self.task_payload("clint-0006-rl-%d" % i)
            st, _, resp, _ = self.req("POST", "/api/simulation/tasks", self.token, body=body)
            tid = ""
            try:
                tid = str(json.loads(resp).get("id") or "")
            except Exception:  # noqa: BLE001
                tid = ""
            return st, self.errcode(resp), tid

        with concurrent.futures.ThreadPoolExecutor(max_workers=min(50, total)) as ex:
            results = list(ex.map(submit, range(total)))
        accepted = [r for r in results if r[0] == 202]
        limited = [r for r in results if r[0] == 429 and r[1] == "SIM-429-001"]
        degraded = [r for r in results if r[0] == 503 and r[1] == "SIM-503-001"]
        other = [r for r in results if r not in accepted and r not in limited and r not in degraded]
        accepted_ids = [r[2] for r in accepted if r[2]]
        self.chk.record(tc, "受理数 202 <= 容量 %d 且 >=1" % capacity,
                       1 <= len(accepted) <= capacity, "accepted=%d capacity=%d" % (len(accepted), capacity))
        self.chk.record(tc, "超限响应均为 429 SIM-429-001（或降级 503 SIM-503-001）",
                       len(limited) + len(degraded) == total - len(accepted),
                       "429=%d 503=%d accepted=%d other=%s" % (len(limited), len(degraded), len(accepted), sorted(set(other))))
        self.chk.record(tc, "无未知 5xx/网络异常", len(other) == 0, "other=%s" % sorted(set(other)))
        self.chk.record(tc, "受理数 + 拒绝数 = %d" % total,
                       len(accepted) + len(limited) + len(degraded) == total,
                       "sum=%d" % (len(accepted) + len(limited) + len(degraded)))
        self.chk.record(tc, "已受理 202 均返回唯一 taskId",
                       len(accepted_ids) == len(accepted) and len(set(accepted_ids)) == len(accepted_ids),
                       "accepted=%d withId=%d distinctIds=%d" % (len(accepted), len(accepted_ids), len(set(accepted_ids))))

        # Drain every accepted task to a terminal state before asserting recovery or moving on
        # to the next scenario (backlog interference). Bounded wait; errors surface as FAIL.
        drain_timeout = float(os.environ.get("SC_DRAIN_SECONDS", "60"))
        self.tracked_ids.update(accepted_ids)
        drained, drain_detail = self.drain_task_ids(accepted_ids, drain_timeout)
        self.chk.record(tc, "已受理任务 ≤%ds 内全部达唯一终态（释放容量）" % int(drain_timeout),
                       drained, drain_detail)
        if drained:
            self.tracked_ids.difference_update(accepted_ids)

        st_l, _, body_l, _ = self.req("GET", "/api/simulation/tasks?page=0&size=100", self.token)
        total_items = 0
        terminal_count = 0
        mono = False
        if st_l == 200:
            try:
                d = json.loads(body_l)
                items = d.get("items", [])
                total_items = len(items)
                terminal_set = {"SUCCEEDED", "FAILED", "TIMEOUT", "CANCELLED"}
                terminal_count = sum(1 for it in items if it.get("status") in terminal_set)
                mono = all(0 <= int(it.get("progressPercent", 0)) <= 100 for it in items)
            except Exception:  # noqa: BLE001
                mono = False
        self.chk.record(tc, "进度百分比在 [0,100] 且任务状态可查询", st_l == 200 and mono,
                       "listStatus=%s items=%d terminal=%d monotonic=%s" % (st_l, total_items, terminal_count, mono))

        # Terminal states have been released: wait <=1s then a fresh legal submit must be 202.
        time.sleep(1.0)
        body = self.task_payload("clint-0006-recovery")
        st, _, resp, _ = self.req("POST", "/api/simulation/tasks", self.token, body=body)
        rid = ""
        try:
            rid = str(json.loads(resp).get("id") or "")
        except Exception:  # noqa: BLE001
            rid = ""
        if rid:
            self.tracked_ids.add(rid)
        self.chk.record(tc, "终态释放后 ≤1s 新合法提交返回 202",
                       st == 202, "status=%s code=%s taskId=%s" % (st, self.errcode(resp), rid or "-"))
        self.save("tc-0006-ratelimit.json", json.dumps({
            "total": total, "accepted": len(accepted), "rateLimited": len(limited),
            "degraded": len(degraded), "other": sorted(set(other)),
            "capacity": capacity, "simReplicas": replicas, "recoveryStatus": st,
            "listStatus": st_l, "drain": drain_detail,
        }))

    def tc_0007(self):
        tc = "TC-CLINT-0007"
        if not self.require(tc, ["SC_TOKEN", "SC_MODEL_ID"]):
            return
        # Previous scenario backlog must be fully drained before measuring no-key submissions.
        drain_timeout = float(os.environ.get("SC_DRAIN_SECONDS", "60"))
        if self.tracked_ids:
            residual = sorted(self.tracked_ids)
            ok_d, detail_d = self.drain_task_ids(residual, drain_timeout)
            self.chk.record(tc, "无键提交前上一轮已提交任务全部达终态（≤%ds）" % int(drain_timeout),
                           ok_d, detail_d)
            if ok_d:
                self.tracked_ids.difference_update(residual)

        key = "%s-%d" % (self.probes.get("idempotencyKeyPrefix", "sprint4-int-idem"), int(time.time()))
        n_same = int(self.probes["concurrency"]["idempotentSameKeyRequests"])

        def submit_idem(_):
            body = self.task_payload("clint-0007-idem")
            st, _, resp, _ = self.req("POST", "/api/simulation/tasks", self.token, body=body,
                                      headers={"Idempotency-Key": key})
            tid = ""
            try:
                tid = str(json.loads(resp).get("id", ""))
            except Exception:  # noqa: BLE001
                pass
            return st, tid, self.errcode(resp)

        with concurrent.futures.ThreadPoolExecutor(max_workers=n_same) as ex:
            idem_res = list(ex.map(submit_idem, range(n_same)))
        all_202 = all(r[0] == 202 for r in idem_res)
        tids = {r[1] for r in idem_res if r[1]}
        self.tracked_ids.update(tids)
        self.chk.record(tc, "同幂等键并发 %d 次均 202 且仅 1 个 taskId" % n_same,
                       all_202 and len(tids) == 1,
                       "statuses=%s codes=%s distinctTaskIds=%d" % (sorted({r[0] for r in idem_res}),
                                                                    sorted({r[2] for r in idem_res}), len(tids)))
        # same key different payload -> 409 SIM-409-001
        body_diff = self.task_payload("clint-0007-idem-different")
        st_d, _, resp_d, _ = self.req("POST", "/api/simulation/tasks", self.token, body=body_diff,
                                      headers={"Idempotency-Key": key})
        self.chk.record(tc, "同键不同载荷返回 409 SIM-409-001",
                       st_d == 409 and self.errcode(resp_d) == "SIM-409-001",
                       "status=%s code=%s" % (st_d, self.errcode(resp_d)))
        # 10 no-key identical payloads -> 10 distinct taskIds (capacity verified free above)
        n_nokey = int(self.probes["concurrency"]["noKeySamePayloadRequests"])
        fresh = []
        statuses = []
        codes = []
        for i in range(n_nokey):
            body = self.task_payload("clint-0007-nokey")
            st, _, resp, _ = self.req("POST", "/api/simulation/tasks", self.token, body=body)
            statuses.append(st)
            codes.append(self.errcode(resp))
            try:
                fresh.append(str(json.loads(resp).get("id", "")))
            except Exception:  # noqa: BLE001
                fresh.append("")
        distinct_fresh = {x for x in fresh if x}
        self.tracked_ids.update(distinct_fresh)
        self.chk.record(tc, "未带幂等键 %d 次相同载荷生成 %d 个不同 taskId" % (n_nokey, n_nokey),
                       all(s == 202 for s in statuses) and len(distinct_fresh) == n_nokey,
                       "statuses=%s codes=%s distinct=%d" % (sorted(set(statuses)), sorted(set(codes)), len(distinct_fresh)))
        # Error priority sequence: 401 -> 404(model) -> 404(task) -> 400 -> 202
        st_401, _, b_401, _ = self.req("GET", "/api/simulation/tasks", "")
        self.chk.record(tc, "错误优先级 401 SIM-401-001", st_401 == 401 and self.errcode(b_401) == "SIM-401-001",
                       "status=%s code=%s" % (st_401, self.errcode(b_401)))
        st_404m, _, b_404m, _ = self.req("GET", "/api/simulation/models/00000000-0000-4000-8000-000000000000", self.token)
        self.chk.record(tc, "错误优先级 404 SIM-404-001（不存在模型）",
                       st_404m == 404 and self.errcode(b_404m) == "SIM-404-001",
                       "status=%s code=%s object=model" % (st_404m, self.errcode(b_404m)))
        st_404t, _, b_404t, _ = self.req("GET", "/api/simulation/tasks/00000000-0000-4000-8000-000000000000", self.token)
        self.chk.record(tc, "错误优先级 404 SIM-404-002（不存在任务）",
                       st_404t == 404 and self.errcode(b_404t) == "SIM-404-002",
                       "status=%s code=%s object=task" % (st_404t, self.errcode(b_404t)))
        st_400, _, b_400, _ = self.req("POST", "/api/simulation/tasks", self.token, body=self.task_payload("clint-0007-invalid", invalid=True))
        self.chk.record(tc, "错误优先级 400 SIM-400-001 先于 429/503",
                       st_400 == 400 and self.errcode(b_400) == "SIM-400-001",
                       "status=%s code=%s" % (st_400, self.errcode(b_400)))
        st_ok, _, b_ok, _ = self.req("POST", "/api/simulation/tasks", self.token, body=self.task_payload("clint-0007-valid"))
        self.chk.record(tc, "合法提交成功受理 202", st_ok == 202,
                       "status=%s code=%s" % (st_ok, self.errcode(b_ok)))
        self.save("tc-0007-idempotency.json", json.dumps({
            "sameKeyStatuses": sorted({r[0] for r in idem_res}), "sameKeyDistinctTaskIds": len(tids),
            "diffPayloadStatus": st_d, "noKeyDistinct": len(distinct_fresh),
            "noKeyStatuses": sorted(set(statuses)), "noKeyCodes": sorted(set(codes)),
            "errStatuses": [st_401, st_404m, st_404t, st_400, st_ok],
        }))

    def run(self) -> int:
        started = datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
        out("== Sprint 4 Track A live 模式（基线 %s）==" % self.base)
        out("依赖环境变量: SC_BASE_URL, SC_TOKEN, SC_ADMIN_TOKEN, SC_CUSTOMER_TOKEN, SC_TENANT_B_TOKEN,")
        out("  SC_MODEL_ID, SC_ENG_USER_ID, SC_CROSS_TENANT_TASK_ID, SC_TOPOLOGY,")
        out("  SC_CORE_STOP_CMD, SC_CORE_START_CMD（全停 core 故障注入；缺任一记 BLOCKED，恢复命令 finally 无条件执行）")
        out("可选: SC_EXPECTED_CORES=2, SIM_REPLICAS=2（默认 2；兼容 SC_SIM_REPLICAS）, SC_EXPECTED_CAPACITY, SC_RATE_LIMIT_PROBE_REQUESTS=100,")
        out("  SC_REVOKE_PATH, SC_GRANT_PATH（默认 /api/admin/users/{userId}/roles/SIMULATION_ENGINEER，DELETE 撤销 / POST 授权）,")
        out("  SC_DRAIN_SECONDS=60, SC_FAULT_SETTLE_SECONDS=30, SC_CORE_RECOVER_SECONDS=90,")
        out("  SC_EVIDENCE_DIR, SC_HTTP_TIMEOUT, SC_CONNECT_TIMEOUT")
        for fn in (self.tc_0001, self.tc_0002, self.tc_0003, self.tc_0004, self.tc_0005, self.tc_0006, self.tc_0007):
            out("")
            try:
                fn()
            except Exception as exc:  # noqa: BLE001
                self.chk.record("TC-CLINT-%04d" % (int(fn.__name__.split("_")[1])), "scenario crashed", False, repr(exc))
        blocked = [i for i in self.chk.items if i["verdict"] == "BLOCKED"]
        summary = {
            "runStartedAt": started,
            "baseUrl": self.base,
            "ok": self.chk.ok,
            "failed": self.chk.failed,
            "blocked": len(blocked),
            "items": self.chk.items,
        }
        stamp = datetime.datetime.now(datetime.timezone.utc).strftime("%Y%m%dT%H%M%SZ")
        sp = os.path.join(self.evidence, "sprint4-int-live-summary-%s.json" % stamp)
        with open(sp, "w", encoding="utf-8") as fh:
            json.dump(summary, fh, ensure_ascii=False, indent=2)
        out("")
        out("live 汇总: PASS=%d FAIL=%d BLOCKED=%d  evidence=%s" % (self.chk.ok, self.chk.failed, len(blocked), sp))
        if self.chk.failed:
            out("RESULT: FAIL (exit 1)")
            return 1
        if blocked:
            out("RESULT: BLOCKED (exit 2) -- required scenario env not configured")
            return 2
        out("RESULT: PASS (exit 0)")
        return 0


def main() -> int:
    ap = argparse.ArgumentParser(description="Sprint 4 (4.4.5) Track A integration/security checks")
    ap.add_argument("--fixtures-only", action="store_true", help="offline fixture + static TC library self-check")
    ap.add_argument("--topology", metavar="JSON", help="validate host-exported docker compose config JSON")
    ap.add_argument("--live", action="store_true", help="live assertions via gateway")
    args = ap.parse_args()
    if args.fixtures_only:
        return fixtures_only()
    if args.topology:
        return validate_topology(args.topology)
    if args.live:
        base = os.environ.get("SC_BASE_URL", "http://127.0.0.1:28200")
        ev = os.environ.get("SC_EVIDENCE_DIR", os.path.join(os.environ.get("TMPDIR", "/tmp"), "sprint4-int-evidence"))
        return Live(base, ev).run()
    ap.print_help()
    return 2


if __name__ == "__main__":
    sys.exit(main())
