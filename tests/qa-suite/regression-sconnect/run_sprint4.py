#!/usr/bin/env python3
"""Sprint 4 (4.4.5) Track B regression + EC1 smoke assertions (stdlib only).

Modes:
  --fixtures-only        Validate deterministic fixtures/manifests offline (exit 0 expected).
  --topology <json>      Validate host-exported Docker Compose config JSON whitelist only.
  --live                 Validate public contracts through the SC_BASE_URL gateway.

Live environment dependencies (never printed/logged):
  SC_BASE_URL            default http://127.0.0.1:28200
  SC_TOKEN               SIMULATION_ENGINEER JWT (required by TC-CLREG-0005/0006/0007)
  SC_ADMIN_TOKEN         admin JWT for governance/ops/scale checks (TC-CLREG-0003/0007)
  SC_TENANT_TOKEN        optional; else SC_TENANT_USER/SC_TENANT_PASSWORD (defaults tenant@sconnect.org/tenant)
  SC_CUSTOMER_TOKEN      optional; else SC_CUSTOMER_USER/SC_CUSTOMER_PASSWORD (defaults customer@sconnect.org/customer)
  SC_TENANT_B_TOKEN      optional; else SC_TENANT_B_USER/SC_TENANT_B_PASSWORD (cross-tenant check)
  SC_HTTP_TRANSPORT_URL  default http://127.0.0.1:28281
  SC_WEB_STOP_CMD / SC_WEB_START_CMD       UC-11 AF1 fault injection
  SC_SIM1_STOP_CMD / SC_SIM1_START_CMD     UC-12 AF2 fault injection
  SC_SIM_STOP_CMD / SC_SIM_START_CMD       UC-14 AF2 fault injection
  SC_SIM_SCALE_CMD                         contains {replicas} placeholder (UC-12 AF1)
  SIM_REPLICAS                             expected simulation-service replicas for topology/initial ops check
                                           (unset/blank = strictly 2; explicit value must be a positive integer
                                           and is checked strictly; core/webconsole remain strictly 2)
  SC_OPS_URL                               default ${SC_BASE_URL}/api/admin/simulation/ops
  SC_GOV_TARGET_USER / SC_GOV_TARGET_PASSWORD / SC_GOV_TARGET_USER_ID
  SC_GOV_GRANT_URL / SC_GOV_REVOKE_URL / SC_GOV_GRANT_METHOD / SC_GOV_REVOKE_METHOD
  SC_EVIDENCE_DIR                          optional evidence archive directory
Unconfigured scenarios are reported BLOCKED and cause a non-zero exit code.
"""
import argparse
import hashlib
import http.client
import json
import os
import re
import subprocess
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

SCRIPT_DIR = Path(__file__).resolve().parent
FIXTURE_DIR = SCRIPT_DIR / "fixtures"
EC1_FIXTURE_DIR = SCRIPT_DIR.parent / "ec1" / "fixtures"

REQUIRED_SERVICES = ["gateway", "core", "webconsole", "simulation-service", "sim-redis"]
FIXED_REPLICATED_SERVICES = {"core": 2, "webconsole": 2}
DEFAULT_SIM_REPLICAS = 2
EXPECTED_VERSION = "4.4.5"
UUID_RE = re.compile(r"^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")
JWT_RE = re.compile(r"eyJ[A-Za-z0-9._-]+")

TC_TITLES = {
    "TC-CLREG-0001": "deployment topology contract (4.4.5 services/replicas/AOF/no bypass)",
    "TC-CLREG-0002": "single entry gateway, cross-node static assets, X-SC-Upstream, no bypass",
    "TC-CLREG-0003": "cross-node login/session, wrong JWT, role/tenant, revoke consistency",
    "TC-CLREG-0004": "original business regression through gateway (device/telemetry/rules/alarms/WS)",
    "TC-CLREG-0005": "EC1 4.4.5 extended: SIMULATION_ENGINEER entry + IEEE_14 AC E2E through gateway",
    "TC-CLREG-0006": "fault injection: webconsole stop, single sim stop, all-sim stop degrade/recover",
    "TC-CLREG-0007": "dynamic scaling 2->3->2 and existing task continuity",
}


def sanitize(text):
    if text is None:
        return ""
    s = str(text)
    s = JWT_RE.sub("<jwt>", s)
    s = re.sub(r"(?i)(password|token|secret|authorization)\s*[:=]\s*\S+", r"\1=<redacted>", s)
    return s


# ---------------------------------------------------------------------------
# Topology validator (pure JSON, never reads source files)
# ---------------------------------------------------------------------------
def _published_ports(ports):
    out = []
    if not isinstance(ports, list):
        return out
    for item in ports:
        if isinstance(item, dict):
            pub = item.get("published")
            if pub is not None and str(pub).strip() != "":
                out.append(str(pub).strip())
        elif isinstance(item, str):
            s = item.strip()
            if not s:
                continue
            s = s.split("/")[0]
            parts = s.split(":")
            if len(parts) == 1:
                out.append("<random>")
            else:
                out.append(parts[-2])
    return out


def _volume_info(volumes):
    bind = []
    named = []
    if not isinstance(volumes, list):
        return bind, named
    for v in volumes:
        if isinstance(v, str):
            parts = v.split(":")
            src = parts[0]
            if src.startswith(("/", "./", "../", "~")) or "\\" in src:
                bind.append(v)
            else:
                named.append(src)
        elif isinstance(v, dict):
            vtype = str(v.get("type") or "").lower()
            src = str(v.get("source") or "")
            if vtype == "bind" or src.startswith(("/", "./", "../", "~")):
                bind.append(src or json.dumps(v))
            elif src:
                named.append(src)
    return bind, named


def _cmd_text(svc):
    cmd = svc.get("command")
    if isinstance(cmd, list):
        return " ".join(str(x) for x in cmd)
    if cmd is None:
        return ""
    return str(cmd)


def _env_dict(svc):
    env = svc.get("environment")
    if isinstance(env, dict):
        return {str(k): str(v) for k, v in env.items()}
    if isinstance(env, list):
        out = {}
        for item in env:
            s = str(item)
            if "=" in s:
                k, v = s.split("=", 1)
                out[k] = v
            else:
                out[s] = ""
        return out
    return {}


def expected_sim_replicas():
    """Resolve expected simulation-service replicas from host SIM_REPLICAS.

    Unset or blank defaults strictly to 2. An explicit value must be a positive
    integer and is compared strictly against deploy.replicas / observed count;
    the expected value is never inferred from the topology under test.
    """
    raw = os.environ.get("SIM_REPLICAS")
    if raw is None or raw.strip() == "":
        return DEFAULT_SIM_REPLICAS
    value = raw.strip()
    if not re.fullmatch(r"[1-9][0-9]*", value):
        raise ValueError(
            "invalid SIM_REPLICAS=%r: must be a positive integer (default %d when unset)"
            % (raw, DEFAULT_SIM_REPLICAS)
        )
    return int(value)


