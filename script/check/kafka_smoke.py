"""Exercise two real Simulation consumers and replay across two partitions on an isolated Kafka broker."""
import os
import secrets
import subprocess

NAME = "s4-kafka-" + secrets.token_hex(5)
TOOL = os.environ.get("SC_BUILD_IMAGE", "hermes-dev:4.4")
JAVA = r"""
import com.sconnect.simulation.service.*;
import com.sconnect.simulation.config.SimulationProperties;
import com.fasterxml.jackson.databind.*;
import org.apache.kafka.clients.admin.*;
import org.apache.kafka.clients.consumer.*;
import org.apache.kafka.clients.producer.*;
import java.util.*;
import java.time.*;
import java.util.concurrent.*;

class Probe {
  static String id(){ return UUID.randomUUID().toString(); }
  public static void main(String[] args) throws Exception {
    Properties p = new Properties();
    p.put("bootstrap.servers","broker:9092");
    p.put("request.timeout.ms","9000");
    int[] partitions = new int[2];
    try (Admin admin=Admin.create(p)){
      var topics=List.of(new NewTopic("sim.task.req",4,(short)1),new NewTopic("sim.task.res",4,(short)1));
      if (args.length>0) {
        admin.createTopics(topics).all().get(35,TimeUnit.SECONDS);
        System.out.println("Kafka topics created with 4 partitions");
        return;
      }
      for(int i=0;;i++) {
        try {
          var members=admin.describeConsumerGroups(List.of("simulation-service")).all().get(8,TimeUnit.SECONDS).get("simulation-service").members();
          var hosts=new TreeMap<String,Integer>();
          for (var member : members) {
            for (var tp : member.assignment().topicPartitions())
              if(tp.topic().equals("sim.task.req")) hosts.put(member.host(),tp.partition());
          }
          if (hosts.size()==2) {
            partitions=hosts.values().stream().mapToInt(Integer::intValue).toArray();
            System.out.println("Kafka group selected distinct worker partitions "+Arrays.toString(partitions));
          }
          if(hosts.size()==2){ System.out.println("Kafka group serving partitions from two distinct worker addresses"); break; }
        } catch (ExecutionException ignored) {}
        if(i>=40) throw new AssertionError("Workers not assigned");
        Thread.sleep(1000);
      }
    }
    String task=id(), tenant=id(), model=id(), key="simulation/models/"+tenant+"/"+model+"/model.xiidm";
    var store = new SharedStorageService(new SimulationProperties());
    byte[] data=new BuiltInCaseService().findCase("IEEE_14").orElseThrow().xiidmBytes();
    store.write(key,data);
    var mapper = new ObjectMapper();
    var msg=mapper.createObjectNode();
    msg.put("taskId",task).put("schemaVersion","1.0").put("messageId",id()).put("tenantId",tenant)
       .put("requestedBy",id()).put("traceId",id().replace("-","")).put("attempt",1)
       .put("createdAt",Instant.now().toString()).put("taskType","LOAD_FLOW");
    msg.putObject("model").put("modelId",model).put("sourceType","BUILT_IN").put("format","XIIDM")
       .put("builtInCase","IEEE_14").put("objectKey",key).put("sha256",SharedStorageService.sha256Hex(data)).put("sizeBytes",data.length);
    msg.putObject("parameters").put("mode","AC").put("tolerance",1e-6).put("maxIterations",30).put("loadScale",1.0);
    var cp = new Properties(); cp.putAll(p);
    cp.put("group.id","probe"); cp.put("auto.offset.reset","earliest");
    for(String k:List.of("key","value")){
      cp.put(k+".deserializer","org.apache.kafka.common.serialization.StringDeserializer");
      p.put(k+".serializer","org.apache.kafka.common.serialization.StringSerializer");
    }
    try(var producer = new KafkaProducer<String,String>(p); var consumer = new KafkaConsumer<String,String>(cp)){
      consumer.subscribe(List.of("sim.task.res"));
      JsonNode first=null;
      for(int round=0;round<2;round++){
        producer.send(new ProducerRecord<>("sim.task.req", partitions[round], task, msg.toString())).get(15,TimeUnit.SECONDS);
        var until=Instant.now().plusSeconds(45);
        JsonNode result=null;
        while(Instant.now().isBefore(until) && result==null){
          for(var r:consumer.poll(Duration.ofMillis(500))){
            if(!task.equals(r.key()))continue;
            var event=mapper.readTree(r.value());
            var status=event.path("status").asText();
            System.out.println("round="+round+" status="+status);
            if(status.equals("RUNNING") && round==0)continue;
            if(!status.equals("SUCCEEDED"))throw new AssertionError("unexpected "+status+" "+event.path("error"));
            result=event;
          }
        }
        if(result==null)throw new AssertionError("missing terminal response");
        if (first!=null && !result.equals(first)) throw new AssertionError("different terminal message");
        first=result;
        JsonNode ref=result.path("result"), summary=ref.path("summary");
        if(!summary.path("converged").asBoolean() || summary.path("busCount").asInt()!=14)throw new AssertionError(summary);
        byte[] bytes=store.read(ref.path("resultObjectKey").asText(),ref.path("resultSha256").asText());
        System.out.println("IEEE_14 AC, verified result bytes="+bytes.length+" summary="+summary);
      }
      System.out.println("Verified identical terminal response on duplicate delivery");
    } finally {store.close();}
  }
}
"""


