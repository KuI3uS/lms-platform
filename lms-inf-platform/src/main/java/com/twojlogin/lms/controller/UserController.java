package com.twojlogin.lms.controller;

import com.twojlogin.lms.entity.Role;
import com.twojlogin.lms.dto.AuthenticatedUserDto;
import com.twojlogin.lms.dto.SubmissionResultDto;
import com.twojlogin.lms.dto.UserDto;
import com.twojlogin.lms.repository.SchoolClassRepository;
import com.twojlogin.lms.repository.SubmissionRepository;
import com.twojlogin.lms.repository.UserRepository;
import com.twojlogin.lms.repository.LessonProgressRepository;
import com.twojlogin.lms.repository.TaskAttemptRepository;
import com.twojlogin.lms.repository.CourseEnrollmentRepository;
import com.twojlogin.lms.repository.CourseOrderRepository;
import com.twojlogin.lms.repository.UserNotificationRepository;
import com.twojlogin.lms.repository.UserAchievementRepository;
import com.twojlogin.lms.repository.CourseCertificateRepository;
import com.twojlogin.lms.repository.StudyActivityRepository;
import com.twojlogin.lms.repository.ExamAttemptRepository;
import com.twojlogin.lms.repository.GamificationProfileRepository;
import com.twojlogin.lms.repository.LanguageReviewProgressRepository;
import com.twojlogin.lms.repository.TutoringBookingRepository;
import com.twojlogin.lms.repository.LessonSubmissionRepository;
import com.twojlogin.lms.repository.PasswordResetTokenRepository;
import com.twojlogin.lms.repository.CourseProgressRepository;
import jakarta.transaction.Transactional;
import org.springframework.security.access.prepost.PreAuthorize;
import com.twojlogin.lms.entity.User;
import org.springframework.security.core.Authentication;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import com.twojlogin.lms.entity.SchoolClass;
import com.twojlogin.lms.util.ClassNameNormalizer;

import java.util.List;

@RestController
@RequestMapping("/api")
public class UserController {

    private final UserRepository userRepository;
    private final SubmissionRepository submissionRepository;
    private final SchoolClassRepository schoolClassRepository;
    private final LessonProgressRepository lessonProgressRepository;
    private final TaskAttemptRepository taskAttemptRepository;
    private final CourseEnrollmentRepository enrollmentRepository;
    private final CourseOrderRepository orderRepository;
    private final UserNotificationRepository notificationRepository;
    private final UserAchievementRepository achievementRepository;
    private final CourseCertificateRepository certificateRepository;
    private final StudyActivityRepository activityRepository;
    private final ExamAttemptRepository examAttemptRepository;
    private final TutoringBookingRepository tutoringBookingRepository;
    private final GamificationProfileRepository gamificationProfileRepository;
    private final LanguageReviewProgressRepository reviewRepository;
    private final LessonSubmissionRepository lessonSubmissionRepository;
    private final PasswordResetTokenRepository passwordResetTokenRepository;
    private final CourseProgressRepository courseProgressRepository;

    public UserController(UserRepository userRepository,
                          SubmissionRepository submissionRepository,
                          SchoolClassRepository schoolClassRepository,
                          LessonProgressRepository lessonProgressRepository,
                          TaskAttemptRepository taskAttemptRepository,
                          CourseEnrollmentRepository enrollmentRepository,
                          CourseOrderRepository orderRepository,
                          UserNotificationRepository notificationRepository,
                          UserAchievementRepository achievementRepository,
                          CourseCertificateRepository certificateRepository,
                          StudyActivityRepository activityRepository,
                          ExamAttemptRepository examAttemptRepository,
                          TutoringBookingRepository tutoringBookingRepository,
                          GamificationProfileRepository gamificationProfileRepository,
                          LanguageReviewProgressRepository reviewRepository,
                          LessonSubmissionRepository lessonSubmissionRepository,
                          PasswordResetTokenRepository passwordResetTokenRepository,
                          CourseProgressRepository courseProgressRepository) {
        this.userRepository = userRepository;
        this.submissionRepository = submissionRepository;
        this.schoolClassRepository = schoolClassRepository;
        this.lessonProgressRepository = lessonProgressRepository;
        this.taskAttemptRepository = taskAttemptRepository;
        this.enrollmentRepository = enrollmentRepository;
        this.orderRepository = orderRepository;
        this.notificationRepository = notificationRepository;
        this.achievementRepository = achievementRepository;
        this.certificateRepository = certificateRepository;
        this.activityRepository = activityRepository;
        this.examAttemptRepository = examAttemptRepository;
        this.tutoringBookingRepository = tutoringBookingRepository;
        this.gamificationProfileRepository = gamificationProfileRepository;
        this.reviewRepository = reviewRepository;
        this.lessonSubmissionRepository = lessonSubmissionRepository;
        this.passwordResetTokenRepository = passwordResetTokenRepository;
        this.courseProgressRepository = courseProgressRepository;
    }

