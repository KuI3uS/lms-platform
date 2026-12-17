package com.twojlogin.lms.controller;

import com.twojlogin.lms.service.ClassTestService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.*;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringJUnitConfig(ClassTestAdminSecurityTest.Config.class)
class ClassTestAdminSecurityTest {
    @Autowired ClassTestAdminController controller;
    @Autowired ClassTestService service;
    @Test void anonymousCannotListOrResetStudents() {
        assertThrows(AuthenticationCredentialsNotFoundException.class, () -> controller.attempts(9L, 0, null));
        assertThrows(AuthenticationCredentialsNotFoundException.class, () -> controller.reset(9L, "id", null, null));
        assertThrows(AuthenticationCredentialsNotFoundException.class, () -> controller.review(9L, null));
        assertThrows(AuthenticationCredentialsNotFoundException.class, () -> controller.review(9L, null, null));
        assertThrows(AuthenticationCredentialsNotFoundException.class, () -> controller.clear(9L, null, null));
        assertThrows(AuthenticationCredentialsNotFoundException.class, () -> controller.previewResetAll(9L, null));
        assertThrows(AuthenticationCredentialsNotFoundException.class, () -> controller.resetAll(9L, null, null));
    }
    @Test @WithMockUser(roles = "STUDENT") void studentsCannotListOrResetAttempts() {
        assertThrows(AccessDeniedException.class, () -> controller.attempts(9L, 0, null));
        assertThrows(AccessDeniedException.class, () -> controller.reset(9L, "id", null, null));
        assertThrows(AccessDeniedException.class, () -> controller.review(9L, null));
        assertThrows(AccessDeniedException.class, () -> controller.review(9L, null, null));
        assertThrows(AccessDeniedException.class, () -> controller.clear(9L, null, null));
        assertThrows(AccessDeniedException.class, () -> controller.previewResetAll(9L, null));
        assertThrows(AccessDeniedException.class, () -> controller.resetAll(9L, null, null));
    }
    @Test @WithMockUser(roles = "ADMIN") void administratorMayListAndReset() {
        controller.attempts(9L, 0, null); controller.reset(9L, "id", null, null);
        verify(service).adminAttempts(9L, 0, null); verify(service).adminReset(9L, "id", null, null);
        controller.review(9L, null); controller.review(9L, null, null); controller.clear(9L, null, null);
        verify(service).reviewSettings(9L, null); verify(service).publishReview(9L, null, null); verify(service).clearPool(9L, null, null);
        controller.previewResetAll(9L, null); controller.resetAll(9L, null, null);
        verify(service).previewResetAll(9L, null); verify(service).adminResetAll(9L, null, null);
    }
    @Configuration @EnableMethodSecurity static class Config {
        @Bean ClassTestService service() { return mock(ClassTestService.class); }
        @Bean ClassTestAdminController controller(ClassTestService service) { return new ClassTestAdminController(service); }
    }
}
