package org.mms.studio;

import org.mms.flow.FlowService;
import org.mms.security.CurrentUser;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/api/flow/studio/{tenant}/teams")
@lombok.RequiredArgsConstructor
public class TeamController {
    private final CurrentUser user;
    private final StudioController studio;
    private final FlowService flow;
    private final TeamExperts experts;
    private final TeamRuntime runtime;
    private final TeamQueue queue;
    private final TeamRegistry registry;
    private final JdbcTemplate db;

    static long positive(Map<String,Object> data,String key,long max){
        String s=String.valueOf(data.get(key));
        if(!s.matches("[1-9][0-9]{0,15}") || Long.parseLong(s)>max)
            throw new ResponseStatusException(BAD_REQUEST,key);
        return Long.parseLong(s);
    }

    @GetMapping("/capabilities")
    public List<TeamExperts.Capability> capabilities(@PathVariable("tenant") long t){
        studio.scope(t,user.id());
        var catalog=new ArrayList<>(TeamExperts.catalog());
        registry.list(t).stream().filter(r->Boolean.TRUE.equals(r.get("active")))
            .map(TeamRegistry::capability).forEach(catalog::add);
        return catalog;
    }

    @GetMapping("/registry")
    public List<Map<String,Object>> registry(@PathVariable("tenant") long t){
        studio.scope(t,user.id());
        return registry.list(t);
    }

    @PostMapping("/registry")
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Map<String,Object> publish(@PathVariable("tenant") long t,@RequestBody Map<String,Object> body){
        long actor=user.id();
        experts.requireAdmin(t,actor);
        return registry.publish(t,actor,body);
    }

    @PostMapping("/registry/{tool}/{version}/disable")
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Map<String,Object> disable(@PathVariable("tenant") long t,@PathVariable("tool") String tool,
                                      @PathVariable("version") int version){
        long actor=user.id();
        experts.requireAdmin(t,actor);
        return registry.disable(t,actor,tool,version);
    }

    @GetMapping("/queue")
    public Map<String,Number> queue(@PathVariable("tenant") long t){
        studio.scope(t,user.id());
        return queue.snapshot(t);
    }

    @ExceptionHandler(TeamQueue.Full.class)
    public org.springframework.http.ResponseEntity<Map<String,String>> full(){
        return org.springframework.http.ResponseEntity.status(TOO_MANY_REQUESTS)
            .header("Retry-After","1").body(Map.of("code","TEAM_QUEUE_FULL"));
    }

    @PostMapping
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Map<String,Object> start(@PathVariable("tenant") long t,@RequestBody Map<String,Object> body){
        long actor=user.id();
        String scope=studio.scope(t,actor);
        if(!(body.get("requestKey") instanceof String key && key.matches("[!-~]{1,96}")
             && body.get("goal") instanceof String goal && !goal.isBlank() && goal.length()<=500))
            throw new ResponseStatusException(BAD_REQUEST);
        var input=new TreeMap<String,Object>();
        input.put("goal",goal.strip());
        String scenario=TeamExperts.scenario(body);
        if(!scenario.equals("PURCHASE"))input.put("scenario",scenario);
        if(body.containsKey("requires") || body.containsKey("adminOnly"))throw new ResponseStatusException(BAD_REQUEST);
        var objectives=body.containsKey("tool") || body.containsKey("version")
            ? registry.snapshot(t,actor,key,body,input).requires() : TeamExperts.objectives(input);
        if(objectives.contains("audit") || objectives.contains("ledger"))experts.requireAdmin(t,actor);
        if(!objectives.equals(List.of("backlog"))){
            long resource=positive(body,"resourceId",9007199254740991L);
            input.put("resourceId",resource);
            if(db.queryForList("SELECT id FROM flow_resource WHERE tenantId=? AND id=? AND kind='STOCK'",t,resource).isEmpty())
                throw new ResponseStatusException(NOT_FOUND);
        }
        if(scenario.equals("PURCHASE")){
            input.put("quantity",positive(body,"quantity",1000000000));
            input.put("unitPriceCents",positive(body,"unitPriceCents",1000000000));
            input.put("budgetCents",positive(body,"budgetCents",9007199254740991L));
        }
        String id=UUID.randomUUID().toString(), payload=runtime.encode(input);
        queue.serialize(t);
        db.update("""
            INSERT INTO fm_team(uid,tenant_id,actor,request_key,visibility,input_json,status,created_ms,deadline)
            VALUES(?,?,?,?,?,?,'RUNNING',?,NOW(6)+INTERVAL 180 SECOND) ON DUPLICATE KEY UPDATE uid=uid
            """,id,t,actor,key,scope,payload,System.currentTimeMillis());
        var saved=db.queryForMap("SELECT uid,input_json,visibility FROM fm_team WHERE tenant_id=? AND actor=? AND request_key=?",t,actor,key);
        if(!scope.equals(saved.get("visibility")) || !payload.equals(saved.get("input_json")))
            throw new ResponseStatusException(CONFLICT);
        if(id.equals(saved.get("uid"))){
            queue.checkInserted(t);
            runtime.add(id,0,Map.of("id","planner","tool","planner","after",List.of()),true);
            runtime.send(id,"user","planner","GOAL",goal);
        }
        return view(saved.get("uid").toString());
    }

