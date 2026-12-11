package com.user.main.features.profile.application.port.out;

import java.util.Optional;
import java.util.UUID;

public interface AuthAccountClientPort {

    Optional<AuthAccountStatusSnapshot> fetchAccountStatus(UUID authUserId);

    record AuthAccountStatusSnapshot(
            UUID userId,
            String email,
            String status,
            boolean emailVerified
    ) {
    }
}
