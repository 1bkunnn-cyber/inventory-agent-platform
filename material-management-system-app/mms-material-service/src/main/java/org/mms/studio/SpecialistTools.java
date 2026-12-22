package org.mms.studio;

import org.mms.flow.FlowService;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;
import java.util.stream.Collectors;
import static org.springframework.http.HttpStatus.*;

@Service
@lombok.RequiredArgsConstructor
public class SpecialistTools {
    private final FlowService flow;
    private final TenantSearch search;

    private static long free(Map<String,Object> r){
        return ((Number)r.get("total")).longValue()-((Number)r.get("reserved")).longValue();
    }
    public String observe(String tool,long actor,long t,String goal){
        if(!Set.of("availability","shortages","rooms","policy","orders","overdue").contains(tool))
            throw new ResponseStatusException(BAD_REQUEST,"未知查询工具");
        if(tool.equals("policy")){
            var member=flow.tenants(actor).stream().filter(m->String.valueOf(t).equals(String.valueOf(m.get("id"))))
                .findFirst().orElseThrow(()->new ResponseStatusException(FORBIDDEN));
            if(!FactCheck.required(goal).contains("policy"))return "";
            var hits=search.find(t,FactCheck.policyQuery(goal),"ADMIN".equals(member.get("role")));
            return hits.stream().filter(hit -> hit.get("source") != null && hit.get("text") != null)
                .map(hit -> clip(hit.get("source")+" · "+hit.get("text")))
                .filter(cited -> FactCheck.relevant(goal,cited)).findFirst().orElse("");
        }
        if(tool.equals("orders") || tool.equals("overdue")){
            var orders=flow.documents(actor,t);
            if(tool.equals("overdue"))return "逾期单据 "+orders.stream().filter(o->Boolean.TRUE.equals(o.get("overdue"))).count()+" 件";
            return clip("可见单据 "+orders.size()+" 件 "+orders.stream().collect(Collectors.groupingBy(o->String.valueOf(o.get("status")),Collectors.counting())));
        }
        boolean rooms=tool.equals("rooms");
        var rows=flow.resources(actor,t).stream().filter(r->rooms=="ROOM".equals(r.get("kind")))
            .filter(r->!tool.equals("shortages") || free(r)<=0)
            .sorted(Comparator.comparing(r->!goal.contains(String.valueOf(r.get("name"))))).toList();
        String label=rooms?"会议室（需另核时段）":tool.equals("shortages")?"无可用库存":"库存";
        return clip(label+"共 "+rows.size()+" 项 "+rows.stream().limit(6)
            .map(r->r.get("name")+" #"+r.get("id")+(rooms?"":" 可用 "+free(r))).collect(Collectors.joining("，")));
    }
    private static String clip(String s){
        return s.length()>420?s.substring(0,419)+"…":s;
    }
}
