package com.core.main.infrastructure.client;

import java.util.UUID;

public interface ExternalDirectoryPort {

    CustomerSnapshot verifyCustomerAndAddress(UUID customerId, UUID addressId);

    ProviderEmployeeSnapshot verifyEmployeeProvider(UUID employeeId);

    record CustomerSnapshot(
            UUID customerId,
            UUID authUserId,
            String status,
            Double addressLatitude,
            Double addressLongitude
    ) {
    }

    record ProviderEmployeeSnapshot(
            UUID employeeId,
            String employeeCode,
            String fullName,
            String employmentStatus,
            String accountStatus
    ) {
    }
}
