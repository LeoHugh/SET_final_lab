#!/usr/bin/env python3
"""Sprint 4 (4.4.5) Track C (PowSyBl) regression checks — tester-reg-b.

Modes (mutually exclusive, exactly one required):
  --fixtures-only        Offline self-check: static TC library format/purity,
                         global TC ID uniqueness, UC x TC matrix coverage,
                         LF line endings, bash -n, fixture manifest hashes,
                         topology fixtures (4.4.4 contract gap / 4.4.5 contract pass).
  --topology <json>      Validate a host-exported `docker compose config --format json`
                         (only the `services` object, whitelisted keys). Reads ONLY the
                         given JSON file. Exit 0 on contract pass, exit 1 with expected
                         missing items annotated with TC-CLSIM-0001.
  --live                 Exercise the public gateway contract (SC_BASE_URL default
                         http://127.0.0.1:28200) with SC_TOKEN. Requires a live
                         cluster; missing required env -> BLOCKED + non-zero exit.
                         Network failures are FAIL (never a pass, never expected red).

Stdlib only (no pip). Never prints tokens or secrets.
"""
from __future__ import annotations

import hashlib
import json
import os
import re
import subprocess
import sys
import time
import urllib.error
import urllib.request
import uuid
import xml.etree.ElementTree as ET
from concurrent.futures import ThreadPoolExecutor

HERE = os.path.dirname(os.path.abspath(__file__))
TRACK = os.path.dirname(HERE)
QA_ROOT = os.path.dirname(os.path.dirname(TRACK))
FIX_DIR = os.path.join(TRACK, "fixtures")
CASES = os.path.join(TRACK, "test-cases-sprint4.md")
RUNNER = os.path.join(TRACK, "run-sprint4.sh")
N1_FIXTURE = os.path.join(TRACK, "n1-sprint2", "ieee30-n1-40-contingencies.json")
IEEE_DIR = os.path.join(TRACK, "ieee")

TC_IDS = [
    "TC-CLSIM-0001",
    "TC-CLSIM-0002",
    "TC-CLSIM-0003",
    "TC-CLSIM-0004",
    "TC-CLSIM-0005",
    "TC-CLSIM-0006",
]
EXPECTED_PATHS = [
    ("UC-12", "MF"),
    ("UC-12", "AF4"),
    ("UC-13", "AF4"),
    ("UC-14", "MF"),
    ("UC-14", "AF4"),
]
REQUIRED_SERVICES = ("gateway", "core", "webconsole", "simulation-service", "sim-redis")
SCALABLE_SERVICES = ("core", "webconsole", "simulation-service")
FORBIDDEN_TC_MARKERS = ("待红灯", "待执行", "已通过", "未通过", "已执行")


