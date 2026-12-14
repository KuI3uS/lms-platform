package com.twojlogin.lms.dto;

import java.util.List;

public record ExamSubmitRequest(
        List<ExamAnswerRequest> answers,
        int tabSwitchCount,
        Long revision
) {
    public ExamSubmitRequest(List<ExamAnswerRequest> answers, int tabSwitchCount) { this(answers, tabSwitchCount, null); }
}
