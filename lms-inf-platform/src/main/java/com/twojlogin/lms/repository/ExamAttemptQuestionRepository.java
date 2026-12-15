package com.twojlogin.lms.repository;

import com.twojlogin.lms.entity.ExamAttemptQuestion;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ExamAttemptQuestionRepository extends JpaRepository<ExamAttemptQuestion, Long> {
    boolean existsByQuestionId(Long questionId);
    @org.springframework.data.jpa.repository.Query("select distinct item.question.id from ExamAttemptQuestion item where item.question.module.id = :moduleId")
    java.util.List<Long> findUsedQuestionIdsByModuleId(@org.springframework.data.repository.query.Param("moduleId") Long moduleId);
}
