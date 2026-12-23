package org.mms.studio;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;

@Service
@lombok.RequiredArgsConstructor
public class TeamRuntime {
    private final ObjectMapper json;
    private final JdbcTemplate db;
    private final StudioController studio;
    private final TeamQueue queue;
    private final String owner=UUID.randomUUID().toString();
    record Job(String id,long tenant,long actor,String scope,Map<String,Object> input,String node,
               Map<String,Object> spec,int attempt,Map<String,Map<String,Object>> results){}

    String encode(Object data){
        try{return json.writeValueAsString(data);}
        catch(Exception e){throw new IllegalStateException(e);}
    }
    Map<String,Object> decode(Object data){
        try{return json.readValue(data.toString(),new TypeReference<>(){});}
        catch(Exception e){throw new IllegalStateException(e);}
    }
    void send(String id,String from,String to,String kind,String text){
        db.update("INSERT INTO fm_team_message(team_id,sender,recipient,kind,body,created_ms) VALUES(?,?,?,?,?,?)",
            id,from,to,kind,text,System.currentTimeMillis());
    }
    void add(String id,int pos,Map<String,Object> node,boolean ready){
        db.update("INSERT INTO fm_team_task(team_id,node_id,position_no,node_json,status) VALUES(?,?,?,?,?)",
            id,node.get("id"),pos,encode(node),ready?"READY":"BLOCKED");
    }
    void stop(String id,String status,String reason){
        db.update("UPDATE fm_team SET status=? WHERE uid=?",status,id);
        db.update("""
            UPDATE fm_team_task SET status='CANCELLED' WHERE team_id=? AND status IN ('BLOCKED','READY','RUNNING')
            """,id);
        send(id,"scheduler","user",status,reason);
    }
    static boolean safe(Map<String,Object> input,Map<String,Object> draft){
        if(!TeamExperts.scenario(input).equals("PURCHASE"))return false;
        long qty=((Number)draft.get("quantity")).longValue();
        return "PURCHASE".equals(draft.get("type")) && input.get("resourceId").equals(draft.get("resourceId"))
            && qty>0 && qty<=((Number)input.get("quantity")).longValue()
            && qty<=((Number)input.get("budgetCents")).longValue()/((Number)input.get("unitPriceCents")).longValue();
    }
    @SuppressWarnings("unchecked")
    private List<String> dependencies(Map<String,Object> node){
        return (List<String>)node.get("after");
    }
    // All lifecycle transitions lock the parent first. No lock spans an expert call.
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Job claim(){
        var team=queue.next();
        if(team==null)return null;
        String id=team.get("uid").toString();
        if("Y".equals(team.get("expired"))){
            stop(id,"FAILED","超出 180 秒执行预算");
            return null;
        }
        var candidates=db.queryForList("""
            SELECT * FROM fm_team_task WHERE team_id=? AND status IN ('READY','RUNNING')
            AND ready_at<=NOW(6) ORDER BY ready_at,position_no LIMIT 1 FOR UPDATE
            """,id);
        // A heartbeat may have renewed the lease since the candidate scan.
        if(candidates.isEmpty())return null;
        var node=candidates.getFirst();
        String key=node.get("node_id").toString();
        int attempt=((Number)node.get("epoch")).intValue()+1;
        if(attempt>3){
            db.update("UPDATE fm_team_task SET status='FAILED',failure='LEASE_EXPIRED' WHERE team_id=? AND node_id=?",id,key);
            stop(id,"FAILED","租约过期，尝试次数耗尽");
            return null;
        }
        db.update("""
            UPDATE fm_team_task SET status='RUNNING',epoch=?,owner_id=?,ready_at=NOW(6)+INTERVAL 45 SECOND
            WHERE team_id=? AND node_id=?
            """,attempt,owner,id,key);
        send(id,"scheduler",key,"RUNNING".equals(node.get("status"))?"TAKEOVER":"CLAIM","第 "+attempt+" 次执行 · "+owner);
        var spec=decode(node.get("node_json"));
        var results=new LinkedHashMap<String,Map<String,Object>>();
        for(String dep:dependencies(spec))
            results.put(dep,decode(db.queryForObject("""
                SELECT result_json FROM fm_team_task WHERE team_id=? AND node_id=? AND status='COMPLETED'
                """,String.class,id,dep)));
        return new Job(id,((Number)team.get("tenant_id")).longValue(),((Number)team.get("actor")).longValue(),
            team.get("visibility").toString(),decode(team.get("input_json")),key,spec,attempt,results);
    }

