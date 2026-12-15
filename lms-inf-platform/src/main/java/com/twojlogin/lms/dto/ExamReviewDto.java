package com.twojlogin.lms.dto;

import java.util.List;

/** Answer keys are returned only for the owner's closed attempt after teacher release. */
public record ExamReviewDto(boolean published, int correctAnswers, int totalQuestions,
                            int unanswered, List<Mistake> mistakes) {
    public record Mistake(int position, String question, String selectedAnswer,
                          List<String> correctAnswers, boolean unanswered) {}
}
