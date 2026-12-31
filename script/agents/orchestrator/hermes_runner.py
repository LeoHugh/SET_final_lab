#!/usr/bin/env python3
"""
Hermes Multi-Agent Container Runner (Strict Single-Role Isolation + Hot Reuse).

Drives the 6 isolated SConnect x PowSyBl roles inside Docker:
  - ba, scrum-master, tester-int, tester-reg-a, tester-reg-b -> hermes-agent:exp01
  - dev                                                      -> hermes-dev:4.4

Key guarantees:
  1. Strict single-role physical isolation: before starting or reusing role R,
     every other `hermes-*` container is forcibly removed.
  2. Exact directory write boundaries mirroring `script/xagent.{ps1,sh}`:
     - `tester-*` NEVER sees `deliverable/` (physical black-box isolation).
     - `dev` mounts `deliverable/connectivity/` read-only.
     - Initial assignment documents (`--assignment-dir`) are mounted read-only at
       `/workspace/assignment` so agents can ingest raw course requirements directly.
  3. Same-role hot container reuse: consecutive turns for the same role execute via
     `docker exec` with 0s cold start.
  4. Per-role model & API key injection (supports stronger coding model for `dev`
     and economical models for `ba` / `tester-*` / `scrum-master`).
"""

from __future__ import annotations

import json
import os
import pathlib
import platform
import subprocess
import time
from dataclasses import dataclass
from typing import Dict, Optional

ALL_ROLES = ("ba", "dev", "scrum-master", "tester-int", "tester-reg-a", "tester-reg-b")
DEFAULT_VOLUME = "hermes-exp01-data-v2"
DEFAULT_M2_VOLUME = "sconnect-dev-m2"
DEFAULT_BASE_IMAGE = "hermes-agent:exp01"
DEFAULT_DEV_IMAGE = "hermes-dev:4.4"


@dataclass(frozen=True)
class RoleModelConfig:
    provider: str
    model: str
    base_url: str = ""
    max_turns: int = 40
    env_vars: Optional[Dict[str, str]] = None


def parse_dotenv(path: str | pathlib.Path) -> Dict[str, str]:
    """Parse a simple KEY=VALUE .env file (ignoring comments and blank lines)."""
    result: Dict[str, str] = {}
    p = pathlib.Path(path)
    if not p.exists():
        return result
    for raw in p.read_text(encoding="utf-8").splitlines():
        line = raw.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        k, v = line.split("=", 1)
        k = k.strip()
        v = v.strip().strip('"').strip("'")
        if k:
            result[k] = v
    return result


def resolve_role_model_config(env_map: Dict[str, str], role: str) -> RoleModelConfig:
    """Resolve model provider/name/base_url/API env vars for a role, honoring DEV_* overrides."""
    prefix = "DEV_" if role == "dev" else ""
    provider = env_map.get(f"{prefix}LLM_PROVIDER") or env_map.get("LLM_PROVIDER", "deepseek")
    model = env_map.get(f"{prefix}LLM_MODEL") or env_map.get("LLM_MODEL", "deepseek-chat")
    base_url = env_map.get(f"{prefix}LLM_BASE_URL")
    if base_url is None:
        base_url = env_map.get("LLM_BASE_URL", "")
    max_turns = int(env_map.get(f"{prefix}AGENT_MAX_TURNS") or env_map.get("AGENT_MAX_TURNS", "40"))

    role_env: Dict[str, str] = {}
    for key in (
        "OPENAI_API_KEY",
        "OPENAI_BASE_URL",
        "DEEPSEEK_API_KEY",
        "OPENROUTER_API_KEY",
        "ANTHROPIC_API_KEY",
        "GEMINI_API_KEY",
        "HTTP_PROXY",
        "HTTPS_PROXY",
        "NO_PROXY",
    ):
        override = env_map.get(f"{prefix}{key}") if prefix else None
        val = override if override else env_map.get(key)
        if val:
            role_env[key] = val

    # Convenience alias: LLM_API_KEY -> provider-specific standard env var
    generic_key = (env_map.get(f"{prefix}LLM_API_KEY") if prefix else None) or env_map.get("LLM_API_KEY")
    if generic_key:
        p_low = provider.lower()
        if "deepseek" in p_low:
            role_env.setdefault("DEEPSEEK_API_KEY", generic_key)
        elif "anthropic" in p_low:
            role_env.setdefault("ANTHROPIC_API_KEY", generic_key)
        elif "openrouter" in p_low:
            role_env.setdefault("OPENROUTER_API_KEY", generic_key)
        elif "gemini" in p_low or "google" in p_low:
            role_env.setdefault("GEMINI_API_KEY", generic_key)
        else:
            role_env.setdefault("OPENAI_API_KEY", generic_key)

    return RoleModelConfig(
        provider=provider,
        model=model,
        base_url=base_url,
        max_turns=max_turns,
        env_vars=role_env,
    )


