package org.mms.ai;

import java.util.*;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import com.sun.net.httpserver.HttpServer;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

class AgentProfilesTest {
    private AgentProfiles registry(){
        var db=new JdbcTemplate(new DriverManagerDataSource("jdbc:h2:mem:"+UUID.randomUUID()+";MODE=MySQL;DB_CLOSE_DELAY=-1"));
        db.execute("CREATE TABLE fm_agent_profile(tenant_id bigint,agent_role varchar,revision int,prompt varchar,actor bigint,created_ms bigint,primary key(tenant_id,agent_role,revision))");
        return new AgentProfiles(db);
    }

    @Test void revisionsAreScopedAndAppendOnly(){
        var profiles=registry();
        profiles.publish(1,"planner",7,0,"first");
        assertEquals(409,assertThrows(ResponseStatusException.class,()->profiles.publish(1,"planner",7,0,"stale")).getStatusCode().value());
        profiles.publish(1,"planner",7,1,"second");
        assertEquals("first",profiles.rollback(1,"planner",7,2,1).prompt());
        assertEquals("",profiles.rollback(1,"planner",7,3,0).prompt());
        assertEquals(4,profiles.history(1,"planner").size());
        assertTrue(profiles.history(1,"reviewer").isEmpty());
        assertTrue(profiles.history(2,"planner").isEmpty());
        assertThrows(ResponseStatusException.class,()->profiles.rollback(2,"planner",7,0,1));
    }

    @Test void reviewerFailoverAndIsolatedContext() throws Exception {
        var profiles=registry();
        profiles.publish(1,"reviewer",7,0,"tenant-one");
        profiles.publish(2,"reviewer",7,0,"tenant-two");
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        var requests=new java.util.concurrent.CopyOnWriteArrayList<String>();
        var json=new ObjectMapper();
        server.createContext("/",exchange->{
            requests.add(exchange.getRequestHeaders().getFirst("Authorization")+" "+new String(exchange.getRequestBody().readAllBytes(),StandardCharsets.UTF_8));
            var reply=json.writeValueAsBytes(Map.of("choices",List.of(Map.of("message",Map.of("content","{\"tool\":\"充分\"}")))));
            exchange.sendResponseHeaders(exchange.getRequestURI().getPath().equals("/primary")?503:200,reply.length);
            exchange.getResponseBody().write(reply);
            exchange.close();
        });
        server.start();
        try{
            String url="http://127.0.0.1:"+server.getAddress().getPort();
            var gateway=new ModelGateway(json,url+"/default","base","global-secret",true,"","","",20);
            gateway.configureProfiles(profiles,new MockEnvironment()
                .withProperty("MMS_AI_REVIEWER_URL",url+"/primary").withProperty("MMS_AI_REVIEWER_MODEL","first")
                .withProperty("MMS_AI_REVIEWER_BACKUP_URL",url+"/secondary").withProperty("MMS_AI_REVIEWER_BACKUP_MODEL","second"));
            var decision=gateway.choose(7,1,"reviewer","库存",List.of("approve","escalate"));
            assertEquals("approve",decision.choice());
            assertEquals("second",decision.model());
            assertEquals(1,decision.promptRevision());
            assertEquals(2,requests.size());
            for(String body:requests){
                assertTrue(body.contains("tenant-one") && body.contains("充分"));
                assertFalse(body.contains("tenant-two") || body.contains("approve") || body.contains("global-secret"));
            }
            assertEquals("fallback",gateway.choose(7,2,"reviewer","库存",List.of("escalate")).mode());
            assertFalse(requests.getLast().contains("tenant-one"));
            assertEquals("base",gateway.modelName("planner",false));
        }finally{server.stop(0);}
    }
}
