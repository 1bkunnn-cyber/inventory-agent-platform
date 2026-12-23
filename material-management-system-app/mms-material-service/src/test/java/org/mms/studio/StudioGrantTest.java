package org.mms.studio;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.mms.flow.FlowService;
import org.mms.security.CurrentUser;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class StudioGrantTest {
    @Test void readmissionCannotRestoreOldEvidenceOrResumeQueuedWork() throws Exception {
        var db=new JdbcTemplate(new DriverManagerDataSource("jdbc:h2:mem:"+UUID.randomUUID()+";MODE=MySQL;DB_CLOSE_DELAY=-1"));
        db.execute("create table fm_definition(tenant_id bigint,category varchar,uid varchar,revision int)");
        db.execute("create table fm_execution(uid varchar,tenant_id bigint,actor bigint,payload varchar,created_ms bigint)");
        var flow=mock(FlowService.class);
        var queue=mock(StudioQueue.class);
        var user=mock(CurrentUser.class);
        when(user.id()).thenReturn(7L);
        var json=new ObjectMapper();
        var studio=new StudioController(user,flow,db,json,null,null,null,queue,null);
        var runtime=new TeamRuntime(json,db,studio,null);
        when(flow.tenants(7)).thenReturn(List.of(Map.of("id",1,"role","ADMIN","org","HQ")));
        String original=studio.scope(1,7);
        assertEquals("ADMIN:HQ:4f53cda18c2baa0c0354bb5f9a3ecbe5ed12ab4d8e11ba873c2f11161202b945",original);
        String payload=json.writeValueAsString(Map.of("scope",original,"status","QUEUED"));
        db.update("insert into fm_execution values('run',1,7,?,0)",payload);
        var task=new TeamRuntime.Job("team",1,7,original,Map.of(),"planner",Map.of(),1,Map.of());
        assertTrue(runtime.allowed(task));
        assertEquals(1,studio.runs(1).size());
        when(flow.tenants(7)).thenReturn(List.of());
        assertFalse(runtime.allowed(task));
        assertThrows(ResponseStatusException.class,()->studio.runs(1));
        when(flow.tenants(7)).thenReturn(List.of(Map.of("id",1,"role","ADMIN","org","HQ","grantRevision",1L)));
        assertFalse(runtime.allowed(task));
        assertTrue(studio.runs(1).isEmpty());
        assertThrows(ResponseStatusException.class,()->studio.detail(1,"run"));
        var job=new StudioQueue.Job("run",1,7,payload,"{}","{}",1,"worker");
        studio.process(job);
        verify(queue).fail(eq(job),eq("ACCESS"),anyString(),eq(false));
        verifyNoMoreInteractions(queue);
        String renewed=studio.scope(1,7);
        when(flow.tenants(7)).thenReturn(List.of(Map.of("id",1,"role","ADMIN","org","HQ","grantRevision",2L)));
        assertNotEquals(renewed,studio.scope(1,7));
    }
}