def run(*args, **kwargs):
    return subprocess.check_output(["docker", *args], text=True, encoding="utf-8", **kwargs).strip()


def main():
    os.environ["SC_SIM_INTERNAL_TOKEN"] = secrets.token_hex(24)
    run("network", "create", "--internal", NAME)
    containers = []

    def start(host, image, limit, *env):
        opts = [item for setting in env for item in ("-e", setting)]
        containers.append(run("run", "-d", "--network", NAME, "--network-alias", host,
                              "--memory", limit, "--cpus", "1", *opts, image))

    def probe(*args):
        command = """set -e
cd /tmp
cat >Probe.java
jar xf /worker/deliverable/productservices/src/target/simulation-4.4.5.jar
exec java -Xmx245m -XX:ActiveProcessorCount=1 -cp 'BOOT-INF/classes:BOOT-INF/lib/*' Probe.java "$@" """
        subprocess.run(["docker", "run", "-i", "--rm", "--network", NAME, "--memory", "480m",
                        "--cpus", "1", "-v", "sc4-worker:/worker:ro", "-e", "SC_SIM_CLUSTER_ENABLED=true",
                        "-e", "SC_SIM_REDIS_HOST=sim-redis", "--entrypoint", "bash", TOOL, "-ec", command,
                        "probe", *args], input=JAVA, text=True, check=True, timeout=165)
    try:
        start("sim-redis", "redis:7-alpine", "100m")
        start("broker", "apache/kafka:3.9.0", "620m",
              "KAFKA_LOG_CLEANER_DEDUPE_BUFFER_SIZE=16777216", "KAFKA_HEAP_OPTS=-Xmx355m -Xms96m -XX:ActiveProcessorCount=1",
              "KAFKA_NODE_ID=1", "KAFKA_PROCESS_ROLES=broker,controller",
              "KAFKA_LISTENERS=PLAINTEXT://:9092,CONTROLLER://:9093",
              "KAFKA_ADVERTISED_LISTENERS=PLAINTEXT://broker:9092",
              "KAFKA_CONTROLLER_LISTENER_NAMES=CONTROLLER", "KAFKA_CONTROLLER_QUORUM_VOTERS=1@broker:9093",
              "KAFKA_OFFSETS_TOPIC_REPLICATION_FACTOR=1", "KAFKA_GROUP_INITIAL_REBALANCE_DELAY_MS=1000",
              "KAFKA_INTER_BROKER_LISTENER_NAME=PLAINTEXT",
              "KAFKA_LISTENER_SECURITY_PROTOCOL_MAP=CONTROLLER:PLAINTEXT,PLAINTEXT:PLAINTEXT")
        probe("setup")
        for i in range(2):
            start("simulation-service", "sconnect/simulation:4.4.5", "535m",
                  "JAVA_TOOL_OPTIONS=-XX:ActiveProcessorCount=1 -Xmx265m -Xms32m -XX:+UseSerialGC",
                  "SC_SIM_CLUSTER_ENABLED=true", "SC_SIM_KAFKA_ENABLED=true",
                  "SPRING_KAFKA_BOOTSTRAP_SERVERS=broker:9092", "SC_SIM_REDIS_HOST=sim-redis",
                  "SC_SIM_MAX_CONCURRENT=1", "SC_SIM_INTERNAL_TOKEN", "SC_SIM_SERVICE_VERSION=4.4.5")
        probe()
    except Exception:
        for cid in containers:
            tail = run("logs", "--tail", "100", cid, stderr=subprocess.STDOUT)
            for line in tail.splitlines():
                if cid==containers[1] or any(x in line for x in ["ERROR", "Exception", "Caused by:", "acknowledg", "failed"]):
                    print(line[:320].replace(os.environ["SC_SIM_INTERNAL_TOKEN"], "[redacted]"))
        raise
    finally:
        if containers:
            subprocess.run(["docker", "rm", "-f", *containers], stdout=subprocess.DEVNULL)
        run("network", "rm", NAME)


if __name__ == "__main__":
    main()
