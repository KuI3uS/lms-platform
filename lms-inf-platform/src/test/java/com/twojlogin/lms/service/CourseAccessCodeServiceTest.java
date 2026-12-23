package com.twojlogin.lms.service;

import com.twojlogin.lms.dto.AccessCodeCreateRequest;
import com.twojlogin.lms.dto.AccessCodeDto;
import com.twojlogin.lms.dto.AccessCodeRedemptionDto;
import com.twojlogin.lms.entity.*;
import com.twojlogin.lms.repository.CourseAccessCodeRepository;
import com.twojlogin.lms.repository.CourseEnrollmentRepository;
import com.twojlogin.lms.repository.CourseRepository;
import com.twojlogin.lms.repository.CourseAccessCodeUseRepository;
import com.twojlogin.lms.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.Authentication;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class CourseAccessCodeServiceTest {
    private CourseAccessCodeRepository codeRepository;
    private CourseEnrollmentRepository enrollmentRepository;
    private CourseAccessService accessService;
    private CourseAccessCodeService service;
    private CourseAccessCodeUseRepository uses;
    private UserRepository users;
    private Course course;
    private User student;
    private Authentication authentication;

    @BeforeEach
    void setUp() {
        codeRepository = mock(CourseAccessCodeRepository.class);
        CourseRepository courseRepository = mock(CourseRepository.class);
        enrollmentRepository = mock(CourseEnrollmentRepository.class);
        accessService = mock(CourseAccessService.class);
        NotificationService notificationService = mock(NotificationService.class);
        authentication = mock(Authentication.class);
        uses = mock(CourseAccessCodeUseRepository.class);
        users = mock(UserRepository.class);
        service = new CourseAccessCodeService(
                codeRepository, courseRepository, enrollmentRepository, accessService, notificationService, uses, users
        );

        course = new Course();
        course.setId(5L);
        course.setName("Java");
        course.setPublished(true);
        student = new User();
        student.setId(7L);
        student.setEmail("student@example.com");
        student.setRole(Role.STUDENT);

        when(courseRepository.findById(5L)).thenReturn(Optional.of(course));
        when(codeRepository.existsByCodeHash(any())).thenReturn(false);
        when(codeRepository.save(any())).thenAnswer(call -> call.getArgument(0));
        when(enrollmentRepository.save(any())).thenAnswer(call -> call.getArgument(0));
        when(accessService.currentUser(authentication)).thenReturn(student);
        when(accessService.isAdmin(student)).thenReturn(false);
        when(users.findByIdForUpdate(7L)).thenReturn(Optional.of(student));
    }

    @Test
    void generatesSingleUseCodeExpiringAfterFourteenDays() {
        LocalDateTime before = LocalDateTime.now().plusDays(14).minusSeconds(2);
        AccessCodeDto result = service.create(new AccessCodeCreateRequest(5L, AccessCodeType.THIRTY_DAYS));

        assertNotNull(result.code());
        assertTrue(result.code().matches("[A-Z2-9]{4}-[A-Z2-9]{4}-[A-Z2-9]{4}"));
        assertTrue(result.expiresAt().isAfter(before));
        assertEquals("ACTIVE", result.status());
    }

    @Test
    void redeemingThirtyDayCodeActivatesEnrollmentAndConsumesCode() {
        CourseAccessCode code = activeCode(AccessCodeType.THIRTY_DAYS);
        when(codeRepository.findByCodeHash(any())).thenReturn(Optional.of(code));
        when(enrollmentRepository.findByUserIdAndCourseId(7L, 5L)).thenReturn(Optional.empty());

        AccessCodeRedemptionDto result = service.redeem("ABCD-EFGH-JKLM", authentication);

        assertNotNull(result.accessUntil());
        assertFalse(result.unlimited());
        assertNotNull(code.getRedeemedAt());
        assertEquals(student, code.getRedeemedBy());
        verify(enrollmentRepository).save(argThat(enrollment -> enrollment.isActive()
                && enrollment.getSource() == EnrollmentSource.ACCESS_CODE));
    }

    @Test
    void expiredCodeCannotBeRedeemed() {
        CourseAccessCode code = activeCode(AccessCodeType.UNLIMITED);
        code.setExpiresAt(LocalDateTime.now().minusMinutes(1));
        when(codeRepository.findByCodeHash(any())).thenReturn(Optional.of(code));

        assertThrows(ResponseStatusException.class,
                () -> service.redeem("ABCD-EFGH-JKLM", authentication));
        verify(enrollmentRepository, never()).save(any());
    }

    @Test
    void sharedCodeAllowsTwoDistinctAccountsAndRejectsRepeatOrExhaustedCode() {
        CourseAccessCode code = activeCode(AccessCodeType.THIRTY_DAYS);
        code.setMaxUses(2);
        when(codeRepository.findByCodeHash(any())).thenReturn(Optional.of(code));
        when(enrollmentRepository.findByUserIdAndCourseId(any(), any())).thenReturn(Optional.empty());
        var first = service.redeem("ABCD-EFGH-JKLM", authentication);
        assertEquals(1, code.getUsageCount());
        assertEquals("ACTIVE", AccessCodeDto.from(code, null, LocalDateTime.now()).status());
        when(uses.existsByCodeIdAndUserId(null, 7L)).thenReturn(true);
        assertThrows(ResponseStatusException.class, () -> service.redeem("ABCD-EFGH-JKLM", authentication));
        User second = new User();
        second.setId(8L);
        when(accessService.currentUser(authentication)).thenReturn(second);
        when(users.findByIdForUpdate(8L)).thenReturn(Optional.of(second));
        var result = service.redeem("ABCD-EFGH-JKLM", authentication);
        assertFalse(result.unlimited());
        assertTrue(result.accessUntil().isAfter(first.accessUntil().minusSeconds(1)));
        assertEquals(2, code.getUsageCount());
        assertEquals("REDEEMED", AccessCodeDto.from(code, null, LocalDateTime.now()).status());
        assertThrows(ResponseStatusException.class, () -> service.redeem("ABCD-EFGH-JKLM", authentication));
        verify(uses, times(2)).save(any());
    }

    @Test
    void unlimitedCampaignCanBeRevokedAfterUse() {
        CourseAccessCode code = activeCode(AccessCodeType.THIRTY_DAYS);
        code.setMaxUses(0);
        code.setUsageCount(19);
        when(codeRepository.findByIdForUpdate(5L)).thenReturn(Optional.of(code));
        assertEquals("REVOKED", service.revoke(5L).status());
        when(codeRepository.findByCodeHash(any())).thenReturn(Optional.of(code));
        assertThrows(ResponseStatusException.class, () -> service.redeem("ABCD-EFGH-JKLM", authentication));
        verify(enrollmentRepository, never()).save(any());
    }

    @Test
    void promotionDoesNotReplaceCurrentPaidAccess() {
        CourseAccessCode code = activeCode(AccessCodeType.THIRTY_DAYS);
        code.setMaxUses(100);
        when(codeRepository.findByCodeHash(any())).thenReturn(Optional.of(code));
        CourseEnrollment paid = new CourseEnrollment();
        paid.setActive(true);
        var expires = LocalDateTime.now().plusDays(20);
        paid.setAccessExpiresAt(expires);
        when(enrollmentRepository.findByUserIdAndCourseId(7L, 5L)).thenReturn(Optional.of(paid));
        assertThrows(ResponseStatusException.class, () -> service.redeem("ABCD-EFGH-JKLM", authentication));
        assertEquals(expires, paid.getAccessExpiresAt());
        assertEquals(0, code.getUsageCount());
        verify(uses, never()).save(any());
    }

    @Test
    void createsCampaignWithIndependentValidityAndLimit() {
        AccessCodeDto result = service.create(new AccessCodeCreateRequest(5L, AccessCodeType.THIRTY_DAYS, 500, 60));
        assertEquals(500, result.maxUses());
        assertEquals(0, result.usageCount());
        assertEquals(result.createdAt().plusDays(60), result.expiresAt());
        assertThrows(ResponseStatusException.class,
                () -> service.create(new AccessCodeCreateRequest(5L, AccessCodeType.THIRTY_DAYS, -1, 60)));
    }

    private CourseAccessCode activeCode(AccessCodeType type) {
        CourseAccessCode code = new CourseAccessCode();
        code.setCourse(course);
        code.setAccessType(type);
        code.setCodeHash("hash");
        code.setCodePreview("ABCD-…-JKLM");
        code.setCreatedAt(LocalDateTime.now());
        code.setExpiresAt(LocalDateTime.now().plusDays(14));
        return code;
    }
}
