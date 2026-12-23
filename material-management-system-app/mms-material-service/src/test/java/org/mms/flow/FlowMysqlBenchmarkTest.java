package org.mms.flow;

import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="FLOW_PROBE_PORT", matches="[0-9]+")
class FlowMysqlBenchmarkTest {
    @Test void exercise() throws Exception {
        String schema=System.getenv("FLOW_PROBE_SCHEMA");
        assertTrue(Set.of("probe_old","probe_new").contains(schema));
        var ds=new DriverManagerDataSource("jdbc:mysql://127.0.0.1:"+System.getenv("FLOW_PROBE_PORT")+
            "/"+schema+"?allowPublicKeyRetrieval=true&useSSL=false","probe",System.getenv("FLOW_PROBE_SECRET"));
        var db=new JdbcTemplate(ds);
        var f=new FlowService(db,new DataSourceTransactionManager(ds));
        try(var pool=Executors.newFixedThreadPool(4)){
            var results=new ArrayList<Future<Boolean>>();
            for(int i=0;i<40;i++){
                int k=i;
                results.add(pool.submit(()->{
                    try {
                        f.create(2,1,Map.of("requestId","stock"+k,"type","STOCK","resourceId",1,"quantity",5,"title","probe"));
                        return true;
                    } catch(ResponseStatusException ex){
                        assertEquals(409,ex.getStatusCode().value());
                        return false;
                    }
                }));
            }
            int accepted=0;
            for(var result:results) if(result.get()) accepted++;
            assertEquals(20,accepted);
            assertEquals(100L,f.resources(1,1).get(0).get("reserved"));
        }
        for(var d:f.documents(2,1)){
            long id=((Number)d.get("id")).longValue();
            f.act(1,1,id,Map.of("version",1,"action","APPROVE","requestId","a"+id));
            f.act(1,1,id,Map.of("version",2,"action","COMPLETE","requestId","b"+id));
        }
        for(int i=-20;i<100;i++){
            long start=System.nanoTime();
            var report=f.ledger(1,1,1,Long.MAX_VALUE);
            long elapsed=System.nanoTime()-start;
            assertEquals(20,((List<?>)report.get("entries")).size());
            if(i>=0) System.out.println("PROBE_NS "+elapsed);
        }
        if(schema.equals("probe_new")){
            db.update("update flow_resource set total=10 where id=1");
            db.update("update flow_balance set opening=opening+10 where resourceId=1");
            long id=((Number)f.create(2,1,Map.of("requestId","split","type","STOCK","resourceId",1,"quantity",8,"title","probe")).get("id")).longValue();
            f.act(1,1,id,Map.of("version",1,"action","APPROVE","requestId","accept"));
            var batch=Map.<String,Object>of("version",2,"action","COMPLETE","quantity",3,"requestId","batch");
            f.act(1,1,id,batch);
            f.act(1,1,id,batch);
            f.act(2,1,id,Map.of("version",3,"action","CANCEL","requestId","cancel"));
            var b=(Map<?,?>)f.ledger(1,1,1,Long.MAX_VALUE).get("balance");
            for(String k:List.of("total","expected","reserved","expectedReserved"))
                assertEquals(k.equals("total")||k.equals("expected")?7:0,((Number)b.get(k)).longValue());
        }
    }
}
