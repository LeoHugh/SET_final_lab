"""Run all Sprint 4 black-box checks against a dedicated local demo cluster.

Creates a separate tenant and disposable users. Never run on a shared installation.
The fault controller targets only the sconnect445 project. This host wrapper keeps
the admin password and account file out of tester containers and command lines.
"""

import argparse
import urllib.request
import urllib.error
import uuid
import json
import os
from pathlib import Path
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[3]
os.chdir(ROOT)
RUNNER = Path(__file__).with_name("verify_cluster.py")
TRACKS = ("integration", "regression-sconnect", "regression-powsybl")


base = "http://127.0.0.1:28200"


def accounts():
    return dict(
        l.split("=", 1)
        for l in Path("script/xaccount").read_text("utf8").splitlines()
        if l and not l.startswith("#") and "=" in l
    )


def call(path, token=None, data=None, method=None, headers=None, timeout=18):
    h = {"Content-Type": "application/json", "Accept": "application/json"}
    if token:
        h["X-Authorization"] = "Bearer " + token
    h.update(headers or {})
    req = urllib.request.Request(
        base + path, None if data is None else json.dumps(data).encode(), h, method=method
    )
    try:
        res = urllib.request.urlopen(req, timeout=timeout)
    except urllib.error.HTTPError as e:
        res = e
    with res as r:
        b = r.read()
        try:
            body = json.loads(b)
        except:
            body = b.decode("utf8", errors="ignore") if path.endswith("activationLink") else {}
        return r.status, r.headers.get("X-SC-Upstream"), body


def login(u, p):
    code, node, body = call("/api/auth/login", data={"username": u, "password": p})
    if code != 200:
        raise ValueError("login rc=" + str(code))
    return body["token"]


def creds():
    acc = accounts()
    return {
        "SC_TOKEN": login("sim@sconnect.org", "simulation"),
        "SC_ADMIN_TOKEN": login(acc["SC_ADMIN_EMAIL"], acc["SC_ADMIN_PASSWORD"]),
        "SC_CUSTOMER_TOKEN": login("customer@sconnect.org", "customer"),
        "SC_TENANT_TOKEN": login("tenant@sconnect.org", "tenant"),
    }


def uid(token):
    code, _, user = call("/api/auth/user", token)
    if code != 200:
        raise ValueError(code)
    return user["id"]["id"]


def create_model(token):
    c, node, b = call(
        "/api/simulation/models/built-in/IEEE_14/instantiate",
        token,
        {"name": "s4-probe-" + uuid.uuid4().hex[:10]},
    )
    if c != 201:
        raise RuntimeError("model status " + str(c) + " code=" + str(b.get("code", b.get("errorCode"))))
    return b["id"]


def submit(token, model, k=None, name="smoke", params=None):
    return call(
        "/api/simulation/tasks",
        token,
        {
            "modelId": model,
            "name": name,
            "taskType": "LOAD_FLOW",
            "parameters": params
            or {"mode": "AC", "maxIterations": 30, "tolerance": 0.000001, "loadScale": 1.0},
        },
        headers={"Idempotency-Key": k} if k else {},
    )


def provision():
    acc = accounts()
    import secrets, urllib.parse

    cfg = {}

    def ok(msg, res):
        code, node, b = res
        print(msg, code, flush=True)
        if not 200 <= code <= 299:
            if isinstance(b, dict):
                print("error code", b.get("code", b.get("errorCode")), "fields", list(b.keys())[:6])
            raise SystemExit(1)
        return b

    admin = login(acc["SC_ADMIN_EMAIL"], acc["SC_ADMIN_PASSWORD"])
    tenant_user = login("tenant@sconnect.org", "tenant")
    current = call("/api/auth/user", tenant_user)[2]["tenantId"]
    if "tenantB" not in cfg:
        cfg["tenantB"] = ok(
            "new local tenant",
            call("/api/tenant", admin, {"title": "Sprint4 test " + secrets.token_hex(5), "region": "Global"}),
        )["id"]

    def adduser(key, tenant, role, caller):
        if key not in cfg:
            email = "lab-" + secrets.token_hex(7) + "@example.org"
            password = "Starter!6" + secrets.token_hex(13)
            payload = {
                "email": email,
                "authority": role,
                "tenantId": tenant,
                "firstName": "Sprint",
                "lastName": "Test",
            }
            user = ok("create " + key, call("/api/user?sendActivationMail=false", caller, payload))
            cfg[key] = {"email": email, "password": password, "id": user["id"]["id"]}
        u = cfg[key]
        if not u.get("active"):
            link = ok(
                "activation link",
                call("/api/user/" + u["id"] + "/activationLink", caller, headers={"Accept": "text/plain"}),
            )
            query = urllib.parse.parse_qs(urllib.parse.urlsplit(link).query)
            confirm = ok(
                "activate",
                call(
                    "/api/noauth/activate?sendActivationMail=false",
                    data={"activateToken": query["activateToken"][0], "password": u["password"]},
                ),
            )
            u["active"] = True
        t = login(u["email"], u["password"])
        print("authenticated", key, call("/api/auth/user", t)[2].get("authority"))
        return t

    badmin = adduser("tenantAdminB", cfg["tenantB"], "TENANT_ADMIN", admin)
    bt = adduser("engineerB", cfg["tenantB"], "SIMULATION_ENGINEER", badmin)
    gov = adduser("governance", current, "SIMULATION_ENGINEER", tenant_user)
    return cfg


