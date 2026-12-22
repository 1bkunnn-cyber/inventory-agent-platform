package org.mms.controller;

import org.junit.jupiter.api.Test;
import org.mms.pojo.entity.MaterialApplication;
import org.mms.pojo.entity.User;
import org.mms.security.CurrentUser;
import org.mms.service.MaterialApplicationService;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MaterialAccessTest {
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
