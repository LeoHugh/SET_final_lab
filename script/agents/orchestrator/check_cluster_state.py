"""Additional HTTP and state continuity measurements for the seeded local 4.4.5 project.
Requires the 4.4.4 numerical fixtures. Never run against shared data.
"""

import argparse
import hashlib
import json
from pathlib import Path
import subprocess
import time
import uuid
from run_demo_cluster import call, creds, submit


def result(token, task):
    url = "/api/simulation/tasks/" + task
    deadline = time.monotonic() + 100
    while time.monotonic() < deadline:
        rc, node, b = call(url, token)
        if rc != 200:
            raise RuntimeError("task read: " + str(rc))
        if b["status"] == "SUCCEEDED":
            break
        if b["status"] in ("FAILED", "CANCELLED", "TIMED_OUT"):
            raise RuntimeError(b["status"])
        time.sleep(0.35)
    else:
        raise TimeoutError("no terminal result")
    rc, node, data = call(url + "/result", token)
    if rc != 200:
        raise RuntimeError("result read: " + str(rc))
    digest = hashlib.sha256(json.dumps(data, sort_keys=True, separators=(",", ":")).encode()).hexdigest()
    return node, data, digest


def check_power(token):
    saved = None
    for n in (14, 30, 118):
        rc, _, b = call(
            f"/api/simulation/models/built-in/IEEE_{n}/instantiate",
            token,
            {"name": "s4-" + uuid.uuid4().hex[:12]},
        )
        if rc != 201:
            raise RuntimeError("instantiate: " + str(rc))
        for mode in ("AC", "DC"):
            args = (
                token,
                b["id"],
                uuid.uuid4().hex,
                "s4-losses",
                {"mode": mode, "maxIterations": 30, "tolerance": 1e-6, "loadScale": 1.0},
            )
            rc, node, task = submit(*args)
            if rc != 202:
                raise RuntimeError("submit: " + str(rc))
            node, data, digest = result(token, task["id"])
            summary = data["loadFlow"]["summary"]
            loss = summary["totalLossMw"]
            path = Path("tests/qa-suite/regression-powsybl/ieee") / f"ieee{n}-{mode.lower()}-baseline.json"
            ref = json.loads(path.read_text(encoding="utf8"))["losses"]["activePowerMw"]
            passed = abs(loss - ref) <= 1e-4 or (ref != 0 and abs((loss - ref) / ref) <= 1e-4)
            print(
                f"IEEE_{n} {mode} task={task['id']} node={node} lossMW={loss} expected={ref} status={'PASS' if passed else 'FAIL'} resultCanonicalSha256={digest}",
                flush=True,
            )
            if not passed:
                raise ValueError("loss tolerance")
            if saved is None:
                saved = args, task["id"], digest
    return saved


def check_failover(token, saved):
    args, tid, digest = saved
    core = "sconnect445-core-1"
    redis = "sconnect445-sim-redis-1"

    def docker(*cmd):
        return subprocess.check_output(["docker", *cmd], text=True).strip()

    if docker("exec", redis, "redis-cli", "--raw", "config", "get", "appendonly").splitlines()[-1] != "yes":
        raise RuntimeError("AOF disabled")
    print("Simulation Redis appendonly=yes")
    for container in [core, redis]:
        if (
            docker("inspect", "--format", '{{index .Config.Labels "com.docker.compose.project"}}', container)
            != "sconnect445"
        ):
            raise RuntimeError("wrong compose project")
    try:
        docker("stop", "-t", "10", core)
        start = time.monotonic()
        reads = [call("/api/simulation/tasks/" + tid, token, timeout=5) for _ in range(20)]
        elapsed = time.monotonic() - start
        nodes = {x[1] for x in reads}
        print(
            f"Core-1 stopped, 20 reads in {elapsed:.3f}s nodes={nodes} HTTP={[x[0] for x in reads]}", flush=True
        )
        if len(nodes) != 1 or elapsed > 5 or any(x[0] != 200 or x[2]["status"] != "SUCCEEDED" for x in reads):
            raise RuntimeError("Core-2 takeover")
        for stage in ["one Core", "one Core and Redis restarted"]:
            if stage.endswith("restarted"):
                docker("restart", "-t", "8", redis)
                for _ in range(32):
                    if docker("inspect", "--format", "{{.State.Health.Status}}", redis) == "healthy":
                        break
                    time.sleep(0.5)
                else:
                    raise RuntimeError("Redis unhealthy")
            # During Redis recovery a stale pool connection may cause a 503.
            # Record each failed attempt and only replay the *same keyed request*.
            began = time.monotonic()
            while True:
                rc, node, task = submit(*args)
                seconds = time.monotonic() - began
                print(stage, "keyed attempt", rc, "elapsed", round(seconds, 3), "s", flush=True)
                if rc != 503 or seconds >= 20 or not stage.endswith("restarted"):
                    break
                time.sleep(0.5)
            if rc != 202 or task.get("id") != tid:
                raise RuntimeError("idempotency continuity: " + str(rc))
            readnode, _, h = result(token, tid)
            print(
                stage,
                "replay HTTP",
                rc,
                "same task",
                tid,
                "same SHA256",
                h == digest,
                "upstream",
                readnode,
                flush=True,
            )
            if h != digest:
                raise RuntimeError("result changed")
    finally:
        docker("start", core)
        for _ in range(115):
            if docker("inspect", "--format", "{{.State.Health.Status}}", core) == "healthy":
                break
            time.sleep(1)
        else:
            raise RuntimeError("Core-1 unhealthy after recovery")


def check_logout(t):
    rc, node, _ = call("/api/auth/logout", t, method="POST")
    print("logout HTTP", rc, node)
    if rc not in [200, 204]:
        raise RuntimeError("logout failed")
    time.sleep(1)
    statuses = set()
    for i in range(12):
        c, n, b = call("/api/simulation/tasks?pageSize=5&page=0", t)
        statuses.add((n, c, b.get("simulationErrorCode") or b.get("code") or (b.get("error") or {}).get("code")))
    print("post logout responses", statuses, flush=True)
    if len({n for n, _, _ in statuses}) != 2 or any(
        (code, err) != (401, "SIM-401-001") for _, code, err in statuses
    ):
        raise RuntimeError("logout consistency")


if __name__ == "__main__":
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument(
        "--demo-faults",
        action="store_true",
        help="Stop the first test Core, restart test simulation Redis, and restore services",
    )
    p.add_argument("--logout-only", action="store_true")
    a = p.parse_args()
    token = creds()["SC_TOKEN"]
    if not a.logout_only:
        record = check_power(token)
        if a.demo_faults:
            check_failover(token, record)
    check_logout(token)
