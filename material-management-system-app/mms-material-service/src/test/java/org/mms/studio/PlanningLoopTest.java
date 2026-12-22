package org.mms.studio;

import org.junit.jupiter.api.Test;
import org.mms.ai.ModelGateway;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;
import java.util.*;
import java.util.concurrent.*;
import org.mms.flow.FlowService;
import org.mms.security.CurrentUser;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import com.fasterxml.jackson.databind.ObjectMapper;

class PlanningLoopTest {
    @Test void feedbackAblationUnderScarceBudget() throws Exception {
        String goal="库存和订单";
        var seed=planner(false).run(goal,3,t->t.equals("orders")?"可见单据 0 件 {}":"");
        var cold=planner(false).run(goal,1,t->t.equals("orders")?"本次新记录":"");
        var warm=planner(false).run(goal,1,List.of(seed),t->t.equals("orders")?"本次新记录":"");
        assertTrue(cold.evidence().isEmpty());
        assertEquals("availability",cold.trace().getFirst().action());
        assertEquals("orders",warm.evidence().getFirst().tool());
        assertEquals("本次新记录",warm.evidence().getFirst().content());
        assertEquals("needs_review",warm.status());
        assertEquals("orders",warm.trace().getFirst().observation());
        assertTrue(warm.trace().stream().anyMatch(e->e.source().equals("history")
            && e.observation().contains("availability 0/1") && e.observation().contains("orders 1/1")));
        var unrelated=planner(false).run("库存和制度",1,List.of(seed),t->"");
        assertFalse(unrelated.trace().stream().anyMatch(e->e.source().equals("history")));
    }

    private static final String STOCK="库存共 1 项 采集卡 #1 可用 0";

    private PlanningLoop planner(boolean reject) throws Exception {
        var model=mock(ModelGateway.class);
        when(model.choose(eq(7L),anyString(),anyList())).thenAnswer(inv->{
            List<String> options=inv.getArgument(2);
            String action=reject && options.contains("escalate")?"escalate":options.getFirst();
            return new ModelGateway.Selection(action,"openai","test",5);
        });
        return new PlanningLoop(model,7);
    }

    @Test void rejectionRequiresStableSecondRead() throws Exception {
        var stable=planner(true).run("库存",3,t->STOCK);
        assertEquals("approved",stable.status());
        assertEquals(2,stable.steps());
        assertEquals(3,stable.modelCalls());
        assertEquals("reviewer",stable.trace().getLast().agent());
        assertEquals("needs_review",planner(true).run("库存",1,t->STOCK).status());
        var changing=new ArrayDeque<>(List.of(STOCK,STOCK.replace("可用 0","可用 1")));
        assertEquals("needs_review",planner(true).run("库存",3,t->changing.remove()).status());
    }

