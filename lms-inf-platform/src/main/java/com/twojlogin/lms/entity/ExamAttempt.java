package com.twojlogin.lms.entity;

import jakarta.persistence.*;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(
        name = "exam_attempts",
        uniqueConstraints = @UniqueConstraint(name = "uk_exam_user_assessment", columnNames = {"user_id", "assessment_module_id"}),
        indexes = @Index(
                name = "idx_exam_user_course_status",
                columnList = "user_id, course_id, status, passed"
        )
)
public class ExamAttempt {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 40)
    private String publicId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "course_id", nullable = false)
    private Course course;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ExamAttemptStatus status;

    @Enumerated(EnumType.STRING)
    @Column(length = 32, columnDefinition = "varchar(32)")
    private ExamType examType;

    // Nullable for existing practice/CEFR attempts. A module identifies one formal test.
    @Column(name = "assessment_module_id")
    private Long assessmentModuleId;
    // Historical association when a focus-terminated attempt is replaced after its cooldown.
    private Long archivedAssessmentModuleId;
    @Column(nullable = false, columnDefinition = "boolean default false")
    private boolean focusTerminated;
    private LocalDateTime focusBlockedUntil;
    private LocalDateTime adminResetAt;
    private Long adminResetByUserId;
    @Column(length = 500)
    private String adminResetReason;
    public LocalDateTime getAdminResetAt() { return adminResetAt; }
    public void setAdminResetAt(LocalDateTime value) { adminResetAt = value; }
    public Long getAdminResetByUserId() { return adminResetByUserId; }
    public void setAdminResetByUserId(Long value) { adminResetByUserId = value; }
    public String getAdminResetReason() { return adminResetReason; }
    public void setAdminResetReason(String value) { adminResetReason = value; }
    @OneToMany(mappedBy = "attempt", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<ExamFocusEvent> focusEvents = new ArrayList<>();

    public Long getArchivedAssessmentModuleId() { return archivedAssessmentModuleId; }
    public void setArchivedAssessmentModuleId(Long value) { archivedAssessmentModuleId = value; }
    public boolean isFocusTerminated() { return focusTerminated; }
    public void setFocusTerminated(boolean value) { focusTerminated = value; }
    public LocalDateTime getFocusBlockedUntil() { return focusBlockedUntil; }
    public void setFocusBlockedUntil(LocalDateTime value) { focusBlockedUntil = value; }
    public List<ExamFocusEvent> getFocusEvents() { return focusEvents; }
    @Column(nullable = false, columnDefinition = "bigint default 0")
    private long answerRevision;
    @Column(length = 64)
    private String questionSetHash;

    public Long getAssessmentModuleId() { return assessmentModuleId; }
    public void setAssessmentModuleId(Long value) { assessmentModuleId = value; }
    public long getAnswerRevision() { return answerRevision; }
    public void setAnswerRevision(long value) { answerRevision = value; }
    public String getQuestionSetHash() { return questionSetHash; }
    public void setQuestionSetHash(String value) { questionSetHash = value; }

    private String cefrLevel;

    @Column(nullable = false)
    private int durationMinutes;

    @Column(nullable = false)
    private int totalQuestions;

    private int correctAnswers;
    private double percentage;
    private boolean passed;
    private int tabSwitchCount;

    @Column(nullable = false)
    private LocalDateTime startedAt;

    @Column(nullable = false)
    private LocalDateTime expiresAt;

    private LocalDateTime submittedAt;

    @OneToMany(mappedBy = "attempt", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("position ASC")
    private List<ExamAttemptQuestion> questions = new ArrayList<>();

    public Long getId() {
        return id;
    }

    public String getPublicId() {
        return publicId;
    }

    public void setPublicId(String publicId) {
        this.publicId = publicId;
    }

    public User getUser() {
        return user;
    }

    public void setUser(User user) {
        this.user = user;
    }

    public Course getCourse() {
        return course;
    }

    public void setCourse(Course course) {
        this.course = course;
    }

    public ExamAttemptStatus getStatus() {
        return status;
    }

    public void setStatus(ExamAttemptStatus status) {
        this.status = status;
    }

    public ExamType getExamType() {
        return examType == null ? ExamType.PRACTICE : examType;
    }

    public void setExamType(ExamType examType) {
        this.examType = examType;
    }

    public String getCefrLevel() {
        return cefrLevel;
    }

    public void setCefrLevel(String cefrLevel) {
        this.cefrLevel = cefrLevel;
    }

    public int getDurationMinutes() {
        return durationMinutes;
    }

    public void setDurationMinutes(int durationMinutes) {
        this.durationMinutes = durationMinutes;
    }

    public int getTotalQuestions() {
        return totalQuestions;
    }

    public void setTotalQuestions(int totalQuestions) {
        this.totalQuestions = totalQuestions;
    }

    public int getCorrectAnswers() {
        return correctAnswers;
    }

    public void setCorrectAnswers(int correctAnswers) {
        this.correctAnswers = correctAnswers;
    }

    public double getPercentage() {
        return percentage;
    }

    public void setPercentage(double percentage) {
        this.percentage = percentage;
    }

    public boolean isPassed() {
        return passed;
    }

    public void setPassed(boolean passed) {
        this.passed = passed;
    }

    public int getTabSwitchCount() {
        return tabSwitchCount;
    }

    public void setTabSwitchCount(int tabSwitchCount) {
        this.tabSwitchCount = tabSwitchCount;
    }

    public LocalDateTime getStartedAt() {
        return startedAt;
    }

    public void setStartedAt(LocalDateTime startedAt) {
        this.startedAt = startedAt;
    }

    public LocalDateTime getExpiresAt() {
        return expiresAt;
    }

    public void setExpiresAt(LocalDateTime expiresAt) {
        this.expiresAt = expiresAt;
    }

    public LocalDateTime getSubmittedAt() {
        return submittedAt;
    }

    public void setSubmittedAt(LocalDateTime submittedAt) {
        this.submittedAt = submittedAt;
    }

    public List<ExamAttemptQuestion> getQuestions() {
        return questions;
    }

    public void setQuestions(List<ExamAttemptQuestion> questions) {
        this.questions = questions;
    }
}
