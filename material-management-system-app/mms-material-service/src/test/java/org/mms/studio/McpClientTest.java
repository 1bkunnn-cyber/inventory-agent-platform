package org.mms.studio;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.*;
import org.springframework.mock.env.MockEnvironment;
import org.mms.security.CurrentUser;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.http.HttpStatus.*;

class McpClientTest {
    final io.micrometer.core.instrument.simple.SimpleMeterRegistry meters =
        new io.micrometer.core.instrument.simple.SimpleMeterRegistry();
    @Test void rejectsUnknownToolsExtraArgumentsAndDisabledAccess() {
        var user = mock(CurrentUser.class);
        when(user.id()).thenReturn(10L);
        var experts = mock(TeamExperts.class);
        var client = new McpClient(new ObjectMapper(),new MockEnvironment(),meters);
        var api = new McpController(user,experts,client,mock(JdbcTemplate.class));
        assertEquals(FORBIDDEN,assertThrows(ResponseStatusException.class,
            () -> api.call(5,Map.of("name","internal_status"))).getStatusCode());
        assertEquals(BAD_REQUEST,assertThrows(ResponseStatusException.class,
            () -> api.call(5,Map.of("name",McpClient.TOOL,"arguments",Map.of("query","x","url","x")))).getStatusCode());
        assertEquals(FORBIDDEN,assertThrows(ResponseStatusException.class,
            () -> api.discover(5)).getStatusCode());
        verify(experts,times(3)).requireAdmin(5,10);
    }

    @Test void registersExtraToolsAndRejectsAmbiguousRouting() {
        var env = new MockEnvironment().withProperty("FLOW_MCP_ROUTES_JSON","""
            [{"service":"tracking","tools":["lookup","eta"],"endpoint":"https://example.org/mcp","token":"secret"}]
            """);
        var client = new McpClient(new ObjectMapper(),env,meters);
        assertSame(client.service("tracking"),client.forTool("lookup"));
        assertSame(client.forTool("eta"),client.forTool("lookup"));
        assertSame(client.service("warehouse"),client.forTool("stock_lookup"));
        assertEquals(FORBIDDEN,assertThrows(ResponseStatusException.class,
            () -> client.execute(client.service("tracking"),"stock_lookup","x")).getStatusCode());
        env.setProperty("FLOW_MCP_ROUTES_JSON","""
            [{"service":"other","tools":["stock_lookup"],"endpoint":"https://example.org/mcp"}]
            """);
        assertThrows(IllegalArgumentException.class,() -> new McpClient(new ObjectMapper(),env,meters));
    }

    @Test void negotiatesSessionAndRejectsChangedReadOnlyHint() throws Exception {
        var json = new ObjectMapper();
        var methods = new CopyOnWriteArrayList<String>();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/mcp",exchange -> {
            try (exchange) {
                boolean warehouse = exchange.getRequestURI().getPath().endsWith("/warehouse");
                String auth = warehouse ? "Bearer warehouse-key" : "Bearer carrier-key";
                if (!auth.equals(exchange.getRequestHeaders().getFirst("Authorization"))) {
                    exchange.sendResponseHeaders(401,-1);
                    return;
                }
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
                        Map.of("name",warehouse?"stock_lookup":"shipping_quote","annotations",Map.of("readOnlyHint",warehouse || methods.size()<10),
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
            String url = "http://127.0.0.1:"+server.getAddress().getPort()+"/mcp";
            var client = new McpClient(json,new MockEnvironment()
                .withProperty("FLOW_MCP_ENDPOINT",url).withProperty("FLOW_MCP_TOKEN","carrier-key")
                .withProperty("FLOW_MCP_WAREHOUSE_ENDPOINT",url+"/warehouse")
                .withProperty("FLOW_MCP_WAREHOUSE_TOKEN","warehouse-key"),meters);
            var carrier = client.service("carrier");
            assertEquals(1,((List<?>)client.execute(carrier,null,null).get("tools")).size());
            assertEquals(List.of(Map.of("type","text","text","hello")),client.execute(carrier,McpClient.TOOL,"hello").get("content"));
            assertEquals(BAD_GATEWAY,assertThrows(ResponseStatusException.class,
                () -> client.execute(carrier,McpClient.TOOL,"blocked")).getStatusCode());
            assertEquals(1,Collections.frequency(methods,"tools/call"));
            assertEquals(false,client.execute(client.forTool("stock_lookup"),"stock_lookup","x").get("isError"));
            assertEquals(4,meters.get("flowmind.mcp.request").timers().size());
            for(String outcome : List.of("error","success"))
                assertEquals(1,meters.get("flowmind.mcp.request")
                    .tags("service","carrier","operation","call","outcome",outcome).timer().count());
        } finally {
            server.stop(0);
        }
    }
}
