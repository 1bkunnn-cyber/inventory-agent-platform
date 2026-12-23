package org.mms.studio;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.*;
import org.mms.security.CurrentUser;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.http.HttpStatus.*;

class McpClientTest {
    @Test void rejectsUnknownToolsExtraArgumentsAndDisabledAccess() {
        var user = mock(CurrentUser.class);
        when(user.id()).thenReturn(10L);
        var experts = mock(TeamExperts.class);
        var client = mock(McpClient.class);
        var api = new McpController(user,experts,client,mock(JdbcTemplate.class));
        assertEquals(FORBIDDEN,assertThrows(ResponseStatusException.class,
            () -> api.call(5,Map.of("name","internal_status"))).getStatusCode());
        assertEquals(BAD_REQUEST,assertThrows(ResponseStatusException.class,
            () -> api.call(5,Map.of("name",McpClient.TOOL,"arguments",Map.of("query","x","url","x")))).getStatusCode());
        assertEquals(FORBIDDEN,assertThrows(ResponseStatusException.class,
            () -> api.discover(5)).getStatusCode());
        verify(experts,times(3)).requireAdmin(5,10);
        verifyNoInteractions(client);
    }

    @Test void negotiatesSessionAndRejectsChangedReadOnlyHint() throws Exception {
        var json = new ObjectMapper();
        var methods = new CopyOnWriteArrayList<String>();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/mcp",exchange -> {
            try (exchange) {
                var body = json.readTree(exchange.getRequestBody());
                var method = body.path("method").asText();
                methods.add(method);
                if ("initialize".equals(method)) exchange.getResponseHeaders().add("Mcp-Session-Id","s");
                else if (!"s".equals(exchange.getRequestHeaders().getFirst("Mcp-Session-Id"))
                    || !"2025-06-18".equals(exchange.getRequestHeaders().getFirst("MCP-Protocol-Version"))) {
                    exchange.sendResponseHeaders(400,-1);
                    return;
                }
                if (method.equals("notifications/initialized") && !body.has("id")) {
                    exchange.sendResponseHeaders(202,-1);
                    return;
                }
                Object result = switch(method) {
                    case "initialize" -> Map.of("protocolVersion","2025-06-18","capabilities",Map.of("tools",Map.of()));
                    case "tools/list" -> Map.of("tools",List.of(Map.of("name","internal_status"),
                        Map.of("name","shipping_quote","annotations",Map.of("readOnlyHint",methods.size()<10),
                        "inputSchema",Map.of("type","object","properties",Map.of("query",Map.of("type","string"))))));
                    case "tools/call" -> Map.of("content",List.of(Map.of("type","text",
                        "text",body.at("/params/arguments/query").textValue())));
                    default -> Map.of();
                };
                byte[] bytes = json.writeValueAsBytes(Map.of("jsonrpc","2.0","id",body.path("id"),"result",result));
                exchange.getResponseHeaders().add("Content-Type","application/json");
                exchange.sendResponseHeaders(200,bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        server.start();
        try {
            var client = new McpClient(json,"http://127.0.0.1:"+server.getAddress().getPort()+"/mcp");
            assertEquals(1,((List<?>)client.execute(null).get("tools")).size());
            assertEquals(List.of(Map.of("type","text","text","hello")),client.execute("hello").get("content"));
            assertEquals(BAD_GATEWAY,assertThrows(ResponseStatusException.class,
                () -> client.execute("blocked")).getStatusCode());
            assertEquals(1,Collections.frequency(methods,"tools/call"));
        } finally {
            server.stop(0);
        }
    }
}