def environment(cfg, track):
    g = cfg["governance"]
    cred = creds()
    rolepath = "/api/admin/users/" + g["id"] + "/roles/SIMULATION_ENGINEER"
    if call(rolepath, cred["SC_ADMIN_TOKEN"], method="POST")[0] != 200:
        raise RuntimeError("role grant failed")
    cred["SC_TENANT_B_TOKEN"] = login(cfg["engineerB"]["email"], cfg["engineerB"]["password"])
    cred["SC_GOV_TARGET_USER"] = g["email"]
    cred["SC_GOV_TARGET_USER_ID"] = g["id"]
    cred["SC_GOV_TARGET_PASSWORD"] = g["password"]
    cred["SC_HTTP_TIMEOUT"] = "18"
    if track == "integration":
        cred["SC_TOKEN"] = login(g["email"], g["password"])
    cred["SC_ENG_USER_ID"] = uid(cred["SC_TOKEN"])
    cred["SC_MODEL_ID"] = create_model(cred["SC_TOKEN"])
    c, _, b = submit(cred["SC_TOKEN"], cred["SC_MODEL_ID"])
    if c != 202:
        raise RuntimeError("setup task failed: " + str(c))
    cred["SC_CROSS_TENANT_TASK_ID"] = b["id"]
    return {**os.environ, **cred}


def run_three(cfg, label):
    """Repeat the 100-request admission test with a third real worker."""
    scale = [sys.executable, "-B", "script/cluster.py", "scale", "--replicas"]
    failed = False
    try:
        subprocess.run([*scale, "3"], check=True)
        for track in ("integration", "regression-powsybl"):
            env = environment(cfg, track)
            env.update(SIM_REPLICAS="3", SC_EXPECT_REPLICAS="3", SC_EXPECTED_CAPACITY="36")
            result = subprocess.run(
                [
                    sys.executable,
                    "-B",
                    str(RUNNER),
                    "live",
                    "--faults",
                    "--round",
                    label + "-n3",
                    "--track",
                    track,
                ],
                env=env,
            )
            failed |= result.returncode != 0
    finally:
        subprocess.run([*scale, "2"], check=True)
    return failed


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--demo-faults",
        action="store_true",
        required=True,
        help="Create local test accounts, stop and restart replicas, and scale workers",
    )
    parser.add_argument("--round", required=True)
    parser.add_argument("--repeat", type=int, default=1)
    parser.add_argument(
        "--three-replicas",
        action="store_true",
        help="Add integration and numerical regression at N=3 and restore N=2",
    )
    args = parser.parse_args()
    if not (1 <= args.repeat <= 10):
        parser.error("repeat must be between 1 and 10")
    common = [sys.executable, "-B", str(RUNNER)]
    subprocess.run([*common, "topology", "--round", args.round], check=True)
    cfg = provision()
    failed = False
    for i in range(args.repeat):
        label = f"{args.round}-{i+1}"
        for track in TRACKS:
            result = subprocess.run(
                [*common, "live", "--faults", "--round", label, "--track", track], env=environment(cfg, track)
            )
            failed |= result.returncode != 0
    if args.three_replicas:
        failed |= run_three(cfg, args.round)
    return int(failed)


if __name__ == "__main__":
    sys.exit(main())
