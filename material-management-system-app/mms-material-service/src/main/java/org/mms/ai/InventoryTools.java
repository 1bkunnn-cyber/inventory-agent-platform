package org.mms.ai;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;
import java.util.regex.Pattern;

import static org.springframework.http.HttpStatus.*;

@Component
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class InventoryTools implements AgentTools {
    private final JdbcTemplate db;
    private static final int LOW = 50;
    private static final Pattern ID = Pattern.compile("(?i)(?:物资\\s*(?:ID|编号)?|ID|#)\\s*[:：#]?\\s*(\\d+)(?!\\d|\\s*[个台件只])");
    private static final Pattern MOVEMENT=Pattern.compile("(?i)流水(?:号|编号|ID)?\\s*[:：#]?\\s*(\\d+)");
    private static final Pattern QTY = Pattern.compile("(?<![.\\d+\\-])(\\d+)\\s*(?:个|台|件|只|份|套|卷|箱|包|条|张|支|块|把|盒|根|米|本|瓶|枚)");
    private record Item(long id, String name, int quantity) {}

    @Override
    public List<Spec> specs() {
        var number = Map.of("type", "integer", "minimum", 1);
        Map<String,Object> one = Map.of("type","object", "properties", Map.of("materialId", number),
                "required",List.of("materialId"), "additionalProperties",false);
        return List.of(new Spec("lookup","查询指定物资的当前库存",one,false),
                new Spec("movement","核验指定流水与物资",Map.of("type","object","properties",
                        Map.of("materialId",number,"movementId",number),"required",List.of("movementId"),"additionalProperties",false),true),
                new Spec("investigate","调查账差、单据、流水与告警回执",one,true),
                new Spec("replenish","统计近30天出库及库存预警缺口",one,true),
                new Spec("draft","生成本人领用草稿，等待人工确认",Map.of("type","object",
                        "properties",Map.of("materialId",number,"quantity",number,
                                "applyReason",Map.of("type","string","maxLength",500),
                                "urgency",Map.of("type","string","enum",List.of("普通","紧急"))),
                        "required",List.of("materialId","quantity"),"additionalProperties",false),false));
    }

    @Override
    public List<Call> plan(String message, Map<String,Object> context) {
        String text = message.strip();
        if (text.matches("(?s)^(流程|规定|制度|规则|如何|怎么).*") || text.matches("(?s).*(流程|规定|制度|规则).*")) return List.of();
        String tool;
        if (text.matches("(?s).*(调查|异常|账差|差异|对账|告警|回执|流水|单据|追溯).*")) tool = "investigate";
        else if (text.matches("(?s).*(补货|补库|采购建议).*")) tool = "replenish";
        else if (text.matches("(?s).*(申请|领用|领取).*")) tool = "draft";
        else if (text.matches("(?s).*(库存|有多少|剩余|剩多少|余量|数量).*")) tool = "lookup";
        else return List.of();
        var args = new LinkedHashMap<String,Object>();
        String subject = text.split("用于|用途[:：]|原因[:：]",2)[0];
        var movement=MOVEMENT.matcher(subject);
        boolean exact=movement.find();
        if(exact) {
            tool="movement";
            args.put("movementId",parse(movement.group(1)));
            if(movement.find()) return List.of(new Call(tool,Map.of()));
            subject=movement.replaceAll("流水");
        }
        var ids = db.query("""
                SELECT id FROM materials WHERE (name <> '' AND LOCATE(name, ?) > 0)
                OR (material_number <> '' AND LOCATE(material_number, ?) > 0) LIMIT 2
                """,(rs,n)->rs.getLong(1),subject,subject);
        var explicit = ID.matcher(subject);
        if (explicit.find()) {
            long requested = parse(explicit.group(1));
            if (!explicit.find() && (ids.isEmpty() || ids.equals(List.of(requested)))) args.put("materialId",requested);
        } else if (ids.size() == 1) args.put("materialId",ids.get(0));
        else if (ids.isEmpty() && context != null && context.containsKey("materialId")
                && subject.matches("(它|这个|该物资|那|再|继续|请|帮我|查一下|查看|给我|需要|的|还|呢|要|一下|有|多少|吗|[，。？?\\s]|补货|建议|库存|回执|流水|告警|调查|异常|对账|申请|领用|[0-9个台件只])+"))
            args.put("materialId",context.get("materialId"));
        if(exact && !args.containsKey("materialId") && (!ids.isEmpty() || ID.matcher(subject).find()))
            return List.of(new Call(tool,Map.of()));
        if (tool.equals("draft")) {
            var qty = QTY.matcher(subject);
            if (qty.find()) {
                long value = parse(qty.group(1));
                if (!qty.find()) args.put("quantity",value);
            }
            var reason = text.split("用于|用途[:：]|原因[:：]",2);
            if (reason.length == 2) args.put("applyReason",reason[1].strip());
            args.put("urgency",subject.contains("紧急") ? "紧急" : "普通");
        }
        return List.of(new Call(tool,args));
    }

    private static long parse(String text) {
        try { return Long.parseLong(text); }
        catch (NumberFormatException ex) { return -1; }
    }

    private static long number(Object value) {
        return value instanceof Number && value.toString().matches("[0-9]+") ? parse(value.toString()) : -1;
    }

    private static Result missing(String hint) {
        return new Result(hint,List.of(),Map.of(),null);
    }

    @Override
    public Result execute(Call call, Actor actor) {
        if (actor == null || actor.id() <= 0) throw new ResponseStatusException(UNAUTHORIZED);
        var spec = specs().stream().filter(s -> s.name().equals(call.name())).findFirst()
                .orElseThrow(() -> new ResponseStatusException(BAD_REQUEST,"未知工具"));
        if (spec.managerOnly() && !actor.manager()) throw new ResponseStatusException(FORBIDDEN,"仅主管可调查或分析补货");
        var args = call.args();
        if ("movement".equals(call.name())) {
            if(!Set.of("movementId","materialId").containsAll(args.keySet())) throw new ResponseStatusException(BAD_REQUEST);
            long movement=number(args.get("movementId"));
            if(movement<=0) return missing("请指定唯一流水编号和物资。");
            var matches=db.query("SELECT material_id FROM stock_movement WHERE id=?",(rs,n)->rs.getLong(1),movement);
            if(matches.isEmpty()) return missing("未找到流水 #"+movement+"。");
            long material=matches.getFirst();
            if(args.containsKey("materialId") && number(args.get("materialId"))!=material)
                return missing("指定流水与物资不匹配，请核实编号。");
            var proof=new ArrayList<Map<String,Object>>();
            var item=db.queryForObject("SELECT id,name,quantity FROM materials WHERE id=?",
                    (rs,n)->new Item(rs.getLong(1),rs.getString(2),rs.getInt(3)),material);
            return new Result("物资 #"+material+"。"+investigate(item,proof,movement),proof,Map.of("materialId",material),null);
        }
        Set<String> allowed = "draft".equals(call.name()) ? Set.of("materialId","quantity","applyReason","urgency") : Set.of("materialId");
        if (args == null || !allowed.containsAll(args.keySet())) throw new ResponseStatusException(BAD_REQUEST,"无效工具参数");
        long id = number(args.get("materialId"));
        if (id <= 0) return missing("请指定一项物资的准确名称或正整数 ID。");
        var rows = db.query("SELECT id,name,quantity FROM materials WHERE id=?",
                (rs,n)->new Item(rs.getLong(1),rs.getString(2),rs.getInt(3)),id);
        if (rows.isEmpty()) return missing("未找到物资 #" + id + "，请核实编号。");
        Item item = rows.get(0);
        List<Map<String,Object>> evidence = new ArrayList<>();
        evidence.add(Map.of("type","material","id",id,"name",item.name,"quantity",item.quantity,"threshold",LOW));
        String prefix = item.name + "（物资 #" + id + "）当前库存 " + item.quantity + "，"
                + (item.quantity <= LOW ? "处于低库存区间" : "高于预警线") + "（阈值 " + LOW + "）。";
        String detail = "";
        Map<String,Object> draft = null;
        switch (call.name()) {
            case "investigate" -> detail = investigate(item,evidence,null);
            case "replenish" -> detail = replenish(item,evidence);
            case "draft" -> {
                long qty = number(args.get("quantity"));
                Object reason = args.getOrDefault("applyReason","");
                Object urgency = args.getOrDefault("urgency","普通");
                if (!(reason instanceof String s) || s.length() > 500 || !("普通".equals(urgency) || "紧急".equals(urgency)))
                    throw new ResponseStatusException(BAD_REQUEST,"无效用途或紧急程度");
                if (qty <= 0 || qty > Integer.MAX_VALUE) detail = "请明确一个正整数领用数量。";
                else if (qty > item.quantity) detail = "库存不足，无法生成领用 " + qty + " 的草稿。";
                else {
                    draft = Map.of("materialId",id,"quantity",(int)qty,"applyReason",s.strip(),"urgency",urgency);
                    detail = "本人领用草稿数量 " + qty + "，" + urgency + "，用途" + (s.isBlank() ? "未填写" : "为" + s.strip())
                            + "。请核对后确认，当前尚未提交或扣减库存。";
                }
            }
        }
        return new Result(prefix + detail,evidence,Map.of("materialId",id),draft);
    }

    @Override
    public List<Call> observe(Call call,Result result,Actor actor) {
        if("replenish".equals(call.name()) && actor.manager() && result.evidence().size()==2) {
            var material=result.evidence().getFirst();
            var stats=result.evidence().getLast();
            if(number(stats.get("thresholdGap"))>0 ||
                    number(material.get("quantity"))!=number(stats.get("expected")))
                return List.of(new Call("investigate",result.context()));
        }
        return List.of();
    }

    private String investigate(Item item, List<Map<String,Object>> evidence,Long movement) {
        long id = item.id;
        Long expected = db.queryForObject("SELECT expected FROM stock_reconciliation WHERE id=?", Long.class,id);
        if (expected == null) return "没有对账依据，请核实期初和流水。";
        long diff = item.quantity - expected;
        evidence.add(Map.of("type","reconciliation","id",id,"actual",item.quantity,"expected",expected,"difference",diff));
        StringBuilder text = new StringBuilder("期初加流水应为 " + expected + "，实存减应存为 " + diff + "。");
        if (diff != 0) text.append("存在账差，请盘点并核查期初；仅凭差额无法归因。");
        var rows = db.query("""
                SELECT m.id,m.source_type,m.source_id,m.delta,d.attempts,d.consumed_at,
                       a.quantity,o.application_id, i.quantity,o.quantity
                FROM stock_movement m
                LEFT JOIN stock_delivery d ON d.movement_id=m.id
                LEFT JOIN stock_alert a ON a.movement_id=m.id AND a.material_id=m.material_id
                LEFT JOIN stock_ins i ON m.source_type='INBOUND' AND i.id=m.source_id AND i.material_id=m.material_id
                LEFT JOIN stock_outs o ON m.source_type='OUTBOUND' AND o.id=m.source_id AND o.material_id=m.material_id
                WHERE m.material_id=? AND (? IS NULL OR m.id=?) ORDER BY m.id DESC LIMIT 5
                """,(rs,n)->{
            Map<String,Object> row = new LinkedHashMap<>();
            row.put("type","movement");
            row.put("id",rs.getLong(1));
            row.put("sourceType",rs.getString(2));
            row.put("sourceId",rs.getLong(3));
            row.put("delta",rs.getInt(4));
            row.put("attempts",rs.getInt(5));
            row.put("receipt",rs.getObject(6)!=null ? "已消费" : rs.getObject(5)==null ? "未登记" : "待消费");
            if (rs.getObject(7)!=null) row.put("alertQuantity",rs.getInt(7));
            if (rs.getObject(8)!=null) row.put("applicationId",rs.getLong(8));
            int column = "INBOUND".equals(rs.getString(2)) ? 9 : 10;
            row.put("sourceMatches",rs.getObject(column)!=null && rs.getInt(column)==(column==9 ? rs.getInt(4) : -rs.getInt(4)));
            return row;
        },id,movement,movement);
        if(movement!=null && rows.isEmpty()) return "未找到指定流水。";
        if (rows.isEmpty()) text.append("尚无库存流水，无从确认告警投递情况。");
        else if(movement==null) text.append("最近 ").append(rows.size()).append(" 条流水按编号倒序列出。");
        for (var row : rows) {
            evidence.add(row);
            text.append("流水 #").append(row.get("id")).append(" 对应")
                    .append("INBOUND".equals(row.get("sourceType")) ? "入库" : "出库")
                    .append("单 #").append(row.get("sourceId")).append("，变动 ").append(row.get("delta"));
            if (row.containsKey("applicationId")) text.append("，申请 #").append(row.get("applicationId"));
            if (!Boolean.TRUE.equals(row.get("sourceMatches"))) text.append("，来源缺失或数量不符");
            text.append("，回执").append(row.get("receipt")).append("，投递 ").append(row.get("attempts")).append(" 次");
            if (row.containsKey("alertQuantity")) text.append("，告警时库存 ").append(row.get("alertQuantity"));
            else text.append("，无告警记录");
            text.append("。");
        }
        if(movement!=null) return text.toString();
        var missing = db.query("""
                SELECT 'INBOUND' kind,i.id FROM stock_ins i
                WHERE i.material_id=? AND i.status IN ('通过','APPROVED')
                AND NOT EXISTS (SELECT 1 FROM stock_movement m WHERE m.source_type='INBOUND'
                    AND m.source_id=i.id AND m.material_id=i.material_id)
                UNION ALL
                SELECT 'OUTBOUND' kind,o.id FROM stock_outs o
                WHERE o.material_id=? AND o.status IN ('通过','APPROVED')
                AND NOT EXISTS (SELECT 1 FROM stock_movement m WHERE m.source_type='OUTBOUND'
                    AND m.source_id=o.id AND m.material_id=o.material_id)
                ORDER BY id DESC,kind LIMIT 5
                """,(rs,n)->Map.<String,Object>of("type","missingMovement","sourceType",rs.getString(1),"id",rs.getLong(2)),id,id);
        for (var row : missing) {
            evidence.add(row);
            text.append("INBOUND".equals(row.get("sourceType")) ? "入库" : "出库").append("单 #")
                    .append(row.get("id")).append(" 未找到对应流水。");
        }
        if (!missing.isEmpty()) text.append("仅列前五项；历史单据可能已计入期初，请先核对切换时间。");
        return text.toString();
    }

    private String replenish(Item item, List<Map<String,Object>> evidence) {
        var stats = db.queryForObject("""
                SELECT COUNT(*), COALESCE(SUM(-delta),0), COUNT(DISTINCT CAST(created_at AS DATE))
                FROM stock_movement WHERE material_id=? AND source_type='OUTBOUND' AND delta<0
                AND created_at BETWEEN TIMESTAMPADD(DAY,-30,CURRENT_TIMESTAMP) AND CURRENT_TIMESTAMP
                """,(rs,n)->new long[]{rs.getLong(1),rs.getLong(2),rs.getLong(3)},item.id);
        int gap = Math.max(0, LOW + 1 - item.quantity);
        long expected = db.queryForObject("SELECT expected FROM stock_reconciliation WHERE id=?",Long.class,item.id);
        evidence.add(Map.of("type","replenishment","id",item.id,"windowDays",30,"outboundCount",stats[0],
                "outboundUnits",stats[1],"activeDays",stats[2],"thresholdGap",gap,"expected",expected));
        String summary = "近 30 天有 " + stats[2] + " 个出库日、" + stats[0] + " 笔出库，共 " + stats[1] + " 件。";
        if (expected != item.quantity) return summary + "账实不符，应存 " + expected + "，请先盘点，暂缓补货建议。";
        return summary + (gap > 0 ? "恢复到预警线以上至少需补 " + gap + " 件。" : "按预警线暂不需补货。")
                + "缺少交货周期、在途量和完整需求记录，无法推算采购量。";
    }
}
