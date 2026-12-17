package com.twojlogin.lms.controller;

import com.twojlogin.lms.dto.*;
import com.twojlogin.lms.entity.*;
import com.twojlogin.lms.repository.*;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Set;
import org.springframework.security.core.Authentication;
import com.twojlogin.lms.service.CourseAccessService;
@RestController
@RequestMapping("/api/submit")
public class SubmissionController {

    private final AnswerRepository answerRepository;
    private final SubmissionRepository submissionRepository;
    private final CourseAccessService accessService;

    public SubmissionController(AnswerRepository answerRepository,
                                SubmissionRepository submissionRepository,
                                CourseAccessService accessService) {
        this.answerRepository = answerRepository;
        this.submissionRepository = submissionRepository;
        this.accessService = accessService;
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Void> deleteSubmission(@PathVariable Long id) {
        submissionRepository.deleteById(id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/module/{moduleId}")
    @Transactional
    public SubmissionResultDto submit(@PathVariable Long moduleId,
                             @RequestBody SubmitRequest request,
                             Authentication authentication) {

        CourseModule module = accessService.requireModuleAccess(moduleId, authentication);
        // Never allow this repeatable training endpoint to act as an exam answer-key oracle.
        if (module.isSingleAttemptExam()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Uruchom sprawdzian z listy egzaminów.");
        }
        if (request == null || request.answers == null || request.answers.isEmpty()
                || request.answers.size() > 1000 || request.tabSwitchCount < 0) {
            throw invalidAnswers();
        }

        int total = request.answers.size();
        int correct = 0;
        Set<Long> seen = new HashSet<>();

        for (SubmitAnswer a : request.answers) {
            if (a == null || a.questionId == null || a.answerId == null || !seen.add(a.questionId)) {
                throw invalidAnswers();
            }
            Answer answer = answerRepository.findById(a.answerId)
                    .orElseThrow(SubmissionController::invalidAnswers);

            Question question = answer.getQuestion();
            if (question == null || !a.questionId.equals(question.getId())
                    || question.isExamOnly() || question.isRetired() || question.getModule() == null
                    || !moduleId.equals(question.getModule().getId()) || question.getModule().isSingleAttemptExam()) {
                throw invalidAnswers();
            }

            if (answer.isCorrect()) {
                correct++;
            }
        }

        double percentage = (double) correct / total * 100;

        int maxSwitch = 2;
        boolean disqualified = request.tabSwitchCount > maxSwitch;

        if (disqualified) {
            percentage = 0;
        }


        User user = accessService.currentUser(authentication);

        Submission submission = new Submission();
        submission.setCorrectAnswers(correct);
        submission.setTotalQuestions(total);
        submission.setPercentage(percentage);
        submission.setSubmittedAt(LocalDateTime.now());

        submission.setTabSwitchCount(request.tabSwitchCount);
        submission.setDisqualified(disqualified);

        submission.setUser(user);
        submission.setModule(module);

        return SubmissionResultDto.from(submissionRepository.save(submission));
    }

    private static ResponseStatusException invalidAnswers() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, "Nieprawidłowe odpowiedzi quizu.");
    }
}
