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

    private State state(long tenant) {
        return db.query("SELECT enabled,revision,failures,open_until FROM fm_mcp_access WHERE tenant_id=?",
            (rs,i) -> new State(rs.getBoolean(1),rs.getLong(2),rs.getInt(3),rs.getLong(4)),tenant)
            .stream().findFirst().orElse(new State(false,0,0,0));
    }

    private Map<String,Object> status(long tenant) {
        var state = state(tenant);
        return Map.of("configured",client.configured(),"enabled",state.enabled(),
            "failures",state.failures(),"circuitOpen",state.open());
    }

    @GetMapping
    public Map<String,Object> get(@PathVariable("tenant") long tenant) {
        experts.requireAdmin(tenant,user.id());
        return status(tenant);
    }

    @GetMapping("/audit")
    public List<Map<String,Object>> audit(@PathVariable("tenant") long tenant) {
        experts.requireAdmin(tenant,user.id());
        return db.queryForList("SELECT id,actor,operation,outcome,created_ms FROM fm_mcp_audit WHERE tenant_id=? ORDER BY id DESC LIMIT 50",tenant);
    }

    private void recordEvent(long tenant,long actor,String operation,String outcome) {
        db.update("INSERT INTO fm_mcp_audit(tenant_id,actor,operation,outcome,created_ms) VALUES(?,?,?,?,?)",
            tenant,actor,operation,outcome,System.currentTimeMillis());
    }

    private Map<String,Object> audited(long tenant,String operation,Supplier<Map<String,Object>> action) {
        long actor = user.id();
        try {
            experts.requireAdmin(tenant,actor);
            var result = action.get();
            recordEvent(tenant,actor,operation,"OK");
            return result;
        } catch (ResponseStatusException e) {
            recordEvent(tenant,actor,operation,org.springframework.http.HttpStatus.valueOf(e.getStatusCode().value()).name());
            throw e;
        }
    }

    @PostMapping("/{action:enable|disable}")
    @Transactional(noRollbackFor=ResponseStatusException.class)
    public Map<String,Object> toggle(@PathVariable("tenant") long tenant,@PathVariable("action") String action) {
        boolean enable = "enable".equals(action);
        return audited(tenant,enable?"ENABLE":"DISABLE",() -> {
            if (enable && !client.configured()) throw new ResponseStatusException(SERVICE_UNAVAILABLE);
            db.update("""
                INSERT INTO fm_mcp_access(tenant_id,enabled) VALUES(?,?)
                ON DUPLICATE KEY UPDATE revision=revision+1,enabled=?,failures=0,open_until=0
                """,tenant,enable,enable);
            return status(tenant);
        });
    }

    @PostMapping("/discover")
    public Map<String,Object> discover(@PathVariable("tenant") long tenant) {
        return audited(tenant,"DISCOVER",() -> execute(tenant,null));
    }

    @PostMapping("/call")
    public Map<String,Object> call(@PathVariable("tenant") long tenant,@RequestBody Map<String,Object> body) {
        return audited(tenant,"CALL",() -> {
            if (!McpClient.TOOL.equals(body.get("name"))) throw new ResponseStatusException(FORBIDDEN);
            if (body.size()!=2 || !(body.get("arguments") instanceof Map<?,?> args) || args.size()!=1
                || !(args.get("query") instanceof String query) || query.isBlank() || query.length()>256)
                throw new ResponseStatusException(BAD_REQUEST);
            return execute(tenant,query.strip());
        });
    }

    private Map<String,Object> execute(long tenant,String query) {
        var state = state(tenant);
        if (!state.enabled()) throw new ResponseStatusException(FORBIDDEN);
        if (state.open()) throw new ResponseStatusException(SERVICE_UNAVAILABLE);
        Map<String,Object> result;
        try {
            result = client.execute(query);
        } catch (ResponseStatusException e) {
            // Ignore completions from a previous authorization revision.
            if (e.getStatusCode().equals(BAD_GATEWAY) || e.getStatusCode().equals(GATEWAY_TIMEOUT))
                db.update("""
                    UPDATE fm_mcp_access SET open_until=IF(failures>=2,?,0),failures=LEAST(3,failures+1)
                    WHERE tenant_id=? AND revision=?
                    """,System.currentTimeMillis()+30000,tenant,state.revision());
            throw e;
        }
        db.update("UPDATE fm_mcp_access SET failures=0,open_until=0 WHERE tenant_id=? AND revision=?",
            tenant,state.revision());
        return result;
    }
}
