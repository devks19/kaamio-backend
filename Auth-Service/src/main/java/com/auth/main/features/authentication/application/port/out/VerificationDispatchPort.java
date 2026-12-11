package com.auth.main.features.authentication.application.port.out;

import java.util.UUID;

public interface VerificationDispatchPort {

    void issueAndDispatchEmailVerification(UUID userId, String email);
}
