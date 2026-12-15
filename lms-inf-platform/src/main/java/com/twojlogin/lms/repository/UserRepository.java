package com.twojlogin.lms.repository;

import com.twojlogin.lms.entity.User;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Long> {

    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = "schoolClass")
    Optional<User> findByEmail(String email);

    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = "schoolClass")
    Optional<User> findByEmailIgnoreCase(String email);

    List<User> findBySchoolClassId(Long classId);

    Optional<User> findByVerificationToken(String verificationToken);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select user from User user where user.id = :id")
    Optional<User> findByIdForUpdate(@Param("id") Long id);
}
