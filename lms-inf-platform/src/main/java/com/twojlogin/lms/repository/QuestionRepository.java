package com.twojlogin.lms.repository;

import com.twojlogin.lms.entity.Question;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface QuestionRepository extends JpaRepository<Question, Long> {
    @org.springframework.data.jpa.repository.Query("""
            select distinct q.module.course.id from Question q
            where q.examOnly = false and q.retired = false and q.module.singleAttemptExam = false
            """)
    List<Long> findPracticeCourseIds();

    int countByModuleIdAndExamOnlyTrueAndRetiredFalse(Long moduleId);

    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = "answers")
    List<Question> findByModuleId(Long moduleId);

    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = "answers")
    List<Question> findByModuleCourseId(Long courseId);
}
