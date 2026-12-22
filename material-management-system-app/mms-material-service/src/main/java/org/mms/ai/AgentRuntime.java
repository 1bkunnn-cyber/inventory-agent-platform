package org.mms.ai;

import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.annotation.Value;
import java.math.BigDecimal;
import org.mms.pojo.request.MaterialApplicationCreateRequest;
import org.mms.service.impl.ApplicationSubmission;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;
import java.util.concurrent.*;
import static org.mms.ai.AgentTools.*;
import static org.mms.ai.AgentStore.*;
import static org.springframework.http.HttpStatus.*;

@Service
public class AgentRuntime {
    private record Binding(AgentTools tools, Spec spec) {}
    private final Map<String,Binding> bindings=new HashMap<>();
    private final AgentPlanner planner;
    private final AgentStore store;
    private final ApplicationSubmission submission;
    private final MeterRegistry meters;
    @Value("${MMS_AI_USD_PER_MILLION:0}")
    BigDecimal rate=BigDecimal.ZERO;
    private final Semaphore slots=new Semaphore(8);
    private final Map<String,Thread> workers=new ConcurrentHashMap<>();

    AgentRuntime(AgentPlanner planner, AgentStore store, ApplicationSubmission submission,
                 MeterRegistry meters, List<AgentTools> tools) {
        this.planner=planner;
        this.store=store;
        this.submission=submission;
        this.meters=meters;
        for (var tool:tools) for (var spec:tool.specs())
            if (bindings.putIfAbsent(spec.name(),new Binding(tool,spec))!=null)
                throw new IllegalArgumentException("重复工具 " + spec.name());
    }

    Run start(Actor actor,String message,String conversation) {
        return start(actor,message,conversation,null,false);
    }

    Run start(Actor actor,String message,String conversation,String parent,boolean force) {
        if (message==null || message.isBlank() || message.length()>1000 ||
                (conversation!=null && conversation.length()>36) ||
                message.matches("(?is).*(bearer\\s+|eyJ[\\w-]+\\.|sk-[\\w-]{10,}).*"))
            throw new ResponseStatusException(BAD_REQUEST,"请输入 1 至 1000 字且不含令牌的问题");
        return launch(store.create(actor,message.strip(),conversation,parent,force));
    }

    Run resume(Actor actor,String id) {
        var e=store.get(actor,id,false);
        Run r=e.run;
        if (!Set.of("CANCELLED","FAILED").contains(r.status)) throw new ResponseStatusException(CONFLICT);
        if(r.attempt>=3) throw new ResponseStatusException(CONFLICT,"恢复次数已用完");
        r.attempts.add(new Attempt(r.attempt,r.status,List.copyOf(r.steps),r.model,r.tokens,r.durationMs,r.answer));
        r.attempt++;
        e.context.clear();
        e.context.putAll(r.initialContext);
        r.status="RUNNING";
        r.steps.clear();
        r.draft=null;
        r.answer="";
        r.durationMs=0;
        r.tokens=0;
        r.estimatedUsd=null;
        r.mode="offline";
        r.model="rules-v1";
        if (!store.save(e)) throw new ResponseStatusException(CONFLICT);
        return launch(e);
    }

    private Run launch(Entry e) {
        if (!slots.tryAcquire()) {
            e.run.status="FAILED";
            e.run.answer="执行队列已满，请稍后恢复。";
            store.save(e);
        } else {
            Thread worker=Thread.ofVirtual().unstarted(()->{
                try { execute(e); }
                finally {
                    workers.remove(e.run.id,Thread.currentThread());
                    slots.release();
                }
            });
            workers.put(e.run.id,worker);
            worker.start();
        }
        return store.get(e.actor,e.run.id,false).run;
    }

