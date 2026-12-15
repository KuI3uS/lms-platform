package com.twojlogin.lms.controller;

import com.twojlogin.lms.service.QuestionImportService;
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

@SpringJUnitConfig(QuestionImportSecurityTest.Config.class)
class QuestionImportSecurityTest {
    @Autowired QuestionImportController controller;
    @Autowired QuestionImportService service;
    @Test void anonymousCannotReadTheAnswerKeyOrImport() {
        assertThrows(AuthenticationCredentialsNotFoundException.class, () -> controller.preview(1L, null));
        assertThrows(AuthenticationCredentialsNotFoundException.class, () -> controller.save(1L, null));
        assertThrows(AuthenticationCredentialsNotFoundException.class, () -> controller.settings(1L));
        assertThrows(AuthenticationCredentialsNotFoundException.class, () -> controller.updateSettings(1L, null));
        assertThrows(AuthenticationCredentialsNotFoundException.class, () -> controller.availability(1L, null));
    }
    @Test @WithMockUser(roles = "STUDENT") void studentCannotReadTheAnswerKeyOrImport() {
        assertThrows(AccessDeniedException.class, () -> controller.preview(1L, null));
        assertThrows(AccessDeniedException.class, () -> controller.save(1L, null));
        assertThrows(AccessDeniedException.class, () -> controller.settings(1L));
        assertThrows(AccessDeniedException.class, () -> controller.updateSettings(1L, null));
        assertThrows(AccessDeniedException.class, () -> controller.availability(1L, null));
    }
    @Test @WithMockUser(roles = "ADMIN") void administratorMayPreviewAndSave() {
        controller.preview(1L, null); controller.save(1L, null);
        var update = new com.twojlogin.lms.dto.QuestionImportDto.UpdateSettings(35, 40);
        controller.updateSettings(1L, update);
        verify(service).updateSettings(1L, update);
        verify(service).preview(1L, null); verify(service).save(1L, null);
    }
    @Configuration @EnableMethodSecurity static class Config {
        @Bean QuestionImportService service() { return mock(QuestionImportService.class); }
        @Bean QuestionImportController controller(QuestionImportService service) { return new QuestionImportController(service); }
    }
}
