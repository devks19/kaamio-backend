package com.notification.main.infrastructure.client;

import java.util.UUID;

public interface UpstreamDirectoryPort {

    RecipientContact resolveUserContact(UUID userId);

    RecipientContact resolveCustomerContact(UUID customerId);

    RecipientContact resolveEmployeeContact(UUID employeeId);

    record RecipientContact(
            UUID recipientUserId,
            String displayName,
            String email,
            String phoneNumber
    ) {
    }
}
