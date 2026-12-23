package org.mms.studio;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;

@Component
@lombok.RequiredArgsConstructor
public class StudioQueue {
    private final JdbcTemplate db;
    private final io.micrometer.core.instrument.MeterRegistry meters;
    private final String owner=UUID.randomUUID().toString();

    private void fenced(){
        meters.counter("flowmind.worker.fenced","queue","studio").increment();
    }

    record Job(String id,long tenant,long actor,String payload,String input,String checkpoint,long epoch,String worker){}

    @Transactional
    public void enqueue(String id,long tenant,long actor,String key,String hash,String payload,String input){
        db.update("INSERT INTO fm_execution(uid,tenant_id,actor,request_key,fingerprint,payload,created_ms) VALUES(?,?,?,?,?,?,?)",
            id,tenant,actor,key,hash,payload,System.currentTimeMillis());
        db.update("INSERT INTO fm_worker_job(uid,input_json,checkpoint_json) VALUES(?,?,'{}')",id,input);
    }

    @Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public Job claim(){
        var ids=db.queryForList("""
            SELECT uid FROM fm_worker_job WHERE ready_at<=CURRENT_TIMESTAMP(6)
            ORDER BY ready_at,uid LIMIT 1 FOR UPDATE SKIP LOCKED
            """,String.class);
        if(ids.isEmpty())return null;
        String id=ids.getFirst();
        db.update("""
            UPDATE fm_worker_job SET epoch=epoch+1,owner_id=?,ready_at=CURRENT_TIMESTAMP(6)+INTERVAL 45 SECOND
            WHERE uid=?
            """,owner,id);
        return db.queryForObject("""
            SELECT tenant_id,actor,payload,input_json,checkpoint_json,epoch
            FROM fm_execution JOIN fm_worker_job USING(uid) WHERE uid=?
            """,(r,i)->new Job(id,r.getLong(1),r.getLong(2),r.getString(3),r.getString(4),r.getString(5),r.getLong(6),owner),id);
    }

    boolean renew(Job job){
        return db.update("""
            UPDATE fm_worker_job SET ready_at=CURRENT_TIMESTAMP(6)+INTERVAL 45 SECOND
            WHERE uid=? AND owner_id=? AND epoch=? AND ready_at>CURRENT_TIMESTAMP(6)
            """,job.id(),owner,job.epoch())==1;
    }

    enum Outcome { PROGRESS, DONE }
    static final int MAX_ATTEMPTS=3;

    // The CAS locks the lease until the matching execution payload has committed.
    @Transactional
    public boolean save(Job job,String payload,String checkpoint,Outcome outcome){
        String command=switch(outcome){
            case DONE -> "DELETE FROM fm_worker_job";
            case PROGRESS -> "UPDATE fm_worker_job SET ready_at=CURRENT_TIMESTAMP(6)+INTERVAL 45 SECOND";
        };
        if(db.update(command+" WHERE uid=? AND owner_id=? AND epoch=? AND ready_at>CURRENT_TIMESTAMP(6)",
                job.id(),owner,job.epoch())!=1){fenced();return false;}
        if(outcome==Outcome.PROGRESS)
            db.update("UPDATE fm_worker_job SET checkpoint_json=? WHERE uid=?",checkpoint,job.id());
        db.update("UPDATE fm_execution SET payload=? WHERE uid=?",payload,job.id());
        return true;
    }

    // Patch only the committed payload. In-memory steps may belong to a failed wave.
    @Transactional
    public void fail(Job job,String code,String message,boolean transientFailure){
        long attempt=Math.min(job.epoch(),MAX_ATTEMPTS);
        int delay=transientFailure && attempt<MAX_ATTEMPTS ? 1 << (int)attempt : 0;
        String command=delay==0 ? "DELETE FROM fm_worker_job" :
            "UPDATE fm_worker_job SET owner_id=NULL,ready_at=CURRENT_TIMESTAMP(6)+INTERVAL "+delay+" SECOND";
        if(db.update(command+" WHERE uid=? AND owner_id=? AND epoch=? AND ready_at>CURRENT_TIMESTAMP(6)",
                job.id(),owner,job.epoch())!=1){fenced();return;}
        db.update("""
            UPDATE fm_execution SET payload=JSON_SET(payload,'$.status',?,'$.attempt',?,'$.maxAttempts',?,
              '$.lastFailure',JSON_OBJECT('code',?,'message',?,'attempt',?,'retryDelaySeconds',?))
            WHERE uid=?
            """,delay==0?"FAILED":"QUEUED",attempt,MAX_ATTEMPTS,code,message,attempt,delay,job.id());
    }
}
