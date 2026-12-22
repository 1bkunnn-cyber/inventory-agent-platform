package org.mms.studio;

import java.util.concurrent.Semaphore;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@lombok.RequiredArgsConstructor
@lombok.extern.slf4j.Slf4j
public class StudioWorker {
    private final StudioQueue queue;
    private final StudioController studio;
    private final Semaphore slots=new Semaphore(2);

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
                log.warn("Studio worker failed, lease recovery enabled",failure);
            }finally{
                slots.release();
            }
        });
    }
}
