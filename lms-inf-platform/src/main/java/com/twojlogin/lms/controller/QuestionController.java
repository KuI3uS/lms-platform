package com.twojlogin.lms.controller;

import com.twojlogin.lms.dto.CreateQuestionRequest;
import com.twojlogin.lms.dto.QuestionDto;
import com.twojlogin.lms.entity.Answer;
import com.twojlogin.lms.entity.CourseModule;
import com.twojlogin.lms.entity.Question;
import com.twojlogin.lms.repository.CourseModuleRepository;
import com.twojlogin.lms.repository.QuestionRepository;
import com.twojlogin.lms.repository.ExamAttemptQuestionRepository;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import org.springframework.security.core.Authentication;
import com.twojlogin.lms.service.CourseAccessService;

@RestController
@RequestMapping("/api/questions")
public class QuestionController {

    private final QuestionRepository questionRepository;
    private final CourseModuleRepository moduleRepository;
    private final CourseAccessService accessService;
    private final ExamAttemptQuestionRepository attemptQuestions;

    public QuestionController(QuestionRepository questionRepository,
                              CourseModuleRepository moduleRepository,
                              CourseAccessService accessService, ExamAttemptQuestionRepository attemptQuestions) {
        this.questionRepository = questionRepository;
        this.moduleRepository = moduleRepository;
        this.accessService = accessService;
        this.attemptQuestions = attemptQuestions;
    }

    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping("/module/{moduleId}")
    public QuestionDto create(@PathVariable Long moduleId,
                           @RequestBody CreateQuestionRequest request) {

        CourseModule module = moduleRepository.findById(moduleId)
                .orElseThrow(() -> new RuntimeException("Module not found"));
        if (module.isSingleAttemptExam()) throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.CONFLICT, "Do puli sprawdzianu dodawaj pytania przez import TXT.");

        Question question = new Question();
        question.setContent(request.content);
        question.setModule(module);

        List<Answer> answers = request.answers.stream().map(a -> {
            Answer answer = new Answer();
            answer.setContent(a.content);
            answer.setCorrect(a.correct);
            answer.setQuestion(question);
            return answer;
        }).toList();

        question.setAnswers(answers);

        return QuestionDto.from(questionRepository.save(question));
    }

    @GetMapping("/module/{moduleId}")
    public List<QuestionDto> getByModule(
            @PathVariable Long moduleId,
            Authentication authentication
    ) {
        CourseModule module = accessService.requireModuleAccess(moduleId, authentication);
        boolean admin = accessService.isAdmin(accessService.currentUser(authentication));
        if (module.isSingleAttemptExam() && !admin) return List.of();
        return questionRepository.findByModuleId(moduleId).stream()
                .filter(question -> !question.isRetired())
                .filter(question -> admin || !question.isExamOnly())
                .map(QuestionDto::from)
                .toList();
    }
    @PreAuthorize("hasRole('ADMIN')")
    @DeleteMapping("/{id}")
    @org.springframework.transaction.annotation.Transactional
    public void delete(@PathVariable Long id) {
        Question question = questionRepository.findById(id).orElseThrow(() -> new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.NOT_FOUND, "Nie znaleziono pytania."));
        CourseModule module = moduleRepository.findForExamUpdate(question.getModule().getId()).orElseThrow();
        if (module.isSingleAttemptExam() && module.isExamOpen()) throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.CONFLICT, "Najpierw zamknij sprawdzian. Potem możesz usunąć pytanie z puli bez zmiany zapisanych wyników.");
        if (question.isRetired()) return;
        // Practice attempts do not lock a module when drawing. Retiring their questions
        // also protects an attempt being created concurrently from losing its reference.
        if (!module.isSingleAttemptExam() || attemptQuestions.existsByQuestionId(id)) {
            question.setRetired(true);
            questionRepository.save(question);
        } else questionRepository.delete(question);
    }
}
