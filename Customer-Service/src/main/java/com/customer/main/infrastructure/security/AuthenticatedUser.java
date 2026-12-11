package com.customer.main.infrastructure.security;

import java.security.Principal;
import java.util.Set;
import java.util.UUID;

public record AuthenticatedUser(
        UUID userId,
        String email,
        Set<String> roles,
        String tokenId
) implements Principal {

    @Override
    public String getName() {
        return userId.toString();
    }
}
