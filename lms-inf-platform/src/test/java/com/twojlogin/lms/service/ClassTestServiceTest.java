package com.twojlogin.lms.service;

import com.twojlogin.lms.dto.*;
import com.twojlogin.lms.entity.*;
import com.twojlogin.lms.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.Authentication;
import org.springframework.web.server.ResponseStatusException;
import java.time.*;
import java.util.*;
import java.util.stream.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.any;

class ClassTestServiceTest {
    CourseModuleRepository modules = mock(CourseModuleRepository.class);
    QuestionRepository questions = mock(QuestionRepository.class);
    ExamAttemptRepository attempts = mock(ExamAttemptRepository.class);
    CourseAccessService access = mock(CourseAccessService.class);
    ClassTestService service = new ClassTestService(modules, questions, attempts, access);
    Authentication auth = mock(Authentication.class);
    CourseModule module;
    User user;
    List<ExamAttempt> stored = new ArrayList<>();
    @BeforeEach void setup() {
        user = new User(); user.setId(1L); user.setRole(Role.STUDENT);
        Course course = new Course(); course.setId(3L); course.setName("Sprawdzian"); course.setPublished(true);
        module = new CourseModule(); module.setId(9L); module.setCourse(course); module.setName("Sieci i systemy");
        module.setSingleAttemptExam(true); module.setExamQuestionCount(50); module.setExamDurationMinutes(30);
        module.setExamOpen(true);
        when(access.currentUser(auth)).thenAnswer(call -> user);
        when(modules.findForExamUpdate(9L)).thenReturn(Optional.of(module));
        List<Question> pool = LongStream.rangeClosed(1, 200).mapToObj(this::question).toList();
        when(questions.findByModuleId(9L)).thenReturn(pool);
        when(attempts.findByUserIdAndAssessmentModuleId(any(), any())).thenAnswer(call -> stored.stream().filter(a -> a.getUser().getId().equals(call.getArgument(0))).findFirst());
        when(attempts.findQuestionSetHashes(9L)).thenAnswer(call -> stored.stream().map(ExamAttempt::getQuestionSetHash).toList());
        when(attempts.save(any())).thenAnswer(call -> {
            ExamAttempt a = call.getArgument(0); if (!stored.contains(a)) stored.add(a); return a;
        });
        when(attempts.findForUpdate(any())).thenAnswer(call -> stored.stream().filter(a -> a.getPublicId().equals(call.getArgument(0))).findFirst());
    }
    Question question(long id) {
        Question q = new Question(); q.setId(id); q.setContent("Pytanie " + id); q.setModule(module);
        q.setSubject(id <= 100 ? "Sieci" : "Systemy"); q.setExamOnly(true);
        q.setAnswers(LongStream.rangeClosed(1, 4).mapToObj(index -> {
            Answer a = new Answer(); org.springframework.test.util.ReflectionTestUtils.setField(a, "id", id * 10 + index); a.setQuestion(q); a.setContent("Opcja " + index); a.setCorrect(index == 1); return a;
        }).toList()); return q;
    }
    ExamAnswerRequest correct(ExamAttemptQuestion q) { return new ExamAnswerRequest(q.getQuestion().getId(), q.getQuestion().getId() * 10 + 1); }
    @Test void drawsFiftyBalancedQuestionsAndNeverLeaksTheKey() throws Exception {
        var dto = service.start(9L, auth);
        assertEquals(50, dto.totalQuestions()); assertEquals(30, dto.durationMinutes());
        assertEquals(30, Duration.between(dto.startedAt(), dto.expiresAt()).toMinutes());
        assertEquals(25, stored.get(0).getQuestions().stream().filter(q -> q.getQuestion().getSubject().equals("Sieci")).count());
        String json = tools.jackson.databind.json.JsonMapper.builder().build().writeValueAsString(dto);
        assertFalse(json.contains("\"correct\"")); assertFalse(json.contains("answeredCorrectly"));
        assertTrue(json.contains("\"deadline\":\"")); assertTrue(json.contains("\"serverTime\":\""));
        assertEquals(0, dto.correctAnswers()); assertNotNull(dto.serverTime()); assertNotNull(dto.deadline());
        var restored = service.getIfClassTest(dto.id(), auth).orElseThrow();
        assertEquals(dto.questions(), restored.questions());
    }
    @Test void refreshAndNewBrowserResumeTheSameAttemptAndClock() {
        var first = service.start(9L, auth);
        var again = service.start(9L, auth);
        assertEquals(first.id(), again.id()); assertEquals(first.expiresAt(), again.expiresAt());
        assertEquals(first.questions(), again.questions()); assertEquals(1, stored.size());
    }
    @Test void eachStudentGetsADifferentFullSet() {
        service.start(9L, auth);
        user = new User(); user.setId(2L); user.setRole(Role.STUDENT);
        service.start(9L, auth);
        assertEquals(2, stored.size()); assertNotEquals(stored.get(0).getQuestionSetHash(), stored.get(1).getQuestionSetHash());
    }
    @Test void answersCanChangeOnlyBeforeSubmissionAndOldNetworkResponsesCannotOverwrite() {
        var first = service.start(9L, auth);
        var question = stored.get(0).getQuestions().get(0);
        var correct = correct(question);
        var wrong = new ExamAnswerRequest(correct.questionId(), correct.answerId() + 1);
        service.saveAnswers(first.id(), new ExamSaveRequest(List.of(wrong), 1), auth);
        service.saveAnswers(first.id(), new ExamSaveRequest(List.of(correct), 2), auth);
        var late = service.saveAnswers(first.id(), new ExamSaveRequest(List.of(wrong), 1), auth);
        assertEquals(List.of(correct), late.savedAnswers()); assertEquals(2, late.answerRevision());
        assertEquals(0, late.correctAnswers());
        var result = service.submitIfClassTest(first.id(), new ExamSubmitRequest(List.of(correct), 0, 3L), auth).orElseThrow();
        assertEquals(1, result.correctAnswers()); assertTrue(result.questions().isEmpty()); assertTrue(result.savedAnswers().isEmpty());
        var forged = service.submitIfClassTest(first.id(), new ExamSubmitRequest(List.of(wrong), 0, 999L), auth).orElseThrow();
        assertEquals(result.correctAnswers(), forged.correctAnswers());
        service.start(9L, auth); assertEquals(1, stored.size());
    }
    @Test void deadlineGradesLastSavedAnswersAndRejectsLateChanges() {
        var first = service.start(9L, auth);
        var question = stored.get(0).getQuestions().get(0);
        service.saveAnswers(first.id(), new ExamSaveRequest(List.of(correct(question)), 1), auth);
        stored.get(0).setExpiresAt(LocalDateTime.now(ZoneOffset.UTC).minusSeconds(1));
        var expired = service.saveAnswers(first.id(), new ExamSaveRequest(List.of(), 2), auth);
        assertEquals(ExamAttemptStatus.EXPIRED, expired.status()); assertEquals(1, expired.correctAnswers());
        assertEquals(1, expired.answerRevision()); assertTrue(expired.questions().isEmpty());
        assertEquals(expired.correctAnswers(), service.submitIfClassTest(first.id(), new ExamSubmitRequest(List.of(), 0, 999L), auth).orElseThrow().correctAnswers());
    }
    @Test void schedulerFinalisesWithoutTheStudentPageRemainingOpen() {
        var first = service.start(9L, auth);
        stored.get(0).setExpiresAt(LocalDateTime.now(ZoneOffset.UTC).minusMinutes(1));
        service.closeExpired(first.id()); assertEquals(ExamAttemptStatus.EXPIRED, stored.get(0).getStatus());
    }
    @Test void anotherStudentCannotReadOrChangeTheAttempt() {
        var first = service.start(9L, auth);
        user = new User(); user.setId(2L); user.setRole(Role.STUDENT);
        assertThrows(ResponseStatusException.class, () -> service.getIfClassTest(first.id(), auth));
        assertThrows(ResponseStatusException.class, () -> service.saveAnswers(first.id(), new ExamSaveRequest(List.of(), 5), auth));
    }
    @Test void unknownQuestionsAndAnswersAreRejected() {
        var first = service.start(9L, auth);
        assertThrows(ResponseStatusException.class, () -> service.saveAnswers(first.id(), new ExamSaveRequest(List.of(new ExamAnswerRequest(999L, 999L)), 1), auth));
        long id = first.questions().get(0).id();
        assertThrows(ResponseStatusException.class, () -> service.saveAnswers(first.id(), new ExamSaveRequest(List.of(new ExamAnswerRequest(id, 999999L)), 1), auth));
        assertEquals(0, stored.get(0).getAnswerRevision());
    }
    @Test void closedTestCannotBeStartedByGuessingItsId() {
        module.setExamOpen(false);
        assertThrows(ResponseStatusException.class, () -> service.start(9L, auth));
        assertTrue(stored.isEmpty());
    }
}
