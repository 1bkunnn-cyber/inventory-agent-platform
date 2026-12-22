package org.mms.studio;

import java.util.*;
import java.util.regex.Pattern;

final class FactCheck {
    private static final Map<String,String> TERMS = new LinkedHashMap<>();
    static {
        TERMS.put("availability","库存|可用量|物资|采购|存量");
        TERMS.put("policy","制度|流程|规定|政策|规章|规则");
        TERMS.put("orders","订单|单据|工单|审批");
        TERMS.put("shortages","缺货|缺口|短缺|断货");
        TERMS.put("overdue","逾期|超期");
        TERMS.put("rooms","会议室");
    }
    private static final String SPLIT = "以及|并且|同时|还有|和|与|及|并|[，,、。；;\\n]";
    static Set<String> required(String goal) {
        var result = new LinkedHashSet<String>();
        TERMS.forEach((tool,pattern) -> {
            if (Pattern.compile(pattern).matcher(goal).find()) result.add(tool);
        });
        return result;
    }

    private static String subject(String s) {
        return s.strip().replaceAll("^(请|帮我|查看|查查|查询|检查|核对|核查|列出|统计|请问|了解|一下|关于|当前|所有|全部|的)+", "")
            .replaceAll("(情况|概况|明细|有多少|多少|数量|有哪些|是什么|如何|怎样|是多少|的|吗|呢|[？?！!])+$", "").strip();
    }

    static String policyQuery(String goal) {
        var terms = new ArrayList<String>();
        for (String part : goal.split(SPLIT)) {
            var scope = required(part);
            if (scope.contains("policy") || scope.isEmpty()) terms.add(subject(part));
        }
        return String.join("、", terms);
    }

    static boolean relevant(String goal, String cited) {
        if (!required(goal).contains("policy") || !cited.contains(" · ")) return false;
        if (cited.endsWith("…") || cited.substring(cited.lastIndexOf(" · ")+3).isBlank()) return false;
        boolean specific = false;
        for (String part : policyQuery(goal).split("、")) {
            String topic = subject(part.replaceAll(TERMS.get("policy"), ""));
            if (topic.isEmpty()) continue;
            specific = true;
            if (!cited.contains(topic)) return false;
        }
        return specific;
    }

    private record Item(String name, long free) {}
    private record Inventory(int total, Map<Long, Item> rows) {
        boolean complete() { return total == rows.size(); }
    }
    private static Inventory parse(String tool, String text) {
        boolean room = tool.equals("rooms");
        String prefix = room ? "会议室（需另核时段）共 " : tool.equals("availability") ? "库存共 " : "无可用库存共 ";
        var list = Pattern.compile(prefix+"(\\d+) 项(?: (.*))?").matcher(text);
        if (!list.matches()) throw new IllegalArgumentException();
        int total = Integer.parseInt(list.group(1));
        var rows = new HashMap<Long, Item>();
        if (list.group(2) != null && !list.group(2).isEmpty()) {
            for (String row : list.group(2).split("，", -1)) {
                var m = Pattern.compile("(.+) #(\\d+) 可用 (-?\\d+)").matcher(room ? row+" 可用 0" : row);
                if (!m.matches()) throw new IllegalArgumentException();
                var item = new Item(m.group(1), Long.parseLong(m.group(3)));
                if (tool.equals("shortages") && item.free > 0) throw new IllegalArgumentException();
                if (rows.put(Long.parseLong(m.group(2)), item) != null) throw new IllegalArgumentException();
            }
        }
        if (rows.size() != Math.min(total, 6)) throw new IllegalArgumentException();
        return new Inventory(total, rows);
    }

    private static boolean consistent(Inventory all, Inventory shortages) {
        if (shortages.total > all.total) return false;
        for (var entry : shortages.rows.entrySet()) {
            var item = all.rows.get(entry.getKey());
            if (item == null ? all.complete() : !item.equals(entry.getValue())) return false;
        }
        for (var entry : all.rows.entrySet()) {
            if (entry.getValue().free <= 0 && shortages.complete() && !shortages.rows.containsKey(entry.getKey())) return false;
        }
        return true;
    }

    private static int documents(String text) {
        var m = Pattern.compile("可见单据 (\\d+) 件 \\{(.*)\\}").matcher(text);
        if (!m.matches()) throw new IllegalArgumentException();
        int total = Integer.parseInt(m.group(1));
        long sum = 0;
        var seen = new HashSet<String>();
        if (!m.group(2).isEmpty()) {
            for (String pair : m.group(2).split(", ", -1)) {
                if (!pair.matches("[A-Za-z0-9_]+=[1-9][0-9]*")) throw new IllegalArgumentException();
                var fields = pair.split("=");
                if (!seen.add(fields[0])) throw new IllegalArgumentException();
                sum += Integer.parseInt(fields[1]);
            }
        }
        if (total != sum) throw new IllegalArgumentException();
        return total;
    }

    static String verify(String goal, Map<String,String> facts) {
        var needed = required(goal);
        if (needed.isEmpty() || !facts.keySet().containsAll(needed)) return "unknown";
        var lists = new HashMap<String,Inventory>();
        boolean review = false;
        boolean details = goal.matches("(?s).*(列出|明细|有哪些|清单).*");
        try {
            for (String tool : List.of("availability","shortages","rooms")) {
                if (!facts.containsKey(tool)) continue;
                var list = parse(tool, facts.get(tool));
                lists.put(tool, list);
                if (details && needed.contains(tool) && !list.complete()) return "partial";
                review |= !list.complete();
            }
            if (lists.containsKey("availability") && lists.containsKey("shortages")
                    && !consistent(lists.get("availability"), lists.get("shortages"))) return "conflict";
            int total = facts.containsKey("orders") ? documents(facts.get("orders")) : Integer.MAX_VALUE;
            if (details && needed.contains("orders") && !needed.contains("overdue") && total > 0) return "partial";
            if (facts.containsKey("overdue")) {
                var m = Pattern.compile("逾期单据 (\\d+) 件").matcher(facts.get("overdue"));
                if (!m.matches() || Integer.parseInt(m.group(1)) > total) return "conflict";
                if (details && Integer.parseInt(m.group(1)) > 0) return "partial";
            }
        } catch (IllegalArgumentException malformed) {
            return "conflict";
        }
        if (needed.contains("policy") && !relevant(goal, facts.get("policy"))) return "unknown";
        for (String part : goal.split(SPLIT)) {
            var scope = required(part);
            if (scope.contains("policy")) continue;
            String target = subject(subject(part).replaceAll(String.join("|", TERMS.values()), ""));
            if (target.isBlank()) continue;
            boolean found = false;
            for (String tool : scope) {
                if (!lists.containsKey(tool)) continue;
                long matches = lists.get(tool).rows.values().stream().filter(r -> target.equals(r.name)).count();
                if (matches == 0) return "unknown";
                if (matches > 1) return "ambiguous";
                found = true;
            }
            if (!found) return "unknown";
        }
        return review ? "review" : "ok";
    }
}
