package org.mms.flow;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.*;
import org.springframework.transaction.support.*;
import org.springframework.dao.PessimisticLockingFailureException;
import java.util.concurrent.ThreadLocalRandom;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

import java.time.LocalDateTime;
import java.util.*;

@Service
public class FlowService {
    private final JdbcTemplate db;
    private static final ObjectMapper JSON = new ObjectMapper();
    private final TransactionTemplate writes;
    public FlowService(JdbcTemplate db,PlatformTransactionManager manager) {
        this.db=db;
        writes=new TransactionTemplate(manager);
        writes.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    // H2 has no FOR SHARE. The production datasource uses MySQL 8.
    private String sharedLock() {
        return db.execute((org.springframework.jdbc.core.ConnectionCallback<String>) c ->
            "H2".equals(c.getMetaData().getDatabaseProductName())?"":" for share");
    }

    private static void valid(boolean ok,String reason) {
        if (!ok) throw new ResponseStatusException(BAD_REQUEST,reason);
    }
    private static void require(boolean ok) {
        if (!ok) throw new ResponseStatusException(FORBIDDEN,"无权操作");
    }
    private static void check(boolean ok,String reason) {
        if (!ok) throw new ResponseStatusException(CONFLICT,reason);
    }
    private static String field(Map<String,Object> b,String key,int max) {
        Object value=b.get(key);
        if (value==null && key.equals("note")) return "";
        valid(value instanceof String,"缺少 "+key);
        String s=value.toString().strip();
        valid(s.length()<=max && (!s.isEmpty() || key.equals("note")),key+" 格式错误");
        return s;
    }
    private static long number(Map<String,Object> b,String key,long min,long max) {
        try {
            long n=Long.parseLong(String.valueOf(b.get(key)));
            valid(n>=min && n<=max,key+" 超出范围");
            return n;
        } catch (NumberFormatException e) { throw new ResponseStatusException(BAD_REQUEST,key+" 需要整数"); }
    }
    private static LocalDateTime date(Map<String,Object> b,String key) {
        try {
            var d=LocalDateTime.parse(field(b,key,32));
            valid(d.getYear()<=9999 && d.getNano()==0,"时间精度为秒");
            return d;
        } catch(java.time.DateTimeException e) { throw new ResponseStatusException(BAD_REQUEST,"时间格式错误"); }
    }
    private long insert(String sql,Object... values) {
        var key=new GeneratedKeyHolder();
        db.update(c->{
            var ps=c.prepareStatement(sql,new String[]{"id"});
            for(int i=0;i<values.length;i++) ps.setObject(i+1,values[i]);
            return ps;
        },key);
        return key.getKey().longValue();
    }
    private Map<String,Object> one(String sql,Object... args) {
        var rows=db.queryForList(sql,args);
        if(rows.isEmpty()) throw new ResponseStatusException(NOT_FOUND,"记录不存在");
        return rows.get(0);
    }
    private record Actor(long id,long tenant,String org,String role) {
        boolean admin(){return role.equals("ADMIN");}
        boolean manages(){return admin() || role.equals("MANAGER");}
    }
    private Actor actor(long u,long t,boolean write) {
        var rows=db.queryForList("select org,role from flow_member where tenantId=? and userId=?"+(write?sharedLock():""),t,u);
        require(!rows.isEmpty());
        return new Actor(u,t,(String)rows.get(0).get("org"),(String)rows.get(0).get("role"));
    }
    @Transactional
    public List<Map<String,Object>> tenants(long u) {
        return db.queryForList("select id,name,role,org,userId from flow_tenant join flow_member on tenantId=id where userId=? order by id",u);
    }
    @Transactional
    public Map<String,Object> tenant(long u,Map<String,Object> b) {
        String name=field(b,"name",100);
        long t=insert("insert into flow_tenant(name,creator) values(?,?)",name,u);
        db.update("insert into flow_member values(?,?,'ADMIN','总部')",t,u);
        return Map.of("id",t,"name",name,"role","ADMIN","org","总部","userId",u);
    }
    @Transactional
    public List<Map<String,Object>> members(long u,long t) {
        var a=actor(u,t,false);
        return db.queryForList("select userId,role,org from flow_member where tenantId=? and (? or org=?) order by userId",t,a.admin(),a.org);
    }
    @Transactional
    public Map<String,Object> member(long u,long t,Map<String,Object> b) {
        require(actor(u,t,true).admin());
        long id=number(b,"userId",1,Long.MAX_VALUE);
        require(id!=u);
        one("select id from users where id=?",id);
        String role=field(b,"role",16),org=field(b,"org",100);
        valid(Set.of("ADMIN","MANAGER","MEMBER").contains(role),"未知角色");
        db.update("insert into flow_member values(?,?,?,?) on duplicate key update role=?,org=?",t,id,role,org,role,org);
        return Map.of("userId",id,"role",role,"org",org);
    }
    @Transactional
    public List<Map<String,Object>> resources(long u,long t) {
        actor(u,t,false);
        return db.queryForList("select * from flow_resource where tenantId=? order by id",t);
    }
    @Transactional
    public Map<String,Object> resource(long u,long t,Map<String,Object> b) {
        require(actor(u,t,true).manages());
        String kind=field(b,"kind",16);
        valid(Set.of("ROOM","STOCK").contains(kind),"未知资源类型");
        long total=kind.equals("ROOM")?1:number(b,"total",0,1000000000);
        long id=insert("insert into flow_resource(tenantId,name,kind,total) values(?,?,?,?)",t,field(b,"name",100),kind,total);
        if(kind.equals("STOCK"))
            db.update("insert into flow_balance(tenantId,resourceId,opening) values(?,?,?)",t,id,total);
        return one("select * from flow_resource where tenantId=? and id=?",t,id);
    }
    @Transactional(readOnly=true, isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public Map<String,Object> ledger(long u,long t,long resource,long before) {
        require(actor(u,t,false).admin());
        var row=one("""
            select r.id,r.name,r.total,r.reserved,b.opening,
              b.opening+coalesce((select sum(delta) from flow_movement where tenantId=r.tenantId and resourceId=r.id),0) expected,
              coalesce((select sum(quantity) from flow_doc where tenantId=r.tenantId and resourceId=r.id
                and type='STOCK' and status in ('PENDING','APPROVED')),0) expectedReserved
            from flow_resource r join flow_balance b on b.tenantId=r.tenantId and b.resourceId=r.id
            where r.tenantId=? and r.id=?
            """,t,resource);
        var entries=db.queryForList("""
            select documentId,actorId,delta,postedAt from flow_movement
            where tenantId=? and resourceId=? and documentId<? order by documentId desc limit 50
            """,t,resource,before);
        return Map.of("balance",row,"entries",entries);
    }
    private static final String DOC="select *,case when dueAt<current_timestamp and status in ('PENDING','APPROVED','ASSIGNED') then 1 else 0 end overdue from flow_doc where tenantId=?";
    private static Map<String,Object> format(Map<String,Object> d) {
        d.put("overdue",((Number)d.get("overdue")).intValue()!=0);
        for(String k:List.of("startAt","endAt","dueAt","createdAt"))
            if(d.get(k) instanceof java.sql.Timestamp ts) d.put(k,ts.toLocalDateTime());
        return d;
    }
    @Transactional
    public List<Map<String,Object>> documents(long u,long t) {
        var a=actor(u,t,false);
        return db.queryForList(DOC+" and (? or (org=? and (? or ownerId=? or assigneeId=?))) order by id desc",
            t,a.admin(),a.org,a.manages(),u,u).stream().map(FlowService::format).toList();
    }
    private Map<String,Object> doc(Actor a,long id) {
        var d=one(DOC+" and id=?",a.tenant,id);
        require(a.admin() || a.org.equals(d.get("org")) && (a.manages() || Objects.equals(a.id,d.get("ownerId")) || Objects.equals(a.id,d.get("assigneeId"))));
        return format(d);
    }
    @Transactional
    public List<Map<String,Object>> audit(long u,long t,long id) {
        doc(actor(u,t,false),id);
        return db.queryForList("select actorId,action,note,createdAt,version from flow_audit where tenantId=? and documentId=? order by version",t,id);
    }
    public Map<String,Object> create(long u,long t,Map<String,Object> b) {
        return command(u,t,null,b);
    }
    public Map<String,Object> act(long u,long t,long id,Map<String,Object> b) {
        return command(u,t,id,b);
    }
    private Map<String,Object> command(long u,long t,Long target,Map<String,Object> b) {
        // Studio owns its outer transaction. Never retry only part of that transaction.
        if(TransactionSynchronizationManager.isActualTransactionActive())
            return execute(actor(u,t,true),target,b);
        for(int attempt=0;;attempt++){
            try {
                return writes.execute(s->execute(actor(u,t,true),target,b));
            } catch(PessimisticLockingFailureException e){
                if(attempt>=2) throw new ResponseStatusException(CONFLICT,"资源繁忙，请使用原请求重试",e);
                try { Thread.sleep(ThreadLocalRandom.current().nextLong(10,50)*(attempt+1)); }
                catch(InterruptedException ex){
                    Thread.currentThread().interrupt();
                    throw new ResponseStatusException(SERVICE_UNAVAILABLE,"操作中断",ex);
                }
            }
        }
    }
    private Map<String,Object> execute(Actor a,Long target,Map<String,Object> b) {
        String key=field(b,"requestId",128),note=field(b,"note",1000);
        String payload;
        try {payload=target+"/"+JSON.writeValueAsString(new TreeMap<>(b));}
        catch(Exception ex){throw new ResponseStatusException(BAD_REQUEST,"参数错误");}
        valid(payload.length()<12000,"请求过大");
        db.update("insert into flow_command(tenantId,actorId,requestId) values(?,?,?) on duplicate key update tenantId=?",a.tenant,a.id,key,a.tenant);
        var prior=db.queryForList("select documentId,payload from flow_audit where tenantId=? and actorId=? and requestId=? for update",a.tenant,a.id,key);
        if(!prior.isEmpty()){
            check(payload.equals(prior.get(0).get("payload")),"requestId 已用于其他请求");
            return doc(a,(Long)prior.get(0).get("documentId"));
        }
        String action=target==null?"CREATE":field(b,"action",16);
        long id;
        if(target==null) id=open(a,b,note);
        else {id=target; transition(a,id,b,action);}
        var result=doc(a,id);
        long event=insert("insert into flow_audit(tenantId,documentId,actorId,action,note,requestId,payload,version) values(?,?,?,?,?,?,?,?)",
            a.tenant,id,a.id,action,note,key,payload,result.get("version"));
        db.update("insert into flow_event(id,tenantId,documentId) values(?,?,?)",event,a.tenant,id);
        return result;
    }
    private long open(Actor a,Map<String,Object> b,String note) {
        String type=field(b,"type",16),title=field(b,"title",160);
        valid(Set.of("STOCK","TICKET","PURCHASE","BOOKING").contains(type),"未知单据类型");
        Long resource=null;
        long quantity=1;
        LocalDateTime start=null,end=null,due=null;
        var now=db.queryForObject("select current_timestamp",LocalDateTime.class);
        if(type.equals("TICKET")){
            due=now.plusHours(b.get("slaHours")==null?24:number(b,"slaHours",1,8760));
        } else {
            resource=number(b,"resourceId",1,Long.MAX_VALUE);
            var r=one("select kind from flow_resource where tenantId=? and id=? for update",a.tenant,resource);
            boolean booking=type.equals("BOOKING");
            valid((booking?"ROOM":"STOCK").equals(r.get("kind")),"资源类型不符");
            if(booking){
                start=date(b,"startAt");
                end=date(b,"endAt");
                due=start;
                valid(start.isAfter(now)&&end.isAfter(start),"预约须在未来且结束晚于开始");
                check(db.queryForList("select id from flow_doc where tenantId=? and resourceId=? and status in ('PENDING','APPROVED') and startAt<? and endAt>? for update",
                    a.tenant,resource,end,start).isEmpty(),"预约时段冲突");
            } else {
                quantity=number(b,"quantity",1,1000000000);
                if(type.equals("STOCK")) due=now.plusHours(24);
                if(type.equals("STOCK"))
                    check(db.update("update flow_resource set reserved=reserved+? where tenantId=? and id=? and total-reserved>=?",quantity,a.tenant,resource,quantity)==1,"可用库存不足");
            }
        }
        return insert("insert into flow_doc(tenantId,type,title,org,ownerId,dueAt,resourceId,quantity,startAt,endAt,note) values(?,?,?,?,?,?,?,?,?,?,?)",
            a.tenant,type,title,a.org,a.id,due,resource,quantity,start,end,note);
    }
    private void transition(Actor a,long id,Map<String,Object> b,String action) {
        one("select id from flow_doc where tenantId=? and id=? for update",a.tenant,id);
        var d=doc(a,id);
        long version=number(b,"version",1,Integer.MAX_VALUE);
        check(version==((Number)d.get("version")).longValue(),"单据版本已变更");
        Object assignee=d.get("assigneeId"),resource=d.get("resourceId"),qty=d.get("quantity");
        String type=(String)d.get("type"),status=(String)d.get("status");
        boolean ticket=type.equals("TICKET"),pending=status.equals("PENDING"),approved=status.equals("APPROVED");
        if((type.equals("STOCK") || type.equals("BOOKING") && pending)
            && (action.equals("APPROVE") || action.equals("COMPLETE")))
            check(d.get("dueAt")==null || ((LocalDateTime)d.get("dueAt")).isAfter(db.queryForObject("select current_timestamp",LocalDateTime.class)),"预占已过期");
        String next=switch(action){
            case "APPROVE","REJECT" -> {
                require(a.manages() && !Objects.equals(a.id,d.get("ownerId")));
                check(pending,"仅待审单可审批");
                yield action.equals("APPROVE")?"APPROVED":"REJECTED";
            }
            case "CANCEL" -> {
                require(a.manages() || Objects.equals(a.id,d.get("ownerId")));
                check(pending || approved || status.equals("ASSIGNED"),"已终结");
                yield "CANCELLED";
            }
            case "ASSIGN" -> {
                require(a.manages());
                check(ticket && (approved || status.equals("ASSIGNED")),"工单尚不可分派");
                assignee=number(b,"assigneeId",1,Long.MAX_VALUE);
                one("select userId from flow_member where tenantId=? and userId=? and org=?"+sharedLock(),a.tenant,assignee,d.get("org"));
                yield "ASSIGNED";
            }
            case "COMPLETE" -> {
                require(a.manages() || ticket && Objects.equals(assignee,a.id));
                check(ticket?status.equals("ASSIGNED"):approved,"单据未就绪");
                yield "COMPLETED";
            }
            default -> throw new ResponseStatusException(BAD_REQUEST,"未知操作");
        };
        boolean done=next.equals("COMPLETED");
        if(done && (type.equals("STOCK") || type.equals("PURCHASE"))){
            long delta=((Number)qty).longValue()*(type.equals("STOCK")?-1:1);
            db.update("insert into flow_movement(tenantId,resourceId,documentId,actorId,delta) values(?,?,?,?,?)",
                a.tenant,resource,id,a.id,delta);
        }
        if(type.equals("STOCK") && (done || next.equals("CANCELLED") || next.equals("REJECTED")))
            check(db.update("update flow_resource set reserved=reserved-?,total=total-? where tenantId=? and id=? and reserved>=?",qty,done?qty:0,a.tenant,resource,qty)==1,"预占异常");
        if(type.equals("PURCHASE") && done)
            check(db.update("update flow_resource set total=total+? where tenantId=? and id=?",qty,a.tenant,resource)==1,"入库失败");
        check(db.update("update flow_doc set status=?,assigneeId=?,dueAt=case when type='BOOKING' then null else dueAt end,version=version+1 where tenantId=? and id=? and version=?",next,assignee,a.tenant,id,version)==1,"并发变更");
    }
    private static final String DUE="""
        d.dueAt<=current_timestamp and (
          (d.type='STOCK' and d.status in ('PENDING','APPROVED'))
          or (d.type='BOOKING' and d.status='PENDING')
          or (d.type='TICKET' and d.status in ('PENDING','APPROVED','ASSIGNED')
              and not exists (select 1 from flow_audit a where a.documentId=d.id and a.action='SLA_OVERDUE')))
        """;

    @org.springframework.scheduling.annotation.Scheduled(initialDelay=15000,fixedDelay=30000)
    public void sweepDeadlines(){
        var ids=db.queryForList("select d.id from flow_doc d where "+DUE+" order by d.dueAt,d.id limit 100",Long.class);
        for(long id:ids){
            try { writes.executeWithoutResult(s->expire(id)); }
            catch(RuntimeException e){
                org.slf4j.LoggerFactory.getLogger(getClass()).warn("Deadline check failed for {}",id,e);
            }
        }
    }

    private void expire(long id){
        var rows=db.queryForList("select d.* from flow_doc d where d.id=? and "+DUE+" for update skip locked",id);
        if(rows.isEmpty()) return;
        var d=rows.get(0);
        Object t=d.get("tenantId"),qty=d.get("quantity");
        boolean ticket="TICKET".equals(d.get("type"));
        if("STOCK".equals(d.get("type")))
            check(db.update("update flow_resource set reserved=reserved-? where tenantId=? and id=? and reserved>=?",qty,t,d.get("resourceId"),qty)==1,"预占异常");
        int version=((Number)d.get("version")).intValue()+1;
        db.update("update flow_doc set status=?,version=? where tenantId=? and id=?",ticket?d.get("status"):"CANCELLED",version,t,id);
        String action=ticket?"SLA_OVERDUE":"EXPIRE";
        long event=insert("insert into flow_audit(tenantId,documentId,actorId,action,note,requestId,payload,version) values(?,?,0,?,?,?,'{}',?)",
            t,id,action,ticket?"工单处理超时":"预占到期自动释放",action+"-"+id,version);
        db.update("insert into flow_event(id,tenantId,documentId) values(?,?,?)",event,t,id);
    }

    @Transactional
    public List<Map<String,Object>> events(long u,long t) {
        require(actor(u,t,false).admin());
        return db.queryForList("select e.*,a.action from flow_event e join flow_audit a on a.id=e.id where e.tenantId=? order by e.id desc limit 500",t);
    }
    @Transactional
    public Map<String,Object> retry(long u,long t,long id) {
        require(actor(u,t,true).admin());
        check(db.update("update flow_event set status='PENDING',attempts=0,nextAt=current_timestamp where tenantId=? and id=? and status='FAILED'",t,id)==1,"仅失败事件可重试");
        return Map.of("id",id,"status","PENDING");
    }
    @Transactional
    public List<Map<String,Object>> inbox(long u,long t) {
        var a=actor(u,t,false);
        return db.queryForList("select i.eventId,i.createdAt,d.id documentId,d.title,h.action from flow_inbox i join flow_audit h on h.id=i.eventId join flow_doc d on d.id=h.documentId where i.tenantId=? and i.userId=? and (? or (d.org=? and (? or d.ownerId=? or d.assigneeId=?))) order by i.eventId desc limit 100",t,u,a.admin(),a.org,a.manages(),u,u);
    }
}
