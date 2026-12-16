package com.twojlogin.lms.service;

import org.springframework.stereotype.Service;

@Service
public class RegistrationProtectionService {

    private final DisposableEmailDomainService disposableEmailDomains;

    public RegistrationProtectionService(
            DisposableEmailDomainService disposableEmailDomains
    ) {
        this.disposableEmailDomains = disposableEmailDomains;
    }

    public void validateRegistration(String email) {
        // A shared school connection must not lock students out of registration.
        // Data validation, duplicate-account checks and email verification remain in AuthService.
        disposableEmailDomains.requirePermanentAddress(email);
    }
}