def validate_topology(doc):
    failures = []
    if not isinstance(doc, dict) or not isinstance(doc.get("services"), dict):
        return ["invalid compose JSON: missing top-level services object"]
    try:
        sim_replicas = expected_sim_replicas()
    except ValueError as exc:
        return [str(exc)]
    replicated_services = dict(FIXED_REPLICATED_SERVICES)
    replicated_services["simulation-service"] = sim_replicas
    services = doc["services"]
    names = sorted(services.keys())

    for req in REQUIRED_SERVICES:
        if req not in services:
            failures.append("expected service missing: %s" % req)
    for split_name in ("simulation-service-1", "simulation-service-2"):
        if split_name in services:
            failures.append(
                "fixed replica service '%s' found; expected single service 'simulation-service' with deploy.replicas" % split_name
            )

    all_named_volumes = {}
    for name in names:
        svc = services.get(name)
        if not isinstance(svc, dict):
            failures.append("service %s is not an object" % name)
            continue

        image = str(svc.get("image") or "")
        if not image:
            failures.append("service %s missing image" % name)
        else:
            last = image.rsplit("/", 1)[-1]
            if ":" not in last or last.endswith(":latest"):
                failures.append("service %s image is latest/untagged: %s" % (name, image))
            if image.startswith("sconnect/") and not image.endswith(":%s" % EXPECTED_VERSION):
                failures.append(
                    "service %s image expected sconnect/*:%s, got %s" % (name, EXPECTED_VERSION, image)
                )

        deploy = svc.get("deploy") if isinstance(svc.get("deploy"), dict) else {}
        replicas = deploy.get("replicas")
        if name in replicated_services:
            want = replicated_services[name]
            if replicas != want:
                detail = "service %s deploy.replicas expected %d, got %r" % (name, want, replicas)
                if name == "simulation-service":
                    detail += " (expected from SIM_REPLICAS/default=%d)" % DEFAULT_SIM_REPLICAS
                failures.append(detail)
            if svc.get("container_name"):
                failures.append("service %s must not set fixed container_name when replicated" % name)
        elif name in ("gateway", "sim-redis"):
            if not isinstance(replicas, int) or replicas < 1:
                failures.append("service %s deploy.replicas missing/invalid (%r)" % (name, replicas))

        pub = _published_ports(svc.get("ports"))
        if name == "gateway":
            if "28200" not in pub:
                failures.append("gateway must publish host port 28200, got %r" % pub)
        else:
            if pub:
                failures.append(
                    "service %s must not publish host ports (single entry/no bypass), got %r" % (name, pub)
                )

        bind, named = _volume_info(svc.get("volumes"))
        if bind:
            failures.append("service %s must not use host bind volumes: %s" % (name, ", ".join(bind)))
        for nv in named:
            all_named_volumes.setdefault(nv, []).append(name)

        if name == "simulation-service":
            env = _env_dict(svc)
            forbidden = [
                k
                for k in env
                if re.search(r"(?i)(postgres|cassandra|groovy|datasource|jdbc)", k)
            ]
            if forbidden:
                failures.append(
                    "simulation-service env has forbidden DB/Groovy keys: %s" % ", ".join(sorted(forbidden))
                )
        if name == "core":
            env = _env_dict(svc)
            forbidden = [k for k in env if re.search(r"(?i)powsybl", k)]
            if forbidden:
                failures.append("core env has forbidden powsybl keys: %s" % ", ".join(sorted(forbidden)))

        if name == "gateway":
            hay = _cmd_text(svc) + " " + json.dumps(_env_dict(svc), ensure_ascii=False)
            if "simulation-service" in hay or "28193" in hay:
                failures.append("gateway config must not contain direct simulation-service route/28193 bypass")
            if "simulation-service" in json.dumps(svc.get("volumes") or []):
                failures.append("gateway volumes must not route simulation-service directly")

        if name == "sim-redis":
            env = _env_dict(svc)
            hay = _cmd_text(svc) + " " + " ".join("%s=%s" % (k, v) for k, v in env.items())
            if not re.search(r"(?i)(--appendonly[\s=]+yes|appendonly[\s=]+yes|REDIS_APPENDONLY[\s=]*yes)", hay):
                failures.append("sim-redis must enable AOF appendonly yes in command/env")

    shared = {v: svcs for v, svcs in all_named_volumes.items() if len(svcs) > 1}
    if shared:
        for vol, svcs in sorted(shared.items()):
            failures.append("shared volume '%s' across services: %s" % (vol, ", ".join(svcs)))

    return failures


def run_topology(path):
    print("== Topology contract check (TC-CLREG-0001)")
    print("[TC-CLREG-0001] source=%s (read-only JSON only)" % path)
    p = Path(path)
    if not p.is_file():
        print("[TC-CLREG-0001] FAIL topology JSON not found: %s" % path)
        return 1
    try:
        doc = json.loads(p.read_text(encoding="utf-8"))
    except Exception as exc:
        print("[TC-CLREG-0001] FAIL invalid JSON: %s" % sanitize(exc))
        return 1

    services = doc.get("services") if isinstance(doc, dict) else {}
    if not isinstance(services, dict):
        services = {}
    missing = [s for s in REQUIRED_SERVICES if s not in services]
    if missing:
        print("[TC-CLREG-0001] expected missing services (4.4.5 contract): %s" % ", ".join(missing))
    if "simulation-service-1" in services or "simulation-service-2" in services:
        print("[TC-CLREG-0001] expected single service 'simulation-service' with deploy.replicas, found fixed suffix services")
    failures = validate_topology(doc)
    if failures:
        for f in failures:
            print("[TC-CLREG-0001] FAIL %s" % sanitize(f))
        print("[TC-CLREG-0001] VERDICT = FAIL (failures=%d)" % len(failures))
        return 1
    print("[TC-CLREG-0001] PASS services=%s" % ",".join(REQUIRED_SERVICES))
    print("[TC-CLREG-0001] PASS replicas core=2 webconsole=2 simulation-service=%d; gateway only host port 28200"
          % expected_sim_replicas())
    print("[TC-CLREG-0001] PASS images sconnect/*:%s, no :latest; sim-redis AOF appendonly yes; no bind/shared volumes" % EXPECTED_VERSION)
    print("[TC-CLREG-0001] VERDICT = PASS")
    return 0


# ---------------------------------------------------------------------------
# Fixtures-only mode
# ---------------------------------------------------------------------------
def _sha256(path):
    h = hashlib.sha256()
    with open(path, "rb") as fh:
        for chunk in iter(lambda: fh.read(65536), b""):
            h.update(chunk)
    return h.hexdigest()


def _check_manifest(manifest_path, base_dir, label):
    failures = []
    if not manifest_path.is_file():
        return ["%s manifest missing: %s" % (label, manifest_path)]
    try:
        m = json.loads(manifest_path.read_text(encoding="utf-8"))
    except Exception as exc:
        return ["%s manifest invalid JSON: %s" % (label, exc)]
    files = m.get("files")
    if not isinstance(files, list) or not files:
        return ["%s manifest has no files[]" % label]
    for entry in files:
        rel = entry.get("path") if isinstance(entry, dict) else None
        if not rel:
            failures.append("%s manifest entry missing path" % label)
            continue
        fp = base_dir / rel
        if not fp.is_file():
            failures.append("%s fixture missing: %s" % (label, rel))
            continue
        want_sha = entry.get("sha256")
        got_sha = _sha256(fp)
        if want_sha and want_sha.lower() != got_sha:
            failures.append("%s hash mismatch for %s" % (label, rel))
        want_size = entry.get("size")
        if isinstance(want_size, int) and want_size > 0 and fp.stat().st_size != want_size:
            failures.append("%s size mismatch for %s" % (label, rel))
        if rel.endswith(".json"):
            try:
                json.loads(fp.read_text(encoding="utf-8"))
            except Exception as exc:
                failures.append("%s invalid JSON %s: %s" % (label, rel, exc))
    return failures


