package com.twojlogin.lms.service;

import com.twojlogin.lms.dto.*;
import com.twojlogin.lms.entity.*;
import com.twojlogin.lms.repository.*;
import com.twojlogin.lms.util.CourseContentLanguage;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.security.SecureRandom;
import java.time.*;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class ClassTestService {
    public static final int FOCUS_LIMIT = 3;
    public static final int COOLDOWN_MINUTES = 60;
    private final CourseModuleRepository modules;
    private final QuestionRepository questions;
    private final ExamAttemptRepository attempts;
    private final CourseAccessService access;
    private final UserRepository users;
    private final ExamAttemptQuestionRepository attemptItems;
    private final SecureRandom random = new SecureRandom();
    public ClassTestService(CourseModuleRepository modules, QuestionRepository questions,
                            ExamAttemptRepository attempts, CourseAccessService access, UserRepository users, ExamAttemptQuestionRepository attemptItems) {
        this.modules = modules; this.questions = questions; this.attempts = attempts; this.access = access;
        this.users = users;
        this.attemptItems = attemptItems;
    }

    @Transactional(readOnly = true)
    public List<ClassTestSummaryDto> available(Authentication authentication, String language) {
        User user = access.currentUser(authentication);
        String lang = CourseContentLanguage.requireSupported(language);
        boolean blocked = blocked(user);
        return modules.findClassTestModules().stream()
                .filter(CourseModule::isExamOpen)
                .filter(module -> lang.equals(module.getCourse().getContentLanguage()))
                .filter(module -> access.isAdmin(user) || module.getCourse().isPublished())
                .map(module -> {
                    var attempt = attempts.findByUserIdAndAssessmentModuleId(user.getId(), module.getId());
                    if (module.isExamReviewPublished() && attempt.isEmpty() && !access.isAdmin(user)) return null;
                    String status = attempt.map(a -> a.getStatus().name()).orElse("READY");
                    boolean retry = !module.isExamReviewPublished() && attempt.map(ExamAttempt::isFocusTerminated).orElse(false);
                    if ((attempt.isEmpty() || retry) && blocked) status = "COOLDOWN";
                    else if (retry && module.isExamOpen()) status = "RETRY_AVAILABLE";
                    var current = attempt.filter(a -> !retry);
                    return new ClassTestSummaryDto(module.getId(), module.getCourse().getId(), module.getName(),
                            courseTitle(module.getCourse()), lang,
                            current.map(ExamAttempt::getTotalQuestions).orElse(module.getExamQuestionCount()),
                            current.map(ExamAttempt::getDurationMinutes).orElse(module.getExamDurationMinutes()),
                            attempt.map(ExamAttempt::getPublicId).orElse(null),
                            status, toInstant(user.getClassTestBlockedUntil()), Instant.now());
                }).filter(Objects::nonNull).toList();
    }

    @Transactional
    public ExamAttemptDto start(Long moduleId, Authentication authentication) {
        User user = lockedUser(authentication);
        // Serialises simultaneous starts/imports; a DB unique key is a second safeguard.
        CourseModule module = modules.findForExamUpdate(moduleId).orElseThrow(() -> bad("Nie znaleziono sprawdzianu."));
        access.requireExamModuleAccess(moduleId, authentication);
        if (!module.isSingleAttemptExam()) throw bad("Ten moduł nie jest sprawdzianem.");
        if (!module.isExamOpen() && !access.isAdmin(user)) throw closedTest();
        var existing = attempts.findByUserIdAndAssessmentModuleId(user.getId(), moduleId);
        ExamAttempt previous = null;
        if (existing.isPresent()) {
            ExamAttempt attempt = attempts.findForUpdate(existing.get().getPublicId()).orElseThrow();
            expire(attempt);
            // Normal submissions/expiry are final. Only focus termination permits a delayed retry.
            if (!attempt.isFocusTerminated()) return dto(attempt);
            previous = attempt;
        }
        if (blocked(user)) throw new ResponseStatusException(HttpStatus.LOCKED,
                "Po trzech opuszczeniach sprawdzianu obowiązuje 60 minut przerwy. Termin odblokowania jest widoczny na liście sprawdzianów.");
        if (module.isExamReviewPublished() && !access.isAdmin(user)) throw new ResponseStatusException(HttpStatus.LOCKED,
                "Sprawdzian jest w trybie omówienia. Nowe podejścia nie są dostępne.");
        for (ExamAttempt other : attempts.findByUserIdAndExamTypeAndStatus(user.getId(), ExamType.CLASS_TEST, ExamAttemptStatus.IN_PROGRESS)) {
            expire(other);
            if (other.getStatus() == ExamAttemptStatus.IN_PROGRESS) throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Najpierw zakończ trwający sprawdzian. Nie można rozpoczynać kilku sprawdzianów jednocześnie.");
        }
        List<Question> pool = questions.findByModuleId(moduleId).stream().filter(q -> q.isExamOnly() && !q.isRetired()).toList();
        int count = module.getExamQuestionCount();
        if (pool.size() < count) throw bad("Pula sprawdzianu ma za mało pytań. Administrator musi ją uzupełnić.");
        Set<String> used = new HashSet<>(attempts.findQuestionSetHashes(moduleId));
        List<Question> selected = List.of();
        String hash = null;
        for (int retry = 0; retry < 64; retry++) {
            selected = balancedDraw(pool, count);
            hash = QuestionImportService.digest(selected.stream().map(Question::getId).sorted().map(String::valueOf).collect(Collectors.joining(",")));
            if (!used.contains(hash)) break;
            hash = null;
        }
        if (hash == null) throw new ResponseStatusException(HttpStatus.CONFLICT,
                "Nie można wylosować kolejnego różnego zestawu. Administrator musi powiększyć pulę pytań.");
        Collections.shuffle(selected, random);
        LocalDateTime now = utcNow();
        ExamAttempt attempt = new ExamAttempt();
        attempt.setPublicId(UUID.randomUUID().toString());
        attempt.setUser(user); attempt.setCourse(module.getCourse());
        attempt.setAssessmentModuleId(moduleId); attempt.setQuestionSetHash(hash);
        attempt.setExamType(ExamType.CLASS_TEST); attempt.setStatus(ExamAttemptStatus.IN_PROGRESS);
        attempt.setDurationMinutes(module.getExamDurationMinutes()); attempt.setTotalQuestions(count);
        attempt.setStartedAt(now); attempt.setExpiresAt(now.plusMinutes(module.getExamDurationMinutes()));
        List<ExamAttemptQuestion> assigned = new ArrayList<>();
        for (Question question : selected) {
            ExamAttemptQuestion item = new ExamAttemptQuestion();
            item.setAttempt(attempt); item.setQuestion(question); item.setPosition(assigned.size() + 1);
            List<Long> order = new ArrayList<>(question.getAnswers().stream().map(Answer::getId).toList());
            Collections.shuffle(order, random);
            item.setAnswerOrder(order.stream().map(String::valueOf).collect(Collectors.joining(",")));
            assigned.add(item);
        }
        attempt.setQuestions(assigned);
        if (previous != null) {
            previous.setArchivedAssessmentModuleId(moduleId);
            previous.setAssessmentModuleId(null);
            attempts.saveAndFlush(previous);
        }
        return dto(attempts.save(attempt));
    }

    private List<Question> balancedDraw(List<Question> pool, int count) {
        Map<String, List<Question>> subjects = pool.stream().collect(Collectors.groupingBy(
                question -> question.getSubject() == null ? "Ogólne" : question.getSubject(), TreeMap::new, Collectors.toList()));
        // Draw in rounds: a small subject cannot prevent using questions from the others.
        var groups = new ArrayList<>(subjects.values());
        Collections.shuffle(groups, random);
        groups.forEach(group -> Collections.shuffle(group, random));
        List<Question> selected = new ArrayList<>(count);
        for (int round = 0; selected.size() < count; round++) {
            for (var group : groups) {
                if (group.size() > round) selected.add(group.get(round));
                if (selected.size() == count) break;
            }
        }
        return selected;
    }

    @Transactional
    public Optional<ExamAttemptDto> getIfClassTest(String publicId, Authentication authentication) {
        ExamAttempt attempt = owned(publicId, authentication, true);
        if (attempt.getExamType() != ExamType.CLASS_TEST) return Optional.empty();
        expire(attempt);
        return Optional.of(dto(attempt));
    }

    @Transactional
    public ExamAttemptDto saveAnswers(String publicId, ExamSaveRequest request, Authentication authentication) {
        ExamAttempt attempt = owned(publicId, authentication, false);
        if (attempt.getExamType() != ExamType.CLASS_TEST) throw bad("Zapis dotyczy sprawdzianu.");
        expire(attempt);
        if (attempt.getStatus() == ExamAttemptStatus.IN_PROGRESS) applyAnswers(attempt, request);
        return dto(attempt, false);
    }

    @Transactional
    public Optional<ExamAttemptDto> submitIfClassTest(String publicId, ExamSubmitRequest request, Authentication authentication) {
        ExamAttempt attempt = owned(publicId, authentication, false);
        if (attempt.getExamType() != ExamType.CLASS_TEST) return Optional.empty();
        expire(attempt);
        if (attempt.getStatus() == ExamAttemptStatus.IN_PROGRESS) {
            if (request != null && request.answers() != null) {
                if (request.revision() == null) throw bad("Brakuje wersji zapisu odpowiedzi. Odśwież stronę sprawdzianu.");
                applyAnswers(attempt, new ExamSaveRequest(request.answers(), request.revision()));
            }
            // Formal-test warning counts are server-owned, never taken from submit payloads.
            finish(attempt, false);
        }
        return Optional.of(dto(attempt));
    }

    private void applyAnswers(ExamAttempt attempt, ExamSaveRequest request) {
        if (request == null || request.answers() == null || request.answers().size() > attempt.getTotalQuestions()
                || request.revision() < 0 || request.revision() > 9_007_199_254_740_991L) throw bad("Nieprawidłowy zapis odpowiedzi.");
        if (request.revision() <= attempt.getAnswerRevision()) return;
        Map<Long, Long> incoming = new HashMap<>();
        Set<Long> allowedQuestions = attempt.getQuestions().stream().map(q -> q.getQuestion().getId()).collect(Collectors.toSet());
        for (ExamAnswerRequest answer : request.answers()) {
            if (answer == null || answer.questionId() == null || answer.answerId() == null
                    || !allowedQuestions.contains(answer.questionId()) || incoming.put(answer.questionId(), answer.answerId()) != null)
                throw bad("Odpowiedź nie należy do tego sprawdzianu.");
            Question question = attempt.getQuestions().stream().map(ExamAttemptQuestion::getQuestion)
                    .filter(q -> q.getId().equals(answer.questionId())).findFirst().orElseThrow();
            if (question.getAnswers().stream().noneMatch(a -> a.getId().equals(answer.answerId()))) throw bad("Wybrana odpowiedź nie należy do pytania.");
        }
        for (ExamAttemptQuestion item : attempt.getQuestions()) item.setSelectedAnswerId(incoming.get(item.getQuestion().getId()));
        attempt.setAnswerRevision(request.revision());
        attempts.save(attempt);
    }

    @Transactional
    public ExamAttemptDto focusEvent(String publicId, ExamFocusRequest request, Authentication authentication) {
        ExamAttempt attempt = owned(publicId, authentication, false);
        if (attempt.getExamType() != ExamType.CLASS_TEST) throw bad("Ostrzeżenia dotyczą wyłącznie sprawdzianów.");
        expire(attempt);
        if (attempt.getStatus() != ExamAttemptStatus.IN_PROGRESS) return dto(attempt, false);
        if (request == null || request.eventId() == null
                || !request.eventId().matches("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")
                || !Set.of("HIDDEN", "BLUR", "PAGEHIDE").contains(request.reason() == null ? "" : request.reason()))
            throw bad("Nieprawidłowe zgłoszenie opuszczenia sprawdzianu.");
        String id = request.eventId().toLowerCase(Locale.ROOT);
        if (attempt.getFocusEvents().stream().anyMatch(event -> event.getEventId().equals(id))) return dto(attempt, false);
        LocalDateTime now = utcNow();
        ExamFocusEvent event = new ExamFocusEvent();
        event.setAttempt(attempt); event.setEventId(id); event.setReason(request.reason()); event.setReceivedAt(now);
        attempt.getFocusEvents().add(event);
        attempt.setTabSwitchCount(attempt.getFocusEvents().size());
        if (attempt.getTabSwitchCount() >= FOCUS_LIMIT) {
            attempt.setFocusTerminated(true);
            LocalDateTime until = now.plusMinutes(COOLDOWN_MINUTES);
            attempt.setFocusBlockedUntil(until);
            attempt.getUser().setClassTestBlockedUntil(until);
            users.save(attempt.getUser());
            finish(attempt, false);
        } else attempts.save(attempt);
        return dto(attempt, false);
    }

    @Transactional
    public ExamAttemptDto focusStatus(String publicId, Authentication authentication) {
        Long owner = authentication.getPrincipal() instanceof com.twojlogin.lms.security.CustomUserDetailsService.SessionUser principal
                ? principal.profile().id() : access.currentUser(authentication).getId();
        var status = attempts.findOpenTestStatus(publicId, owner, utcNow());
        if (status.isPresent()) return dto(status.get(), false, false);
        // Expiry, closed tests and access errors use the authoritative path.
        ExamAttempt attempt = owned(publicId, authentication, false);
        if (attempt.getExamType() != ExamType.CLASS_TEST) throw bad("Ostrzeżenia dotyczą wyłącznie sprawdzianów.");
        expire(attempt);
        return dto(attempt, false, false);
    }

    @Transactional(readOnly = true)
    public ClassTestAdminDto.Page adminAttempts(Long moduleId, int page, Authentication authentication) {
        requireAdmin(authentication);
        if (page < 0 || page > 100_000) throw bad("Nieprawidłowa strona listy podejść.");
        CourseModule module = modules.findById(moduleId).orElseThrow(() -> bad("Nie znaleziono sprawdzianu."));
        if (!module.isSingleAttemptExam()) throw bad("Ten moduł nie jest sprawdzianem.");
        var result = attempts.findByAssessmentModuleId(moduleId, org.springframework.data.domain.PageRequest.of(
                page, 50, org.springframework.data.domain.Sort.by("startedAt").descending().and(org.springframework.data.domain.Sort.by("id").descending())));
        var rows = result.getContent().stream().map(attempt -> {
            User student = attempt.getUser();
            String name = ((student.getFirstName() == null ? "" : student.getFirstName()) + " "
                    + (student.getLastName() == null ? "" : student.getLastName())).trim();
            return new ClassTestAdminDto.Row(attempt.getPublicId(), student.getId(), name, student.getEmail(),
                    attempt.getStatus(), attempt.getCorrectAnswers(), attempt.getTotalQuestions(),
                    attempt.getTabSwitchCount(), attempt.isFocusTerminated(),
                    attempt.getStatus() == ExamAttemptStatus.IN_PROGRESS ? null : scoreConsistent(attempt), recomputedCorrect(attempt));
        }).toList();
        return new ClassTestAdminDto.Page(rows, result.getTotalElements(), result.hasNext() ? page + 1 : null);
    }

    @Transactional
    public ClassTestAdminDto.ResetResult adminReset(Long moduleId, String publicId,
            ClassTestAdminDto.ResetRequest request, Authentication authentication) {
        User administrator = requireAdmin(authentication);
        String reason = request == null || request.reason() == null ? "" : request.reason().trim();
        if (reason.length() < 5 || reason.length() > 500) throw bad("Podaj powód resetu: od 5 do 500 znaków.");
        Long studentId = attempts.findOwnerIdByPublicId(publicId).orElseThrow(() -> bad("Nie znaleziono podejścia."));
        User student = users.findByIdForUpdate(studentId).orElseThrow();
        modules.findForExamUpdate(moduleId).orElseThrow(() -> bad("Nie znaleziono sprawdzianu."));
        ExamAttempt attempt = attempts.findForUpdate(publicId).orElseThrow();
        if (attempt.getExamType() != ExamType.CLASS_TEST || !(moduleId.equals(attempt.getAssessmentModuleId())
                || moduleId.equals(attempt.getArchivedAssessmentModuleId()))) throw bad("Podejście nie należy do wybranego sprawdzianu.");
        if (attempt.getAdminResetAt() != null) return new ClassTestAdminDto.ResetResult(true, publicId);
        if (!moduleId.equals(attempt.getAssessmentModuleId())) throw new ResponseStatusException(HttpStatus.CONFLICT,
                "Uczeń ma już nowsze podejście. Odśwież listę przed resetem.");
        resetAttempt(attempt, student, administrator, moduleId, reason, utcNow(), true);
        attempts.saveAndFlush(attempt);
        // Keep the teacher's availability setting unchanged. No exam is opened for the class here.
        return new ClassTestAdminDto.ResetResult(true, publicId);
    }

    @Transactional(readOnly = true)
    public ClassTestAdminDto.ResetAllPreview previewResetAll(Long moduleId, Authentication authentication) {
        requireAdmin(authentication);
        CourseModule module = modules.findById(moduleId).orElseThrow(() -> bad("Nie znaleziono sprawdzianu."));
        if (!module.isSingleAttemptExam()) throw bad("Ten moduł nie jest sprawdzianem.");
        var candidates = attempts.findResetCandidates(moduleId);
        return new ClassTestAdminDto.ResetAllPreview(candidates.size(),
                attempts.countByAssessmentModuleIdAndStatus(moduleId, ExamAttemptStatus.IN_PROGRESS),
                resetToken(moduleId, candidates), module.isExamOpen(), module.isExamReviewPublished());
    }

    @Transactional
    public ClassTestAdminDto.ResetAllResult adminResetAll(Long moduleId, ClassTestAdminDto.ResetAllRequest request,
                                                         Authentication authentication) {
        User administrator = requireAdmin(authentication);
        String reason = request == null || request.reason() == null ? "" : request.reason().trim();
        if (reason.length() < 5 || reason.length() > 500) throw bad("Podaj powód resetu: od 5 do 500 znaków.");
        if (!"RESETUJ WSZYSTKIE".equals(request.confirmation()))
            throw bad("Potwierdź reset wszystkich podejść, wpisując RESETUJ WSZYSTKIE.");
        var candidates = attempts.findResetCandidates(moduleId);
        requireResetSnapshot(moduleId, candidates, request.resetToken());
        // Same lock order as start()/single reset: users first, then module, then attempts.
        // Sorting user IDs also serialises overlapping bulk resets without reversing that order.
        Map<Long, User> lockedStudents = new HashMap<>();
        for (Long studentId : candidates.stream().map(ExamAttemptRepository.ResetCandidate::getStudentId).distinct().sorted().toList()) {
            lockedStudents.put(studentId, users.findByIdForUpdate(studentId)
                    .orElseThrow(() -> bad("Nie znaleziono ucznia.")));
        }
        CourseModule module = modules.findForExamUpdate(moduleId).orElseThrow(() -> bad("Nie znaleziono sprawdzianu."));
        if (!module.isSingleAttemptExam()) throw bad("Ten moduł nie jest sprawdzianem.");
        // A newly started/replaced attempt must never be reset using an older confirmation.
        // A locking read is also a current read under MySQL REPEATABLE READ; a second
        // ordinary SELECT could incorrectly reuse the transaction's earlier snapshot.
        var current = attempts.findCurrentForBulkReset(moduleId);
        String currentToken = resetTokenValues(moduleId, current.stream()
                .map(item -> item.getUser().getId() + ":" + item.getPublicId()));
        if (!currentToken.equals(request.resetToken())) throw staleReset();
        int ended = 0;
        LocalDateTime resetAt = utcNow();
        for (ExamAttempt attempt : current) {
            User student = lockedStudents.get(attempt.getUser().getId());
            if (attempt.getExamType() != ExamType.CLASS_TEST || !moduleId.equals(attempt.getAssessmentModuleId())
                    || attempt.getAdminResetAt() != null || student == null)
                throw staleReset();
            if (attempt.getStatus() == ExamAttemptStatus.IN_PROGRESS) ended++;
            // A reset of this exam must not clear a newer cooldown from another exam.
            boolean clearCooldown = Objects.equals(student.getClassTestBlockedUntil(), attempt.getFocusBlockedUntil());
            resetAttempt(attempt, student, administrator, moduleId, reason, resetAt, clearCooldown);
            attempts.save(attempt);
        }
        if (!candidates.isEmpty()) {
            // Existing published reviews otherwise prevent the newly unlocked attempts.
            // Exam availability itself is never changed by a reset.
            module.setExamReviewPublished(false); modules.save(module);
        }
        attempts.flush();
        return new ClassTestAdminDto.ResetAllResult(candidates.size(), ended, module.isExamOpen(), module.isExamReviewPublished());
    }

    private void resetAttempt(ExamAttempt attempt, User student, User administrator, Long moduleId,
                              String reason, LocalDateTime resetAt, boolean clearCooldown) {
        expire(attempt);
        attempt.setAdminResetAt(resetAt); attempt.setAdminResetByUserId(administrator.getId()); attempt.setAdminResetReason(reason);
        if (attempt.getStatus() == ExamAttemptStatus.IN_PROGRESS) finish(attempt, false);
        attempt.setArchivedAssessmentModuleId(moduleId); attempt.setAssessmentModuleId(null);
        if (clearCooldown) { student.setClassTestBlockedUntil(null); users.save(student); }
    }

    private static String resetToken(Long moduleId, List<ExamAttemptRepository.ResetCandidate> candidates) {
        return resetTokenValues(moduleId, candidates.stream().map(item -> item.getStudentId() + ":" + item.getPublicId()));
    }

    private static String resetTokenValues(Long moduleId, java.util.stream.Stream<String> values) {
        return QuestionImportService.digest("reset-all:" + moduleId + ":" + values.sorted().collect(Collectors.joining(",")));
    }

    private static void requireResetSnapshot(Long moduleId, List<ExamAttemptRepository.ResetCandidate> candidates, String token) {
        if (!resetToken(moduleId, candidates).equals(token)) throw staleReset();
    }

    private static ResponseStatusException staleReset() {
        return new ResponseStatusException(HttpStatus.CONFLICT,
                "Lista podejść zmieniła się. Odśwież ją i ponownie potwierdź reset wszystkich podejść.");
    }

    @Transactional(readOnly = true)
    public ClassTestAdminDto.ReviewSettings reviewSettings(Long moduleId, Authentication authentication) {
        requireAdmin(authentication);
        CourseModule module = modules.findById(moduleId).orElseThrow(() -> bad("Nie znaleziono sprawdzianu."));
        return reviewSettings(module);
    }

    @Transactional
    public ClassTestAdminDto.ReviewSettings publishReview(Long moduleId, ClassTestAdminDto.ReviewRequest request, Authentication authentication) {
        requireAdmin(authentication);
        CourseModule module = modules.findForExamUpdate(moduleId).orElseThrow(() -> bad("Nie znaleziono sprawdzianu."));
        if (!module.isSingleAttemptExam() || request == null) throw bad("Wybierz sprawdzian.");
        var current = reviewSettings(module);
        if (request.published() && current.activeAttempts() > 0) throw new ResponseStatusException(HttpStatus.CONFLICT,
                "Poczekaj na zakończenie wszystkich rozpoczętych podejść. Nie można ujawnić odpowiedzi podczas pisania.");
        module.setExamReviewPublished(request.published()); modules.save(module);
        return reviewSettings(module);
    }

    private ClassTestAdminDto.ReviewSettings reviewSettings(CourseModule module) {
        var pool = questions.findByModuleId(module.getId()).stream().filter(q -> !q.isRetired()).toList();
        return new ClassTestAdminDto.ReviewSettings(module.isExamReviewPublished(), module.isExamOpen(),
                attempts.countByAssessmentModuleIdAndStatus(module.getId(), ExamAttemptStatus.IN_PROGRESS), pool.size(), poolToken(pool));
    }

    @Transactional
    public ClassTestAdminDto.ClearResult clearPool(Long moduleId, ClassTestAdminDto.ClearRequest request, Authentication authentication) {
        requireAdmin(authentication);
        CourseModule module = modules.findForExamUpdate(moduleId).orElseThrow(() -> bad("Nie znaleziono sprawdzianu."));
        if (request == null || !"USUŃ".equals(request.confirmation()))
            throw bad("Potwierdź usunięcie puli, wpisując USUŃ.");
        if (module.isExamOpen() || attempts.countByAssessmentModuleIdAndStatus(moduleId, ExamAttemptStatus.IN_PROGRESS) > 0)
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Najpierw zamknij sprawdzian i poczekaj na zakończenie rozpoczętych podejść.");
        var pool = questions.findByModuleId(moduleId).stream().filter(q -> !q.isRetired()).toList();
        if (!poolToken(pool).equals(request.poolToken())) throw new ResponseStatusException(HttpStatus.CONFLICT,
                "Pula pytań zmieniła się. Odśwież podgląd przed usunięciem.");
        Set<Long> used = new HashSet<>(attemptItems.findUsedQuestionIdsByModuleId(moduleId));
        // Practice draws do not share the formal-test module lock. Retire the entire
        // practice pool so a concurrent draw can never lose the questions it selected.
        var archived = pool.stream().filter(q -> !module.isSingleAttemptExam() || used.contains(q.getId())).toList();
        var removed = pool.stream().filter(q -> module.isSingleAttemptExam() && !used.contains(q.getId())).toList();
        archived.forEach(q -> q.setRetired(true));
        questions.saveAll(archived); questions.deleteAll(removed); questions.flush();
        return new ClassTestAdminDto.ClearResult(pool.size(), removed.size(), archived.size());
    }

    private static String poolToken(List<Question> pool) {
        return QuestionImportService.digest(pool.stream().map(Question::getId).sorted().map(String::valueOf).collect(Collectors.joining(",")));
    }

    @Transactional
    public ExamReviewDto review(String publicId, Authentication authentication) {
        ExamAttempt attempt = owned(publicId, authentication, true);
        if (attempt.getExamType() != ExamType.CLASS_TEST) throw bad("Podgląd błędów dotyczy sprawdzianu.");
        expire(attempt);
        if (attempt.getStatus() == ExamAttemptStatus.IN_PROGRESS) return new ExamReviewDto(false, 0, attempt.getTotalQuestions(), 0, List.of());
        Long moduleId = attempt.getAssessmentModuleId() == null ? attempt.getArchivedAssessmentModuleId() : attempt.getAssessmentModuleId();
        boolean admin = access.isAdmin(access.currentUser(authentication));
        boolean released = moduleId != null && modules.findById(moduleId)
                .map(module -> module.isExamReviewPublished() && module.isExamOpen()).orElse(false);
        if (!admin && !released) return new ExamReviewDto(false, attempt.getCorrectAnswers(), attempt.getTotalQuestions(), 0, List.of());
        List<ExamReviewDto.Mistake> mistakes = attempt.getQuestions().stream()
                .filter(item -> !answerCorrect(item)).map(item -> {
                    var question = item.getQuestion();
                    String selected = question.getAnswers().stream().filter(a -> a.getId().equals(item.getSelectedAnswerId()))
                            .map(Answer::getContent).findFirst().orElse(null);
                    return new ExamReviewDto.Mistake(item.getPosition(), question.getContent(), selected,
                            question.getAnswers().stream().filter(Answer::isCorrect).map(Answer::getContent).toList(), item.getSelectedAnswerId() == null);
                }).toList();
        int unanswered = (int) attempt.getQuestions().stream().filter(item -> item.getSelectedAnswerId() == null).count();
        return new ExamReviewDto(true, attempt.getCorrectAnswers(), attempt.getTotalQuestions(), unanswered, mistakes);
    }

    private static boolean answerCorrect(ExamAttemptQuestion item) {
        return item.getQuestion().getAnswers().stream().anyMatch(a -> a.getId().equals(item.getSelectedAnswerId()) && a.isCorrect());
    }
    private static int recomputedCorrect(ExamAttempt attempt) { return (int) attempt.getQuestions().stream().filter(ClassTestService::answerCorrect).count(); }
    private static boolean scoreConsistent(ExamAttempt attempt) {
        int correct = recomputedCorrect(attempt);
        if (attempt.getTotalQuestions() <= 0 || attempt.getTotalQuestions() != attempt.getQuestions().size()) return false;
        double percentage = Math.round(correct * 1000.0 / attempt.getTotalQuestions()) / 10.0;
        return correct == attempt.getCorrectAnswers() && Math.abs(percentage - attempt.getPercentage()) < 0.001
                && attempt.getQuestions().stream().allMatch(item -> item.isAnsweredCorrectly() == answerCorrect(item)
                && item.getQuestion().getAnswers().stream().filter(Answer::isCorrect).count() == 1);
    }

    private User requireAdmin(Authentication authentication) {
        User user = access.currentUser(authentication);
        if (!access.isAdmin(user)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Reset jest dostępny tylko administratorowi.");
        return user;
    }

    @Transactional
    public void closeExpired(String publicId) {
        attempts.findForUpdate(publicId).filter(a -> a.getExamType() == ExamType.CLASS_TEST).ifPresent(this::expire);
    }

    private void expire(ExamAttempt attempt) {
        if (attempt.getStatus() == ExamAttemptStatus.IN_PROGRESS && !utcNow().isBefore(attempt.getExpiresAt())) finish(attempt, true);
    }

    private void finish(ExamAttempt attempt, boolean timedOut) {
        int correct = 0;
        for (ExamAttemptQuestion item : attempt.getQuestions()) {
            boolean accepted = item.getQuestion().getAnswers().stream()
                    .anyMatch(a -> a.getId().equals(item.getSelectedAnswerId()) && a.isCorrect());
            item.setAnsweredCorrectly(accepted);
            if (accepted) correct++;
        }
        attempt.setCorrectAnswers(correct);
        double percentage = correct * 100.0 / attempt.getTotalQuestions();
        attempt.setPercentage(Math.round(percentage * 10) / 10.0);
        attempt.setPassed(!attempt.isFocusTerminated() && attempt.getAdminResetAt() == null && percentage >= 50);
        attempt.setStatus(timedOut ? ExamAttemptStatus.EXPIRED : ExamAttemptStatus.SUBMITTED);
        attempt.setSubmittedAt(timedOut ? attempt.getExpiresAt() : utcNow());
        attempts.save(attempt);
    }

    private ExamAttempt owned(String publicId, Authentication authentication, boolean allowAdminRead) {
        User user = lockedUser(authentication);
        ExamAttempt attempt = attempts.findForUpdate(publicId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Nie znaleziono egzaminu"));
        if (!attempt.getUser().getId().equals(user.getId()) && !(allowAdminRead && access.isAdmin(user))) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Brak dostępu do egzaminu");
        if (attempt.getExamType() == ExamType.CLASS_TEST && !access.isAdmin(user)) {
            Long moduleId = attempt.getAssessmentModuleId() == null ? attempt.getArchivedAssessmentModuleId() : attempt.getAssessmentModuleId();
            if (moduleId == null || !modules.findById(moduleId)
                    .map(module -> module.isExamOpen() && module.getCourse().isPublished()).orElse(false)) throw closedTest();
        }
        return attempt;
    }

    private ExamAttemptDto dto(ExamAttempt attempt) {
        return dto(attempt, true);
    }

    private ExamAttemptDto dto(ExamAttempt attempt, boolean includeQuestions) {
        return dto(attempt, includeQuestions, true);
    }

    private ExamAttemptDto dto(ExamAttempt attempt, boolean includeQuestions, boolean includeSavedAnswers) {
        boolean open = attempt.getStatus() == ExamAttemptStatus.IN_PROGRESS;
        List<QuestionDto> items = open && includeQuestions ? attempt.getQuestions().stream().map(item -> {
            QuestionDto question = QuestionDto.from(item.getQuestion());
            List<Long> order = Arrays.stream(item.getAnswerOrder().split(",")).map(Long::valueOf).toList();
            return new QuestionDto(question.id(), question.content(), question.answers().stream()
                    .sorted(Comparator.comparingInt(a -> order.indexOf(a.id()))).toList());
        }).toList() : List.of();
        List<ExamAnswerRequest> saved = open && includeSavedAnswers ? attempt.getQuestions().stream().filter(q -> q.getSelectedAnswerId() != null)
                .map(q -> new ExamAnswerRequest(q.getQuestion().getId(), q.getSelectedAnswerId())).toList() : List.of();
        return new ExamAttemptDto(attempt.getPublicId(), attempt.getCourse().getId(), courseTitle(attempt.getCourse()),
                ExamType.CLASS_TEST, null, attempt.getStatus(), attempt.getDurationMinutes(), attempt.getTotalQuestions(),
                open ? 0 : attempt.getCorrectAnswers(), open ? 0 : attempt.getPercentage(), !open && attempt.isPassed(),
                attempt.getTabSwitchCount(), attempt.getStartedAt(), attempt.getExpiresAt(), attempt.getSubmittedAt(),
                items, saved, attempt.getAnswerRevision(), Instant.now(), attempt.getExpiresAt().toInstant(ZoneOffset.UTC),
                attempt.isFocusTerminated(), toInstant(attempt.getFocusBlockedUntil()), FOCUS_LIMIT, attempt.getAdminResetAt() != null);
    }
    private User lockedUser(Authentication authentication) {
        User user = access.currentUser(authentication);
        return users.findByIdForUpdate(user.getId()).orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
    }
    private static boolean blocked(User user) { return user.getClassTestBlockedUntil() != null && utcNow().isBefore(user.getClassTestBlockedUntil()); }
    private static Instant toInstant(LocalDateTime value) { return value == null ? null : value.toInstant(ZoneOffset.UTC); }
    private static LocalDateTime utcNow() { return LocalDateTime.now(ZoneOffset.UTC); }
    private static String courseTitle(Course course) { return course.getTitle() == null ? course.getName() : course.getTitle(); }
    private static ResponseStatusException bad(String message) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, message); }
    private static ResponseStatusException closedTest() { return new ResponseStatusException(HttpStatus.GONE,
            "Sprawdzian został zamknięty. Egzamin i wyniki są teraz ukryte. Zapisane odpowiedzi zachowano."); }
}
