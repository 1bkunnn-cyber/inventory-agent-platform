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

    @Scheduled(fixedDelayString="${studio.worker.poll-ms:500}")
    public void poll(){
        if(!slots.tryAcquire())return;
        Thread.startVirtualThread(()->{
            try{
                var job=queue.claim();
                if(job!=null)studio.process(job);
            }catch(RuntimeException failure){
                log.warn("Studio worker failed, lease recovery enabled",failure);
            }finally{
                slots.release();
            }
        });
    }
}
