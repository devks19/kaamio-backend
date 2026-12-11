package com.core.main.features.catalog.api.dto.request;

public record UpdateServiceStatusRequest(
        Boolean active,
        Boolean available,
        Long version
) {
}
