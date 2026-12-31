import subprocess
from datetime import datetime
from pathlib import Path


def snapshot():
    print(datetime.now().isoformat(timespec="seconds"), flush=True)
    subprocess.run(
        [
            "docker",
            "exec",
            "sconnect-kafka-1-1",
            "/opt/kafka/bin/kafka-consumer-groups.sh",
            "--bootstrap-server",
            "kafka-1:29092",
            "--describe",
            "--group",
            "simulation-service",
            "--members",
            "--verbose",
        ],
        check=True,
    )
    for node in ["sconnect445-core-1", "sconnect445-core-2"]:
        subprocess.run(["docker", "exec", node, "getent", "hosts", "simulation-service"], check=True)


if __name__ == "__main__":
    snapshot()
