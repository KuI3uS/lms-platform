package com.twojlogin.lms.service;

import com.twojlogin.lms.dto.QuestionImportDto.*;
import com.twojlogin.lms.entity.*;
import com.twojlogin.lms.repository.*;
import com.twojlogin.lms.util.QuestionTextParser;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class QuestionImportService {
    private final CourseModuleRepository modules;
    private final QuestionRepository questions;
    public QuestionImportService(CourseModuleRepository modules, QuestionRepository questions) {
        this.modules = modules;
        this.questions = questions;
    }

    @Transactional(readOnly = true)
    public Settings settings(Long moduleId) {
        CourseModule module = modules.findById(moduleId).orElseThrow(() -> bad("Nie znaleziono modułu."));
        return settings(module, questions.countByModuleIdAndExamOnlyTrueAndRetiredFalse(moduleId));
    }

    private Settings settings(CourseModule module, int size) {
        Course course = module.getCourse();
        return new Settings(module.isSingleAttemptExam(), module.isExamOpen(), module.getExamQuestionCount(),
                module.getExamDurationMinutes(), size, course.isPublished(), course.getContentLanguage(),
                course.getBillingMode() != CourseBillingMode.FREE,
                "LANGUAGE".equals(course.getCategory()) ? module.getCefrLevel() : null, module.isExamReviewPublished());
    }

    @Transactional
    public Settings updateSettings(Long moduleId, UpdateSettings request) {
        // Use the same lock as start(): each new attempt snapshots one complete pair of settings.
        CourseModule module = modules.findForExamUpdate(moduleId).orElseThrow(() -> bad("Nie znaleziono modułu."));
        if (!module.isSingleAttemptExam()) throw bad("Najpierw zaimportuj prywatną pulę sprawdzianu.");
        if (request == null || request.questionCount() == null || request.durationMinutes() == null)
            throw bad("Podaj liczbę pytań i czas sprawdzianu.");
        var errors = settingsErrors(request.questionCount(), request.durationMinutes());
        if (!errors.isEmpty()) throw bad(errors.get(0));
        int size = questions.countByModuleIdAndExamOnlyTrueAndRetiredFalse(moduleId);
        if (request.questionCount() > size) throw bad("Pula sprawdzianu ma za mało pytań.");
        module.setExamQuestionCount(request.questionCount());
        module.setExamDurationMinutes(request.durationMinutes());
        modules.save(module);
        return settings(module, size);
    }

    @Transactional
    public Settings availability(Long moduleId, Availability request) {
        CourseModule module = modules.findForExamUpdate(moduleId).orElseThrow(() -> bad("Nie znaleziono modułu."));
        if (request == null || !module.isSingleAttemptExam()) throw bad("Najpierw zaimportuj prywatną pulę sprawdzianu.");
        int size = questions.countByModuleIdAndExamOnlyTrueAndRetiredFalse(moduleId);
        if (request.open() && !module.getCourse().isPublished())
            throw bad("Kurs jest szkicem. Opublikuj kurs przed udostępnieniem sprawdzianu.");
        if (request.open() && size < module.getExamQuestionCount()) throw bad("Pula sprawdzianu ma za mało pytań.");
        module.setExamOpen(request.open());
        // Reopening never keeps the key visible for the next group. Previously read answers cannot be "unseen".
        if (request.open()) module.setExamReviewPublished(false);
        modules.save(module);
        return settings(module, size);
    }

    @Transactional(readOnly = true)
    public Preview preview(Long moduleId, Request request) {
        CourseModule module = modules.findById(moduleId).orElseThrow(() -> bad("Nie znaleziono modułu."));
        return preview(module, request, questions.findByModuleId(moduleId).stream().filter(q -> !q.isRetired()).toList());
    }

    @Transactional
    public Result save(Long moduleId, Request request) {
        CourseModule module = modules.findForExamUpdate(moduleId).orElseThrow(() -> bad("Nie znaleziono modułu."));
        List<Question> existing = questions.findByModuleId(moduleId).stream().filter(q -> !q.isRetired()).toList();
        Preview checked = preview(module, request, existing);
        if (!checked.errors().isEmpty()) throw bad(String.join(" ", checked.errors().subList(0, Math.min(5, checked.errors().size()))));
        if (request.previewToken() == null || !request.previewToken().equals(checked.previewToken()))
            throw bad("Najpierw sprawdź podgląd aktualnego pliku i wybranego modułu.");
        Set<String> fingerprints = existing.stream().map(QuestionImportService::fingerprint).collect(Collectors.toSet());
        List<Question> added = new ArrayList<>();
        boolean formal = Boolean.TRUE.equals(request.classroomExam()) || module.isSingleAttemptExam();
        for (Item item : checked.questions()) {
            if (!fingerprints.add(fingerprint(item))) continue;
            Question question = new Question();
            question.setModule(module);
            question.setContent(item.content());
            question.setSubject(item.subject());
            question.setExamOnly(formal);
            question.setAnswers(item.answers().stream().map(option -> {
                Answer answer = new Answer();
                answer.setQuestion(question);
                answer.setContent(option.content());
                answer.setCorrect(option.correct());
                return answer;
            }).toList());
            added.add(question);
        }
        questions.saveAll(added);
        if (Boolean.TRUE.equals(request.classroomExam()) && !module.isSingleAttemptExam()) {
            module.setSingleAttemptExam(true);
            module.setExamQuestionCount(questionCount(request));
            module.setExamDurationMinutes(duration(request));
            modules.save(module);
        }
        questions.flush();
        return new Result(added.size(), checked.total() - added.size(), formal ? moduleId : null);
    }

    private Preview preview(CourseModule module, Request request, List<Question> existing) {
        if (request == null) throw bad("Wczytaj plik TXT z pytaniami.");
        var parsed = QuestionTextParser.parse(request.text());
        List<String> errors = new ArrayList<>(parsed.errors());
        if (Boolean.TRUE.equals(request.classroomExam())) {
            if (!module.isSingleAttemptExam()) errors.addAll(settingsErrors(questionCount(request), duration(request)));
            if (existing.stream().anyMatch(question -> !question.isExamOnly()))
                errors.add("Ten moduł zawiera pytania treningowe. Dla sprawdzianu wybierz osobny, pusty moduł, aby nie udostępnić jego puli w treningu.");
        }
        Set<String> known = existing.stream().map(QuestionImportService::fingerprint).collect(Collectors.toSet());
        Map<String, String> stems = new HashMap<>();
        existing.forEach(question -> stems.put(QuestionTextParser.normalized(question.getContent()), fingerprint(question)));
        int duplicates = 0;
        for (Item item : parsed.questions()) {
            String fingerprint = fingerprint(item);
            if (known.contains(fingerprint)) duplicates++;
            String old = stems.get(QuestionTextParser.normalized(item.content()));
            if (old != null && !old.equals(fingerprint)) errors.add("Pytanie " + item.number() + ": w module istnieje ta sama treść z innymi odpowiedziami lub działem. Import nie nadpisuje istniejących pytań.");
        }
        Map<String, Long> subjects = parsed.questions().stream().collect(Collectors.groupingBy(Item::subject, LinkedHashMap::new, Collectors.counting()));
        String token = digest(module.getId() + "\n" + Boolean.TRUE.equals(request.classroomExam()) + "\n" + questionCount(request) + "\n" + duration(request) + "\n" + request.text());
        Course course = module.getCourse();
        return new Preview(module.getId(), module.getName(), course.getTitle() == null ? course.getName() : course.getTitle(),
                parsed.questions().size(), parsed.questions().size() - duplicates, duplicates,
                parsed.questions(), List.copyOf(errors), subjects, token);
    }

    private static List<String> settingsErrors(int count, int minutes) {
        List<String> errors = new ArrayList<>();
        if (count < 1 || count > 200) errors.add("Sprawdzian może zawierać od 1 do 200 pytań.");
        if (minutes < 5 || minutes > 180) errors.add("Czas sprawdzianu musi wynosić od 5 do 180 minut.");
        return errors;
    }
    private static int questionCount(Request request) { return request.questionCount() == null ? 50 : request.questionCount(); }
    private static int duration(Request request) { return request.durationMinutes() == null ? 30 : request.durationMinutes(); }
    private static String fingerprint(Item item) {
        return fingerprint(item.content(), item.subject(), item.answers());
    }
    private static String fingerprint(Question question) {
        return fingerprint(question.getContent(), question.getSubject() == null ? "Ogólne" : question.getSubject(),
                question.getAnswers().stream().map(answer -> new Option(answer.getContent(), answer.isCorrect())).toList());
    }
    private static String fingerprint(String content, String subject, List<Option> answers) {
        String options = answers.stream().map(option -> QuestionTextParser.normalized(option.content()) + "\u001f" + option.correct()).sorted().collect(Collectors.joining("\u001e"));
        return digest(QuestionTextParser.normalized(content) + "\u001d" + subject + "\u001d" + options);
    }
    public static String digest(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch (java.security.NoSuchAlgorithmException error) { throw new IllegalStateException(error); }
    }
    private static ResponseStatusException bad(String message) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, message); }
}
