package com.twojlogin.lms.dto;

import java.util.List;
import java.util.Map;

/** These key-bearing DTOs are returned exclusively by administrator endpoints. */
public final class QuestionImportDto {
    private QuestionImportDto() {}
    public record Request(String text, Boolean classroomExam, Integer questionCount,
                          Integer durationMinutes, String previewToken) {}
    public record Option(String content, boolean correct) {}
    public record Item(int number, String content, List<Option> answers, String subject) {}
    public record Parsed(List<Item> questions, List<String> errors) {}
    public record Preview(Long moduleId, String moduleName, String courseTitle, int total,
                          int newQuestions, int duplicates, List<Item> questions,
                          List<String> errors, Map<String, Long> subjects, String previewToken) {}
    public record Result(int imported, int skipped, Long classroomModuleId) {}
    public record Availability(boolean open) {}
    public record UpdateSettings(Integer questionCount, Integer durationMinutes) {}
    public record Settings(boolean classroomExam, boolean open, int questionCount, int durationMinutes, int poolSize,
                           boolean coursePublished, String contentLanguage, boolean requiresAccess,
                           String requiredLevel, boolean reviewPublished) {}
}
