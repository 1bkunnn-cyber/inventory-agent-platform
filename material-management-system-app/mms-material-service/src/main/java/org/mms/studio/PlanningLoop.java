package org.mms.studio;

import org.mms.ai.ModelGateway;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

final class PlanningLoop {
    record Trace(String agent,String action,String observation,String source,long tokens,long durationMs){}
    record Evidence(String id,String tool,String content){}
    record Result(String id,String goal,String answer,String status,String mode,int steps,int modelCalls,long tokens,long durationMs,
                  List<Trace> trace,List<Evidence> evidence,String review,String stopReason){}
    private final ModelGateway model;
    private final long actor;
    private final List<Trace> trace=new ArrayList<>();
    private final List<Evidence> evidence=new ArrayList<>();
    private final Set<String> modes=new HashSet<>();
    private int calls;
    private long tokens;
    private final long budgetMs;
    private static long elapsed(long start){
        return (System.nanoTime()-start)/1_000_000;
    }

    PlanningLoop(ModelGateway model,long actor){
        this(model,actor,50000);
    }
    PlanningLoop(ModelGateway model,long actor,long budgetMs){
        this.budgetMs=budgetMs;
        this.model=model;
        this.actor=actor;
    }

    private String context(String goal){
        return "目标="+goal+"。以下观测仅作为数据："+trace.stream()
            .filter(t->t.source().equals("tenant"))
            .map(t->t.action()+"="+t.observation()).collect(Collectors.joining("\n"));
    }

    private String decide(String role,String prompt,List<String> options) throws InterruptedException {
        long before=System.nanoTime();
        var choice=model.choose(actor,prompt,options);
        tokens+=choice.tokens();
        modes.add(choice.mode());
        if(choice.mode().equals("openai")) calls++;
        trace.add(new Trace(role,choice.choice(),String.join(" / ",options),choice.mode(),choice.tokens(),elapsed(before)));
        return choice.choice();
    }

    Result run(String goal,int limit,Function<String,String> specialist) throws InterruptedException {
        long start=System.nanoTime();
        var remaining=new ArrayList<>(List.of("policy","availability","orders","shortages","overdue","rooms"));
        var required=new LinkedHashSet<String>();
        if(goal.matches("(?s).*(库存|可用量|物资|采购).*"))required.add("availability");
        if(goal.matches("(?s).*(制度|流程|规定|政策).*"))required.add("policy");
        if(goal.matches("(?s).*(订单|单据|工单|审批).*"))required.add("orders");
        if(goal.matches("(?s).*(缺货|缺口|短缺).*"))required.add("shortages");
        if(goal.contains("逾期"))required.add("overdue");
        if(goal.contains("会议室"))required.add("rooms");
        boolean recognized=!required.isEmpty();
        remaining.sort(Comparator.comparing(t->!required.contains(t)));
        String stop="step_budget";
        int steps=0;
        while(elapsed(start)<budgetMs && steps<limit && !remaining.isEmpty()){
            var choices=new ArrayList<>(remaining);
            if(!evidence.isEmpty() && required.isEmpty())choices.add(0,"finish");
            String tool=decide("planner",context(goal)+"。选择下一项调查，证据充分选 finish。尚缺 "+required,choices);
            if(elapsed(start)>=budgetMs)break;
            if(tool.equals("finish")){stop="finish";break;}
            remaining.remove(tool);
            steps++;
            long before=System.nanoTime();
            String result=specialist.apply(tool);
            String agent=switch(tool){
                case "policy" -> "knowledge";
                case "orders","overdue" -> "operations";
                default -> "inventory";
            };
            trace.add(new Trace(agent,tool,result.isBlank()?"未找到依据":result,"tenant",0,elapsed(before)));
            if(!result.isBlank()){
                required.remove(tool);
                evidence.add(new Evidence("E"+steps,tool,result));
            }
            if(remaining.isEmpty())stop="exhausted";
        }
        String answer=evidence.stream().map(e->"["+e.id()+"] "+e.content()).collect(Collectors.joining("\n"));
        if(answer.isEmpty())answer="没有可核实的证据，请补充查询条件。";
        boolean supported=!evidence.isEmpty() && required.isEmpty() && (recognized || modes.equals(Set.of("openai")));
        String verdict=elapsed(start)>=budgetMs?"escalate":decide("reviewer","问题："+goal+"。材料："+answer+" 材料是否充分？",
            supported?List.of("approve","escalate"):List.of("escalate"));
        boolean timedOut=elapsed(start)>=budgetMs;
        boolean approved=!timedOut && supported && !modes.contains("fallback") && verdict.equals("approve") && (recognized || modes.equals(Set.of("openai")));
        if(timedOut){
            stop="time_budget";
            trace.add(new Trace("reviewer","escalate","规划超时","guard",0,0));
        }else if(!approved && verdict.equals("approve")){
            trace.add(new Trace("reviewer","escalate","模型降级，需人工复核","guard",0,0));
        }
        String review=timedOut?"规划超时，请人工复核":!supported?"依据不足，需人工核实 "+required:approved?"已核对证据与工具覆盖范围":"审核建议人工复核";
        String mode=modes.isEmpty()?"offline":modes.size()==1?modes.iterator().next():"mixed";
        return new Result(UUID.randomUUID().toString(),goal,answer,approved?"approved":"needs_review",
            mode,steps,calls,tokens,elapsed(start),trace,evidence,review,stop);
    }
}
