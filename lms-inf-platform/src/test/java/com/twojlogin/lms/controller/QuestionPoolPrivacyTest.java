package com.twojlogin.lms.controller;

import com.twojlogin.lms.entity.*;
import com.twojlogin.lms.repository.*;
import com.twojlogin.lms.service.CourseAccessService;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.Authentication;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class QuestionPoolPrivacyTest {
    @Test void studentCannotFetchPrivatePoolFromTheOrdinaryModuleEndpoint() {
        var questions = mock(QuestionRepository.class);
        var modules = mock(CourseModuleRepository.class);
        var access = mock(CourseAccessService.class);
        var attempts = mock(ExamAttemptQuestionRepository.class);
        var auth = mock(Authentication.class);
        User user = new User(); user.setId(1L);
        when(access.currentUser(auth)).thenReturn(user);
        CourseModule module = new CourseModule(); module.setId(3L);
        when(access.requireModuleAccess(3L, auth)).thenReturn(module);
        Question training = new Question(); training.setId(1L); training.setAnswers(List.of());
        Question privateQuestion = new Question(); privateQuestion.setId(2L); privateQuestion.setExamOnly(true); privateQuestion.setAnswers(List.of());
        when(questions.findByModuleId(3L)).thenReturn(List.of(training, privateQuestion));
        var controller = new QuestionController(questions, modules, access, attempts);
        assertEquals(List.of(1L), controller.getByModule(3L, auth).stream().map(q -> q.id()).toList());
        module.setSingleAttemptExam(true);
        assertTrue(controller.getByModule(3L, auth).isEmpty());
        when(access.isAdmin(user)).thenReturn(true);
        assertEquals(2, controller.getByModule(3L, auth).size());
    }
}
