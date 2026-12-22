package org.mms.flow;

import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

class FlowServiceTest {
    final DriverManagerDataSource ds=new DriverManagerDataSource("jdbc:h2:mem:"+UUID.randomUUID()+";MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE");
    final JdbcTemplate db=new JdbcTemplate(ds);
    final TransactionTemplate tx=new TransactionTemplate(new DataSourceTransactionManager(ds));
    final FlowService f=new FlowService(db,tx.getTransactionManager());
    @BeforeEach void init() throws Exception {
        db.execute("create table users(id bigint primary key,username varchar(50))");
        db.execute("insert into users values(1,'manager'),(2,'staff')");
        String sql=Files.readString(Path.of("../../demo/V7__flow.sql")).replace(" COLLATE utf8mb4_bin","")
            .replace("IF(username='manager','ADMIN','MEMBER')","case when username='manager' then 'ADMIN' else 'MEMBER' end")
            .replaceAll(" ENGINE=InnoDB[^;]*","");
        for(String s:sql.split(";")) if(!s.isBlank()) db.execute(s);
        String ledger=Files.readString(Path.of("../../demo/V11__ledger.sql")).replaceAll(" ENGINE=InnoDB","");
        for(String s:ledger.split(";")) if(!s.isBlank()) db.execute(s);
    }
    Map<String,Object> open(String type,String key) {
        return f.create(2,1,Map.of("title","申请","type",type,"resourceId",1,"quantity",60,"requestId",key));
    }
    void act(long u,long id,int v,String action){
        f.act(u,1,id,Map.of("action",action,"requestId",action+id,"version",v,"assigneeId",2));
    }
    @Test void concurrency() throws Exception {
        try(var pool=Executors.newFixedThreadPool(2)){
            var first=pool.submit(()->open("STOCK","same"));
            var second=pool.submit(()->open("STOCK","same"));
            long id=(Long)first.get().get("id");
            assertEquals(id,second.get().get("id"));
            assertThrows(ResponseStatusException.class,()->open("STOCK","other"));
            assertThrows(ResponseStatusException.class,()->act(2,id,1,"APPROVE"));
            act(1,id,1,"REJECT");
            assertEquals(0L,f.resources(1,1).get(0).get("reserved"));
            assertEquals(2,f.audit(2,1,id).size());
        }
    }
    @Test void workflow(){
        long id=(Long)open("TICKET","t").get("id");
        act(1,id,1,"APPROVE");
        assertThrows(ResponseStatusException.class,()->act(1,id,1,"ASSIGN"));
        act(1,id,2,"ASSIGN");
        act(2,id,3,"COMPLETE");
        assertEquals("COMPLETED",f.documents(2,1).get(0).get("status"));
        long p=(Long)open("PURCHASE","p").get("id");
        act(1,p,1,"APPROVE");
        act(1,p,2,"COMPLETE");
        act(1,p,2,"COMPLETE");
        assertEquals(1,((List<?>)f.ledger(1,1,1,Long.MAX_VALUE).get("entries")).size());
        assertThrows(ResponseStatusException.class,()->f.ledger(2,1,1,Long.MAX_VALUE));
        assertEquals(160L,f.resources(2,1).get(0).get("total"));
        assertThrows(ResponseStatusException.class,()->f.documents(2,99));
    }
    @Test void selfReview(){
        long id=(Long)f.create(1,1,Map.of("title","本人申请","type","TICKET","requestId","mine")).get("id");
        for(String action:List.of("APPROVE","REJECT")){
            var error=assertThrows(ResponseStatusException.class,()->act(1,id,1,action));
            assertEquals(403,error.getStatusCode().value());
        }
        assertEquals(1,f.audit(1,1,id).size());
        act(1,id,1,"CANCEL");
    }
    @Test void independentResourceAndPressure() throws Exception {
        var start=new CountDownLatch(1);
        var release=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(8)){
            var blocker=pool.submit(()->tx.executeWithoutResult(s->{
                f.create(2,1,Map.of("type","BOOKING","requestId","locked","title","会议","resourceId",2,
                    "startAt","2099-01-02T12:00","endAt","2099-01-02T13:00"));
                start.countDown();
                try { release.await(4,TimeUnit.SECONDS); }
                catch(InterruptedException e){throw new RuntimeException(e);}
            }));
            assertTrue(start.await(2,TimeUnit.SECONDS));
            try {pool.submit(()->open("STOCK","independent")).get(2,TimeUnit.SECONDS);}
            finally {release.countDown();}
            blocker.get();
            var results=new ArrayList<Future<Integer>>();
            for(int i=0;i<80;i++){
                String key="load-"+i;
                results.add(pool.submit(()->{
                    try {
                        f.create(2,1,Map.of("title","领用","type","STOCK","resourceId",1,"quantity",1,"requestId",key));
                        return 1;
                    } catch(ResponseStatusException e){
                        assertEquals("可用库存不足",e.getReason());
                        return 0;
                    }
                }));
            }
            int accepted=0;
            for(var r:results) accepted+=r.get();
            assertEquals(40,accepted);
            assertEquals(100L,f.resources(1,1).get(0).get("reserved"));
        }
    }
    @Test void twoDeadlineWorkers() throws Exception {
        long stock=(Long)open("STOCK","hold").get("id");
        act(1,stock,1,"APPROVE");
        long ticket=(Long)open("TICKET","late").get("id");
        long room=(Long)f.create(2,1,Map.of("type","BOOKING","title","会议","requestId","room",
            "resourceId",2,"startAt","2099-03-08T10:00","endAt","2099-03-08T11:00")).get("id");
        assertEquals(3,db.update("update flow_doc set dueAt='2020-01-01' where dueAt is not null"));
        assertThrows(ResponseStatusException.class,()->act(1,stock,2,"COMPLETE"));
        assertThrows(ResponseStatusException.class,()->act(1,room,1,"APPROVE"));
        try(var pool=Executors.newFixedThreadPool(2)){
            var second=new FlowService(db,tx.getTransactionManager());
            var left=pool.submit(f::sweepDeadlines);
            var right=pool.submit(second::sweepDeadlines);
            left.get();
            right.get();
        }
        f.sweepDeadlines();
        assertEquals(0L,f.resources(1,1).get(0).get("reserved"));
        assertEquals(2,db.queryForObject("select count(*) from flow_doc where status='CANCELLED'",Integer.class));
        assertEquals(1,f.events(1,1).stream().filter(e->"SLA_OVERDUE".equals(e.get("action"))).count());
        assertEquals(2,f.audit(2,1,ticket).size());
        act(1,ticket,2,"APPROVE");
        f.sweepDeadlines();
        assertEquals(3,f.audit(2,1,ticket).size());
    }
    @Test void booking(){
        for(int i=0;i<2;i++){
            Map<String,Object> body=Map.of("requestId","b"+i,"title","会议","type","BOOKING","resourceId",2,
                "startAt","2099-10-10T12:00","endAt","2099-10-10T13:00");
            Runnable book=()->tx.executeWithoutResult(s->f.create(2,1,body));
            if(i==0) book.run();
            else assertThrows(ResponseStatusException.class,book::run);
        }
    }
}