def run_fixtures_only():
    print("== Sprint 4 Track B fixtures self-check (offline)")
    failures = []
    failures += _check_manifest(FIXTURE_DIR / "manifest.json", FIXTURE_DIR, "regression")
    failures += _check_manifest(EC1_FIXTURE_DIR / "manifest.json", EC1_FIXTURE_DIR, "ec1")

    sample = EC1_FIXTURE_DIR / "ec1-sample.xiidm"
    if not sample.is_file():
        failures.append("ec1-sample.xiidm missing")
    else:
        sz = sample.stat().st_size
        if not (1 <= sz <= 5120):
            failures.append("ec1-sample.xiidm size invalid: %d" % sz)
        else:
            print("[fixtures] PASS ec1-sample.xiidm present (%d bytes)" % sz)

    topo445 = FIXTURE_DIR / "topology-4.4.5.sample.json"
    topo444 = FIXTURE_DIR / "topology-4.4.4.sample.json"
    try:
        doc445 = json.loads(topo445.read_text(encoding="utf-8"))
        f445 = validate_topology(doc445)
        if f445:
            failures.append("4.4.5 sample topology invalid: %s" % "; ".join(f445))
        else:
            print("[TC-CLREG-0001] PASS fixture topology-4.4.5.sample.json satisfies contract")
    except Exception as exc:
        failures.append("fixture topology-4.4.5.sample.json unreadable: %s" % exc)
    try:
        doc444 = json.loads(topo444.read_text(encoding="utf-8"))
        f444 = validate_topology(doc444)
        joined = " ".join(f444)
        if not f444:
            failures.append("4.4.4 sample topology unexpectedly satisfies 4.4.5 contract")
        else:
            for must in ("gateway", "simulation-service", "sim-redis"):
                if must not in joined:
                    failures.append("4.4.4 sample failure list missing expected gap '%s'" % must)
            print("[TC-CLREG-0001] PASS fixture topology-4.4.4.sample.json rejected with %d failure(s)" % len(f444))
    except Exception as exc:
        failures.append("fixture topology-4.4.4.sample.json unreadable: %s" % exc)

    # Line endings + static purity checks for own files
    own_files = [
        SCRIPT_DIR / "run-sprint4.sh",
        SCRIPT_DIR / "run_sprint4.py",
        SCRIPT_DIR / "test-cases-sprint4.md",
    ]
    for fp in own_files:
        if not fp.is_file():
            failures.append("own file missing: %s" % fp.name)
            continue
        raw = fp.read_bytes()
        if b"\r\n" in raw:
            failures.append("CRLF line endings found in %s (must be LF)" % fp.name)
        else:
            print("[fixtures] PASS LF line endings: %s" % fp.name)

    tc_file = SCRIPT_DIR / "test-cases-sprint4.md"
    if tc_file.is_file():
        text = tc_file.read_text(encoding="utf-8")
        for marker in ("待红灯", "待执行"):
            if marker in text:
                failures.append("static test-case library contains transient status marker: %s" % marker)
        for m in re.finditer(r"(?<![A-Za-z0-9_])(PASS|FAIL)(?![A-Za-z0-9_])", text):
            failures.append("static test-case library contains transient status marker: %s" % m.group(1))
            break
        for i in range(1, 8):
            tc = "TC-CLREG-%04d" % i
            if tc not in text:
                failures.append("static test-case library missing TC ID: %s" % tc)
        if not failures:
            print("[fixtures] PASS static library purity (TC-CLREG-0001..0007, no status markers)")

    if failures:
        for f in failures:
            print("[fixtures] FAIL %s" % sanitize(f))
        print("fixtures-only: %d check(s) failed" % len(failures))
        return 1
    print("fixtures-only: all checks passed")
    return 0


# ---------------------------------------------------------------------------
# Live mode helpers
# ---------------------------------------------------------------------------
class ResultBoard:
    def __init__(self):
        self.records = []
        self.lines = []

    def emit(self, line):
        line = sanitize(line)
        self.lines.append(line)
        print(line)

    def add_check(self, tc, name, status, detail):
        self.emit("  [%s] %s | %s: %s" % (tc, status, name, detail))
        self.records.append({"tc": tc, "name": name, "status": status, "detail": sanitize(detail)})

    def verdict(self, tc):
        rows = [r for r in self.records if r["tc"] == tc]
        if any(r["status"] == "FAIL" for r in rows):
            v = "FAIL"
        elif any(r["status"] == "BLOCKED" for r in rows):
            v = "BLOCKED"
        elif rows:
            v = "PASS"
        else:
            v = "BLOCKED"
        self.emit("[%s] VERDICT = %s" % (tc, v))
        return v


