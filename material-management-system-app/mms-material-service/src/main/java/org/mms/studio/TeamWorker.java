package org.mms.studio;

import java.util.*;
import java.util.concurrent.Semaphore;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
@lombok.RequiredArgsConstructor
@lombok.extern.slf4j.Slf4j
public class TeamWorker {
    private final TeamRuntime runtime;
    private final TeamExperts experts;
    private final io.micrometer.core.instrument.MeterRegistry meters;
    private final Semaphore slots=new Semaphore(4);

    @Scheduled(fixedDelayString="${studio.team.poll-ms:250}")
    public void poll(){
        if(!slots.tryAcquire())return;
        Thread.startVirtualThread(()->{
            try{
                // Drain a bounded burst while work exists. Keep the idle poll rate and slot limit.
                for(int i=0;i<32;i++){
                    var job=runtime.claim();
                    if(job==null)return;
                    meters.counter("flowmind.team.claims","kind",job.attempt()==1?"initial":"retry").increment();
                    Thread pulse=Thread.startVirtualThread(()->heartbeat(job));
                    try{execute(job);}
                    finally{pulse.interrupt();}
                }
            }catch(RuntimeException error){
                log.warn("Team scheduler failed, leases will expire",error);
            }finally{slots.release();}
        });
    }

    private void heartbeat(TeamRuntime.Job job){
        try{
            for(int i=0;i<3;i++){
                Thread.sleep(15000);
                if(!runtime.renew(job))return;
            }
        }catch(InterruptedException stopped){
            Thread.currentThread().interrupt();
        }catch(RuntimeException error){
            log.warn("Team lease renewal failed {}",job.id(),error);
        }
    }

    private void execute(TeamRuntime.Job job){
        try{
            if(!runtime.allowed(job)){
                runtime.complete(job,null,"SCOPE_CHANGED",false);
                return;
            }
            Map<String,Object> result=job.node().equals("planner")
                ? Map.of("plan",experts.plan(job.tenant(),job.actor(),job.input()),"summary","已生成协作计划")
                : experts.execute(job.tenant(),job.actor(),job.input(),job.spec(),job.results());
            runtime.complete(job,result,null,false);
        }catch(ResponseStatusException error){
            int status=error.getStatusCode().value();
            runtime.complete(job,null,"HTTP_"+status,status>=500 || status==429 || status==408);
        }catch(RuntimeException error){
            log.warn("Team task failed {} {}",job.id(),job.node(),error);
            runtime.complete(job,null,"EXECUTION",true);
        }
    }
}
