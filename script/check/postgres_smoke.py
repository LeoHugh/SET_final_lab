"""Run Core DAO methods against disposable PostgreSQL with two independent JDBC connections."""
import secrets
import os
import subprocess
import time

NAME = "pg-s4-" + secrets.token_hex(5)
TOOL = os.environ.get("SC_BUILD_IMAGE", "hermes-dev:4.4")
JAVA = """
import com.sconnect.server.service.setup.SimulationSchemaMigrationService;
import com.sconnect.server.simulation.dao.SimulationRepository;
import com.sconnect.server.simulation.dao.SimulationRepository.*;
import com.sconnect.server.simulation.model.CoreSimulationContracts.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.dao.DuplicateKeyException;
import java.util.*;
import java.util.concurrent.*;

class Probe {
  static UUID tenant=UUID.randomUUID(), user=UUID.randomUUID();
  static void insert(SimulationRepository dao,String key){
    var id=UUID.randomUUID();
    var task=new TaskRow(id,tenant,UUID.randomUUID(),"a".repeat(64),"smoke",
      SimulationTaskType.LOAD_FLOW,SimulationTaskStatus.PENDING,0,"{}",null,null,null,
      null,null,null,null,null,null,null,"trace",user,1L,null,null,null,1L,null,null);
    dao.insertIdempotentTaskWithOutbox(task,
      new OutboxRow(UUID.randomUUID(),id,"sim.task.req",id.toString(),"{}","PENDING",0,1L,1L),
      new IdempotencyRow(tenant,user,"route",key,"hash",id,1L));
  }
  public static void main(String[] args) throws Exception {
    var ds = new DriverManagerDataSource("jdbc:postgresql://db:5432/postgres","postgres",System.getenv("POSTGRES_PASSWORD"));
    var sql=new JdbcTemplate(ds);
    var dao=new SimulationRepository(sql);
    var tx=new TransactionTemplate(new DataSourceTransactionManager(ds));
    try(var pool=Executors.newFixedThreadPool(2)){
      var start=new CyclicBarrier(2);
      Callable<Boolean> initialize=()->{
        start.await(10,TimeUnit.SECONDS);
        tx.executeWithoutResult(t->{
          sql.queryForList(SimulationSchemaMigrationService.MIGRATION_LOCK_SQL);
          SimulationSchemaMigrationService.SCHEMA_STATEMENTS.forEach(sql::execute);
        });
        try { tx.executeWithoutResult(t->insert(dao,"same")); return true; }
        catch(DuplicateKeyException e){ return false; }
      };
      var a=pool.submit(initialize); var b=pool.submit(initialize);
      if(a.get().equals(b.get()))throw new AssertionError("Expected one idempotent write");
      tx.executeWithoutResult(t->{ insert(dao,"rollback"); t.setRollbackOnly(); });
      for(String table:List.of("simulation_task","simulation_idempotency","simulation_outbox")){
        if(sql.queryForObject("select count(*) from "+table,Integer.class)!=1)throw new AssertionError(table);
      }
      System.out.println("OK concurrent PostgreSQL schema DDL, idempotent insert and rollback: 1 binding, 1 task, 1 outbox");
      tx.executeWithoutResult(t->{for(int i=0;i<19;i++)insert(dao,"task"+i);});
      var barrier=new CyclicBarrier(2);
      Callable<List<UUID>> claimant=()->tx.execute(t->{
        var rows=dao.claimPendingOutbox(10,10000L,500L,1000L);
        try {barrier.await(10,TimeUnit.SECONDS);} catch(Exception ex){throw new RuntimeException(ex);}
        return rows.stream().map(OutboxRow::taskId).toList();
      });
      var first=pool.submit(claimant); var second=pool.submit(claimant);
      var unique=new HashSet<>(first.get()); unique.addAll(second.get());
      if(unique.size()!=20 || !tx.execute(t->dao.claimPendingOutbox(20,10200L,500L,1000L)).isEmpty())
        throw new AssertionError("Double claim");
      if(tx.execute(t->dao.claimPendingOutbox(20,11001L,500L,1000L)).size()!=20)
        throw new AssertionError("Stale claim was lost");
      System.out.println("OK FOR UPDATE SKIP LOCKED: 10 + 10 distinct tasks, 0 early reclaims, 20 recovered after lease");
    }
  }
}
"""


def main():
    os.environ["POSTGRES_PASSWORD"] = secrets.token_hex(24)
    subprocess.run(["docker", "network", "create", "--internal", NAME], check=True)
    try:
        subprocess.run(["docker", "run", "-d", "--rm", "--network", NAME, "--network-alias", "db",
                        "--name", NAME, "--memory", "220m", "-e", "POSTGRES_PASSWORD",
                        "postgres:16-alpine", "-c", "shared_buffers=32MB"], check=True)
        for _ in range(30):
            if not subprocess.run(["docker", "exec", NAME, "pg_isready", "-h", "127.0.0.1",
                                   "-U", "postgres"], stdout=subprocess.DEVNULL).returncode:
                break
            time.sleep(.5)
        subprocess.run(["docker", "run", "--rm", "-i", "--network", NAME, "--memory", "430m",
                        "-e", "POSTGRES_PASSWORD", "-v", "sc4-reactor:/core:ro", "--entrypoint", "bash", TOOL,
                        "-ec", """cd /tmp
cat >Probe.java
jar xf /core/deliverable/core/src/application/target/*-boot.jar
exec java -Xmx220m -XX:ActiveProcessorCount=1 -cp 'BOOT-INF/classes:BOOT-INF/lib/*' Probe.java"""],
                       input=JAVA, text=True, timeout=80, check=True)
    finally:
        subprocess.run(["docker", "rm", "-f", NAME], stdout=subprocess.DEVNULL)
        subprocess.run(["docker", "network", "rm", NAME], check=True)


if __name__ == "__main__":
    main()
