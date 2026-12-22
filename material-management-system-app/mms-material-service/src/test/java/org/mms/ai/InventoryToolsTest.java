package org.mms.ai;

import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mms.ai.AgentTools.*;

class InventoryToolsTest {
    final JdbcTemplate db = new JdbcTemplate(new DriverManagerDataSource("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1"));
    final InventoryTools tools = new InventoryTools(db);
    final Actor manager = new Actor(1,true), staff = new Actor(2,false);

    @BeforeEach
    void setup() {
        db.execute("create table materials(id bigint,name varchar,quantity int,material_number varchar)");
        db.execute("insert into materials values(2,'工业路由器',24,'M-0002'),(5,'温湿度传感器',320,'M-0005')");
        db.execute("create table stock_reconciliation(id bigint,expected bigint)");
        db.execute("insert into stock_reconciliation values(2,24),(5,320)");
        db.execute("create table stock_movement(id bigint,material_id bigint,source_type varchar,source_id bigint,delta int,created_at timestamp)");
        db.execute("create table stock_delivery(movement_id bigint,attempts int,consumed_at timestamp)");
        db.execute("create table stock_alert(movement_id bigint,material_id bigint,quantity int)");
        db.execute("create table stock_ins(id bigint,material_id bigint,quantity int,status varchar)");
        db.execute("create table stock_outs(id bigint,material_id bigint,quantity int,status varchar,application_id bigint)");
    }

    Result ask(String text, Actor actor) {
        return tools.execute(tools.plan(text,Map.of()).get(0),actor);
    }

    @Test
    void draftIsOnlyData() {
        var result = ask("帮我申请 2 个温湿度传感器，用于实验室升级",staff);
        assertEquals(Map.of("materialId",5L,"quantity",2,"applyReason","实验室升级","urgency","普通"),result.draft());
        assertNull(ask("申请 321 个温湿度传感器",staff).draft());
        assertNull(ask("申请 -2 个温湿度传感器",staff).draft());
        assertTrue(ask("物资 #5 库存多少",staff).answer().contains("320"));
        assertTrue(tools.plan("如何申请物资",Map.of()).isEmpty());
        assertTrue(ask("调查不存在的物资异常",manager).evidence().isEmpty());
        assertThrows(ResponseStatusException.class,()->tools.execute(new Call("draft",Map.of("materialId",2,"applicantId",1)),staff));
    }

    @Test
    void managerOnly() {
        for (String s : List.of("调查工业路由器库存异常","工业路由器补货建议"))
            assertEquals(403,assertThrows(ResponseStatusException.class,()->ask(s,staff)).getStatusCode().value());
    }

    @Test
    void tracesAndDiscrepancy() {
        assertTrue(ask("调查工业路由器库存异常",manager).answer().contains("尚无"));
        db.execute("update stock_reconciliation set expected=26 where id=2");
        db.execute("insert into stock_movement values(7,2,'OUTBOUND',9,-4,now())");
        db.execute("insert into stock_outs values(9,2,4,'通过',10)");
        db.execute("insert into stock_ins values(11,2,3,'通过'),(12,2,5,'待审核')");
        db.execute("insert into stock_alert values(7,2,24)");
        db.execute("insert into stock_delivery values(7,2,now())");
        var result = ask("调查工业路由器库存异常",manager);
        assertEquals(-2L,result.evidence().get(1).get("difference"));
        assertEquals(10L,result.evidence().get(2).get("applicationId"));
        assertEquals("已消费",result.evidence().get(2).get("receipt"));
        assertEquals(11L,result.evidence().get(3).get("id"));
        assertEquals(4,result.evidence().size());
        assertTrue(ask("工业路由器补货建议",manager).answer().contains("暂缓"));
    }

    @Test void runtimeFollowsMismatch() throws Exception {
        db.execute("create table users(id bigint,role varchar)");
        db.execute("insert into users values(1,'MANAGER')");
        db.execute(java.nio.file.Files.readString(java.nio.file.Path.of("../../demo/V6__agent.sql")));
        db.execute("update stock_reconciliation set expected=26 where id=2");
        var json=new com.fasterxml.jackson.databind.ObjectMapper();
        var store=new AgentStore(db,json);
        List<AgentTools> registry=List.of(tools);
        var runtime=new AgentRuntime(new AgentPlanner(registry,json,"","","",false),store,null,
                new io.micrometer.core.instrument.simple.SimpleMeterRegistry(),registry);
        var run=runtime.start(manager,"物资 #2 补货建议",null);
        for(int i=0;i<200 && "RUNNING".equals(run.status);i++){
            Thread.sleep(20);
            run=store.get(manager,run.id,false).run;
        }
        assertEquals("COMPLETED",run.status);
        assertEquals(List.of("replenish","investigate"),run.steps.stream().map(AgentStore.Step::name).toList());
        assertEquals(2,run.steps.getLast().args().get("materialId"));
    }

    @Test void exactMovementAndObservation() {
        db.execute("insert into stock_movement values(7,2,'OUTBOUND',9,-4,now()),(8,2,'OUTBOUND',10,-2,now())");
        var result=ask("查流水 #7",manager);
        assertEquals(2L,result.context().get("materialId"));
        assertTrue(result.answer().contains("流水 #7"));
        assertFalse(result.answer().contains("流水 #8"));
        assertTrue(ask("物资 #5 流水 #7",manager).evidence().isEmpty());
        assertTrue(ask("流水 #999",manager).evidence().isEmpty());
        assertThrows(ResponseStatusException.class,()->ask("流水 #7",staff));
        var call=tools.plan("物资 #2 补货建议",Map.of()).getFirst();
        assertEquals("investigate",tools.observe(call,tools.execute(call,manager),manager).getFirst().name());
        var high=tools.plan("物资 #5 补货建议",Map.of()).getFirst();
        assertTrue(tools.observe(high,tools.execute(high,manager),manager).isEmpty());
        db.execute("update stock_reconciliation set expected=310 where id=5");
        assertEquals("investigate",tools.observe(high,tools.execute(high,manager),manager).getFirst().name());
        db.execute("update stock_reconciliation set expected=26 where id=2");
        assertEquals("investigate",tools.observe(call,tools.execute(call,manager),manager).getFirst().name());
    }

    @Test
    void replenishmentWindow() {
        db.execute("insert into stock_movement values(7,2,'OUTBOUND',9,-4,now()),(8,2,'OUTBOUND',10,-10,timestampadd(day,-31,now()))");
        var row = ask("工业路由器补货建议",manager).evidence().get(1);
        assertEquals(4L,row.get("outboundUnits"));
        assertEquals(27,row.get("thresholdGap"));
    }

    @Test
    void followupDoesNotOverrideSpecificOrAmbiguousItem() {
        var ctx = Map.<String,Object>of("materialId",2L);
        assertEquals(2L,tools.plan("那需要补货吗？",ctx).get(0).args().get("materialId"));
        for (String text : List.of("申请 2 个工业路由器和温湿度传感器","申请 1 个物资 #2 和 #5","继续申请 1 个未知设备","申请 2 个温湿度传感器 #2")) {
            assertNull(tools.execute(tools.plan(text,ctx).get(0),staff).draft(),text);
        }
    }
}
