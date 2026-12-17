package com.twojlogin.lms.controller;

import com.twojlogin.lms.dto.*;
import com.twojlogin.lms.entity.*;
import com.twojlogin.lms.repository.*;
import com.twojlogin.lms.service.CourseAccessService;
import org.junit.jupiter.api.*;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SubmissionControllerSecurityTest {
    AnswerRepository answers = mock(AnswerRepository.class);
    SubmissionRepository submissions = mock(SubmissionRepository.class);
    CourseAccessService access = mock(CourseAccessService.class);
    SubmissionController controller = new SubmissionController(answers, submissions, access);
    org.springframework.security.core.Authentication auth;
    CourseModule module;
    Question question;
    Answer answer;

    @BeforeEach void setup() {
        UserDetails principal = org.springframework.security.core.userdetails.User
                .withUsername("student@example.test").password("unused").roles("STUDENT").build();
        auth = new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities());
        SecurityContextHolder.getContext().setAuthentication(auth);
        User user = new User(); user.setId(1L); user.setRole(Role.STUDENT);
        when(access.currentUser(auth)).thenReturn(user);
        module = new CourseModule(); module.setId(10L);
        when(access.requireModuleAccess(10L, auth)).thenReturn(module);
        question = new Question(); question.setId(20L); question.setModule(module);
        answer = new Answer(); ReflectionTestUtils.setField(answer, "id", 30L);
        answer.setQuestion(question); answer.setContent("Opcja"); answer.setCorrect(true);
        when(answers.findById(30L)).thenReturn(Optional.of(answer));
        when(submissions.save(any())).thenAnswer(call -> call.getArgument(0));
    }
    @AfterEach void clear() { SecurityContextHolder.clearContext(); }
    SubmitRequest request() {
        SubmitAnswer item = new SubmitAnswer(); item.questionId = 20L; item.answerId = 30L;
        SubmitRequest result = new SubmitRequest(); result.answers = List.of(item); return result;
    }
    void rejected(SubmitRequest request, int status) {
        assertEquals(status, assertThrows(ResponseStatusException.class,
                () -> controller.submit(10L, request, auth)).getStatusCode().value());
        verify(submissions, never()).save(any());
    }
    @Test void cannotProbeAPrivateExamKeyThroughAnAccessibleTrainingModule() {
        question.setExamOnly(true); rejected(request(), 400);
    }
    @Test void answersCannotBeSmuggledFromAnotherModuleEvenWithinTheSameCourse() {
        CourseModule other = new CourseModule(); other.setId(999L); question.setModule(other);
        rejected(request(), 400);
    }
    @Test void formalExamCannotUseLegacyGradingRegardlessOfQuestionFlag() {
        module.setSingleAttemptExam(true); rejected(request(), 409);
        verifyNoInteractions(answers);
    }
    @Test void retiredQuestionsCannotBeGradedThroughLegacyEndpoint() {
        question.setRetired(true); rejected(request(), 400);
    }
    @Test void questionAndAnswerMustMatch() {
        var request = request(); request.answers.get(0).questionId = 21L; rejected(request, 400);
    }
    @Test void duplicateQuestionsCannotInflateScore() {
        var request = request(); request.answers = List.of(request.answers.get(0), request.answers.get(0));
        rejected(request, 400);
    }
    @Test void emptyNullAndInvalidAnswersDoNotCreateResults() {
        rejected(null, 400);
        SubmitRequest empty = new SubmitRequest(); empty.answers = List.of(); rejected(empty, 400);
        empty.answers = null; rejected(empty, 400);
        empty.answers = Collections.singletonList(null); rejected(empty, 400);
        var invalid = request(); invalid.answers.get(0).answerId = null; rejected(invalid, 400);
    }
    @Test void normalTrainingQuizStillWorksAndIsGradedOnServer() {
        var result = controller.submit(10L, request(), auth);
        assertEquals(1, result.correctAnswers()); assertEquals(100.0, result.percentage());
    }
}
