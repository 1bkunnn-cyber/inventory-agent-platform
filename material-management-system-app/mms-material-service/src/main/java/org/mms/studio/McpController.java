package org.mms.studio;

import java.util.*;
import java.util.function.Supplier;
import org.mms.security.CurrentUser;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/api/flow/studio/{tenant}/mcp")
@lombok.RequiredArgsConstructor
public class McpController {
    private final CurrentUser user;
    private final TeamExperts experts;
    private final McpClient client;
    private final JdbcTemplate db;

    record State(boolean enabled,long revision,int failures,long until) {
        boolean open() { return until > System.currentTimeMillis(); }
    }

    private State state(long tenant,String service) {
        return db.query("SELECT enabled,revision,failures,open_until FROM fm_mcp_route_access WHERE tenant_id=? AND service=?",
            (rs,i) -> new State(rs.getBoolean(1),rs.getLong(2),rs.getInt(3),rs.getLong(4)),tenant,service)
            .stream().findFirst().orElse(new State(false,0,0,0));
    }

    private Map<String,Object> status(long tenant,McpClient.Route route) {
        var state = state(tenant,route.service);
        return Map.of("service",route.service,"tools",route.tools,
            "configured",route.configured(),"enabled",state.enabled(),
            "failures",state.failures(),"circuitOpen",state.open());
    }

    @GetMapping
    public Map<String,Object> get(@PathVariable("tenant") long tenant) {
        experts.requireAdmin(tenant,user.id());
        return status(tenant,client.service("carrier"));
    }

    @GetMapping("/services")
    public List<Map<String,Object>> services(@PathVariable("tenant") long tenant) {
        experts.requireAdmin(tenant,user.id());
        return client.services().stream().map(route -> status(tenant,route)).toList();
    }

    @GetMapping("/audit")
    public List<Map<String,Object>> audit(@PathVariable("tenant") long tenant) {
        experts.requireAdmin(tenant,user.id());
        return db.queryForList("SELECT id,service,actor,operation,outcome,created_ms FROM fm_mcp_route_audit WHERE tenant_id=? ORDER BY id DESC LIMIT 50",tenant);
    }

    private void recordEvent(long tenant,long actor,String service,String operation,String outcome) {
        db.update("INSERT INTO fm_mcp_route_audit(tenant_id,service,actor,operation,outcome,created_ms) VALUES(?,?,?,?,?,?)",
            tenant,service,actor,operation,outcome,System.currentTimeMillis());
    }

    private Map<String,Object> audited(long tenant,McpClient.Route route,String operation,Supplier<Map<String,Object>> action) {
        long actor = user.id();
        String service = route==null ? "?" : route.service;
        try {
            experts.requireAdmin(tenant,actor);
            if (route==null) throw new ResponseStatusException(FORBIDDEN);
            var result = action.get();
            recordEvent(tenant,actor,service,operation,"OK");
            return result;
        } catch (ResponseStatusException e) {
            recordEvent(tenant,actor,service,operation,org.springframework.http.HttpStatus.valueOf(e.getStatusCode().value()).name());
            throw e;
        }
    }

    @PostMapping("/{action:enable|disable}")
    @Transactional(noRollbackFor=ResponseStatusException.class)
    public Map<String,Object> toggle(@PathVariable("tenant") long tenant,@PathVariable("action") String action) {
        return toggle(tenant,"carrier",action);
    }

    @PostMapping("/services/{service}/{action:enable|disable}")
    @Transactional(noRollbackFor=ResponseStatusException.class)
    public Map<String,Object> toggle(@PathVariable("tenant") long tenant,@PathVariable("service") String service,
                                     @PathVariable("action") String action) {
        var route = client.service(service);
        boolean enable = "enable".equals(action);
        return audited(tenant,route,enable?"ENABLE":"DISABLE",() -> {
            if (enable && !route.configured()) throw new ResponseStatusException(SERVICE_UNAVAILABLE);
            db.update("""
                INSERT INTO fm_mcp_route_access(tenant_id,service,enabled) VALUES(?,?,?)
                ON DUPLICATE KEY UPDATE revision=revision+1,enabled=?,failures=0,open_until=0
                """,tenant,service,enable,enable);
            return status(tenant,route);
        });
    }

    @PostMapping("/discover")
    public Map<String,Object> discover(@PathVariable("tenant") long tenant) {
        return discover(tenant,"carrier");
    }

    @PostMapping("/services/{service}/discover")
    public Map<String,Object> discover(@PathVariable("tenant") long tenant,@PathVariable("service") String service) {
        var route = client.service(service);
        return audited(tenant,route,"DISCOVER",() -> execute(tenant,route,null,null));
    }

    @PostMapping("/call")
    public Map<String,Object> call(@PathVariable("tenant") long tenant,@RequestBody Map<String,Object> body) {
        String name = body.get("name") instanceof String tool ? tool : "";
        var route = client.forTool(name);
        return audited(tenant,route,"CALL",() -> {
            if (body.size()!=2 || !(body.get("arguments") instanceof Map<?,?> args) || args.size()!=1
                || !(args.get("query") instanceof String query) || query.isBlank() || query.length()>256)
                throw new ResponseStatusException(BAD_REQUEST);
            return execute(tenant,route,name,query.strip());
        });
    }

    private Map<String,Object> execute(long tenant,McpClient.Route route,String name,String query) {
        var state = state(tenant,route.service);
        if (!state.enabled()) throw new ResponseStatusException(FORBIDDEN);
        if (state.open()) throw new ResponseStatusException(SERVICE_UNAVAILABLE);
        Map<String,Object> result;
        try {
            result = client.execute(route,name,query);
        } catch (ResponseStatusException e) {
            // Ignore completions from a previous authorization revision.
            if (e.getStatusCode().equals(BAD_GATEWAY) || e.getStatusCode().equals(GATEWAY_TIMEOUT))
                db.update("""
                    UPDATE fm_mcp_route_access SET open_until=IF(failures>=2,?,0),failures=LEAST(3,failures+1)
                    WHERE tenant_id=? AND service=? AND revision=?
                    """,System.currentTimeMillis()+30000,tenant,route.service,state.revision());
            throw e;
        }
        db.update("UPDATE fm_mcp_route_access SET failures=0,open_until=0 WHERE tenant_id=? AND service=? AND revision=?",
            tenant,route.service,state.revision());
        return result;
    }
}
