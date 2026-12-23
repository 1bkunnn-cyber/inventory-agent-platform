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
    @Test void boundedFirstReadOnlyWithSpareBudgetAndSafeIntent() throws Exception {
        var model=mock(ModelGateway.class);
        when(model.choose(eq(7L),anyString(),anyList())).thenAnswer(inv->
            new ModelGateway.Selection(inv.<List<String>>getArgument(2).getFirst(),"offline","rules",0));
        for(String goal:List.of("库存和订单","删除库存和订单","库存和审批订单")){
            var prior=new ArrayList<PlanningLoop.Result>();
            for(int i=0;i<10;i++){
                String outcome=i<6?"hit":"";
                prior.add(new PlanningLoop(model,7).run(goal,1,t->outcome));
            }
            for(int limit:List.of(1,2,3)){
                var plan=new PlanningLoop(model,7,0,50000,true).run(goal,limit,prior,t->"fresh");
                boolean explore=limit==3 && goal.equals("库存和订单");
                assertEquals(explore?"orders":"availability",plan.trace().getFirst().action());
                assertEquals(explore?1:0,plan.trace().stream().filter(t->t.source().equals("history")
                    && t.observation().contains("orders +0.250")).count());
            }
            assertEquals("availability",new PlanningLoop(model,7,0,5000,true)
                .run(goal,3,prior,t->"fresh").trace().getFirst().action());
            assertEquals("availability",new PlanningLoop(model,7,0,50000,false)
                .run(goal,3,prior,t->"fresh").trace().getFirst().action());
        }
    }

    @Test void sameToolSetPrefersMatchingSubject() throws Exception {
        String goal="办公终端库存和订单";
        var orders=planner(false).run(goal,2,t->t.equals("orders")?"订单":"");
        String other="会议平板库存和订单";
        var stock=planner(false).run(other,2,t->t.equals("availability")?"库存":"");
        var prior=List.of(stock,orders);
        var first=planner(false).run(goal,1,prior,t->"新数据");
        var second=planner(false).run(other,1,prior,t->"新数据");
        assertEquals("orders",first.trace().getFirst().action());
        assertEquals("availability",second.trace().getFirst().action());
        assertFalse(first.trace().stream().anyMatch(t->t.observation().contains("会议平板")));
    }

    @Test void recencyBreaksTieAndExpiredFeedbackRestoresColdStart() throws Exception {
        String goal="库存和订单";
        var orders=planner(false).run(goal,2,t->t.equals("orders")?"订单":"");
        var stock=planner(false).run(goal,2,t->t.equals("availability")?"库存":"");
        long week=TimeUnit.DAYS.toMillis(7), now=10*week;
        var prior=List.of(new PlanningLoop.History(stock,now-week),new PlanningLoop.History(orders,now));
        var warm=planner(false).runWithHistory(goal,1,prior,now,t->"本次");
        assertEquals("orders",warm.trace().getFirst().action());
        assertTrue(warm.trace().stream().anyMatch(t->t.source().equals("history")
            && t.observation().contains("orders 1/2（加权 1.000/1.500，得分 0.571，置信度 42.9%")));
        var cold=planner(false).runWithHistory(goal,1,prior,now+5*week,t->"本次");
        assertEquals("availability",cold.trace().getFirst().action());
        assertFalse(cold.trace().stream().anyMatch(t->t.source().equals("history")));
    }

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
        return new PlanningLoop(model,7,0,50000,false,false);
    }

    @Test void lightweightPreservesVerificationAndSavesSelections() throws Exception {
        var model=mock(ModelGateway.class);
        when(model.choose(eq(7L),anyString(),anyList())).thenAnswer(inv->
            new ModelGateway.Selection(inv.<List<String>>getArgument(2).getFirst(),"openai","test",5));
        for(String goal:List.of("库存","库存和订单")){
            java.util.function.Function<String,String> read=t->t.equals("orders")?"可见单据 0 件 {}":STOCK;
            var baseline=new PlanningLoop(model,7,0,50000,false,false).run(goal,4,read);
            var light=new PlanningLoop(model,7,0,50000,false,true).run(goal,4,read);
            assertEquals(baseline.evidence(),light.evidence());
            assertEquals("approved",light.status());
            assertEquals(baseline.modelCalls()-2,light.modelCalls());
            assertEquals(baseline.tokens()-10,light.tokens());
            assertEquals("openai",light.trace().getLast().source());
            assertEquals("reviewer",light.trace().getLast().agent());
        }
        var missing=new PlanningLoop(model,7,0,50000,false,true).run("年假制度",3,t->"");
        assertEquals("needs_review",missing.status());
        assertEquals(0,missing.modelCalls());
        assertEquals(2,missing.steps());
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
        var result=new PlanningLoop(model,7,0,50000,false,false).run("库存",5,t->"zero");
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
            var selection=api.history(1).getFirst().trace().stream().filter(t->t.source().equals("openai")).findFirst().orElseThrow();
            assertEquals("model-b",selection.model());
            assertEquals(3,selection.promptRevision());
        }
        verify(flow,times(1)).resources(7,1);
        when(flow.tenants(7)).thenReturn(List.of(Map.of("id",1,"role","ADMIN","org","HQ","grantRevision",1L)));
        assertTrue(api.history(1).isEmpty());
        assertThrows(org.springframework.web.server.ResponseStatusException.class,()->api.plan(1,req));
        when(flow.tenants(7)).thenReturn(List.of(Map.of("id",1,"role","ADMIN","org","HQ")));
        assertEquals(1,api.history(1).size());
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
