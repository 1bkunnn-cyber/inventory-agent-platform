package org.mms.flow;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.*;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import org.slf4j.LoggerFactory;

@Component
@EnableScheduling
public class FlowDelivery {
    private final JdbcTemplate db;
    private final TransactionTemplate tx;
    public FlowDelivery(JdbcTemplate db,TransactionTemplate tx){
        this.db=db;
        this.tx=tx;
    }
    @Scheduled(initialDelay=10000,fixedDelay=3000)
    public void deliver(){
        for(long id:db.queryForList("select id from flow_event where status='PENDING' and nextAt<=current_timestamp order by nextAt,id limit 50",Long.class)){
            try {
                tx.executeWithoutResult(s->send(id));
            } catch(RuntimeException e){
                LoggerFactory.getLogger(getClass()).warn("Flow event {} failed",id,e);
                db.update("update flow_event set status=if(attempts>=4,'FAILED','PENDING'),nextAt=timestampadd(second,pow(2,attempts+1),current_timestamp),attempts=attempts+1 where id=? and status='PENDING' and nextAt<=current_timestamp",id);
            }
        }
    }
    private void send(long id){
        if(db.queryForList("select id from flow_event where id=? and status='PENDING' and nextAt<=current_timestamp for update skip locked",id).isEmpty()) return;
        db.update("""
            insert into flow_inbox(eventId,userId,tenantId)
            select a.id,m.userId,m.tenantId from flow_audit a join flow_doc d on d.id=a.documentId
            join flow_member m on m.tenantId=d.tenantId where a.id=? and
            (m.role='ADMIN' or (m.org=d.org and (m.role='MANAGER' or m.userId=d.ownerId or m.userId=d.assigneeId)))
            on duplicate key update eventId=flow_inbox.eventId
            """,id);
        db.update("update flow_event set status='SENT',attempts=attempts+1 where id=?",id);
    }
}
