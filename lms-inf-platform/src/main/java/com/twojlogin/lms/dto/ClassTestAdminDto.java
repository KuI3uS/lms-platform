package com.twojlogin.lms.dto;

import com.twojlogin.lms.entity.ExamAttemptStatus;
import java.util.List;

public final class ClassTestAdminDto {
    private ClassTestAdminDto() {}
    public record Row(String attemptId, Long studentId, String studentName, String studentEmail,
                      ExamAttemptStatus status, int correctAnswers, int totalQuestions,
                      int warnings, boolean focusTerminated, Boolean scoreConsistent, int recalculatedCorrect) {}
    public record Page(List<Row> attempts, long total, Integer nextPage) {}
    public record ResetRequest(String reason) {}
    public record ResetResult(boolean reset, String previousAttemptId) {}
    public record ReviewSettings(boolean published, boolean examOpen, long activeAttempts, int poolSize, String poolToken) {}
    public record ReviewRequest(boolean published) {}
    public record ClearRequest(String confirmation, String poolToken) {}
    public record ClearResult(int removedFromPool, int deleted, int archived) {}
}
