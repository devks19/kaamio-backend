package com.customer.main.features.customer.application.port.out;

import java.util.UUID;

public interface AuthAccountPort {

    AuthAccountSnapshot findAccount(UUID authUserId);

    record AuthAccountSnapshot(
            UUID userId,
            String email,
            String status,
            boolean emailVerified
    ) {
    }
}
