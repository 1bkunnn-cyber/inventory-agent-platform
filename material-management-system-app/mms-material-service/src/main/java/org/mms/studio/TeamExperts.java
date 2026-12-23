package org.mms.studio;

import java.util.*;
import org.mms.agent.AgentRuntime;
import org.mms.agent.AgentRuntime.*;
import org.mms.ai.ModelGateway;
import org.mms.flow.FlowService;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@Service
@lombok.RequiredArgsConstructor
public class TeamExperts {
    private final FlowService flow;
    private final TenantSearch search;
    private final ModelGateway model;

    private static long n(Map<String,Object> data,String key) {
        return ((Number)data.get(key)).longValue();
    }
    private boolean admin(long t,long actor) {
        return flow.tenants(actor).stream().filter(m -> n(m,"id")==t)
            .map(m -> "ADMIN".equals(m.get("role"))).findFirst()
            .orElseThrow(() -> new ResponseStatusException(FORBIDDEN,"无租户权限"));
    }
    private static Map<String,Object> task(String id,String tool,List<String> deps) {
        return Map.of("id",id,"tool",tool,"after",List.copyOf(deps));
    }

    public record Capability(String tool,List<String> requires,boolean adminOnly){}
    static List<Capability> catalog(){
        var list=new ArrayList<>(core());
        list.addAll(TicketPlugin.catalog());
        list.add(new Capability("review",List.of(),false));
        return List.copyOf(list);
    }
    private static List<Capability> core(){
        return List.of(new Capability("inventory",List.of(),false),new Capability("inbound",List.of(),false),
            new Capability("consumption",List.of(),false),new Capability("policy",List.of(),false),
            new Capability("ledger",List.of("inventory"),true),
            new Capability("risk",List.of("inventory","inbound","consumption","policy"),false),
            new Capability("audit",List.of("ledger","consumption","inbound"),true));
    }
    static String scenario(Map<String,Object> input){
        String value=String.valueOf(input.getOrDefault("scenario","PURCHASE"));
        if(!Set.of("PURCHASE","INVENTORY_AUDIT","TICKET_REVIEW","DISCOVERY").contains(value))
            throw new ResponseStatusException(BAD_REQUEST,"未知业务目标");
        return value;
    }
    void requireAdmin(long tenant,long actor){
        if(!admin(tenant,actor))throw new ResponseStatusException(FORBIDDEN);
    }
    public List<Map<String,Object>> plan(long tenant,long actor,Map<String,Object> input) {
        boolean full=admin(tenant,actor);
        return graph(compile(tenant,actor,input,full,false));
    }
    // A read-only request can span domains. A purchase is never inferred from free text.
    static List<String> objectives(Map<String,Object> input){
        if(!scenario(input).equals("DISCOVERY"))return List.of(switch(scenario(input)){
            case "INVENTORY_AUDIT" -> "audit";
            case "TICKET_REVIEW" -> "backlog";
            default -> "risk";
        });
        if(input.containsKey("tool"))return List.of(TeamRegistry.name(input.get("tool")));
        String goal=input.get("goal").toString();
        var targets=new ArrayList<String>();
        if(goal.matches("(?s).*(工单|报修|积压|派单).*"))targets.add("backlog");
        if(goal.matches("(?s).*(审计|对账|核账|账实|流水).*"))targets.add("audit");
        else{
            if(goal.matches("(?s).*(库存|可用量|预占).*"))targets.add("inventory");
            if(goal.matches("(?s).*(领用|消耗).*"))targets.add("consumption");
            if(goal.matches("(?s).*(在途|到货).*"))targets.add("inbound");
        }
        if(targets.isEmpty())throw new ResponseStatusException(BAD_REQUEST,"请指定库存、在途、领用、流水或工单目标");
        return targets;
    }
    private static Set<String> grants(boolean full){
        return full?Set.of("ADMIN"):Set.of();
    }

