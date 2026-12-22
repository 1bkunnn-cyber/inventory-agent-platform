package org.mms.ai;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;

@Component
public class KnowledgeTools implements AgentTools {
    private final HttpClient client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
    private final ObjectMapper json;
    private final URI search;
    public KnowledgeTools(ObjectMapper json,@Value("${MMS_KB_URL:http://127.0.0.1:18765}") String url){
        this.json=json;
        search=URI.create(url+"/search");
    }
    public List<Spec> specs(){
        return List.of(new Spec("knowledge","检索操作手册，回答制度流程类问题",
            Map.of("type","object","properties", Map.of("query",Map.of("type","string")),
                "required",List.of("query"),"additionalProperties",false),false));
    }
    public List<Call> plan(String message, Map<String,Object> context){
        if(!message.matches("(?s).*(流程|规定|制度|规则|如何|怎么|手册|知识库|密码|审批权限|操作指南).*"))return List.of();
        return List.of(new Call("knowledge",Map.of("query",message)));
    }
    List<Map<String,Object>> search(String q,boolean manager){
        if(q==null||q.isBlank()||q.length()>1000)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"查询长度为 1 至 1000 字");
        try {
            var body=json.writeValueAsString(Map.of("query",q,"manager",manager));
            var req=HttpRequest.newBuilder(search).timeout(Duration.ofSeconds(4))
                .header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(body)).build();
            var res=client.send(req,HttpResponse.BodyHandlers.ofString());
            if(res.statusCode()==200)return json.readValue(res.body(),new TypeReference<>(){});
        } catch (InterruptedException e){Thread.currentThread().interrupt();}
        catch(java.io.IOException ignored){}
        throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"知识库暂时不可用");
    }
    public Result execute(Call call,Actor actor){
        var hits=search((String)call.args().get("query"),actor.manager());
        if(hits.isEmpty())return new Result("手册中未找到足够依据，请向主管核实。",List.of(),Map.of(),null);
        var h=hits.get(0);
        return new Result(h.get("title")+" · "+h.get("text")+" ["+h.get("id")+"]",hits.stream().limit(3).toList(),Map.of(),null);
    }
}
