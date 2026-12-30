"""Bounded infrastructure probes. Only operates on a fresh, dedicated Compose project."""
import argparse
from collections import Counter
import os
from pathlib import Path
import secrets
import subprocess
import time
import tempfile
import urllib.request
import urllib.error
import json

parser = argparse.ArgumentParser()
parser.add_argument("--file", type=Path, default=Path("deliverable/productservices/config/cluster/compose.yml"))
parser.add_argument("--keep", action="store_true")
args = parser.parse_args()
project = "sc445-probe-" + secrets.token_hex(3)
scratch = tempfile.TemporaryDirectory()
# Override the external network only in this probe. No traffic reaches an existing Core.
override = Path(scratch.name) / "isolated.json"
override.write_text(json.dumps({"networks": {"sconnect_net": {"name": project + "-private",
                                                             "external": False}}}), encoding="utf-8")
compose = ["docker", "compose", "-p", project, "-f", str(args.file.resolve()), "-f", str(override)]


def run(*cmd):
    return subprocess.check_output(cmd, encoding="utf-8", stderr=subprocess.STDOUT).strip()


def dc(*cmd):
    try:
        return run(*compose, *cmd)
    except subprocess.CalledProcessError as e:
        print(e.output[-1300:])
        raise


def wait_for(check, timeout=40):
    until = time.monotonic() + timeout
    while time.monotonic() < until:
        try:
            if check():
                return
        except (OSError, subprocess.CalledProcessError, AssertionError):
            pass
        time.sleep(.5)
    raise TimeoutError(check.__name__)


def web():
    request = urllib.request.Request("http://127.0.0.1:28200/", headers={"X-SC-Upstream": "untrusted"})
    with urllib.request.urlopen(request, timeout=4) as response:
        node = response.headers.get("X-SC-Upstream")
        assert node and node != "untrusted", "missing gateway instance information"
        assert response.status == 200 and b"<html" in response.read().lower()
        return node


def redis(*cmd):
    return dc("exec", "-T", "sim-redis", "redis-cli", "--raw", *cmd)


def check_web():
    return bool(web())


def check_redis():
    return redis("PING") == "PONG"


def main():
    print("Disposable probe project", project, flush=True)
    dc("config", "--quiet")
    dc("up", "-d", "--no-deps", "--pull", "never", "gateway", "webconsole", "sim-redis")
    wait_for(check_redis)
    assert redis("config", "get", "appendonly").splitlines()[-1] == "yes"
    k = "sprint4:" + secrets.token_hex(8)
    assert redis("SET", k, project, "EX", "180") == "OK"
    dc("up", "-d", "--no-deps", "--force-recreate", "--pull", "never", "sim-redis")
    wait_for(check_redis)
    assert redis("GET", k) == project
    print("Redis AOF enabled, key survived container replacement", flush=True)
    wait_for(check_web)
    for uri in ("/api", "/api/simulation/tasks"):
        try:
            with urllib.request.urlopen("http://127.0.0.1:28200" + uri, timeout=5):
                raise AssertionError("Request succeeded without Core")
        except urllib.error.HTTPError as exc:
            assert exc.code == 503, exc.code
            assert json.loads(exc.read())["code"] == "SIM-503-001"
            assert not exc.headers.get("X-SC-Upstream")
    print("No Core: HTTP 503 SIM-503-001, no upstream header", flush=True)
    time.sleep(3)
    before = Counter(web() for _ in range(20))
    print("20 real WebUI requests", dict(before), flush=True)
    assert len(before) == 2
    nodes = dc("ps", "-q", "webconsole").splitlines()
    assert len(nodes) == 2
    run("docker", "stop", "-t", "1", nodes[0])
    t0 = time.monotonic()
    wait_for(check_web, 5)
    after = Counter(web() for _ in range(20))
    print("20 requests with a single WebUI", dict(after), "elapsed", round(time.monotonic()-t0, 3), flush=True)
    assert len(after) == 1
    run("docker", "start", nodes[0])
    wait_for(lambda: len({web() for _ in range(10)}) == 2, 30)
    print("WebUI rejoined DNS and load balancer. No Core or solver tested by this probe.")


if __name__ == "__main__":
    try:
        main()
    except Exception:
        print(dc("logs", "--tail", "5", "gateway", "webconsole")[-1200:])
        raise
    finally:
        if not args.keep:
            # Only the random probe project owns these disposable volumes.
            dc("down", "--volumes")
        scratch.cleanup()
