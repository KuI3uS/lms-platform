package com.twojlogin.lms.dto;

public record ClassTestSummaryDto(Long moduleId, Long courseId, String title, String courseTitle,
                                  String contentLanguage, int questionCount, int durationMinutes,
                                  String attemptId, String status, java.time.Instant blockedUntil,
                                  java.time.Instant serverTime) {}
