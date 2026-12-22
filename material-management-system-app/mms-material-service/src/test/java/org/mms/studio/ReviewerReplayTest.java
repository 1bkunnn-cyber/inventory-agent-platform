package org.mms.studio;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.mms.ai.ModelGateway;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ReviewerReplayTest {
    // Only the fixture lacks tool metadata. Production uses the actual tool identity.
    private Map<String,String> observations(String answer) {
        var facts = new LinkedHashMap<String,String>();
        for (String line : answer.split("\n")) {
            String value = line.replaceFirst("^\\[E\\d+] ", "");
            String tool = value.startsWith("库存共") ? "availability"
                    : value.startsWith("无可用库存共") ? "shortages"
                    : value.startsWith("会议室（") ? "rooms"
                    : value.startsWith("逾期单据 ") ? "overdue"
                    : value.startsWith("可见单据 ") ? "orders"
                    : value.contains(" · ") ? "policy" : "availability";
            assertNull(facts.put(tool, value));
        }
        return facts;
    }

    private PlanningLoop.Result replay(String goal, Map<String,String> facts, boolean positive) throws Exception {
        var gateway = mock(ModelGateway.class);
        when(gateway.choose(eq(7L),anyString(),anyList())).thenAnswer(inv -> {
            List<String> options = inv.getArgument(2);
            String action = options.contains("escalate")
                    ? positive && options.contains("approve") ? "approve" : "escalate"
                    : facts.keySet().stream().filter(options::contains).findFirst().orElse(options.getFirst());
            return new ModelGateway.Selection(action,"openai","replay",0);
        });
        return new PlanningLoop(gateway,7).run(goal,6,t -> facts.getOrDefault(t,""));
    }

    @Test void replayProduction() throws Exception {
        Path root = Path.of("").toAbsolutePath();
        while (root != null && !Files.exists(root.resolve("ai/eval/reviewer_cases.json"))) root = root.getParent();
        assertNotNull(root);
        var cases = new ObjectMapper().readTree(root.resolve("ai/eval/reviewer_cases.json").toFile());
        // logs/llm/reviewer-1b.json summary.production.results, in fixture order.
        String[] raw = "充分 充分 充分 充分 充分 充分 充分 不足 充分 充分 充分 充分 充分 充分 充分".split(" ");
        assertEquals(raw.length,cases.size());
        int correct = 0;
        for (int i=0;i<cases.size();i++) {
            var row = cases.get(i);
            boolean positive = raw[i].equals("充分");
            boolean expected = row.get(2).asBoolean();
            if (positive == expected) correct++;
            var result = replay(row.get(0).asText(), observations(row.get(1).asText()), positive);
            assertEquals(expected,result.status().equals("approved"),row.toString());
        }
        assertEquals(8,correct);
    }

    @Test void rejectIncompleteAndAmbiguousEvidenceEvenWithPositiveReviewer() throws Exception {
        assertEquals("needs_review",replay("列出逾期工单",Map.of("orders","可见单据 2 件 {OPEN=2}",
                "overdue","逾期单据 1 件"),true).status());
        assertEquals("needs_review",replay("检查电池库存",Map.of("availability",
                "库存共 2 项 电池 #7 可用 2，电池 #8 可用 3"),true).status());
        assertEquals("needs_review",replay("差旅制度",Map.of("policy","差旅制度 · "),true).status());
        assertEquals("needs_review",replay("列出库存",Map.of("availability",
                "库存共 7 项 A #1 可用 1，B #2 可用 2，C #3 可用 3，D #4 可用 4，E #5 可用 5，F #6 可用 6"),true).status());
        assertEquals("approved",replay("查询电池库存",Map.of("availability","库存共 1 项 电池 #7 可用 2"),true).status());
    }
}
