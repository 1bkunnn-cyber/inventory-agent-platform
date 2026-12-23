package org.mms.studio;

import java.util.concurrent.Semaphore;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@lombok.RequiredArgsConstructor
@lombok.extern.slf4j.Slf4j
public class StudioWorker {
    private final StudioQueue queue;
    private final io.micrometer.core.instrument.MeterRegistry meters;
    private final StudioController studio;
    private final Semaphore slots=new Semaphore(2);

    @jakarta.annotation.PostConstruct
    void registerMetrics(){
        meters.counter("flowmind.worker.fenced","queue","studio");
        for(String stage:java.util.List.of("poll","heartbeat"))
            meters.counter("flowmind.worker.errors","queue","studio","stage",stage);
    }

    private void heartbeat(StudioQueue.Job job){
        // Bound renewal so a stuck external call cannot keep a job forever.
        try{
            for(int i=0;i<10;i++){
                Thread.sleep(15000);
                if(!queue.renew(job))return;
            }
        }catch(InterruptedException stopped){
            Thread.currentThread().interrupt();
        }catch(RuntimeException ex){
            meters.counter("flowmind.worker.errors","queue","studio","stage","heartbeat").increment();
            log.warn("Could not renew Studio lease {}",job.id(),ex);
        }
    }

    @Scheduled(fixedDelayString="${studio.worker.poll-ms:500}")
    public void poll(){
        if(!slots.tryAcquire())return;
        Thread.startVirtualThread(()->{
            try{
                var job=queue.claim();
                if(job!=null){
                    Thread renewer=Thread.startVirtualThread(()->heartbeat(job));
                    try{studio.process(job);}
                    finally{renewer.interrupt();}
                }
            }catch(RuntimeException failure){
                meters.counter("flowmind.worker.errors","queue","studio","stage","poll").increment();
                log.warn("Studio worker failed, lease recovery enabled",failure);
            }finally{
                slots.release();
            }
        });
    }
}
