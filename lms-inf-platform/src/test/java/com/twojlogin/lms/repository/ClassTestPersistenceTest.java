package com.twojlogin.lms.repository;

import com.twojlogin.lms.dto.*;
import com.twojlogin.lms.dto.QuestionImportDto.*;
import com.twojlogin.lms.entity.*;
import com.twojlogin.lms.service.*;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.Authentication;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@DataJpaTest(properties = "spring.jpa.show-sql=false")
@Import({QuestionImportService.class, ClassTestService.class, com.twojlogin.lms.controller.QuestionController.class})
class ClassTestPersistenceTest {
    @Autowired QuestionImportService imports;
    @Autowired ClassTestService tests;
    @Autowired CourseRepository courses;
    @Autowired CourseModuleRepository modules;
    @Autowired UserRepository users;
    @Autowired QuestionRepository questions;
    @Autowired ExamAttemptRepository attempts;
    @Autowired EntityManager entityManager;
    @Autowired com.twojlogin.lms.controller.QuestionController questionController;
    @MockitoBean CourseAccessService access;
    Authentication auth = mock(Authentication.class);
    User student;
    CourseModule module;
    @BeforeEach void setup() {
        Course course = new Course(); course.setName("Sieci i systemy"); course.setPublished(true); course = courses.saveAndFlush(course);
        module = new CourseModule(); module.setName("Sprawdzian"); module.setCourse(course); module = modules.saveAndFlush(module);
        student = new User(); student.setEmail("class-test@example.test"); student.setPassword("test-only"); student.setRole(Role.STUDENT); student = users.saveAndFlush(student);
        when(access.currentUser(auth)).thenReturn(student);
        when(access.isAdmin(any(User.class))).thenAnswer(call -> call.<User>getArgument(0).getRole() == Role.ADMIN);
        when(access.requireModuleAccess(module.getId(), auth)).thenReturn(module);
    }
    @Test void publishingMakesTheTestVisibleToEligibleStudentsUntilClosed() {
        String text = "PYTANIE 1\nCo robi DNS?\nA. Rozwiązuje nazwy\nB. Drukuje\nC. Formatuje\nD. Edytuje\nPOPRAWNA: A\n";
        Long id = module.getId();
        var preview = imports.preview(id, new Request(text, true, 1, 40, null));
        imports.save(id, new Request(text, true, 1, 40, preview.previewToken()));
        when(access.hasAccess(any(), any())).thenReturn(true);
        when(access.hasLevelAccess(any(), any())).thenReturn(true);
        assertTrue(tests.available(auth, "pl").isEmpty());
        var settings = imports.availability(id, new Availability(true));
        assertTrue(settings.coursePublished());
        assertEquals("pl", settings.contentLanguage());
        assertFalse(settings.requiresAccess());
        assertEquals(1, settings.poolSize());
        entityManager.flush(); entityManager.clear();
        assertEquals("READY", tests.available(auth, "pl").get(0).status());
        assertTrue(tests.available(auth, "en").isEmpty());
        var first = tests.start(id, auth);
        entityManager.flush(); entityManager.clear();
        assertEquals(first.id(), tests.available(auth, "pl").get(0).attemptId());
        assertTrue(attempts.findOpenTestStatus(first.id(), student.getId() + 1, LocalDateTime.now(ZoneOffset.UTC)).isEmpty());
        assertTrue(attempts.findOpenTestStatus(first.id(), student.getId(), first.expiresAt()).isEmpty());
        var snapshot = tests.focusStatus(first.id(), auth);
        assertEquals(first.id(), snapshot.id());
        assertTrue(snapshot.questions().isEmpty());
        assertTrue(snapshot.savedAnswers().isEmpty());
        assertFalse(org.hibernate.Hibernate.isInitialized(attempts.findByPublicId(first.id()).orElseThrow().getQuestions()));
        imports.availability(id, new Availability(false));
        entityManager.flush(); entityManager.clear();
        assertTrue(tests.available(auth, "pl").isEmpty());
        assertTrue(attempts.findOpenTestStatus(first.id(), student.getId(), LocalDateTime.now(ZoneOffset.UTC)).isEmpty());
        assertEquals(410, assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> tests.focusStatus(first.id(), auth)).getStatusCode().value());
    }
    @Test void bulkResetPersistsAuditPreservesScoresAndAllowsNewAttemptsWithoutOpeningTheExam() {
        Long id = module.getId();
        StringBuilder text = new StringBuilder();
        for (int i = 1; i <= 10; i++) text.append("PYTANIE ").append(i)
                .append("\nPytanie testowe ").append(i).append("\nA. Opcja A\nB. Opcja B\nC. Opcja C\nD. Opcja D\nPOPRAWNA: B\n\n");
        var preview = imports.preview(id, new Request(text.toString(), true, 2, 30, null));
        imports.save(id, new Request(text.toString(), true, 2, 30, preview.previewToken()));
        imports.availability(id, new Availability(true));
        var first = tests.start(id, auth);
        var firstItem = attempts.findByPublicId(first.id()).orElseThrow().getQuestions().get(0);
        var correct = firstItem.getQuestion().getAnswers().stream().filter(Answer::isCorrect).findFirst().orElseThrow();
        tests.saveAnswers(first.id(), new ExamSaveRequest(List.of(new ExamAnswerRequest(firstItem.getQuestion().getId(), correct.getId())), 1), auth);
        User other = new User(); other.setEmail("bulk-other@example.test"); other.setPassword("test-only"); other.setRole(Role.STUDENT);
        other = users.saveAndFlush(other); when(access.currentUser(auth)).thenReturn(other);
        var second = tests.start(id, auth);
        tests.submitIfClassTest(second.id(), new ExamSubmitRequest(List.of(), 0, 1L), auth);
        student.setClassTestBlockedUntil(LocalDateTime.now(ZoneOffset.UTC).plusMinutes(60)); users.saveAndFlush(student);
        attempts.findByPublicId(first.id()).orElseThrow().setFocusBlockedUntil(student.getClassTestBlockedUntil());
        imports.availability(id, new Availability(false));
        var managedModule = modules.findById(id).orElseThrow(); managedModule.setExamReviewPublished(true); modules.saveAndFlush(managedModule);
        User administrator = new User(); administrator.setEmail("bulk-admin@example.test"); administrator.setPassword("test-only"); administrator.setRole(Role.ADMIN);
        administrator = users.saveAndFlush(administrator); when(access.currentUser(auth)).thenReturn(administrator);
        var approved = tests.previewResetAll(id, auth);
        assertEquals(2, approved.total()); assertEquals(1, approved.activeAttempts());
        var request = new ClassTestAdminDto.ResetAllRequest("Powtórzenie całego sprawdzianu", "RESETUJ WSZYSTKIE", approved.resetToken());
        var result = tests.adminResetAll(id, request, auth);
        assertEquals(2, result.resetAttempts()); assertFalse(result.examOpen()); assertFalse(result.reviewPublished());
        entityManager.flush(); entityManager.clear();
        assertTrue(attempts.findResetCandidates(id).isEmpty());
        var old = attempts.findByPublicId(first.id()).orElseThrow();
        assertEquals(1, old.getCorrectAnswers()); assertEquals(2, old.getQuestions().size());
        assertEquals(administrator.getId(), old.getAdminResetByUserId()); assertEquals(request.reason(), old.getAdminResetReason());
        assertEquals(id, old.getArchivedAssessmentModuleId()); assertNull(old.getAssessmentModuleId());
        assertNull(users.findById(student.getId()).orElseThrow().getClassTestBlockedUntil());
        assertEquals(1, attempts.findVisibleHistory(student.getId(), true).size());
        imports.availability(id, new Availability(true));
        when(access.currentUser(auth)).thenReturn(users.findById(student.getId()).orElseThrow());
        assertNotEquals(first.id(), tests.start(id, auth).id());
    }
    @Test void practiceCatalogQueryCannotListPrivateRetiredOrFormalModuleQuestions() {
        Question q = new Question(); q.setModule(module); q.setContent("Trening");
        q = questions.saveAndFlush(q);
        assertEquals(List.of(module.getCourse().getId()), questions.findPracticeCourseIds());
        q.setExamOnly(true); questions.saveAndFlush(q);
        assertTrue(questions.findPracticeCourseIds().isEmpty());
        q.setExamOnly(false); q.setRetired(true); questions.saveAndFlush(q);
        assertTrue(questions.findPracticeCourseIds().isEmpty());
        q.setRetired(false); questions.saveAndFlush(q);
        module.setSingleAttemptExam(true); modules.saveAndFlush(module);
        assertTrue(questions.findPracticeCourseIds().isEmpty());
    }
    @Test void unpublishingCourseHidesFastStatusAndHistoryForStudentsWithoutDeletingAnything() {
        Long id = module.getId();
        String text = "PYTANIE 1\nPytanie testowe\nA. Opcja A\nB. Opcja B\nC. Opcja C\nD. Opcja D\nPOPRAWNA: B\n";
        var preview = imports.preview(id, new Request(text, true, 1, 30, null));
        imports.save(id, new Request(text, true, 1, 30, preview.previewToken()));
        imports.availability(id, new Availability(true));
        var first = tests.start(id, auth);
        entityManager.flush(); entityManager.clear();
        var course = courses.findById(module.getCourse().getId()).orElseThrow();
        course.setPublished(false); courses.saveAndFlush(course); entityManager.clear();
        assertTrue(attempts.findOpenTestStatus(first.id(), student.getId(), LocalDateTime.now(ZoneOffset.UTC)).isEmpty());
        assertTrue(attempts.findVisibleHistory(student.getId(), false).isEmpty());
        assertEquals(1, attempts.findVisibleHistory(student.getId(), true).size());
        assertTrue(attempts.findByPublicId(first.id()).isPresent());
    }
    @Test void onlyNewAttemptsUseChangedSettingsEvenWhileTheTestIsOpen() {
        Long id = module.getId();
        StringBuilder text = new StringBuilder("DZIAŁ: Sieci\n");
        for (int i = 1; i <= 10; i++) {
            if (i == 2) text.append("DZIAŁ: Systemy\n");
            text.append("PYTANIE ").append(i).append("\nZadanie ").append(i)
                    .append("\nA. Tak\nB. Nie\nC. Trzecia\nD. Czwarta\nPOPRAWNA: A\n\n");
        }
        var preview = imports.preview(id, new Request(text.toString(), true, 2, 30, null));
        imports.save(id, new Request(text.toString(), true, 2, 30, preview.previewToken()));
        imports.availability(id, new Availability(true));
        when(access.hasAccess(any(), any())).thenReturn(true);
        when(access.hasLevelAccess(any(), any())).thenReturn(true);
        var first = tests.start(id, auth);
        var item = attempts.findByPublicId(first.id()).orElseThrow().getQuestions().get(0);
        var answer = new ExamAnswerRequest(item.getQuestion().getId(), item.getQuestion().getAnswers().get(0).getId());
        tests.saveAnswers(first.id(), new ExamSaveRequest(List.of(answer), 1), auth);
        assertTrue(imports.updateSettings(id, new UpdateSettings(7, 45)).open());
        entityManager.flush(); entityManager.clear();
        var current = tests.available(auth, "pl").get(0);
        assertEquals(2, current.questionCount());
        assertEquals(30, current.durationMinutes());
        var resumed = tests.start(id, auth);
        assertEquals(first.id(), resumed.id());
        assertEquals(first.deadline(), resumed.deadline());
        assertEquals(first.questions(), resumed.questions());
        assertEquals(List.of(answer), resumed.savedAnswers());

        User other = new User(); other.setEmail("other-student@example.test"); other.setPassword("test-only"); other.setRole(Role.STUDENT);
        when(access.currentUser(auth)).thenReturn(users.saveAndFlush(other));
        assertEquals(7, tests.available(auth, "pl").get(0).questionCount());
        var next = tests.start(id, auth);
        assertEquals(7, next.questions().size());
        assertEquals(45, Duration.between(next.startedAt(), next.expiresAt()).toMinutes());
        assertEquals(10, imports.settings(id).poolSize());
    }

    @Test void importsWholePoolPersistsAnswerOrderAndGradesExactlyTwentyFiveOutOfFifty() {
        StringBuilder text = new StringBuilder();
        for (int i = 1; i <= 200; i++) {
            if (i == 1) text.append("DZIAŁ: Sieci\n");
            if (i == 101) text.append("DZIAŁ: Systemy\n");
            text.append("PYTANIE ").append(i).append("\nZadanie ").append(i).append("\nA. Tak\nB. Nie\nC. Trzecia\nD. Czwarta\nPOPRAWNA: A\n\n");
        }
        Request request = new Request(text.toString(), true, 50, 30, null);
        var preview = imports.preview(module.getId(), request);
        assertTrue(preview.errors().isEmpty());
        assertEquals(200, imports.save(module.getId(), new Request(request.text(), true, 50, 30, preview.previewToken())).imported());
        assertFalse(imports.settings(module.getId()).open());
        imports.availability(module.getId(), new Availability(true));
        entityManager.flush(); entityManager.clear();
        var started = tests.start(module.getId(), auth);
        entityManager.flush(); entityManager.clear();
        var restored = tests.getIfClassTest(started.id(), auth).orElseThrow();
        assertEquals(started.questions(), restored.questions());
        assertEquals(started.deadline(), restored.deadline());
        assertEquals(50, restored.questions().size());
        ExamAttempt attempt = attempts.findByPublicId(started.id()).orElseThrow();
        var correct = attempt.getQuestions().subList(0, 25).stream().map(item -> new ExamAnswerRequest(
                item.getQuestion().getId(), item.getQuestion().getAnswers().stream().filter(Answer::isCorrect).findFirst().orElseThrow().getId())).toList();
        tests.saveAnswers(started.id(), new ExamSaveRequest(correct, 1), auth);
        entityManager.flush(); entityManager.clear();
        attempt = attempts.findByPublicId(started.id()).orElseThrow();
        attempt.setExpiresAt(LocalDateTime.now(ZoneOffset.UTC).minusSeconds(1));
        entityManager.flush(); entityManager.clear();
        tests.closeExpired(started.id());
        entityManager.flush(); entityManager.clear();
        var result = tests.getIfClassTest(started.id(), auth).orElseThrow();
        assertEquals(25, result.correctAnswers()); assertEquals(50, result.percentage()); assertTrue(result.passed());
        assertEquals(ExamAttemptStatus.EXPIRED, result.status()); assertTrue(result.questions().isEmpty());
        assertTrue(result.savedAnswers().isEmpty());
        assertEquals(started.id(), tests.start(module.getId(), auth).id());
        assertEquals(1, attempts.count());
        assertEquals(0, imports.preview(module.getId(), request).newQuestions());
        assertEquals(200, questions.findByModuleId(module.getId()).stream().filter(Question::isExamOnly).count());
    }
    @Test void individualRemovalOfAUsedQuestionPreservesPersistedScoreAndMistakeReview() {
        String text = "DZIAŁ: Sieci\nPYTANIE 1\nPytanie pierwsze\nA. Tak\nB. Nie\nC. Trzecia\nD. Czwarta\nPOPRAWNA: A\n\n";
        Request request = new Request(text, true, 1, 30, null);
        var preview = imports.preview(module.getId(), request);
        imports.save(module.getId(), new Request(text, true, 1, 30, preview.previewToken()));
        imports.availability(module.getId(), new Availability(true));
        var first = tests.start(module.getId(), auth);
        var questionId = first.questions().get(0).id();
        tests.submitIfClassTest(first.id(), new ExamSubmitRequest(List.of(), 0, 1L), auth);
        imports.availability(module.getId(), new Availability(false));
        student.setRole(Role.ADMIN); users.saveAndFlush(student);
        when(access.isAdmin(student)).thenReturn(true);
        tests.publishReview(module.getId(), new ClassTestAdminDto.ReviewRequest(true), auth);
        questionController.delete(questionId);
        entityManager.flush(); entityManager.clear();
        assertTrue(questions.findById(questionId).orElseThrow().isRetired());
        assertEquals(0, imports.settings(module.getId()).poolSize());
        assertTrue(questionController.getByModule(module.getId(), auth).isEmpty());
        var saved = tests.getIfClassTest(first.id(), auth).orElseThrow();
        assertEquals(0, saved.correctAnswers()); assertEquals(1, saved.totalQuestions());
        assertEquals("Pytanie pierwsze", tests.review(first.id(), auth).mistakes().get(0).question());
        assertEquals(List.of("Tak"), tests.review(first.id(), auth).mistakes().get(0).correctAnswers());
    }
    @Test void databaseAllowsLegacyNullAssessmentIdsButRejectsTwoAttemptsForOneFormalTest() {
        attempts.saveAndFlush(attempt(null)); attempts.saveAndFlush(attempt(null));
        attempts.saveAndFlush(attempt(module.getId()));
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                () -> attempts.saveAndFlush(attempt(module.getId())));
    }
    @Test void warningHistoryAndCooldownSurviveReloadAndRetakeDoesNotOverwriteHistory() {
        StringBuilder text = new StringBuilder("DZIAŁ: Sieci\n");
        for (int i = 1; i <= 20; i++) text.append("PYTANIE ").append(i)
                .append("\nZadanie ").append(i).append("\nA. Tak\nB. Nie\nC. Trzecia\nD. Czwarta\nPOPRAWNA: A\n\n");
        Request request = new Request(text.toString(), true, 5, 30, null);
        var preview = imports.preview(module.getId(), request);
        imports.save(module.getId(), new Request(request.text(), true, 5, 30, preview.previewToken()));
        imports.availability(module.getId(), new Availability(true));
        var first = tests.start(module.getId(), auth);
        var event = new ExamFocusRequest(UUID.randomUUID().toString(), "HIDDEN");
        tests.focusEvent(first.id(), event, auth);
        entityManager.flush(); entityManager.clear();
        tests.focusEvent(first.id(), event, auth);
        assertEquals(1, tests.focusStatus(first.id(), auth).tabSwitchCount());
        tests.focusEvent(first.id(), new ExamFocusRequest(UUID.randomUUID().toString(), "BLUR"), auth);
        var closed = tests.focusEvent(first.id(), new ExamFocusRequest(UUID.randomUUID().toString(), "HIDDEN"), auth);
        entityManager.flush(); entityManager.clear();
        assertTrue(tests.getIfClassTest(first.id(), auth).orElseThrow().focusTerminated());
        assertThrows(org.springframework.web.server.ResponseStatusException.class, () -> tests.start(module.getId(), auth));
        var savedUser = users.findById(student.getId()).orElseThrow();
        savedUser.setClassTestBlockedUntil(LocalDateTime.now(ZoneOffset.UTC).minusSeconds(1));
        entityManager.flush(); entityManager.clear();
        var retry = tests.start(module.getId(), auth);
        entityManager.flush(); entityManager.clear();
        assertNotEquals(first.id(), retry.id()); assertEquals(0, retry.tabSwitchCount());
        assertEquals(2, attempts.count());
        var old = attempts.findByPublicId(first.id()).orElseThrow();
        assertEquals(3, old.getFocusEvents().size()); assertNull(old.getAssessmentModuleId());
        assertEquals(module.getId(), old.getArchivedAssessmentModuleId());
        assertEquals(closed.blockedUntil(), old.getFocusBlockedUntil().toInstant(ZoneOffset.UTC));
        assertEquals(2, attempts.findQuestionSetHashes(module.getId()).size());
        attempts.deleteByAssessmentModuleIdOrArchivedAssessmentModuleId(module.getId(), module.getId());
        attempts.flush(); assertEquals(0, attempts.count());
        assertEquals(0L, entityManager.createQuery("select count(e) from ExamFocusEvent e", Long.class).getSingleResult());
    }
    ExamAttempt attempt(Long moduleId) {
        ExamAttempt attempt = new ExamAttempt(); attempt.setPublicId(UUID.randomUUID().toString());
        attempt.setUser(student); attempt.setCourse(module.getCourse()); attempt.setAssessmentModuleId(moduleId);
        attempt.setStatus(ExamAttemptStatus.IN_PROGRESS); attempt.setExamType(moduleId == null ? ExamType.PRACTICE : ExamType.CLASS_TEST);
        attempt.setStartedAt(LocalDateTime.now(ZoneOffset.UTC)); attempt.setExpiresAt(LocalDateTime.now(ZoneOffset.UTC).plusMinutes(30));
        attempt.setDurationMinutes(30); attempt.setTotalQuestions(50); attempt.setQuestions(new ArrayList<>()); return attempt;
    }
    @Test void adminResetPersistsAuditAndClearsCooldownWithoutOpeningForTheClass() {
        module.setSingleAttemptExam(true); module.setExamOpen(false); modules.saveAndFlush(module);
        var attempt = attempts.saveAndFlush(attempt(module.getId()));
        student.setClassTestBlockedUntil(LocalDateTime.now(ZoneOffset.UTC).plusMinutes(60)); users.saveAndFlush(student);
        User administrator = new User(); administrator.setEmail("administrator@example.test"); administrator.setPassword("test-only"); administrator.setRole(Role.ADMIN);
        administrator = users.saveAndFlush(administrator);
        when(access.currentUser(auth)).thenReturn(administrator); when(access.isAdmin(administrator)).thenReturn(true);
        assertEquals(1, tests.adminAttempts(module.getId(), 0, auth).total());
        tests.adminReset(module.getId(), attempt.getPublicId(), new ClassTestAdminDto.ResetRequest("Przerwane połączenie ucznia"), auth);
        entityManager.flush(); entityManager.clear();
        var old = attempts.findByPublicId(attempt.getPublicId()).orElseThrow();
        assertNotNull(old.getAdminResetAt()); assertEquals(administrator.getId(), old.getAdminResetByUserId());
        assertEquals("Przerwane połączenie ucznia", old.getAdminResetReason());
        assertNull(old.getAssessmentModuleId()); assertEquals(module.getId(), old.getArchivedAssessmentModuleId());
        assertEquals(ExamAttemptStatus.SUBMITTED, old.getStatus()); assertEquals(1, attempts.count());
        assertNull(users.findById(student.getId()).orElseThrow().getClassTestBlockedUntil());
        assertFalse(modules.findById(module.getId()).orElseThrow().isExamOpen());
        assertEquals(0, tests.adminAttempts(module.getId(), 0, auth).total());
    }
    @Test void releasingMistakesAndClearingTheBankPreservesScoresAnswersAndReimportWorks() {
        StringBuilder text = new StringBuilder("DZIAŁ: Sieci\n");
        for (int i = 1; i <= 20; i++) text.append("PYTANIE ").append(i)
                .append("\nZadanie ").append(i).append("\nA. Tak\nB. Nie\nC. Trzecia\nD. Czwarta\nPOPRAWNA: A\n\n");
        Request request = new Request(text.toString(), true, 5, 30, null);
        var preview = imports.preview(module.getId(), request);
        imports.save(module.getId(), new Request(request.text(), true, 5, 30, preview.previewToken()));
        imports.availability(module.getId(), new Availability(true));
        var started = tests.start(module.getId(), auth);
        var attempt = attempts.findByPublicId(started.id()).orElseThrow();
        var item = attempt.getQuestions().get(0);
        Long answerId = item.getQuestion().getAnswers().stream().filter(Answer::isCorrect).findFirst().orElseThrow().getId();
        tests.submitIfClassTest(started.id(), new ExamSubmitRequest(List.of(new ExamAnswerRequest(item.getQuestion().getId(), answerId)), 0, 1L), auth);
        assertFalse(tests.review(started.id(), auth).published()); assertTrue(tests.review(started.id(), auth).mistakes().isEmpty());
        User administrator = new User(); administrator.setEmail("review-admin@example.test"); administrator.setPassword("test-only"); administrator.setRole(Role.ADMIN);
        administrator = users.saveAndFlush(administrator);
        when(access.currentUser(auth)).thenReturn(administrator); when(access.isAdmin(administrator)).thenReturn(true);
        assertTrue(tests.adminAttempts(module.getId(), 0, auth).attempts().get(0).scoreConsistent());
        attempt.setPercentage(99); attempts.saveAndFlush(attempt);
        assertFalse(tests.adminAttempts(module.getId(), 0, auth).attempts().get(0).scoreConsistent());
        assertEquals(99, attempts.findByPublicId(started.id()).orElseThrow().getPercentage());
        attempt.setPercentage(20); attempts.saveAndFlush(attempt);
        imports.availability(module.getId(), new Availability(false));
        tests.publishReview(module.getId(), new ClassTestAdminDto.ReviewRequest(true), auth);
        when(access.currentUser(auth)).thenReturn(student);
        assertThrows(org.springframework.web.server.ResponseStatusException.class, () -> tests.review(started.id(), auth));
        assertTrue(attempts.findVisibleHistory(student.getId(), false).isEmpty());
        assertEquals(1, attempts.findVisibleHistory(student.getId(), true).size());
        imports.availability(module.getId(), new Availability(true));
        when(access.currentUser(auth)).thenReturn(administrator);
        tests.publishReview(module.getId(), new ClassTestAdminDto.ReviewRequest(true), auth);
        when(access.currentUser(auth)).thenReturn(student);
        var review = tests.review(started.id(), auth);
        assertTrue(review.published()); assertEquals(4, review.mistakes().size()); assertEquals(4, review.unanswered());
        assertEquals(List.of("Tak"), review.mistakes().get(0).correctAnswers());
        when(access.currentUser(auth)).thenReturn(administrator);
        imports.availability(module.getId(), new Availability(false));
        var settings = tests.reviewSettings(module.getId(), auth);
        var cleared = tests.clearPool(module.getId(), new ClassTestAdminDto.ClearRequest("USUŃ", settings.poolToken()), auth);
        assertEquals(20, cleared.removedFromPool()); assertEquals(5, cleared.archived()); assertEquals(15, cleared.deleted());
        entityManager.flush(); entityManager.clear();
        assertEquals(0, imports.settings(module.getId()).poolSize()); assertEquals(1, attempts.count());
        assertEquals(5, questions.findByModuleId(module.getId()).size());
        assertTrue(questions.findByModuleId(module.getId()).stream().allMatch(Question::isRetired));
        assertEquals(review, tests.review(started.id(), auth));
        assertEquals(20, tests.getIfClassTest(started.id(), auth).orElseThrow().percentage());
        when(access.currentUser(auth)).thenReturn(student);
        assertThrows(org.springframework.web.server.ResponseStatusException.class, () -> tests.getIfClassTest(started.id(), auth));
        assertTrue(attempts.findVisibleHistory(student.getId(), false).isEmpty());
        preview = imports.preview(module.getId(), request); assertEquals(20, preview.newQuestions());
        imports.save(module.getId(), new Request(request.text(), true, 5, 30, preview.previewToken()));
        assertEquals(20, imports.settings(module.getId()).poolSize());
        assertEquals(25, questions.findByModuleId(module.getId()).size());
        imports.availability(module.getId(), new Availability(true));
        assertEquals(1, attempts.findVisibleHistory(student.getId(), false).size());
        assertFalse(tests.review(started.id(), auth).published());
    }
}
