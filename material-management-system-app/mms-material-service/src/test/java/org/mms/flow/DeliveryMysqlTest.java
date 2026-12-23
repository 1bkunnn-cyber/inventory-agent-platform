package org.mms.flow;

import java.util.concurrent.*;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="FLOW_PROBE_SCHEMA",matches="probe_new")
class DeliveryMysqlTest {
    @Test void skipLockedRollbackRetryAndDeduplicate() throws Exception {
        String port=System.getenv("FLOW_PROBE_PORT");
        assertTrue(port.matches("[0-9]+"));
        var ds=new DriverManagerDataSource("jdbc:mysql://127.0.0.1:"+port+
            "/probe_delivery?allowPublicKeyRetrieval=true&useSSL=false","probe",System.getenv("FLOW_PROBE_SECRET"));
        var db=new JdbcTemplate(ds);
        var manager=new DataSourceTransactionManager(ds);
        var tx=new TransactionTemplate(manager);
        tx.setIsolationLevel(TransactionTemplate.ISOLATION_READ_COMMITTED);
        var service=new FlowService(db,manager);
        var meters=new SimpleMeterRegistry();
        var worker=new FlowDelivery(db,meters);
        db.update("insert into users(id,username,password,role) values(1,'owner','unused','EMPLOYEE'),(2,'staff','unused','EMPLOYEE')");
        db.update("insert into flow_tenant values(1,'probe',1)");
        db.update("insert into flow_member values(1,1,'ADMIN','HQ'),(1,2,'MEMBER','HQ')");
        for(int i=1;i<=52;i++){
            db.update("insert into flow_doc(id,tenantId,type,title,org,ownerId,quantity) values(?,1,'TICKET','probe','HQ',2,1)",i);
            db.update("insert into flow_audit(id,tenantId,documentId,actorId,action,requestId,payload,version) values(?,1,?,2,'CREATE',?,'{}',1)",i,i,"event"+i);
            db.update("insert into flow_event(id,tenantId,documentId,nextAt) values(?,1,?,'2001-01-01')",i,i);
        }
        // Force failure after the inbox insert. A poisoned head must not block the next eligible event.
        db.execute("alter table flow_event add constraint inject_send check(id<>51 or status<>'SENT')");
        try(var pool=Executors.newSingleThreadExecutor()){
            tx.executeWithoutResult(s->{
                assertEquals(50,db.queryForList("select id from flow_event order by id limit 50 for update").size());
                var other=pool.submit(worker::deliver);
                assertDoesNotThrow(()->{other.get(10,TimeUnit.SECONDS);});
                assertEquals(0,db.queryForObject("select count(*) from flow_inbox where eventId=51",Integer.class));
                assertEquals(2,db.queryForObject("select count(*) from flow_inbox where eventId=52",Integer.class));
                assertEquals(1,db.queryForObject("select attempts from flow_event where id=51",Integer.class));
            });
        }
        for(int i=0;i<4;i++){
            db.update("update flow_event set nextAt='2000-01-01' where id=51");
            worker.deliver();
        }
        assertEquals(5,db.queryForObject("select attempts from flow_event where id=51 and status='FAILED'",Integer.class));
        assertEquals(0,db.queryForObject("select count(*) from flow_inbox where eventId=51",Integer.class));
        assertEquals(403,assertThrows(ResponseStatusException.class,()->service.retry(2,1,51)).getStatusCode().value());
        db.execute("alter table flow_event drop check inject_send");
        db.update("insert into flow_inbox(eventId,userId,tenantId) values(51,1,1)");
        tx.executeWithoutResult(s->service.retry(1,1,51));
        try(var pool=Executors.newFixedThreadPool(2)){
            var first=pool.submit(worker::deliver);
            var second=pool.submit(new FlowDelivery(db,meters)::deliver);
            first.get(10,TimeUnit.SECONDS);
            second.get(10,TimeUnit.SECONDS);
        }
        assertEquals(104,db.queryForObject("select count(*) from flow_inbox",Integer.class));
        assertEquals(52,db.queryForObject("select count(*) from flow_event where status='SENT'",Integer.class));
        assertEquals(4,meters.get("flowmind.delivery.attempts").tag("result","retry").counter().count());
        assertEquals(1,meters.get("flowmind.delivery.attempts").tag("result","failed").counter().count());
        assertEquals(52,meters.get("flowmind.delivery.attempts").tag("result","sent").counter().count());
        assertEquals(0,meters.get("flowmind.delivery.attempts").tag("result","error").counter().count());
        db.update("insert into flow_event(id,tenantId,documentId) values(999,1,1)");
        worker.deliver();
        assertEquals(1,db.queryForObject("select attempts from flow_event where id=999 and status='PENDING'",Integer.class));
        System.out.println("DELIVERY_PROBE locked=50 sent=52 inbox=104 retries=4 exhausted=1 recovered=1 orphan_rejected=1");
        meters.close();
    }
}
