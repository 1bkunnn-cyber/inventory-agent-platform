package org.mms.studio;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.type.TypeReference;
import org.mms.ai.ModelGateway;
import org.mms.flow.FlowService;
import org.mms.security.CurrentUser;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.dao.DuplicateKeyException;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.*;
import java.util.stream.Collectors;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/api/flow/studio/{tenant}")
@lombok.RequiredArgsConstructor
public class StudioController {
    private final CurrentUser user;
    private final FlowService flow;
    private final JdbcTemplate db;
    private final ObjectMapper json;
    private final ModelGateway models;
    private final MeterRegistry metrics;
    private final TenantSearch search;
    private final StudioQueue queue;
    private final SpecialistTools specialists;
    private static final Set<String> TOOLS=Set.of("policy","availability","orders","diagnose","draft","investigate");
    private static final Map<String,String> TEMPLATES=Map.of("support","设备报修与服务台","purchase","采购缺口分析","analysis","运营概览");
    record Node(String id,String tool,List<String> after){}
    private static void require(boolean ok,String message){
        if(!ok) throw new ResponseStatusException(BAD_REQUEST,message);
    }
    static List<Node> sort(List<Node> nodes){
        require(nodes!=null && !nodes.isEmpty() && nodes.size()<=12,"流程需有 1 到 12 个节点");
        var pending=new LinkedHashMap<String,Node>();
        for(Node n:nodes){
            require(n!=null && n.id()!=null && n.id().matches("[a-zA-Z0-9_-]{1,64}") &&
                n.tool()!=null && TOOLS.contains(n.tool()) && n.after()!=null && n.after().size()<=12 &&
                pending.putIfAbsent(n.id(),n)==null,"节点无效或重复");
        }
        require(nodes.stream().filter(n->"investigate".equals(n.tool())).count()<=1,"每个工作流最多一次多智能体调查");
        List<Node> ordered=new ArrayList<>();
        Set<String> done=new HashSet<>();
        while(!pending.isEmpty()){
            var next=pending.values().stream().filter(n->pending.size()==1 || !n.tool().equals("draft")).filter(n->done.containsAll(n.after())).findFirst()
                .orElseThrow(()->new ResponseStatusException(BAD_REQUEST,"存在循环或未知依赖"));
            if(next.tool().equals("draft")){
                require(pending.size()==1 && !next.after().isEmpty() &&
                    nodes.stream().noneMatch(n->n.after().contains(next.id())),"草稿只能作为末端节点");
            }
            ordered.add(next);
            pending.remove(next.id());
            done.add(next.id());
        }
        return ordered;
    }
    private boolean admin(long tenant){
        return scope(tenant).startsWith("ADMIN:");
    }
    private String scope(long tenant){
        return scope(tenant,user.id());
    }
    String scope(long tenant,long actor){
        var member=flow.tenants(actor).stream().filter(t->String.valueOf(tenant).equals(String.valueOf(t.get("id"))))
            .findFirst().orElseThrow(()->new ResponseStatusException(FORBIDDEN));
        String access=member.get("role")+":"+member.get("org");
        var revisions=db.query("""
            SELECT uid,MAX(revision) FROM fm_definition
            WHERE tenant_id=? AND category='kb' GROUP BY uid ORDER BY uid
            """,(r,i)->r.getString(1)+"@"+r.getInt(2),tenant);
        // Keep pre-V19 evidence valid only for memberships that have never changed.
        Object grant=member.get("grantRevision");
        Object visibility=grant==null?revisions:List.of(grant,revisions);
        try{
            return access+":"+HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(encode(visibility).getBytes(StandardCharsets.UTF_8)));
        }catch(java.security.NoSuchAlgorithmException ex){throw new IllegalStateException(ex);}
    }
    private String encode(Object data){
        try{return json.writeValueAsString(data);}catch(Exception e){throw new IllegalStateException(e);}
    }
    private Map<String,Object> decode(String raw){
        try{return json.readValue(raw,new TypeReference<>(){});}catch(Exception e){throw new IllegalStateException(e);}
    }
    private String text(Map<String,Object> body,String key,int max){
        Object value=body.get(key);
        require(value instanceof String s && !s.isBlank() && s.length()<=max,"请检查 "+key);
        return value.toString().strip();
    }
    private List<Map<String,Object>> latest(long t,String category){
        return db.query("""
            SELECT a.payload FROM fm_definition a WHERE tenant_id=? AND category=?
            AND NOT EXISTS (SELECT 1 FROM fm_definition b WHERE b.tenant_id=a.tenant_id
            AND b.category=a.category AND b.uid=a.uid AND b.revision>a.revision) ORDER BY a.uid
            """,(r,i)->decode(r.getString(1)),t,category);
    }
    private Map<String,Object> publish(long t,String category,Map<String,Object> input,Map<String,Object> data){
        if(!admin(t))throw new ResponseStatusException(FORBIDDEN);
        String key=category.equals("kb")?"revision":"version";
        String uid=UUID.randomUUID().toString();
        int version=1;
        if(input.get("id")!=null && !"".equals(input.get("id"))){
            uid=text(input,"id",64);
            var last=db.queryForObject("SELECT MAX(revision) FROM fm_definition WHERE tenant_id=? AND category=? AND uid=?",Integer.class,t,category,uid);
            if(last==null)throw new ResponseStatusException(NOT_FOUND);
            if(!last.toString().equals(String.valueOf(input.get(key))))throw new ResponseStatusException(CONFLICT,"版本已更新");
            version=last+1;
        }
        var output=new LinkedHashMap<>(data);
        output.put("id",uid);
        output.put(key,version);
        try{db.update("INSERT INTO fm_definition(tenant_id,category,uid,revision,payload,author) VALUES(?,?,?,?,?,?)",
            t,category,uid,version,encode(output),user.id());}
        catch(DuplicateKeyException e){throw new ResponseStatusException(CONFLICT,"请刷新版本");}
        return output;
    }
    @GetMapping("/documents")
    public List<Map<String,Object>> documents(@PathVariable("tenant") long t){
        return visibleDocuments(t,admin(t));
    }
    private List<Map<String,Object>> visibleDocuments(long t,boolean privileged){
        return latest(t,"kb").stream().filter(d->!Boolean.TRUE.equals(d.get("deleted")))
            .filter(d->privileged || Boolean.FALSE.equals(d.get("restricted"))).toList();
    }
    @DeleteMapping("/documents/{id}")
    public Map<String,Object> deleteDocument(@PathVariable("tenant") long t,@PathVariable("id") String id,
                                              @RequestParam("revision") int revision){
        return publish(t,"kb",Map.of("id",id,"revision",revision),Map.of("deleted",true,"restricted",true));
    }
    @PostMapping("/documents")
    public Map<String,Object> saveDocument(@PathVariable("tenant") long t,@RequestBody Map<String,Object> body){
        require(body.get("restricted") instanceof Boolean,"请选择可见范围");
        return publish(t,"kb",body,Map.of("title",text(body,"title",120),"body",text(body,"body",30000),"restricted",body.get("restricted")));
    }
    @GetMapping("/search")
    public List<Map<String,Object>> query(@PathVariable("tenant") long t,@RequestParam("q") String q){
        require(!q.isBlank() && q.length()<=1000,"请检查检索内容");
        String expected=scope(t);
        var hits=search.find(t,q,expected.startsWith("ADMIN:"));
        if(!scope(t).equals(expected))throw new ResponseStatusException(CONFLICT,"检索范围已改变，请重试");
        return hits;
    }
    @GetMapping("/workflows")
    public List<Map<String,Object>> workflows(@PathVariable("tenant") long t){
        admin(t);
        var all=new ArrayList<Map<String,Object>>();
        for(String id:List.of("support","purchase","analysis")){
            var nodes=new ArrayList<Node>();
            for(String tool:List.of("policy","availability","orders"))nodes.add(new Node(tool,tool,List.of()));
            nodes.add(new Node("diagnose","diagnose",List.of("policy","availability","orders")));
            if(!id.equals("analysis"))nodes.add(new Node("draft","draft",List.of("diagnose")));
            all.add(Map.of("name",TEMPLATES.get(id),"id",id,"version",1,"nodes",nodes));
        }
        all.addAll(latest(t,"workflow"));
        return all;
    }
    private List<Node> nodes(Map<String,Object> input){
        try{return sort(json.convertValue(input.get("nodes"),new TypeReference<List<Node>>(){}));}
        catch(IllegalArgumentException e){throw new ResponseStatusException(BAD_REQUEST,"节点结构有误");}
    }
    @PostMapping("/workflows")
    public Map<String,Object> saveFlow(@PathVariable("tenant") long t,@RequestBody Map<String,Object> body){
        return publish(t,"workflow",body,Map.of("name",text(body,"name",100),"nodes",nodes(body)));
    }
    @GetMapping("/workflows/{id}/versions")
    public List<Map<String,Object>> versions(@PathVariable("tenant") long t,@PathVariable("id") String id){
        admin(t);
        return db.query("SELECT payload FROM fm_definition WHERE tenant_id=? AND uid=? AND category='workflow' ORDER BY revision DESC",
            (r,i)->decode(r.getString(1)),t,id);
    }
    @PostMapping("/workflows/{id}/rollback")
    public Map<String,Object> rollback(@PathVariable("tenant") long t,@PathVariable("id") String id,@RequestBody Map<String,Object> body){
        var list=versions(t,id);
        var previous=list.stream().filter(v->Objects.equals(v.get("version"),body.get("version"))).findFirst()
            .orElseThrow(()->new ResponseStatusException(NOT_FOUND));
        return publish(t,"workflow",list.getFirst(),previous);
    }

    @GetMapping("/runs")
    public List<Map<String,Object>> runs(@PathVariable("tenant") long t){
        String access=scope(t);
        return db.query("SELECT payload FROM fm_execution WHERE tenant_id=? AND actor=? ORDER BY created_ms DESC LIMIT 50",
            (r,i)->decode(r.getString(1)),t,user.id()).stream().filter(run->access.equals(run.get("scope"))).toList();
    }
    private Map<String,Object> replay(long t,long actor,String key,String fingerprint){
        return db.query("SELECT fingerprint,payload FROM fm_execution WHERE tenant_id=? AND actor=? AND request_key=?",
            (r,i)->{
                if(!fingerprint.equals(r.getString(1)))throw new ResponseStatusException(CONFLICT,"请求键已用于其他任务");
                var saved=decode(r.getString(2));
                if(!scope(t).equals(saved.get("scope")))throw new ResponseStatusException(FORBIDDEN);
                return saved;
            },t,actor,key).stream().findFirst().orElse(null);
    }
    @GetMapping("/runs/{id}")
    public Map<String,Object> detail(@PathVariable("tenant") long t,@PathVariable("id") String id){
        String access=scope(t);
        return db.query("SELECT payload FROM fm_execution WHERE tenant_id=? AND actor=? AND uid=?",
            (r,i)->decode(r.getString(1)),t,user.id(),id).stream()
            .filter(run->access.equals(run.get("scope"))).findFirst()
            .orElseThrow(()->new ResponseStatusException(NOT_FOUND));
    }

    @PostMapping("/runs")
    public Map<String,Object> run(@PathVariable("tenant") long t,@RequestBody Map<String,Object> body,
            @RequestParam(value="async",defaultValue="false") boolean async) throws Exception{
        long actor=user.id();
        String access=scope(t);

        String key=text(body,"requestKey",96);
        require(key.matches("[!-~]+"),"请求键无效");
        String hash=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
            .digest(encode(new TreeMap<>(body)).getBytes(StandardCharsets.UTF_8)));
        var old=replay(t,actor,key,hash);
        if(old!=null)return old;
        String workflow=text(body,"workflowId",64), message=text(body,"message",500);
        var spec=workflows(t).stream().filter(w->workflow.equals(w.get("id"))).findFirst()
            .orElseThrow(()->new ResponseStatusException(NOT_FOUND));
        String id=UUID.randomUUID().toString();
        Map<String,Object> result=new LinkedHashMap<>(Map.of("id",id,"workflowId",workflow,"version",spec.get("version"),
            "scope",access,"message",message,"status","COMPLETED","mode","offline","tokens",0));
        var graph=nodes(spec);
        result.put("steps",List.of());
        if(async){
            result.put("status","QUEUED");
            result.put("attempt",0);
            result.put("maxAttempts",StudioQueue.MAX_ATTEMPTS);
            try{
                queue.enqueue(id,t,actor,key,hash,encode(result),encode(Map.of("nodes",graph,"body",body)));
            }catch(DuplicateKeyException ex){return replay(t,actor,key,hash);}
            return result;
        }
        execute(t,actor,body,graph,result,new Investigation(),null);
        try{
            db.update("INSERT INTO fm_execution(uid,tenant_id,actor,request_key,fingerprint,payload,created_ms) VALUES(?,?,?,?,?,?,?)",
                id,t,actor,key,hash,encode(result),System.currentTimeMillis());
        }catch(DuplicateKeyException e){return replay(t,actor,key,hash);}
        return result;
    }

    void process(StudioQueue.Job job){
        var result=decode(job.payload());
        result.put("attempt",job.epoch());
        result.put("worker",job.worker());
        if(job.epoch()>StudioQueue.MAX_ATTEMPTS){
            queue.fail(job,"LEASE_EXPIRED","执行租约过期，已达到尝试上限",false);
            return;
        }
        result.put("maxAttempts",StudioQueue.MAX_ATTEMPTS);
        result.put("status","RUNNING");
        try{
            if(!scope(job.tenant(),job.actor()).equals(result.get("scope")))throw new ResponseStatusException(FORBIDDEN);
            if(!queue.save(job,encode(result),job.checkpoint(),StudioQueue.Outcome.PROGRESS))return;
            var input=decode(job.input());
            var state=json.convertValue(decode(job.checkpoint()),Investigation.class);
            execute(job.tenant(),job.actor(),json.convertValue(input.get("body"),new TypeReference<>(){}),
                nodes(input),result,state,job);
        }catch(RuntimeException ex){
            if(ex instanceof ResponseStatusException response){
                int status=response.getStatusCode().value();
                if(status==401 || status==403)queue.fail(job,"ACCESS","执行权限已变更",false);
                else if(status==408 || status==504)queue.fail(job,"TIMEOUT","工作流执行超时",true);
                else if(status==429 || status>=500)queue.fail(job,"DEPENDENCY","依赖服务暂不可用",true);
                else queue.fail(job,"VALIDATION","请检查输入参数和目标资源",false);
            }else if(ex instanceof org.springframework.dao.DataAccessException){
                queue.fail(job,"DATABASE","数据访问失败",true);
            }else{
                queue.fail(job,"EXECUTION","节点执行失败",true);
            }
        }
    }

    private record Step(Node node,String answer,long millis,Investigation state,Map<String,Object> updates){}

    private void execute(long t,long actor,Map<String,Object> body,List<Node> graph,Map<String,Object> result,
                         Investigation state,StudioQueue.Job job){
        long begin=System.nanoTime();
        List<Map<String,Object>> steps=json.convertValue(result.get("steps"),new TypeReference<>(){});
        result.put("steps",steps);
        var done=new HashSet<String>();
        steps.forEach(step->done.add(step.get("node").toString()));
        while(done.size()<graph.size()){
            if(!scope(t,actor).equals(result.get("scope")))throw new ResponseStatusException(FORBIDDEN);
            if(System.nanoTime()-begin>120_000_000_000L)throw new ResponseStatusException(GATEWAY_TIMEOUT);
            var ready=graph.stream().filter(n->!done.contains(n.id()) && done.containsAll(n.after()) &&
                (!"draft".equals(n.tool()) || done.size()==graph.size()-1)).toList();
            if(ready.isEmpty())throw new IllegalStateException();
            state.wave++;
            // Siblings read one snapshot. Merge in graph order only after the wave succeeds.
            try(var pool=java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor()){
                var futures=ready.stream().map(node->java.util.concurrent.CompletableFuture.supplyAsync(
                    ()->step(t,actor,body,result,new Investigation(state),node),pool)).toList();
                List<Step> completed;
                try{completed=futures.stream().map(java.util.concurrent.CompletableFuture::join).toList();}
                catch(java.util.concurrent.CompletionException ex){
                    if(ex.getCause() instanceof RuntimeException cause)throw cause;
                    throw ex;
                }
                if(!scope(t,actor).equals(result.get("scope")))throw new ResponseStatusException(FORBIDDEN);
                for(var step:completed){
                    var node=step.node();
                    switch(node.tool()){
                        case "availability" -> state.resources=step.state().resources;
                        case "orders" -> state.orders=step.state().orders;
                        case "diagnose" -> state.kind=step.state().kind;
                    }
                    long tokens=((Number)result.get("tokens")).longValue();
                    result.putAll(step.updates());
                    if(step.updates().get("tokens") instanceof Number count)result.put("tokens",tokens+count.longValue());
                    steps.add(Map.of("node",node.id(),"tool",node.tool(),"result",step.answer(),
                        "durationMs",step.millis(),"wave",state.wave,"attempt",job==null?1L:job.epoch()));
                    done.add(node.id());
                }
            }
            result.put("durationMs",(System.nanoTime()-begin)/1000000);
            if(Boolean.TRUE.equals(result.get("reviewRequired"))){
                result.put("status","NEEDS_REVIEW");
                if(job!=null)queue.save(job,encode(result),encode(state),StudioQueue.Outcome.DONE);
                return;
            }
            boolean finished=done.size()==graph.size();
            if(finished)result.put("status",result.containsKey("draft")?"WAITING_CONFIRMATION":"COMPLETED");
            if(job!=null && !queue.save(job,encode(result),encode(state),
                finished?StudioQueue.Outcome.DONE:StudioQueue.Outcome.PROGRESS))return;
        }
    }

    private Step step(long t,long actor,Map<String,Object> body,Map<String,Object> run,Investigation state,Node node){
            String message=run.get("message").toString(),workflow=run.get("workflowId").toString(),id=run.get("id").toString();
            var result=new LinkedHashMap<String,Object>();
            long tick=System.nanoTime();
            String answer;
            switch(node.tool()){
                case "investigate" -> {
                    try{
                        var report=new PlanningLoop(models,actor).run(message,4,
                            tool->{
                                if(!scope(t,actor).equals(run.get("scope")))throw new ResponseStatusException(FORBIDDEN);
                                return specialists.observe(tool,actor,t,message);
                            });
                        result.put("investigation",report);
                        result.put("reviewRequired",!"approved".equals(report.status()));
                        result.put("tokens",report.tokens());
                        result.put("mode",report.mode());
                        answer=report.review();
                    }catch(InterruptedException interrupted){
                        Thread.currentThread().interrupt();
                        throw new ResponseStatusException(SERVICE_UNAVAILABLE);
                    }catch(IllegalArgumentException invalid){
                        throw new ResponseStatusException(BAD_REQUEST,"请检查调查目标");
                    }
                }
                case "policy" -> {
                    var hits=search.find(t,message,scope(t,actor).startsWith("ADMIN:"));
                    answer=hits.isEmpty()?"未检索到足够的制度依据，请向管理员核实":hits.stream().limit(2)
                        .map(h->h.get("source")+" · "+h.get("text")).collect(Collectors.joining("\n"));
                }
                case "availability" -> {
                    var pool=flow.resources(actor,t);
                    state.resources=pool.stream().filter(r->body.get("resourceId")==null ||
                        r.get("id").toString().equals(body.get("resourceId").toString())).toList();
                    answer=state.resources.stream().limit(8).map(r->r.get("name")+" #"+r.get("id")+" · "+
                        ("ROOM".equals(r.get("kind"))?"提交时校验时段":"可用 "+free(r))).collect(Collectors.joining("，"));
                    if(answer.isEmpty())answer="未找到匹配资源";
                }
                case "orders" -> {
                    var orders=flow.documents(actor,t);
                    state.orders=orders;
                    answer="可见单据 "+orders.size()+"，逾期 "+orders.stream().filter(r->Boolean.TRUE.equals(r.get("overdue"))).count()+
                        "，按状态 "+orders.stream().collect(Collectors.groupingBy(x->x.get("status").toString(),Collectors.counting()));
                }
                case "diagnose" -> {
                    var choices=new ArrayList<>(List.of("service_ticket","purchase_gap","booking","stock_request"));
                    if("analysis".equals(workflow))choices.clear();
                    if(!choices.isEmpty() && body.get("kind")==null && !"purchase".equals(workflow)){
                        ModelGateway.Selection select;
                        try{select=models.choose(actor,message,choices);}
                        catch(InterruptedException ex){
                            Thread.currentThread().interrupt();
                            throw new ResponseStatusException(SERVICE_UNAVAILABLE);
                        }
                        result.put("mode",select.mode());
                        result.put("modelChoice",select.choice());
                        result.put("model",select.model());
                        result.put("tokens",select.tokens());
                        state.kind=switch(select.choice()){
                            case "purchase_gap" -> "PURCHASE";
                            case "booking" -> "BOOKING";
                            case "stock_request" -> "STOCK";
                            default -> "TICKET";
                        };
                    }
                    answer=state.summary(body);
                }
                case "draft" -> {
                    if(analysisOnly(message)){
                        answer="仅分析需求，已批在途需单独核实。请明确实际数量后另行提交申请。";
                        break;
                    }
                    String kind=Objects.toString(body.get("kind"),"purchase".equals(workflow)?"PURCHASE":state.kind);
                    require(Set.of("STOCK","BOOKING","PURCHASE","TICKET").contains(kind),"单据类型不支持");
                    var draft=new LinkedHashMap<String,Object>();
                    draft.put("type",kind);
                    draft.put("title",message.substring(0,Math.min(100,message.length())));
                    draft.put("note",message);
                    draft.put("requestId","studio-"+id);
                    draft.put("quantity",1);
                    if(!kind.equals("TICKET")){
                        require(body.get("resourceId") instanceof Number,"请指定资源");
                        draft.put("resourceId",body.get("resourceId"));
                        if(kind.equals("BOOKING")){
                            draft.put("startAt",text(body,"startAt",32));
                            draft.put("endAt",text(body,"endAt",32));
                        }else draft.put("quantity",quantity(body));
                    }
                    result.put("draft",draft);
                    result.put("status","WAITING_CONFIRMATION");
                    answer="已生成 "+kind+" 草稿，需本人确认提交";
                }
                default -> throw new IllegalStateException();
            }
            long elapsed=System.nanoTime()-tick;
            metrics.timer("flow.studio.step","tool",node.tool()).record(elapsed,java.util.concurrent.TimeUnit.NANOSECONDS);
            return new Step(node,answer,elapsed/1000000,state,result);
    }
    private static long free(Map<String,Object> r){
        return ((Number)r.get("total")).longValue()-((Number)r.get("reserved")).longValue();
    }
    static boolean analysisOnly(String message){
        String compact=message.replaceAll("[\\s　]+","");
        return List.of("净采购","净缺口","在途","采购建议","补货建议","评估采购","测算采购")
            .stream().anyMatch(compact::contains);
    }

    private static long quantity(Map<String,Object> body){
        Object qty=body.getOrDefault("quantity",1);
        require(qty!=null && qty.toString().matches("[1-9][0-9]{0,8}"),"请填写正整数数量");
        return Long.parseLong(qty.toString());
    }
    private static class Investigation {
        public List<Map<String,Object>> resources=List.of(),orders=List.of();
        public String kind="TICKET";
        public int wave;
        public Investigation(){}
        Investigation(Investigation from){
            resources=from.resources;
            orders=from.orders;
            kind=from.kind;
        }
        String summary(Map<String,Object> body){
            if(body.get("resourceId")!=null && resources.size()==1 && "STOCK".equals(resources.getFirst().get("kind"))){
                long available=free(resources.getFirst());
                long pending=orders.stream().filter(d->"PURCHASE".equals(d.get("type")) &&
                    Objects.equals(d.get("resourceId"),resources.getFirst().get("id")) &&
                    Set.of("PENDING","APPROVED").contains(d.get("status"))).count();
                return "需求 "+quantity(body)+"，可用 "+available+"，即时缺口 "+Math.max(0,quantity(body)-available)+
                    "。可见待履约采购 "+pending+" 笔，未到货不计入可用量。请核实预算与在途采购。";
            }
            return "当前可见资源 "+resources.size()+" 项，单据 "+orders.size()+" 笔。请核对资源与时段，确认前不占用。";
        }
    }
    @Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    @PostMapping("/runs/{id}/{action:confirm|cancel}")
    public Map<String,Object> finish(@PathVariable("tenant") long t,@PathVariable("id") String id,@PathVariable("action") String action){
        admin(t);
        long actor=user.id();
        // Follow worker lock order, then revoke the lease only after checking ownership.
        if(action.equals("cancel"))
            db.queryForList("SELECT uid FROM fm_worker_job WHERE uid=? FOR UPDATE",String.class,id);
        var run=db.query("SELECT payload FROM fm_execution WHERE uid=? AND tenant_id=? AND actor=? FOR UPDATE",
            (r,i)->decode(r.getString(1)),id,t,actor).stream().findFirst().orElseThrow(()->new ResponseStatusException(NOT_FOUND));
        if(!scope(t).equals(run.get("scope")))throw new ResponseStatusException(FORBIDDEN);
        String next=action.equals("confirm")?"CONFIRMED":"CANCELLED";
        if(next.equals(run.get("status")))return run;
        if(action.equals("cancel") && Set.of("QUEUED","RUNNING").contains(run.get("status"))){
            db.update("DELETE FROM fm_worker_job WHERE uid=?",id);
        }else if(!"WAITING_CONFIRMATION".equals(run.get("status")))throw new ResponseStatusException(CONFLICT);
        if(next.equals("CONFIRMED")){
            Map<String,Object> draft=json.convertValue(run.get("draft"),new TypeReference<>(){});
            require(!analysisOnly(Objects.toString(run.get("message"),"")),"分析请求不能确认，请明确数量后重新申请");
            var order=flow.create(actor,t,draft);
            run.put("orderId",order.get("id"));
        }
        run.put("status",next);
        db.update("UPDATE fm_execution SET payload=? WHERE uid=? AND tenant_id=? AND actor=?",encode(run),id,t,actor);
        return run;
    }
}
