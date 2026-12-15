package com.twojlogin.lms.controller;

import com.twojlogin.lms.entity.*;
import com.twojlogin.lms.repository.*;
import com.twojlogin.lms.service.CourseAccessService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class QuestionDeletionTest {
    QuestionRepository questions = mock(QuestionRepository.class);
    CourseModuleRepository modules = mock(CourseModuleRepository.class);
    ExamAttemptQuestionRepository items = mock(ExamAttemptQuestionRepository.class);
    QuestionController controller = new QuestionController(questions, modules, mock(CourseAccessService.class), items);
    CourseModule module = new CourseModule();
    Question question = new Question();
    @BeforeEach void setup() {
        module.setId(9L); module.setSingleAttemptExam(true);
        question.setId(10L); question.setModule(module); question.setContent("Original question");
        when(questions.findById(10L)).thenReturn(Optional.of(question));
        when(modules.findForExamUpdate(9L)).thenReturn(Optional.of(module));
    }
    @Test void usedQuestionDisappearsFromPoolButItsOriginalContentRemainsForGradingAndReview() {
        when(items.existsByQuestionId(10L)).thenReturn(true);
        controller.delete(10L);
        assertTrue(question.isRetired()); assertEquals("Original question", question.getContent());
        verify(questions).save(question); verify(questions, never()).delete(any());
        verify(questions, never()).deleteById(any());
    }
    @Test void unusedFormalQuestionCanBePhysicallyDeletedAfterClosingTheTest() {
        controller.delete(10L);
        verify(questions).delete(question); verify(questions, never()).save(any());
    }
    @Test void practiceQuestionIsRetiredToProtectSimultaneousDraws() {
        module.setSingleAttemptExam(false);
        controller.delete(10L);
        assertTrue(question.isRetired()); verify(questions, never()).delete(any());
    }
    @Test void openFormalTestProvidesAnActionableMessageAndDoesNotMutateQuestions() {
        module.setExamOpen(true);
        var failure = assertThrows(ResponseStatusException.class, () -> controller.delete(10L));
        assertEquals(409, failure.getStatusCode().value()); assertTrue(failure.getReason().contains("zamknij sprawdzian"));
        assertFalse(question.isRetired()); verify(questions, never()).save(any()); verify(questions, never()).delete(any());
    }
    @Test void repeatedRemovalOfAnArchivedQuestionIsHarmless() {
        question.setRetired(true);
        controller.delete(10L);
        verify(questions, never()).delete(any()); verify(questions, never()).save(any());
    }
}