    boolean allowed(Job job){
        try{return job.scope.equals(studio.scope(job.tenant,job.actor));}
        catch(ResponseStatusException denied){return false;}
    }
    private static final String LEASE="""
         WHERE team_id=? AND node_id=? AND status='RUNNING' AND owner_id=? AND epoch=? AND ready_at>NOW(6)
        """;
    boolean renew(Job j){
        return db.update("UPDATE fm_team_task SET ready_at=NOW(6)+INTERVAL 45 SECOND"+LEASE,
            j.id,j.node,owner,j.attempt)==1;
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public void complete(Job j,Map<String,Object> result,String failure,boolean retryable){
        var teams=db.queryForList("SELECT tokens,replans FROM fm_team WHERE uid=? AND status='RUNNING' FOR UPDATE",j.id);
        if(teams.isEmpty()){queue.fenced();return;}
        var team=teams.getFirst();
        if(!allowed(j)){
            failure="SCOPE_CHANGED";
            retryable=false;
        }
        boolean retry=retryable && j.attempt<3;
        String next=failure==null?"COMPLETED":retry?"READY":"FAILED";
        // Check the deadline before publishing any late result, including to task history.
        if(db.queryForList("SELECT uid FROM fm_team WHERE uid=? AND deadline>NOW(6)",j.id).isEmpty()){
            // A stale attempt must never terminate its successor, even on timeout.
            if(db.queryForList("SELECT node_id FROM fm_team_task"+LEASE+" FOR UPDATE",
                    j.id,j.node,owner,j.attempt).isEmpty()){
                queue.fenced();
                return;
            }
            stop(j.id,"FAILED","超出 180 秒执行预算");
            return;
        }
        if(db.update("""
            UPDATE fm_team_task SET status=?,result_json=?,failure=?,ready_at=TIMESTAMPADD(SECOND,?,NOW(6))
            """+LEASE,next,failure==null?encode(result):null,failure,1<<j.attempt,j.id,j.node,owner,j.attempt)!=1){
            queue.fenced();
            return;
        }
        if(failure!=null){
            send(j.id,j.node,"scheduler",retry?"RETRY":"FAILED",failure);
            if(!retry)stop(j.id,"FAILED",failure);
            return;
        }
        long tokens=((Number)team.get("tokens")).longValue()+((Number)result.getOrDefault("tokens",0)).longValue();
        db.update("UPDATE fm_team SET tokens=? WHERE uid=?",tokens,j.id);
        send(j.id,j.node,"scheduler","RESULT",result.get("summary").toString());
        if(tokens>24000){
            stop(j.id,"NEEDS_REVIEW","超出 24000 token 预算");
            return;
        }
        if(j.node.equals("planner")){
            expand(j,result.get("plan"));
        }else if("review".equals(j.spec.get("tool"))){
            if(result.containsKey("replan") && ((Number)team.get("replans")).intValue()==0){
                db.update("UPDATE fm_team SET replans=1 WHERE uid=?",j.id);
                send(j.id,j.node,"planner","REPLAN","补充核验，保留已完成证据");
                expand(j,result.get("replan"));
            }else if(!TeamExperts.scenario(j.input).equals("PURCHASE")){
                stop(j.id,Boolean.FALSE.equals(result.get("reviewRequired")) && !result.containsKey("draft")
                    ?"COMPLETED":"NEEDS_REVIEW",result.get("summary").toString());
            }else if(Boolean.FALSE.equals(result.get("reviewRequired")) && result.containsKey("draft")
                     && safe(j.input,decode(encode(result.get("draft"))))){
                db.update("UPDATE fm_team SET status='WAITING_CONFIRMATION',draft_json=? WHERE uid=?",
                    encode(result.get("draft")),j.id);
                send(j.id,j.node,"user","DRAFT","等待人工确认采购申请");
            }else stop(j.id,"NEEDS_REVIEW",result.get("summary").toString());
        }
        release(j.id);
    }

    private void expand(Job j,Object raw){
        List<Map<String,Object>> nodes=json.convertValue(raw,new TypeReference<>(){});
        var done=new HashSet<>(db.queryForList("SELECT node_id FROM fm_team_task WHERE team_id=? AND status='COMPLETED'",String.class,j.id));
        if(nodes.isEmpty() || done.size()+nodes.size()>13 || !"review".equals(nodes.getLast().get("tool")))
            throw new IllegalArgumentException("Invalid plan size or terminal");
        for(var node:nodes){
            var key=node.get("id").toString();
            if(!done.containsAll(dependencies(node)) || !done.add(key))throw new IllegalArgumentException("Invalid plan dependency");
            add(j.id,done.size()-1,node,false);
            send(j.id,j.node,key,"ASSIGN","前置任务："+String.join("、",dependencies(node)));
        }
    }

    private void release(String id){
        var done=new LinkedHashMap<String,Map<String,Object>>();
        for(var row:db.queryForList("SELECT * FROM fm_team_task WHERE team_id=? ORDER BY position_no",id)){
            String key=row.get("node_id").toString();
            if("COMPLETED".equals(row.get("status")))done.put(key,decode(row.get("result_json")));
            if(!"BLOCKED".equals(row.get("status")))continue;
            var deps=dependencies(decode(row.get("node_json")));
            if(done.keySet().containsAll(deps)){
                for(String dep:deps)send(id,dep,key,"EVIDENCE",done.get(dep).get("summary").toString());
                db.update("UPDATE fm_team_task SET status='READY',ready_at=NOW(6) WHERE team_id=? AND node_id=?",id,key);
            }
        }
    }
}
