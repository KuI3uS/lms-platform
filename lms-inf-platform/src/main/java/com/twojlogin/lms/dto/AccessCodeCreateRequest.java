package com.twojlogin.lms.dto;

import com.twojlogin.lms.entity.AccessCodeType;

public record AccessCodeCreateRequest(Long courseId, AccessCodeType accessType, Integer maxUses, Integer validityDays) {
    public AccessCodeCreateRequest(Long courseId, AccessCodeType accessType) {
        this(courseId, accessType, null, null);
    }
}
