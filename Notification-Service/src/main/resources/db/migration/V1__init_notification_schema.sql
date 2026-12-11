-- V1: Initial Notification Service Schema

CREATE SEQUENCE notification_ref_seq START WITH 1 INCREMENT BY 1;

-- 1. Reusable Versioned Templates
CREATE TABLE notification_templates (
    id UUID PRIMARY KEY,
    code VARCHAR(64) NOT NULL,
    name VARCHAR(160) NOT NULL,
    channel VARCHAR(16) NOT NULL,
    category VARCHAR(32) NOT NULL,
    description VARCHAR(500),
    active_version INT NOT NULL DEFAULT 1,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_notification_templates_code UNIQUE (code),
    CONSTRAINT chk_notification_templates_channel CHECK (channel IN ('EMAIL', 'SMS')),
    CONSTRAINT chk_notification_templates_category CHECK (category IN ('SECURITY', 'TRANSACTIONAL', 'ORDER', 'PAYMENT', 'MARKETING', 'SYSTEM'))
);

CREATE INDEX idx_notification_templates_filter ON notification_templates (active, channel, category);

CREATE TABLE notification_template_versions (
    id UUID PRIMARY KEY,
    template_id UUID NOT NULL,
    version_number INT NOT NULL,
    subject_template VARCHAR(255),
    body_template TEXT NOT NULL,
    required_variables VARCHAR(1000),
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_by UUID,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_ntv_template_version UNIQUE (template_id, version_number),
    CONSTRAINT fk_ntv_template FOREIGN KEY (template_id) REFERENCES notification_templates (id) ON DELETE CASCADE
);

CREATE INDEX idx_ntv_template_version ON notification_template_versions (template_id, version_number DESC);

-- 2. Notification Preferences (Notification-specific channel/category rules only)
CREATE TABLE notification_preferences (
    id UUID PRIMARY KEY,
    owner_user_id UUID NOT NULL,
    channel VARCHAR(16) NOT NULL,
    category VARCHAR(32) NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    opted_out BOOLEAN NOT NULL DEFAULT FALSE,
    consent_source VARCHAR(64),
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_notification_pref_owner_chan_cat UNIQUE (owner_user_id, channel, category),
    CONSTRAINT chk_notification_pref_channel CHECK (channel IN ('EMAIL', 'SMS')),
    CONSTRAINT chk_notification_pref_category CHECK (category IN ('SECURITY', 'TRANSACTIONAL', 'ORDER', 'PAYMENT', 'MARKETING', 'SYSTEM'))
);

CREATE INDEX idx_notification_pref_owner ON notification_preferences (owner_user_id);

-- 3. Notifications & Delivery Ledger
CREATE TABLE notifications (
    id UUID PRIMARY KEY,
    notification_reference VARCHAR(32) NOT NULL,
    event_id VARCHAR(128),
    idempotency_key VARCHAR(128),
    recipient_user_id UUID,
    recipient_type VARCHAR(24) NOT NULL,
    recipient_address VARCHAR(255) NOT NULL,
    channel VARCHAR(16) NOT NULL,
    category VARCHAR(32) NOT NULL,
    mandatory BOOLEAN NOT NULL DEFAULT FALSE,
    template_id UUID,
    template_code VARCHAR(64),
    template_version INT,
    rendered_subject VARCHAR(255),
    rendered_body TEXT NOT NULL,
    status VARCHAR(24) NOT NULL,
    provider_name VARCHAR(40),
    provider_reference_id VARCHAR(160),
    attempt_count INT NOT NULL DEFAULT 0,
    max_attempts INT NOT NULL DEFAULT 5,
    scheduled_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    expires_at TIMESTAMP WITH TIME ZONE,
    last_attempt_at TIMESTAMP WITH TIME ZONE,
    next_retry_at TIMESTAMP WITH TIME ZONE,
    delivered_at TIMESTAMP WITH TIME ZONE,
    claimed_by VARCHAR(80),
    claimed_at TIMESTAMP WITH TIME ZONE,
    failure_code VARCHAR(64),
    failure_reason VARCHAR(500),
    correlation_id VARCHAR(64),
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_notifications_reference UNIQUE (notification_reference),
    CONSTRAINT uq_notifications_event_id UNIQUE (event_id),
    CONSTRAINT uq_notifications_idempotency UNIQUE (idempotency_key),
    CONSTRAINT fk_notifications_template FOREIGN KEY (template_id) REFERENCES notification_templates (id) ON DELETE SET NULL,
    CONSTRAINT chk_notifications_recipient_type CHECK (recipient_type IN ('USER', 'CUSTOMER', 'EMPLOYEE', 'EXTERNAL')),
    CONSTRAINT chk_notifications_channel CHECK (channel IN ('EMAIL', 'SMS')),
    CONSTRAINT chk_notifications_category CHECK (category IN ('SECURITY', 'TRANSACTIONAL', 'ORDER', 'PAYMENT', 'MARKETING', 'SYSTEM')),
    CONSTRAINT chk_notifications_status CHECK (status IN ('PENDING', 'PROCESSING', 'ACCEPTED', 'SENT', 'DELIVERED', 'FAILED', 'RETRY_SCHEDULED', 'EXPIRED', 'CANCELLED', 'UNKNOWN')),
    CONSTRAINT chk_notifications_attempts CHECK (attempt_count >= 0 AND max_attempts >= 1)
);

CREATE INDEX idx_notifications_claim ON notifications (status, scheduled_at, next_retry_at);
CREATE INDEX idx_notifications_stale_processing ON notifications (status, claimed_at);
CREATE INDEX idx_notifications_recipient ON notifications (recipient_user_id, created_at DESC);
CREATE INDEX idx_notifications_status_time ON notifications (status, updated_at DESC);

CREATE TABLE notification_attempts (
    id UUID PRIMARY KEY,
    notification_id UUID NOT NULL,
    attempt_number INT NOT NULL,
    provider_name VARCHAR(40) NOT NULL,
    outcome_status VARCHAR(24) NOT NULL,
    provider_reference_id VARCHAR(160),
    failure_classification VARCHAR(40) NOT NULL,
    error_code VARCHAR(64),
    error_message VARCHAR(500),
    latency_ms BIGINT NOT NULL DEFAULT 0,
    attempted_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_notification_attempts_num UNIQUE (notification_id, attempt_number),
    CONSTRAINT fk_notification_attempts_notification FOREIGN KEY (notification_id) REFERENCES notifications (id) ON DELETE CASCADE,
    CONSTRAINT chk_notification_attempts_outcome CHECK (outcome_status IN ('ACCEPTED', 'SENT', 'DELIVERED', 'FAILED', 'RETRY_SCHEDULED', 'EXPIRED', 'UNKNOWN'))
);

CREATE INDEX idx_notification_attempts_notif ON notification_attempts (notification_id, attempt_number DESC);

-- 4. RabbitMQ Idempotent Inbox
CREATE TABLE notification_event_inbox (
    id UUID PRIMARY KEY,
    event_id VARCHAR(128) NOT NULL,
    event_type VARCHAR(100) NOT NULL,
    event_version INT NOT NULL DEFAULT 1,
    source_service VARCHAR(40) NOT NULL,
    routing_key VARCHAR(128),
    correlation_id VARCHAR(64),
    payload TEXT,
    processing_outcome VARCHAR(32) NOT NULL DEFAULT 'PROCESSED',
    processed_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_notification_inbox_event_id UNIQUE (event_id)
);

CREATE INDEX idx_notification_inbox_type ON notification_event_inbox (event_type, processed_at DESC);
