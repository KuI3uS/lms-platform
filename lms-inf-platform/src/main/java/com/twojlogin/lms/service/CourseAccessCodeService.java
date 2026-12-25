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
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.HexFormat;
import java.util.List;

@Service
public class CourseAccessCodeService {
    private static final ZoneId WARSAW_ZONE = ZoneId.of("Europe/Warsaw");
    private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final CourseAccessCodeRepository codeRepository;
    private final CourseRepository courseRepository;
    private final CourseAccessCodeUseRepository useRepository;
    private final UserRepository userRepository;
    private final CourseEnrollmentRepository enrollmentRepository;
    private final CourseAccessService accessService;
    private final NotificationService notificationService;

    public CourseAccessCodeService(
            CourseAccessCodeRepository codeRepository,
            CourseRepository courseRepository,
            CourseEnrollmentRepository enrollmentRepository,
            CourseAccessService accessService,
            NotificationService notificationService,
            CourseAccessCodeUseRepository useRepository,
            UserRepository userRepository
    ) {
        this.codeRepository = codeRepository;
        this.courseRepository = courseRepository;
        this.enrollmentRepository = enrollmentRepository;
        this.accessService = accessService;
        this.notificationService = notificationService;
        this.useRepository = useRepository;
        this.userRepository = userRepository;
    }

