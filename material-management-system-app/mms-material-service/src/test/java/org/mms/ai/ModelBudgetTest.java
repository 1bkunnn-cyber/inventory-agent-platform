package org.mms.ai;

import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.support.TransactionTemplate;
import static org.junit.jupiter.api.Assertions.*;

class ModelBudgetTest {
    @Test void replicasShareOneQuota() throws Exception {
        var ds=new DriverManagerDataSource("jdbc:h2:mem:"+UUID.randomUUID()+";MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000");
        var db=new JdbcTemplate(ds);
        db.execute("create table fm_model_budget(actor bigint primary key, minute_id bigint, spent int)");
        var tx=new TransactionTemplate(new DataSourceTransactionManager(ds));
        class FixedMinute extends ModelBudget {
            FixedMinute(JdbcTemplate template){super(template);}
            @Override long minute(){return 100;}
        }
        var replicas=new ModelBudget[]{new FixedMinute(db),new FixedMinute(db)};
        var accepted=new AtomicInteger();
        try(var pool=Executors.newFixedThreadPool(8)){
            var tasks=new java.util.ArrayList<Future<?>>();
            for(int i=0;i<48;i++){
                var instance=replicas[i%2];
                tasks.add(pool.submit(()->tx.executeWithoutResult(s->{
                    if(instance.reserve(7,10))accepted.incrementAndGet();
                })));
            }
            for(var task:tasks)task.get();
        }
        assertEquals(10,accepted.get());
        assertTrue(replicas[1].reserve(8,10));
        db.update("update fm_model_budget set minute_id=0 where actor=7");
        assertTrue(replicas[0].reserve(7,10));
        assertEquals(1,db.queryForObject("select spent from fm_model_budget where actor=7",Integer.class));
    }
}
