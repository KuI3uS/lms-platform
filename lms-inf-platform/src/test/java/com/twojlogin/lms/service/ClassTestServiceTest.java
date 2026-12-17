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
    ExamAttemptQuestionRepository attemptItems = mock(ExamAttemptQuestionRepository.class);
    ClassTestService service = new ClassTestService(modules, questions, attempts, access, users, attemptItems);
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
        when(users.findByIdForUpdate(any())).thenAnswer(call -> stored.stream().map(ExamAttempt::getUser)
                .filter(student -> student.getId().equals(call.getArgument(0))).findFirst().or(() -> Optional.of(user)));
        when(attempts.findOwnerIdByPublicId(any())).thenAnswer(call -> stored.stream()
                .filter(a -> a.getPublicId().equals(call.getArgument(0))).map(a -> a.getUser().getId()).findFirst());
        when(modules.findForExamUpdate(9L)).thenReturn(Optional.of(module));
        when(modules.findById(9L)).thenReturn(Optional.of(module));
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
    @Test void publishedPaidClassTestIsVisibleAndStartableWithoutBuyingTheCourse() {
        module.getCourse().setPrice(java.math.BigDecimal.TEN);
        when(modules.findClassTestModules()).thenReturn(List.of(module));
        assertFalse(access.hasAccess(user, module.getCourse()));
        assertEquals("READY", service.available(auth, "pl").get(0).status());
        assertEquals(50, service.start(9L, auth).totalQuestions());
        verify(access).requireExamModuleAccess(9L, auth);
        verify(access, never()).requireModuleAccess(any(), any());
        assertTrue(service.available(auth, "en").isEmpty());
        module.getCourse().setPublished(false);
        assertTrue(service.available(auth, "pl").isEmpty());
    }
    @Test void unpublishingCourseAlsoClosesDirectAccessAndReviewForStudentsButNotAdmin() {
        var first = service.start(9L, auth);
        module.getCourse().setPublished(false);
        assertEquals(410, assertThrows(ResponseStatusException.class,
                () -> service.getIfClassTest(first.id(), auth)).getStatusCode().value());
        assertEquals(410, assertThrows(ResponseStatusException.class,
                () -> service.saveAnswers(first.id(), new ExamSaveRequest(List.of(), 1), auth)).getStatusCode().value());
        assertEquals(410, assertThrows(ResponseStatusException.class,
                () -> service.review(first.id(), auth)).getStatusCode().value());
        when(access.isAdmin(user)).thenReturn(true);
        assertEquals(first.id(), service.getIfClassTest(first.id(), auth).orElseThrow().id());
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
    @Test void closingHidesExistingAttemptsScoresAndReviewsAndBlocksEveryStudentEndpoint() {
        when(modules.findClassTestModules()).thenReturn(List.of(module));
        when(access.hasAccess(user, module.getCourse())).thenReturn(true);
        when(access.hasLevelAccess(user, module)).thenReturn(true);
        assertEquals(1, service.available(auth, "pl").size());
        var first = service.start(9L, auth);
        module.setExamOpen(false);
        assertTrue(service.available(auth, "pl").isEmpty());
        assertEquals(410, assertThrows(ResponseStatusException.class, () -> service.start(9L, auth)).getStatusCode().value());
        assertEquals(410, assertThrows(ResponseStatusException.class, () -> service.getIfClassTest(first.id(), auth)).getStatusCode().value());
        assertEquals(410, assertThrows(ResponseStatusException.class, () -> service.review(first.id(), auth)).getStatusCode().value());
        assertEquals(410, assertThrows(ResponseStatusException.class, () -> service.focusStatus(first.id(), auth)).getStatusCode().value());
        assertEquals(410, assertThrows(ResponseStatusException.class, () -> service.focusEvent(first.id(), departure(), auth)).getStatusCode().value());
        assertEquals(410, assertThrows(ResponseStatusException.class, () -> service.saveAnswers(first.id(), new ExamSaveRequest(List.of(), 1), auth)).getStatusCode().value());
        assertEquals(410, assertThrows(ResponseStatusException.class, () -> service.submitIfClassTest(first.id(), new ExamSubmitRequest(List.of(), 0, 1L), auth)).getStatusCode().value());
        assertEquals(ExamAttemptStatus.IN_PROGRESS, stored.get(0).getStatus());
        module.setExamOpen(true);
        assertEquals(first.id(), service.start(9L, auth).id());
        assertEquals(ExamAttemptStatus.SUBMITTED, service.submitIfClassTest(first.id(), new ExamSubmitRequest(List.of(), 0, 1L), auth).orElseThrow().status());
        assertEquals("SUBMITTED", service.available(auth, "pl").get(0).status());
        module.setExamOpen(false);
        when(access.isAdmin(user)).thenReturn(true);
        assertTrue(service.available(auth, "pl").isEmpty());
        assertEquals(first.id(), service.getIfClassTest(first.id(), auth).orElseThrow().id());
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
        module.setExamQuestionCount(41); module.setExamDurationMinutes(45);
        user.setClassTestBlockedUntil(LocalDateTime.now(ZoneOffset.UTC).minusSeconds(1));
        assertEquals("RETRY_AVAILABLE", service.available(auth, "pl").get(0).status());
        assertEquals(41, service.available(auth, "pl").get(0).questionCount());
        assertEquals(45, service.available(auth, "pl").get(0).durationMinutes());
    }
    @Test void administratorCanResetOneStudentWithoutDeletingHistoryOrOpeningTheTest() {
        var first = service.start(9L, auth);
        var original = stored.get(0); User student = user;
        service.saveAnswers(first.id(), new ExamSaveRequest(List.of(correct(original.getQuestions().get(0))), 1), auth);
        student.setClassTestBlockedUntil(LocalDateTime.now(ZoneOffset.UTC).plusMinutes(60));
        module.setExamOpen(false);
        user = new User(); user.setId(99L); user.setRole(Role.ADMIN); when(access.isAdmin(user)).thenReturn(true);
        var request = new ClassTestAdminDto.ResetRequest("Awaria połączenia podczas testu");
        assertTrue(service.adminReset(9L, first.id(), request, auth).reset());
        assertEquals(1, stored.size()); assertEquals(1, original.getCorrectAnswers());
        assertEquals(ExamAttemptStatus.SUBMITTED, original.getStatus()); assertFalse(original.isPassed());
        assertNotNull(original.getAdminResetAt()); assertEquals(99L, original.getAdminResetByUserId());
        assertEquals(request.reason(), original.getAdminResetReason()); assertNull(student.getClassTestBlockedUntil());
        assertNull(original.getAssessmentModuleId()); assertEquals(9L, original.getArchivedAssessmentModuleId());
        assertFalse(module.isExamOpen());
        var resetAt = original.getAdminResetAt();
        service.adminReset(9L, first.id(), request, auth); assertEquals(resetAt, original.getAdminResetAt());
        user = student; module.setExamOpen(true);
        var retry = service.start(9L, auth);
        assertNotEquals(first.id(), retry.id()); assertEquals(2, stored.size());
        assertTrue(service.getIfClassTest(first.id(), auth).orElseThrow().adminReset());
    }
    @Test void studentCannotResetAttemptsOrReadOtherStudentsAndAdminMustSupplyAReason() {
        var first = service.start(9L, auth);
        assertThrows(ResponseStatusException.class, () -> service.adminReset(9L, first.id(), new ClassTestAdminDto.ResetRequest("Awaria sieci"), auth));
        assertThrows(ResponseStatusException.class, () -> service.adminAttempts(9L, 0, auth));
        user = new User(); user.setId(99L); user.setRole(Role.ADMIN); when(access.isAdmin(user)).thenReturn(true);
        assertThrows(ResponseStatusException.class, () -> service.adminReset(9L, first.id(), new ClassTestAdminDto.ResetRequest(""), auth));
        assertNull(stored.get(0).getAdminResetAt());
    }
    @Test void staleResetDoesNotTouchANewerAttemptOrItsCooldown() {
        var first = service.start(9L, auth);
        service.focusEvent(first.id(), departure(), auth); service.focusEvent(first.id(), departure(), auth); service.focusEvent(first.id(), departure(), auth);
        user.setClassTestBlockedUntil(LocalDateTime.now(ZoneOffset.UTC).minusSeconds(1));
        service.start(9L, auth); User student = user;
        var blockedUntil = LocalDateTime.now(ZoneOffset.UTC).plusMinutes(30); student.setClassTestBlockedUntil(blockedUntil);
        user = new User(); user.setId(99L); user.setRole(Role.ADMIN); when(access.isAdmin(user)).thenReturn(true);
        assertThrows(ResponseStatusException.class, () -> service.adminReset(9L, first.id(), new ClassTestAdminDto.ResetRequest("Awaria sieci"), auth));
        assertEquals(blockedUntil, student.getClassTestBlockedUntil()); assertEquals(9L, stored.get(1).getAssessmentModuleId());
    }
    @Test void everyPossibleScoreFromZeroToFiftyIsCalculatedWithoutAnyMinimumPercentage() {
        for (int expected = 0; expected <= 50; expected++) {
            stored.clear();
            var first = service.start(9L, auth);
            var items = stored.get(0).getQuestions();
            List<ExamAnswerRequest> submitted = new ArrayList<>();
            for (int index = 0; index < items.size(); index++) {
                var correct = correct(items.get(index));
                submitted.add(index < expected ? correct : new ExamAnswerRequest(correct.questionId(), correct.answerId() + 1));
            }
            var result = service.submitIfClassTest(first.id(), new ExamSubmitRequest(submitted, 0, 1L), auth).orElseThrow();
            assertEquals(expected, result.correctAnswers(), "correct=" + expected);
            assertEquals(expected * 2.0, result.percentage(), "percentage for " + expected);
            assertEquals(expected >= 25, result.passed(), "threshold for " + expected);
        }
    }
    @Test void shuffledAnswerPositionsDoNotChangeTheScoreAndUnansweredQuestionsEarnNoPoints() {
        var first = service.start(9L, auth);
        var choices = first.questions().stream().map(q -> new ExamAnswerRequest(q.id(), q.answers().get(0).id())).toList();
        long expected = choices.stream().filter(a -> a.answerId() == a.questionId() * 10 + 1).count();
        var result = service.submitIfClassTest(first.id(), new ExamSubmitRequest(choices, 0, 1L), auth).orElseThrow();
        assertEquals(expected, result.correctAnswers()); assertEquals(expected * 2.0, result.percentage());
        stored.clear(); first = service.start(9L, auth);
        result = service.submitIfClassTest(first.id(), new ExamSubmitRequest(List.of(), 0, 1L), auth).orElseThrow();
        assertEquals(0, result.percentage()); assertFalse(result.passed());
    }
    @Test void answerReviewIsPrivateAndWithheldUntilTheAdministratorReleasesIt() {
        var first = service.start(9L, auth);
        assertFalse(service.review(first.id(), auth).published());
        var correct = correct(stored.get(0).getQuestions().get(0));
        service.submitIfClassTest(first.id(), new ExamSubmitRequest(List.of(correct), 0, 1L), auth);
        assertFalse(service.review(first.id(), auth).published());
        assertTrue(service.review(first.id(), auth).mistakes().isEmpty());
        module.setExamReviewPublished(true);
        var review = service.review(first.id(), auth);
        assertTrue(review.published()); assertEquals(49, review.mistakes().size()); assertEquals(49, review.unanswered());
        assertEquals(1, review.correctAnswers()); assertTrue(review.mistakes().get(0).unanswered());
        assertEquals(List.of("Opcja 1"), review.mistakes().get(0).correctAnswers());
        user = new User(); user.setId(2L);
        assertThrows(ResponseStatusException.class, () -> service.review(first.id(), auth));
    }
    @Test void reviewWaitsForAllWritersAndBlocksNewStartsAfterPublishingWhileAllowingExistingResults() {
        user.setRole(Role.ADMIN); when(access.isAdmin(user)).thenReturn(true);
        when(attempts.countByAssessmentModuleIdAndStatus(9L, ExamAttemptStatus.IN_PROGRESS)).thenReturn(1L);
        assertThrows(ResponseStatusException.class, () -> service.publishReview(9L, new ClassTestAdminDto.ReviewRequest(true), auth));
        when(attempts.countByAssessmentModuleIdAndStatus(9L, ExamAttemptStatus.IN_PROGRESS)).thenReturn(0L);
        assertTrue(service.publishReview(9L, new ClassTestAdminDto.ReviewRequest(true), auth).published());
        when(access.isAdmin(user)).thenReturn(false);
        assertThrows(ResponseStatusException.class, () -> service.start(9L, auth));
        when(access.isAdmin(user)).thenReturn(true);
        assertFalse(service.publishReview(9L, new ClassTestAdminDto.ReviewRequest(false), auth).published());
    }
    @Test void practicePoolCanAlsoBeRemovedWithoutBreakingConcurrentOrHistoricalAttempts() {
        module.setSingleAttemptExam(false); module.setExamOpen(false);
        user.setRole(Role.ADMIN); when(access.isAdmin(user)).thenReturn(true);
        var token = service.reviewSettings(9L, auth).poolToken();
        var result = service.clearPool(9L, new ClassTestAdminDto.ClearRequest("USUŃ", token), auth);
        assertEquals(200, result.removedFromPool()); assertEquals(200, result.archived()); assertEquals(0, result.deleted());
        assertTrue(questions.findByModuleId(9L).stream().allMatch(Question::isRetired));
        verify(questions).deleteAll(List.of());
    }
    @Test void clearingPoolRequiresConfirmationClosedTestAndUnchangedPreviewAndPreservesUsedQuestions() {
        var first = service.start(9L, auth);
        service.submitIfClassTest(first.id(), new ExamSubmitRequest(List.of(), 0, 1L), auth);
        user.setRole(Role.ADMIN); when(access.isAdmin(user)).thenReturn(true);
        var token = service.reviewSettings(9L, auth).poolToken();
        assertThrows(ResponseStatusException.class, () -> service.clearPool(9L, new ClassTestAdminDto.ClearRequest("USUŃ", token), auth));
        module.setExamOpen(false);
        assertThrows(ResponseStatusException.class, () -> service.clearPool(9L, new ClassTestAdminDto.ClearRequest("", token), auth));
        assertThrows(ResponseStatusException.class, () -> service.clearPool(9L, new ClassTestAdminDto.ClearRequest("USUŃ", "stale"), auth));
        when(attemptItems.findUsedQuestionIdsByModuleId(9L)).thenReturn(stored.get(0).getQuestions().stream().map(q -> q.getQuestion().getId()).toList());
        var result = service.clearPool(9L, new ClassTestAdminDto.ClearRequest("USUŃ", token), auth);
        assertEquals(200, result.removedFromPool()); assertEquals(50, result.archived()); assertEquals(150, result.deleted());
        assertTrue(stored.get(0).getQuestions().stream().allMatch(q -> q.getQuestion().isRetired()));
        assertEquals(1, stored.size()); assertEquals(0, stored.get(0).getCorrectAnswers());
    }
}