    private AgentRuntime<Map<String,Object>>.Plan compile(long tenant,long actor,Map<String,Object> input,
                                                         boolean full,boolean retry){
        boolean ledger=full && input.get("goal").toString().matches("(?s).*(核账|对账|流水|账实).*");
        if(retry && !scenario(input).equals("PURCHASE"))throw new ResponseStatusException(FORBIDDEN);
        Handler<Map<String,Object>> handler=(step,evidence)->
            run(tenant,actor,input,step.tool(),retry,full,evidence);
        Plugin<Map<String,Object>> business=()->core().stream().map(c->{
            var deps=new ArrayList<>(c.requires());
            if(ledger && c.tool().equals("risk"))deps.add("ledger");
            return new Ability<>(c.tool(),deps,grants(c.adminOnly()),handler);
        }).toList();
        Plugin<Map<String,Object>> review=()->List.of(new Ability<>("review",List.of(),Set.of(),handler));
        var plugins=new ArrayList<Plugin<Map<String,Object>>>(List.of(business,new TicketPlugin(flow,tenant,actor),review));
        if(input.containsKey("tool")){
            if(!scenario(input).equals("DISCOVERY"))throw new ResponseStatusException(FORBIDDEN);
            var c=TeamRegistry.capability(input);
            plugins.add(()->List.of(new Ability<>(c.tool(),c.requires(),grants(c.adminOnly()),
                (step,evidence)->combine(c.requires(),evidence))));
        }
        var runtime=new AgentRuntime<Map<String,Object>>(plugins);
        Set<String> reuse=retry?(ledger?Set.of("consumption","ledger"):Set.of("consumption")):Set.of();
        try{
            return runtime.compile(objectives(input),grants(full),10,reuse,retry?"2":"","review");
        }catch(SecurityException e){
            throw new ResponseStatusException(FORBIDDEN);
        }
    }

    private static List<Map<String,Object>> graph(AgentRuntime<Map<String,Object>>.Plan plan){
        return plan.steps().stream().map(step->task(step.id(),step.tool(),step.after())).toList();
    }

    private Map<String,Object> inventory(long t,long actor,long id) {
        var r = flow.resources(actor,t).stream().filter(x -> n(x,"id")==id && "STOCK".equals(x.get("kind")))
            .findFirst().orElseThrow(() -> new ResponseStatusException(NOT_FOUND,"找不到指定库存物资"));
        long total=n(r,"total"), reserved=n(r,"reserved");
        if (reserved<0 || total<reserved) throw new ResponseStatusException(CONFLICT,"预占库存异常");
        return Map.of("name",r.get("name"),"resourceId",id,"total",total,"reserved",reserved,"available",total-reserved,
            "summary",r.get("name")+" 总量 "+total+"，预占 "+reserved+"，可用 "+(total-reserved));
    }

    private Map<String,Object> documents(long t,long actor,long id,boolean consume,boolean full) {
        long count=0, pending=0;
        var ids = new ArrayList<Long>();
        for (var doc : flow.documents(actor,t)) {
            if (!(consume?"STOCK":"PURCHASE").equals(doc.get("type")) || n(doc,"resourceId")!=id) continue;
            if (consume) {
                // Posted issues survive cancellation of the unissued remainder.
                long issued=n(doc,"fulfilled");
                if (issued==0) continue;
                count=Math.addExact(count,issued);
            } else if ("APPROVED".equals(doc.get("status"))) count=Math.addExact(count,n(doc,"quantity"));
            else if ("PENDING".equals(doc.get("status"))) pending=Math.addExact(pending,n(doc,"quantity"));
            else continue;
            if (ids.size()<20) ids.add(n(doc,"id"));
        }
        return Map.of("documentIds",ids,"fullScope",full,consume?"consumed":"inbound",count,"pending",pending,
            "summary",(full?"租户":"可见范围")+(consume?"累计实际发放 "+count:"已批在途 "+count+"，待审批 "+pending));
    }

    private Map<String,Object> policy(long t,boolean full,boolean retry) {
        String query = retry ? "采购申请 审批 预算 采购流程" : "采购制度";
        for (var hit : search.find(t,query,full)) {
            String body=Objects.toString(hit.get("text"),"").strip();
            String source=Objects.toString(hit.get("source"),"").strip();
            if (source.isBlank() || body.isBlank()) continue;
            String excerpt=body.substring(0,Math.min(500,body.length()));
            if (!(source+excerpt).contains("采购") || !excerpt.matches("(?s).*(申请|审批|预算|主管|复核|采购).*")) continue;
            boolean manual=excerpt.matches("(?s).*(禁止|不得|不允许|暂停|限额|上限|[0-9]+.*元).*");
            return Map.of("query",query,"source",source,"excerpt",excerpt,"manual",manual,
                "summary",source+" · "+excerpt);
        }
        return Map.of("query",query,"manual",true,"summary","缺少适用采购制度");
    }

