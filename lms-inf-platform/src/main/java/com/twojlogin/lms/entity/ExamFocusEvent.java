package com.twojlogin.lms.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

/** Only a browser signal, not evidence of which page or application was opened. */
@Entity
@Table(name = "exam_focus_events", uniqueConstraints = @UniqueConstraint(
        name = "uk_exam_focus_event", columnNames = {"attempt_id", "event_id"}))
public class ExamFocusEvent {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "attempt_id", nullable = false)
    private ExamAttempt attempt;
    @Column(name = "event_id", nullable = false, length = 36)
    private String eventId;
    @Column(nullable = false, length = 16)
    private String reason;
    @Column(nullable = false)
    private LocalDateTime receivedAt;
    public String getEventId() { return eventId; }
    public void setEventId(String value) { eventId = value; }
    public void setAttempt(ExamAttempt value) { attempt = value; }
    public void setReason(String value) { reason = value; }
    public LocalDateTime getReceivedAt() { return receivedAt; }
    public void setReceivedAt(LocalDateTime value) { receivedAt = value; }
}
