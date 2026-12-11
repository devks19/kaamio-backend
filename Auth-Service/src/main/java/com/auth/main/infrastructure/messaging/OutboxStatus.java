package com.auth.main.infrastructure.messaging;

public enum OutboxStatus {
    PENDING,
    PUBLISHED,
    FAILED
}
