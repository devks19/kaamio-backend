package com.gateway.main.infrastructure.security;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record AuthenticatedIdentity(
        UUID userId,
        String email,
        String jti,
        List<String> roles,
        Instant issuedAt,
        Instant expiresAt
) {
    public String primaryRole() {
        return (roles == null || roles.isEmpty()) ? "" : roles.get(0);
    }
}
