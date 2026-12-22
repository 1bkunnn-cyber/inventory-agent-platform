package org.mms.studio;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.mms.ai.ModelGateway;
import org.mms.flow.FlowService;
import org.mms.security.CurrentUser;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.dao.DuplicateKeyException;
import java.util.*;
import java.util.stream.Collectors;
import java.security.MessageDigest;
import static org.springframework.http.HttpStatus.*;
import org.mms.studio.PlanningLoop.Result;

@RestController
@RequestMapping("/api/flow/studio/{tenant}")
@lombok.RequiredArgsConstructor
public class PlanningController {
    private final CurrentUser user;
    private final FlowService flow;
    private final StudioController studio;
    private final JdbcTemplate db;
    private final ObjectMapper json;
    private final ModelGateway models;

    public record Request(String goal,int maxSteps,String requestKey){}
    private String hash(Object value){
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(value)));}
        catch(Exception e){throw new IllegalStateException(e);}
    }
    private String scope(long t,long actor){
        var member=flow.tenants(actor).stream().filter(m->String.valueOf(t).equals(String.valueOf(m.get("id"))))
            .findFirst().orElseThrow(()->new ResponseStatusException(FORBIDDEN));
        var revisions=db.query("SELECT uid,MAX(revision) FROM fm_definition WHERE tenant_id=? AND category='kb' GROUP BY uid ORDER BY uid",
            (rs,i)->rs.getString(1)+"@"+rs.getInt(2),t);
        return hash(Arrays.asList(member.get("role"),member.get("org"),revisions));
    }
    private Result decode(String raw){
        try{return json.readValue(raw,Result.class);}catch(Exception e){throw new IllegalStateException(e);}
    }

    @GetMapping("/plans")
    public List<Result> history(@PathVariable("tenant") long t){
        long actor=user.id();
        String expected=scope(t,actor);
        var results=db.query("SELECT payload FROM fm_plan WHERE tenant_id=? AND actor=? AND scope_hash=? AND payload IS NOT NULL ORDER BY created_ms DESC LIMIT 20",
            (rs,i)->decode(rs.getString(1)),t,actor,expected);
        revalidate(t,actor,expected);
        return results;
    }

    @PostMapping("/plan")
    public Result plan(@PathVariable("tenant") long t,@RequestBody Request req) throws Exception {
        long actor=user.id();
        String scope=scope(t,actor);
        if(req.requestKey()==null || !req.requestKey().matches("[A-Za-z0-9_.:-]{1,96}") ||
           req.goal()==null || req.goal().isBlank() || req.goal().length()>500 || req.maxSteps()<1 || req.maxSteps()>6)
            throw new ResponseStatusException(BAD_REQUEST,"请检查目标、请求键与步数");
        String fingerprint=hash(req);
        String owner=UUID.randomUUID().toString();
        long now=System.currentTimeMillis();
        try{
            db.update("INSERT INTO fm_plan(tenant_id,actor,request_key,scope_hash,fingerprint,created_ms,owner_id,lease_ms) VALUES(?,?,?,?,?,?,?,?)",
                t,actor,req.requestKey(),scope,fingerprint,now,owner,now+200000);
        }catch(DuplicateKeyException duplicate){
            long deadline=System.nanoTime()+75000000000L;
            while(true){
                var row=db.queryForMap("SELECT scope_hash,fingerprint,payload,lease_ms,owner_id FROM fm_plan WHERE tenant_id=? AND actor=? AND request_key=?",
                    t,actor,req.requestKey());
                if(!scope.equals(row.get("scope_hash")) || !fingerprint.equals(row.get("fingerprint")))
                    throw new ResponseStatusException(CONFLICT,"目标、预算或可见范围发生变化，请更换请求键");
                now=System.currentTimeMillis();
                if(row.get("payload")!=null){
                    revalidate(t,actor,scope);
                    return decode((String)row.get("payload"));
                }
                if(((Number)row.get("lease_ms")).longValue()<=now &&
                    db.update("UPDATE fm_plan SET owner_id=?,lease_ms=? WHERE tenant_id=? AND actor=? AND request_key=? AND payload IS NULL AND owner_id=? AND lease_ms<=?",
                        owner,now+200000,t,actor,req.requestKey(),row.get("owner_id"),now)==1)break;
                if(System.nanoTime()>=deadline)throw new ResponseStatusException(CONFLICT,"正在规划，请稍后重试");
                Thread.sleep(200);
            }
        }
        try{
            Result result=new PlanningLoop(models,actor).run(req.goal(),req.maxSteps(),tool->observe(tool,actor,t,req.goal()));
            revalidate(t,actor,scope);
            if(db.update("UPDATE fm_plan SET payload=? WHERE tenant_id=? AND actor=? AND request_key=? AND owner_id=? AND lease_ms>? AND payload IS NULL",
                json.writeValueAsString(result),t,actor,req.requestKey(),owner,System.currentTimeMillis())!=1)
                throw new ResponseStatusException(CONFLICT,"租约过期，请重试");
            revalidate(t,actor,scope);
            return result;
        }catch(Exception error){
            db.update("UPDATE fm_plan SET lease_ms=0 WHERE tenant_id=? AND actor=? AND request_key=? AND owner_id=? AND payload IS NULL",
                t,actor,req.requestKey(),owner);
            if(error instanceof IllegalArgumentException)throw new ResponseStatusException(BAD_REQUEST,"请检查目标和证据是否含凭据");
            throw error;
        }
    }
    private void revalidate(long t,long actor,String expected){
        if(!scope(t,actor).equals(expected))throw new ResponseStatusException(CONFLICT,"可见范围发生变化");
    }

    private static long free(Map<String,Object> r){
        return ((Number)r.get("total")).longValue()-((Number)r.get("reserved")).longValue();
    }
    private String observe(String tool,long actor,long t,String goal){
        if(tool.equals("policy")){
            var hits=studio.query(t,goal);
            if(hits.isEmpty())return "";
            var hit=hits.getFirst();
            return clip(hit.get("source")+" · "+hit.get("text"));
        }
        if(tool.equals("orders") || tool.equals("overdue")){
            var orders=flow.documents(actor,t);
            if(tool.equals("overdue"))return "逾期单据 "+orders.stream().filter(o->Boolean.TRUE.equals(o.get("overdue"))).count()+" 件";
            return clip("可见单据 "+orders.size()+" 件 "+orders.stream().collect(Collectors.groupingBy(o->String.valueOf(o.get("status")),Collectors.counting())));
        }
        boolean rooms=tool.equals("rooms");
        var rows=flow.resources(actor,t).stream().filter(r->rooms=="ROOM".equals(r.get("kind")))
            .filter(r->!tool.equals("shortages") || free(r)<=0)
            .sorted(Comparator.comparing(r->!goal.contains(String.valueOf(r.get("name"))))).toList();
        String label=rooms?"会议室（需另核时段）":tool.equals("shortages")?"无可用库存":"库存";
        return clip(label+"共 "+rows.size()+" 项 "+rows.stream().limit(6)
            .map(r->r.get("name")+" #"+r.get("id")+(rooms?"":" 可用 "+free(r))).collect(Collectors.joining("，")));
    }
    private static String clip(String s){
        return s.length()>420?s.substring(0,419)+"…":s;
    }
}
