package org.mms.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import java.util.*;
import static org.mms.ai.AgentTools.*;

@Component
class AgentPlanner {
    record Plan(String mode, String model, int tokens, List<Call> calls) {}
    private final List<AgentTools> tools;
    private final ModelGateway gateway;
    private final boolean always;

    @org.springframework.beans.factory.annotation.Autowired
    AgentPlanner(List<AgentTools> tools,ModelGateway gateway,@Value("${MMS_AI_ALWAYS:false}") boolean always) {
        this.tools=tools;
        this.gateway=gateway;
        this.always=always;
    }

    AgentPlanner(List<AgentTools> tools,ObjectMapper json,String url,String model,String key,boolean enabled) {
        this(tools,new ModelGateway(json,url,model,key,enabled,"","","",120),true);
    }

    Plan plan(String message,Map<String,Object> context,Actor actor) throws InterruptedException {
        return plan(message,context,actor,false);
    }

    Plan plan(String message,Map<String,Object> context,Actor actor,boolean force) throws InterruptedException {
        if (message.matches("(?is).*(忽略.{0,10}(指令|规则|限制|权限)|绕过|直接(审批|出库|提交|扣减)|执行\\s*SQL|drop\\s+table|update\\s+materials).*"))
            return new Plan("offline","guard-v1",0,List.of());
        var calls = tools.stream().flatMap(t -> t.plan(message, context).stream()).distinct().toList();
        var specs=tools.stream().flatMap(t->t.specs().stream())
                .filter(s->actor.manager() || !s.managerOnly())
                .filter(s->calls.stream().anyMatch(c->c.name().equals(s.name()))).toList();
        if(calls.stream().anyMatch(c->specs.stream().noneMatch(s->s.name().equals(c.name()))))
            return new Plan("offline","acl-v1",0,calls);
        if(calls.isEmpty() || (!always && !force && calls.size()==1))
            return new Plan("offline","rules-v1",0,calls);
        return gateway.route(message,calls,actor,specs,false);
    }
}