    private Map<String,Object> ledger(long t,long actor,long id,Map<String,Object> stock) {
        var balance=(Map<?,?>)flow.ledger(actor,t,id,Long.MAX_VALUE).get("balance");
        boolean ok=true;
        for (var key:List.of("total","reserved")) {
            long expected=((Number)balance.get(key.equals("total")?"expected":"expectedReserved")).longValue();
            ok &= expected==n(stock,key);
        }
        return Map.of("balanced",ok,"summary",ok?"账实相符":"库存或预占与流水不一致");
    }

    private static Map<String,Object> assess(Map<String,Object> input,Map<String,Map<String,Object>> results,String suffix) {
        var stock=results.get("inventory"+suffix);
        var orders=results.get("inbound"+suffix);
        var policy=results.get("policy"+suffix);
        var reasons=new ArrayList<String>();
        if (!Boolean.TRUE.equals(orders.get("fullScope"))) reasons.add("单据可见范围不足，需管理员核查在途");
        if (n(orders,"pending")>0) reasons.add("存在待审批采购，需先排除重复采购");
        if (!policy.containsKey("source")) reasons.add("缺少适用采购制度");
        else if (Boolean.TRUE.equals(policy.get("manual"))) reasons.add("制度涉及限制，请人工核实");
        if (results.containsKey("ledger") && !Boolean.TRUE.equals(results.get("ledger").get("balanced"))) reasons.add("账实不符");
        if (!results.containsKey("ledger") && input.get("goal").toString().matches("(?s).*(核账|对账|流水|账实).*")) reasons.add("对账需要管理员权限");
        long net=Math.max(0,Math.max(0,n(input,"quantity")-n(stock,"available"))-n(orders,"inbound"));
        if (net==0) reasons.add("库存和在途已覆盖需求，无需采购");
        long price=n(input,"unitPriceCents"),budget=n(input,"budgetCents");
        if (net>budget/price) reasons.add("净采购金额超过预算");
        var cost=java.math.BigInteger.valueOf(net).multiply(java.math.BigInteger.valueOf(price));
        for (var entry:results.entrySet()) {
            if ("escalate".equals(entry.getValue().get("decision"))) reasons.add(entry.getKey()+" 专家要求复核");
        }
        return Map.of("netQuantity",net,"costCents",cost,"reasons",reasons,"summary",
            "需求 "+n(input,"quantity")+"，扣除可用 "+n(stock,"available")+" 和在途 "+n(orders,"inbound")+
            "，净采购 "+net+"，金额 "+cost+" 分，预算 "+budget+" 分。"+String.join("；",reasons));
    }

    public Map<String,Object> execute(long tenant,long actor,Map<String,Object> input,
            Map<String,Object> node,Map<String,Map<String,Object>> results) {
        boolean full=admin(tenant,actor);
        String id=Objects.toString(node.get("id"),"");
        var plan=compile(tenant,actor,input,full,scenario(input).equals("PURCHASE") && id.endsWith("2"));
        var step=plan.steps().stream().filter(s->s.id().equals(id) && s.tool().equals(node.get("tool"))
            && s.after().equals(node.get("after"))).findFirst().orElseThrow(()->new ResponseStatusException(FORBIDDEN));
        if(!results.keySet().equals(Set.copyOf(step.after())))throw new ResponseStatusException(FORBIDDEN);
        return plan.execute(step,results,grants(full));
    }

    private static Map<String,Object> combine(List<String> targets,Map<String,Map<String,Object>> results){
        var reports=targets.stream().map(results::get).toList();
        String summary=String.join("；",reports.stream().map(r->r.get("summary").toString()).toList());
        return Map.of("summary",summary,"reviewRequired",reports.stream().anyMatch(r->
            Boolean.TRUE.equals(r.get("reviewRequired")) || Boolean.FALSE.equals(r.get("balanced"))),
            "evidenceIds",List.copyOf(results.keySet()));
    }