def stop_all_hermes() -> None:
    """Stop and remove every hermes-* role container to guarantee clean isolation or free RAM."""
    names = [f"hermes-{r}" for r in ALL_ROLES]
    subprocess.run(["docker", "rm", "-f", *names], capture_output=True)


def _is_container_running(name: str) -> bool:
    r = subprocess.run(["docker", "inspect", "-f", "{{.State.Running}}", name], capture_output=True, text=True)
    return r.returncode == 0 and r.stdout.strip().lower() == "true"


def _sync_profile_and_task(
    repo: str,
    role: str,
    task_text: str,
    *,
    volume: str = DEFAULT_VOLUME,
    model_cfg: Optional[RoleModelConfig] = None,
    reset_gateway_state: bool = False,
) -> None:
    profile_dir = os.path.join(repo, "profiles", role)
    if not os.path.isdir(profile_dir):
        raise FileNotFoundError(f"Role profile directory missing: {profile_dir}")

    cfg_payload = json.dumps(
        {
            "provider": model_cfg.provider if model_cfg else "",
            "model": model_cfg.model if model_cfg else "",
            "base_url": model_cfg.base_url if model_cfg else "",
            "max_turns": model_cfg.max_turns if model_cfg else 40,
            "env_vars": (model_cfg.env_vars or {}) if model_cfg else {},
        }
    )

    init_py = r"""
import glob, json, os, shutil, sys

role = sys.argv[1]
reset_gs = sys.argv[2] == "1"
cfg = json.loads(sys.stdin.readline())
os.umask(0o077)
os.chown("/opt/data", 10000, 10000)
os.chmod("/opt/data", 0o700)
base = f"/opt/data/profiles/{role}"
os.makedirs(f"{base}/skills", exist_ok=True)
os.chown("/opt/data/profiles", 10000, 10000)
os.chmod("/opt/data/profiles", 0o700)
os.makedirs(f"{base}/cache", exist_ok=True)

shutil.copyfile("/seed/SOUL.md", f"{base}/SOUL.md")
for item in os.listdir(f"{base}/skills"):
    p = os.path.join(f"{base}/skills", item)
    shutil.rmtree(p) if os.path.isdir(p) else os.remove(p)
if os.path.isdir("/seed/skills"):
    shutil.copytree("/seed/skills", f"{base}/skills", dirs_exist_ok=True)

# Write role .env if explicit env_vars supplied; else fall back to existing volume .env
env_vars = cfg.get("env_vars") or {}
if env_vars:
    with open(f"{base}/.env", "w", encoding="utf-8") as ef:
        for k, v in env_vars.items():
            ef.write(f"{k}={v}\n")
elif not os.path.exists(f"{base}/.env"):
    for cand in ("/opt/data/profiles/dev/.env", "/opt/data/.env"):
        if os.path.exists(cand):
            shutil.copyfile(cand, f"{base}/.env")
            break

# Write role config.yaml when provider/model explicitly configured
if cfg.get("provider") and cfg.get("model"):
    yaml_text = (
        "model:\n"
        f"  provider: {cfg['provider']}\n"
        f"  default: {cfg['model']}\n"
        f"  base_url: '{cfg.get('base_url', '')}'\n"
        "agent:\n"
        f"  max_turns: {int(cfg.get('max_turns', 40))}\n"
        "auxiliary:\n"
        "  background_review:\n"
        "    enabled: false\n"
        "skills:\n"
        "  write_approval: true\n"
        "memory:\n"
        "  write_approval: true\n"
    )
    with open(f"{base}/config.yaml", "w", encoding="utf-8") as cf:
        cf.write(yaml_text)

with open(f"{base}/cache/current_task.txt", "w", encoding="utf-8") as f:
    f.write(sys.stdin.read())

if reset_gs:
    gs = "/opt/data/gateway_state.json"
    if os.path.exists(gs):
        d = json.load(open(gs))
        d["desired_state"] = "running"
        d["gateway_state"] = "running"
        json.dump(d, open(gs, "w"))
        os.chown(gs, 10000, 10000)
    for lk in glob.glob("/data/**/gateway.lock", recursive=True) + glob.glob("/opt/data/**/gateway.lock", recursive=True):
        try:
            os.remove(lk)
        except OSError:
            pass

for root, dirs, files in os.walk(base):
    os.chown(root, 10000, 10000)
    os.chmod(root, 0o700)
    for fn in files:
        os.chown(os.path.join(root, fn), 10000, 10000)
        if fn in ("SOUL.md", ".env", "config.yaml"):
            os.chmod(os.path.join(root, fn), 0o600)
"""
    r_init = subprocess.run(
        [
            "docker", "run", "--rm", "-i",
            "--mount", f"type=volume,source={volume},target=/opt/data",
            "--mount", f"type=bind,source={profile_dir},target=/seed,readonly",
            "--entrypoint", "python3", "python:3.12-slim", "-c", init_py,
            role, "1" if reset_gateway_state else "0",
        ],
        input=cfg_payload + "\n" + task_text,
        text=True,
        encoding="utf-8",
        capture_output=True,
    )
    if r_init.returncode != 0:
        raise RuntimeError(f"Profile sync failed for {role}: {r_init.stderr}")


