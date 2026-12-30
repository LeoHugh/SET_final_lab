"""Check 2 -> 3 -> 2 DNS and HTTP discovery with real simulation services.
Kafka is intentionally disabled in this bounded test. Does not test consumer rebalancing.
"""
from pathlib import Path
import os
import secrets
import subprocess
import time

NAME = "discovery-" + secrets.token_hex(5)
TOOL = os.environ.get("SC_BUILD_IMAGE", "hermes-dev:4.4")
JAVA = """
import com.sconnect.server.simulation.config.CoreSimulationProperties;
import com.sconnect.server.simulation.service.SimulationInternalClient;
import java.util.*;
import java.util.concurrent.*;
import com.sconnect.server.simulation.service.SimulationClusterAdmissionService;
class Discover {
  static void admission(CoreSimulationProperties props) throws Exception {
    props.setClusterEnabled(true);
    props.setMaxConcurrent(2);
    props.setQueueCapacity(10);
    var tenant = UUID.randomUUID();
    var user = UUID.randomUUID();
    var nodes = List.of(new SimulationClusterAdmissionService(props, new SimulationInternalClient(props)),
                        new SimulationClusterAdmissionService(props, new SimulationInternalClient(props)));
    try (var pool = Executors.newFixedThreadPool(12)) {
      for (boolean same : new boolean[]{true, false}) {
        var jobs = new ArrayList<Future<SimulationClusterAdmissionService.AdmissionDecision>>();
        for (int i=0; i<100; i++) {
          var node = nodes.get(i % 2);
          jobs.add(pool.submit(() -> node.admit(tenant,user,null,same ? "same" : null,"payload",UUID.randomUUID())));
        }
        int admitted=0, hit=0, full=0;
        var owners = new HashSet<UUID>();
        for (var job : jobs) {
          var r = job.get(30,TimeUnit.SECONDS);
          if (r.capacity()!=24) throw new AssertionError("wrong capacity "+r);
          if (r.isReserved()) admitted++;
          if (r.isHit()) hit++;
          if (r.isFull()) full++;
          if (r.taskId()!=null) owners.add(r.taskId());
        }
        if (same) {
          if (admitted!=1 || hit!=99 || owners.size()!=1) throw new AssertionError("duplicate reservations");
          if (!nodes.get(1).admit(tenant,user,null,"same","changed",UUID.randomUUID()).isConflict())
            throw new AssertionError("missing conflict");
        } else if (admitted!=24 || owners.size()!=24 || full!=76) throw new AssertionError("capacity");
        for (var id : owners) nodes.get(0).release(id);
        System.out.println("ADMISSION sameKey="+same+" reserved="+admitted+" hit="+hit+" full="+full+" unique="+owners.size());
      }
    } finally { for (var n : nodes) n.close(); }
  }

  public static void main(String[] args) throws Exception {
    var props = new CoreSimulationProperties();
    props.setInternalToken(System.getenv("SC_SIM_INTERNAL_TOKEN"));
    var client = new SimulationInternalClient(props);
    boolean first = true;
    for (int target : new int[]{2, 3, 2}) {
      if (System.in.read() < 0) return;
      long start = System.nanoTime();
      while (true) {
        int count = client.discoveredReplicaUrls().size();
        int healthy = count == target ? client.healthyReplicaCount() : 0;
        long ms = (System.nanoTime()-start)/1000000;
        if (count == target && healthy == target) {
          if (client.listBuiltIn().isEmpty()) throw new AssertionError("No cases");
          if (first) { admission(props); first=false; }
          System.out.println("READY expected="+target+" DNS="+count+" healthy="+healthy+" elapsedMs="+ms);
          break;
        }
        if (ms>60000) throw new AssertionError("DNS="+count+" healthy="+healthy+" target="+target);
        Thread.sleep(500);
      }
    }
  }
}
"""

def docker(*args):
    return subprocess.check_output(["docker", *args], text=True, encoding="utf-8").strip()


def spawn(index):
    return docker("run", "--rm", "-d", "--network", NAME, "--network-alias", "simulation-service",
                  "--memory", "460m", "--cpus", "1", "--name", f"{NAME}-{index}",
                  "-e", "JAVA_TOOL_OPTIONS=-XX:ActiveProcessorCount=1 -Xmx235m -Xms32m -XX:+UseSerialGC",
                  "-e", "SC_SIM_CLUSTER_ENABLED=true", "-e", "SC_SIM_KAFKA_ENABLED=false",
                  "-e", "SC_SIM_INTERNAL_TOKEN", "-e", "SC_SIM_SERVICE_VERSION=4.4.5",
                  "-e", "SC_SIM_REDIS_HOST=sim-redis", "sconnect/simulation:4.4.5")


def main():
    os.environ["SC_SIM_INTERNAL_TOKEN"] = secrets.token_hex(24)
    docker("network", "create", "--internal", NAME)
    ids = []
    try:
        ids.append(docker("run", "--rm", "-d", "--network", NAME, "--network-alias", "sim-redis",
                          "redis:7-alpine", "redis-server", "--appendonly", "yes"))
        ids += [spawn(1)]
        ids += [spawn(2)]
        sec = Path("deliverable/productservices/config/cluster/java.security").resolve()
        command = """cat >/tmp/Discover.java <<'JAVA'
""" + JAVA + """
JAVA
cp="/core/deliverable/core/src/application/target/classes:$(find /deps/repository -name '*.jar' | sort -r | paste -sd: -)"
exec java -Djava.security.properties=/tmp/java.security -Xmx300m -cp "$cp" /tmp/Discover.java
"""
        with subprocess.Popen(["docker", "run", "-i", "--rm", "--network", NAME,
                               "--memory", "540m", "--cpus", "1",
                               "-v", "sc4-reactor:/core:ro", "-v", "sconnect-dev-m2:/deps:ro",
                               "--mount", f"type=bind,source={sec},target=/tmp/java.security,readonly",
                               "-e", "SC_SIM_INTERNAL_TOKEN", "-e", "SC_SIM_CLUSTER_ENABLED=true",
                               "--entrypoint", "bash", TOOL, "-ec", command],
                              stdin=subprocess.PIPE, stdout=subprocess.PIPE, text=True, encoding="utf-8") as proc:
            for stage in (1, 2, 3):
                if stage == 2:
                    ids.append(spawn(3))
                elif stage == 3:
                    docker("stop", "-t", "3", ids.pop())
                proc.stdin.write("x")
                proc.stdin.flush()
                for line in proc.stdout:
                    if line.startswith("ADMISSION"):
                        print(line.strip(), flush=True)
                    if line.startswith("READY"):
                        print(line.strip(), flush=True)
                        break
                else:
                    raise RuntimeError("Core discovery client exited prematurely")
            if proc.wait(timeout=12):
                raise RuntimeError("Nonzero discovery probe exit")
    finally:
        if ids:
            subprocess.run(["docker", "rm", "-f", *ids], stdout=subprocess.DEVNULL)
        docker("network", "rm", NAME)


if __name__ == "__main__":
    main()
