package org.mms.studio;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@Component
class McpClient {
    static final String TOOL = "shipping_quote";
    private static final String VERSION = "2025-06-18";
    private final ObjectMapper json;
    private final Map<String,Route> routes = new LinkedHashMap<>();
    private final Map<String,Route> byTool = new HashMap<>();

    static final class Route {
        final String service;
        final List<String> tools;
        private final URI endpoint;
        private final String token;

        Route(String service, List<String> tools, String address, String token) {
            if (!service.matches("[a-z][a-z0-9_-]{0,47}") || tools.isEmpty()
                    || !token.matches("[!-~]*"))
                throw new IllegalArgumentException("Invalid MCP service configuration");
            this.service = service;
            this.tools = List.copyOf(tools);
            this.token = token;
            try {
                endpoint = address.isBlank() ? null : URI.create(address);
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("Invalid MCP endpoint for " + service);
            }
            if (endpoint != null && (!Set.of("http","https").contains(String.valueOf(endpoint.getScheme()))
                    || endpoint.getHost()==null || endpoint.getRawUserInfo()!=null || endpoint.getFragment()!=null))
                throw new IllegalArgumentException("Invalid MCP endpoint for " + service);
        }

        boolean configured() { return endpoint != null; }
    }
    private final HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
        .connectTimeout(Duration.ofSeconds(2)).followRedirects(HttpClient.Redirect.NEVER).build();

    private final io.micrometer.core.instrument.MeterRegistry meters;

    McpClient(ObjectMapper json, Environment env, io.micrometer.core.instrument.MeterRegistry meters) {
        this.meters = meters;
        this.json = json;
        register(new Route("carrier",List.of(TOOL),env.getProperty("FLOW_MCP_ENDPOINT",""),
            env.getProperty("FLOW_MCP_TOKEN","")));
        register(new Route("warehouse",List.of("stock_lookup"),env.getProperty("FLOW_MCP_WAREHOUSE_ENDPOINT",""),
            env.getProperty("FLOW_MCP_WAREHOUSE_TOKEN","")));
        var extra = env.getProperty("FLOW_MCP_ROUTES_JSON","");
        if (extra.isBlank()) return;
        try {
            var entries = json.reader().with(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .readTree(extra);
            if (!entries.isArray()) throw new IllegalArgumentException();
            for (var entry : entries) {
                var tools = new ArrayList<String>();
                if (!entry.path("tools").isArray()) throw new IllegalArgumentException();
                for (var name : entry.path("tools")) tools.add(name.textValue());
                register(new Route(entry.path("service").textValue(),tools,entry.path("endpoint").textValue(),
                    entry.has("token") ? entry.get("token").textValue() : ""));
            }
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid FLOW_MCP_ROUTES_JSON or duplicate service/tool");
        }
    }

    private void register(Route route) {
        if (routes.putIfAbsent(route.service,route)!=null) throw new IllegalArgumentException();
        for (var name : route.tools)
            if (!name.matches("[a-zA-Z0-9_.-]{1,128}") || byTool.putIfAbsent(name,route)!=null)
                throw new IllegalArgumentException();
    }

    Collection<Route> services() { return Collections.unmodifiableCollection(routes.values()); }
    Route service(String name) { return routes.get(name); }
    Route forTool(String name) { return byTool.get(name); }

    // One deadline includes discovery and reading response bodies, even on chunked connections.
    Map<String,Object> execute(Route route,String name,String query) {
        if (query!=null && !route.tools.contains(name)) throw new ResponseStatusException(FORBIDDEN);
        if (!route.configured()) throw new ResponseStatusException(SERVICE_UNAVAILABLE);
        long started = System.nanoTime();
        String outcome = "error";
        try {
            var result = invoke(route,name,query);
            outcome = Boolean.TRUE.equals(result.get("isError")) ? "tool_error" : "success";
            return result;
        } catch (ResponseStatusException e) {
            if (GATEWAY_TIMEOUT.equals(e.getStatusCode())) outcome = "timeout";
            throw e;
        } finally {
            meters.timer("flowmind.mcp.request","service",route.service,
                "operation",query==null?"discover":"call","outcome",outcome)
                .record(System.nanoTime()-started,TimeUnit.NANOSECONDS);
        }
    }

    private Map<String,Object> invoke(Route route,String name,String query) {
        var task = new FutureTask<>(() -> new Session(route).run(name,query));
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
        private final Route route;
        private String session;

        Session(Route route) { this.route = route; }

        JsonNode post(int id, String method, Object params) throws Exception {
            var body = json.createObjectNode().put("jsonrpc","2.0").put("method",method);
            if (id!=0) body.put("id",id);
            if (params!=null) body.set("params",json.valueToTree(params));
            var request = HttpRequest.newBuilder(route.endpoint).timeout(Duration.ofSeconds(3))
                .header("Content-Type","application/json")
                .header("Accept","application/json, text/event-stream")
                .POST(HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(body)));
            if (!route.token.isEmpty()) request.header("Authorization","Bearer "+route.token);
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

        Map<String,Object> run(String name,String query) throws Exception {
            var init = post(1,"initialize",Map.of("protocolVersion",VERSION,"capabilities",Map.of(),
                "clientInfo",Map.of("name","FlowMind","version","1.0")));
            check(VERSION.equals(init.path("protocolVersion").textValue())
                && init.path("capabilities").path("tools").isObject());
            post(0,"notifications/initialized",null);
            var tools = post(2,"tools/list",Map.of()).path("tools");
            check(tools.isArray());
            var catalog = new ArrayList<Map<String,Object>>();
            var seen = new HashSet<String>();
            for (var tool : tools) {
                String advertised = tool.path("name").textValue();
                if (advertised==null || !route.tools.contains(advertised)) continue;
                var hint = tool.path("annotations").path("readOnlyHint");
                var schema = tool.path("inputSchema");
                check(seen.add(advertised) && hint.isBoolean() && hint.booleanValue()
                    && "object".equals(schema.path("type").textValue())
                    && "string".equals(schema.path("properties").path("query").path("type").textValue()));
                catalog.add(Map.of("name",advertised,"description",tool.path("description").asText(""),
                    "annotations",Map.of("readOnlyHint",true),"inputSchema",schema));
            }
            if (query==null) return Map.of("tools",catalog);
            check(seen.contains(name));
            var result = post(3,"tools/call",Map.of("name",name,"arguments",Map.of("query",query)));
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
