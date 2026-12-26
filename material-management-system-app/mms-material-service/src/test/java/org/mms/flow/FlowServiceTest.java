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
        String sql=(Files.readString(Path.of("../../demo/V7__flow.sql"))+"\n"+
            Files.readString(Path.of("../../demo/flow_seed.sql"))).replace(" COLLATE utf8mb4_bin","")
            .replace("SET NAMES utf8mb4;","")
            .replace("IF(username='manager','ADMIN','MEMBER')","case when username='manager' then 'ADMIN' else 'MEMBER' end")
            .replaceAll(" ENGINE=InnoDB[^;]*","");
        for(String s:sql.split(";")) if(!s.isBlank()) db.execute(s);
        migrate("V11__ledger.sql");
        migrate("V18__fulfillment.sql");
        migrate("V19__access.sql");
        migrate("V22__count.sql");
    }
    @Test void removeRequiresAuthorityAndClosedWork() {
        fails(403,()->f.removeMember(2,1,1,null));
        fails(409,()->f.removeMember(1,1,1,null));
        long id=approvedStock();
        f.act(1,1,id,batch("partial",2,15));
        fails(409,()->f.removeMember(1,1,2,0L));
        fails(409,()->f.member(1,1,Map.of("userId",2,"role","MEMBER","org","分部")));
        assertStock(85,45,1);
        act(2,id,3,"CANCEL");
        assertEquals(true,f.removeMember(1,1,2,0L).get("removed"));
        fails(403,()->open("STOCK","stock"));
        fails(403,()->f.documents(2,1));
        assertEquals(4,f.audit(1,1,id).size());
        assertStock(85,0,1);
    }
    @Test void membershipAuditIsAtomicAndScoped(){
        fails(403,()->f.memberHistory(2,1,Long.MAX_VALUE));
        db.execute("alter table flow_member_audit add constraint reject_removal check(action<>'REMOVE')");
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,()->f.removeMember(1,1,2,0L));
        assertEquals(2,f.members(1,1).size());
        assertNull(f.tenants(2).get(0).get("grantRevision"));
        db.execute("alter table flow_member_audit drop constraint reject_removal");
        f.removeMember(1,1,2,0L);
        f.removeMember(1,1,2,0L);
        f.member(1,1,Map.of("userId",2,"role","MEMBER","org","HQ"));
        f.member(1,1,Map.of("userId",2,"role","MANAGER","org","HQ"));
        var history=f.memberHistory(1,1,Long.MAX_VALUE);
        assertEquals(List.of("CHANGE","ADD","REMOVE"),history.stream().map(row->row.get("action")).toList());
        assertEquals("MEMBER",history.get(0).get("previousRole"));
        assertEquals(1,f.memberHistory(1,1,(Long)history.get(1).get("id")).size());
    }
    @Test void assigneeMustBeReplacedOrTicketClosed() {
        db.update("insert into users values(3,'other')");
        f.member(1,1,Map.of("userId",3,"org","总部","role","MEMBER"));
        long id=(Long)f.create(3,1,Map.of("type","TICKET","title","维修","requestId","repair")).get("id");
        act(1,id,1,"APPROVE");
        act(1,id,2,"ASSIGN");
        fails(409,()->f.removeMember(1,1,2,null));
        act(2,id,3,"COMPLETE");
        assertEquals(true,f.removeMember(1,1,2,null).get("removed"));
    }
    @Test void concurrentRemovalAndRejoinPreserveTenantAndRevision() throws Exception {
        long other=(Long)tx.execute(s->f.tenant(2,Map.of("name","其他"))).get("id");
        fails(403,()->f.removeMember(1,other,2,null));
        var start=new CyclicBarrier(2);
        try(var pool=Executors.newFixedThreadPool(2)){
            Callable<Object> remove=()->{
                start.await(3,TimeUnit.SECONDS);
                return f.removeMember(1,1,2,0L).get("removed");
            };
            var a=pool.submit(remove);
            var b=pool.submit(remove);
            assertNotEquals(a.get(5,TimeUnit.SECONDS),b.get(5,TimeUnit.SECONDS));
        }
        assertEquals(other,f.tenants(2).get(0).get("id"));
        var original=Map.<String,Object>of("userId",2,"role","MEMBER","org","总部");
        f.member(1,1,original);
        f.member(1,1,original);
        assertEquals(1L,f.tenants(2).get(0).get("grantRevision"));
        fails(409,()->f.removeMember(1,1,2,0L));
        f.member(1,1,Map.of("userId",2,"role","MANAGER","org","总部"));
        f.member(1,1,Map.of("userId",2,"role","MANAGER","org","分部"));
        assertEquals(3L,f.members(1,1).get(1).get("revision"));
    }
    void migrate(String name) throws Exception {
        String ledger=Files.readString(Path.of("../../demo",name)).replace(" ENGINE=InnoDB","")
            .replace(" COLLATE utf8mb4_bin","");
        for(String s:ledger.split(";")) if(!s.isBlank()) db.execute(s);
    }
    Map<String,Object> open(String type,String key) {
        return f.create(2,1,Map.of("title","申请","type",type,"resourceId",1,"quantity",60,"requestId",key));
    }
    void act(long u,long id,int v,String action){
        f.act(u,1,id,Map.of("action",action,"requestId",action+id,"version",v,"assigneeId",2));
    }
    long approvedStock() {
        long id=(Long)open("STOCK","stock").get("id");
        act(1,id,1,"APPROVE");
        return id;
    }
    Map<String,Object> batch(String key,int version,Object quantity) {
        return Map.of("action","COMPLETE","requestId",key,"version",version,"quantity",quantity);
    }
    static void fails(int code,Runnable operation) {
        var failure=assertThrows(ResponseStatusException.class,operation::run);
        assertEquals(code,failure.getStatusCode().value(),failure.getReason());
    }
    void assertStock(long total,long reserved,int movements) {
        var ledger=f.ledger(1,1,1,Long.MAX_VALUE);
        var balance=(Map<?,?>)ledger.get("balance");
        assertEquals(total,balance.get("total"));
        assertEquals(reserved,balance.get("reserved"));
        assertEquals(total,((Number)balance.get("expected")).longValue());
        assertEquals(reserved,((Number)balance.get("expectedReserved")).longValue());
        assertEquals(movements,((List<?>)ledger.get("entries")).size());
    }
    @Test void partialReplayAndOwnerCancellation() {
        long id=approvedStock();
        var first=batch("first",2,15);
        fails(403,()->f.act(2,1,id,first));
        for(Object invalid:List.of(0,-1,1.5,"x"))
            fails(400,()->f.act(1,1,id,batch("invalid",2,invalid)));
        var partial=f.act(1,1,id,first);
        assertEquals("APPROVED",partial.get("status"));
        assertEquals(15L,((Number)partial.get("fulfilled")).longValue());
        assertStock(85,45,1);
        fails(409,()->f.act(1,1,id,batch("first",2,16)));
        fails(409,()->f.act(1,1,id,batch("excess",3,46)));
        f.act(1,1,id,batch("second",3,10));
        assertStock(75,35,2);
        act(2,id,4,"CANCEL");
        act(2,id,4,"CANCEL");
        f.act(1,1,id,first);
        fails(409,()->f.act(1,1,id,batch("closed",5,1)));
        var doc=f.documents(2,1).get(0);
        assertEquals("CANCELLED",doc.get("status"));
        assertEquals(25L,((Number)doc.get("fulfilled")).longValue());
        assertEquals(60L,doc.get("quantity"));
        assertStock(75,0,2);
        var audit=f.audit(2,1,id);
        assertEquals(5,audit.size());
        assertEquals(-15L,audit.get(2).get("delta"));
        assertEquals(-10L,audit.get(3).get("delta"));
        assertEquals(5,f.events(1,1).size());
    }
    @Test void repeatedUpgradePreservesLegacyAndNewMovements() throws Exception {
        // Simulate a V11 completed issue before the first V18 backfill.
        long id=approvedStock();
        db.update("update flow_resource set total=40,reserved=0 where id=1");
        db.update("update flow_doc set status='COMPLETED',version=3 where id=?",id);
        db.update("insert into flow_movement(tenantId,resourceId,documentId,actorId,delta) values(1,1,?,1,-60)",id);
        migrate("V18__fulfillment.sql");
        assertStock(40,0,1);
        long next=(Long)f.create(2,1,Map.of("title","新单","type","STOCK","resourceId",1,
            "quantity",30,"requestId","after-upgrade")).get("id");
        act(1,next,1,"APPROVE");
        f.act(1,1,next,batch("after",2,10));
        migrate("V18__fulfillment.sql");
        assertStock(30,20,2);
        assertEquals(1,db.queryForObject("select count(*) from flow_movement",Integer.class));
    }
    @Test void concurrentBatchesSerializeByVersionAndCursorKeepsBothPostings() throws Exception {
        long id=approvedStock();
        var start=new CyclicBarrier(2);
        try(var pool=Executors.newFixedThreadPool(2)){
            List<Future<Integer>> results=new ArrayList<>();
            for(String key:List.of("left","right")) results.add(pool.submit(()->{
                start.await(3,TimeUnit.SECONDS);
                try { f.act(1,1,id,batch(key,2,20)); return 200; }
                catch(ResponseStatusException ex){ return ex.getStatusCode().value(); }
            }));
            assertEquals(Set.of(200,409),new HashSet<>(List.of(results.get(0).get(5,TimeUnit.SECONDS),
                results.get(1).get(5,TimeUnit.SECONDS))));
        }
        assertStock(80,40,1);
        act(1,id,3,"COMPLETE");
        assertStock(40,0,2);
        var doc=f.documents(2,1).get(0);
        assertEquals("COMPLETED",doc.get("status"));
        assertEquals(60L,((Number)doc.get("fulfilled")).longValue());
        var latest=(Map<?,?>)((List<?>)f.ledger(1,1,1,Long.MAX_VALUE).get("entries")).get(0);
        assertEquals(-40L,latest.get("delta"));
        var older=(List<?>)f.ledger(1,1,1,(Long)latest.get("id")).get("entries");
        assertEquals(1,older.size());
        assertEquals(-20L,((Map<?,?>)older.get(0)).get("delta"));
    }
    @Test void expiryReleasesOnlyOutstandingHold() {
        long id=approvedStock();
        f.act(1,1,id,batch("issued",2,12));
        f.create(2,1,Map.of("title","第二单","type","STOCK","resourceId",1,"quantity",30,"requestId","other-hold"));
        db.update("update flow_doc set dueAt='2020-01-01' where id=?",id);
        f.sweepDeadlines();
        f.sweepDeadlines();
        assertStock(88,30,1);
        assertEquals(4,f.audit(1,1,id).size());
    }
    @Test void failedOutboxInsertRollsBackEntireBatchAndAllowsRetry() {
        long id=approvedStock();
        var request=batch("retry",2,20);
        db.execute("alter table flow_event add constraint inject_failure check(id<=2)");
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,()->f.act(1,1,id,request));
        assertStock(100,60,0);
        assertEquals(0L,((Number)f.documents(2,1).get(0).get("fulfilled")).longValue());
        assertEquals(2,f.audit(1,1,id).size());
        assertEquals(2,f.events(1,1).size());
        assertEquals(0,db.queryForObject("select count(*) from flow_command where requestId='retry'",Integer.class));
        db.execute("alter table flow_event drop constraint inject_failure");
        f.act(1,1,id,request);
        f.act(1,1,id,request);
        assertStock(80,40,1);
        assertEquals(3,f.audit(1,1,id).size());
        assertEquals(3,f.events(1,1).size());
    }
    @Test void adminOfSecondTenantCannotUseForeignIds() {
        long id=approvedStock();
        long other=(Long)f.tenant(1,Map.of("name","独立团队")).get("id");
        var request=batch("tenant",2,20);
        fails(403,()->f.documents(2,other));
        fails(404,()->f.act(1,other,id,request));
        fails(404,()->f.audit(1,other,id));
        fails(404,()->f.ledger(1,other,1,Long.MAX_VALUE));
        fails(404,()->f.create(1,other,Map.of("requestId","foreign","title","跨租户",
            "type","STOCK","resourceId",1,"quantity",1)));
        assertTrue(f.events(1,other).isEmpty());
        assertStock(100,60,0);
        f.act(1,1,id,request);
        assertStock(80,40,1);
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
