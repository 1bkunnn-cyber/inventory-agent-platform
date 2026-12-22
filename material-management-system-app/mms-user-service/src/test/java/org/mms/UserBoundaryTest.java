package org.mms;

import org.junit.jupiter.api.Test;
import org.mms.exception.BusinessException;
import org.mms.pojo.entity.*;
import org.mms.pojo.request.*;
import org.mms.repository.*;
import org.mms.security.CurrentUser;
import org.mms.service.impl.*;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class UserBoundaryTest {
    @Test
    void identityHeadersCannotAuthenticate() {
        var request = new org.springframework.mock.web.MockHttpServletRequest();
        request.addHeader("X-User-Id", "1");
        request.addHeader("X-User-Role", "MANAGER");
        var actor = new CurrentUser(request, mock(jakarta.persistence.EntityManager.class), "a".repeat(64));
        assertThrows(ResponseStatusException.class, actor::id);
    }

    @Test
    void changeRequiresCurrentAccountAndOldPassword() {
        var actor = mock(CurrentUser.class);
        doCallRealMethod().when(actor).check(anyBoolean());
        var user = new User();
        user.setId(1L);
        var encoder = new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder(4);
        user.setPassword(encoder.encode("before"));
        when(actor.user()).thenReturn(user);
        var service = new UserServiceImpl();
        ReflectionTestUtils.setField(service, "actor", actor);
        ReflectionTestUtils.setField(service, "passwordEncoder", encoder);
        ReflectionTestUtils.setField(service, "userRepository", mock(UserRepository.class));
        var request = new UserUpdateRequest();
        request.setId(2L);
        request.setPassword("after");
        assertThrows(ResponseStatusException.class, () -> service.updatePassword(request));
        request.setId(1L);
        request.setOldPassword("wrong");
        assertThrows(BusinessException.class, () -> service.updatePassword(request));
        request.setOldPassword("before");
        service.updatePassword(request);
        assertTrue(encoder.matches("after", user.getPassword()));
    }
}
