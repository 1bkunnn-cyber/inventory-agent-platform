package org.mms.studio;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.nio.file.*;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.support.TransactionTemplate;
import static org.junit.jupiter.api.Assertions.*;

/** A separate JVM exits after executing DONE but before its transaction can commit. */
@EnabledIfEnvironmentVariable(named="FLOW_PROBE_SCHEMA",matches="probe_new")
class StudioCrashMysqlTest {
    private static JdbcTemplate database(){
        String port=System.getenv("FLOW_PROBE_PORT");
        if(!"probe_new".equals(System.getenv("FLOW_PROBE_SCHEMA")) || !port.matches("[0-9]+"))
            throw new IllegalStateException("Disposable MySQL probe only");
        return new JdbcTemplate(new DriverManagerDataSource("jdbc:mysql://127.0.0.1:"+port+
            "/probe_new?allowPublicKeyRetrieval=true&useSSL=false","probe",System.getenv("FLOW_PROBE_SECRET")));
    }
    private static TransactionTemplate transactions(JdbcTemplate db){
        var tx=new TransactionTemplate(new DataSourceTransactionManager(db.getDataSource()));
        tx.setIsolationLevel(TransactionTemplate.ISOLATION_READ_COMMITTED);
        return tx;
    }
    public static void main(String[] args){
        if(args.length!=1 || !"true".equals(System.getProperty("flow.disposable.child"))) return;
        var db=database();
        var tx=transactions(db);
        var queue=new StudioQueue(db,new SimpleMeterRegistry());
        var job=tx.execute(s->queue.claim());
        assertEquals(args[0],job.id());
        tx.executeWithoutResult(s->assertTrue(queue.save(job,"{\"step\":1}","{\"resume\":2}",StudioQueue.Outcome.PROGRESS)));
        tx.executeWithoutResult(s->{
            assertTrue(queue.save(job,"{\"step\":2}","{}",StudioQueue.Outcome.DONE));
            Runtime.getRuntime().halt(17);
        });
    }
    @Test void restartFromLastCommittedCheckpoint(@TempDir Path tmp) throws Exception {
        var db=database();
        var tx=transactions(db);
        var next=new StudioQueue(db,new SimpleMeterRegistry());
        String id=UUID.randomUUID().toString();
        assertEquals(0L,db.queryForObject("select count(*) from fm_worker_job",Long.class));
        tx.executeWithoutResult(s->next.enqueue(id,91,73,id,"probe","{}","{}"));
        Path options=tmp.resolve("child.args");
        String cp=System.getProperty("surefire.test.class.path",System.getProperty("java.class.path"));
        Files.writeString(options,"-cp \""+cp.replace('\\','/')+"\"");
        var child=new ProcessBuilder(Path.of(System.getProperty("java.home"),"bin","java.exe").toString(),
            "-Xmx128m","-XX:ActiveProcessorCount=1","-Dflow.disposable.child=true","@"+options,
            StudioCrashMysqlTest.class.getName(),id).redirectErrorStream(true).redirectOutput(tmp.resolve("child.log").toFile()).start();
        try {
            assertTrue(child.waitFor(30,TimeUnit.SECONDS));
            assertEquals(17,child.exitValue(),Files.readString(tmp.resolve("child.log")));
        } finally {
            if(child.isAlive())child.destroyForcibly();
        }
        assertNull(tx.execute(s->next.claim()));
        assertEquals(1,db.update("update fm_worker_job set ready_at=now(6)-interval 1 second where uid=?",id));
        var resumed=tx.execute(s->next.claim());
        assertEquals(2,resumed.epoch());
        assertEquals("{\"resume\":2}",resumed.checkpoint());
        assertEquals("{\"step\":1}",resumed.payload());
        tx.executeWithoutResult(s->assertTrue(next.save(resumed,"{\"step\":2}","{}",StudioQueue.Outcome.DONE)));
        assertEquals(0L,db.queryForObject("select count(*) from fm_worker_job where uid=?",Long.class,id));
        assertEquals("{\"step\":2}",db.queryForObject("select payload from fm_execution where uid=?",String.class,id));
        System.out.println("LEASE_PROBE child_exit=17 uncommitted_done_rolled_back=1 recovered_epoch=2 checkpoint=2");
    }
}
