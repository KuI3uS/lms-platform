package com.twojlogin.lms.repository;

import com.twojlogin.lms.entity.CourseAccessCode;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import java.util.List;
import java.util.Optional;

public interface CourseAccessCodeRepository extends JpaRepository<CourseAccessCode, Long> {
    boolean existsByCodeHash(String codeHash);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<CourseAccessCode> findByCodeHash(String codeHash);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select c from CourseAccessCode c where c.id = :id")
    Optional<CourseAccessCode> findByIdForUpdate(@org.springframework.data.repository.query.Param("id") Long id);

    List<CourseAccessCode> findAllByOrderByCreatedAtDesc();
}
