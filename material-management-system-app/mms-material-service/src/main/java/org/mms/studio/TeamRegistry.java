package org.mms.studio;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@Service
@lombok.RequiredArgsConstructor
class TeamRegistry {
    private final JdbcTemplate db;
    private final TeamRuntime runtime;
    private static final Set<String> ALLOWED=Set.of("inventory","inbound","consumption","ledger","audit","backlog");

    static String name(Object raw){
        if(raw instanceof String s && s.matches("custom_[a-z][a-z0-9_]{0,23}"))return s;
        throw new ResponseStatusException(BAD_REQUEST,"工具名称无效");
    }
    static TeamExperts.Capability capability(Map<String,Object> data){
        String tool=name(data.get("tool"));
        if(!(data.get("requires") instanceof List<?> items) || items.isEmpty() || items.size()>ALLOWED.size())
            throw new ResponseStatusException(BAD_REQUEST,"请选择只读工具");
        var deps=new ArrayList<String>();
        for(Object item:items){
            if(!(item instanceof String s) || !ALLOWED.contains(s) || deps.contains(s))
                throw new ResponseStatusException(BAD_REQUEST,"无效或重复的工具");
            deps.add(s);
        }
        return new TeamExperts.Capability(tool,List.copyOf(deps),deps.contains("audit") || deps.contains("ledger"));
    }

    // READ_COMMITTED transactions serialize even the first publication.
    private void lock(long tenant){
        db.queryForObject("SELECT id FROM flow_tenant WHERE id=? FOR UPDATE",Long.class,tenant);
    }
    private static final String SELECT="""
        SELECT d.payload, (offdef.uid IS NULL AND d.revision=latest.ver) AS enabled
        FROM fm_definition d
        JOIN (SELECT uid,MAX(revision) AS ver FROM fm_definition
              WHERE tenant_id=? AND category='team_tool' GROUP BY uid) latest ON latest.uid=d.uid
        LEFT JOIN fm_definition offdef ON offdef.tenant_id=d.tenant_id AND offdef.category='team_off'
            AND offdef.uid=d.uid AND offdef.revision=d.revision
        WHERE d.tenant_id=? AND d.category='team_tool'
        """;
    private List<Map<String,Object>> query(String filter,Object... params){
        return db.query(SELECT+filter+" ORDER BY d.uid,d.revision DESC",(rs,i)->{
            var row=runtime.decode(rs.getString(1));
            row.put("active",rs.getBoolean(2));
            return row;
        },params);
    }
    List<Map<String,Object>> list(long tenant){
        return query("",tenant,tenant);
    }
    private Map<String,Object> load(long tenant,String tool,int version){
        lock(tenant);
        return query(" AND d.uid=? AND d.revision=?",tenant,tenant,tool,version)
            .stream().findFirst().orElseThrow(()->new ResponseStatusException(NOT_FOUND));
    }
    Map<String,Object> publish(long tenant,long actor,Map<String,Object> body){
        if(!body.keySet().equals(Set.of("tool","requires")))throw new ResponseStatusException(BAD_REQUEST);
        var c=capability(body);
        lock(tenant);
        int version=db.queryForObject("""
            SELECT COALESCE(MAX(revision),0)+1 FROM fm_definition
            WHERE tenant_id=? AND category='team_tool' AND uid=?
            """,Integer.class,tenant,c.tool());
        Map<String,Object> definition=Map.of("tool",c.tool(),"requires",c.requires(),"adminOnly",c.adminOnly(),
            "version",version,"active",true);
        db.update("INSERT INTO fm_definition(tenant_id,category,uid,revision,payload,author) VALUES(?,'team_tool',?,?,?,?)",
            tenant,c.tool(),version,runtime.encode(definition),actor);
        return definition;
    }
    Map<String,Object> disable(long tenant,long actor,String tool,int version){
        var row=load(tenant,name(tool),version);
        if(!Boolean.TRUE.equals(row.get("active")))throw new ResponseStatusException(CONFLICT);
        db.update("INSERT INTO fm_definition(tenant_id,category,uid,revision,payload,author) VALUES(?,'team_off',?,?,'{}',?)",
            tenant,tool,version,actor);
        row.put("active",false);
        return row;
    }
    TeamExperts.Capability snapshot(long tenant,long actor,String key,Map<String,Object> body,Map<String,Object> input){
        if(!"DISCOVERY".equals(input.get("scenario")))throw new ResponseStatusException(BAD_REQUEST);
        var row=load(tenant,name(body.get("tool")),(int)TeamController.positive(body,"version",Integer.MAX_VALUE));
        // Controller still checks exact payload and visibility before returning a replay.
        if(!Boolean.TRUE.equals(row.remove("active")) && db.queryForList(
            "SELECT uid FROM fm_team WHERE tenant_id=? AND actor=? AND request_key=?",tenant,actor,key).isEmpty())
            throw new ResponseStatusException(CONFLICT,"该版本已失效");
        var c=capability(row);
        input.putAll(row);
        return c;
    }
}