def sha256_bytes(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def sha256_file(path: str) -> str:
    h = hashlib.sha256()
    with open(path, "rb") as fh:
        for chunk in iter(lambda: fh.read(65536), b""):
            h.update(chunk)
    return h.hexdigest()


def result_line(tc: str, ok: bool, msg: str) -> bool:
    print(f"[{'PASS' if ok else 'FAIL'}] {tc} {msg}")
    return ok


# --------------------------------------------------------------------------
# --topology
# --------------------------------------------------------------------------
def _vol_sources(svc: dict) -> list[str]:
    out = []
    for v in svc.get("volumes") or []:
        if isinstance(v, str):
            src = v.split(":", 1)[0]
            out.append(src)
        elif isinstance(v, dict):
            src = str(v.get("source", ""))
            if str(v.get("type", "")).lower() == "bind":
                out.append("BIND:" + src)
            else:
                out.append(src)
    return out


def _is_bind(src: str) -> bool:
    if src.startswith("BIND:"):
        return True
    return src.startswith("/") or src.startswith("./") or src.startswith("../")


def _stringify(v) -> str:
    if isinstance(v, dict):
        return " ".join(f"{k} {_stringify(x)}" for k, x in v.items())
    if isinstance(v, list):
        return " ".join(_stringify(x) for x in v)
    return str(v)


def check_topology(path: str) -> int:
    tc = "TC-CLSIM-0001"
    failures: list[str] = []
    expected_missing: list[str] = []
    try:
        with open(path, encoding="utf-8") as fh:
            doc = json.load(fh)
    except Exception as exc:  # noqa: BLE001
        print(f"[FAIL] {tc} cannot read topology JSON {path}: {exc}")
        return 1
    services = doc.get("services") if isinstance(doc, dict) else None
    if not isinstance(services, dict):
        print(f"[FAIL] {tc} topology JSON has no `services` object: {path}")
        return 1
    print(f"[INFO] {tc} topology source={path} services={sorted(services.keys())}")

    def miss(desc: str) -> None:
        expected_missing.append(desc)
        failures.append(desc)

    # 1) required service names
    for name in REQUIRED_SERVICES:
        if name not in services:
            miss(f"缺少必需服务 `{name}`")
    # 2) no fixed per-instance simulation-service-N names
    fixed = sorted(n for n in services if re.match(r"^simulation-service-\d+$", n))
    if fixed:
        miss(f"存在固定实例名服务（应为单一可扩容服务名 `simulation-service`）: {fixed}")
    # 3) scalar / replica contract
    for name in SCALABLE_SERVICES:
        svc = services.get(name)
        if not isinstance(svc, dict):
            continue
        if svc.get("container_name"):
            miss(f"服务 `{name}` 设置了固定 container_name（阻碍副本扩容）")
        deploy = svc.get("deploy") if isinstance(svc.get("deploy"), dict) else {}
        reps = deploy.get("replicas")
        if not isinstance(reps, int) or reps < 2:
            miss(f"服务 `{name}` 未通过 deploy.replicas 声明 ≥2 副本（实得 {reps!r}）")
        else:
            print(f"[INFO] {tc} {name}.deploy.replicas={reps}")
    # 4) no shared filesystem / host bind for node services
    seen_sources: dict[str, list[str]] = {}
    for name, svc in services.items():
        if not isinstance(svc, dict):
            continue
        for src in _vol_sources(svc):
            if _is_bind(src):
                miss(f"服务 `{name}` 使用宿主 bind 挂载 `{src}`（禁止共享目录承载业务状态）")
            elif name in SCALABLE_SERVICES or name == "gateway":
                seen_sources.setdefault(src, []).append(name)
    for src, users in sorted(seen_sources.items()):
        if len(set(users)) > 1:
            miss(f"共享卷 `{src}` 被多节点服务挂载 {sorted(set(users))}")
    for name in SCALABLE_SERVICES:
        svc = services.get(name)
        if isinstance(svc, dict) and svc.get("volumes"):
            for src in _vol_sources(svc):
                if not _is_bind(src):
                    miss(f"节点服务 `{name}` 挂载卷 `{src}`（跨节点业务状态须仅来自 Redis/DB）")
    # 5) sim-redis AOF
    redis_svc = services.get("sim-redis")
    if isinstance(redis_svc, dict):
        blob = " ".join(
            [
                _stringify(redis_svc.get("command")),
                _stringify(redis_svc.get("environment")),
                _stringify(redis_svc.get("volumes")),
            ]
        ).lower()
        aof_ok = bool(
            re.search(r"--appendonly\s+yes\b", blob)
            or re.search(r"appendonly[=:\s]+[\"']?yes\b", blob)
            or re.search(r"appendonly\s+yes\b", blob)
        )
        if not aof_ok:
            miss("sim-redis 未启用 AOF（需可观测到 appendonly yes）")
    # 6) images: no :latest, sconnect images tagged 4.4.5
    for name, svc in sorted(services.items()):
        if not isinstance(svc, dict):
            continue
        image = str(svc.get("image", ""))
        if not image:
            miss(f"服务 `{name}` 缺少 image")
            continue
        if image.endswith(":latest") or ":latest@" in image:
            miss(f"服务 `{name}` 使用禁用标签 :latest（{image}）")
        if image.startswith("sconnect/") and ":4.4.5" not in image:
            miss(f"服务 `{name}` 镜像未固定 4.4.5（实得 {image}）")

    if failures:
        print(f"[FAIL] {tc} 拓扑契约检查失败，EXPECTED-MISSING 共 {len(failures)} 项：")
        for i, item in enumerate(failures, 1):
            print(f"  - EXPECTED-MISSING {tc} #{i}: {item}")
        print(f"[SUMMARY] {tc} FAIL ({len(failures)} violation(s)) topology={path}")
        return 1
    print(f"[PASS] {tc} 拓扑契约满足：5 服务齐全、simulation-service 单一可扩容服务名无 container_name、"
          f"无共享文件系统、sim-redis AOF、镜像 4.4.5 无 :latest")
    return 0


# --------------------------------------------------------------------------
# --fixtures-only
# --------------------------------------------------------------------------
def _parse_tc_table(path: str):
    rows = []
    with open(path, encoding="utf-8") as fh:
        lines = fh.read().splitlines()
    for line in lines:
        if re.match(r"^\|\s*TC-[A-Z0-9]+-\d+\s*\|", line):
            cols = [c.strip() for c in line.strip().strip("|").split("|")]
            rows.append(cols)
    return rows


def check_fixtures_only() -> int:
    failures: list[str] = []
    checks = 0

    def chk(ok: bool, tc: str, msg: str) -> None:
        nonlocal checks
        checks += 1
        if not ok:
            failures.append(f"{tc}: {msg}")
            print(f"[FAIL] {tc} {msg}")

    # 1) static TC library exists and format
    chk(os.path.isfile(CASES), "TC-CLSIM-0001", f"missing {CASES}")
    if os.path.isfile(CASES):
        raw = open(CASES, "rb").read()
        chk(b"\r" not in raw, "TC-CLSIM-0001", f"{CASES} must be LF-only")
        text = raw.decode("utf-8")
        for marker in FORBIDDEN_TC_MARKERS:
            chk(marker not in text, "TC-CLSIM-0001", f"transient status marker `{marker}` found in static TC library")
        rows = _parse_tc_table(CASES)
        ids = [r[0] for r in rows]
        chk(len(rows) >= 4, "TC-CLSIM-0001", f"expected >=4 TC rows, got {len(rows)}")
        for r in rows:
            chk(len(r) == 7, r[0], f"row must have 7 columns, got {len(r)}")
            if len(r) == 7:
                chk("UC-" in r[1], r[0], "col2 must carry UC path")
                chk(r[6] in ("P0", "P1", "P2"), r[0], f"col7 priority invalid: {r[6]!r}")
                chk(bool(r[4].strip()) and bool(r[5].strip()), r[0], "steps/expected must be non-empty")
        chk(ids == TC_IDS, "TC-CLSIM-0001", f"expected TC IDs {TC_IDS}, got {ids}")
        # global uniqueness across all test-cases-*.md
        seen: dict[str, str] = {}
        for dirpath, _, files in os.walk(QA_ROOT):
            for fn in sorted(files):
                if fn.startswith("test-cases-") and fn.endswith(".md"):
                    full = os.path.join(dirpath, fn)
                    for r in _parse_tc_table(full):
                        if r[0] in seen and seen[r[0]] != full:
                            chk(False, r[0], f"duplicate TC ID in {full} and {seen[r[0]]}")
                        seen[r[0]] = full
        for tid in TC_IDS:
            chk(seen.get(tid) == CASES, tid, "TC ID must live in sprint4 test-case library")
        # matrix coverage
        m = re.search(r"##\s*第\s*2\s*节.*", text, re.S)
        chk(m is not None, "TC-CLSIM-0001", "missing section 2 UC x TC matrix")
        if m:
            sec = m.group(0)
            matrix_rows = []
            for line in sec.splitlines():
                if re.match(r"^\|\s*UC-\d+\s*\|", line):
                    matrix_rows.append([c.strip() for c in line.strip().strip("|").split("|")])
            covered_paths = {(r[0], r[1]) for r in matrix_rows if len(r) >= 5 and r[4] == "Covered"}
            for p in EXPECTED_PATHS:
                chk(p in covered_paths, "TC-CLSIM-0001", f"matrix path {p[0]} {p[1]} not Covered")
            referenced = set()
            for r in matrix_rows:
                if len(r) >= 4:
                    for tid in re.findall(r"TC-CLSIM-\d+", r[3]):
                        referenced.add(tid)
            for tid in TC_IDS:
                chk(tid in referenced, tid, "orphan TC (not referenced in matrix)")

    # 2) runner syntax + LF
    chk(os.path.isfile(RUNNER), "TC-CLSIM-0001", f"missing {RUNNER}")
    if os.path.isfile(RUNNER):
        chk(b"\r" not in open(RUNNER, "rb").read(), "TC-CLSIM-0001", f"{RUNNER} must be LF-only")
        p = subprocess.run(["bash", "-n", RUNNER], text=True, capture_output=True)
        chk(p.returncode == 0, "TC-CLSIM-0001", f"bash -n failed: {p.stderr.strip()}")
    chk(b"\r" not in open(__file__, "rb").read(), "TC-CLSIM-0001", "check_sprint4.py must be LF-only")

    # 3) fixtures manifest + determinism hashes
    man_path = os.path.join(FIX_DIR, "manifest.json")
    chk(os.path.isfile(man_path), "TC-CLSIM-0001", f"missing {man_path}")
    if os.path.isfile(man_path):
        man = json.load(open(man_path, encoding="utf-8"))
        files = man.get("files") or {}
        for name, meta in files.items():
            fp = os.path.join(FIX_DIR, name)
            chk(os.path.isfile(fp), "TC-CLSIM-0001", f"fixture missing: {name}")
            if os.path.isfile(fp):
                actual = sha256_file(fp)
                chk(actual == meta.get("sha256"), "TC-CLSIM-0001",
                    f"fixture hash mismatch {name}: {actual} != {meta.get('sha256')}")
                # deterministic JSON canonical form
                data = json.load(open(fp, encoding="utf-8"))
                canonical = json.dumps(data, sort_keys=True, ensure_ascii=False, separators=(",", ":"))
                chk(hashlib.sha256(canonical.encode("utf-8")).hexdigest() == meta.get("canonical_sha256"),
                    "TC-CLSIM-0001", f"fixture canonical hash mismatch {name}")

    # 4) topology contract: 4.4.4 fixture must show expected missing (exit 1); 4.4.5 must pass (exit 0)
    t444 = os.path.join(FIX_DIR, "topology-4.4.4.json")
    t445 = os.path.join(FIX_DIR, "topology-4.4.5.json")
    if os.path.isfile(t444) and os.path.isfile(t445):
        rc444 = check_topology(t444)
        chk(rc444 == 1, "TC-CLSIM-0001", "4.4.4 fixture must exit 1 (expected contract gaps)")
        rc445 = check_topology(t445)
        chk(rc445 == 0, "TC-CLSIM-0001", "4.4.5 fixture must exit 0 (contract satisfied)")
    else:
        chk(False, "TC-CLSIM-0001", "topology fixtures missing")

    # 5) N-1 fixture readable (40 contingencies)
    chk(os.path.isfile(N1_FIXTURE), "TC-CLSIM-0005", f"missing {N1_FIXTURE}")
    if os.path.isfile(N1_FIXTURE):
        n1 = json.load(open(N1_FIXTURE, encoding="utf-8"))
        chk(len(n1.get("contingencies", [])) == 40, "TC-CLSIM-0005", "N-1 fixture must have 40 contingencies")

    # 6) dual-tolerance (abs 1e-4 OR rel 1e-4; expected=0 absolute-only) boundary self-check
    bc = 17.551635
    ok_pos, a_pos, r_pos, rule_pos = _dual_error(bc + 5e-5, bc)
    chk(ok_pos and a_pos <= 1e-4 and rule_pos == "absolute", "TC-CLSIM-0005",
        f"dual tol positive(abs) must pass: ok={ok_pos} abs={a_pos:.6e} rel={r_pos:.6e} rule={rule_pos}")
    ok_rel, a_rel, r_rel, rule_rel = _dual_error(bc * (1.0 + 5e-5), bc)
    chk(ok_rel and a_rel > 1e-4 and r_rel <= 1e-4 and rule_rel == "relative", "TC-CLSIM-0005",
        f"dual tol positive(rel) must pass: ok={ok_rel} abs={a_rel:.6e} rel={r_rel:.6e} rule={rule_rel}")
    ok_neg, a_neg, r_neg, rule_neg = _dual_error(bc + 2e-3, bc)
    chk(not ok_neg and a_neg > 1e-4 and r_neg > 1e-4 and rule_neg == "exceeded", "TC-CLSIM-0005",
        f"dual tol negative must fail: ok={ok_neg} abs={a_neg:.6e} rel={r_neg:.6e} rule={rule_neg}")
    ok_zpos, a_zpos, r_zpos, rule_zpos = _dual_error(1e-4, 0.0)
    chk(ok_zpos and r_zpos is None and rule_zpos == "absolute(expected=0)", "TC-CLSIM-0005",
        f"dual tol expected=0 positive must pass absolute-only: ok={ok_zpos} abs={a_zpos:.6e} rule={rule_zpos}")
    ok_zneg, a_zneg, r_zneg, rule_zneg = _dual_error(2e-4, 0.0)
    chk(not ok_zneg and r_zneg is None and a_zneg > 1e-4, "TC-CLSIM-0005",
        f"dual tol expected=0 negative must fail absolute-only: ok={ok_zneg} abs={a_zneg:.6e} rule={rule_zneg}")

    if failures:
        print(f"[SUMMARY] fixtures-only FAIL ({len(failures)} failure(s) / {checks} checks)")
        return 1
    print(f"[SUMMARY] fixtures-only PASS ({checks} checks); TC IDs={len(TC_IDS)}; "
          f"fixtures={FIX_DIR}; use --topology <json> on host export; --live requires SC_TOKEN")
    return 0


# --------------------------------------------------------------------------
# --live
# --------------------------------------------------------------------------
class Live:
    def __init__(self) -> None:
        self.base = os.environ.get("SC_BASE_URL", "http://127.0.0.1:28200").rstrip("/")
        self.token = os.environ.get("SC_TOKEN", "")
        self.timeout = float(os.environ.get("SC_HTTP_TIMEOUT", "30"))
        self.task_timeout = float(os.environ.get("SC_TASK_TIMEOUT", "120"))
        self.poll = float(os.environ.get("SC_POLL_INTERVAL", "1"))
        self.expected_loss_mw = 13.393272
        self.tol = 1e-4
        self.evidence: dict = {
            "baseUrl": self.base,
            "startedAtUtc": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
            "hashes": {},
            "tasks": {},
        }
        self.results: dict[str, list[bool]] = {t: [] for t in TC_IDS}

    def _headers(self, extra: dict | None = None) -> dict:
        h = {"Authorization": f"Bearer {self.token}"}
        if extra:
            h.update(extra)
        return h

    def request(self, method: str, path: str, body: bytes | None = None,
                extra_headers: dict | None = None):
        url = self.base + path
        headers = self._headers(extra_headers)
        if body is not None:
            headers["Content-Type"] = "application/json"
        req = urllib.request.Request(url, data=body, headers=headers, method=method)
        try:
            with urllib.request.urlopen(req, timeout=self.timeout) as resp:
                return resp.status, resp.read(), dict(resp.headers)
        except urllib.error.HTTPError as e:
            return e.code, e.read(), dict(e.headers)
        except Exception as e:  # network error -> FAIL, never PASS
            raise RuntimeError(f"network error {method} {path}: {e}") from e

    def json_request(self, method: str, path: str, payload=None, extra_headers=None):
        body = None if payload is None else json.dumps(payload).encode("utf-8")
        status, raw, headers = self.request(method, path, body, extra_headers)
        try:
            data = json.loads(raw.decode("utf-8")) if raw else None
        except Exception:
            data = None
        return status, raw, data, headers

    def rec(self, tc: str, ok: bool, msg: str) -> bool:
        self.results[tc].append(bool(ok))
        return result_line(tc, ok, msg)

    def instantiate(self, case_code: str) -> str:
        status, raw, data, _ = self.json_request("POST", f"/api/simulation/models/built-in/{case_code}/instantiate")
        if status != 201 or not isinstance(data, dict) or not data.get("id"):
            raise RuntimeError(f"instantiate {case_code} failed status={status} body={raw[:200]!r}")
        self.evidence.setdefault("models", {})[case_code] = {
            "id": data.get("id"), "sha256": data.get("sha256")
        }
        return data["id"]

    def submit(self, payload: dict, extra_headers: dict | None = None):
        return self.json_request("POST", "/api/simulation/tasks", payload, extra_headers)

    def wait_terminal(self, task_id: str) -> tuple[str, dict]:
        deadline = time.time() + self.task_timeout
        last = None
        while time.time() < deadline:
            status, raw, data, _ = self.json_request("GET", f"/api/simulation/tasks/{task_id}")
            if status != 200 or not isinstance(data, dict):
                raise RuntimeError(f"GET task {task_id} status={status}")
            last = data.get("status")
            if last in ("SUCCEEDED", "FAILED", "CANCELLED", "TIMED_OUT"):
                return last, data
            time.sleep(self.poll)
        raise RuntimeError(f"task {task_id} not terminal within {self.task_timeout}s last={last}")

    def run_task(self, payload: dict, extra_headers: dict | None = None):
        status, raw, data, _ = self.submit(payload, extra_headers)
        if status != 202 or not isinstance(data, dict) or not data.get("id"):
            raise RuntimeError(f"submit failed status={status} body={raw[:200]!r}")
        tid = data["id"]
        final, tdata = self.wait_terminal(tid)
        self.evidence["tasks"][tid] = {"name": payload.get("name"), "status": final}
        if final != "SUCCEEDED":
            raise RuntimeError(f"task {tid} terminal={final} error={json.dumps(tdata.get('error'))}")
        return tid, tdata

    def set_hash(self, key: str, value: str) -> None:
        self.evidence["hashes"][key] = value
        print(f"[INFO] hash {key} = {value}")

    def archive(self) -> str:
        log_dir = os.environ.get("REGB_S4_LOG_DIR", os.path.join(TRACK, "evidence"))
        os.makedirs(log_dir, exist_ok=True)
        self.evidence["finishedAtUtc"] = time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())
        self.evidence["verdicts"] = {
            tc: ("PASS" if all(v) and v else "FAIL" if v else "NOT_RUN")
            for tc, v in self.results.items()
        }
        path = os.path.join(log_dir, "regb-s4-live-" + time.strftime("%Y%m%dT%H%M%SZ", time.gmtime()) + ".json")
        with open(path, "w", encoding="utf-8") as fh:
            json.dump(self.evidence, fh, indent=2, ensure_ascii=False)
            fh.write("\n")
        print(f"[INFO] evidence archived {path} sha256={sha256_file(path)}")
        return path

    def close(self) -> int:
        self.archive()
        fails = sum(1 for tc in TC_IDS if not self.results[tc] or not all(self.results[tc]))
        print(f"[SUMMARY] live {'FAIL' if fails else 'PASS'} "
              f"({len(TC_IDS) - fails}/{len(TC_IDS)} TC PASS)")
        return 1 if fails else 0


