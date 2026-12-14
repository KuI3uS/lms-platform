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
    private final SecureRandom random = new SecureRandom();
    public ClassTestService(CourseModuleRepository modules, QuestionRepository questions,
                            ExamAttemptRepository attempts, CourseAccessService access, UserRepository users) {
        this.modules = modules; this.questions = questions; this.attempts = attempts; this.access = access;
        this.users = users;
    }

    @Transactional(readOnly = true)
    public List<ClassTestSummaryDto> available(Authentication authentication, String language) {
        User user = access.currentUser(authentication);
        String lang = CourseContentLanguage.requireSupported(language);
        boolean blocked = blocked(user);
        return modules.findClassTestModules().stream()
                .filter(module -> lang.equals(module.getCourse().getContentLanguage()))
                .filter(module -> access.isAdmin(user) || module.getCourse().isPublished())
                .filter(module -> access.hasAccess(user, module.getCourse()) && access.hasLevelAccess(user, module))
                .map(module -> {
                    var attempt = attempts.findByUserIdAndAssessmentModuleId(user.getId(), module.getId());
                    // Closing hides the card even when the student has an earlier attempt.
                    // Existing attempts remain readable by their owner and in score history.
                    if (!module.isExamOpen() && !access.isAdmin(user)) return null;
                    String status = attempt.map(a -> a.getStatus().name()).orElse(module.isExamOpen() ? "READY" : "NOT_OPEN");
                    boolean retry = attempt.map(ExamAttempt::isFocusTerminated).orElse(false);
                    if ((attempt.isEmpty() || retry) && blocked) status = "COOLDOWN";
                    else if (retry && module.isExamOpen()) status = "RETRY_AVAILABLE";
                    return new ClassTestSummaryDto(module.getId(), module.getCourse().getId(), module.getName(),
                            courseTitle(module.getCourse()), lang, module.getExamQuestionCount(), module.getExamDurationMinutes(),
                            attempt.map(ExamAttempt::getPublicId).orElse(null),
                            status, toInstant(user.getClassTestBlockedUntil()), Instant.now());
                }).filter(Objects::nonNull).toList();
    }

    @Transactional
    public ExamAttemptDto start(Long moduleId, Authentication authentication) {
        User user = lockedUser(authentication);
        // Serialises simultaneous starts/imports; a DB unique key is a second safeguard.
        CourseModule module = modules.findForExamUpdate(moduleId).orElseThrow(() -> bad("Nie znaleziono sprawdzianu."));
        access.requireModuleAccess(moduleId, authentication);
        if (!module.isSingleAttemptExam()) throw bad("Ten moduł nie jest sprawdzianem.");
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
        if (!module.isExamOpen() && !access.isAdmin(user)) throw new ResponseStatusException(HttpStatus.LOCKED, "Sprawdzian nie został jeszcze udostępniony przez administratora.");
        for (ExamAttempt other : attempts.findByUserIdAndExamTypeAndStatus(user.getId(), ExamType.CLASS_TEST, ExamAttemptStatus.IN_PROGRESS)) {
            expire(other);
            if (other.getStatus() == ExamAttemptStatus.IN_PROGRESS) throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Najpierw zakończ trwający sprawdzian. Nie można rozpoczynać kilku sprawdzianów jednocześnie.");
        }
        List<Question> pool = questions.findByModuleId(moduleId).stream().filter(Question::isExamOnly).toList();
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
        List<Question> selected = new ArrayList<>();
        int index = 0;
        for (var entry : subjects.entrySet()) {
            int quota = count / subjects.size() + (index++ < count % subjects.size() ? 1 : 0);
            if (entry.getValue().size() < quota) throw bad("Dział „" + entry.getKey() + "” ma za mało pytań do równego losowania.");
            Collections.shuffle(entry.getValue(), random);
            selected.addAll(entry.getValue().subList(0, quota));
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
        ExamAttempt attempt = owned(publicId, authentication, false);
        if (attempt.getExamType() != ExamType.CLASS_TEST) throw bad("Ostrzeżenia dotyczą wyłącznie sprawdzianów.");
        expire(attempt);
        return dto(attempt, false);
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
        attempt.setPassed(!attempt.isFocusTerminated() && percentage >= 50);
        attempt.setStatus(timedOut ? ExamAttemptStatus.EXPIRED : ExamAttemptStatus.SUBMITTED);
        attempt.setSubmittedAt(timedOut ? attempt.getExpiresAt() : utcNow());
        attempts.save(attempt);
    }

    private ExamAttempt owned(String publicId, Authentication authentication, boolean allowAdminRead) {
        User user = lockedUser(authentication);
        ExamAttempt attempt = attempts.findForUpdate(publicId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Nie znaleziono egzaminu"));
        if (!attempt.getUser().getId().equals(user.getId()) && !(allowAdminRead && access.isAdmin(user))) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Brak dostępu do egzaminu");
        return attempt;
    }

    private ExamAttemptDto dto(ExamAttempt attempt) {
        return dto(attempt, true);
    }

    private ExamAttemptDto dto(ExamAttempt attempt, boolean includeQuestions) {
        boolean open = attempt.getStatus() == ExamAttemptStatus.IN_PROGRESS;
        List<QuestionDto> items = open && includeQuestions ? attempt.getQuestions().stream().map(item -> {
            QuestionDto question = QuestionDto.from(item.getQuestion());
            List<Long> order = Arrays.stream(item.getAnswerOrder().split(",")).map(Long::valueOf).toList();
            return new QuestionDto(question.id(), question.content(), question.answers().stream()
                    .sorted(Comparator.comparingInt(a -> order.indexOf(a.id()))).toList());
        }).toList() : List.of();
        List<ExamAnswerRequest> saved = open ? attempt.getQuestions().stream().filter(q -> q.getSelectedAnswerId() != null)
                .map(q -> new ExamAnswerRequest(q.getQuestion().getId(), q.getSelectedAnswerId())).toList() : List.of();
        return new ExamAttemptDto(attempt.getPublicId(), attempt.getCourse().getId(), courseTitle(attempt.getCourse()),
                ExamType.CLASS_TEST, null, attempt.getStatus(), attempt.getDurationMinutes(), attempt.getTotalQuestions(),
                open ? 0 : attempt.getCorrectAnswers(), open ? 0 : attempt.getPercentage(), !open && attempt.isPassed(),
                attempt.getTabSwitchCount(), attempt.getStartedAt(), attempt.getExpiresAt(), attempt.getSubmittedAt(),
                items, saved, attempt.getAnswerRevision(), Instant.now(), attempt.getExpiresAt().toInstant(ZoneOffset.UTC),
                attempt.isFocusTerminated(), toInstant(attempt.getFocusBlockedUntil()), FOCUS_LIMIT);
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
}
