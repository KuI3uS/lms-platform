package com.twojlogin.lms.controller;

import com.twojlogin.lms.dto.ExamAttemptDto;
import com.twojlogin.lms.dto.ExamStartRequest;
import com.twojlogin.lms.dto.ExamSubmitRequest;
import com.twojlogin.lms.dto.ExamSaveRequest;
import com.twojlogin.lms.dto.ClassTestSummaryDto;
import com.twojlogin.lms.service.ClassTestService;
import com.twojlogin.lms.service.ExamService;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/exams")
public class ExamController {

    @ModelAttribute
    public void preventResultCaching(jakarta.servlet.http.HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
    }

    private final ExamService examService;
    private final ClassTestService classTests;

    public ExamController(ExamService examService, ClassTestService classTests) {
        this.examService = examService;
        this.classTests = classTests;
    }

    @GetMapping("/courses")
    public List<com.twojlogin.lms.dto.ExamCourseDto> courses(Authentication authentication,
            @RequestParam(defaultValue = "pl") String lang) {
        return examService.availableCourses(authentication, lang);
    }

    @GetMapping("/courses/{courseId}/language-path")
    public com.twojlogin.lms.dto.LanguagePathDto languagePath(@PathVariable Long courseId,
            Authentication authentication) {
        return examService.examLanguagePath(courseId, authentication);
    }

    @GetMapping("/class-tests")
    public List<ClassTestSummaryDto> classTests(Authentication authentication, @RequestParam(defaultValue = "pl") String lang) {
        return classTests.available(authentication, lang);
    }

    @PostMapping("/class-tests/{moduleId}/start")
    public ExamAttemptDto startClassTest(@PathVariable Long moduleId, Authentication authentication) {
        return classTests.start(moduleId, authentication);
    }

    @PutMapping("/{publicId}/answers")
    public ExamAttemptDto saveAnswers(@PathVariable String publicId, @RequestBody ExamSaveRequest request, Authentication authentication) {
        return classTests.saveAnswers(publicId, request, authentication);
    }

    @PostMapping("/{publicId}/focus-events")
    public ExamAttemptDto focusEvent(@PathVariable String publicId,
            @RequestBody com.twojlogin.lms.dto.ExamFocusRequest request, Authentication authentication) {
        return classTests.focusEvent(publicId, request, authentication);
    }

    @GetMapping("/{publicId}/focus-events")
    public ExamAttemptDto focusStatus(@PathVariable String publicId, Authentication authentication) {
        return classTests.focusStatus(publicId, authentication);
    }

    @PostMapping("/start")
    @ResponseStatus(HttpStatus.CREATED)
    public ExamAttemptDto start(
            @RequestBody ExamStartRequest request,
            Authentication authentication
    ) {
        return examService.start(request, authentication);
    }

    @GetMapping("/{publicId}")
    public ExamAttemptDto get(
            @PathVariable String publicId,
            Authentication authentication
    ) {
        return classTests.getIfClassTest(publicId, authentication).orElseGet(() -> examService.get(publicId, authentication));
    }

    @GetMapping("/{publicId}/review")
    public com.twojlogin.lms.dto.ExamReviewDto review(@PathVariable String publicId, Authentication authentication) {
        return classTests.review(publicId, authentication);
    }

    @PostMapping("/{publicId}/submit")
    public ExamAttemptDto submit(
            @PathVariable String publicId,
            @RequestBody ExamSubmitRequest request,
            Authentication authentication
    ) {
        return classTests.submitIfClassTest(publicId, request, authentication).orElseGet(() -> examService.submit(publicId, request, authentication));
    }

    @GetMapping("/history/my")
    public List<ExamAttemptDto> history(Authentication authentication) {
        return examService.history(authentication);
    }
}