def _ensure_hot_container(
    repo: str,
    role: str,
    *,
    volume: str = DEFAULT_VOLUME,
    m2_volume: str = DEFAULT_M2_VOLUME,
    base_image: str = DEFAULT_BASE_IMAGE,
    dev_image: str = DEFAULT_DEV_IMAGE,
    assignment_dir: Optional[str] = None,
) -> bool:
    """Ensure ONLY hermes-<role> is running with strict xagent directory isolation."""
    target = f"hermes-{role}"
    others = [f"hermes-{r}" for r in ALL_ROLES if r != role]
    subprocess.run(["docker", "rm", "-f", *others], capture_output=True)

    if _is_container_running(target):
        print(f"[hot-container] Reusing warm {target} (0s cold start)", flush=True)
        return False

    subprocess.run(["docker", "rm", "-f", target], capture_output=True)
    image = dev_image if role == "dev" else base_image

    if role == "dev":
        subprocess.run(
            [
                "docker", "run", "--rm",
                "--mount", f"type=volume,source={m2_volume},target=/m2_seed",
                "--entrypoint", "sh", base_image, "-lc",
                "chown 10000:10000 /m2_seed && chmod 700 /m2_seed",
            ],
            check=True,
            capture_output=True,
        )

    mounts = [
        f"type=volume,source={volume},target=/opt/data",
        f"type=bind,source={os.path.join(repo, 'docs')},target=/workspace/docs,readonly",
        f"type=bind,source={os.path.join(repo, 'templates')},target=/workspace/templates,readonly",
        f"type=bind,source={os.path.join(repo, 'AGENTS.md')},target=/workspace/AGENTS.md,readonly",
    ]
    if assignment_dir and os.path.isdir(assignment_dir):
        mounts.append(f"type=bind,source={os.path.abspath(assignment_dir)},target=/workspace/assignment,readonly")

    # All profiles use uid 10000. Hide previous roles' conversations and artifacts.
    extra = ["--name", target]
    for other in ALL_ROLES:
        if other != role:
            extra += ["--tmpfs", f"/opt/data/profiles/{other}:ro,noexec,nosuid,size=64k"]
    if role == "ba":
        req_dir = os.path.join(repo, "docs", "02-requirements")
        os.makedirs(req_dir, exist_ok=True)
        mounts.append(f"type=bind,source={req_dir},target=/workspace/docs/02-requirements")
        extra += ["-e", "HERMES_WRITE_SAFE_ROOT=/opt/data:/workspace/docs/02-requirements"]
    elif role == "dev":
        mounts.append(f"type=volume,source={m2_volume},target=/opt/data/.m2")
        mounts.append(f"type=bind,source={os.path.join(repo, 'deliverable')},target=/workspace/deliverable")
        mounts.append(f"type=bind,source={os.path.join(repo, 'deliverable', 'connectivity')},target=/workspace/deliverable/connectivity,readonly")
        extra += ["-e", "HERMES_WRITE_SAFE_ROOT=/opt/data:/workspace/deliverable"]
    elif role == "tester-int":
        tdir = os.path.join(repo, "tests", "qa-suite", "integration")
        os.makedirs(tdir, exist_ok=True)
        mounts.append(f"type=bind,source={tdir},target=/workspace/tests/qa-suite/integration")
        mounts.append(f"type=bind,source={os.path.join(repo, 'script')},target=/workspace/script,readonly")
        extra += ["--add-host", "host.docker.internal:host-gateway",
                  "-e", "HERMES_WRITE_SAFE_ROOT=/opt/data:/workspace/tests/qa-suite/integration"]
    elif role == "tester-reg-a":
        rdir = os.path.join(repo, "tests", "qa-suite", "regression-sconnect")
        edir = os.path.join(repo, "tests", "qa-suite", "ec1")
        os.makedirs(rdir, exist_ok=True)
        os.makedirs(edir, exist_ok=True)
        mounts.append(f"type=bind,source={rdir},target=/workspace/tests/qa-suite/regression-sconnect")
        mounts.append(f"type=bind,source={edir},target=/workspace/tests/qa-suite/ec1")
        mounts.append(f"type=bind,source={os.path.join(repo, 'script')},target=/workspace/script,readonly")
        extra += ["--add-host", "host.docker.internal:host-gateway",
                  "-e", "HERMES_WRITE_SAFE_ROOT=/opt/data:/workspace/tests/qa-suite/regression-sconnect:/workspace/tests/qa-suite/ec1"]
    elif role == "tester-reg-b":
        pdir = os.path.join(repo, "tests", "qa-suite", "regression-powsybl")
        os.makedirs(pdir, exist_ok=True)
        mounts.append(f"type=bind,source={pdir},target=/workspace/tests/qa-suite/regression-powsybl")
        mounts.append(f"type=bind,source={os.path.join(repo, 'script')},target=/workspace/script,readonly")
        extra += ["--add-host", "host.docker.internal:host-gateway",
                  "-e", "HERMES_WRITE_SAFE_ROOT=/opt/data:/workspace/tests/qa-suite/regression-powsybl"]
    elif role == "scrum-master":
        rep_dir = os.path.join(repo, "reports")
        base_dir = os.path.join(repo, "docs", "04-baseline")
        qa_dir = os.path.join(repo, "tests", "qa-suite")
        os.makedirs(rep_dir, exist_ok=True)
        os.makedirs(base_dir, exist_ok=True)
        os.makedirs(qa_dir, exist_ok=True)
        mounts.append(f"type=bind,source={rep_dir},target=/workspace/reports")
        mounts.append(f"type=bind,source={qa_dir},target=/workspace/tests/qa-suite,readonly")
        mounts.append(f"type=bind,source={base_dir},target=/workspace/docs/04-baseline")
        extra += ["-e", "HERMES_WRITE_SAFE_ROOT=/opt/data:/workspace/reports:/workspace/docs/04-baseline"]
    else:
        raise ValueError(f"Unsupported role: {role}")

    if role.startswith("tester-"):
        # Keep the read-only deployment helpers, mask local runtime credentials.
        if os.path.isfile(os.path.join(repo, "script", "xaccount")):
            mounts.append(f"type=bind,source={os.path.join(repo, 'script', 'xaccount.example')},target=/workspace/script/xaccount,readonly")
        for private in ("deploy/.generated", "deploy/.runtime", "deploy/logs"):
            if os.path.isdir(os.path.join(repo, "script", private)):
                extra += ["--tmpfs", f"/workspace/script/{private}:ro,noexec,nosuid,size=64k"]
        if os.path.isfile(os.path.join(repo, "script", "agents", ".env")):
            mounts.append(f"type=bind,source={os.path.join(repo, 'script', 'agents', '.env.example')},target=/workspace/script/agents/.env,readonly")
    cmd = ["docker", "run", "-d", *extra]
    for m in mounts:
        cmd += ["--mount", m]
    cmd += ["--workdir", "/workspace", image, "sleep", "infinity"]
    r_up = subprocess.run(cmd, capture_output=True, text=True, encoding="utf-8", errors="replace")
    if r_up.returncode != 0:
        raise RuntimeError(f"Failed to start hot container {target}: {r_up.stderr}")

    print(f"[hot-container] Booted fresh {target} ({image}), waiting for CLI readiness...", flush=True)
    for _ in range(30):
        chk = subprocess.run(
            [
                "docker", "exec", target, "sh", "-c",
                # hermes -z is a local CLI. The optional chat gateway may be disabled.
                "test -x /opt/hermes/.venv/bin/hermes && "
                "test -e /run/s6-rc/servicedirs/main-hermes/supervise/status && "
                "pgrep -x sleep >/dev/null",
            ],
            capture_output=True,
        )
        if chk.returncode == 0:
            return True
        time.sleep(1)
    raise RuntimeError(f"{target} did not initialize the Hermes CLI")


