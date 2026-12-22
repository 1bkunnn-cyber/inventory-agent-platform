package org.mms.ai;

import org.mms.security.CurrentUser;
import org.springframework.web.bind.annotation.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;

@RestController
@RequestMapping("/api/ai")
public class AssistantResources {
    private final KnowledgeTools kb;
    private final CurrentUser user;
    private final ObjectMapper json;
    public AssistantResources(KnowledgeTools kb,CurrentUser user,ObjectMapper json){
        this.kb=kb;this.user=user;this.json=json;
    }
    @GetMapping("/knowledge")
    public List<Map<String,Object>> search(@RequestParam("q") String q){
        return kb.search(q,user.manager());
    }
    @GetMapping("/evaluation")
    public Object evaluation() throws java.io.IOException {
        user.id();
        try(var in=getClass().getResourceAsStream("/agent-evaluation.json")){
            if(in==null)return Map.of("status","NOT_RUN","total",0,"passed",0,"groups",List.of(),"mode","offline","createdAt","");
            return json.readTree(in);
        }
    }
}
