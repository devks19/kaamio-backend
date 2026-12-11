package com.notification.main.infrastructure.security;

import java.util.Set;
import java.util.UUID;

public record AuthenticatedUser(
        UUID userId,
        String email,
        Set<String> roles,
        String jti
) {
}