    @GetMapping
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public List<Map<String,Object>> history(@PathVariable("tenant") long t){
        long actor=user.id();
        String scope=studio.scope(t,actor);
        return db.queryForList("""
            SELECT uid FROM fm_team WHERE tenant_id=? AND actor=? AND BINARY visibility=?
            ORDER BY created_ms DESC,uid LIMIT 20
            """,String.class,t,actor,scope).stream().map(this::view).toList();
    }

    private Map<String,Object> owned(long t,String id,boolean lock){
        long actor=user.id();
        String scope=studio.scope(t,actor);
        return db.queryForList("SELECT * FROM fm_team WHERE uid=? AND tenant_id=? AND actor=?"+
            (lock?" FOR UPDATE":""),id,t,actor).stream().filter(r->scope.equals(r.get("visibility")))
            .findFirst().orElseThrow(()->new ResponseStatusException(NOT_FOUND));
    }

    @GetMapping("/{id}")
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Map<String,Object> detail(@PathVariable("tenant") long t,@PathVariable("id") String id){
        return view(owned(t,id,false).get("uid").toString());
    }

    private Map<String,Object> view(String id){
        var row=db.queryForMap("SELECT * FROM fm_team WHERE uid=?",id);
        var data=runtime.decode(row.get("input_json"));
        data.put("id",id);
        data.putIfAbsent("scenario","PURCHASE");
        data.put("createdMs",row.get("created_ms"));
        for(String k:List.of("status","tokens","replans"))data.put(k,row.get(k));
        if(row.get("draft_json")!=null)data.put("draft",runtime.decode(row.get("draft_json")));
        if(row.get("order_id")!=null)data.put("orderId",row.get("order_id"));
        data.put("tasks",db.query("SELECT * FROM fm_team_task WHERE team_id=? ORDER BY position_no",(r,i)->{
            var task=runtime.decode(r.getString("node_json"));
            task.put("status",r.getString("status"));
            task.put("attempt",r.getInt("epoch"));
            task.put("worker",r.getString("owner_id"));
            task.put("error",r.getString("failure"));
            if(r.getString("result_json")!=null)task.put("result",runtime.decode(r.getString("result_json")));
            return task;
        },id));
        data.put("messages",db.queryForList("""
            SELECT seq,sender AS `from`,recipient AS `to`,kind AS type,body AS text,created_ms AS createdMs
            FROM fm_team_message WHERE team_id=? ORDER BY seq
            """,id));
        return data;
    }

    @PostMapping("/{id}/{action:confirm|cancel}")
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Map<String,Object> finish(@PathVariable("tenant") long t,@PathVariable("id") String id,
                                     @PathVariable("action") String action){
        var row=owned(t,id,true);
        id=row.get("uid").toString();
        boolean confirm=action.equals("confirm");
        String status=confirm?"CONFIRMED":"CANCELLED";
        if(status.equals(row.get("status")))return view(id);
        if(!"WAITING_CONFIRMATION".equals(row.get("status")) &&
            (confirm || !"RUNNING".equals(row.get("status"))))throw new ResponseStatusException(CONFLICT);
        if(confirm){
            var input=runtime.decode(row.get("input_json"));
            var draft=runtime.decode(row.get("draft_json"));
            if(!TeamRuntime.safe(input,draft))throw new ResponseStatusException(CONFLICT);
            db.queryForList("SELECT id FROM flow_resource WHERE tenantId=? AND id=? FOR UPDATE",t,input.get("resourceId"));
            experts.validate(t,user.id(),input,draft);
            draft.put("requestId","team-"+id);
            var order=flow.create(user.id(),t,draft);
            db.update("UPDATE fm_team SET status=?,order_id=? WHERE uid=?",status,order.get("id"),id);
            runtime.send(id,"user","flow",status,"已提交采购单 "+order.get("id"));
        }else runtime.stop(id,status,"用户取消");
        return view(id);
    }
}
