package com.twojlogin.lms.service;

import com.twojlogin.lms.entity.*;
import com.twojlogin.lms.repository.*;
import org.junit.jupiter.api.*;
import org.springframework.security.core.Authentication;
import org.springframework.web.server.ResponseStatusException;
import java.util.Optional;
import java.math.BigDecimal;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class FreeExamAccessTest {
    UserRepository users = mock(UserRepository.class);
    CourseRepository courses = mock(CourseRepository.class);
    CourseModuleRepository modules = mock(CourseModuleRepository.class);
    LessonBlockRepository blocks = mock(LessonBlockRepository.class);
    CourseEnrollmentRepository enrollments = mock(CourseEnrollmentRepository.class);
    CourseAccessService service = new CourseAccessService(users, courses, modules, mock(LessonRepository.class),
            blocks, enrollments, mock(CourseOrderRepository.class), mock(LanguageProgressService.class));
    Authentication auth = mock(Authentication.class);
    User student;
    Course course;
    CourseModule module;
    @BeforeEach void setup() {
        student = new User(); student.setId(1L); student.setRole(Role.STUDENT);
        course = new Course(); course.setId(2L); course.setPublished(true); course.setPrice(BigDecimal.TEN);
        module = new CourseModule(); module.setId(3L); module.setCourse(course); module.setSingleAttemptExam(true);
        when(auth.isAuthenticated()).thenReturn(true); when(auth.getName()).thenReturn("student@example.test");
        when(users.findByEmail("student@example.test")).thenReturn(Optional.of(student));
        when(courses.findById(2L)).thenReturn(Optional.of(course));
        when(modules.findById(3L)).thenReturn(Optional.of(module));
    }
    @Test void allBillingModesAllowExamsWithoutEnrollment() {
        for (CourseBillingMode mode : CourseBillingMode.values()) {
            course.setBillingMode(mode);
            assertSame(course, service.requireExamCourseAccess(2L, auth));
            assertSame(module, service.requireExamModuleAccess(3L, auth));
        }
        verifyNoInteractions(enrollments);
    }
    @Test void paidLessonsAndOrdinaryModulesRemainLocked() {
        Lesson lesson = new Lesson(); lesson.setId(4L); lesson.setModule(module); lesson.setPublished(true);
        when(blocks.countByLessonIdAndPublishedTrue(4L)).thenReturn(1);
        assertSame(course, service.requireExamCourseAccess(2L, auth));
        assertFalse(service.hasAccess(student, course));
        assertEquals(402, assertThrows(ResponseStatusException.class,
                () -> service.requireModuleAccess(3L, auth)).getStatusCode().value());
        assertEquals(402, assertThrows(ResponseStatusException.class,
                () -> service.requireLessonAccess(student, lesson)).getStatusCode().value());
    }
    @Test void studentCannotTakeExamsInUnpublishedCourses() {
        course.setPublished(false);
        assertEquals(404, assertThrows(ResponseStatusException.class,
                () -> service.requireExamCourseAccess(2L, auth)).getStatusCode().value());
        assertEquals(404, assertThrows(ResponseStatusException.class,
                () -> service.requireExamModuleAccess(3L, auth)).getStatusCode().value());
    }
    @Test void administratorCanPreviewAnUnpublishedExam() {
        course.setPublished(false); student.setRole(Role.ADMIN);
        assertSame(course, service.requireExamCourseAccess(2L, auth));
        assertSame(module, service.requireExamModuleAccess(3L, auth));
    }
    @Test void freeDoesNotMeanAnonymousOrMissingUser() {
        assertEquals(401, assertThrows(ResponseStatusException.class,
                () -> service.requireExamCourseAccess(2L, null)).getStatusCode().value());
        when(auth.isAuthenticated()).thenReturn(false);
        assertEquals(401, assertThrows(ResponseStatusException.class,
                () -> service.requireExamModuleAccess(3L, auth)).getStatusCode().value());
        when(auth.isAuthenticated()).thenReturn(true);
        when(users.findByEmail(any())).thenReturn(Optional.empty());
        assertEquals(401, assertThrows(ResponseStatusException.class,
                () -> service.requireExamCourseAccess(2L, auth)).getStatusCode().value());
    }
}
