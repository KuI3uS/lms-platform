package com.twojlogin.lms.repository;

import com.twojlogin.lms.entity.CourseAccessCodeUse;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CourseAccessCodeUseRepository extends JpaRepository<CourseAccessCodeUse, Long> {
    boolean existsByCodeIdAndUserId(Long codeId, Long userId);
}
