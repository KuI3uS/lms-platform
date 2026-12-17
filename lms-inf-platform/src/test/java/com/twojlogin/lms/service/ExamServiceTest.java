package com.twojlogin.lms.service;

import com.twojlogin.lms.dto.ExamAttemptDto;
import com.twojlogin.lms.dto.ExamStartRequest;
import com.twojlogin.lms.entity.*;
import com.twojlogin.lms.repository.ExamAttemptRepository;
import com.twojlogin.lms.repository.QuestionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.Authentication;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ExamServiceTest {

    private ExamAttemptRepository attemptRepository;
    private QuestionRepository questionRepository;
    private CourseAccessService accessService;
    private LanguageProgressService languageProgressService;
    private ExamService service;
    private Authentication authentication;
    private User user;
    private Course course;
    private com.twojlogin.lms.repository.CourseRepository courseRepository;

    @BeforeEach
    void setUp() {
        attemptRepository = mock(ExamAttemptRepository.class);
        questionRepository = mock(QuestionRepository.class);
        accessService = mock(CourseAccessService.class);
        languageProgressService = mock(LanguageProgressService.class);
        authentication = mock(Authentication.class);
        courseRepository = mock(com.twojlogin.lms.repository.CourseRepository.class);
        service = new ExamService(
                attemptRepository,
                questionRepository,
                accessService,
                mock(NotificationService.class),
                mock(AchievementService.class),
                languageProgressService,
                mock(CertificateService.class),
                courseRepository
        );

        user = new User();
        user.setId(5L);
        user.setRole(Role.STUDENT);

        course = new Course();
        course.setId(9L);
        course.setName("INF.03");
        course.setPublished(true);

        when(accessService.currentUser(authentication)).thenReturn(user);
        when(accessService.requireExamCourseAccess(course.getId(), authentication)).thenReturn(course);
        when(attemptRepository.save(any(ExamAttempt.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void examCatalogIncludesPaidCoursesButNotOtherLanguagesOrPrivateOnlyPools() {
        course.setPrice(java.math.BigDecimal.TEN);
        Course otherLanguage = new Course(); otherLanguage.setId(10L); otherLanguage.setContentLanguage("en");
        Course privateOnly = new Course(); privateOnly.setId(11L);
        when(courseRepository.findByPublishedTrueOrderByIdAsc()).thenReturn(List.of(course, otherLanguage, privateOnly));
        when(questionRepository.findPracticeCourseIds()).thenReturn(List.of(9L, 10L));
        assertEquals(List.of(9L), service.availableCourses(authentication, "pl").stream().map(q -> q.id()).toList());
        assertEquals(List.of(10L), service.availableCourses(authentication, "en").stream().map(q -> q.id()).toList());
        org.mockito.Mockito.verify(accessService, org.mockito.Mockito.never()).hasAccess(any(), any());
    }

    @Test
    void publishedPaidPracticeExamUsesExamAccessNotLessonAccess() {
        course.setPrice(java.math.BigDecimal.TEN);
        when(questionRepository.findByModuleCourseId(course.getId())).thenReturn(List.of(question(1L, "Trening")));
        assertEquals(1, service.start(new ExamStartRequest(course.getId(), 1, 30), authentication).totalQuestions());
        org.mockito.Mockito.verify(accessService).requireExamCourseAccess(course.getId(), authentication);
        org.mockito.Mockito.verify(accessService, org.mockito.Mockito.never()).requireCourseAccess(any(), any());
    }

    @Test
    void historyUsesServerSideVisibilityFilterForStudentsAndPreservesAdminAccess() {
        when(attemptRepository.findVisibleHistory(user.getId(), false)).thenReturn(List.of());
        assertEquals(List.of(), service.history(authentication));
        org.mockito.Mockito.verify(attemptRepository).findVisibleHistory(user.getId(), false);
        when(accessService.isAdmin(user)).thenReturn(true);
        when(attemptRepository.findVisibleHistory(user.getId(), true)).thenReturn(List.of());
        assertEquals(List.of(), service.history(authentication));
        org.mockito.Mockito.verify(attemptRepository).findVisibleHistory(user.getId(), true);
    }

    @Test
    void placementExamUsesOnlyQuestionsFromRequestedCefrLevel() {
        course.setCategory("LANGUAGE");
        course.setCefrLevel("A1");
        course.setCefrEndLevel("C2");
        List<Question> b1Questions = java.util.stream.LongStream.rangeClosed(1, 10)
                .mapToObj(id -> question(id, "B1 pytanie " + id))
                .toList();

        when(languageProgressService.isLanguageCourse(course)).thenReturn(true);
        when(languageProgressService.startLevel(course)).thenReturn("A1");
        when(languageProgressService.endLevel(course)).thenReturn("C2");
        when(languageProgressService.unlockedLevel(user, course)).thenReturn("A1");
        when(languageProgressService.questionsForLevel(course, "B1")).thenReturn(b1Questions);

        ExamAttemptDto attempt = service.start(
                new ExamStartRequest(course.getId(), 20, 40, ExamType.PLACEMENT, "B1"),
                authentication
        );

        assertEquals(ExamType.PLACEMENT, attempt.examType());
        assertEquals("B1", attempt.cefrLevel());
        assertEquals(10, attempt.totalQuestions());
    }

    @Test
    void startsTimedExamAndCapsQuestionCountToAvailablePool() {
        Question first = question(1L, "Pytanie 1");
        Question second = question(2L, "Pytanie 2");
        when(questionRepository.findByModuleCourseId(course.getId()))
                .thenReturn(List.of(first, second));

        ExamAttemptDto attempt = service.start(
                new ExamStartRequest(course.getId(), 20, 40),
                authentication
        );

        assertEquals(2, attempt.totalQuestions());
        assertEquals(2, attempt.questions().size());
        assertEquals(40, attempt.durationMinutes());
        assertEquals(ExamAttemptStatus.IN_PROGRESS, attempt.status());
        assertFalse(attempt.expiresAt().isBefore(attempt.startedAt()));
    }

    private Question question(Long id, String content) {
        Question question = new Question();
        question.setId(id);
        question.setContent(content);
        CourseModule module = new CourseModule(); module.setCourse(course); question.setModule(module);

        Answer answer = new Answer();
        answer.setContent("Odpowiedź");
        answer.setQuestion(question);
        question.setAnswers(List.of(answer));
        return question;
    }

    @Test
    void privateClassTestQuestionsCannotBeDrawnInUnlimitedPracticeMode() {
        Question secret = question(1L, "Tylko sprawdzian"); secret.setExamOnly(true);
        when(questionRepository.findByModuleCourseId(course.getId())).thenReturn(List.of(secret));
        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> service.start(new ExamStartRequest(course.getId(), 20, 40), authentication));
    }

    @Test void formalModuleQuestionsStayPrivateEvenIfExamOnlyFlagWasIncorrectlyUnset() {
        Question secret = question(1L, "Sprawdzian"); secret.getModule().setSingleAttemptExam(true);
        when(questionRepository.findByModuleCourseId(course.getId())).thenReturn(List.of(secret));
        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> service.start(new ExamStartRequest(course.getId(), 20, 40), authentication));
    }
}
