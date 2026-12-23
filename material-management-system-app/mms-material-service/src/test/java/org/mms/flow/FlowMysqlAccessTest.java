package org.mms.flow;

import java.util.Map;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="FLOW_PROBE_SCHEMA", matches="probe_new")
class FlowMysqlAccessTest {
    @Test void submitAndRevokeCannotBothCommit() throws Exception {
        String port=System.getenv("FLOW_PROBE_PORT");
        assertTrue(port.matches("[0-9]+"));
        var ds=new DriverManagerDataSource("jdbc:mysql://127.0.0.1:"+port+
            "/probe_new?allowPublicKeyRetrieval=true&useSSL=false","probe",System.getenv("FLOW_PROBE_SECRET"));
        var db=new JdbcTemplate(ds);
        var f=new FlowService(db,new DataSourceTransactionManager(ds));
        long t=((Number)f.tenant(1,Map.of("name","access-race")).get("id")).longValue();
        long r=((Number)f.resource(1,t,Map.of("kind","STOCK","total",10,"name","access-stock")).get("id")).longValue();
        var member=Map.<String,Object>of("userId",2,"role","MEMBER","org","HQ");
        f.member(1,t,member);
        int created=0;
        try(var pool=Executors.newFixedThreadPool(2)){
            for(long i=0;i<20;i++){
                long revision=i;
                var gate=new CyclicBarrier(2);
                var create=pool.submit(()->{
                    gate.await(5,TimeUnit.SECONDS);
                    try{
                        return ((Number)f.create(2,t,Map.of("requestId","submit-"+revision,"type","STOCK",
                            "title","race","resourceId",r,"quantity",1)).get("id")).longValue();
                    } catch(ResponseStatusException denied){
                        assertEquals(403,denied.getStatusCode().value());
                        return 0L;
                    }
                });
                var remove=pool.submit(()->{
                    gate.await(5,TimeUnit.SECONDS);
                    try{return f.removeMember(1,t,2,revision).get("removed");}
                    catch(ResponseStatusException busy){
                        assertEquals(409,busy.getStatusCode().value());
                        return false;
                    }
                });
                long id=create.get(15,TimeUnit.SECONDS);
                assertEquals(id==0,remove.get(15,TimeUnit.SECONDS));
                if(id!=0){
                    created++;
                    f.act(2,t,id,Map.of("version",1,"action","CANCEL","requestId","cancel-"+i));
                    assertEquals(true,f.removeMember(1,t,2,revision).get("removed"));
                }
                assertEquals(0L,f.resources(1,t).get(0).get("reserved"));
                assertEquals(403,assertThrows(ResponseStatusException.class,()->f.documents(2,t)).getStatusCode().value());
                f.member(1,t,member);
                assertEquals(409,assertThrows(ResponseStatusException.class,
                    ()->f.removeMember(1,t,2,revision)).getStatusCode().value());
            }
        }
        // Force removal to take the membership lock first.
        var tx=new org.springframework.transaction.support.TransactionTemplate(new DataSourceTransactionManager(ds));
        try(var pool=Executors.newSingleThreadExecutor()){
            var waiting=new CountDownLatch(1);
            Future<?> writer=tx.execute(status->{
                assertEquals(true,f.removeMember(1,t,2,20L).get("removed"));
                var job=pool.submit(()->{
                    waiting.countDown();
                    f.create(2,t,Map.of("requestId","after-removal","type","STOCK","title","race","resourceId",r,"quantity",1));
                });
                assertDoesNotThrow(()->{assertTrue(waiting.await(5,TimeUnit.SECONDS));});
                assertThrows(TimeoutException.class,()->job.get(200,TimeUnit.MILLISECONDS));
                return job;
            });
            var denied=assertThrows(ExecutionException.class,()->writer.get(10,TimeUnit.SECONDS));
            assertEquals(403,((ResponseStatusException)denied.getCause()).getStatusCode().value());
            assertEquals(0L,f.resources(1,t).get(0).get("reserved"));
        }
        System.out.println("ACCESS_RACE created="+created+" removed="+(20-created));
    }
}