    @PreAuthorize("hasRole('ADMIN')")
    @GetMapping("/users")
    public List<UserDto> getAllUsers() {
        return userRepository.findAll().stream().map(UserDto::from).toList();
    }

    @PreAuthorize("hasRole('ADMIN')")
    @PutMapping("/users/{id}/role")
    public UserDto changeRole(@PathVariable Long id, @RequestParam String role) {
        User user = userRepository.findById(id)
                .orElseThrow();

        user.setRole(Role.valueOf(role));
        return UserDto.from(userRepository.save(user));
    }

    @PreAuthorize("hasRole('ADMIN')")
    @DeleteMapping("/users/{id}")
    @Transactional
    public void deleteUser(@PathVariable Long id) {
        if (!userRepository.existsById(id)) {
            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "Konto użytkownika nie istnieje."
            );
        }
        lessonSubmissionRepository.deleteByUserId(id);
        submissionRepository.deleteByUserId(id);
        taskAttemptRepository.deleteByUserId(id);
        reviewRepository.deleteByUserId(id);
        lessonProgressRepository.deleteByUserId(id);
        examAttemptRepository.deleteByUserId(id);
        certificateRepository.deleteByUserId(id);
        achievementRepository.deleteByUserId(id);
        notificationRepository.deleteByUserId(id);
        activityRepository.deleteByUserId(id);
        orderRepository.clearConfirmedBy(id);
        orderRepository.deleteByUserId(id);
        enrollmentRepository.deleteByUserId(id);
        courseProgressRepository.deleteByUserId(id);
        gamificationProfileRepository.deleteByUserId(id);
        passwordResetTokenRepository.deleteByUserId(id);
        tutoringBookingRepository.clearStudent(id);
        userRepository.deleteById(id);
        userRepository.flush();
    }

    @PreAuthorize("hasRole('ADMIN')")
    @GetMapping("/class/{id}/users")
    public List<UserDto> getUsersByClass(@PathVariable Long id) {
        return userRepository.findBySchoolClassId(id).stream().map(UserDto::from).toList();
    }

    @GetMapping("/me")
    public AuthenticatedUserDto me(Authentication authentication) {
        if (authentication.getPrincipal() instanceof com.twojlogin.lms.security.CustomUserDetailsService.SessionUser principal) {
            return principal.profile();
        }
        User user = userRepository.findByEmail(authentication.getName()).orElseThrow();
        return AuthenticatedUserDto.from(user);
    }

    @GetMapping("/my-results")
    public List<SubmissionResultDto> myResults(Authentication authentication) {
        User user = userRepository.findByEmail(authentication.getName())
                .orElseThrow();

        return submissionRepository.findByUserId(user.getId()).stream()
                .map(SubmissionResultDto::from)
                .toList();
    }
    @PreAuthorize("hasRole('ADMIN')")
    @PutMapping("/users/{id}/class")
    public UserDto changeClass(@PathVariable Long id, @RequestParam String className) {
        User user = userRepository.findById(id)
                .orElseThrow();

        String normalizedClassName = ClassNameNormalizer.normalize(className);

        SchoolClass schoolClass = schoolClassRepository
                .findByName(normalizedClassName)
                .orElseGet(() -> {
                    SchoolClass newClass = new SchoolClass();
                    newClass.setName(normalizedClassName);
                    return schoolClassRepository.save(newClass);
                });

        user.setSchoolClass(schoolClass);

        return UserDto.from(userRepository.save(user));
    }
}
