package org.mms.studio;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.type.TypeReference;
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
    public TenantSearch(ObjectMapper mapper,@Value("${MMS_KB_URL:http://127.0.0.1:18765}") String url){
        this.mapper=mapper;
        this.endpoint=URI.create(url+"/search");
    }
    List<Map<String,Object>> find(String query,List<Map<String,Object>> visible,boolean admin){
        try {
            byte[] body=mapper.writeValueAsBytes(Map.of("query",query,"documents",visible,"manager",admin));
            if(body.length>4000000)throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE);
            var req=HttpRequest.newBuilder(endpoint).timeout(Duration.ofSeconds(7)).header("Content-Type","application/json")
                .POST(HttpRequest.BodyPublishers.ofByteArray(body)).build();
            var res=client.send(req,HttpResponse.BodyHandlers.ofString());
            if(res.statusCode()==200)return mapper.readValue(res.body(),new TypeReference<>(){});
        } catch(InterruptedException e){Thread.currentThread().interrupt();}
        catch(java.io.IOException ignored){}
        throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"知识服务暂不可用");
    }
}
