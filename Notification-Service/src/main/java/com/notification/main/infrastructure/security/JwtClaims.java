package com.notification.main.infrastructure.security;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

public record JwtClaims(
        UUID userId,
        String jti,
        String email,
        Set<String> roles,
        Instant issuedAt,
        Instant expiresAt
) {
}