def _num_close(a, b, tol: float = 1e-4) -> bool:
    try:
        fa, fb = float(a), float(b)
    except (TypeError, ValueError):
        return False
    return abs(fa - fb) <= tol or abs(fa - fb) <= tol * max(1.0, abs(fb))


def _dual_error(actual, expected, tol: float = 1e-4):
    """Frozen 1e-4 contract: pass iff abs_err <= tol OR rel_err <= tol;
    expected == 0 uses absolute-only (rel_err undefined -> None).

    Returns (ok, abs_err, rel_err, rule).
    """
    fa, fe = float(actual), float(expected)
    abs_err = abs(fa - fe)
    if fe == 0.0:
        ok = abs_err <= tol
        return ok, abs_err, None, ("absolute(expected=0)" if ok else "exceeded(expected=0,absolute-only)")
    rel_err = abs_err / abs(fe)
    if abs_err <= tol:
        return True, abs_err, rel_err, "absolute"
    if rel_err <= tol:
        return True, abs_err, rel_err, "relative"
    return False, abs_err, rel_err, "exceeded"


def _deep_close(a, b, tol: float = 1e-4, path: str = "") -> str | None:
    if isinstance(a, dict) and isinstance(b, dict):
        if set(a.keys()) != set(b.keys()):
            return f"{path} keys differ: {sorted(a.keys())} vs {sorted(b.keys())}"
        for k in a:
            err = _deep_close(a[k], b[k], tol, f"{path}.{k}")
            if err:
                return err
        return None
    if isinstance(a, list) and isinstance(b, list):
        if len(a) != len(b):
            return f"{path} length differ {len(a)} vs {len(b)}"
        for i, (x, y) in enumerate(zip(a, b)):
            err = _deep_close(x, y, tol, f"{path}[{i}]")
            if err:
                return err
        return None
    if isinstance(a, bool) or isinstance(b, bool) or a is None or b is None or isinstance(a, str) or isinstance(b, str):
        return None if a == b else f"{path} value differ {a!r} vs {b!r}"
    if isinstance(a, (int, float)) and isinstance(b, (int, float)):
        return None if _num_close(a, b, tol) else f"{path} diff {a} vs {b}"
    return None if a == b else f"{path} differ"


