package org.mms.ai;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** A provider attempt is charged even if the caller times out or rolls back. */
@Component
public class ModelBudget {
    private final JdbcTemplate db;

    public ModelBudget(JdbcTemplate db) { this.db=db; }

    long minute(){
        return db.queryForObject("select floor(unix_timestamp()/60)", Long.class);
    }

    @Transactional(propagation=Propagation.REQUIRES_NEW)
    public boolean reserve(long actor,int limit) {
        if(limit<=0)return false;
        db.update("insert into fm_model_budget(actor,minute_id,spent) values(?,0,0) on duplicate key update actor=?", actor,actor);
        long minute=minute();
        return db.update("""
            update fm_model_budget set spent=case when minute_id=? then spent+1 else 1 end, minute_id=?
            where actor=? and (minute_id<>? or spent<?)
            """,minute,minute,actor,minute,limit)==1;
    }
}
