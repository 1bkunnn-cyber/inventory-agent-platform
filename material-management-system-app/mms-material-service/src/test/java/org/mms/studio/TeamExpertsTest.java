package org.mms.studio;

import java.util.*;
import org.junit.jupiter.api.*;
import org.mms.ai.ModelGateway;
import org.mms.flow.FlowService;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TeamExpertsTest {
    final FlowService flow=mock(FlowService.class);
    final TenantSearch search=mock(TenantSearch.class);
    final ModelGateway model=mock(ModelGateway.class);
    final TeamExperts experts=new TeamExperts(flow,search,model);
    final Map<String,Object> input=new HashMap<>(Map.of("goal","采购物资","quantity",10,"resourceId",5,"unitPriceCents",100,"budgetCents",400));
    final Map<String,Map<String,Object>> results=new HashMap<>();

    private Map<String,Object> doc(int id,String type,String status,int qty) {
        return Map.of("id",id,"type",type,"status",status,"resourceId",5,"quantity",qty,
            "fulfilled","STOCK".equals(type)&&"COMPLETED".equals(status)?qty:0);
    }
    @BeforeEach void setup() throws Exception {
        when(flow.tenants(7)).thenReturn(List.of(Map.of("id",1,"role","ADMIN")));
        when(flow.resources(7,1)).thenReturn(List.of(Map.of("id",5,"kind","STOCK","name","采集卡","total",6,"reserved",2)));
        when(flow.documents(7,1)).thenReturn(List.of(doc(1,"PURCHASE","APPROVED",2),
            doc(2,"PURCHASE","COMPLETED",8), doc(3,"STOCK","COMPLETED",3)));
        when(search.find(eq(1L),anyString(),eq(true))).thenReturn(List.of(Map.of("source","采购制度","text","采购申请需要审批")));
        when(model.choose(eq(7L),eq(1L),anyString(),anyString(),anyList())).thenAnswer(call ->
            new ModelGateway.Selection(call.<List<String>>getArgument(4).getFirst(),"offline","rules",0));
    }

    @SuppressWarnings("unchecked")
    private Map<String,Object> run(List<Map<String,Object>> nodes) {
        for (var node:nodes) {
            var deps=new HashMap<String,Map<String,Object>>();
            for (String key:(List<String>)node.get("after")) deps.put(key,Objects.requireNonNull(results.get(key)));
            results.put(node.get("id").toString(),experts.execute(1,7,input,node,deps));
        }
        return results.get(nodes.getLast().get("id"));
    }

    @Test void customDiscoveryExecutesAndRechecksAdmin(){
        input.clear();
        input.putAll(Map.of("goal","组合查询","scenario","DISCOVERY","resourceId",5,"tool","custom_demo2",
            "version",1,"requires",List.of("inventory","backlog")));
        var nodes=experts.plan(1,7,input);
        assertEquals(List.of("inventory","tickets","backlog","custom_demo2","review"),
            nodes.stream().map(n->n.get("tool")).toList());
        var review=run(nodes);
        assertFalse(review.containsKey("draft"));
        assertEquals(results.get("custom_demo2").get("summary"),review.get("summary"));
        verifyNoInteractions(model);
        input.put("requires",List.of("ledger"));
        input.put("adminOnly",false);
        var first=experts.plan(1,7,input).getFirst();
        when(flow.tenants(7)).thenReturn(List.of(Map.of("id",1,"role","MEMBER")));
        assertEquals(403,assertThrows(ResponseStatusException.class,
            ()->experts.execute(1,7,input,first,Map.of())).getStatusCode().value());
    }

    @Test void registryRejectsUntrustedInputs(){
        for(String tool:List.of("inventory","custom_","custom_A","custom_a.b"))
            assertThrows(ResponseStatusException.class,()->TeamRegistry.name(tool));
        for(var deps:List.of(List.of(),List.of("risk"),List.of("custom_other"),List.of("inventory","inventory"),
                List.of("review"),List.of("http://localhost"),List.of(1)))
            assertThrows(ResponseStatusException.class,()->TeamRegistry.capability(Map.of("tool","custom_ok","requires",deps)));
    }

    @Test void consumptionCountsPostedBatchesEvenAfterCancellation() {
        var partial=new HashMap<>(doc(4,"STOCK","APPROVED",10));
        partial.put("fulfilled",2L);
        var cancelled=new HashMap<>(doc(5,"STOCK","CANCELLED",9));
        cancelled.put("fulfilled",3L);
        when(flow.documents(7,1)).thenReturn(List.of(partial,cancelled,
            doc(6,"STOCK","COMPLETED",4),doc(7,"STOCK","PENDING",9),
            doc(8,"PURCHASE","COMPLETED",15)));
        run(experts.plan(1,7,input));
        assertEquals(9L,results.get("consumption").get("consumed"));
        assertEquals(List.of(4L,5L,6L),results.get("consumption").get("documentIds"));
        verify(flow,never()).create(anyLong(),anyLong(),anyMap());
    }

    @Test @SuppressWarnings("unchecked") void netAndStaleConfirmation() {
        var result=run(experts.plan(1,7,input));
        assertEquals(false,result.get("reviewRequired"));
        assertEquals(3L,results.get("consumption").get("consumed"));
        var draft=(Map<String,Object>)result.get("draft");
        assertEquals(4L,draft.get("quantity"));
        experts.validate(1,7,input,draft);
        when(flow.documents(7,1)).thenReturn(List.of(doc(4,"PURCHASE","PENDING",1)));
        assertThrows(ResponseStatusException.class,()->experts.validate(1,7,input,draft));
        assertFalse(run(experts.plan(1,7,input)).containsKey("draft"));
        verify(flow,never()).create(anyLong(),anyLong(),anyMap());
    }

    @Test @SuppressWarnings("unchecked") void replanOnce() {
        when(search.find(eq(1L),anyString(),eq(true))).thenReturn(List.of(Map.of("source","年假制度","text","请假审批")));
        var first=run(experts.plan(1,7,input));
        assertFalse(first.containsKey("draft"));
        var second=run((List<Map<String,Object>>)first.get("replan"));
        assertFalse(second.containsKey("replan"));
        assertEquals(true,second.get("reviewRequired"));
        assertTrue(second.get("summary").toString().contains("缺少适用采购制度"));
    }

    @Test void auditRequiresAdministratorAndChecksBothBalances() {
        input.put("scenario","INVENTORY_AUDIT");
        when(flow.ledger(7,1,5,Long.MAX_VALUE)).thenReturn(Map.of("balance",Map.of("expected",6,"expectedReserved",1)));
        var plan=experts.plan(1,7,input);
        assertEquals(List.of("inventory","ledger","consumption","inbound","audit","review"),
            plan.stream().map(n->n.get("tool")).toList());
        assertEquals(true,run(plan).get("reviewRequired"));
        assertFalse(TeamRuntime.safe(input,Map.of("type","PURCHASE","resourceId",5,"quantity",1)));
        when(flow.tenants(7)).thenReturn(List.of(Map.of("id",1,"role","MEMBER")));
        assertThrows(ResponseStatusException.class,()->experts.plan(1,7,input));
        assertThrows(ResponseStatusException.class,()->experts.execute(1,7,input,plan.getFirst(),Map.of()));
    }

    @Test void ticketsNeedNoResourceOrPurchaseFields() {
        input.clear();
        input.put("scenario","TICKET_REVIEW");
        input.put("goal","工单积压");
        var plan=experts.plan(1,7,input);
        assertEquals(false,run(plan).get("reviewRequired"));
        when(flow.documents(7,1)).thenReturn(List.of(
            Map.of("id",8,"type","TICKET","status","ASSIGNED","overdue",true),
            Map.of("id",9,"type","TICKET","status","COMPLETED","overdue",true)));
        var report=run(plan);
        assertEquals(true,report.get("reviewRequired"));
        assertEquals(List.of(8L),results.get("tickets").get("documentIds"));
        assertFalse(report.containsKey("draft"));
        verifyNoInteractions(model);
        input.put("scenario","UNKNOWN");
        assertThrows(ResponseStatusException.class,()->experts.plan(1,7,input));
    }

    @Test void rejectExcessAndPartialScope() {
        input.put("unitPriceCents",Long.MAX_VALUE);
        assertFalse(run(experts.plan(1,7,input)).containsKey("draft"));
        input.put("unitPriceCents",100);
        when(flow.tenants(7)).thenReturn(List.of(Map.of("id",1,"role","MEMBER")));
        when(search.find(eq(1L),anyString(),eq(false))).thenReturn(List.of(Map.of("source","采购制度","text","提交采购申请")));
        assertTrue(run(experts.plan(1,7,input)).get("summary").toString().contains("可见范围不足"));
        assertThrows(ResponseStatusException.class,()->experts.execute(1,7,input,Map.of("id","risk","tool","inventory"),Map.of()));
    }
}
