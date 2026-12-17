package com.twojlogin.lms.repository;

import com.twojlogin.lms.entity.ExamAttempt;
import com.twojlogin.lms.entity.ExamAttemptStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ExamAttemptRepository extends JpaRepository<ExamAttempt, Long> {

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from ExamAttempt a where a.publicId = :id")
    Optional<ExamAttempt> findForUpdate(@Param("id") String id);

    // The status timer only needs the attempt and course title. An overdue attempt
    // must instead be re-read under the same locks as a submission before grading.
    @Query("""
            select a from ExamAttempt a join fetch a.course
            where a.publicId = :id and a.user.id = :owner
              and a.examType = com.twojlogin.lms.entity.ExamType.CLASS_TEST
              and (a.status <> com.twojlogin.lms.entity.ExamAttemptStatus.IN_PROGRESS or a.expiresAt > :now)
              and exists (select m.id from CourseModule m
                          where m.id = coalesce(a.assessmentModuleId, a.archivedAssessmentModuleId)
                            and m.examOpen = true and m.course.published = true)
            """)
    Optional<ExamAttempt> findOpenTestStatus(@Param("id") String id, @Param("owner") Long owner,
                                             @Param("now") java.time.LocalDateTime now);

    Optional<ExamAttempt> findByUserIdAndAssessmentModuleId(Long userId, Long moduleId);
    interface ResetCandidate {
        String getPublicId();
        Long getStudentId();
    }

    @Query("""
            select a.publicId as publicId, a.user.id as studentId from ExamAttempt a
            where a.assessmentModuleId = :moduleId and a.adminResetAt is null
              and a.examType = com.twojlogin.lms.entity.ExamType.CLASS_TEST
            order by a.user.id, a.publicId
            """)
    List<ResetCandidate> findResetCandidates(@Param("moduleId") Long moduleId);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select a from ExamAttempt a
            where a.assessmentModuleId = :moduleId and a.adminResetAt is null
              and a.examType = com.twojlogin.lms.entity.ExamType.CLASS_TEST
            order by a.user.id, a.publicId
            """)
    List<ExamAttempt> findCurrentForBulkReset(@Param("moduleId") Long moduleId);

    long countByAssessmentModuleIdAndStatus(Long moduleId, ExamAttemptStatus status);

    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = "user")
    org.springframework.data.domain.Page<ExamAttempt> findByAssessmentModuleId(Long moduleId, org.springframework.data.domain.Pageable pageable);

    @Query("select a.questionSetHash from ExamAttempt a where (a.assessmentModuleId = :moduleId or a.archivedAssessmentModuleId = :moduleId) and a.questionSetHash is not null")
    List<String> findQuestionSetHashes(@Param("moduleId") Long moduleId);

    @Query("select a.publicId from ExamAttempt a where a.examType = com.twojlogin.lms.entity.ExamType.CLASS_TEST and a.status = com.twojlogin.lms.entity.ExamAttemptStatus.IN_PROGRESS and a.expiresAt <= :now")
    List<String> findExpiredClassTestIds(@Param("now") java.time.LocalDateTime now);

    void deleteByAssessmentModuleIdOrArchivedAssessmentModuleId(Long moduleId, Long archivedModuleId);

    List<ExamAttempt> findByUserIdAndExamTypeAndStatus(Long userId, com.twojlogin.lms.entity.ExamType type, ExamAttemptStatus status);

    Optional<ExamAttempt> findByPublicId(String publicId);

    @Query("select a.user.id from ExamAttempt a where a.publicId = :id")
    Optional<Long> findOwnerIdByPublicId(@Param("id") String id);

    List<ExamAttempt> findByUserIdOrderByStartedAtDesc(Long userId);

    @Query("""
            select a from ExamAttempt a join fetch a.course where a.user.id = :userId and (
                :administrator = true or a.examType <> com.twojlogin.lms.entity.ExamType.CLASS_TEST
                or exists (select m.id from CourseModule m
                    where m.id = coalesce(a.assessmentModuleId, a.archivedAssessmentModuleId)
                      and m.examOpen = true and m.course.published = true)
            ) order by a.startedAt desc
            """)
    List<ExamAttempt> findVisibleHistory(@Param("userId") Long userId, @Param("administrator") boolean administrator);

    List<ExamAttempt> findByUserIdAndCourseIdAndStatusAndPassedTrueOrderByStartedAtDesc(
            Long userId,
            Long courseId,
            ExamAttemptStatus status
    );

    long countByUserIdAndStatus(Long userId, ExamAttemptStatus status);

    boolean existsByUserIdAndStatusAndPercentageGreaterThanEqual(
            Long userId,
            ExamAttemptStatus status,
            double percentage
    );

    @Query("""
            select coalesce(avg(attempt.percentage), 0)
            from ExamAttempt attempt
            where attempt.user.id = :userId
              and attempt.status = com.twojlogin.lms.entity.ExamAttemptStatus.SUBMITTED
            """)
    double averagePercentageByUserId(@Param("userId") Long userId);

    void deleteByUserId(Long userId);

    void deleteByCourseId(Long courseId);
}
