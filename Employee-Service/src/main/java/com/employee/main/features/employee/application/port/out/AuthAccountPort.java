package com.employee.main.features.employee.application.port.out;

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
