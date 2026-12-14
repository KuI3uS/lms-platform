package com.twojlogin.lms.dto;
import java.util.List;
public record ExamSaveRequest(List<ExamAnswerRequest> answers, long revision) {}
