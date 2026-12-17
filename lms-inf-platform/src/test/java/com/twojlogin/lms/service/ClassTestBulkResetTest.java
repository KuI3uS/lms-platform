package com.twojlogin.lms.service;

import com.twojlogin.lms.dto.*;
import com.twojlogin.lms.entity.*;
import com.twojlogin.lms.repository.ExamAttemptRepository;
import org.junit.jupiter.api.*;
import org.springframework.web.server.ResponseStatusException;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ClassTestBulkResetTest {
    ClassTestServiceTest f;
    @BeforeEach void setup() {
        f = new ClassTestServiceTest(); f.setup();
        when(f.access.isAdmin(any())).thenAnswer(call -> call.<User>getArgument(0).getRole() == Role.ADMIN);
        when(f.attempts.findResetCandidates(any())).thenAnswer(call -> current(call.getArgument(0)).stream().map(a ->
                new ExamAttemptRepository.ResetCandidate() {
                    public String getPublicId() { return a.getPublicId(); }
                    public Long getStudentId() { return a.getUser().getId(); }
                }).toList());
        when(f.attempts.findCurrentForBulkReset(any())).thenAnswer(call -> current(call.getArgument(0)));
        when(f.attempts.countByAssessmentModuleIdAndStatus(any(), any())).thenAnswer(call -> current(call.getArgument(0))
                .stream().filter(a -> a.getStatus() == call.getArgument(1)).count());
    }
    List<ExamAttempt> current(Long module) { return f.stored.stream().filter(a -> module.equals(a.getAssessmentModuleId())
            && a.getExamType() == ExamType.CLASS_TEST && a.getAdminResetAt() == null).toList(); }
    ExamAttempt start(long id) {
        f.user = new User(); f.user.setId(id); f.user.setRole(Role.STUDENT);
        f.service.start(9L, f.auth); return f.stored.get(f.stored.size() - 1);
    }
    void admin() { f.user = new User(); f.user.setId(999L); f.user.setRole(Role.ADMIN); }
    ClassTestAdminDto.ResetAllRequest request(String token) {
        return new ClassTestAdminDto.ResetAllRequest("Ponowne przeprowadzenie sprawdzianu", "RESETUJ WSZYSTKIE", token);
    }
    @Test void resetsMoreThanOnePageAndPreservesHistoryAnswersAvailabilityAndAudit() {
        for (long id = 1; id <= 55; id++) start(id);
        var first = f.stored.get(0); var firstStudent = first.getUser();
        var answer = f.correct(first.getQuestions().get(0));
        f.user = firstStudent; f.service.saveAnswers(first.getPublicId(), new ExamSaveRequest(List.of(answer), 1), f.auth);
        firstStudent.setClassTestBlockedUntil(LocalDateTime.now(ZoneOffset.UTC).plusMinutes(60));
        first.setFocusBlockedUntil(firstStudent.getClassTestBlockedUntil());
        var second = f.stored.get(1); second.setStatus(ExamAttemptStatus.SUBMITTED); second.setCorrectAnswers(17); second.setPercentage(34);
        f.module.setExamOpen(false); f.module.setExamReviewPublished(true); admin();
        var preview = f.service.previewResetAll(9L, f.auth);
        assertEquals(55, preview.total()); assertEquals(54, preview.activeAttempts());
        var result = f.service.adminResetAll(9L, request(preview.resetToken()), f.auth);
        assertEquals(55, result.resetAttempts()); assertEquals(54, result.endedActiveAttempts());
        assertEquals(55, f.stored.size()); assertTrue(current(9L).isEmpty());
        assertEquals(17, second.getCorrectAnswers()); assertEquals(34, second.getPercentage());
        assertEquals(answer.answerId(), first.getQuestions().get(0).getSelectedAnswerId());
        assertEquals(1, first.getCorrectAnswers()); assertNull(firstStudent.getClassTestBlockedUntil());
        assertTrue(f.stored.stream().allMatch(a -> a.getAdminResetAt() != null && a.getArchivedAssessmentModuleId().equals(9L)));
        assertFalse(f.module.isExamOpen()); assertFalse(f.module.isExamReviewPublished());
    }
    @Test void archivesCompletedAndRunningAttemptsWithoutResettingOtherModulesOrPractice() {
        var first = start(1); var student = first.getUser();
        f.service.saveAnswers(first.getPublicId(), new ExamSaveRequest(List.of(f.correct(first.getQuestions().get(0))), 1), f.auth);
        student.setClassTestBlockedUntil(LocalDateTime.now(ZoneOffset.UTC).plusMinutes(60));
        first.setFocusBlockedUntil(student.getClassTestBlockedUntil());
        var second = start(2); second.setStatus(ExamAttemptStatus.SUBMITTED); second.setCorrectAnswers(17); second.setPercentage(34);
        var other = start(3); other.setAssessmentModuleId(99L);
        var practice = start(4); practice.setExamType(ExamType.PRACTICE);
        f.module.setExamOpen(false); f.module.setExamReviewPublished(true); admin();
        var preview = f.service.previewResetAll(9L, f.auth);
        var result = f.service.adminResetAll(9L, request(preview.resetToken()), f.auth);
        assertEquals(2, result.resetAttempts()); assertEquals(1, result.endedActiveAttempts());
        assertFalse(result.examOpen()); assertFalse(result.reviewPublished()); assertEquals(4, f.stored.size());
        assertNull(student.getClassTestBlockedUntil()); assertEquals(1, first.getCorrectAnswers());
        assertEquals(17, second.getCorrectAnswers()); assertEquals(34, second.getPercentage());
        assertEquals(50, first.getQuestions().size()); assertNotNull(first.getQuestions().get(0).getSelectedAnswerId());
        for (var a : List.of(first, second)) {
            assertNull(a.getAssessmentModuleId()); assertEquals(9L, a.getArchivedAssessmentModuleId());
            assertNotNull(a.getAdminResetAt()); assertEquals(999L, a.getAdminResetByUserId());
            assertEquals(request(preview.resetToken()).reason(), a.getAdminResetReason());
        }
        assertEquals(99L, other.getAssessmentModuleId()); assertNull(other.getAdminResetAt());
        assertEquals(9L, practice.getAssessmentModuleId()); assertNull(practice.getAdminResetAt());
        f.user = student; f.module.setExamOpen(true);
        assertNotEquals(first.getPublicId(), f.service.start(9L, f.auth).id());
    }
    @Test void resetDoesNotRemoveACooldownFromAnotherExam() {
        var first = start(1); var student = first.getUser();
        var unrelatedBlock = LocalDateTime.now(ZoneOffset.UTC).plusMinutes(60);
        student.setClassTestBlockedUntil(unrelatedBlock);
        first.setFocusBlockedUntil(unrelatedBlock.minusMinutes(15));
        admin(); var token = f.service.previewResetAll(9L, f.auth).resetToken();
        f.service.adminResetAll(9L, request(token), f.auth);
        assertEquals(unrelatedBlock, student.getClassTestBlockedUntil());
        assertNotNull(first.getAdminResetAt());
    }
    @Test void staleConfirmationOrRetryCannotResetNewAttempts() {
        var first = start(1); var student = first.getUser(); admin();
        var approved = request(f.service.previewResetAll(9L, f.auth).resetToken());
        f.service.adminResetAll(9L, approved, f.auth);
        f.user = student; var next = f.service.start(9L, f.auth); admin();
        assertEquals(409, assertThrows(ResponseStatusException.class,
                () -> f.service.adminResetAll(9L, approved, f.auth)).getStatusCode().value());
        assertNull(f.stored.get(1).getAdminResetAt()); assertEquals(next.id(), f.stored.get(1).getPublicId());
    }
    @Test void currentLockingReadRejectsAnAttemptStartedDuringConfirmationWithoutPartialReset() {
        var first = start(1); admin();
        var approved = request(f.service.previewResetAll(9L, f.auth).resetToken());
        when(f.attempts.findCurrentForBulkReset(9L)).thenReturn(List.of());
        assertEquals(409, assertThrows(ResponseStatusException.class,
                () -> f.service.adminResetAll(9L, approved, f.auth)).getStatusCode().value());
        assertNull(first.getAdminResetAt()); assertEquals(9L, first.getAssessmentModuleId());
    }
    @Test void requiresAdminReasonAndExactConfirmationAndDoesNotTouchAnEmptyExam() {
        var first = start(1);
        assertEquals(403, assertThrows(ResponseStatusException.class,
                () -> f.service.previewResetAll(9L, f.auth)).getStatusCode().value());
        assertEquals(403, assertThrows(ResponseStatusException.class,
                () -> f.service.adminResetAll(9L, request("bad"), f.auth)).getStatusCode().value());
        admin(); var token = f.service.previewResetAll(9L, f.auth).resetToken();
        for (var r : List.of(new ClassTestAdminDto.ResetAllRequest("", "RESETUJ WSZYSTKIE", token),
                new ClassTestAdminDto.ResetAllRequest("Powód resetu", "resetuj", token))) {
            assertEquals(400, assertThrows(ResponseStatusException.class,
                    () -> f.service.adminResetAll(9L, r, f.auth)).getStatusCode().value());
        }
        assertNull(first.getAdminResetAt());
        f.service.adminResetAll(9L, request(token), f.auth);
        f.module.setExamReviewPublished(true);
        var empty = f.service.previewResetAll(9L, f.auth);
        assertEquals(0, empty.total());
        assertEquals(0, f.service.adminResetAll(9L, request(empty.resetToken()), f.auth).resetAttempts());
        assertTrue(f.module.isExamReviewPublished());
    }
}