    @Transactional
    public AccessCodeDto create(AccessCodeCreateRequest request) {
        if (request == null || request.courseId() == null || request.accessType() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Wybierz kurs i rodzaj dostępu");
        }
        Course course = courseRepository.findById(request.courseId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Kurs nie istnieje"));
        int maxUses = request.maxUses() == null ? 1 : request.maxUses();
        int validityDays = request.validityDays() == null ? 14 : request.validityDays();
        if (maxUses < 0 || maxUses > 1_000_000 || validityDays < 1 || validityDays > 365) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Nieprawidłowy limit użyć lub termin ważności kodu");
        }
        String code = uniqueCode();
        String name = request.publicName() == null ? "" : request.publicName().trim().toUpperCase(java.util.Locale.ROOT);
        if (!name.isEmpty()) {
            if (!name.matches("[A-Z0-9]{5,20}") || TrialCampaigns.ORIGINAL.containsValue(name)
                    || maxUses == 1 || request.accessType() != AccessCodeType.THIRTY_DAYS
                    || !TrialCampaigns.eligible(course)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Wybierz opublikowany kurs INF z abonamentem i podaj unikalną nazwę kampanii (5–20 liter lub cyfr).");
            }
            if (codeRepository.existsByCodeHash(hash(name))) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Ta nazwa jest już zajęta");
            }
            code = name;
        }
        LocalDateTime now = now();
        CourseAccessCode entity = new CourseAccessCode();
        if (!name.isEmpty()) entity.setPublicName(name);
        entity.setCodeHash(hash(normalize(code)));
        entity.setCodePreview(code.substring(0, 4) + "-…-" + code.substring(code.length() - 4));
        entity.setCourse(course);
        entity.setAccessType(request.accessType());
        entity.setCreatedAt(now);
        entity.setExpiresAt(now.plusDays(validityDays));
        entity.setMaxUses(maxUses);
        entity.setUsageCount(0);
        return AccessCodeDto.from(codeRepository.save(entity), code, now);
    }

    @Transactional(readOnly = true)
    public List<AccessCodeDto> all() {
        LocalDateTime now = now();
        return codeRepository.findAllByOrderByCreatedAtDesc().stream()
                .map(value -> AccessCodeDto.from(value, null, now))
                .toList();
    }

    @Transactional
    public AccessCodeDto revoke(Long id) {
        CourseAccessCode code = codeRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Kod nie istnieje"));
        if (code.isExhausted()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Wykorzystanego kodu nie można unieważnić");
        }
        if (code.getRevokedAt() == null) code.setRevokedAt(now());
        return AccessCodeDto.from(codeRepository.save(code), null, now());
    }

    @Transactional
    public AccessCodeRedemptionDto redeem(String rawCode, Authentication authentication) {
        User user = accessService.currentUser(authentication);
        if (accessService.isAdmin(user)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Administrator ma już dostęp do wszystkich kursów");
        }
        String normalized = normalize(rawCode);
        if (TrialCampaigns.ORIGINAL.containsValue(normalized)) {
            return redeemHash(TrialCampaigns.originalHash(normalized), user);
        }
        if (normalized.length() < 5 || normalized.length() > 20) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Nieprawidłowy kod dostępu");
        }
        return redeemHash(hash(normalized), user);
    }

    AccessCodeRedemptionDto redeemHash(String digest, User user) {
        CourseAccessCode code = codeRepository.findByCodeHash(digest)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Kod jest nieprawidłowy"));
        LocalDateTime now = now();
        if (code.getRevokedAt() != null) {
            throw new ResponseStatusException(HttpStatus.GONE, "Ten kod został unieważniony");
        }
        if (code.isExhausted() || (code.isShared() && useRepository.existsByCodeIdAndUserId(code.getId(), user.getId()))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Ten kod został już wykorzystany");
        }
        if (!code.getExpiresAt().isAfter(now)) {
            throw new ResponseStatusException(HttpStatus.GONE, "Termin ważności tego kodu upłynął");
        }

        // Serialize access updates with purchases and other promotions for this account.
        userRepository.findByIdForUpdate(user.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
        if (code.isShared() && !code.getCourse().isPublished()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Kurs nie istnieje");
        }
        if (TrialCampaigns.name(code) != null) {
            if (!TrialCampaigns.eligible(code.getCourse()) || accessService.isAdmin(user))
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Promocja niedostępna");
            if (useRepository.existsByCodeCourseIdAndCodeAccessTypeAndUserId(code.getCourse().getId(), AccessCodeType.THIRTY_DAYS, user.getId()))
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Okres próbny tego kursu został już wykorzystany");
        }
        CourseEnrollment enrollment = enrollmentRepository
                .findByUserIdAndCourseId(user.getId(), code.getCourse().getId())
                .orElseGet(CourseEnrollment::new);
        if (enrollment.isActive() && enrollment.getAccessExpiresAt() == null && enrollment.getId() != null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Masz już bezterminowy dostęp do tego kursu");
        }
        if (code.isShared() && code.getAccessType() == AccessCodeType.THIRTY_DAYS
                && enrollment.isActive() && enrollment.getAccessExpiresAt() != null
                && enrollment.getAccessExpiresAt().isAfter(now)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Masz już aktywny dostęp do tego kursu");
        }
        enrollment.setUser(user);
        enrollment.setCourse(code.getCourse());
        enrollment.setSource(EnrollmentSource.ACCESS_CODE);
        enrollment.setActive(true);
        enrollment.setEnrolledAt(now);
        if (code.getAccessType() == AccessCodeType.UNLIMITED) {
            enrollment.setAccessExpiresAt(null);
        } else {
            LocalDateTime current = enrollment.getAccessExpiresAt();
            enrollment.setAccessExpiresAt(current != null && current.isAfter(now)
                    ? current.plusDays(30)
                    : now.plusDays(30));
        }
        enrollment = enrollmentRepository.save(enrollment);
        code.setUsageCount(code.getUsageCount() + 1);
        if (code.isShared()) {
            useRepository.save(new CourseAccessCodeUse(code, user, now));
        } else {
            code.setRedeemedAt(now);
            code.setRedeemedBy(user);
        }
        codeRepository.save(code);

        String title = courseTitle(code.getCourse());
        notificationService.create(
                user, NotificationType.COURSE_ACCESS, "Kod został wykorzystany",
                "Odblokowaliśmy kurs „" + title + "”.", "/modules/" + code.getCourse().getId()
        );
        return new AccessCodeRedemptionDto(
                code.getCourse().getId(), title, enrollment.getAccessExpiresAt(),
                enrollment.getAccessExpiresAt() == null
        );
    }

    private String uniqueCode() {
        for (int attempt = 0; attempt < 10; attempt++) {
            StringBuilder raw = new StringBuilder(12);
            for (int i = 0; i < 12; i++) raw.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
            String normalized = raw.toString();
            if (!codeRepository.existsByCodeHash(hash(normalized))) {
                return normalized.substring(0, 4) + "-" + normalized.substring(4, 8) + "-" + normalized.substring(8);
            }
        }
        throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Nie udało się wygenerować kodu");
    }

    private String normalize(String code) {
        return code == null ? "" : code.toUpperCase().replaceAll("[^A-Z0-9]", "");
    }

    static String hash(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private String courseTitle(Course course) {
        return course.getTitle() == null ? course.getName() : course.getTitle();
    }

    private LocalDateTime now() { return LocalDateTime.now(WARSAW_ZONE); }
}