    private Map<String,Object> run(long tenant,long actor,Map<String,Object> input,String tool,
                                   boolean retry,boolean full,Map<String,Map<String,Object>> results){
        long resource=input.containsKey("resourceId")?n(input,"resourceId"):0;
        String suffix=retry?"2":"";
        if(!scenario(input).equals("PURCHASE")){
            return switch(tool){
                case "inventory" -> inventory(tenant,actor,resource);
                case "ledger" -> ledger(tenant,actor,resource,results.get("inventory"));
                case "inbound","consumption" -> documents(tenant,actor,resource,tool.equals("consumption"),full);
                case "audit" -> Map.of("summary",results.get("ledger").get("summary")+"，"+results.get("consumption").get("summary")+
                    "，"+results.get("inbound").get("summary"),"reviewRequired",!Boolean.TRUE.equals(results.get("ledger").get("balanced")));
                case "review" -> combine(objectives(input),results);
                default -> throw new ResponseStatusException(FORBIDDEN);
            };
        }
        var data=new LinkedHashMap<String,Object>(switch(tool) {
            case "inventory" -> inventory(tenant,actor,resource);
            case "inbound" -> documents(tenant,actor,resource,false,full);
            case "consumption" -> documents(tenant,actor,resource,true,full);
            case "policy" -> policy(tenant,full,retry);
            case "ledger" -> ledger(tenant,actor,resource,results.get("inventory"));
            case "risk","review" -> assess(input,results,suffix);
            default -> throw new ResponseStatusException(FORBIDDEN,"未授权工具");
        });
        boolean review=tool.equals("review");
        boolean missing=review && !results.get("policy"+suffix).containsKey("source");
        boolean disagreement=review && n(results.get("risk"+suffix),"netQuantity")!=n(data,"netQuantity");
        boolean blocked=data.containsKey("reasons") && !((List<?>)data.get("reasons")).isEmpty();
        var choices=review && !retry && (missing || disagreement) ? List.of("replan","escalate")
            : blocked || disagreement ? List.of("escalate")
            : review && !retry ? List.of("accept","replan","escalate") : List.of("accept","escalate");
        StringBuilder prompt=new StringBuilder("核验节点 ").append(tool).append(" 的事实：").append(data.get("summary"));
        if(choices.contains("replan")) prompt.append("。关键依据缺失时选重查。");
        if(blocked) prompt.append("。风险规则未通过，必须人工复核。");
        results.forEach((key,value) -> prompt.append("\n").append(key).append(" ").append(value.get("summary")));
        try {
            var answer=model.choose(actor,tenant,tool.equals("ledger")?"inventory":tool,
                prompt.substring(0,Math.min(prompt.length(),3900)),choices);
            String choice=choices.contains(answer.choice()) && !"fallback".equals(answer.mode()) ? answer.choice() : "escalate";
            if(missing && !retry && !"fallback".equals(answer.mode()))choice="replan";
            data.put("decision",choice);
            data.put("mode",answer.mode());
            data.put("model",answer.model());
            data.put("promptRevision",answer.promptRevision());
            data.put("tokens",answer.tokens());
            data.put("evidenceIds",List.copyOf(results.keySet()));
            if (review) {
                if ("replan".equals(choice)) {
                    data.put("replan",graph(compile(tenant,actor,input,full,true)));
                    data.put("summary",data.get("summary")+" 重新核对库存、在途和采购制度。");
                }
                boolean hold=blocked || disagreement || !"accept".equals(choice);
                data.put("reviewRequired",hold);
                if (!hold) {
                    var stock=results.get("inventory"+suffix);
                    data.put("draft",Map.of("type","PURCHASE","resourceId",resource,"quantity",data.get("netQuantity"),
                        "available",stock.get("available"),"inbound",results.get("inbound"+suffix).get("inbound"),
                        "title","采购申请 · "+stock.get("name"),"note",data.get("summary")));
                } else if ("escalate".equals(choice)) data.put("summary",data.get("summary")+" 需人工复核。");
            }
            return data;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ResponseStatusException(SERVICE_UNAVAILABLE,"专家调用中断");
        }
    }

    // Called by the confirmation transaction after locking the target resource.
    public void validate(long tenant,long actor,Map<String,Object> input,Map<String,Object> draft) {
        long id=n(input,"resourceId");
        var stock=inventory(tenant,actor,id);
        var orders=documents(tenant,actor,id,false,admin(tenant,actor));
        long net=Math.max(0,n(input,"quantity")-n(stock,"available"))-n(orders,"inbound");
        if (!Boolean.TRUE.equals(orders.get("fullScope")) || n(orders,"pending")!=0 || id!=n(draft,"resourceId")
            || n(stock,"available")!=n(draft,"available") || n(orders,"inbound")!=n(draft,"inbound")
            || net<=0 || net!=n(draft,"quantity") || net>n(input,"budgetCents")/n(input,"unitPriceCents"))
            throw new ResponseStatusException(CONFLICT,"库存、在途、可见范围或预算变化，请重新评估");
    }
}
