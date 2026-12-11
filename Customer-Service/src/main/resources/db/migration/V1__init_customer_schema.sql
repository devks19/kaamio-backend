-- V1: Initial Customer Service Schema (Customers, Addresses, Status History, Inbox, Outbox)

CREATE SEQUENCE customer_code_seq START WITH 1 INCREMENT BY 1;

CREATE TABLE customers (
    id UUID PRIMARY KEY,
    auth_user_id UUID,
    user_profile_id UUID,
    customer_code VARCHAR(32) NOT NULL,
    customer_type VARCHAR(32) NOT NULL,
    full_name VARCHAR(160) NOT NULL,
    company_name VARCHAR(160),
    email VARCHAR(255),
    phone_number VARCHAR(32),
    status VARCHAR(32) NOT NULL,
    account_status VARCHAR(32) NOT NULL,
    profile_completed BOOLEAN NOT NULL DEFAULT FALSE,
    preferred_language VARCHAR(16) NOT NULL DEFAULT 'en',
    marketing_opt_in BOOLEAN NOT NULL DEFAULT FALSE,
    is_primary_for_account BOOLEAN NOT NULL DEFAULT FALSE,
    notes VARCHAR(500),
    last_auth_event_at TIMESTAMP WITH TIME ZONE,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_customers_code UNIQUE (customer_code),
    CONSTRAINT uq_customers_email UNIQUE (email),
    CONSTRAINT chk_customers_type CHECK (customer_type IN ('INDIVIDUAL', 'BUSINESS', 'ENTERPRISE', 'GUEST')),
    CONSTRAINT chk_customers_status CHECK (status IN ('PROSPECT', 'ACTIVE', 'SUSPENDED', 'INACTIVE')),
    CONSTRAINT chk_customers_account_status CHECK (account_status IN ('UNLINKED', 'PENDING_VERIFICATION', 'ACTIVE', 'SUSPENDED', 'DEACTIVATED', 'DELETED'))
);

CREATE INDEX idx_customers_auth_user_id ON customers (auth_user_id, is_primary_for_account, created_at);
CREATE INDEX idx_customers_status_type ON customers (status, customer_type, created_at DESC);
CREATE INDEX idx_customers_full_name ON customers (full_name);
CREATE INDEX idx_customers_phone ON customers (phone_number);

CREATE TABLE customer_addresses (
    id UUID PRIMARY KEY,
    customer_id UUID NOT NULL,
    label VARCHAR(80),
    address_type VARCHAR(32) NOT NULL,
    line1 VARCHAR(200) NOT NULL,
    line2 VARCHAR(200),
    city VARCHAR(100) NOT NULL,
    state VARCHAR(100) NOT NULL,
    postal_code VARCHAR(24) NOT NULL,
    country_code VARCHAR(8) NOT NULL,
    latitude DOUBLE PRECISION,
    longitude DOUBLE PRECISION,
    is_default BOOLEAN NOT NULL DEFAULT FALSE,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_customer_addresses_customer FOREIGN KEY (customer_id) REFERENCES customers (id) ON DELETE CASCADE,
    CONSTRAINT chk_customer_addresses_type CHECK (address_type IN ('HOME', 'WORK', 'BILLING', 'SHIPPING', 'SERVICE_SITE', 'OTHER')),
    CONSTRAINT chk_customer_addresses_coords CHECK (
        (latitude IS NULL AND longitude IS NULL)
        OR (latitude IS NOT NULL AND longitude IS NOT NULL
            AND latitude >= -90.0 AND latitude <= 90.0
            AND longitude >= -180.0 AND longitude <= 180.0)
    )
);

CREATE INDEX idx_customer_addresses_customer_active ON customer_addresses (customer_id, active, is_default, updated_at DESC);
CREATE INDEX idx_customer_addresses_city ON customer_addresses (active, country_code, city);
CREATE INDEX idx_customer_addresses_geo ON customer_addresses (active, latitude, longitude);

CREATE TABLE customer_status_history (
    id UUID PRIMARY KEY,
    customer_id UUID NOT NULL,
    action VARCHAR(48) NOT NULL,
    previous_value VARCHAR(255),
    new_value VARCHAR(255),
    reason VARCHAR(255),
    changed_by UUID,
    changed_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_customer_status_history_customer FOREIGN KEY (customer_id) REFERENCES customers (id) ON DELETE CASCADE
);

CREATE INDEX idx_customer_status_history_cust_time ON customer_status_history (customer_id, changed_at DESC);

CREATE TABLE customer_event_inbox (
    id UUID PRIMARY KEY,
    event_id VARCHAR(128) NOT NULL,
    event_type VARCHAR(100) NOT NULL,
    event_version INT NOT NULL DEFAULT 1,
    aggregate_id UUID,
    correlation_id VARCHAR(64),
    payload TEXT,
    processed_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_customer_event_inbox_event_id UNIQUE (event_id)
);

CREATE INDEX idx_customer_event_inbox_aggregate ON customer_event_inbox (aggregate_id, processed_at DESC);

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
    CONSTRAINT chk_customer_outbox_events_status CHECK (status IN ('PENDING', 'PUBLISHED', 'FAILED'))
);

CREATE INDEX idx_customer_outbox_events_dispatch ON outbox_events (status, next_attempt_at, created_at);
