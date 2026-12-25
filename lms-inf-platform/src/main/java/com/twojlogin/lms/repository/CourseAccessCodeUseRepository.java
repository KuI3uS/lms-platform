package com.twojlogin.lms.repository;

import com.twojlogin.lms.entity.CourseAccessCodeUse;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CourseAccessCodeUseRepository extends JpaRepository<CourseAccessCodeUse, Long> {
    boolean existsByCodeCourseIdAndCodeAccessTypeAndUserId(Long courseId, com.twojlogin.lms.entity.AccessCodeType type, Long userId);
    java.util.List<CourseAccessCodeUse> findByUserId(Long userId);
    boolean existsByCodeIdAndUserId(Long codeId, Long userId);
}
