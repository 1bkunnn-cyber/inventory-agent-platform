package org.mms.studio;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.support.TransactionTemplate;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@EnabledIfEnvironmentVariable(named="FLOW_PROBE_SCHEMA", matches="probe_new")
class StudioMysqlLeaseTest {
    @Test void staleWritersCannotPublishOrTerminateSuccessors(){
        String port=System.getenv("FLOW_PROBE_PORT");
        assertTrue(port.matches("[0-9]+"));
        var ds=new DriverManagerDataSource("jdbc:mysql://127.0.0.1:"+port+
            "/probe_new?allowPublicKeyRetrieval=true&useSSL=false","probe",System.getenv("FLOW_PROBE_SECRET"));
        var tx=new TransactionTemplate(new DataSourceTransactionManager(ds));
        tx.setIsolationLevel(TransactionTemplate.ISOLATION_READ_COMMITTED);
        var db=new JdbcTemplate(ds);
        var meters=new SimpleMeterRegistry();
        tx.executeWithoutResult(status->{
            // Only claim in the disposable probe with empty queues. Roll back the cursor too.
            status.setRollbackOnly();
            assertEquals(0L,db.queryForObject("SELECT COUNT(*) FROM fm_worker_job",Long.class));
            assertEquals(0L,db.queryForObject("SELECT COUNT(*) FROM fm_team WHERE status='RUNNING'",Long.class));
            String id=UUID.randomUUID().toString();
            var queue=new StudioQueue(db,meters);
            queue.enqueue(id,91,73,id,"hash","{}","{}");
            var first=queue.claim();
            assertEquals(id,first.id());
            assertTrue(queue.save(first,"{\"wave\":1}","{\"step\":1}",StudioQueue.Outcome.PROGRESS));
            db.update("UPDATE fm_worker_job SET ready_at=NOW(6)-INTERVAL 1 SECOND WHERE uid=?",id);
            assertFalse(queue.renew(first));
            var resumed=queue.claim();
            assertEquals(first.epoch()+1,resumed.epoch());
            assertEquals("{\"step\":1}",resumed.checkpoint());
            assertFalse(queue.save(first,"stale","{}",StudioQueue.Outcome.DONE));
            queue.fail(first,"STALE","stale",false);
            assertEquals(2,meters.get("flowmind.worker.fenced").tag("queue","studio").counter().count());
            var beforeCommit=status.createSavepoint();
            assertTrue(queue.save(resumed,"done","{}",StudioQueue.Outcome.DONE));
            status.rollbackToSavepoint(beforeCommit);
            assertEquals(resumed.payload(),db.queryForObject("SELECT payload FROM fm_execution WHERE uid=?",String.class,id));
            assertTrue(queue.save(resumed,"done","{}",StudioQueue.Outcome.DONE));

            var studio=mock(StudioController.class);
            when(studio.scope(91,73)).thenReturn("scope");
            var team=new TeamRuntime(new ObjectMapper(),db,studio,new TeamQueue(db,meters,1));
            db.update("""
                INSERT INTO fm_team(uid,tenant_id,actor,request_key,visibility,input_json,status,created_ms,deadline)
                VALUES(?,91,73,?,'scope','{}','RUNNING',0,NOW(6)+INTERVAL 180 SECOND)
                """,id,id);
            team.add(id,0,Map.of("id","planner","after",List.of()),true);
            var old=team.claim();
            assertEquals(id,old.id());
            db.update("UPDATE fm_team_task SET ready_at=NOW(6)-INTERVAL 1 SECOND WHERE team_id=?",id);
            var current=team.claim();
            assertEquals(2,current.attempt());
            assertFalse(team.renew(old));
            team.complete(old,Map.of("summary","stale"),null,false);
            db.update("UPDATE fm_team SET deadline=NOW(6)-INTERVAL 1 SECOND WHERE uid=?",id);
            team.complete(old,null,"STALE",false);
            assertEquals(2,meters.get("flowmind.worker.fenced").tag("queue","team").counter().count());
            assertEquals("RUNNING",db.queryForObject("SELECT status FROM fm_team WHERE uid=?",String.class,id));
            assertTrue(team.renew(current));
            team.complete(current,Map.of("summary","late"),null,false);
            assertEquals("FAILED",db.queryForObject("SELECT status FROM fm_team WHERE uid=?",String.class,id));
            assertNull(db.queryForObject("SELECT result_json FROM fm_team_task WHERE team_id=?",String.class,id));
            assertEquals(1L,db.queryForObject("SELECT COUNT(*) FROM fm_team_message WHERE team_id=? AND kind='FAILED'",Long.class,id));
        });
    }
}
