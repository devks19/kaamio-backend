-- V1: Initial User Service Schema (Profiles, Contacts, Preferences, Idempotent Event Inbox, Outbox)

CREATE TABLE user_profiles (
    id UUID PRIMARY KEY,
    auth_user_id UUID NOT NULL,
    primary_email VARCHAR(255),
    first_name VARCHAR(80),
    last_name VARCHAR(80),
    display_name VARCHAR(120),
    date_of_birth DATE,
    avatar_url VARCHAR(512),
    bio VARCHAR(500),
    account_status VARCHAR(32) NOT NULL,
    email_verified BOOLEAN NOT NULL DEFAULT FALSE,
    profile_status VARCHAR(32) NOT NULL,
    profile_completed BOOLEAN NOT NULL DEFAULT FALSE,
    completion_percentage INT NOT NULL DEFAULT 0,
    visibility VARCHAR(32) NOT NULL DEFAULT 'PUBLIC',
    last_auth_event_at TIMESTAMP WITH TIME ZONE,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_user_profiles_auth_user_id UNIQUE (auth_user_id),
    CONSTRAINT chk_user_profiles_account_status CHECK (
        account_status IN ('PENDING_VERIFICATION', 'ACTIVE', 'SUSPENDED', 'DEACTIVATED', 'DELETED')
    ),
    CONSTRAINT chk_user_profiles_profile_status CHECK (
        profile_status IN ('ACTIVE', 'DEACTIVATED')
    ),
    CONSTRAINT chk_user_profiles_visibility CHECK (
        visibility IN ('PUBLIC', 'PLATFORM_ONLY', 'PRIVATE')
    ),
    CONSTRAINT chk_user_profiles_completion CHECK (
        completion_percentage >= 0 AND completion_percentage <= 100
    )
);

CREATE INDEX idx_user_profiles_status_created ON user_profiles (profile_status, account_status, created_at DESC);
CREATE INDEX idx_user_profiles_display_name ON user_profiles (display_name);
CREATE INDEX idx_user_profiles_email ON user_profiles (primary_email);

CREATE TABLE user_contacts (
    user_profile_id UUID PRIMARY KEY,
    primary_phone VARCHAR(24),
    secondary_email VARCHAR(255),
    secondary_phone VARCHAR(24),
    preferred_contact_channel VARCHAR(24) NOT NULL DEFAULT 'EMAIL',
    city VARCHAR(100),
    state_region VARCHAR(100),
    country_code VARCHAR(2),
    postal_code VARCHAR(20),
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_user_contacts_profile FOREIGN KEY (user_profile_id) REFERENCES user_profiles (id) ON DELETE CASCADE,
    CONSTRAINT chk_user_contacts_channel CHECK (preferred_contact_channel IN ('EMAIL', 'PHONE', 'BOTH'))
);

CREATE TABLE user_preferences (
    user_profile_id UUID PRIMARY KEY,
    preferred_language VARCHAR(16) NOT NULL DEFAULT 'en',
    timezone VARCHAR(64) NOT NULL DEFAULT 'UTC',
    currency_code VARCHAR(3) NOT NULL DEFAULT 'USD',
    email_notifications_enabled BOOLEAN NOT NULL DEFAULT TRUE,
    sms_notifications_enabled BOOLEAN NOT NULL DEFAULT FALSE,
    push_notifications_enabled BOOLEAN NOT NULL DEFAULT TRUE,
    marketing_opt_in BOOLEAN NOT NULL DEFAULT FALSE,
    digest_frequency VARCHAR(24) NOT NULL DEFAULT 'IMMEDIATE',
    show_email_publicly BOOLEAN NOT NULL DEFAULT FALSE,
    show_phone_publicly BOOLEAN NOT NULL DEFAULT FALSE,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_user_preferences_profile FOREIGN KEY (user_profile_id) REFERENCES user_profiles (id) ON DELETE CASCADE,
    CONSTRAINT chk_user_preferences_digest CHECK (digest_frequency IN ('IMMEDIATE', 'DAILY', 'WEEKLY', 'NONE'))
);

CREATE TABLE user_event_inbox (
    id UUID PRIMARY KEY,
    event_id VARCHAR(128) NOT NULL,
    event_type VARCHAR(100) NOT NULL,
    event_version INT NOT NULL DEFAULT 1,
    aggregate_id UUID,
    correlation_id VARCHAR(64),
    payload TEXT,
    processed_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_user_event_inbox_event_id UNIQUE (event_id)
);

CREATE INDEX idx_user_event_inbox_aggregate ON user_event_inbox (aggregate_id, processed_at DESC);

CREATE TABLE outbox_events (
    id UUID PRIMARY KEY,
    aggregate_type VARCHAR(64) NOT NULL,
    aggregate_id UUID NOT NULL,
    event_type VARCHAR(100) NOT NULL,
    event_version INT NOT NULL DEFAULT 1,
    routing_key VARCHAR(128) NOT NULL,
    correlation_id VARCHAR(64),
    payload TEXT NOT NULL,
    status VARCHAR(24) NOT NULL,
    retry_count INT NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    published_at TIMESTAMP WITH TIME ZONE,
    last_error VARCHAR(500),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_user_outbox_events_status CHECK (status IN ('PENDING', 'PUBLISHED', 'FAILED'))
);

CREATE INDEX idx_user_outbox_events_dispatch ON outbox_events (status, next_attempt_at, created_at);
