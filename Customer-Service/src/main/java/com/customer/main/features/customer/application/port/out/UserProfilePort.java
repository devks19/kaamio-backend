package com.customer.main.features.customer.application.port.out;

import java.util.UUID;

public interface UserProfilePort {

    UserProfileSnapshot findProfile(UUID authUserId);

    record UserProfileSnapshot(
            UUID userId,
            String email,
            String fullName,
            String profileStatus
    ) {
    }
}
