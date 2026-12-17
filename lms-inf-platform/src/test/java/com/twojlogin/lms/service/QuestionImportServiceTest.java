package com.twojlogin.lms.service;

import com.twojlogin.lms.dto.QuestionImportDto.*;
import com.twojlogin.lms.entity.*;
import com.twojlogin.lms.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.any;

class QuestionImportServiceTest {
    CourseModuleRepository modules = mock(CourseModuleRepository.class);
    QuestionRepository questions = mock(QuestionRepository.class);
    QuestionImportService service = new QuestionImportService(modules, questions);
    CourseModule module;
    List<Question> saved;
    String source = "DZIAŁ: Sieci\nPYTANIE 1\nCo robi DNS?\nA. Rozwiązuje nazwy\nB. Drukuje\nC. Formatuje\nD. Edytuje\nPOPRAWNA: A\n";
    @BeforeEach void setup() {
        Course course = new Course(); course.setName("Sprawdzian");
        module = new CourseModule(); module.setId(7L); module.setName("Pula"); module.setCourse(course);
        when(modules.findById(7L)).thenReturn(Optional.of(module));
        when(modules.findForExamUpdate(7L)).thenReturn(Optional.of(module));
        when(questions.findByModuleId(7L)).thenReturn(List.of());
        when(questions.saveAll(any())).thenAnswer(invocation -> { saved = invocation.getArgument(0); return saved; });
    }
    Request request(String token) { return new Request(source, true, 1, 30, token); }
    @Test void settingsRejectMissingInvalidOrUnavailableValuesWithoutWriting() {
        when(questions.countByModuleIdAndExamOnlyTrueAndRetiredFalse(7L)).thenReturn(150);
        assertThrows(ResponseStatusException.class, () -> service.updateSettings(7L, new UpdateSettings(25, 30)));
        module.setSingleAttemptExam(true);
        assertThrows(ResponseStatusException.class, () -> service.updateSettings(7L, null));
        for (var update : List.of(new UpdateSettings(null, 30), new UpdateSettings(45, null),
                new UpdateSettings(0, 40), new UpdateSettings(151, 40),
                new UpdateSettings(30, 4), new UpdateSettings(30, 181))) {
            assertThrows(ResponseStatusException.class, () -> service.updateSettings(7L, update));
        }
        when(questions.countByModuleIdAndExamOnlyTrueAndRetiredFalse(7L)).thenReturn(400);
        assertThrows(ResponseStatusException.class, () -> service.updateSettings(7L, new UpdateSettings(201, 60)));
        assertEquals(50, module.getExamQuestionCount());
        assertEquals(30, module.getExamDurationMinutes());
        verify(modules, never()).save(any());
    }

    @Test void changingSettingsWhileClosedKeepsReviewAndSurvivesAdditionalImport() {
        module.setSingleAttemptExam(true);
        module.setExamReviewPublished(true);
        when(questions.countByModuleIdAndExamOnlyTrueAndRetiredFalse(7L)).thenReturn(300);
        var settings = service.updateSettings(7L, new UpdateSettings(200, 180));
        assertFalse(settings.open());
        assertTrue(settings.reviewPublished());
        assertEquals(300, settings.poolSize());
        var preview = service.preview(7L, request(null));
        service.save(7L, request(preview.previewToken()));
        assertEquals(200, service.settings(7L).questionCount());
        assertEquals(180, service.settings(7L).durationMinutes());
    }
    @Test void draftCannotReportSuccessfulSharingAndMayAlwaysBeClosed() {
        module.setSingleAttemptExam(true);
        when(questions.countByModuleIdAndExamOnlyTrueAndRetiredFalse(7L)).thenReturn(200);
        assertFalse(service.settings(7L).coursePublished());
        assertThrows(ResponseStatusException.class, () -> service.availability(7L, new Availability(true)));
        assertFalse(module.isExamOpen());
        module.setExamOpen(true);
        assertFalse(service.availability(7L, new Availability(false)).open());
        module.getCourse().setPublished(true);
        module.getCourse().setPrice(java.math.BigDecimal.TEN);
        var settings = service.availability(7L, new Availability(true));
        assertTrue(settings.open()); assertFalse(settings.requiresAccess());
    }
    @Test void previewNeverWritesAndTheSaveIsPrivateAndIdempotent() {
        var preview = service.preview(7L, request(null));
        assertTrue(preview.errors().isEmpty()); assertEquals(1, preview.newQuestions());
        verify(questions, never()).saveAll(any());
        assertEquals(1, service.save(7L, request(preview.previewToken())).imported());
        assertTrue(saved.get(0).isExamOnly());
        assertTrue(saved.get(0).getAnswers().get(0).isCorrect());
        assertEquals(30, module.getExamDurationMinutes()); assertTrue(module.isSingleAttemptExam());
        when(questions.findByModuleId(7L)).thenReturn(saved);
        var repeated = service.preview(7L, request(null));
        assertEquals(1, repeated.duplicates());
        assertEquals(0, service.save(7L, request(repeated.previewToken())).imported());
    }
    @Test void invalidTextAndStalePreviewCannotPartiallySave() {
        assertThrows(ResponseStatusException.class, () -> service.save(7L, request(null)));
        var preview = service.preview(7L, request(null));
        source = source.replace("POPRAWNA: A", "POPRAWNA: A,B");
        assertThrows(ResponseStatusException.class, () -> service.save(7L, request(preview.previewToken())));
        verify(questions, never()).saveAll(any());
    }
    @Test void publicTrainingPoolCannotBeSilentlyTurnedIntoAnExamPool() {
        Question training = new Question(); training.setContent("Old"); training.setAnswers(List.of());
        when(questions.findByModuleId(7L)).thenReturn(List.of(training));
        assertFalse(service.preview(7L, request(null)).errors().isEmpty());
        assertThrows(ResponseStatusException.class, () -> service.save(7L, request("anything")));
        verify(questions, never()).saveAll(any());
        assertFalse(training.isExamOnly());
    }
}
