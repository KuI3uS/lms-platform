package com.twojlogin.lms.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import java.time.LocalDateTime;

@Entity
@Table(name = "course_access_code_uses", uniqueConstraints = @UniqueConstraint(
        name = "uk_course_code_use_account", columnNames = {"code_id", "user_id"}))
public class CourseAccessCodeUse {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "code_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private CourseAccessCode code;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private User user;

    @Column(nullable = false)
    private LocalDateTime usedAt;

    private Integer reminderDays;
    public Integer getReminderDays() { return reminderDays; }
    public void setReminderDays(int days) { reminderDays = days; }
    public CourseAccessCode getCode() { return code; }
    public User getUser() { return user; }
    public LocalDateTime getUsedAt() { return usedAt; }

    protected CourseAccessCodeUse() { }

    public CourseAccessCodeUse(CourseAccessCode code, User user, LocalDateTime usedAt) {
        this.code = code;
        this.user = user;
        this.usedAt = usedAt;
    }
}
