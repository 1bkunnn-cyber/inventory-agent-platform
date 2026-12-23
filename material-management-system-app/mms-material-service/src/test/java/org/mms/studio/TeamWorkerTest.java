package org.mms.studio;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TeamWorkerTest {
    private final TeamRuntime runtime=mock(TeamRuntime.class);
    private final SimpleMeterRegistry meters=new SimpleMeterRegistry();
    private final TeamWorker worker=new TeamWorker(runtime,mock(TeamExperts.class),meters);

    @Test void onePollFillsFourSlotsWithoutClaimingAhead() throws Exception {
        var entered=new CountDownLatch(4);
        var release=new CountDownLatch(1);
        var claims=new AtomicInteger();
        when(runtime.claim()).thenAnswer(call->{
            int i=claims.incrementAndGet();
            return i>4?null:new TeamRuntime.Job("team"+i,i,1,"scope",Map.of(),"planner",Map.of(),i==4?2:1,Map.of());
        });
        when(runtime.allowed(any())).thenAnswer(call->{
            entered.countDown();
            release.await();
            return false;
        });
        try{
            worker.poll();
            assertTrue(entered.await(5,TimeUnit.SECONDS));
            worker.poll();
            assertEquals(4,claims.get());
            assertEquals(3.0,meters.get("flowmind.team.claims").tag("kind","initial").counter().count());
            assertEquals(1.0,meters.get("flowmind.team.claims").tag("kind","retry").counter().count());
        }finally{
            release.countDown();
        }
        verify(runtime,timeout(5000).times(4)).complete(any(),isNull(),eq("SCOPE_CHANGED"),eq(false));
        verify(runtime,timeout(5000).times(8)).claim();
    }

    @Test void unknownCommitOutcomeDoesNotTriggerASecondCompletion(){
        var job=new TeamRuntime.Job("team",1,1,"scope",Map.of(),"planner",Map.of(),1,Map.of());
        when(runtime.claim()).thenReturn(job,(TeamRuntime.Job)null);
        when(runtime.allowed(job)).thenReturn(true);
        doThrow(new org.springframework.transaction.TransactionSystemException("lost acknowledgement"))
            .when(runtime).complete(eq(job),anyMap(),isNull(),eq(false));
        worker.poll();
        verify(runtime,timeout(5000)).complete(eq(job),anyMap(),isNull(),eq(false));
        verify(runtime,after(150).times(1)).complete(eq(job),any(),any(),anyBoolean());
        assertEquals(1,meters.get("flowmind.worker.errors").tag("queue","team").tag("stage","poll").counter().count());
    }

    @Test void idlePollOnlyProbesOnce(){
        worker.poll();
        verify(runtime,timeout(5000)).claim();
        verify(runtime,after(100).times(1)).claim();
    }
}
