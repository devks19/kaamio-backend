package com.notification.main.infrastructure.security;

import java.util.UUID;

@FunctionalInterface
public interface ResourceOwnershipResolver {
    boolean isOwnedByUser(UUID resourceId, UUID authUserId);
}