    private void execute(Entry e) {
        long start=System.nanoTime();
        Run r=e.run;
        try {
            store.check(e.actor);
            var plan=planner.plan(r.message,Map.copyOf(e.context),e.actor,r.forceModel);
            r.mode=plan.mode();
            r.model=plan.model();
            r.tokens=plan.tokens();
            if (r.tokens>0 && rate.signum()>0) {
                r.estimatedUsd=rate.multiply(BigDecimal.valueOf(r.tokens)).movePointLeft(6);
                meters.counter("mms.agent.estimated.usd").increment(r.estimatedUsd.doubleValue());
            }
            meters.counter("mms.agent.plans","mode",r.mode).increment();
            meters.counter("mms.agent.tokens").increment(r.tokens);
            if (!store.save(e)) return;
            if (plan.calls().size()>6) throw new IllegalArgumentException();
            if(r.tokens>8192) throw new IllegalStateException();
            var queue=new ArrayDeque<>(plan.calls());
            var visited=new HashSet<Call>();
            while(!queue.isEmpty()) {
                Call call=queue.removeFirst();
                if(!visited.add(call) || visited.size()>6) throw new IllegalStateException();
                checkDeadline(start);
                var binding=bindings.get(call.name());
                if (binding==null || (binding.spec.managerOnly() && !e.actor.manager()))
                    throw new ResponseStatusException(FORBIDDEN);
                store.check(e.actor);
                long tick=System.nanoTime();
                Result result;
                try {
                    result=meters.timer("mms.agent.tool","name",binding.spec.name())
                        .record(()->binding.tools.execute(call,e.actor));
                    checkDeadline(start);
                } catch(RuntimeException ex) {
                    r.steps.add(new Step(call.name(),call.args(),"执行失败",List.of(),
                            TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-tick),"FAILED",r.attempt));
                    throw ex;
                }
                r.steps.add(new Step(call.name(),call.args(),result.answer(),result.evidence(),
                        TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-tick),"COMPLETED",r.attempt));
                var next=binding.tools.observe(call,result,e.actor);
                if(next.size()+visited.size()+queue.size()>6 || next.stream().anyMatch(c->"draft".equals(c.name())))
                    throw new IllegalArgumentException();
                queue.addAll(next);
                r.answer+=(r.answer.isEmpty() ? "" : "\n")+result.answer();
                if(binding.tools instanceof InventoryTools) e.context.remove("materialId");
                e.context.putAll(result.context());
                if (result.draft()!=null) {
                    if (r.draft!=null || !"draft".equals(call.name())) throw new IllegalArgumentException();
                    r.draft=result.draft();
                }
                if (!store.save(e)) return;
            }
            if (r.steps.isEmpty()) r.answer="guard-v1".equals(r.model)
                    ? "已拒绝高风险操作。助手不能审批、出库或绕过人工确认。"
                    : "请说明物资编号和查询目的，或询问领用流程。";
            r.status=r.draft==null ? "COMPLETED" : "WAITING_CONFIRMATION";
        } catch (InterruptedException ex) {
            r.status="CANCELLED";
            r.answer="已取消";
        } catch (RuntimeException ex) {
            r.status="FAILED";
            r.answer=ex instanceof ResponseStatusException err && err.getStatusCode().value()==403
                    ? "无权限调用该工具，请联系主管。" : "调查未完成，请检查参数或稍后恢复。";
            r.draft=null;
        }
        r.durationMs=TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-start);
        if (store.save(e)) meters.timer("mms.agent.run","status",r.status).record(r.durationMs,TimeUnit.MILLISECONDS);
    }
    private static void checkDeadline(long start) throws InterruptedException {
        if (Thread.interrupted()) throw new InterruptedException();
        if (System.nanoTime()-start>TimeUnit.SECONDS.toNanos(25)) throw new IllegalStateException();
    }

    @Transactional
    public Run cancel(Actor actor,String id) {
        var e=store.get(actor,id,true);
        if ("CANCELLED".equals(e.run.status)) return e.run;
        if (!Set.of("RUNNING","WAITING_CONFIRMATION").contains(e.run.status))
            throw new ResponseStatusException(CONFLICT);
        e.run.status="CANCELLED";
        e.run.answer="已取消";
        e.run.draft=null;
        if (!store.save(e)) throw new ResponseStatusException(CONFLICT);
        Thread worker=workers.get(id);
        if (worker!=null) worker.interrupt();
        meters.counter("mms.agent.cancel").increment();
        return e.run;
    }

    @Transactional
    public Run confirm(Actor actor,String id) {
        var e=store.get(actor,id,true);
        Run r=e.run;
        if ("CONFIRMED".equals(r.status)) return r;
        if (!"WAITING_CONFIRMATION".equals(r.status) || r.draft==null) throw new ResponseStatusException(CONFLICT);
        var request=new MaterialApplicationCreateRequest();
        request.setMaterialId(((Number)r.draft.get("materialId")).longValue());
        request.setQuantity(((Number)r.draft.get("quantity")).intValue());
        request.setApplyReason((String)r.draft.get("applyReason"));
        request.setUrgency((String)r.draft.get("urgency"));
        r.applicationId=submission.submit(request,actor.id(),"agent-"+r.id).getId();
        r.status="CONFIRMED";
        r.answer="已提交申请 #"+r.applicationId+"，等待主管审核。";
        if (!store.save(e)) throw new ResponseStatusException(CONFLICT);
        meters.counter("mms.agent.confirm").increment();
        return r;
    }
}
