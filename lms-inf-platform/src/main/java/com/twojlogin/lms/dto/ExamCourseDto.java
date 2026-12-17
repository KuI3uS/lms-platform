package com.twojlogin.lms.dto;

import com.twojlogin.lms.entity.Course;

/** Catalog metadata only: no lesson content, payment permissions or answer keys. */
public record ExamCourseDto(Long id, String name, String title, String thumbnailUrl,
                            String category, String contentLanguage) {
    public static ExamCourseDto from(Course course) {
        return new ExamCourseDto(course.getId(), course.getName(), course.getTitle(),
                course.getThumbnailUrl(), course.getCategory(), course.getContentLanguage());
    }
}
