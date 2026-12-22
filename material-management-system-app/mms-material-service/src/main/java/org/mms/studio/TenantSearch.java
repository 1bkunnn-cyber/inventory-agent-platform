package org.mms.studio;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;

@Component
public class TenantSearch {
    private final URI endpoint;
    private final ObjectMapper mapper;
    private final HttpClient client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
    private final JdbcTemplate db;
    public TenantSearch(ObjectMapper mapper,JdbcTemplate db,@Value("${MMS_KB_URL:http://127.0.0.1:18765}") String url){
        this.db=db;
        this.mapper=mapper;
        this.endpoint=URI.create(url+"/search");
    }
    public List<Map<String,Object>> find(long tenant,String query,boolean admin){
        for(int attempt=0;attempt<3;attempt++){
            Map<String,Integer> revisions=new TreeMap<>();
            db.query("SELECT uid,MAX(revision) FROM fm_definition WHERE tenant_id=? AND category='kb' GROUP BY uid",
                rs->{revisions.put(rs.getString(1),rs.getInt(2));},tenant);
            if(revisions.isEmpty())return List.of();
            var result=post("/tenant/search",Map.of("tenant",tenant,"query",query,"manager",admin,"revisions",revisions));
            if(result.path("hits").isArray())
                return mapper.convertValue(result.get("hits"),new com.fasterxml.jackson.core.type.TypeReference<List<Map<String,Object>>>(){});
            for(var id:result.path("missing")){
                String uid=id.asText();
                if(!revisions.containsKey(uid))throw new ResponseStatusException(HttpStatus.BAD_GATEWAY);
                String payload=db.queryForObject("SELECT payload FROM fm_definition WHERE tenant_id=? AND category='kb' AND uid=? AND revision=?",
                    String.class,tenant,uid,revisions.get(uid));
                post("/tenant/index",Map.of("tenant",tenant,"payload",payload));
            }
        }
        throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"索引版本正在更新");
    }
    private JsonNode post(String path,Object data){
        try {
            byte[] body=mapper.writeValueAsBytes(data);
            if(body.length>4000000)throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE);
            var req=HttpRequest.newBuilder(endpoint.resolve(path)).timeout(Duration.ofSeconds(45)).header("Content-Type","application/json")
                .POST(HttpRequest.BodyPublishers.ofByteArray(body)).build();
            var res=client.send(req,HttpResponse.BodyHandlers.ofString());
            if(res.statusCode()==200)return mapper.readTree(res.body());
        } catch(InterruptedException e){Thread.currentThread().interrupt();}
        catch(java.io.IOException ignored){}
        throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"知识服务暂不可用");
    }
}
