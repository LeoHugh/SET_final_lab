"""Run black-box Sprint 4 tests on a sanitized Compose topology or a real gateway."""

from __future__ import annotations

import argparse
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import contextlib
import re
from live_control import LiveControl

TRACKS = ("integration", "regression-sconnect", "regression-powsybl")
PUBLIC = {
    "SC_SERVICE_TYPE",
    "SC_SIM_DISCOVERY_HOST",
    "SC_SIM_KAFKA_ENABLED",
    "SC_SIM_CLUSTER_ENABLED",
    "SC_SIM_SERVICE_VERSION",
    "SC_SIM_DISCOVERY_PORT",
    "SC_SIM_INTERNAL_URLS",
    "SC_SIM_DISCOVERY_ENABLED",
    "SC_SIM_REDIS_HOST",
    "SERVICE_ID",
    "HTTP_BIND_PORT",
    "REDIS_HOST",
    "CORE_HTTP_PORT",
    "SC_SIM_MAX_CONCURRENT",
    "SC_SIM_QUEUE_CAPACITY",
}


def topology(root: Path, baseline: bool) -> dict:
    """Never expose source files, secret variables, or host filesystem paths to QA."""
    with tempfile.TemporaryDirectory() as work:
        target = Path(work)
        if baseline:
            # --no-env-resolution is unavailable on older Compose. Render the tagged
            # app with empty runtime env files: only declaration structure is tested.
            cmd = ["git", "show", "4.4.4:script/deploy/app.yml"]
            content = subprocess.check_output(cmd, cwd=root).decode("utf-8")
            cfg = target / "app.yml"
            cfg.write_text(content, encoding="utf-8")
            env = target / ".generated/env"
            env.mkdir(parents=True)
            for f in (root / "script/deploy/env").glob("*.env"):
                (env / f.name).touch()
        else:
            cfg = root / "deliverable/productservices/config/cluster/compose.yml"
        args = ["docker", "compose", "-f", str(cfg), "config", "--format", "json"]
        services = json.loads(subprocess.check_output(args, cwd=root))["services"]
        out = {}
        for name, service in services.items():
            record = {k: service[k] for k in ("image", "container_name", "ports", "deploy") if k in service}
            record["environment"] = {k: v for k, v in service.get("environment", {}).items() if k in PUBLIC}
            record["volumes"] = [
                {k: v for k, v in vol.items() if k in ("type", "target", "read_only")}
                for vol in service.get("volumes", [])
            ]
            if name == "sim-redis":
                args = service.get("command", [])
                record["command"] = [x for x in args if x in ("redis-server", "--appendonly", "yes", "no")]
            out[name] = record
        return {"services": out}


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("mode", choices=["red", "topology", "live"])
    parser.add_argument("--root", type=Path, default=Path.cwd())
    parser.add_argument("--round", default="1")
    parser.add_argument(
        "--faults", action="store_true", help="Allow restarts/scaling in the local sconnect445 test project"
    )
    parser.add_argument("--track", choices=TRACKS)
    args = parser.parse_args()
    if not args.round.replace("-", "").replace("_", "").isalnum():
        parser.error("invalid round name")
    root = args.root.resolve()
    red = args.mode == "red"
    live = args.mode == "live"
    dest = root / "reports/sprint4" / ("red-light" if red else "stage4-logs")
    dest.mkdir(parents=True, exist_ok=True)
    ok = True
    with contextlib.ExitStack() as stack:
        work = stack.enter_context(tempfile.TemporaryDirectory())
        controller = None
        if live and args.faults:
            controller = stack.enter_context(LiveControl(root, dest / f"faults-{args.round}.txt"))
        snap = Path(work) / "topology.json"
        data = topology(root, red)
        snap.write_text(json.dumps(data, indent=2)+"\n", encoding="utf-8", newline="\n")
        (dest / f"{args.mode}-{args.round}.json").write_bytes(snap.read_bytes())
        for name in ([args.track] if args.track else TRACKS):
            track = root / "tests/qa-suite" / name
            base = [
                "docker",
                "run",
                "--rm",
                "--read-only",
                "--tmpfs",
                "/tmp",
                "--cap-drop=ALL",
                "--security-opt=no-new-privileges",
                "-e",
                "PYTHONDONTWRITEBYTECODE=1",
                "--mount",
                f"type=bind,source={track},target=/qa,readonly",
                "-w",
                "/qa",
            ]
            if name == "regression-powsybl" and live:
                base += ["-e", "REGB_S4_LOG_DIR=/tmp/evidence"]
            if name == "regression-sconnect":
                base += ["-e", "SC_EVIDENCE_DIR=/tmp/evidence"]
                base += ["--mount", f"type=bind,source={track.parent / 'ec1'},target=/ec1,readonly"]
            if not live:
                base += [
                    "--network",
                    "none",
                    "--mount",
                    f"type=bind,source={snap},target=/topology.json,readonly",
                ]
            else:
                base += [
                    "--add-host=host.docker.internal:host-gateway",
                    "-e",
                    "SC_BASE_URL=http://host.docker.internal:28200",
                ]
                base += [
                    "--mount",
                    f"type=bind,source={snap},target=/topology.json,readonly",
                    "-e",
                    "SC_TOPOLOGY=/topology.json",
                    "-e",
                    "SC_HTTP_TRANSPORT_URL=http://host.docker.internal:28281",
                ]
                if controller:
                    base += controller.flags()
                for var in (
                    "SC_TOKEN",
                    "SC_ADMIN_TOKEN",
                    "SC_OTHER_TOKEN",
                    "SC_TENANT_TOKEN",
                    "SC_MODEL_ID",
                    "SC_ENG_USER_ID",
                    "SC_TENANT_B_TOKEN",
                    "SC_CUSTOMER_TOKEN",
                    "SC_CROSS_TENANT_TASK_ID",
                    "SC_GOV_TARGET_USER",
                    "SC_GOV_TARGET_USER_ID",
                    "SC_GOV_TARGET_PASSWORD",
                    "SC_HTTP_TIMEOUT",
                    "SC_SCALE_PROBE",
                    "SC_EXPECTED_CAPACITY",
                    "SC_EXPECT_REPLICAS",
                    "SC_REVOKE_PATH",
                    "SC_GRANT_PATH",
                ):
                    if os.environ.get(var):
                        base += ["-e", var]
            for check in (["--live"] if live else ["--fixtures-only", "--topology"]):
                # The committed 4.4.5 fixture always describes the default topology.
                runtime = (
                    ["-e", "SIM_REPLICAS"]
                    if check != "--fixtures-only" and "SIM_REPLICAS" in os.environ
                    else []
                )
                cmd = base + runtime + ["python:3.12-slim", "bash", "run-sprint4.sh", check]
                if check == "--topology":
                    cmd += ["/topology.json"]
                r = subprocess.run(
                    cmd, capture_output=True, text=True, encoding="utf-8", errors="replace", timeout=480
                )
                output = (r.stdout + "\n" + r.stderr).strip()
                for key, value in os.environ.items():
                    if key.startswith("SC_") and key.endswith(("TOKEN", "PASSWORD", "USER")) and value:
                        output = output.replace(value, "[redacted]")
                output = re.sub(r"eyJ[\w-]+\.[\w-]+\.[\w-]+", "[JWT]", output)
                output = re.sub(r"[\w.+-]+@[\w.-]+\.[A-Za-z]+", "[account]", output)
                status = r.returncode
                summary = f"{name} bash run-sprint4.sh {check}  rc={status}"
                print(summary, flush=True)
                (dest / f"{name}-{args.mode}-{args.round}-{check[2:]}.txt").write_text(
                    summary + "\n" + output + "\n", encoding="utf-8", newline="\n"
                )
                if red and check == "--topology":
                    ok &= status == 1 and "TC-" in output and "Traceback" not in output
                else:
                    ok &= status == 0
    return 0 if ok else 1


if __name__ == "__main__":
    sys.exit(main())
