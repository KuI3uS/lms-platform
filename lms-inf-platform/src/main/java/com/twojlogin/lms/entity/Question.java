package com.twojlogin.lms.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import java.util.List;

@Entity
@org.hibernate.annotations.BatchSize(size = 100)
public class Question {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(length = 4000)
    private String content;

    @Column(length = 160)
    private String subject;

    @Column(nullable = false, columnDefinition = "boolean default false")
    private boolean examOnly;
    @Column(nullable = false, columnDefinition = "boolean default false")
    private boolean retired;
    public boolean isRetired() { return retired; }
    public void setRetired(boolean value) { retired = value; }

    public String getSubject() { return subject; }
    public void setSubject(String subject) { this.subject = subject; }
    public boolean isExamOnly() { return examOnly; }
    public void setExamOnly(boolean examOnly) { this.examOnly = examOnly; }

    @ManyToOne
    @JoinColumn(name = "module_id")
    @JsonIgnore
    private CourseModule module;

    @OneToMany(mappedBy = "question", cascade = CascadeType.ALL)
    @org.hibernate.annotations.BatchSize(size = 100)
    private List<Answer> answers;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }

    public CourseModule getModule() {
        return module;
    }

    public void setModule(CourseModule module) {
        this.module = module;
    }

    public List<Answer> getAnswers() {
        return answers;
    }

    public void setAnswers(List<Answer> answers) {
        this.answers = answers;
    }
}
