"""Sprint 4 host adapter. Reuse the existing single-host infrastructure with isolated app services."""
import argparse
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[1]
DEPLOY = ROOT / "script/deploy"
CLUSTER = ROOT / "deliverable/productservices/config/cluster"
COMPOSE = ["docker", "compose", "-p", "sconnect445", "-f", str(CLUSTER / "compose.yml")]
VERSION = "4.4.5"


def call(*args, capture=False, env=None):
    r = subprocess.run(args, cwd=ROOT, check=True, text=True, encoding="utf-8",
                       env=env, stdout=subprocess.PIPE if capture else None)
    return (r.stdout or "").strip()


def bash(*args):
    shell = shutil.which("bash")
    if os.name == "nt":
        git = Path(shutil.which("git")).resolve()
        candidate = git.parents[1] / "bin/bash.exe"
        if candidate.exists():
            shell = str(candidate)
    # Compose needs Git Bash to translate /c/... paths for the Windows Docker CLI.
    env = os.environ.copy()
    env.pop("MSYS_NO_PATHCONV", None)
    call(shell, *args, env=env)


def render_env():
    # Limit the resulting files
    # to keys declared in the versioned service templates. Never forward xaccount
    # or PostgreSQL credentials to simulation-service.
    os.environ["SC_CLUSTER_RENDER"] = "1"
    bash("script/xcontainers.sh", "render")
    generated = DEPLOY / ".generated/env"
    secret = generated / ".cluster-internal-token"
    token = os.environ.get("SC_SIM_INTERNAL_TOKEN")
    if not token:
        if not secret.exists():
            import secrets
            with secret.open("x", encoding="ascii") as file:
                file.write(secrets.token_hex(32))
            secret.chmod(0o600)
        token = secret.read_text(encoding="ascii").strip()
    if not re.fullmatch(r"[A-Za-z0-9._~-]{16,256}", token):
        raise ValueError("Use a 16-256 character URL-safe SC_SIM_INTERNAL_TOKEN")
    for template in (DEPLOY / "env").glob("*.env"):
        out = generated / template.name
        if not out.exists():
            continue
        allowed = set(re.findall(r"^([A-Z_][A-Z0-9_]*)=", template.read_text(encoding="utf-8"), re.M))
        settings = {k: v for line in out.read_text(encoding="utf-8").splitlines() if "=" in line
                    for k, v in [line.split("=", 1)] if k in allowed}
        if template.name in ("core.env", "simulation-service.env"):
            settings.pop("SC_SIM_INTERNAL_URLS", None)
            settings.pop("SC_SIM_INTERNAL_URL", None)
            settings.pop("SC_SIM_STORAGE_DIR", None)
            settings["SC_SIM_SERVICE_VERSION"] = VERSION
            settings["SC_SIM_INTERNAL_TOKEN"] = token
        out.write_text("".join(f"{k}={v}\n" for k, v in settings.items()), encoding="utf-8", newline="\n")
        out.chmod(0o600)


def ensure_partitions(replicas):
    kafka = ["docker", "exec", "sconnect-kafka-1-1", "/opt/kafka/bin/kafka-topics.sh",
             "--bootstrap-server", "kafka-1:29092"]
    for topic in ("sim.task.req", "sim.task.res"):
        cmd = [*kafka, "--topic", topic]
        desired = max(4, 2 * replicas)
        call(*cmd, "--create", "--if-not-exists", "--partitions", str(desired), "--replication-factor", "3")
        detail = call(*cmd, "--describe", capture=True)
        match = re.search(r"PartitionCount:\s*(\d+)", detail)
        if not match:
            raise RuntimeError(f"Missing partition count for {topic}")
        if int(match.group(1)) < desired:
            call(*cmd, "--alter", "--partitions", str(desired))


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("action", choices=["up", "scale", "status", "down", "check", "render", "build"])
    p.add_argument("--replicas", type=int, default=int(os.environ.get("SIM_REPLICAS", "2")))
    p.add_argument("--infra", action="store_true", help="Start the original containers infrastructure with Redis AOF")
    p.add_argument("--seed", action="store_true", help="Run the original installer on a fresh environment")
    a = p.parse_args()
    if a.replicas < 1:
        p.error("replicas must be positive")
    os.environ["SIM_REPLICAS"] = str(a.replicas)
    if a.action == "check":
        call(*COMPOSE, "config", "--quiet")
    elif a.action == "build":
        call(sys.executable, str(ROOT / "script/build_cluster.py"), "all")
    elif a.action == "render":
        render_env()
    elif a.action == "up":
        if a.infra:
            os.environ["SC_CLUSTER_INFRA"] = "1"
            bash("script/xinfra.sh", "--profile=containers", "up")
        call("docker", "network", "inspect", "sconnect_net", capture=True)
        if call("docker", "ps", "-q", "--filter", "network=sconnect_net", "--filter", "label=com.docker.compose.service=core",
                "--filter", "label=com.docker.compose.project=sconnect", capture=True):
            raise RuntimeError("Stop the old app stack first. Duplicate core DNS aliases are unsafe.")
        render_env()
        if a.seed:
            state = call("docker", "exec", "sconnect-postgres-1", "sh", "-ec",
                         """psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -Atc "select to_regclass('public.tenant') is not null" """,
                         capture=True)
            if state == "f":
                call(*COMPOSE, "run", "--rm", "--no-deps", "--entrypoint", "java", "core",
                     "-Dloader.main=com.sconnect.server.SconnectInstallApplication", "-cp", "/app/jars/core.jar",
                     "org.springframework.boot.loader.launch.PropertiesLauncher", "--install.data_dir=/app/data",
                     "--server.port=0", "--spring.config.name=sconnect")
            elif state != "t":
                raise RuntimeError("Could not determine whether the database was initialized")
        ensure_partitions(a.replicas)
        call(*COMPOSE, "up", "-d", "--wait", "--wait-timeout", "600")
        if a.seed:
            bash("-c", '. script/_deploy-common.sh; load_config; use_profile containers; CORE_HTTP_PORT=28200; ensure_setup_complete')
    elif a.action == "scale":
        ensure_partitions(a.replicas)
        call(*COMPOSE, "up", "-d", "--wait", "--no-deps", "--scale",
             f"simulation-service={a.replicas}", "simulation-service")
    elif a.action == "down":
        call(*COMPOSE, "down")  # Keep all persisted data, including Redis AOF.
    else:
        call(*COMPOSE, "ps")


if __name__ == "__main__":
    try:
        main()
    except subprocess.CalledProcessError as exc:
        sys.exit(exc.returncode)
