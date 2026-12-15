package com.twojlogin.lms.dto;

import com.twojlogin.lms.entity.ExamAttemptStatus;

import java.time.LocalDateTime;
import java.util.List;

public record ExamAttemptDto(
        String id,
        Long courseId,
        String courseTitle,
        com.twojlogin.lms.entity.ExamType examType,
        String cefrLevel,
        ExamAttemptStatus status,
        int durationMinutes,
        int totalQuestions,
        int correctAnswers,
        double percentage,
        boolean passed,
        int tabSwitchCount,
        LocalDateTime startedAt,
        LocalDateTime expiresAt,
        LocalDateTime submittedAt,
        List<QuestionDto> questions,
        List<ExamAnswerRequest> savedAnswers,
        long answerRevision,
        java.time.Instant serverTime,
        java.time.Instant deadline,
        boolean focusTerminated,
        java.time.Instant blockedUntil,
        int focusLimit,
        boolean adminReset
) {
    public ExamAttemptDto(String id, Long courseId, String courseTitle,
            com.twojlogin.lms.entity.ExamType examType, String cefrLevel, ExamAttemptStatus status,
            int durationMinutes, int totalQuestions, int correctAnswers, double percentage, boolean passed,
            int tabSwitchCount, LocalDateTime startedAt, LocalDateTime expiresAt, LocalDateTime submittedAt,
            List<QuestionDto> questions) {
        this(id, courseId, courseTitle, examType, cefrLevel, status, durationMinutes, totalQuestions,
                correctAnswers, percentage, passed, tabSwitchCount, startedAt, expiresAt, submittedAt,
                questions, List.of(), 0, null, null, false, null, 0, false);
    }
}
