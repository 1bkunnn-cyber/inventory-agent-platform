package org.mms.studio;

import java.util.*;
import org.mms.agent.AgentRuntime.*;
import org.mms.flow.FlowService;

record TicketPlugin(FlowService flow,long tenant,long actor) implements Plugin<Map<String,Object>> {
    static List<TeamExperts.Capability> catalog(){
        return List.of(new TeamExperts.Capability("tickets",List.of(),false),
            new TeamExperts.Capability("backlog",List.of("tickets"),false));
    }

    public List<Ability<Map<String,Object>>> abilities(){
        return catalog().stream().map(c->new Ability<Map<String,Object>>(c.tool(),c.requires(),Set.of(),
            c.tool().equals("tickets") ? (step,results)->tickets(tenant,actor) : this::backlog)).toList();
    }

    private Map<String,Object> backlog(Step step,Map<String,Map<String,Object>> results){
        var tickets=results.get("tickets");
        boolean late=n(tickets,"overdue")>0;
        return Map.of("summary",tickets.get("summary")+(late?"，优先跟进逾期工单 "+tickets.get("documentIds"):"，无逾期"),
            "reviewRequired",late);
    }

    private static long n(Map<String,Object> data,String key){
        return ((Number)data.get(key)).longValue();
    }

    private Map<String,Object> tickets(long tenant,long actor){
        int pending=0,approved=0,assigned=0,overdue=0;
        var ids=new ArrayList<Long>();
        for(var d:flow.documents(actor,tenant)){
            if(!"TICKET".equals(d.get("type")))continue;
            switch(String.valueOf(d.get("status"))){
                case "PENDING" -> pending++;
                case "APPROVED" -> approved++;
                case "ASSIGNED" -> assigned++;
                default -> {continue;}
            }
            if(Boolean.TRUE.equals(d.get("overdue"))){
                overdue++;
                if(ids.size()<20)ids.add(n(d,"id"));
            }
        }
        return Map.of("overdue",overdue,"documentIds",ids,"summary","可见工单待审批 "+pending+
            "，待分派 "+approved+"，已分派 "+assigned+"，逾期 "+overdue);
    }

}
