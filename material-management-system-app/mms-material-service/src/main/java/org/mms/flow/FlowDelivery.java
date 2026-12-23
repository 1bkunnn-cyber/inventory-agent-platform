package org.mms.flow;

import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.scheduling.annotation.*;
import org.springframework.stereotype.Component;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

@Component
@EnableScheduling
public class FlowDelivery {
    private static final org.slf4j.Logger LOG=LoggerFactory.getLogger(FlowDelivery.class);
    private final JdbcTemplate db;
    private final TransactionTemplate tx;
    private final MeterRegistry meters;

    public FlowDelivery(JdbcTemplate db,MeterRegistry meters){
        this.db=db;
        this.meters=meters;
        // The poller only touches JDBC. A local savepoint keeps the claim locked during failure accounting.
        tx=new TransactionTemplate(new DataSourceTransactionManager(db.getDataSource()));
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        tx.setTimeout(10);
        for(String result:new String[]{"sent","retry","failed","error"}) counter(result);
    }
    private io.micrometer.core.instrument.Counter counter(String result){
        return meters.counter("flowmind.delivery.attempts","result",result);
    }
    @Scheduled(initialDelay=10000,fixedDelay=3000)
    public void deliver(){
        long start=System.nanoTime();
        for(int i=0;i<50 && System.nanoTime()-start<2_000_000_000L;i++){
            try {
                String outcome=tx.execute(this::next);
                if(outcome==null) break;
                counter(outcome).increment();
            } catch(RuntimeException unavailable){
                // A deadlock/connection loss may invalidate the entire transaction, including its savepoint.
                counter("error").increment();
                LOG.warn("Flow delivery transaction failed, resuming on next poll: {}",unavailable.getClass().getSimpleName());
                break;
            }
        }
    }
    private String next(TransactionStatus status){
        var rows=db.queryForList("""
            select id,attempts from flow_event where status='PENDING' and nextAt<=current_timestamp
            order by nextAt,id limit 1 for update skip locked
            """);
        if(rows.isEmpty()) return null;
        long id=((Number)rows.get(0).get("id")).longValue();
        int attempts=((Number)rows.get(0).get("attempts")).intValue()+1;
        Object savepoint=status.createSavepoint();
        try {
            send(id);
            return "sent";
        } catch(RuntimeException e){
            status.rollbackToSavepoint(savepoint);
            boolean terminal=attempts>=5;
            db.update("""
                update flow_event set status=?,attempts=?,nextAt=timestampadd(second,?,current_timestamp)
                where id=?
                """,terminal?"FAILED":"PENDING",attempts,1<<Math.min(5,attempts),id);
            LOG.warn("Flow event {} attempt {} failed: {}",id,attempts,e.getClass().getSimpleName());
            return terminal?"failed":"retry";
        }
    }
    private void send(long id){
        // A missing/mismatched audit is not a successful delivery, even if no recipient is currently eligible.
        if(db.queryForList("""
            select e.id from flow_event e join flow_audit a
              on a.id=e.id and a.tenantId=e.tenantId and a.documentId=e.documentId
            join flow_doc d on d.id=e.documentId and d.tenantId=e.tenantId where e.id=?
            """,Long.class,id).isEmpty()) throw new IllegalStateException("Inconsistent event reference");
        db.update("""
            insert into flow_inbox(eventId,userId,tenantId)
            select a.id,m.userId,m.tenantId from flow_audit a join flow_doc d on d.id=a.documentId and d.tenantId=a.tenantId
            join flow_member m on m.tenantId=d.tenantId where a.id=? and
            (m.role='ADMIN' or (m.org=d.org and (m.role='MANAGER' or m.userId=d.ownerId or m.userId=d.assigneeId)))
            on duplicate key update eventId=flow_inbox.eventId
            """,id);
        db.update("update flow_event set status='SENT',attempts=attempts+1 where id=?",id);
    }
}
