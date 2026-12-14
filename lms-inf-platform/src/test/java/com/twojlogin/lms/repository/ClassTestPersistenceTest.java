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
@Import({QuestionImportService.class, ClassTestService.class})
class ClassTestPersistenceTest {
    @Autowired QuestionImportService imports;
    @Autowired ClassTestService tests;
    @Autowired CourseRepository courses;
    @Autowired CourseModuleRepository modules;
    @Autowired UserRepository users;
    @Autowired QuestionRepository questions;
    @Autowired ExamAttemptRepository attempts;
    @Autowired EntityManager entityManager;
    @MockitoBean CourseAccessService access;
    Authentication auth = mock(Authentication.class);
    User student;
    CourseModule module;
    @BeforeEach void setup() {
        Course course = new Course(); course.setName("Sieci i systemy"); course.setPublished(true); course = courses.saveAndFlush(course);
        module = new CourseModule(); module.setName("Sprawdzian"); module.setCourse(course); module = modules.saveAndFlush(module);
        student = new User(); student.setEmail("class-test@example.test"); student.setPassword("test-only"); student.setRole(Role.STUDENT); student = users.saveAndFlush(student);
        when(access.currentUser(auth)).thenReturn(student);
        when(access.requireModuleAccess(module.getId(), auth)).thenReturn(module);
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
}
