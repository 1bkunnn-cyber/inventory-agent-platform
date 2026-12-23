package org.mms.flow;

import org.junit.jupiter.api.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class FlowPagingTest {
    final FlowServiceTest fixture=new FlowServiceTest();
    final FlowService service=fixture.f;

    @BeforeEach void init() throws Exception {
        fixture.init();
        fixture.migrate("V20__paging.sql");
        fixture.db.execute("""
            insert into flow_doc(id,tenantId,org,ownerId,assigneeId,title,type,status,quantity,dueAt) values
            (1,1,'总部',2,null,'领用%_','STOCK','PENDING',2,null),
            (2,1,'总部',1,2,'维修','TICKET','ASSIGNED',1,null),
            (3,1,'总部',2,null,'已发','STOCK','COMPLETED',1,null),
            (4,1,'分部',2,null,'异地','STOCK','PENDING',1,null),
            (5,2,'总部',2,null,'异租户','STOCK','PENDING',1,null),
            (6,1,'总部',1,null,'本人','TICKET','PENDING',1,null),
            (7,1,'总部',2,null,'过期','STOCK','APPROVED',1,'2020-01-01'),
            (8,1,'总部',2,null,'过期','BOOKING','PENDING',1,'2020-01-01')
            """);
    }

    @SuppressWarnings("unchecked")
    List<Long> ids(Map<String,Object> page){
        return ((List<Map<String,Object>>)page.get("items")).stream().map(d->(Long)d.get("id")).toList();
    }

    @Test void cursorCountsAndIsolation(){
        var first=service.documentPage(2,1,"all","",null,2);
        assertEquals(List.of(8L,7L),ids(first));
        assertEquals(Map.of("all",5L,"mine",4L,"work",1L,"done",1L,"review",0L),first.get("counts"));
        fixture.db.update("insert into flow_doc(id,tenantId,org,ownerId,title,type,quantity) values(9,1,'总部',2,'新增','STOCK',1)");
        var next=service.documentPage(2,1,"all","",(Long)first.get("nextBefore"),3);
        assertEquals(List.of(3L,2L,1L),ids(next));
        assertNull(next.get("nextBefore"));
        assertEquals(6L,((Map<?,?>)next.get("counts")).get("all"));
        fixture.fails(403,()->service.documentPage(2,2,"all","",null,10));
    }

    @Test void roleQueuesAndExpiry(){
        assertEquals(List.of(4L,1L),ids(service.documentPage(1,1,"review","",null,10)));
        assertEquals(List.of(2L),ids(service.documentPage(2,1,"work","",null,10)));
        assertEquals(List.of(2L),ids(service.documentPage(1,1,"work","",null,10)));
        fixture.db.update("update flow_member set role='MANAGER' where userId=1");
        assertEquals(List.of(1L),ids(service.documentPage(1,1,"review","",null,10)));
    }

    @Test void literalSearchAndValidation(){
        assertEquals(List.of(1L),ids(service.documentPage(2,1,"mine","%_",null,10)));
        assertEquals(List.of(3L),ids(service.documentPage(2,1,"all","#3",null,10)));
        var result=service.documentPage(2,1,"done","物资",null,10);
        assertEquals(List.of(3L),ids(result));
        assertEquals(3L,((Map<?,?>)result.get("counts")).get("all"));
        assertEquals(List.of(),ids(service.documentPage(2,1,"all","' or 1=1",null,10)));
        fixture.fails(400,()->service.documentPage(2,1,"bad","",null,10));
        fixture.fails(400,()->service.documentPage(2,1,"mine","",0L,10));
        fixture.fails(400,()->service.documentPage(2,1,"mine","",null,101));
    }

    @Test void failedEventsRemainVisibleWithoutMatchingAudit(){
        fixture.db.execute("insert into flow_event(id,tenantId,documentId,status) values(1,1,1,'FAILED'),(2,1,2,'PENDING'),(3,2,1,'FAILED')");
        fixture.db.execute("insert into flow_audit(id,tenantId,documentId,actorId,action,requestId,payload,version) values(1,2,1,2,'SECRET','r','{}',1)");
        var events=service.events(1,1);
        assertEquals(List.of(1L,2L),events.stream().map(e->e.get("id")).toList());
        assertNull(events.get(0).get("action"));
    }
}
