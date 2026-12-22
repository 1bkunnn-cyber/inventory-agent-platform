package org.mms.studio;

import java.util.*;
import org.junit.jupiter.api.Test;
import org.mms.flow.FlowService;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class FactCheckTest {
    private static final String STOCK = "库存共 1 项 采集卡 #3 可用 0";

    @Test void verifyStockAndEntities() {
        var facts = Map.of("availability", STOCK, "shortages", "无可用"+STOCK);
        assertEquals("ok", FactCheck.verify("检查缺货和库存", facts));
        assertEquals("ok", FactCheck.verify("检查采集卡库存", facts));
        assertEquals("unknown", FactCheck.verify("检查不存在的显卡库存", facts));
        assertEquals("conflict", FactCheck.verify("库存和缺货",
            Map.of("availability", STOCK, "shortages", "无可用库存共 0 项 ")));
        assertEquals("conflict", FactCheck.verify("库存和缺货",
            Map.of("availability", STOCK, "shortages", "无可用"+STOCK.replace("#3","#4"))));
    }

    @Test void checkTotals() {
        assertEquals("ok", FactCheck.verify("核对库存和订单情况",
            Map.of("availability", STOCK, "orders", "可见单据 0 件 {}")));
        assertEquals("ok", FactCheck.verify("列出逾期工单",
            Map.of("orders","可见单据 0 件 {}", "overdue","逾期单据 0 件")));
        assertEquals("conflict", FactCheck.verify("逾期工单",
            Map.of("orders","可见单据 1 件 {OPEN=1}", "overdue","逾期单据 2 件")));
        assertEquals("conflict", FactCheck.verify("订单", Map.of("orders","可见单据 1 件 {}")));
    }

    @Test void isolatePolicyTopic() {
        var flow = mock(FlowService.class);
        var search = mock(TenantSearch.class);
        var tools = new SpecialistTools(flow,search);
        when(flow.tenants(7)).thenReturn(List.of(Map.of("id",1,"role","MEMBER")));
        String goal = "检查采集卡库存和年假制度";
        Map<String,Object> irrelevant = Map.of("source","采集卡领用制度","text","需提交申请");
        when(search.find(1,"年假制度",false)).thenReturn(List.of(irrelevant));
        assertEquals("", tools.observe("policy",7,1,goal));
        when(search.find(1,"年假制度",false)).thenReturn(List.of(irrelevant,Map.of("source","年假制度","text","年假需要审批")));
        String policy = tools.observe("policy",7,1,goal);
        assertEquals("年假制度 · 年假需要审批",policy);
        assertEquals("ok", FactCheck.verify(goal,Map.of("availability",STOCK,"policy",policy)));
    }
}
