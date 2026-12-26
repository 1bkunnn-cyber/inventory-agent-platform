package org.mms.flow;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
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
        return db.queryForList("""
            select t.id,t.name,m.role,m.org,m.userId,e.revision grantRevision
            from flow_tenant t join flow_member m on m.tenantId=t.id
            left join flow_grant_epoch e on e.tenantId=m.tenantId and e.userId=m.userId
            where m.userId=? order by t.id
            """,u);
    }
    @Transactional
    public Map<String,Object> tenant(long u,Map<String,Object> b) {
        String name=field(b,"name",100);
        long t=insert("insert into flow_tenant(name,creator) values(?,?)",name,u);
        db.update("insert into flow_member values(?,?,'ADMIN','总部')",t,u);
        logMember(t,u,u,"CREATE",Map.of(),"ADMIN","总部");
        return Map.of("id",t,"name",name,"role","ADMIN","org","总部","userId",u);
    }
    @Transactional
    public List<Map<String,Object>> members(long u,long t) {
        var a=actor(u,t,false);
        return db.queryForList("""
            select m.userId,m.role,m.org,coalesce(e.revision,0) revision from flow_member m
            left join flow_grant_epoch e on e.tenantId=m.tenantId and e.userId=m.userId
            where m.tenantId=? and (? or m.org=?) order by m.userId
            """,t,a.admin(),a.org);
    }
    // Serialize membership edits, including two admins attempting to remove each other.
    private void lockAdmin(long u,long t) {
        require(actor(u,t,false).admin());
        one("select id from flow_tenant where id=? for update",t);
        require(actor(u,t,true).admin());
    }
    @Transactional(readOnly=true)
    public List<Map<String,Object>> memberHistory(long u,long t,long before) {
        require(actor(u,t,false).admin());
        return db.queryForList("""
            select id,actorId,userId,action,previousRole,previousOrg,newRole,newOrg,createdAt
            from flow_member_audit where tenantId=? and id<? order by id desc limit 50
            """,t,before);
    }
    private void logMember(long t,long u,long id,String action,Map<String,Object> prior,String role,String org) {
        db.update("""
            insert into flow_member_audit(tenantId,actorId,userId,action,previousRole,previousOrg,newRole,newOrg)
            values(?,?,?,?,?,?,?,?)
            """,t,u,id,action,prior.get("role"),prior.get("org"),role,org);
    }
    private void revokeGrant(long t,long id) {
        db.update("insert into flow_grant_epoch(tenantId,userId,revision) values(?,?,1) on duplicate key update revision=revision+1",t,id);
    }
    private void requireClosedWork(long t,long id) {
        check(db.queryForList("""
            select id from flow_doc where tenantId=? and (ownerId=? or assigneeId=?)
            and status in ('PENDING','APPROVED','ASSIGNED') limit 1
            """,t,id,id).isEmpty(),"该成员有未结单据或派单，请先结单、取消或改派");
    }
    public Map<String,Object> removeMember(long u,long t,long id,Long revision) {
        return writes.execute(s->{
            lockAdmin(u,t);
            check(id!=u,"不能移除自己");
            // MySQL writers hold FOR SHARE on owners and assignees until commit.
            var prior=db.queryForList("select role,org from flow_member where tenantId=? and userId=? for update",t,id);
            if(prior.isEmpty())
                return Map.of("removed",false);
            if(revision!=null){
                Long current=db.queryForObject("select coalesce(max(revision),0) from flow_grant_epoch where tenantId=? and userId=?",Long.class,t,id);
                check(revision.equals(current),"成员权限已变化，请刷新后重试");
            }
            requireClosedWork(t,id);
            db.update("delete from flow_member where tenantId=? and userId=?",t,id);
            revokeGrant(t,id);
            logMember(t,u,id,"REMOVE",prior.get(0),null,null);
            return Map.of("removed",true);
        });
    }
    public Map<String,Object> member(long u,long t,Map<String,Object> b) {
        return writes.execute(s->saveMember(u,t,b));
    }
    private Map<String,Object> saveMember(long u,long t,Map<String,Object> b) {
        lockAdmin(u,t);
        long id=number(b,"userId",1,Long.MAX_VALUE);
        require(id!=u);
        one("select id from users where id=?",id);
        String role=field(b,"role",16),org=field(b,"org",100);
        valid(Set.of("ADMIN","MANAGER","MEMBER").contains(role),"未知角色");
        var prior=db.queryForList("select role,org from flow_member where tenantId=? and userId=? for update",t,id);
        if(!prior.isEmpty()){
            boolean moved=!org.equals(prior.get(0).get("org"));
            if(moved) requireClosedWork(t,id);
            if(moved || !role.equals(prior.get(0).get("role"))) {
                revokeGrant(t,id);
                logMember(t,u,id,"CHANGE",prior.get(0),role,org);
            }
        } else logMember(t,u,id,"ADD",Map.of(),role,org);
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
              b.opening+coalesce((select sum(delta) from flow_posting where tenantId=r.tenantId and resourceId=r.id),0)
                +coalesce((select sum(delta) from flow_adjustment where tenantId=r.tenantId and resourceId=r.id),0) expected,
              coalesce((select sum(d.quantity+coalesce((select sum(p.delta) from flow_posting p
                where p.tenantId=d.tenantId and p.documentId=d.id),0))
                from flow_doc d where d.tenantId=r.tenantId and d.resourceId=r.id
                and type='STOCK' and status in ('PENDING','APPROVED')),0) expectedReserved
            from flow_resource r join flow_balance b on b.tenantId=r.tenantId and b.resourceId=r.id
            where r.tenantId=? and r.id=?
            """,t,resource);
        var entries=db.queryForList("""
            select id,documentId,version,actorId,delta,postedAt from flow_posting
            where tenantId=? and resourceId=? and id<? order by id desc limit 50
            """,t,resource,before);
        var adjustments=db.queryForList("select id,countId,delta,postedAt from flow_adjustment where tenantId=? and resourceId=? order by id desc limit 50",t,resource);
        return Map.of("balance",row,"entries",entries,"adjustments",adjustments);
    }
    private static final String COUNT_FIELDS="id,resourceId,counterId,status";
    private Map<String,Object> countResult(long t,long id){
        return one("select "+COUNT_FIELDS+" from flow_stock_count where tenantId=? and id=?",t,id);
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> counts(long u,long t){
        var a=actor(u,t,false);
        require(a.manages());
        var rows=db.queryForList("select "+COUNT_FIELDS+"""
            ,bookTotal,bookReserved,counted,note,reviewerId,createdAt,reviewedAt
            from flow_stock_count where tenantId=? and (counterId=? or ?=1)
            order by id desc limit 100
            """,t,u,a.admin()?1:0);
        for(var row:rows)if("OPEN".equals(row.get("status"))){
            row.remove("bookTotal");
            row.remove("bookReserved");
        }
        return rows;
    }

    private static long amount(Map<String,Object> row,String name){
        return ((Number)row.get(name)).longValue();
    }

    // All stock writers lock the resource first. Read both watermarks after acquiring it.
    private Map<String,Object> countSnapshot(long t,long resource){
        var stock=one("select total,reserved,kind from flow_resource where tenantId=? and id=? for update",t,resource);
        valid("STOCK".equals(stock.get("kind")),"只允许盘点库存物资");
        stock.putAll(one("""
            select coalesce((select max(id) from flow_posting where tenantId=? and resourceId=?),0) postingId,
                   coalesce((select max(id) from flow_adjustment where tenantId=? and resourceId=?),0) adjustmentId
            """,t,resource,t,resource));
        return stock;
    }

    public Map<String,Object> beginCount(long u,long t,long resource,Map<String,Object> body){
        String key=field(body,"requestId",100);
        return writes.execute(tx->{
            require(actor(u,t,true).manages());
            var stock=countSnapshot(t,resource);
            var existing=db.queryForList("select "+COUNT_FIELDS+
                " from flow_stock_count where tenantId=? and resourceId=? and counterId=? and requestId=?",t,resource,u,key);
            if(!existing.isEmpty())return existing.getFirst();
            long id=insert("""
                insert into flow_stock_count(tenantId,resourceId,counterId,requestId,bookTotal,bookReserved,
                  postingId,adjustmentId,status) values(?,?,?,?,?,?,?,?,'OPEN')
                """,t,resource,u,key,stock.get("total"),stock.get("reserved"),stock.get("postingId"),stock.get("adjustmentId"));
            return countResult(t,id);
        });
    }

    public Map<String,Object> decideCount(long u,long t,long id,Map<String,Object> body){
        return writes.execute(tx->{
            var a=actor(u,t,true);
            require(a.manages());
            var row=one("select * from flow_stock_count where tenantId=? and id=? for update",t,id);
            boolean own=amount(row,"counterId")==u;
            String action=field(body,"action",16);
            String status=row.get("status").toString();
            boolean submit=action.equals("SUBMIT");
            valid(submit || action.equals("APPROVE") || action.equals("REJECT"),"未知盘点操作");
            require(submit?own:a.admin()&&!own);
            if(submit){
                long counted=number(body,"counted",0,1000000000);
                String note=field(body,"note",300);
                valid(!note.isBlank(),"请填写盘点说明");
                if(!status.equals("OPEN")){
                    check(row.get("counted")!=null && counted==amount(row,"counted") && note.equals(row.get("note")),"已提交的实盘不可更改");
                    return countResult(t,id);
                }
                db.update("update flow_stock_count set counted=?,note=? where tenantId=? and id=?",counted,note,t,id);
            }else{
                String decision=action.equals("APPROVE")?"APPROVED":"REJECTED";
                if(status.equals("STALE") || (status.equals(decision) && amount(row,"reviewerId")==u))return countResult(t,id);
                check(status.equals("PENDING"),"该盘点单不在待复核状态");
                if(action.equals("REJECT")){
                    reviewCount(t,id,u,decision);
                    return countResult(t,id);
                }
            }
            long resource=amount(row,"resourceId");
            var stock=countSnapshot(t,resource);
            boolean stale=amount(row,"bookTotal")!=amount(stock,"total") ||
                amount(row,"bookReserved")!=amount(stock,"reserved") ||
                amount(row,"postingId")!=amount(stock,"postingId") ||
                amount(row,"adjustmentId")!=amount(stock,"adjustmentId");
            if(stale || submit){
                db.update("update flow_stock_count set status=? where tenantId=? and id=?",stale?"STALE":"PENDING",t,id);
                return countResult(t,id);
            }
            long counted=amount(row,"counted"),delta=counted-amount(stock,"total");
            check(counted>=amount(stock,"reserved"),"实盘低于预占，请先处理未结领用并重新盘点");
            var balance=(Map<?,?>)ledger(u,t,resource,Long.MAX_VALUE).get("balance");
            check(((Number)balance.get("expected")).longValue()==amount(stock,"total") &&
                ((Number)balance.get("expectedReserved")).longValue()==amount(stock,"reserved"),"系统流水存在差异，暂停调账");
            if(delta!=0){
                db.update("insert into flow_adjustment(tenantId,resourceId,countId,delta) values(?,?,?,?)",t,resource,id,delta);
                db.update("update flow_resource set total=? where tenantId=? and id=?",counted,t,resource);
            }
            reviewCount(t,id,u,"APPROVED");
            return countResult(t,id);
        });
    }
    private void reviewCount(long t,long id,long u,String decision){
        db.update("update flow_stock_count set status=?,reviewerId=?,reviewedAt=current_timestamp where tenantId=? and id=?",decision,u,t,id);
    }
    private static final String ISSUED="case when d.type='STOCK' then coalesce((select -sum(p.delta) from flow_posting p where p.tenantId=d.tenantId and p.documentId=d.id),0) else 0 end fulfilled";
    private static final String DOC="select d.*,"+ISSUED+",case when dueAt<current_timestamp and status in ('PENDING','APPROVED','ASSIGNED') then 1 else 0 end overdue from flow_doc d where tenantId=?";
    private static Map<String,Object> format(Map<String,Object> d) {
        d.put("fulfilled",((Number)d.get("fulfilled")).longValue());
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
    private static final Map<String,String> SEARCH_LABELS=Map.of(
        "PENDING","待审批","APPROVED","已批准","ASSIGNED","已派单","COMPLETED","已完成",
        "REJECTED","已驳回","CANCELLED","已撤销 已取消","TICKET","服务工单","BOOKING","空间预约",
        "PURCHASE","采购申请","STOCK","物资领用");

    private static String searchDocuments(String q,Map<String,Object> params) {
        if(q.isEmpty()) return "";
        params.put("term",q.toLowerCase(Locale.ROOT));
        var terms=new StringJoiner(" or "," and (",")");
        for(String column:List.of("title","note","org","status","type"))
            terms.add("locate(:term,lower(d."+column+"))>0");
        try {
            params.put("number",Long.parseLong(q.startsWith("#")?q.substring(1):q));
            terms.add("d.id=:number");
        } catch(NumberFormatException ignored) { /* Text search only. */ }
        var codes=SEARCH_LABELS.entrySet().stream().filter(e->e.getValue().contains(q)).map(Map.Entry::getKey).toList();
        if(!codes.isEmpty()){
            params.put("codes",codes);
            terms.add("d.status in (:codes) or d.type in (:codes)");
        }
        return terms.toString();
    }

    @Transactional(readOnly=true,isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public Map<String,Object> documentPage(long u,long t,String queue,String q,Long before,int limit) {
        valid(limit>=1 && limit<=100 && (before==null || before>0),"分页参数错误");
        valid(q.length()<=160,"搜索词最多 160 字符");
        var a=actor(u,t,false);
        var filters=Map.of(
            "all","1=1",
            "mine","d.ownerId=:uid",
            "review",a.manages()?"d.status='PENDING' and d.ownerId<>:uid and (d.type not in ('STOCK','BOOKING') or d.dueAt is null or d.dueAt>:asOf)":"1=0",
            "work",a.manages()?"d.status in ('APPROVED','ASSIGNED') and (d.type<>'STOCK' or d.dueAt is null or d.dueAt>:asOf)"
                :"d.status='ASSIGNED' and d.assigneeId=:uid",
            "done","d.status='COMPLETED'");
        valid(filters.containsKey(queue),"未知单据队列");
        var params=new HashMap<String,Object>();
        params.put("tenant",t);
        params.put("uid",u);
        params.put("org",a.org);
        params.put("asOf",db.queryForObject("select current_timestamp",LocalDateTime.class));
        String scope=" from flow_doc d where d.tenantId=:tenant"
            +(a.admin()?"":" and d.org=:org")
            +(a.manages()?"":" and (d.ownerId=:uid or d.assigneeId=:uid)")
            +searchDocuments(q.strip(),params);
        var jdbc=new NamedParameterJdbcTemplate(db);
        // Count the entire visible result without reading postings or applying the page cursor.
        var totals=new StringJoiner("","select count(*) n_all",scope);
        for(String key:List.of("mine","review","work","done"))
            totals.add(",count(case when "+filters.get(key)+" then 1 end) n_"+key);
        var row=jdbc.queryForMap(totals.toString(),params);
        var counts=new HashMap<String,Long>();
        filters.keySet().forEach(k->counts.put(k,((Number)row.get("n_"+k)).longValue()));
        params.put("before",before);
        params.put("size",limit+1);
        var items=jdbc.queryForList("select d.*,"+ISSUED+
            ",case when d.dueAt<=:asOf and d.status in ('PENDING','APPROVED','ASSIGNED') then 1 else 0 end overdue"
            +scope+" and ("+filters.get(queue)+")"+(before==null?"":" and d.id<:before")
            +" order by d.id desc limit :size",params);
        var result=new HashMap<String,Object>();
        result.put("counts",counts);
        result.put("nextBefore",items.size()>limit?items.get(limit-1).get("id"):null);
        result.put("items",items.stream().limit(limit).map(FlowService::format).toList());
        return result;
    }
    private Map<String,Object> doc(Actor a,long id) {
        var d=one(DOC+" and id=?",a.tenant,id);
        require(a.admin() || a.org.equals(d.get("org")) && (a.manages() || Objects.equals(a.id,d.get("ownerId")) || Objects.equals(a.id,d.get("assigneeId"))));
        return format(d);
    }
    @Transactional
    public List<Map<String,Object>> audit(long u,long t,long id) {
        doc(actor(u,t,false),id);
        return db.queryForList("""
            select a.actorId,a.action,a.note,a.createdAt,a.version,p.delta
            from flow_audit a left join flow_posting p
              on p.tenantId=a.tenantId and p.documentId=a.documentId and p.version=a.version
            where a.tenantId=? and a.documentId=? order by a.version
            """,t,id);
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
    private static String commandPayload(Long target,Map<String,Object> b) {
        String payload;
        try {payload=target+"/"+JSON.writeValueAsString(new TreeMap<>(b));}
        catch(Exception ex){throw new ResponseStatusException(BAD_REQUEST,"参数错误");}
        valid(payload.length()<12000,"请求过大");
        return payload;
    }
    @Transactional(readOnly=true, isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public Map<String,Object> receipt(long u,long t,Long target,Map<String,Object> body){
        var a=actor(u,t,false);
        var rows=db.queryForList("""
            select id,documentId,version,action,payload from flow_audit
            where tenantId=? and actorId=? and requestId=?
            """,t,u,field(body,"requestId",128));
        if(rows.isEmpty())return Map.of("status","UNKNOWN");
        var row=rows.getFirst();
        long id=((Number)row.get("documentId")).longValue();
        doc(a,id); // Enforce current visibility even after a grant change.
        check(commandPayload(target,body).equals(row.get("payload")),"请求内容与已提交记录不一致");
        return Map.of("status","COMMITTED","auditId",row.get("id"),"documentId",id,
            "version",row.get("version"),"action",row.get("action"));
    }
    private Map<String,Object> execute(Actor a,Long target,Map<String,Object> b) {
        String key=field(b,"requestId",128),note=field(b,"note",1000);
        String payload=commandPayload(target,b);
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
        Object assignee=d.get("assigneeId"),resource=d.get("resourceId");
        long remaining=remaining(d);
        long batch=remaining;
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
                if(type.equals("STOCK")){
                    if(b.containsKey("quantity")) batch=number(b,"quantity",1,1000000000);
                    check(batch<=remaining,"出库量超过未发数量");
                    if(batch<remaining) yield "APPROVED";
                }
                yield "COMPLETED";
            }
            default -> throw new ResponseStatusException(BAD_REQUEST,"未知操作");
        };
        boolean done=next.equals("COMPLETED");
        boolean issue=type.equals("STOCK") && action.equals("COMPLETE");
        if(type.equals("STOCK") && (issue || next.equals("CANCELLED") || next.equals("REJECTED")))
            release(a.tenant,resource,issue?batch:remaining,issue?batch:0);
        if(issue || (done && type.equals("PURCHASE"))){
            db.update("insert into flow_posting(tenantId,resourceId,documentId,actorId,delta,version) values(?,?,?,?,?,?)",
                a.tenant,resource,id,a.id,issue?-batch:remaining,version+1);
        }
        if(type.equals("PURCHASE") && done)
            check(db.update("update flow_resource set total=total+? where tenantId=? and id=?",remaining,a.tenant,resource)==1,"入库失败");
        check(db.update("update flow_doc set status=?,assigneeId=?,dueAt=case when type='BOOKING' then null else dueAt end,version=version+1 where tenantId=? and id=? and version=?",next,assignee,a.tenant,id,version)==1,"并发变更");
    }
    private static long remaining(Map<String,Object> doc){
        long quantity=((Number)doc.get("quantity")).longValue();
        long issued=((Number)doc.get("fulfilled")).longValue();
        check(issued>=0 && issued<=quantity,"累计出库异常");
        return quantity-issued;
    }

    private void release(Object tenant,Object resource,long released,long issued){
        check(db.update("""
            update flow_resource set reserved=reserved-?,total=total-?
            where tenantId=? and id=? and reserved>=? and total>=?
            """,released,issued,tenant,resource,released,issued)==1,"预占异常");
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
        Object t=d.get("tenantId");
        boolean ticket="TICKET".equals(d.get("type"));
        if("STOCK".equals(d.get("type"))){
            // Read postings only after acquiring the same document lock used by COMPLETE.
            var locked=one(DOC+" and id=?",t,id);
            release(t,d.get("resourceId"),remaining(locked),0);
        }
        int version=((Number)d.get("version")).intValue()+1;
        db.update("update flow_doc set status=?,version=? where tenantId=? and id=?",ticket?d.get("status"):"CANCELLED",version,t,id);
        String action=ticket?"SLA_OVERDUE":"EXPIRE";
        long event=insert("insert into flow_audit(tenantId,documentId,actorId,action,note,requestId,payload,version) values(?,?,0,?,?,?,'{}',?)",
            t,id,action,ticket?"工单处理超时":"预占到期自动释放",action+"-"+id,version);
        db.update("insert into flow_event(id,tenantId,documentId) values(?,?,?)",event,t,id);
    }

    @Transactional(readOnly=true,isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public List<Map<String,Object>> events(long u,long t) {
        require(actor(u,t,false).admin());
        String sql="""
            select e.*,a.action from flow_event e left join flow_audit a
            on a.id=e.id and a.tenantId=e.tenantId and a.documentId=e.documentId
            where e.tenantId=? and
            """;
        // Keep both reads index-ordered instead of sorting every event in a tenant.
        var result=new ArrayList<>(db.queryForList(sql+" e.status='FAILED' order by e.id desc limit 500",t));
        if(result.size()<500)
            result.addAll(db.queryForList(sql+" e.status<>'FAILED' order by e.id desc limit ?",t,500-result.size()));
        return result;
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
