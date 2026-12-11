package com.notification.main.features.notification.domain.enums;

public enum FailureClassification {
    NONE(false),
    TRANSIENT(true),
    RATE_LIMITED(true),
    TIMEOUT(true),
    PERMANENT_INVALID_RECIPIENT(false),
    PERMANENT_AUTH_ERROR(false),
    PERMANENT_BAD_REQUEST(false);

    private final boolean retriable;

    FailureClassification(boolean retriable) {
        this.retriable = retriable;
    }

    public boolean isRetriable() {
        return retriable;
    }
}