def run_hermes(
    repo: str,
    role: str,
    task_text: str,
    *,
    log_path: Optional[str] = None,
    volume: str = DEFAULT_VOLUME,
    m2_volume: str = DEFAULT_M2_VOLUME,
    base_image: str = DEFAULT_BASE_IMAGE,
    dev_image: str = DEFAULT_DEV_IMAGE,
    assignment_dir: Optional[str] = None,
    model_cfg: Optional[RoleModelConfig] = None,
    keep_warm: bool = True,
) -> subprocess.CompletedProcess:
    """Execute one isolated Hermes role turn and optionally archive its transcript."""
    target = f"hermes-{role}"
    was_running = _is_container_running(target)
    _sync_profile_and_task(
        repo,
        role,
        task_text,
        volume=volume,
        model_cfg=model_cfg,
        reset_gateway_state=(not was_running),
    )
    _ensure_hot_container(
        repo,
        role,
        volume=volume,
        m2_volume=m2_volume,
        base_image=base_image,
        dev_image=dev_image,
        assignment_dir=assignment_dir,
    )

    shell_cmd = (
        f'TASK="$(cat /opt/data/profiles/{role}/cache/current_task.txt)"; '
        f'hermes -p {role} -z "$TASK" --yolo; rc=$?; '
        f'if [ "$rc" -eq 1 ]; then echo "[runner] cold-connect retry in 3s..."; sleep 3; '
        f'hermes -p {role} -z "$TASK" --yolo; rc=$?; fi; exit $rc'
    )
    t0 = time.time()
    r = subprocess.run(
        ["docker", "exec", "--user", "10000:10000", "-w", "/workspace", target, "sh", "-c", shell_cmd],
        text=True,
        encoding="utf-8",
        errors="replace",
        capture_output=True,
    )
    elapsed = time.time() - t0
    print(f"=== {role} RC={r.returncode} ({elapsed:.1f}s) ===", flush=True)
    # Scrub known credentials before sending diagnostics to the host or logs.
    for key, value in (model_cfg.env_vars if model_cfg and model_cfg.env_vars else {}).items():
        if value and key.endswith(("_KEY", "_TOKEN")):
            r.stdout = (r.stdout or "").replace(value, "[redacted]")
            r.stderr = (r.stderr or "").replace(value, "[redacted]")
    if log_path:
        os.makedirs(os.path.dirname(log_path), exist_ok=True)
        with open(log_path, "w", encoding="utf-8") as lf:
            lf.write(f"# role={role} rc={r.returncode} elapsed={elapsed:.1f}s\n\n")
            lf.write(r.stdout or "")
            if r.stderr:
                lf.write("\n--- STDERR ---\n")
                lf.write(r.stderr)
    if not keep_warm:
        subprocess.run(["docker", "rm", "-f", target], capture_output=True)
    return r


def run_xcheck(repo: str, role: str, sprint: str, label: str) -> subprocess.CompletedProcess:
    """Run script/xcheck-turn.{ps1,sh} to audit write boundaries, static CI, and token metrics."""
    if platform.system().lower().startswith("win"):
        cmd = [
            "powershell", "-ExecutionPolicy", "Bypass", "-File",
            os.path.join(repo, "script", "xcheck-turn.ps1"),
            "-Role", role, "-Sprint", sprint, "-Label", label,
        ]
    else:
        cmd = [
            "bash", os.path.join(repo, "script", "xcheck-turn.sh"),
            "--role", role, "--sprint", sprint, "--label", label,
        ]
    r = subprocess.run(cmd, cwd=repo, text=True, encoding="utf-8", errors="replace", capture_output=True)
    print(f"=== XCHECK ({role}/{sprint}/{label}) RC={r.returncode} ===", flush=True)
    if r.stdout:
        print(r.stdout.strip(), flush=True)
    if r.stderr:
        print("XCHECK STDERR:", r.stderr.strip(), flush=True)
    return r