class Live:
    def __init__(self):
        self.base = os.environ.get("SC_BASE_URL", "http://127.0.0.1:28200").rstrip("/")
        self.timeout = 10.0
        self.board = ResultBoard()
        self.ctx = {}
        self.truthy = {
            "SC_TOKEN": os.environ.get("SC_TOKEN", "").strip(),
            "SC_ADMIN_TOKEN": os.environ.get("SC_ADMIN_TOKEN", "").strip(),
        }

    def req(self, method, path, token=None, body=None, headers=None, timeout=None, base=None):
        url = path if path.startswith("http") else (base or self.base) + path
        hdrs = {}
        if token:
            hdrs["X-Authorization"] = "Bearer " + token
            hdrs["Authorization"] = "Bearer " + token
        if headers:
            hdrs.update(headers)
        data = None
        if body is not None:
            data = json.dumps(body).encode("utf-8")
            hdrs.setdefault("Content-Type", "application/json")
        req = urllib.request.Request(url, data=data, headers=hdrs, method=method)
        try:
            with urllib.request.urlopen(req, timeout=timeout or self.timeout) as resp:
                raw = resp.read().decode("utf-8", "replace")
                return resp.status, {k.lower(): v for k, v in resp.headers.items()}, raw
        except urllib.error.HTTPError as exc:
            raw = exc.read().decode("utf-8", "replace") if exc.fp else ""
            return exc.code, {k.lower(): v for k, v in exc.headers.items()}, raw
        except Exception as exc:
            return None, {}, str(exc)

    @staticmethod
    def jbody(raw):
        try:
            return json.loads(raw) if raw else None
        except Exception:
            return None

    @staticmethod
    def upstream(headers):
        return str((headers or {}).get("x-sc-upstream") or "").strip()

    def login(self, user, password):
        st, h, raw = self.req("POST", "/api/auth/login", body={"username": user, "password": password})
        obj = self.jbody(raw)
        token = ""
        if isinstance(obj, dict):
            token = str(obj.get("token") or (obj.get("data") or {}).get("token") or "")
        return st, token

    def tenant_token(self):
        tok = os.environ.get("SC_TENANT_TOKEN", "").strip()
        if tok:
            return tok, "env SC_TENANT_TOKEN"
        st, tok = self.login(
            os.environ.get("SC_TENANT_USER", "tenant@sconnect.org"),
            os.environ.get("SC_TENANT_PASSWORD", "tenant"),
        )
        return tok, "login http=%s" % st

    def customer_token(self):
        tok = os.environ.get("SC_CUSTOMER_TOKEN", "").strip()
        if tok:
            return tok, "env SC_CUSTOMER_TOKEN"
        st, tok = self.login(
            os.environ.get("SC_CUSTOMER_USER", "customer@sconnect.org"),
            os.environ.get("SC_CUSTOMER_PASSWORD", "customer"),
        )
        return tok, "login http=%s" % st

    def sim_token(self):
        tok = self.truthy["SC_TOKEN"]
        return tok, ("env SC_TOKEN" if tok else "SC_TOKEN missing")

    def body_has_secret(self, raw):
        if not raw:
            return False
        if "jdbc:" in raw or "X-Internal-Token" in raw:
            return True
        if JWT_RE.search(raw):
            return True
        return False

    def check_headers_hygiene(self, head):
        bad = []
        low = {k.lower(): v for k, v in (head or {}).items()}
        for k in ("x-internal-token", "authorization", "x-auth-token"):
            if k in low:
                bad.append("header %s present" % k)
        cookie = low.get("set-cookie", "")
        if "eyJ" in cookie:
            bad.append("set-cookie contains JWT")
        up = low.get("x-sc-upstream", "")
        if "eyJ" in up or "Bearer" in up:
            bad.append("X-SC-Upstream leaks token")
        return bad

    @staticmethod
    def run_cmd(cmd, timeout=60):
        try:
            p = subprocess.run(cmd, shell=True, timeout=timeout, stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
            return p.returncode
        except Exception:
            return 127

    # ---------------- TC-CLREG-0002 ----------------
    def tc_0002(self):
        tc = "TC-CLREG-0002"
        b = self.board
        b.emit("")
        b.emit("== %s: %s" % (tc, TC_TITLES[tc]))
        st, h, raw = self.req("GET", "/")
        if st != 200:
            b.add_check(tc, "gateway_root", "FAIL", "GET / expected 200, got %s" % st)
            return b.verdict(tc)
        b.add_check(tc, "gateway_root", "PASS", "GET / -> 200 upstream=%s" % (self.upstream(h) or "<empty>"))
        hyg = self.check_headers_hygiene(h)
        b.add_check(tc, "root_headers_hygiene", "PASS" if not hyg else "FAIL", "; ".join(hyg) if hyg else "no token/cookie/internal headers")

        up_values = []
        html = raw or ""
        assets = re.findall(r'''(?:src|href)=["'](/[^"']+\.(?:js|css)(?:\?[^"']*)?)["']''', html)
        if not assets:
            b.add_check(tc, "static_asset_reference", "FAIL", "no JS/CSS asset reference found in GET / body")
        else:
            asset = assets[0]
            bad = 0
            for _ in range(10):
                s1, h1, r1 = self.req("GET", "/")
                u1 = self.upstream(h1)
                if u1:
                    up_values.append(u1)
                if s1 != 200:
                    bad += 1
                if self.body_has_secret(r1):
                    bad += 1
                s2, h2, r2 = self.req("GET", asset)
                u2 = self.upstream(h2)
                if u2:
                    up_values.append(u2)
                if s2 != 200:
                    bad += 1
                if self.body_has_secret(r2):
                    bad += 1
            distinct = sorted(set(up_values))
            ok = bad == 0 and len(distinct) >= 2
            b.add_check(tc, "static_cross_node", "PASS" if ok else "FAIL",
                        "asset=%s bad=%d upstream=%s (distinct=%d, need >=2)" % (asset, bad, ",".join(distinct) or "none", len(distinct)))

        core_up = []
        core_bad = 0
        for _ in range(20):
            s, hh, rb = self.req("GET", "/api/noauth/system/development")
            u = self.upstream(hh)
            if u:
                core_up.append(u)
            if s != 200:
                core_bad += 1
            if self.check_headers_hygiene(hh) or self.body_has_secret(rb):
                core_bad += 1
        cdist = sorted(set(core_up))
        ok = core_bad == 0 and len(cdist) >= 2
        b.add_check(tc, "core_cross_node", "PASS" if ok else "FAIL",
                    "GET /api/noauth/system/development bad=%d upstream=%s (distinct=%d, need >=2)" % (core_bad, ",".join(cdist) or "none", len(cdist)))

        s, hh, _ = self.req("GET", "/api/noauth/system/development", headers={"X-SC-Upstream": "forged-by-client"})
        got = self.upstream(hh)
        ok = s == 200 and bool(got) and got != "forged-by-client"
        b.add_check(tc, "forged_upstream_override", "PASS" if ok else "FAIL",
                    "forged header response upstream=%s status=%s" % (got or "<empty>", s))

        s, hh, rb = self.req("GET", "/api/simulation/tasks")
        obj = self.jbody(rb) or {}
        err = obj.get("simulationErrorCode") if isinstance(obj, dict) else None
        ok = s == 401 and err == "SIM-401-001"
        b.add_check(tc, "simulation_requires_auth_no_bypass", "PASS" if ok else "FAIL",
                    "GET /api/simulation/tasks no token expected 401 SIM-401-001, got %s %s" % (s, err))

        s, hh, rb = self.req("GET", "/internal/simulation/v1/engine")
        ok = s in (401, 403, 404)
        b.add_check(tc, "internal_not_exposed", "PASS" if ok else "FAIL",
                    "GET /internal/simulation/v1/engine via gateway expected 403/404, got %s" % s)
        return b.verdict(tc)

    # ---------------- TC-CLREG-0004 ----------------
    def tc_0004(self):
        tc = "TC-CLREG-0004"
        b = self.board
        b.emit("")
        b.emit("== %s: %s" % (tc, TC_TITLES[tc]))
        tok, how = self.tenant_token()
        if not tok:
            b.add_check(tc, "tenant_login", "FAIL", "tenant login via gateway failed (%s)" % how)
            return b.verdict(tc)
        b.add_check(tc, "tenant_login", "PASS", "tenant JWT acquired via gateway (%s)" % how)

        name = "sprint4-reg-%d" % int(time.time())
        s, h, raw = self.req("POST", "/api/device", token=tok, body={"name": name, "type": "default"})
        obj = self.jbody(raw) or {}
        dev_id = ""
        if isinstance(obj, dict):
            iv = obj.get("id")
            if isinstance(iv, dict):
                dev_id = str(iv.get("id") or "")
            elif iv is not None:
                dev_id = str(iv)
        ok = s == 200 and bool(dev_id)
        b.add_check(tc, "device_create", "PASS" if ok else "FAIL",
                    "POST /api/device expected 200 + id, got %s id=%s" % (s, dev_id or "<empty>"))
        if not ok:
            return b.verdict(tc)

        s, h, raw = self.req("GET", "/api/device/%s/credentials" % dev_id, token=tok)
        obj = self.jbody(raw) or {}
        cred = str((obj.get("credentialsId") if isinstance(obj, dict) else "") or "")
        ok = s == 200 and bool(cred)
        b.add_check(tc, "device_credentials", "PASS" if ok else "FAIL",
                    "GET credentials expected 200 + credentialsId, got %s" % s)
        if not ok:
            return b.verdict(tc)

        transport = os.environ.get("SC_HTTP_TRANSPORT_URL", "http://127.0.0.1:28281").rstrip("/")
        s, h, raw = self.req("POST", "%s/api/v1/%s/telemetry" % (transport, cred), body={"temperature": 42})
        if s is None:
            b.add_check(tc, "telemetry_ingest", "BLOCKED",
                        "connectivity HTTP transport unreachable (%s): %s" % (transport, sanitize(raw)))
            return b.verdict(tc)
        b.add_check(tc, "telemetry_ingest", "PASS" if s == 200 else "FAIL",
                    "POST %s/api/v1/<cred>/telemetry -> %s" % (transport, s))

        read_ok = False
        last = None
        last_vals = []
        for _ in range(10):
            s, h, raw = self.req("GET", "/api/plugins/telemetry/DEVICE/%s/values/timeseries?keys=temperature" % dev_id, token=tok)
            last = s
            if s == 200:
                obj = self.jbody(raw) or {}
                last_vals = self.telemetry_values(obj, "temperature")
                if any(abs(v - 42.0) <= 1e-4 for v in last_vals):
                    read_ok = True
                    break
            time.sleep(1)
        b.add_check(tc, "telemetry_readback", "PASS" if read_ok else "FAIL",
                    "temperature=42 readback via gateway %s" % (
                        "matched" if read_ok else
                        "not matched, last http=%s observed=%s" % (last, last_vals[:3])))

        for ep in (
            "/api/ruleChains?pageSize=5&page=0",
            "/api/alarms?pageSize=5&page=0",
            "/api/calculatedFields?pageSize=5&page=0",
            "/api/tenant/dashboards?pageSize=5&page=0",
        ):
            s, h, raw = self.req("GET", ep, token=tok)
            obj = self.jbody(raw)
            has_data = isinstance(obj, dict) and isinstance(obj.get("data"), list)
            b.add_check(tc, "legacy_endpoint_%s" % ep.split("?")[0].strip("/").replace("/", "_"),
                        "PASS" if (s == 200 and has_data) else "FAIL",
                        "GET %s -> %s data=%s" % (ep, s, has_data))

        s, h, raw = self.req("GET", "/healthz-web")
        b.add_check(tc, "webconsole_healthz", "PASS" if s == 200 else "FAIL", "GET /healthz-web -> %s" % s)

        ws_ok, ws_detail = self.ws_handshake("/api/ws")
        b.add_check(tc, "websocket_handshake", "PASS" if ws_ok else "FAIL", ws_detail)

        s, h, raw = self.req("GET", transport + "/actuator/health")
        if s is None:
            b.add_check(tc, "connectivity_health", "BLOCKED", "connectivity health unreachable")
        else:
            b.add_check(tc, "connectivity_health", "PASS" if s == 200 else "FAIL", "GET transport/actuator/health -> %s" % s)
        return b.verdict(tc)

    @staticmethod
    def telemetry_values(obj, key="temperature"):
        """Collect numeric candidates for `key` from telemetry timeseries payloads.

        Handles numeric values, numeric strings (e.g. "42" / "42.0"), dict wrappers
        ({"value": ...}), arrays of {ts, value} entries, and data/result envelopes.
        """
        out = []

        def add(v):
            if v is None or isinstance(v, bool):
                return
            if isinstance(v, (int, float)):
                out.append(float(v))
            elif isinstance(v, str):
                m = re.search(r"-?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?", v.strip())
                if m:
                    try:
                        out.append(float(m.group(0)))
                    except Exception:
                        pass
            elif isinstance(v, dict):
                for k in ("value", "val", "v"):
                    if k in v:
                        add(v[k])
            elif isinstance(v, list):
                for item in v:
                    add(item)

        def walk(container):
            if isinstance(container, dict):
                if key in container:
                    add(container[key])
                if str(container.get("key") or container.get("name") or "") == key:
                    for k in ("value", "values", "val"):
                        if k in container:
                            add(container[k])
                for wrap in ("data", "result", "values", "timeseries"):
                    if wrap in container:
                        walk(container[wrap])
            elif isinstance(container, list):
                for item in container:
                    if isinstance(item, dict):
                        if str(item.get("key") or item.get("name") or "") == key:
                            for k in ("value", "values", "val"):
                                if k in item:
                                    add(item[k])
                        for wrap in ("data", "result", "values"):
                            if wrap in item:
                                walk(item[wrap])

        walk(obj)
        return out

    def ws_handshake(self, path):
        u = urllib.parse.urlparse(self.base)
        host = u.hostname or "127.0.0.1"
        port = u.port or (443 if u.scheme == "https" else 80)
        conn = None
        try:
            if u.scheme == "https":
                conn = http.client.HTTPSConnection(host, port, timeout=5)
            else:
                conn = http.client.HTTPConnection(host, port, timeout=5)
            conn.request("GET", path, headers={
                "Connection": "Upgrade",
                "Upgrade": "websocket",
                "Sec-WebSocket-Version": "13",
                "Sec-WebSocket-Key": "dGhlIHNhbXBsZSBub25jZQ==",
            })
            resp = conn.getresponse()
            return resp.status == 101, "GET %s handshake -> %s" % (path, resp.status)
        except Exception as exc:
            return False, "handshake error: %s" % sanitize(exc)
        finally:
            if conn:
                try:
                    conn.close()
                except Exception:
                    pass

    # ---------------- TC-CLREG-0005 ----------------
    def tc_0005(self):
        tc = "TC-CLREG-0005"
        b = self.board
        b.emit("")
        b.emit("== %s: %s" % (tc, TC_TITLES[tc]))
        tok, how = self.sim_token()
        if not tok:
            b.add_check(tc, "sim_token", "BLOCKED", "SC_TOKEN (SIMULATION_ENGINEER JWT) not configured")
            return b.verdict(tc)

        s, h, raw = self.req("GET", "/api/simulation/models/built-in", token=tok)
        obj = self.jbody(raw)
        items = obj if isinstance(obj, list) else ((obj.get("items") or obj.get("data") or obj.get("content")) if isinstance(obj, dict) else None)
        found = {}
        if isinstance(items, list):
            for it in items:
                if isinstance(it, dict):
                    code = it.get("caseCode") or it.get("code") or it.get("id")
                    if code:
                        found[str(code)] = (it.get("busCount"), it.get("format"))
        problems = []
        if s != 200:
            problems.append("http=%s" % s)
        for code, bus in (("IEEE_14", 14), ("IEEE_30", 30), ("IEEE_118", 118)):
            if code not in found:
                problems.append("%s missing" % code)
            else:
                if found[code][0] != bus:
                    problems.append("%s busCount=%r" % (code, found[code][0]))
                if found[code][1] not in (None, "XIIDM"):
                    problems.append("%s format=%r" % (code, found[code][1]))
        b.add_check(tc, "builtin_models", "PASS" if not problems else "FAIL",
                    "GET built-in -> %s %s" % (s, "; ".join(problems) if problems else "IEEE_14/30/118 ok"))
        up = self.upstream(h)
        b.add_check(tc, "sim_upstream_header", "PASS" if up else "FAIL", "X-SC-Upstream=%s" % (up or "<empty>"))
        if problems:
            return b.verdict(tc)

        s, h, raw = self.req("POST", "/api/simulation/models/built-in/IEEE_14/instantiate", token=tok)
        obj = self.jbody(raw) or {}
        model_id = str(obj.get("id") or "") if isinstance(obj, dict) else ""
        ok = s == 201 and UUID_RE.match(model_id) and obj.get("sourceType") == "BUILT_IN" and obj.get("builtInCase") == "IEEE_14"
        b.add_check(tc, "instantiate_ieee14", "PASS" if ok else "FAIL",
                    "POST instantiate -> %s sourceType=%s builtInCase=%s uuid=%s" % (s, obj.get("sourceType") if isinstance(obj, dict) else None, obj.get("builtInCase") if isinstance(obj, dict) else None, bool(UUID_RE.match(model_id))))
        if not ok:
            return b.verdict(tc)
        self.ctx["model_id"] = model_id

        body = {"name": "sprint4-ec1-ieee14-ac", "taskType": "LOAD_FLOW", "modelId": model_id,
                "parameters": {"mode": "AC"}}
        s, h, raw = self.req("POST", "/api/simulation/tasks", token=tok, body=body)
        obj = self.jbody(raw) or {}
        task_id = str(obj.get("id") or "") if isinstance(obj, dict) else ""
        ok = s == 202 and UUID_RE.match(task_id) and (obj.get("status") in (None, "PENDING"))
        b.add_check(tc, "submit_ac_task", "PASS" if ok else "FAIL",
                    "POST /api/simulation/tasks -> %s status=%s uuid=%s" % (s, obj.get("status") if isinstance(obj, dict) else None, bool(UUID_RE.match(task_id))))
        if not ok:
            return b.verdict(tc)
        self.ctx["task_id"] = task_id

        final = None
        deadline = time.time() + 60
        while time.time() < deadline:
            s, h, raw = self.req("GET", "/api/simulation/tasks/%s" % task_id, token=tok)
            obj = self.jbody(raw) or {}
            final = obj.get("status") if isinstance(obj, dict) else None
            if final in ("SUCCEEDED", "FAILED", "CANCELLED", "TIMEOUT"):
                break
            time.sleep(1)
        ok = final == "SUCCEEDED" and isinstance(obj, dict) and obj.get("progressPercent") == 100
        b.add_check(tc, "task_succeeded", "PASS" if ok else "FAIL",
                    "task final status=%s progressPercent=%s" % (final, obj.get("progressPercent") if isinstance(obj, dict) else None))
        if not ok:
            return b.verdict(tc)

        s, h, raw = self.req("GET", "/api/simulation/tasks/%s/result" % task_id, token=tok)
        obj = self.jbody(raw) or {}
        lf = (obj.get("loadFlow") or {}) if isinstance(obj, dict) else {}
        summ = lf.get("summary") or {}
        loss = summ.get("totalLossMw")
        loss_ok = False
        try:
            lv = float(loss)
            loss_ok = abs(lv - 13.393272) <= 1e-4 or abs(lv - 13.393272) / 13.393272 <= 1e-4
        except Exception:
            pass
        ok = s == 200 and loss_ok and summ.get("busCount") == 14 and summ.get("branchCount") == 20
        b.add_check(tc, "ac_result_baseline", "PASS" if ok else "FAIL",
                    "result http=%s totalLossMw=%s busCount=%s branchCount=%s" % (s, loss, summ.get("busCount"), summ.get("branchCount")))

        s, h, raw = self.req("GET", "/internal/simulation/v1/engine")
        b.add_check(tc, "internal_not_exposed", "PASS" if s in (401, 403, 404) else "FAIL",
                    "GET /internal/simulation/v1/engine via gateway -> %s" % s)

        ctok, chow = self.customer_token()
        if not ctok:
            b.add_check(tc, "customer_forbidden", "BLOCKED", "customer token unavailable (%s)" % chow)
        else:
            s, h, raw = self.req("GET", "/api/simulation/models/built-in", token=ctok)
            obj = self.jbody(raw) or {}
            err = obj.get("simulationErrorCode") if isinstance(obj, dict) else None
            b.add_check(tc, "customer_forbidden", "PASS" if (s == 403 and err == "SIM-403-001") else "FAIL",
                        "CUSTOMER_USER GET built-in -> %s %s" % (s, err))
        return b.verdict(tc)

    # ---------------- TC-CLREG-0003 ----------------
    def tc_0003(self):
        tc = "TC-CLREG-0003"
        b = self.board
        b.emit("")
        b.emit("== %s: %s" % (tc, TC_TITLES[tc]))
        tok, how = self.tenant_token()
        if not tok:
            b.add_check(tc, "tenant_login", "FAIL", "tenant login via gateway failed (%s)" % how)
            return b.verdict(tc)
        b.add_check(tc, "tenant_login", "PASS", "tenant JWT acquired via gateway (%s)" % how)

        ups = []
        bad = 0
        for _ in range(20):
            s, h, raw = self.req("GET", "/api/auth/user", token=tok)
            if s != 200:
                bad += 1
            u = self.upstream(h)
            if u:
                ups.append(u)
            if self.check_headers_hygiene(h):
                bad += 1
        dist = sorted(set(ups))
        ok = bad == 0 and len(dist) >= 2
        b.add_check(tc, "session_cross_node", "PASS" if ok else "FAIL",
                    "20x /api/auth/user bad=%d upstream=%s (distinct=%d, need >=2)" % (bad, ",".join(dist) or "none", len(dist)))

        s, h, raw = self.req("GET", "/api/simulation/tasks", token=tok + "tampered")
        obj = self.jbody(raw) or {}
        err = obj.get("simulationErrorCode") if isinstance(obj, dict) else None
        b.add_check(tc, "tampered_jwt", "PASS" if (s == 401 and err == "SIM-401-001") else "FAIL",
                    "tampered JWT -> %s %s" % (s, err))

        s, h, raw = self.req("GET", "/api/simulation/tasks")
        obj = self.jbody(raw) or {}
        err = obj.get("simulationErrorCode") if isinstance(obj, dict) else None
        b.add_check(tc, "missing_jwt", "PASS" if (s == 401 and err == "SIM-401-001") else "FAIL",
                    "no token -> %s %s" % (s, err))

        ctok, chow = self.customer_token()
        if not ctok:
            b.add_check(tc, "role_forbidden", "BLOCKED", "customer token unavailable (%s)" % chow)
        else:
            s, h, raw = self.req("GET", "/api/simulation/tasks", token=ctok)
            obj = self.jbody(raw) or {}
            err = obj.get("simulationErrorCode") if isinstance(obj, dict) else None
            b.add_check(tc, "role_forbidden", "PASS" if (s == 403 and err == "SIM-403-001") else "FAIL",
                        "CUSTOMER_USER GET tasks -> %s %s" % (s, err))

        btok = os.environ.get("SC_TENANT_B_TOKEN", "").strip()
        if not btok:
            bu = os.environ.get("SC_TENANT_B_USER", "").strip()
            bp = os.environ.get("SC_TENANT_B_PASSWORD", "").strip()
            if bu and bp:
                st, btok = self.login(bu, bp)
        task_id = self.ctx.get("task_id", "")
        if not btok:
            b.add_check(tc, "cross_tenant", "BLOCKED", "SC_TENANT_B_TOKEN or SC_TENANT_B_USER/SC_TENANT_B_PASSWORD not configured")
        elif not task_id:
            b.add_check(tc, "cross_tenant", "BLOCKED", "no tenant-a taskId from TC-CLREG-0005")
        else:
            s, h, raw = self.req("GET", "/api/simulation/tasks/%s" % task_id, token=btok)
            obj = self.jbody(raw) or {}
            err = obj.get("simulationErrorCode") if isinstance(obj, dict) else None
            b.add_check(tc, "cross_tenant", "PASS" if (s == 403 and err == "SIM-403-002") else "FAIL",
                        "tenant-b task access -> %s %s" % (s, err))

        self._revoke_check(tc)
        return b.verdict(tc)

    def _revoke_check(self, tc):
        b = self.board
        admin = self.truthy["SC_ADMIN_TOKEN"]
        target_user = os.environ.get("SC_GOV_TARGET_USER", "").strip()
        target_pass = os.environ.get("SC_GOV_TARGET_PASSWORD", "").strip()
        target_id = os.environ.get("SC_GOV_TARGET_USER_ID", "").strip()
        if not admin or not target_user or not target_pass:
            b.add_check(tc, "revoke_cross_node", "BLOCKED", "SC_ADMIN_TOKEN and SC_GOV_TARGET_USER/SC_GOV_TARGET_PASSWORD required")
            return
        pre_st, pre_tok = self.login(target_user, target_pass)
        if pre_st != 200 or not pre_tok:
            b.add_check(tc, "revoke_cross_node", "FAIL", "target login failed http=%s" % pre_st)
            return
        if not target_id:
            s, h, raw = self.req("GET", "/api/auth/user", token=pre_tok)
            obj = self.jbody(raw) or {}
            if isinstance(obj, dict):
                iv = obj.get("id")
                if isinstance(iv, dict):
                    target_id = str(iv.get("id") or "")
                elif iv is not None:
                    target_id = str(iv)
                if not target_id:
                    target_id = str(obj.get("userId") or "")
        if not target_id:
            b.add_check(tc, "revoke_cross_node", "FAIL", "target userId not resolvable")
            return
        base = self.base
        grant_url = os.environ.get("SC_GOV_GRANT_URL", base + "/api/admin/users/__USER_ID__/roles/SIMULATION_ENGINEER")
        revoke_url = os.environ.get("SC_GOV_REVOKE_URL", base + "/api/admin/users/__USER_ID__/roles/SIMULATION_ENGINEER")
        grant_url = grant_url.replace("{userId}", target_id).replace("__USER_ID__", target_id)
        revoke_url = revoke_url.replace("{userId}", target_id).replace("__USER_ID__", target_id)
        gmethod = os.environ.get("SC_GOV_GRANT_METHOD", "POST")
        rmethod = os.environ.get("SC_GOV_REVOKE_METHOD", "DELETE")
        s, h, raw = self.req(gmethod, grant_url, token=admin)
        if s not in (200, 201, 204):
            b.add_check(tc, "revoke_cross_node", "FAIL", "grant SIMULATION_ENGINEER expected 200/201/204, got %s" % s)
            return
        tok_after = ""
        t0 = time.time()
        while time.time() - t0 <= 5.0:
            st, tok_after = self.login(target_user, target_pass)
            if st == 200 and tok_after:
                s2, h2, _ = self.req("GET", "/api/simulation/models", token=tok_after)
                if s2 == 200:
                    break
            time.sleep(0.5)
        if not tok_after:
            b.add_check(tc, "revoke_cross_node", "FAIL", "target token unavailable after grant")
            return
        s2, h2, _ = self.req("GET", "/api/simulation/models", token=tok_after)
        if s2 != 200:
            b.add_check(tc, "revoke_cross_node", "FAIL", "grant not effective <=5s (models http=%s)" % s2)
            return
        s, h, raw = self.req(rmethod, revoke_url, token=admin)
        if s not in (200, 201, 204):
            b.add_check(tc, "revoke_cross_node", "FAIL", "revoke SIMULATION_ENGINEER expected 200/201/204, got %s" % s)
            return
        t0 = time.time()
        revoked = False
        while time.time() - t0 <= 5.0:
            s3, h3, raw3 = self.req("GET", "/api/simulation/models/built-in", token=tok_after)
            obj = self.jbody(raw3) or {}
            err = obj.get("simulationErrorCode") if isinstance(obj, dict) else None
            if s3 == 403 and err == "SIM-403-001":
                revoked = True
                break
            time.sleep(0.5)
        if not revoked:
            b.add_check(tc, "revoke_cross_node", "FAIL", "revoke not effective <=5s (last http=%s)" % s3)
            return
        ups = []
        bad = 0
        for _ in range(20):
            s4, h4, raw4 = self.req("GET", "/api/simulation/models/built-in", token=tok_after)
            obj = self.jbody(raw4) or {}
            err = obj.get("simulationErrorCode") if isinstance(obj, dict) else None
            if not (s4 == 403 and err == "SIM-403-001"):
                bad += 1
            u = self.upstream(h4)
            if u:
                ups.append(u)
        dist = sorted(set(ups))
        ok = bad == 0 and len(dist) >= 2
        b.add_check(tc, "revoke_cross_node", "PASS" if ok else "FAIL",
                    "revoked old JWT 20x bad=%d upstream=%s (distinct=%d, need >=2)" % (bad, ",".join(dist) or "none", len(dist)))

    # ---------------- TC-CLREG-0006 ----------------
    def tc_0006(self):
        tc = "TC-CLREG-0006"
        b = self.board
        b.emit("")
        b.emit("== %s: %s" % (tc, TC_TITLES[tc]))

        web_stop = os.environ.get("SC_WEB_STOP_CMD", "").strip()
        web_start = os.environ.get("SC_WEB_START_CMD", "").strip()
        if not web_stop or not web_start:
            b.add_check(tc, "webconsole_failover", "BLOCKED", "SC_WEB_STOP_CMD/SC_WEB_START_CMD not configured")
        else:
            rc = self.run_cmd(web_stop)
            if rc != 0:
                b.add_check(tc, "webconsole_failover", "FAIL", "web stop command rc=%s" % rc)
            else:
                time.sleep(1.0)
                ups = []
                bad = 0
                for _ in range(10):
                    s, h, _ = self.req("GET", "/")
                    if s != 200:
                        bad += 1
                    u = self.upstream(h)
                    if u:
                        ups.append(u)
                rc2 = self.run_cmd(web_start)
                rec_ok = False
                t0 = time.time()
                while time.time() - t0 <= 30.0:
                    s, h, _ = self.req("GET", "/")
                    if s == 200:
                        rec_ok = True
                        break
                    time.sleep(1.0)
                ups2 = set()
                final_ok = False
                if rec_ok:
                    # Docker DNS may still resolve the restarted container briefly;
                    # sample in a loop within 5s until both webconsole nodes reappear.
                    deadline = time.time() + 5.0
                    while True:
                        s, h, _ = self.req("GET", "/")
                        if s == 200:
                            final_ok = True
                            u = self.upstream(h)
                            if u:
                                ups2.add(u)
                        else:
                            final_ok = False
                        if (final_ok and len(ups2) >= 2) or time.time() >= deadline:
                            break
                        time.sleep(0.25)
                ok = bad == 0 and rc2 == 0 and rec_ok and final_ok and len(ups2) >= 2
                b.add_check(tc, "webconsole_failover", "PASS" if ok else "FAIL",
                            "stop-on requests bad=%d; start rc=%s rec_ok=%s final_ok=%s distinct_upstream=%d"
                            % (bad, rc2, rec_ok, final_ok, len(ups2)))

        sim1_stop = os.environ.get("SC_SIM1_STOP_CMD", "").strip()
        sim1_start = os.environ.get("SC_SIM1_START_CMD", "").strip()
        stok, _ = self.sim_token()
        if not sim1_stop or not sim1_start:
            b.add_check(tc, "sim_single_stop_recover", "BLOCKED", "SC_SIM1_STOP_CMD/SC_SIM1_START_CMD not configured")
        elif not stok:
            b.add_check(tc, "sim_single_stop_recover", "BLOCKED", "SC_TOKEN not configured")
        else:
            model_id = self._ensure_model(stok)
            if not model_id:
                b.add_check(tc, "sim_single_stop_recover", "FAIL", "cannot instantiate IEEE_14 for failover task")
            else:
                rc = self.run_cmd(sim1_stop)
                tid = self._submit_and_wait(stok, model_id, "sim1-failover", 60)
                rc2 = self.run_cmd(sim1_start)
                rec_ok = False
                t0 = time.time()
                while time.time() - t0 <= 30.0:
                    s, h, raw = self.req("POST", "/api/simulation/tasks", token=stok,
                                         body={"name": "sim1-recover-%d" % int(time.time()), "taskType": "LOAD_FLOW",
                                               "modelId": model_id, "parameters": {"mode": "AC"}})
                    if s == 202:
                        rec_ok = True
                        break
                    time.sleep(1.0)
                ok = rc == 0 and bool(tid) and rc2 == 0 and rec_ok
                b.add_check(tc, "sim_single_stop_recover", "PASS" if ok else "FAIL",
                            "stop rc=%s task=%s start rc=%s recovery_202=%s" % (rc, bool(tid), rc2, rec_ok))

        all_stop = os.environ.get("SC_SIM_STOP_CMD", "").strip()
        all_start = os.environ.get("SC_SIM_START_CMD", "").strip()
        ttok, _ = self.tenant_token()
        if not all_stop or not all_start:
            b.add_check(tc, "all_sim_stop_degrade", "BLOCKED", "SC_SIM_STOP_CMD/SC_SIM_START_CMD not configured")
        elif not stok:
            b.add_check(tc, "all_sim_stop_degrade", "BLOCKED", "SC_TOKEN not configured")
        elif not ttok:
            b.add_check(tc, "all_sim_stop_degrade", "BLOCKED", "tenant token unavailable")
        else:
            model_id = self._ensure_model(stok)
            if not model_id:
                b.add_check(tc, "all_sim_stop_degrade", "FAIL", "cannot instantiate IEEE_14 for degrade test")
            else:
                s, h, raw = self.req("GET", "/api/simulation/tasks?page=0&size=1", token=ttok)
                before_total = None
                obj = self.jbody(raw) or {}
                if isinstance(obj, dict):
                    t = obj.get("total", obj.get("totalElements"))
                    if isinstance(t, int):
                        before_total = t
                rc = self.run_cmd(all_stop)
                time.sleep(0.5)
                t0 = time.time()
                s, h, raw = self.req("POST", "/api/simulation/tasks", token=stok,
                                     body={"name": "allstop-%d" % int(time.time()), "taskType": "LOAD_FLOW",
                                           "modelId": model_id, "parameters": {"mode": "AC"}})
                elapsed = time.time() - t0
                obj = self.jbody(raw) or {}
                err = obj.get("simulationErrorCode") if isinstance(obj, dict) else None
                s_existing = None
                if self.ctx.get("task_id"):
                    s_existing, _, _ = self.req("GET", "/api/simulation/tasks/%s" % self.ctx["task_id"], token=stok)
                s_main, _, _ = self.req("GET", "/api/ruleChains?pageSize=5&page=0", token=ttok)
                s_list, _, raw_list = self.req("GET", "/api/simulation/tasks?page=0&size=1", token=ttok)
                after_total = None
                obj2 = self.jbody(raw_list) or {}
                if isinstance(obj2, dict):
                    t2 = obj2.get("total", obj2.get("totalElements"))
                    if isinstance(t2, int):
                        after_total = t2
                degrade_ok = (rc == 0 and s == 503 and err == "SIM-503-001"
                              and elapsed <= 2.0 and s_main == 200
                              and (s_existing is None or s_existing == 200)
                              and (before_total is None or after_total is None or before_total == after_total))
                b.add_check(tc, "all_sim_stop_degrade", "PASS" if degrade_ok else "FAIL",
                            "stop rc=%s submit http=%s err=%s elapsed=%.2fs existing=%s main=%s totals=%s->%s"
                            % (rc, s, err, elapsed, s_existing, s_main, before_total, after_total))
                rc2 = self.run_cmd(all_start)
                t0 = time.time()
                recovered = False
                while time.time() - t0 <= 30.0:
                    s2, h2, raw2 = self.req("POST", "/api/simulation/tasks", token=stok,
                                            body={"name": "allstop-recover-%d" % int(time.time()), "taskType": "LOAD_FLOW",
                                                  "modelId": model_id, "parameters": {"mode": "AC"}})
                    if s2 == 202:
                        recovered = True
                        break
                    time.sleep(1.0)
                rec_elapsed = time.time() - t0
                ok = rc2 == 0 and recovered and rec_elapsed <= 30.0
                b.add_check(tc, "all_sim_recover", "PASS" if ok else "FAIL",
                            "start rc=%s recovered_202=%s elapsed=%.2fs" % (rc2, recovered, rec_elapsed))
        return b.verdict(tc)

    def _ensure_model(self, stok):
        if self.ctx.get("model_id"):
            return self.ctx["model_id"]
        s, h, raw = self.req("POST", "/api/simulation/models/built-in/IEEE_14/instantiate", token=stok)
        obj = self.jbody(raw) or {}
        mid = str(obj.get("id") or "") if isinstance(obj, dict) else ""
        if s == 201 and UUID_RE.match(mid):
            self.ctx["model_id"] = mid
            return mid
        return ""

    def _submit_and_wait(self, stok, model_id, name, timeout):
        s, h, raw = self.req("POST", "/api/simulation/tasks", token=stok,
                             body={"name": "%s-%d" % (name, int(time.time())), "taskType": "LOAD_FLOW",
                                   "modelId": model_id, "parameters": {"mode": "AC"}})
        obj = self.jbody(raw) or {}
        tid = str(obj.get("id") or "") if isinstance(obj, dict) else ""
        if s != 202 or not UUID_RE.match(tid):
            return ""
        deadline = time.time() + timeout
        while time.time() < deadline:
            s2, h2, raw2 = self.req("GET", "/api/simulation/tasks/%s" % tid, token=stok)
            obj2 = self.jbody(raw2) or {}
            st = obj2.get("status") if isinstance(obj2, dict) else None
            if st == "SUCCEEDED":
                return tid
            if st in ("FAILED", "CANCELLED", "TIMEOUT"):
                return ""
            time.sleep(1.0)
        return ""

    # ---------------- TC-CLREG-0007 ----------------
    def tc_0007(self):
        tc = "TC-CLREG-0007"
        b = self.board
        b.emit("")
        b.emit("== %s: %s" % (tc, TC_TITLES[tc]))
        scale_cmd = os.environ.get("SC_SIM_SCALE_CMD", "").strip()
        admin = self.truthy["SC_ADMIN_TOKEN"]
        if not scale_cmd or "{replicas}" not in scale_cmd or not admin:
            missing = []
            if not scale_cmd or "{replicas}" not in scale_cmd:
                missing.append("SC_SIM_SCALE_CMD(with {replicas})")
            if not admin:
                missing.append("SC_ADMIN_TOKEN")
            b.add_check(tc, "scale_environment", "BLOCKED", "missing: %s" % ", ".join(missing))
            return b.verdict(tc)
        ops_url = os.environ.get("SC_OPS_URL", self.base + "/api/admin/simulation/ops")
        PER_REPLICA_CAPACITY = 12.0

        def _as_int(v):
            if isinstance(v, bool) or v is None:
                return None
            try:
                return int(v)
            except Exception:
                return None

        def _as_num(v):
            if isinstance(v, bool) or v is None:
                return None
            try:
                return float(v)
            except Exception:
                return None

        def ops_snapshot():
            s, h, raw = self.req("GET", ops_url, token=admin)
            if s != 200:
                return None, "ops http=%s" % s
            obj = self.jbody(raw)
            if not isinstance(obj, dict):
                return None, "ops response not a JSON object"
            replicas = obj.get("replicas")
            healthy = obj.get("healthyReplicas")
            total = obj.get("totalReplicas")
            capacity = obj.get("capacity")
            up_ids = []
            if isinstance(replicas, list):
                for r in replicas:
                    if not isinstance(r, dict):
                        continue
                    rid = str(r.get("replicaId") or r.get("replicaName") or r.get("name") or "")
                    st = str(r.get("status") or "")
                    if rid and st == "UP":
                        up_ids.append(rid)
            detail = "replicas=%s healthy=%s total=%s capacity=%s" % (
                ",".join(sorted(up_ids)) or "none", healthy, total, capacity)
            if not isinstance(replicas, list):
                return None, "ops missing replicas[]; " + detail
            snap = {
                "count": len(up_ids),
                "healthy": _as_int(healthy),
                "total": _as_int(total),
                "capacity": _as_num(capacity),
            }
            return snap, detail

        def snap_matches(snap, want):
            if not snap:
                return False
            if snap["count"] != want:
                return False
            if snap["healthy"] != want or snap["total"] != want:
                return False
            if snap["capacity"] is None:
                return False
            return abs(snap["capacity"] - want * PER_REPLICA_CAPACITY) <= 1e-4

        try:
            base_replicas = expected_sim_replicas()
        except ValueError as exc:
            b.add_check(tc, "scale_environment", "FAIL", str(exc))
            return b.verdict(tc)
        snap0, d0 = ops_snapshot()
        c0 = snap0["count"] if snap0 else None
        init_ok = snap_matches(snap0, base_replicas)
        b.add_check(tc, "initial_replicas", "PASS" if init_ok else "FAIL",
                    "initial ops expected replicas=%d healthy=%d total=%d capacity=%.0f, got count=%s (%s)"
                    % (base_replicas, base_replicas, base_replicas,
                       base_replicas * PER_REPLICA_CAPACITY, c0, d0))
        if not init_ok:
            return b.verdict(tc)

        for want, phase in ((3, "scale_up_3"), (2, "scale_down_2")):
            rc = self.run_cmd(scale_cmd.replace("{replicas}", str(want)), timeout=120)
            if rc != 0:
                b.add_check(tc, phase, "FAIL", "scale command rc=%s" % rc)
                continue
            t0 = time.time()
            converged = False
            last_d = ""
            while time.time() - t0 <= 30.0:
                snap, det = ops_snapshot()
                last_d = det
                if snap_matches(snap, want):
                    converged = True
                    break
                time.sleep(1.0)
            elapsed = time.time() - t0
            ok = converged and elapsed <= 30.0
            if want == 2 and converged:
                # ensure no stale third instance name remains
                s, h, raw = self.req("GET", ops_url, token=admin)
                if "simulation-service-3" in (raw or ""):
                    ok = False
                    last_d += "; stale simulation-service-3 present"
            if want == 3:
                if self.ctx.get("task_id"):
                    stok, _ = self.sim_token()
                    s_t, _, raw_t = self.req("GET", "/api/simulation/tasks/%s" % self.ctx["task_id"], token=stok)
                    if s_t != 200:
                        ok = False
                        last_d += "; existing task query http=%s" % s_t
                else:
                    b.add_check(tc, "task_continuity", "BLOCKED", "no existing taskId from TC-CLREG-0005")
                    ok = ok and False
            b.add_check(tc, phase, "PASS" if ok else "FAIL",
                        "target=%d converged=%s elapsed=%.2fs %s" % (want, converged, elapsed, last_d))
            if not ok:
                return b.verdict(tc)
        return b.verdict(tc)

    def run(self):
        # Dependency connectivity check first: do NOT count unreachable network as expected red-light.
        st, h, raw = self.req("GET", "/", timeout=5)
        if st is None:
            self.board.emit("== Live dependency check")
            self.board.emit("SC_BASE_URL unreachable (%s): %s" % (self.base, sanitize(raw)))
            for tc in ("TC-CLREG-0002", "TC-CLREG-0003", "TC-CLREG-0004", "TC-CLREG-0005", "TC-CLREG-0006", "TC-CLREG-0007"):
                self.board.add_check(tc, "base_dependency", "BLOCKED", "SC_BASE_URL unreachable; not treated as red-light or pass")
                self.board.verdict(tc)
            self.archive()
            return 1
        self.tc_0002()
        self.tc_0004()
        self.tc_0005()
        self.tc_0003()
        self.tc_0006()
        self.tc_0007()
        self.archive()
        verdicts = {}
        for r in self.board.records:
            verdicts.setdefault(r["tc"], set()).add(r["status"])
        overall = []
        for tc in ("TC-CLREG-0002", "TC-CLREG-0003", "TC-CLREG-0004", "TC-CLREG-0005", "TC-CLREG-0006", "TC-CLREG-0007"):
            rows = [r for r in self.board.records if r["tc"] == tc]
            if any(x["status"] == "FAIL" for x in rows):
                v = "FAIL"
            elif any(x["status"] == "BLOCKED" for x in rows):
                v = "BLOCKED"
            else:
                v = "PASS"
            overall.append((tc, v))
            print("[%s] SUMMARY = %s" % (tc, v))
        bad = [tc for tc, v in overall if v != "PASS"]
        print("live: %s" % ("all checks passed" if not bad else "blocked/failed TCs: %s" % ",".join(bad)))
        return 0 if not bad else 1

    def archive(self):
        ev = os.environ.get("SC_EVIDENCE_DIR", str(SCRIPT_DIR / "evidence")).strip()
        try:
            p = Path(ev)
            p.mkdir(parents=True, exist_ok=True)
            out = p / ("sprint4-live-%s.log" % time.strftime("%Y%m%d-%H%M%S"))
            out.write_text("\n".join(self.board.lines) + "\n", encoding="utf-8")
            print("evidence: %s" % out)
        except Exception as exc:
            print("evidence write failed: %s" % sanitize(exc))


def main():
    ap = argparse.ArgumentParser(description="Sprint 4 (4.4.5) Track B regression + EC1 smoke (stdlib only)")
    g = ap.add_mutually_exclusive_group(required=True)
    g.add_argument("--fixtures-only", action="store_true", help="offline fixture/manifest self-check")
    g.add_argument("--topology", metavar="JSON", help="validate host-exported compose config JSON (read-only)")
    g.add_argument("--live", action="store_true", help="run live assertions through SC_BASE_URL gateway")
    args = ap.parse_args()
    if args.fixtures_only:
        sys.exit(run_fixtures_only())
    if args.topology:
        sys.exit(run_topology(args.topology))
    if args.live:
        sys.exit(Live().run())
    sys.exit(2)


if __name__ == "__main__":
    main()