def _normalized_result_hash(result_json: dict) -> str:
    clone = {k: v for k, v in result_json.items() if k not in ("taskId", "generatedAt")}
    canon = json.dumps(clone, sort_keys=True, ensure_ascii=False, separators=(",", ":"))
    return hashlib.sha256(canon.encode("utf-8")).hexdigest()


def _scan_svg(raw: bytes) -> list[str]:
    text = raw.decode("utf-8", "replace")
    hits = []
    for pat, name in (
        (r"<\s*script\b", "<script"),
        (r"javascript\s*:", "javascript:"),
        (r"<\s*foreignObject\b", "foreignObject"),
        (r"\son[a-z]+\s*=", "on*= event attr"),
    ):
        if re.search(pat, text, re.I):
            hits.append(name)
    return hits


def _live_topology_path() -> str:
    """Host read-only mounted compose config JSON (SC_TOPOLOGY, default /topology.json)."""
    return (os.environ.get("SC_TOPOLOGY", "").strip() or "/topology.json")


def run_live() -> int:
    live = Live()
    # TC-CLSIM-0001: real topology contract check against the host-mounted compose config.
    # Missing/unreadable topology is a FAIL (check_topology returns 1) — never skipped.
    topo_path = _live_topology_path()
    print(f"[INFO] TC-CLSIM-0001 live topology input={topo_path} "
          f"(env SC_TOPOLOGY={'set' if os.environ.get('SC_TOPOLOGY', '').strip() else 'unset, default used'})")
    topo_rc = check_topology(topo_path)
    live.evidence["topology"] = {"path": topo_path, "rc": topo_rc}
    live.rec("TC-CLSIM-0001", topo_rc == 0,
             f"宿主挂载的集群拓扑契约核验 rc={topo_rc} path={topo_path} "
             f"(5 服务齐全/单一可扩容 simulation-service/无共享文件系统/sim-redis AOF/镜像 4.4.5 无 :latest)")
    if not live.token:
        for tc in TC_IDS[1:]:
            print(f"[BLOCKED] {tc} SC_TOKEN 未配置（live 依赖：SC_BASE_URL 默认 http://127.0.0.1:28200、"
                  f"SC_TOKEN 仿真工程师 JWT）")
        print("[SUMMARY] live BLOCKED (required env SC_TOKEN missing); exit non-zero")
        return 2
    if os.environ.get("SC_ADMIN_TOKEN"):
        print("[INFO] SC_ADMIN_TOKEN provided (reserved; live TC set uses SC_TOKEN public contract only)")
    else:
        print("[INFO] SC_ADMIN_TOKEN not set (optional; current live TC set does not require it)")

    # TC-CLSIM-0002: real IEEE_14 AC load flow through gateway
    try:
        model14 = live.instantiate("IEEE_14")
        payload = {
            "name": "regb-s4-ieee14-ac",
            "taskType": "LOAD_FLOW",
            "modelId": model14,
            "parameters": {"mode": "AC", "tolerance": 1e-6, "maxIterations": 30,
                           "generateDiagram": False},
        }
        tid14, tdata14 = live.run_task(payload)
        st, raw_res, res14, _ = live.json_request("GET", f"/api/simulation/tasks/{tid14}/result")
        ok = st == 200 and isinstance(res14, dict)
        live.evidence["tasks"][tid14]["resultSha256"] = sha256_bytes(raw_res)
        live.set_hash("TC-CLSIM-0002.result", sha256_bytes(raw_res))
        if not ok:
            live.rec("TC-CLSIM-0002", False, f"GET result status={st}")
        else:
            lf = res14.get("loadFlow") or {}
            summary = lf.get("summary") or {}
            live.set_hash("TC-CLSIM-0002.resultNormalized", _normalized_result_hash(res14))
            checks = {
                "task.status==SUCCEEDED": tdata14.get("status") == "SUCCEEDED",
                "loadFlow.converged==true": lf.get("converged") is True,
                f"totalLossMw={summary.get('totalLossMw')} ~= 13.393272±1e-4":
                    _num_close(summary.get("totalLossMw"), live.expected_loss_mw, live.tol),
                "busCount==14": summary.get("busCount") == 14,
                "branchCount==20": summary.get("branchCount") == 20,
                "engine.solverName real (not mock/stub)":
                    bool((res14.get("engine") or {}).get("solverName"))
                    and str((res14.get("engine") or {}).get("solverName")).upper()
                    not in ("MOCK", "STUB"),
            }
            for name, cond in checks.items():
                live.rec("TC-CLSIM-0002", bool(cond), f"IEEE_14 AC {name}")
    except Exception as exc:  # noqa: BLE001
        live.rec("TC-CLSIM-0002", False, f"IEEE_14 AC real loadflow failed: {exc}")
        tid14 = None

    # TC-CLSIM-0003: result query consistency + hash
    try:
        if tid14:
            st1, raw1, _, _ = live.json_request("GET", f"/api/simulation/tasks/{tid14}/result")
            st2, raw2, _, _ = live.json_request("GET", f"/api/simulation/tasks/{tid14}/result")
            st3, raw3, task3, _ = live.json_request("GET", f"/api/simulation/tasks/{tid14}")
            h1, h2 = sha256_bytes(raw1), sha256_bytes(raw2)
            live.set_hash("TC-CLSIM-0003.result.1", h1)
            live.set_hash("TC-CLSIM-0003.result.2", h2)
            live_and_res = (st2 == 200)
            live.rec("TC-CLSIM-0003", st1 == 200 and st2 == 200 and h1 == h2,
                     f"两次 GET result sha256 一致 ({h1[:16]}…, status {st1}/{st2})")
            live.rec("TC-CLSIM-0003", st3 == 200 and task3.get("status") == "SUCCEEDED"
                     and task3.get("progressPercent") == 100,
                     f"GET task 一致：status={task3.get('status')} progress={task3.get('progressPercent')}")
            live.rec("TC-CLSIM-0003", res14.get("taskId") == tid14,
                     f"result.taskId 与任务一致 ({tid14})")
            live.rec("TC-CLSIM-0003", res14.get("modelSha256")
                     == (live.evidence.get("models", {}).get("IEEE_14", {}) or {}).get("sha256"),
                     "result.modelSha256 与实例化模型 sha256 一致")
            diag = res14.get("diagram")
            if isinstance(diag, dict) and diag.get("sha256"):
                q = "?type=" + str(diag.get("type", "SLD"))
                sd, svg_raw, _ = live.request("GET", f"/api/simulation/tasks/{tid14}/diagram{q}")
                live.rec("TC-CLSIM-0003", sd == 200 and sha256_bytes(svg_raw) == diag.get("sha256"),
                         f"diagram GET sha256 与 result.diagram.sha256 一致 (status {sd})")
            else:
                live.rec("TC-CLSIM-0003", True, "result.diagram 未生成（该任务 generateDiagram=false，跳过图引用比对）")
        else:
            live.rec("TC-CLSIM-0003", False, "前置 IEEE_14 任务不可用")
    except Exception as exc:  # noqa: BLE001
        live.rec("TC-CLSIM-0003", False, f"查询一致性失败: {exc}")

    # TC-CLSIM-0004: SVG zero-XSS + reproducibility (SLD & NAD, same params twice for SLD)
    try:
        model14 = live.evidence.get("models", {}).get("IEEE_14", {}).get("id") or live.instantiate("IEEE_14")
        svg_shas = {}
        for label, dtype, repeat in (("SLD-a", "SLD", False), ("SLD-b", "SLD", False), ("NAD", "NAD", False)):
            p = {
                "name": f"regb-s4-diagram-{label}",
                "taskType": "LOAD_FLOW",
                "modelId": model14,
                "parameters": {"mode": "AC", "tolerance": 1e-6, "generateDiagram": True,
                               "diagramType": dtype},
            }
            tid, _ = live.run_task(p)
            st, raw_diag, res_d, _ = live.json_request("GET", f"/api/simulation/tasks/{tid}/result")
            diag = (res_d or {}).get("diagram") or {}
            s1, b1, _ = live.request("GET", f"/api/simulation/tasks/{tid}/diagram?type={dtype}")
            s2, b2, _ = live.request("GET", f"/api/simulation/tasks/{tid}/diagram?type={dtype}")
            h1, h2 = sha256_bytes(b1), sha256_bytes(b2)
            live.set_hash(f"TC-CLSIM-0004.{label}.svg", h1)
            live.rec("TC-CLSIM-0004", s1 == 200 and s2 == 200 and h1 == h2,
                     f"{label} 两次 GET diagram 字节可复现 sha256={h1[:16]}…")
            live.rec("TC-CLSIM-0004", diag.get("sha256") == h1,
                     f"{label} result.diagram.sha256 与 GET 正文一致")
            hits = _scan_svg(b1)
            live.rec("TC-CLSIM-0004", not hits, f"{label} SVG 零 XSS 禁止内容命中={hits}")
            try:
                root = ET.fromstring(b1)
                live.rec("TC-CLSIM-0004", root.tag.split("}")[-1] == "svg",
                         f"{label} SVG XML 可解析且根元素为 svg")
            except Exception as xe:  # noqa: BLE001
                live.rec("TC-CLSIM-0004", False, f"{label} SVG XML 解析失败: {xe}")
            svg_shas[label] = h1
        live.rec("TC-CLSIM-0004", svg_shas.get("SLD-a") == svg_shas.get("SLD-b"),
                 f"IEEE_14 SLD 跨任务可复现 sha256 一致 ({svg_shas.get('SLD-a', '')[:16]}…)")
    except Exception as exc:  # noqa: BLE001
        live.rec("TC-CLSIM-0004", False, f"SVG 校验失败: {exc}")

    # TC-CLSIM-0005: IEEE_30 N-1 40 contingencies real result + VariantManager reuse
    try:
        n1 = json.load(open(N1_FIXTURE, encoding="utf-8"))
        conts = n1["contingencies"]
        model30 = live.instantiate("IEEE_30")
        p = {
            "name": "regb-s4-ieee30-n1-40",
            "taskType": "N1_SECURITY_ANALYSIS",
            "modelId": model30,
            "parameters": {
                "mode": "AC",
                "tolerance": 1e-6,
                "maxIterations": 30,
                "contingencies": [
                    {"contingencyId": c["contingencyId"], "elementId": c["elementId"],
                     "elementType": c["elementType"]} for c in conts
                ],
            },
        }
        tidn1, _ = live.run_task(p)
        st, raw_n1, res_n1, _ = live.json_request("GET", f"/api/simulation/tasks/{tidn1}/result")
        live.set_hash("TC-CLSIM-0005.result", sha256_bytes(raw_n1))
        if st != 200 or not isinstance(res_n1, dict):
            live.rec("TC-CLSIM-0005", False, f"GET N-1 result status={st}")
        else:
            sa = res_n1.get("securityAnalysis") or {}
            cont_results = sa.get("contingencies") or []
            ids = [c.get("contingencyId") for c in cont_results]
            expected_ids = [c["contingencyId"] for c in conts]
            live.rec("TC-CLSIM-0005", len(cont_results) == 40 and sorted(ids) == sorted(expected_ids),
                     f"N-1 场景数=40 且 contingencyId 集合与夹具一致 (got {len(cont_results)})")
            statuses = [c.get("status") for c in cont_results]
            total_by_status = sum(statuses.count(s) for s in
                                  ("CONVERGED", "NON_CONVERGED", "ISLANDED", "SKIPPED"))
            summary = sa.get("summary") or {}
            live.rec("TC-CLSIM-0005",
                     total_by_status == 40,
                     f"四状态计数合计=40 (CONVERGED={statuses.count('CONVERGED')}, "
                     f"NON_CONVERGED={statuses.count('NON_CONVERGED')}, "
                     f"ISLANDED={statuses.count('ISLANDED')}, SKIPPED={statuses.count('SKIPPED')})")
            viols = res_n1.get("violations") or []
            if "violationCount" in summary:
                live.rec("TC-CLSIM-0005", summary.get("violationCount") == len(viols),
                         f"summary.violationCount={summary.get('violationCount')} == len(violations)={len(viols)}")
            # Contract fixture simulation-result.n1.v1.json places the base-case
            # load flow at top-level loadFlow.summary; securityAnalysis.baseCase
            # carries only converged/iterationCount.
            base_lf = res_n1.get("loadFlow") or {}
            base_summary = base_lf.get("summary") or {}
            base_loss = base_summary.get("totalLossMw")
            b30 = json.load(open(os.path.join(IEEE_DIR, "ieee30-ac-baseline.json"), encoding="utf-8"))
            exp30 = (b30.get("losses") or {}).get("activePowerMw")
            contract_exp30 = 17.551635
            live.rec("TC-CLSIM-0005",
                     exp30 is not None and abs(float(exp30) - contract_exp30) <= 1e-9,
                     f"基线输入 IEEE_30 AC losses.activePowerMw={exp30} == 合同基准 {contract_exp30}")
            if base_loss is None:
                live.rec("TC-CLSIM-0005", False,
                         f"N-1 baseCase loadFlow.summary.totalLossMw=None vs expected={contract_exp30} "
                         f"tol=1e-4 rule=missing(expected=0 absolute-only, else abs<=1e-4 or rel<=1e-4)")
            else:
                loss_ok, loss_abs, loss_rel, loss_rule = _dual_error(base_loss, contract_exp30, live.tol)
                loss_rel_txt = "n/a(expected=0,absolute-only)" if loss_rel is None else f"{loss_rel:.6e}"
                live.rec("TC-CLSIM-0005",
                         base_lf.get("converged") is True and loss_ok,
                         f"N-1 baseCase loadFlow.summary.totalLossMw={base_loss} vs expected={contract_exp30} "
                         f"absErr={loss_abs:.6e} relErr={loss_rel_txt} tol=1e-4 rule={loss_rule} "
                         f"(pass iff abs<=1e-4 or rel<=1e-4; expected=0 absolute-only)")
            live.set_hash("TC-CLSIM-0005.resultNormalized", _normalized_result_hash(res_n1))
    except Exception as exc:  # noqa: BLE001
        live.rec("TC-CLSIM-0005", False, f"N-1 40 故障真实求解失败: {exc}")

    # TC-CLSIM-0006: scalability/determinism + duplicate delivery idempotency
    try:
        model14 = live.evidence.get("models", {}).get("IEEE_14", {}).get("id") or live.instantiate("IEEE_14")
        p = {
            "name": "regb-s4-ieee14-determinism",
            "taskType": "LOAD_FLOW",
            "modelId": model14,
            "parameters": {"mode": "AC", "tolerance": 1e-6},
        }
        tid_a, _ = live.run_task(dict(p))
        tid_b, _ = live.run_task(dict(p))
        live.rec("TC-CLSIM-0006", tid_a != tid_b,
                 f"未带 Idempotency-Key 的两次相同提交生成不同 taskId ({tid_a} vs {tid_b})")
        _, raw_a, res_a, _ = live.json_request("GET", f"/api/simulation/tasks/{tid_a}/result")
        _, raw_b, res_b, _ = live.json_request("GET", f"/api/simulation/tasks/{tid_b}/result")
        na, nb = _normalized_result_hash(res_a), _normalized_result_hash(res_b)
        live.set_hash("TC-CLSIM-0006.norm.a", na)
        live.set_hash("TC-CLSIM-0006.norm.b", nb)
        diff = _deep_close(res_a.get("loadFlow"), res_b.get("loadFlow"), live.tol)
        live.rec("TC-CLSIM-0006", diff is None and na == nb,
                 f"两任务 loadFlow 数值 1e-4 一致且规范化结果 sha256 一致 ({na[:16]}…)")
        # Idempotency-Key behavior (same key, same payload -> same taskId)
        key = str(uuid.uuid4())
        st1, raw1, d1, _ = live.submit(dict(p), {"Idempotency-Key": key})
        st2, raw2, d2, _ = live.submit(dict(p), {"Idempotency-Key": key})
        same = st1 == 202 and st2 in (202, 200) and isinstance(d1, dict) and isinstance(d2, dict) \
            and d1.get("id") and d1.get("id") == d2.get("id")
        live.rec("TC-CLSIM-0006", same,
                 f"相同 Idempotency-Key 重复提交返回同一 taskId ({d1.get('id') if isinstance(d1, dict) else None})")
        if same:
            live.wait_terminal(d1["id"])
        # scalability: concurrent batch sized by SC_EXPECT_REPLICAS (default 2)
        replicas = int(os.environ.get("SC_EXPECT_REPLICAS", "2"))
        batch = max(1, replicas)
        with ThreadPoolExecutor(max_workers=batch) as pool:
            futs = [pool.submit(live.submit, {
                "name": f"regb-s4-scale-batch-{i}",
                "taskType": "LOAD_FLOW",
                "modelId": model14,
                "parameters": {"mode": "AC", "tolerance": 1e-6},
            }) for i in range(batch)]
            outs = [f.result() for f in futs]
        accepted_ids = [d["id"] for (s, _, d, _) in outs if s == 202 and isinstance(d, dict) and d.get("id")]
        live.rec("TC-CLSIM-0006", len(accepted_ids) == batch,
                 f"SC_EXPECT_REPLICAS={replicas} 并发批次 {batch} 个合法任务全部受理 (accepted={len(accepted_ids)})")
        norm_hashes = set()
        all_ok = True
        for tid in accepted_ids:
            try:
                final, _ = live.wait_terminal(tid)
                if final != "SUCCEEDED":
                    all_ok = False
                    continue
                _, _, rj, _ = live.json_request("GET", f"/api/simulation/tasks/{tid}/result")
                norm_hashes.add(_normalized_result_hash(rj))
            except Exception:  # noqa: BLE001
                all_ok = False
        live.rec("TC-CLSIM-0006", all_ok and len(accepted_ids) == batch,
                 f"并发批次全部 SUCCEEDED 且无永久 PENDING/FAILED")
        live.rec("TC-CLSIM-0006", len(norm_hashes) == 1,
                 f"并发批次规范化结果 sha256 收敛为 1 个 ({sorted(norm_hashes)[:1]})")
        # optional capacity probe (requires SC_SCALE_PROBE=1)
        if os.environ.get("SC_SCALE_PROBE") == "1":
            capacity = replicas * 12
            probe_n = capacity + 1
            with ThreadPoolExecutor(max_workers=min(probe_n, 32)) as pool:
                futs = [pool.submit(live.submit, {
                    "name": f"regb-s4-cap-{i}",
                    "taskType": "LOAD_FLOW",
                    "modelId": model14,
                    "parameters": {"mode": "AC", "tolerance": 1e-6},
                }) for i in range(probe_n)]
                outs = [f.result() for f in futs]
            accepted = [d["id"] for (s, _, d, _) in outs if s == 202 and isinstance(d, dict) and d.get("id")]
            rejected_codes = []
            for s, _, d, _ in outs:
                if s == 429 and isinstance(d, dict):
                    rejected_codes.append((d.get("error") or {}).get("code"))
            live.rec("TC-CLSIM-0006", len(accepted) <= capacity,
                     f"容量上限 {capacity}=replicas*12：受理 {len(accepted)} <= {capacity}")
            live.rec("TC-CLSIM-0006", all(c == "SIM-429-001" for c in rejected_codes) and len(rejected_codes) >= 1,
                     f"超容量返回 429 + SIM-429-001 (count={len(rejected_codes)})")
            for tid in accepted:
                live.wait_terminal(tid)
        else:
            print("[INFO] TC-CLSIM-0006 optional capacity saturation probe not enabled "
                  "(set SC_SCALE_PROBE=1 to run replicas*12+1 concurrent submit boundary)")
    except Exception as exc:  # noqa: BLE001
        live.rec("TC-CLSIM-0006", False, f"可扩展性/幂等校验失败: {exc}")

    return live.close()


def main(argv: list[str]) -> int:
    if len(argv) == 2 and argv[1] == "--fixtures-only":
        return check_fixtures_only()
    if len(argv) == 3 and argv[1] == "--topology":
        return check_topology(argv[2])
    if len(argv) == 2 and argv[1] == "--live":
        return run_live()
    print("Usage: run-sprint4.sh [--fixtures-only | --topology <compose-config.json> | --live]")
    return 2


if __name__ == "__main__":
    sys.exit(main(sys.argv))
