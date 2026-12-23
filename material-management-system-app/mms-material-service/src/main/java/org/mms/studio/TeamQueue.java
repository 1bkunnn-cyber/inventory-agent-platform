package org.mms.studio;

import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import java.util.*;

@Component
final class TeamQueue {
    static final class Full extends RuntimeException {}
    private final JdbcTemplate db;
    private final MeterRegistry meters;
    private final int limit;

    TeamQueue(JdbcTemplate db, MeterRegistry meters, @Value("${studio.team.queue-limit:64}") int limit){
        if(limit<1)throw new IllegalArgumentException("studio.team.queue-limit must be positive");
        this.db=db;
        this.meters=meters;
        this.limit=limit;
    }

    private long running(long tenant){
        return db.queryForObject("SELECT COUNT(*) FROM fm_team WHERE tenant_id=? AND status='RUNNING'",Long.class,tenant);
    }

    Map<String,Number> snapshot(long tenant){
        return Map.of("running",running(tenant),"limit",limit);
    }

    // The upsert takes an exclusive per-tenant lock until start() commits.
    void serialize(long tenant){
        db.update("INSERT INTO fm_team_admission(tenant_id) VALUES(?) ON DUPLICATE KEY UPDATE tenant_id=tenant_id",tenant);
    }

    // Includes our uncommitted insert. A replay never consumes another slot.
    void checkInserted(long tenant){
        if(running(tenant)>limit){
            meters.counter("flowmind.team.rejected").increment();
            throw new Full();
        }
    }

    // Serialized only during claim(). Avoid locking every row in the filesort.
    Map<String,Object> next(){
        var cursor=db.queryForList("SELECT last_tenant FROM fm_team_cursor WHERE singleton=1 FOR UPDATE SKIP LOCKED",Long.class);
        if(cursor.isEmpty())return null;
        var ids=db.queryForList("""
            SELECT t.uid,t.tenant_id FROM fm_team t WHERE t.status='RUNNING' AND
              (t.deadline<=NOW(6) OR EXISTS (SELECT 1 FROM fm_team_task n WHERE n.team_id=t.uid
              AND n.status IN ('READY','RUNNING') AND n.ready_at<=NOW(6)))
            ORDER BY (t.tenant_id<=?),t.tenant_id,t.deadline,t.uid LIMIT 1
            """,cursor.getFirst());
        if(ids.isEmpty())return null;
        // Advance even when the parent is busy so one lock cannot stall other tenants.
        db.update("UPDATE fm_team_cursor SET last_tenant=? WHERE singleton=1",ids.getFirst().get("tenant_id"));
        var rows=db.queryForList("""
            SELECT *,IF(deadline<=NOW(6),'Y','N') AS expired FROM fm_team
            WHERE uid=? AND status='RUNNING' FOR UPDATE SKIP LOCKED
            """,ids.getFirst().get("uid"));
        if(rows.isEmpty())return null;
        return rows.getFirst();
    }
}
