package org.mms.studio;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TeamQueueTest {
    final JdbcTemplate db=mock(JdbcTemplate.class);
    final SimpleMeterRegistry meters=new SimpleMeterRegistry();
    final TeamQueue queue=new TeamQueue(db,meters,2);

    @Test void samplingRetainsLastGoodReadingOnFailure(){
        when(db.queryForObject(contains("MIN(deadline)"),eq(Long.class)))
            .thenReturn(71L).thenThrow(new IllegalStateException()).thenReturn(0L);
        var age=meters.get("flowmind.team.overdue.seconds").gauge();
        var timestamp=meters.get("flowmind.team.sample.timestamp.seconds").gauge();
        assertEquals(0,timestamp.value());
        queue.sample();
        double first=timestamp.value();
        assertTrue(first>0);
        assertThrows(IllegalStateException.class,queue::sample);
        assertEquals(first,timestamp.value());
        assertEquals(71,age.value());
        queue.sample();
        assertEquals(0,age.value());
    }

    @Test void admissionIncludesThePendingInsert(){
        assertThrows(IllegalArgumentException.class,()->new TeamQueue(db,meters,0));
        when(db.queryForObject(anyString(),eq(Long.class),eq(7L))).thenReturn(2L,3L);
        queue.checkInserted(7);
        assertThrows(TeamQueue.Full.class,()->queue.checkInserted(7));
        assertEquals(1.0,meters.get("flowmind.team.rejected").counter().count());
    }

    @Test void lockedParentYieldsItsTurn(){
        when(db.queryForList(contains("last_tenant"),eq(Long.class))).thenReturn(List.of(4L));
        when(db.queryForList(contains("t.tenant_id"),eq(4L)))
            .thenReturn(List.of(Map.of("uid","busy","tenant_id",5L)));
        assertNull(queue.next());
        verify(db).update(contains("SET last_tenant"),eq(5L));
        verify(db).queryForList(contains("SKIP LOCKED"),eq("busy"));
    }
}
