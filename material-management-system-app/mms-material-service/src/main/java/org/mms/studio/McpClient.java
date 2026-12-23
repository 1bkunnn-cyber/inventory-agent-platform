package org.mms.studio;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@Component
class McpClient {
    static final String TOOL = "shipping_quote";
    private static final String VERSION = "2025-06-18";
    private final ObjectMapper json;
    private final URI endpoint;
    private final HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
        .connectTimeout(Duration.ofSeconds(2)).followRedirects(HttpClient.Redirect.NEVER).build();

    McpClient(ObjectMapper json, @Value("${FLOW_MCP_ENDPOINT:}") String address) {
        this.json = json;
        endpoint = address.isBlank() ? null : URI.create(address);
        if (endpoint != null && (!Set.of("http","https").contains(String.valueOf(endpoint.getScheme()))
                || endpoint.getHost()==null || endpoint.getRawUserInfo()!=null || endpoint.getFragment()!=null))
            throw new IllegalArgumentException("Invalid FLOW_MCP_ENDPOINT");
    }

    boolean configured() { return endpoint != null; }

    // One deadline includes discovery and reading response bodies, even on chunked connections.
    Map<String,Object> execute(String query) {
        if (!configured()) throw new ResponseStatusException(SERVICE_UNAVAILABLE);
        var task = new FutureTask<>(() -> new Session().run(query));
        Thread.startVirtualThread(task);
        try {
            return task.get(3, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ResponseStatusException(SERVICE_UNAVAILABLE);
        } catch (TimeoutException e) {
            throw new ResponseStatusException(GATEWAY_TIMEOUT);
        } catch (ExecutionException e) {
            throw new ResponseStatusException(e.getCause() instanceof HttpTimeoutException
                ? GATEWAY_TIMEOUT : BAD_GATEWAY);
        } finally {
            task.cancel(true);
        }
    }

    private static void check(boolean valid) throws IOException {
        if (!valid) throw new IOException("Invalid MCP response");
    }

    private class Session {
        private String session;

        JsonNode post(int id, String method, Object params) throws Exception {
            var body = json.createObjectNode().put("jsonrpc","2.0").put("method",method);
            if (id!=0) body.put("id",id);
            if (params!=null) body.set("params",json.valueToTree(params));
            var request = HttpRequest.newBuilder(endpoint).timeout(Duration.ofSeconds(3))
                .header("Content-Type","application/json")
                .header("Accept","application/json, text/event-stream")
                .POST(HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(body)));
            if (id!=1) request.header("MCP-Protocol-Version",VERSION);
            if (session!=null) request.header("Mcp-Session-Id",session);
            var response = http.send(request.build(),HttpResponse.BodyHandlers.ofInputStream());
            try (var stream = response.body()) {
                if (id==0) {
                    check(response.statusCode()==202);
                    return null;
                }
                check(response.statusCode()==200 && response.headers().firstValue("Content-Type")
                    .orElse("").split(";",2)[0].trim().equalsIgnoreCase("application/json"));
                if (id==1) {
                    session = response.headers().firstValue("Mcp-Session-Id").orElse(null);
                    check(session==null || session.matches("[!-~]{1,256}"));
                }
                byte[] bytes = stream.readNBytes(65537);
                check(bytes.length<=65536);
                var reply = json.readTree(bytes);
                check(reply!=null && "2.0".equals(reply.path("jsonrpc").textValue())
                    && reply.path("id").isInt() && reply.path("id").intValue()==id
                    && !reply.has("error") && reply.path("result").isObject());
                return reply.get("result");
            }
        }

        Map<String,Object> run(String query) throws Exception {
            var init = post(1,"initialize",Map.of("protocolVersion",VERSION,"capabilities",Map.of(),
                "clientInfo",Map.of("name","FlowMind","version","1.0")));
            check(VERSION.equals(init.path("protocolVersion").textValue())
                && init.path("capabilities").path("tools").isObject());
            post(0,"notifications/initialized",null);
            var tools = post(2,"tools/list",Map.of()).path("tools");
            check(tools.isArray());
            var catalog = new ArrayList<Map<String,Object>>();
            for (var tool : tools) {
                if (!TOOL.equals(tool.path("name").textValue())) continue;
                var hint = tool.path("annotations").path("readOnlyHint");
                var schema = tool.path("inputSchema");
                check(catalog.isEmpty() && hint.isBoolean() && hint.booleanValue()
                    && "object".equals(schema.path("type").textValue())
                    && "string".equals(schema.path("properties").path("query").path("type").textValue()));
                catalog.add(Map.of("name",TOOL,"description",tool.path("description").asText(""),
                    "annotations",Map.of("readOnlyHint",true),"inputSchema",schema));
            }
            if (query==null) return Map.of("tools",catalog);
            check(!catalog.isEmpty());
            var result = post(3,"tools/call",Map.of("name",TOOL,"arguments",Map.of("query",query)));
            var content = result.path("content");
            check((!result.has("isError") || result.path("isError").isBoolean() && !result.get("isError").booleanValue())
                && content.isArray() && !content.isEmpty());
            var texts = new ArrayList<Map<String,String>>();
            for (var item : content) {
                check("text".equals(item.path("type").textValue()) && item.path("text").isTextual());
                texts.add(Map.of("type","text","text",item.get("text").textValue()));
            }
            return Map.of("content",texts,"isError",false);
        }
    }
}
