package com.twojlogin.lms.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;

@Entity
@Table(
        name = "course_module",
        indexes = @Index(name = "idx_module_course", columnList = "course_id")
)
public class CourseModule {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String name;

    @Column(length = 200)
    private String sectionTitle;

    private boolean lessonsLocked;

    @Column(nullable = false, columnDefinition = "boolean default false")
    private boolean singleAttemptExam;
    @Column(nullable = false, columnDefinition = "boolean default false")
    private boolean examOpen;
    @Column(nullable = false, columnDefinition = "boolean default false")
    private boolean examReviewPublished;
    public boolean isExamReviewPublished() { return examReviewPublished; }
    public void setExamReviewPublished(boolean value) { examReviewPublished = value; }
    private Integer examQuestionCount;
    private Integer examDurationMinutes;

    public boolean isSingleAttemptExam() { return singleAttemptExam; }
    public void setSingleAttemptExam(boolean value) { singleAttemptExam = value; }
    public boolean isExamOpen() { return examOpen; }
    public void setExamOpen(boolean value) { examOpen = value; }
    public int getExamQuestionCount() { return examQuestionCount == null ? 50 : examQuestionCount; }
    public void setExamQuestionCount(int value) { examQuestionCount = value; }
    public int getExamDurationMinutes() { return examDurationMinutes == null ? 30 : examDurationMinutes; }
    public void setExamDurationMinutes(int value) { examDurationMinutes = value; }

    private String cefrLevel;

    @ManyToOne
    @JoinColumn(name = "course_id")
    @JsonIgnore
    private Course course;

    public boolean isLessonsLocked() {
        return lessonsLocked;
    }
    public void setLessonsLocked(boolean lessonsLocked) {
        this.lessonsLocked = lessonsLocked;
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getSectionTitle() {
        return sectionTitle;
    }

    public void setSectionTitle(String sectionTitle) {
        this.sectionTitle = sectionTitle;
    }

    public Course getCourse() {
        return course;
    }

    public void setCourse(Course course) {
        this.course = course;
    }

    public String getCefrLevel() {
        return cefrLevel == null && course != null ? course.getCefrLevel() : cefrLevel;
    }

    public void setCefrLevel(String cefrLevel) {
        this.cefrLevel = cefrLevel;
    }
}
