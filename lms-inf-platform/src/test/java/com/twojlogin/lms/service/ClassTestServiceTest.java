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
    UserRepository users = mock(UserRepository.class);
    ClassTestService service = new ClassTestService(modules, questions, attempts, access, users);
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
        when(users.findByIdForUpdate(any())).thenAnswer(call -> Optional.of(user));
        when(modules.findForExamUpdate(9L)).thenReturn(Optional.of(module));
        List<Question> pool = LongStream.rangeClosed(1, 200).mapToObj(this::question).toList();
        when(questions.findByModuleId(9L)).thenReturn(pool);
        when(attempts.findByUserIdAndAssessmentModuleId(any(), any())).thenAnswer(call -> stored.stream().filter(a -> a.getUser().getId().equals(call.getArgument(0)) && Objects.equals(a.getAssessmentModuleId(), call.getArgument(1))).findFirst());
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

    ExamFocusRequest departure() { return new ExamFocusRequest(UUID.randomUUID().toString(), "HIDDEN"); }
    @Test void firstTwoWarnThirdTerminatesAndBlocksAccountForOneHour() {
        var first = service.start(9L, auth);
        var answers = stored.get(0).getQuestions().stream().map(this::correct).toList();
        service.saveAnswers(first.id(), new ExamSaveRequest(answers, 1), auth);
        var one = service.focusEvent(first.id(), departure(), auth);
        assertEquals(1, one.tabSwitchCount()); assertEquals(ExamAttemptStatus.IN_PROGRESS, one.status());
        assertEquals(0, one.correctAnswers());
        var two = service.focusEvent(first.id(), departure(), auth);
        assertEquals(2, two.tabSwitchCount()); assertEquals(ExamAttemptStatus.IN_PROGRESS, two.status());
        Instant before = Instant.now();
        var three = service.focusEvent(first.id(), departure(), auth);
        assertEquals(3, three.tabSwitchCount()); assertTrue(three.focusTerminated()); assertFalse(three.passed());
        assertEquals(50, three.correctAnswers()); assertTrue(three.questions().isEmpty());
        assertTrue(three.blockedUntil().isAfter(before.plusSeconds(3599)));
        assertTrue(three.blockedUntil().isBefore(Instant.now().plusSeconds(3601)));
        assertThrows(ResponseStatusException.class, () -> service.start(9L, auth));
        var repeated = service.focusEvent(first.id(), departure(), auth);
        assertEquals(three.blockedUntil(), repeated.blockedUntil());
        assertEquals(3, repeated.tabSwitchCount());
    }
    @Test void repeatedNetworkRequestsDoNotAddWarningsAndSubmitCannotResetThem() {
        var first = service.start(9L, auth);
        var event = departure();
        service.focusEvent(first.id(), event, auth); service.focusEvent(first.id(), event, auth);
        assertEquals(1, stored.get(0).getTabSwitchCount());
        var result = service.submitIfClassTest(first.id(), new ExamSubmitRequest(List.of(), 0, 1L), auth).orElseThrow();
        assertEquals(1, result.tabSwitchCount()); assertFalse(result.focusTerminated());
        assertFalse(service.focusEvent(first.id(), departure(), auth).focusTerminated());
        assertNull(user.getClassTestBlockedUntil());
    }
    @Test void cooldownCannotBeBypassedWithAnotherModuleAndRetryPreservesTheOldAttempt() {
        var first = service.start(9L, auth);
        service.focusEvent(first.id(), departure(), auth); service.focusEvent(first.id(), departure(), auth);
        service.focusEvent(first.id(), departure(), auth);
        CourseModule other = new CourseModule(); other.setId(10L); other.setCourse(module.getCourse()); other.setSingleAttemptExam(true); other.setExamOpen(true);
        when(modules.findForExamUpdate(10L)).thenReturn(Optional.of(other));
        assertThrows(ResponseStatusException.class, () -> service.start(10L, auth));
        user.setClassTestBlockedUntil(LocalDateTime.now(ZoneOffset.UTC).minusSeconds(1));
        // Production flush persists the archived row before creating its replacement.
        var retry = service.start(9L, auth);
        assertNotEquals(first.id(), retry.id()); assertEquals(0, retry.tabSwitchCount());
        assertEquals(2, stored.size()); assertNull(stored.get(0).getAssessmentModuleId());
        assertEquals(9L, stored.get(0).getArchivedAssessmentModuleId()); assertTrue(stored.get(0).isFocusTerminated());
        assertNotEquals(stored.get(0).getQuestionSetHash(), stored.get(1).getQuestionSetHash());
        assertEquals(ExamAttemptStatus.SUBMITTED, service.getIfClassTest(first.id(), auth).orElseThrow().status());
    }
    @Test void invalidFocusEventsAndAnotherUsersReportsAreRejected() {
        var first = service.start(9L, auth);
        assertThrows(ResponseStatusException.class, () -> service.focusEvent(first.id(), new ExamFocusRequest("bad", "HIDDEN"), auth));
        assertThrows(ResponseStatusException.class, () -> service.focusEvent(first.id(), new ExamFocusRequest(UUID.randomUUID().toString(), "https://example.com"), auth));
        user = new User(); user.setId(2L);
        assertThrows(ResponseStatusException.class, () -> service.focusEvent(first.id(), departure(), auth));
        assertThrows(ResponseStatusException.class, () -> service.focusStatus(first.id(), auth));
        assertEquals(0, stored.get(0).getTabSwitchCount());
    }
    @Test void closingHidesStudentCardIncludingExistingAttemptsButAllowsAlreadyStartedWork() {
        when(modules.findClassTestModules()).thenReturn(List.of(module));
        when(access.hasAccess(user, module.getCourse())).thenReturn(true);
        when(access.hasLevelAccess(user, module)).thenReturn(true);
        assertEquals(1, service.available(auth, "pl").size());
        var first = service.start(9L, auth);
        module.setExamOpen(false);
        assertTrue(service.available(auth, "pl").isEmpty());
        assertEquals(first.id(), service.start(9L, auth).id());
        assertEquals(ExamAttemptStatus.SUBMITTED, service.submitIfClassTest(first.id(), new ExamSubmitRequest(List.of(), 0, 1L), auth).orElseThrow().status());
        module.setExamOpen(true);
        assertEquals("SUBMITTED", service.available(auth, "pl").get(0).status());
        module.setExamOpen(false);
        when(access.isAdmin(user)).thenReturn(true);
        assertEquals(1, service.available(auth, "pl").size());
    }
    @Test void listsCooldownAndRetakeAvailabilityUsingServerTime() {
        when(modules.findClassTestModules()).thenReturn(List.of(module));
        when(access.hasAccess(user, module.getCourse())).thenReturn(true);
        when(access.hasLevelAccess(user, module)).thenReturn(true);
        var first = service.start(9L, auth);
        service.focusEvent(first.id(), departure(), auth); service.focusEvent(first.id(), departure(), auth);
        service.focusEvent(first.id(), departure(), auth);
        var summary = service.available(auth, "pl").get(0);
        assertEquals("COOLDOWN", summary.status()); assertNotNull(summary.blockedUntil());
        user.setClassTestBlockedUntil(LocalDateTime.now(ZoneOffset.UTC).minusSeconds(1));
        assertEquals("RETRY_AVAILABLE", service.available(auth, "pl").get(0).status());
    }
}
