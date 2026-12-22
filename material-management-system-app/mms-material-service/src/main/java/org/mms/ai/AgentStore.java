package org.mms.ai;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import java.time.Instant;
import java.util.*;
import static org.mms.ai.AgentTools.Actor;
import static org.springframework.http.HttpStatus.*;

@Component
class AgentStore {
    static class Run {
        public String id = UUID.randomUUID().toString(), conversationId, message, status = "RUNNING", answer = "";
        public String mode = "offline", model = "rules-v1", createdAt = Instant.now().toString();
        public String promptVersion = "inventory-tools-v1";
        public java.math.BigDecimal estimatedUsd;
        public String parentRunId;
        public boolean forceModel;
        public int attempt=1;
        public List<Attempt> attempts=new ArrayList<>();
        public Map<String,Object> initialContext=Map.of();
        public int tokens;
        public long durationMs;
        public Long applicationId;
        public List<Step> steps = new ArrayList<>();
        public Map<String,Object> draft;
    }
    record Step(String name, Map<String,Object> args, String answer, List<Map<String,Object>> evidence,
                long durationMs,String status,int attempt) {}
    record Attempt(int attempt,String status,List<Step> steps,String model,int tokens,long durationMs,String answer) {}
    static class Entry {
        final Run run;
        final Actor actor;
        final Map<String,Object> context;
        int version;
        Entry(Run run, Actor actor, Map<String,Object> context, int version) {
            this.run=run;
            this.actor=actor;
            this.context=context;
            this.version=version;
        }
    }

    private final JdbcTemplate db;
    private final ObjectMapper json;
    AgentStore(JdbcTemplate db, ObjectMapper json) {
        this.db=db;
        this.json=json;
    }
    private String encode(Object value) {
        try { return json.writeValueAsString(value); }
        catch (JsonProcessingException e) { throw new IllegalStateException(e); }
    }
    private <T> T decode(String value, Class<T> type) {
        try { return json.readValue(value,type); }
        catch (JsonProcessingException e) { throw new IllegalStateException(e); }
    }
    void check(Actor actor) {
        String role=db.queryForObject("SELECT role FROM users WHERE id=?",String.class,actor.id());
        if (actor.manager() != "MANAGER".equals(role)) throw new ResponseStatusException(FORBIDDEN);
    }
    Entry create(Actor actor,String message,String conversation) {
        return create(actor,message,conversation,null,false);
    }
    Entry create(Actor actor,String message,String conversation,String parent,boolean force) {
        Run r=new Run();
        r.forceModel=force;
        if(parent!=null) {
            var entry=get(actor,parent,false);
            if(conversation!=null && !entry.run.conversationId.equals(conversation)) throw new ResponseStatusException(NOT_FOUND);
            conversation=entry.run.conversationId;
        }
        r.message=message;
        Map<String,Object> context=new HashMap<>();
        if (conversation==null || conversation.isBlank()) r.conversationId=UUID.randomUUID().toString();
        else {
            var previous=db.queryForList("""
                    SELECT id FROM ai_runs WHERE actor_id=? AND manager_scope=? AND conversation_id=?
                    ORDER BY created_ms DESC,id DESC LIMIT 1
                    """,String.class,actor.id(),actor.manager(),conversation);
            if(previous.isEmpty()) throw new ResponseStatusException(NOT_FOUND);
            r.parentRunId=parent==null ? previous.getFirst() : parent;
            var source=get(actor,r.parentRunId,false);
            if(!Set.of("COMPLETED","WAITING_CONFIRMATION","CONFIRMED").contains(source.run.status))
                throw new ResponseStatusException(CONFLICT);
            context.putAll(source.context);
            r.initialContext=Map.copyOf(context);
            r.conversationId=conversation;
        }
        long now=System.currentTimeMillis();
        db.update("""
                INSERT INTO ai_runs(id,actor_id,manager_scope,conversation_id,version,state,snapshot,context_json,created_ms,touched_ms)
                VALUES(?,?,?,?,0,?,?,?,?,?)
                """,r.id,actor.id(),actor.manager(),r.conversationId,r.status,encode(r),encode(context),now,now);
        return new Entry(r,actor,context,0);
    }

    Entry get(Actor actor,String id,boolean lock) {
        var entries=db.query("""
                SELECT snapshot,context_json,version,touched_ms FROM ai_runs
                WHERE id=? AND actor_id=? AND manager_scope=?
                """ + (lock ? " FOR UPDATE" : ""), (rs,n)->{
            Run r=decode(rs.getString(1),Run.class);
            if ("RUNNING".equals(r.status) && System.currentTimeMillis()-rs.getLong(4)>30000) {
                r.status="FAILED";
                r.answer="执行超时或服务中断，请恢复任务。";
            }
            return new Entry(r,actor,decode(rs.getString(2),Map.class),rs.getInt(3));
        },id,actor.id(),actor.manager());
        var e=entries.stream().findFirst().orElseThrow(()->new ResponseStatusException(NOT_FOUND));
        if ("FAILED".equals(e.run.status) && !lock)
            e.version+=db.update("UPDATE ai_runs SET state='FAILED',snapshot=?,version=version+1 WHERE id=? AND version=? AND state='RUNNING'",
                    encode(e.run),id,e.version);
        return e;
    }
    List<Run> history(Actor actor) {
        return db.query("""
                SELECT snapshot,touched_ms FROM ai_runs WHERE actor_id=? AND manager_scope=?
                ORDER BY created_ms DESC LIMIT 50
                """,(rs,n)->{
            Run r=decode(rs.getString(1),Run.class);
            if ("RUNNING".equals(r.status) && System.currentTimeMillis()-rs.getLong(2)>30000) {
                r.status="FAILED";
                r.answer="执行超时或服务中断，请恢复任务。";
            }
            return r;
        },actor.id(),actor.manager());
    }
    boolean save(Entry e) {
        int changed=db.update("""
                UPDATE ai_runs SET state=?,snapshot=?,context_json=?,version=version+1,touched_ms=?
                WHERE id=? AND version=? AND actor_id=? AND manager_scope=?
                """,e.run.status,encode(e.run),encode(e.context),System.currentTimeMillis(),
                e.run.id,e.version,e.actor.id(),e.actor.manager());
        if (changed==1) e.version++;
        return changed==1;
    }
}
