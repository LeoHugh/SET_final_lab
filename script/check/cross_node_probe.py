"""Exercise published application classes against Redis from independent JVMs (no shared data directory)."""
from pathlib import Path
import os
import secrets
import subprocess
import uuid

PREFIX = "sc445-" + secrets.token_hex(5)
TOOL = os.environ.get("SC_BUILD_IMAGE", "hermes-dev:4.4")
ROOT = Path(__file__).resolve().parents[1]
JAVA = r"""
import java.util.Arrays;
import java.util.UUID;
import java.net.InetAddress;
import java.util.List;
import java.util.Map;
import com.sconnect.server.simulation.service.CoreSharedStorageService;
import com.sconnect.server.simulation.config.CoreSimulationProperties;
import com.sconnect.simulation.service.SharedStorageService;
import com.sconnect.simulation.config.SimulationProperties;

class CrossNode {
    public static void main(String[] args) throws Exception {
        String role = args[0];
        UUID tenant = UUID.fromString(args[1]), model = UUID.fromString(args[2]);
        String task = args[3];
        String key = CoreSharedStorageService.modelObjectKey(tenant, model);
        String resultKey = CoreSharedStorageService.resultObjectKey(task);
        byte[] content = new byte[]{0, 1, 2, 13, 10, -1, 42};
        byte[] result = ("{\"taskId\":\"" + task + "\"}").getBytes(java.nio.charset.StandardCharsets.UTF_8);
        if (role.equals("worker")) {
            SharedStorageService sim = new SharedStorageService(new SimulationProperties());
            try {
                if (!sim.isClusterMode()) throw new AssertionError("not in cluster mode");
                if (!Arrays.equals(sim.read(key, SharedStorageService.sha256Hex(content)), content))
                    throw new AssertionError("model mismatch");
                if (!sim.writeResult(task, result).objectKey().equals(resultKey))
                    throw new AssertionError("object key mismatch");
            } finally {
                sim.close();
            }
        } else {
            CoreSharedStorageService core = new CoreSharedStorageService(new CoreSimulationProperties());
            try {
                if (role.equals("writer")) {
                    if (!key.equals(core.writeModel(tenant, model, content).objectKey()))
                        throw new AssertionError("model key mismatch");
                } else {
                    if (!Arrays.equals(result, core.readResult(task))) throw new AssertionError("result mismatch");
                    if (core.exists(CoreSharedStorageService.modelObjectKey(UUID.randomUUID(), model)))
                        throw new AssertionError("object visible to different tenant key");
                    core.deleteObject(key);
                    core.deleteObject(resultKey);
                    if (core.exists(key) || core.exists(resultKey)) throw new AssertionError("delete failed");
                }
            } finally {
                core.close();
            }
        }
        System.out.println("OK " + role + " " + InetAddress.getLocalHost().getHostName());
    }
}
"""


def docker(*args, data=None):
    subprocess.run(["docker", *args], input=data, text=True, encoding="utf-8", check=True)


def main():
    ids = [str(uuid.uuid4()) for _ in range(3)]
    docker("network", "create", "--internal", PREFIX)
    try:
        docker("run", "-d", "--rm", "--name", PREFIX, "--network", PREFIX, "--network-alias", "sim-redis",
               "redis:7-alpine", "redis-server", "--appendonly", "yes")
        for role in ("writer", "worker", "reader"):
            docker("run", "--rm", "-i", "--network", PREFIX, "--memory", "500m", "--cpus", "1",
                   "-v", "sconnect-dev-m2:/deps:ro", "-v", "sc4-reactor:/core:ro", "-v", "sc4-worker:/worker:ro",
                   "-e", "SC_SIM_CLUSTER_ENABLED=true", "-e", "SC_SIM_REDIS_HOST=sim-redis",
                   "-e", "SC_SIM_REDIS_PORT=6379", "--entrypoint", "bash", TOOL, "-ec",
                   """cat >/tmp/CrossNode.java
cp="/core/deliverable/core/src/application/target/classes:/worker/deliverable/productservices/src/target/classes:$(find /deps/repository -name '*.jar' | sort -r | paste -sd: -)"
java -Xmx256m -cp "$cp" /tmp/CrossNode.java "$@" """, "probe", role, *ids, data=JAVA)
    finally:
        subprocess.run(["docker", "rm", "-f", PREFIX], check=False)
        docker("network", "rm", PREFIX)


if __name__ == "__main__":
    main()