    @Test void coverageAndMissingFacts() throws Exception {
        assertEquals("approved",planner(false).run("核对库存和订单情况",2,
            t->t.equals("orders")?"可见单据 0 件 {}":STOCK).status());
        assertEquals("needs_review",planner(false).run("检查不存在的显卡库存",1,t->STOCK).status());
        var missing=planner(false).run("检查采集卡库存和年假制度",6,t->t.equals("policy")?"":STOCK);
        assertEquals("needs_review",missing.status());
        assertEquals(3,missing.steps());
        assertTrue(missing.trace().stream().anyMatch(t->t.action().equals("replan")));
    }
    @Test void feedbackAndReview() throws Exception {
        var model=mock(ModelGateway.class);
        var answers=new ArrayDeque<>(List.of("availability","shortages","finish"));
        when(model.choose(eq(7L),anyString(),anyList())).thenAnswer(inv->{
            String next=answers.remove();
            if(next.equals("shortages")){
                assertTrue(inv.<String>getArgument(1).contains("zero"));
                assertFalse(inv.<List<String>>getArgument(2).contains("availability"));
            }
            assertTrue(inv.<List<String>>getArgument(2).contains(next));
            return new ModelGateway.Selection(next,"openai","test",5);
        });
        var result=new PlanningLoop(model,7).run("库存",5,t->"zero");
        assertEquals(2,result.steps());
        assertEquals(3,result.modelCalls());
        assertEquals("guard",result.trace().getLast().source());
        assertEquals(15,result.tokens());
        assertEquals("needs_review",result.status());
    }
    @Test void incompleteAtBudget() throws Exception {
        var model=mock(ModelGateway.class);
        when(model.choose(eq(7L),anyString(),anyList())).thenAnswer(inv->
            new ModelGateway.Selection(inv.<List<String>>getArgument(2).getFirst(),"offline","rules",0));
        var result=new PlanningLoop(model,7).run("库存和订单",1,t->"zero");
        assertEquals("step_budget",result.stopReason());
        assertEquals("needs_review",result.status());
        assertEquals(0,result.modelCalls());
    }
    @Test void concurrentReplay() throws Exception {
        var db=new JdbcTemplate(new DriverManagerDataSource("jdbc:h2:mem:"+UUID.randomUUID()+";MODE=MySQL;DB_CLOSE_DELAY=-1"));
        db.execute("create table fm_definition(tenant_id bigint,category varchar,uid varchar,revision int)");
        db.execute("create table fm_plan(tenant_id bigint,actor bigint,request_key varchar,scope_hash varchar,fingerprint varchar,payload varchar,created_ms bigint,owner_id varchar,lease_ms bigint,primary key(tenant_id,actor,request_key))");
        var user=mock(CurrentUser.class);
        var flow=mock(FlowService.class);
        var model=mock(ModelGateway.class);
        when(user.id()).thenReturn(7L);
        when(flow.tenants(7)).thenReturn(List.of(Map.of("id",1,"role","ADMIN","org","HQ")));
        when(model.choose(eq(7L),eq(1L),anyString(),anyString(),anyList())).thenAnswer(inv->{
            Thread.sleep(100);
            return new ModelGateway.Selection(inv.<List<String>>getArgument(4).getFirst(),"openai","model-b",1,3);
        });
        var api=new PlanningController(user,flow,new SpecialistTools(flow,null),db,new ObjectMapper(),model);
        var req=new PlanningController.Request("库存",1,"abc");
        try(var pool=Executors.newFixedThreadPool(2)){
            var first=pool.submit(()->api.plan(1,req));
            var other=pool.submit(()->api.plan(1,req));
            assertEquals(first.get(),other.get());
            assertEquals(first.get(),api.history(1).getFirst());
            assertEquals("model-b",api.history(1).getFirst().trace().getFirst().model());
            assertEquals(3,api.history(1).getFirst().trace().getFirst().promptRevision());
        }
        verify(flow,times(1)).resources(7,1);
        db.update("insert into fm_definition values(1,'kb','doc',1)");
        assertTrue(api.history(1).isEmpty());
        assertThrows(org.springframework.web.server.ResponseStatusException.class,()->api.plan(1,req));
    }
    @Test void fallbackAndDeadlineRequireReview() throws Exception {
        var model=mock(ModelGateway.class);
        when(model.choose(eq(7L),anyString(),anyList())).thenReturn(
            new ModelGateway.Selection("orders","openai","test",5),
            new ModelGateway.Selection("approve","fallback","test",0));
        assertEquals("needs_review",new PlanningLoop(model,7).run("未知目标",1,t->"1").status());
        var expired=new PlanningLoop(model,7,0).run("库存",1,t->"1");
        assertEquals("needs_review",expired.status());
        assertEquals("time_budget",expired.stopReason());
        assertEquals(0,expired.steps());
    }

    @Test void policyRequiresLiveMembership(){
        var flow=mock(FlowService.class);
        var search=mock(TenantSearch.class);
        var tools=new SpecialistTools(flow,search);
        when(flow.tenants(7)).thenReturn(List.of(Map.of("id",1,"role","MEMBER")));
        tools.observe("policy",7,1,"制度");
        verify(search).find(1,"制度",false);
        assertThrows(org.springframework.web.server.ResponseStatusException.class,()->tools.observe("policy",7,2,"制度"));
        verifyNoMoreInteractions(search);
    }
}
