package com.twojlogin.lms.dto;

import com.twojlogin.lms.entity.AccessCodeType;

public record AccessCodeCreateRequest(Long courseId, AccessCodeType accessType, Integer maxUses, Integer validityDays, String publicName) {
    public AccessCodeCreateRequest(Long id, AccessCodeType type, Integer limit, Integer days) {
        this(id, type, limit, days, null);
    }
    public AccessCodeCreateRequest(Long courseId, AccessCodeType accessType) {
        this(courseId, accessType, null, null);
    }
}
