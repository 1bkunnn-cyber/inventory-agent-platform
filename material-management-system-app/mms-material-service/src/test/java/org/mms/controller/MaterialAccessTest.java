package org.mms.controller;

import org.junit.jupiter.api.Test;
import org.mms.pojo.entity.MaterialApplication;
import org.mms.pojo.entity.User;
import org.mms.security.CurrentUser;
import org.mms.service.MaterialApplicationService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MaterialAccessTest {
    @Test
    void analysisFiltersBeforeGroupingAndProtectsOtherOperators() {
        var db = new JdbcTemplate(new DriverManagerDataSource("jdbc:h2:mem:analysis;MODE=MySQL;DB_CLOSE_DELAY=-1"));
        db.execute("CREATE TABLE warehouses(id bigint PRIMARY KEY, name varchar)");
        db.execute("CREATE TABLE materials(id bigint PRIMARY KEY, name varchar, warehouse_id bigint, material_number varchar, quantity int)");
        db.execute("CREATE TABLE stock_outs(material_id bigint, quantity int, outbound_time timestamp, status varchar, operator_id bigint)");
        db.update("INSERT INTO warehouses VALUES(1,'东仓'),(2,'西仓')");
        db.update("""
                INSERT INTO materials VALUES(1,'纸',1,'M%1',3),(2,'笔',1,'M02',7),(3,'尺',1,'M03',30),
                (4,'胶带',1,'M04',31),(5,'手套',1,'M05',0),(6,'纸',2,'M06',4)
                """);
        for (int i = 7; i <= 27; i++)
            db.update("INSERT INTO materials VALUES(?, '墨水',1,?,1)", i, "M" + i);
        LocalDateTime now = LocalDateTime.now();
        for (int i = 1; i <= 4; i++)
            db.update("INSERT INTO stock_outs VALUES(?,30,?,'通过',?)", i, now.minusDays(1), i == 1 ? 7 : 8);
        db.update("""
                INSERT INTO stock_outs VALUES(6,20,?,'APPROVED',8),(1,90,?,'待审核',7),
                (1,90,?,'通过',7),(1,90,?,'通过',7)
                """, now, now, now.plusDays(1), now.minusDays(31));
        var auth = mock(CurrentUser.class);
        doCallRealMethod().when(auth).check(anyBoolean());
        var viewer = new User();
        viewer.setId(7L);
        viewer.setRole("EMPLOYEE");
        when(auth.user()).thenReturn(viewer);
        var report = new InventoryReportController(auth, db);
        assertEquals(403, assertThrows(ResponseStatusException.class, () -> report.analysis(null, "", 0, 1)).getStatusCode().value());
        viewer.setRole("MANAGER");
        assertThrows(ResponseStatusException.class, () -> report.analysis(null, "", 6, 1));
        assertThrows(ResponseStatusException.class, () -> report.analysis(null, "", 0, 0));
        var all = report.analysis(null, "", 0, 1).getData();
        assertArrayEquals(new long[]{27,2,2,1,1,21}, all.counts());
        assertEquals(20, all.records().size());
        assertEquals(5, all.records().getFirst().id());
        assertEquals(31, all.trend().size());
        assertEquals(0, all.trend().getFirst().quantity());
        assertEquals(140, all.trend().stream().mapToLong(InventoryReportController.DailyIssue::quantity).sum());
        var warning = report.analysis(1L, "", 2, 1).getData();
        assertArrayEquals(new long[]{26,2,1,1,1,21}, warning.counts());
        assertEquals(1, warning.records().size());
        assertEquals(2, warning.records().getFirst().id());
        assertEquals(120, warning.trend().stream().mapToLong(InventoryReportController.DailyIssue::quantity).sum());
        assertEquals(27, report.analysis(null, "", 5, 2).getData().records().getFirst().id());
        assertTrue(report.analysis(null, "", 5, 3).getData().records().isEmpty());
        assertEquals(1, report.analysis(null, "m%", 0, 1).getData().counts()[0]);
        viewer.setRole("ADMIN");
        var personal = report.analysis(null, "", 0, 1).getData();
        assertArrayEquals(new long[]{27,2,0,0,0,25}, personal.counts());
        assertEquals(30, personal.trend().stream().mapToLong(InventoryReportController.DailyIssue::quantity).sum());
    }

    @Test
    void employeeReadsOnlyOwnApplicationsAndCannotApproveOrWriteCatalog() {
        CurrentUser auth = mock(CurrentUser.class);
        doCallRealMethod().when(auth).check(anyBoolean());
        User employee = new User();
        employee.setId(7L);
        employee.setRole("EMPLOYEE");
        when(auth.user()).thenReturn(employee);
        when(auth.id()).thenReturn(7L);
        var service = mock(MaterialApplicationService.class);
        var controller = new MaterialApplicationController();
        ReflectionTestUtils.setField(controller, "currentUser", auth);
        ReflectionTestUtils.setField(controller, "applicationService", service);
        var mine = new MaterialApplication();
        mine.setApplicant(employee);
        var other = new MaterialApplication();
        var colleague = new User();
        colleague.setId(9L);
        other.setApplicant(colleague);
        var lists = mock(org.mms.repository.InventoryLists.class);
        ReflectionTestUtils.setField(controller, "lists", lists);
        doReturn(List.of(mine), List.of(mine, other)).when(lists).all(org.mms.repository.InventoryLists.View.APPLICATIONS, employee);
        when(service.getById(2L)).thenReturn(other);
        assertEquals(1, controller.list().getData().size());
        assertEquals(403, assertThrows(ResponseStatusException.class, () -> controller.getById(2L)).getStatusCode().value());
        assertEquals(403, assertThrows(ResponseStatusException.class, () -> controller.review(null)).getStatusCode().value());
        var catalog = new MaterialController();
        ReflectionTestUtils.setField(catalog, "currentUser", auth);
        assertEquals(403, assertThrows(ResponseStatusException.class, () -> catalog.delete(1L)).getStatusCode().value());

        employee.setRole("MANAGER");
        assertEquals(2, controller.list().getData().size());
        assertEquals(9L, controller.getById(2L).getData().getApplicantId());
    }
}
