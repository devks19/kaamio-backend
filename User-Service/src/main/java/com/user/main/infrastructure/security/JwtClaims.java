package com.user.main.infrastructure.security;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record JwtClaims(
        UUID userId,
        String jti,
        String email,
        List<String> roles,
        Instant issuedAt,
        Instant expiresAt
) {
}
