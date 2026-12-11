-- V1: Initial Core Service Schema (Catalog, Pricing, Requests, Bookings, Orders, Providers, Assignments, Payments, Idempotency, Inbox, Outbox)

CREATE SEQUENCE service_request_seq START WITH 1 INCREMENT BY 1;
CREATE SEQUENCE booking_code_seq START WITH 1 INCREMENT BY 1;
CREATE SEQUENCE order_number_seq START WITH 1 INCREMENT BY 1;
CREATE SEQUENCE payment_ref_seq START WITH 1 INCREMENT BY 1;

-- 1. Service Catalog & Pricing
CREATE TABLE service_categories (
    id UUID PRIMARY KEY,
    code VARCHAR(32) NOT NULL,
    name VARCHAR(120) NOT NULL,
    description VARCHAR(255),
    display_order INT NOT NULL DEFAULT 0,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_service_categories_code UNIQUE (code),
    CONSTRAINT uq_service_categories_name UNIQUE (name)
);

CREATE TABLE service_offerings (
    id UUID PRIMARY KEY,
    category_id UUID NOT NULL,
    code VARCHAR(40) NOT NULL,
    name VARCHAR(160) NOT NULL,
    description VARCHAR(1000),
    pricing_model VARCHAR(32) NOT NULL,
    currency VARCHAR(3) NOT NULL DEFAULT 'INR',
    base_price NUMERIC(12, 2) NOT NULL DEFAULT 0.00,
    unit_price NUMERIC(12, 2) NOT NULL DEFAULT 0.00,
    min_price NUMERIC(12, 2) NOT NULL DEFAULT 0.00,
    max_price NUMERIC(12, 2) NOT NULL DEFAULT 1000000.00,
    tax_rate_percent NUMERIC(5, 2) NOT NULL DEFAULT 0.00,
    platform_fee_percent NUMERIC(5, 2) NOT NULL DEFAULT 0.00,
    pricing_version INT NOT NULL DEFAULT 1,
    estimated_duration_minutes INT NOT NULL DEFAULT 60,
    min_quantity INT NOT NULL DEFAULT 1,
    max_quantity INT NOT NULL DEFAULT 100,
    available BOOLEAN NOT NULL DEFAULT TRUE,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    metadata_json TEXT,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_service_offerings_code UNIQUE (code),
    CONSTRAINT fk_service_offerings_category FOREIGN KEY (category_id) REFERENCES service_categories (id) ON DELETE RESTRICT,
    CONSTRAINT chk_service_offerings_pricing_model CHECK (pricing_model IN ('FIXED', 'HOURLY', 'QUANTITY_BASED', 'CUSTOM_QUOTE')),
    CONSTRAINT chk_service_offerings_price_bounds CHECK (
        base_price >= 0 AND unit_price >= 0 AND min_price >= 0 AND max_price >= min_price
        AND tax_rate_percent >= 0 AND tax_rate_percent <= 100
        AND platform_fee_percent >= 0 AND platform_fee_percent <= 100
        AND min_quantity >= 1 AND max_quantity >= min_quantity
    )
);

CREATE INDEX idx_service_offerings_cat_active ON service_offerings (category_id, active, available);
CREATE INDEX idx_service_offerings_name ON service_offerings (name);

-- 2. Service Requests, Bookings, Orders & History
CREATE TABLE service_requests (
    id UUID PRIMARY KEY,
    request_number VARCHAR(32) NOT NULL,
    customer_id UUID NOT NULL,
    auth_user_id UUID,
    address_id UUID,
    service_id UUID NOT NULL,
    service_name_snapshot VARCHAR(160) NOT NULL,
    status VARCHAR(32) NOT NULL,
    requested_quantity NUMERIC(10, 2) NOT NULL DEFAULT 1.00,
    proposed_quote_amount NUMERIC(12, 2),
    currency VARCHAR(3) NOT NULL DEFAULT 'INR',
    preferred_start_at TIMESTAMP WITH TIME ZONE,
    preferred_end_at TIMESTAMP WITH TIME ZONE,
    service_latitude DOUBLE PRECISION,
    service_longitude DOUBLE PRECISION,
    notes VARCHAR(1000),
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_service_requests_number UNIQUE (request_number),
    CONSTRAINT fk_service_requests_service FOREIGN KEY (service_id) REFERENCES service_offerings (id) ON DELETE RESTRICT,
    CONSTRAINT chk_service_requests_status CHECK (status IN ('DRAFT', 'SUBMITTED', 'CONVERTED', 'CANCELLED'))
);

CREATE INDEX idx_service_requests_customer ON service_requests (customer_id, created_at DESC);
CREATE INDEX idx_service_requests_status ON service_requests (status, created_at DESC);

CREATE TABLE bookings (
    id UUID PRIMARY KEY,
    booking_code VARCHAR(32) NOT NULL,
    service_request_id UUID,
    customer_id UUID NOT NULL,
    auth_user_id UUID,
    address_id UUID,
    service_id UUID NOT NULL,
    status VARCHAR(32) NOT NULL,
    scheduled_start_at TIMESTAMP WITH TIME ZONE NOT NULL,
    scheduled_end_at TIMESTAMP WITH TIME ZONE NOT NULL,
    cancellation_reason VARCHAR(255),
    cancelled_at TIMESTAMP WITH TIME ZONE,
    confirmed_at TIMESTAMP WITH TIME ZONE,
    expires_at TIMESTAMP WITH TIME ZONE,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_bookings_code UNIQUE (booking_code),
    CONSTRAINT uq_bookings_service_request UNIQUE (service_request_id),
    CONSTRAINT fk_bookings_service FOREIGN KEY (service_id) REFERENCES service_offerings (id) ON DELETE RESTRICT,
    CONSTRAINT fk_bookings_request FOREIGN KEY (service_request_id) REFERENCES service_requests (id) ON DELETE RESTRICT,
    CONSTRAINT chk_bookings_status CHECK (status IN ('REQUESTED', 'CONFIRMED', 'CANCELLED', 'EXPIRED', 'COMPLETED', 'FAILED')),
    CONSTRAINT chk_bookings_window CHECK (scheduled_end_at > scheduled_start_at)
);

CREATE INDEX idx_bookings_customer_status ON bookings (customer_id, status, scheduled_start_at DESC);

CREATE TABLE orders (
    id UUID PRIMARY KEY,
    order_number VARCHAR(32) NOT NULL,
    booking_id UUID NOT NULL,
    customer_id UUID NOT NULL,
    auth_user_id UUID,
    address_id UUID,
    service_id UUID NOT NULL,
    service_code_snapshot VARCHAR(40) NOT NULL,
    service_name_snapshot VARCHAR(160) NOT NULL,
    pricing_model_snapshot VARCHAR(32) NOT NULL,
    pricing_version_snapshot INT NOT NULL,
    currency VARCHAR(3) NOT NULL,
    quantity NUMERIC(10, 2) NOT NULL,
    base_price_snapshot NUMERIC(12, 2) NOT NULL,
    unit_price_snapshot NUMERIC(12, 2) NOT NULL,
    subtotal_amount NUMERIC(12, 2) NOT NULL,
    platform_fee_amount NUMERIC(12, 2) NOT NULL,
    tax_amount NUMERIC(12, 2) NOT NULL,
    total_amount NUMERIC(12, 2) NOT NULL,
    status VARCHAR(32) NOT NULL,
    payment_status VARCHAR(32) NOT NULL DEFAULT 'UNPAID',
    assigned_provider_id UUID,
    service_latitude DOUBLE PRECISION,
    service_longitude DOUBLE PRECISION,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_orders_number UNIQUE (order_number),
    CONSTRAINT uq_orders_booking_id UNIQUE (booking_id),
    CONSTRAINT fk_orders_booking FOREIGN KEY (booking_id) REFERENCES bookings (id) ON DELETE RESTRICT,
    CONSTRAINT fk_orders_service FOREIGN KEY (service_id) REFERENCES service_offerings (id) ON DELETE RESTRICT,
    CONSTRAINT chk_orders_status CHECK (status IN ('DRAFT', 'REQUESTED', 'CONFIRMED', 'ASSIGNED', 'IN_PROGRESS', 'COMPLETED', 'CANCELLED', 'REJECTED', 'EXPIRED', 'FAILED')),
    CONSTRAINT chk_orders_payment_status CHECK (payment_status IN ('UNPAID', 'INITIATED', 'PENDING', 'REQUIRES_RECONCILIATION', 'SUCCEEDED', 'FAILED', 'CANCELLED', 'REFUND_PENDING', 'REFUNDED', 'PARTIALLY_REFUNDED')),
    CONSTRAINT chk_orders_totals CHECK (subtotal_amount >= 0 AND platform_fee_amount >= 0 AND tax_amount >= 0 AND total_amount >= 0)
);

CREATE INDEX idx_orders_customer_status ON orders (customer_id, status, created_at DESC);
CREATE INDEX idx_orders_provider_status ON orders (assigned_provider_id, status, created_at DESC);

CREATE TABLE order_status_history (
    id UUID PRIMARY KEY,
    order_id UUID NOT NULL,
    previous_status VARCHAR(32),
    new_status VARCHAR(32) NOT NULL,
    reason VARCHAR(255),
    changed_by UUID,
    changed_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_order_status_history_order FOREIGN KEY (order_id) REFERENCES orders (id) ON DELETE CASCADE
);

CREATE INDEX idx_order_status_history_order_time ON order_status_history (order_id, changed_at DESC);

-- 3. Provider Capability & Assignment Coordination
CREATE TABLE provider_availability (
    id UUID PRIMARY KEY,
    provider_id UUID NOT NULL,
    source_type VARCHAR(32) NOT NULL,
    provider_code VARCHAR(40),
    display_name VARCHAR(160) NOT NULL,
    account_active BOOLEAN NOT NULL DEFAULT TRUE,
    available BOOLEAN NOT NULL DEFAULT TRUE,
    latitude DOUBLE PRECISION,
    longitude DOUBLE PRECISION,
    service_radius_km DOUBLE PRECISION NOT NULL DEFAULT 25.0,
    active_assignment_count INT NOT NULL DEFAULT 0,
    max_concurrent_orders INT NOT NULL DEFAULT 3,
    rating NUMERIC(3, 2) NOT NULL DEFAULT 5.00,
    last_synced_at TIMESTAMP WITH TIME ZONE,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_provider_availability_provider UNIQUE (provider_id),
    CONSTRAINT chk_provider_availability_source CHECK (source_type IN ('EMPLOYEE', 'CONTRACTOR')),
    CONSTRAINT chk_provider_availability_capacity CHECK (active_assignment_count >= 0 AND active_assignment_count <= max_concurrent_orders AND max_concurrent_orders >= 1)
);

CREATE INDEX idx_provider_availability_eligible ON provider_availability (account_active, available, active_assignment_count);
CREATE INDEX idx_provider_availability_geo ON provider_availability (account_active, available, latitude, longitude);

CREATE TABLE provider_service_capabilities (
    provider_id UUID NOT NULL,
    service_id UUID NOT NULL,
    PRIMARY KEY (provider_id, service_id),
    CONSTRAINT fk_psc_provider FOREIGN KEY (provider_id) REFERENCES provider_availability (provider_id) ON DELETE CASCADE,
    CONSTRAINT fk_psc_service FOREIGN KEY (service_id) REFERENCES service_offerings (id) ON DELETE CASCADE
);

CREATE TABLE provider_assignments (
    id UUID PRIMARY KEY,
    order_id UUID NOT NULL,
    provider_id UUID NOT NULL,
    status VARCHAR(32) NOT NULL,
    score NUMERIC(8, 4) NOT NULL DEFAULT 0.0000,
    distance_km DOUBLE PRECISION,
    scheduled_start_at TIMESTAMP WITH TIME ZONE NOT NULL,
    scheduled_end_at TIMESTAMP WITH TIME ZONE NOT NULL,
    assigned_by UUID,
    notes VARCHAR(255),
    responded_at TIMESTAMP WITH TIME ZONE,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_provider_assignments_order FOREIGN KEY (order_id) REFERENCES orders (id) ON DELETE CASCADE,
    CONSTRAINT fk_provider_assignments_provider FOREIGN KEY (provider_id) REFERENCES provider_availability (provider_id) ON DELETE RESTRICT,
    CONSTRAINT chk_provider_assignments_status CHECK (status IN ('ASSIGNED', 'ACCEPTED', 'IN_PROGRESS', 'COMPLETED', 'REJECTED', 'REASSIGNED', 'CANCELLED'))
);

CREATE INDEX idx_provider_assignments_order ON provider_assignments (order_id, created_at DESC);
CREATE INDEX idx_provider_assignments_provider_slot ON provider_assignments (provider_id, status, scheduled_start_at, scheduled_end_at);

-- 4. Payments, Ledger Transactions & Webhooks
CREATE TABLE payments (
    id UUID PRIMARY KEY,
    payment_reference VARCHAR(32) NOT NULL,
    order_id UUID NOT NULL,
    customer_id UUID NOT NULL,
    provider VARCHAR(32) NOT NULL,
    provider_payment_id VARCHAR(128),
    amount NUMERIC(12, 2) NOT NULL,
    refunded_amount NUMERIC(12, 2) NOT NULL DEFAULT 0.00,
    currency VARCHAR(3) NOT NULL,
    status VARCHAR(32) NOT NULL,
    failure_reason VARCHAR(255),
    last_webhook_at TIMESTAMP WITH TIME ZONE,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_payments_reference UNIQUE (payment_reference),
    CONSTRAINT fk_payments_order FOREIGN KEY (order_id) REFERENCES orders (id) ON DELETE RESTRICT,
    CONSTRAINT chk_payments_status CHECK (status IN ('INITIATED', 'PENDING', 'REQUIRES_RECONCILIATION', 'SUCCEEDED', 'FAILED', 'CANCELLED', 'REFUND_PENDING', 'REFUNDED', 'PARTIALLY_REFUNDED')),
    CONSTRAINT chk_payments_amounts CHECK (amount > 0 AND refunded_amount >= 0 AND refunded_amount <= amount)
);

CREATE UNIQUE INDEX uq_payments_provider_payment_id ON payments (provider, provider_payment_id);
CREATE INDEX idx_payments_order_status ON payments (order_id, status, created_at DESC);

CREATE TABLE payment_transactions (
    id UUID PRIMARY KEY,
    payment_id UUID NOT NULL,
    transaction_type VARCHAR(32) NOT NULL,
    status VARCHAR(32) NOT NULL,
    amount NUMERIC(12, 2) NOT NULL,
    currency VARCHAR(3) NOT NULL,
    external_reference VARCHAR(128),
    notes VARCHAR(255),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_payment_transactions_payment FOREIGN KEY (payment_id) REFERENCES payments (id) ON DELETE CASCADE
);

CREATE INDEX idx_payment_transactions_payment_time ON payment_transactions (payment_id, created_at DESC);

CREATE TABLE payment_webhook_events (
    id UUID PRIMARY KEY,
    provider VARCHAR(32) NOT NULL,
    provider_event_id VARCHAR(128) NOT NULL,
    event_type VARCHAR(64) NOT NULL,
    signature_verified BOOLEAN NOT NULL DEFAULT FALSE,
    payload TEXT NOT NULL,
    processed_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_payment_webhook_provider_event UNIQUE (provider, provider_event_id)
);

-- 5. Idempotency, Inbox & Outbox
CREATE TABLE idempotency_records (
    id UUID PRIMARY KEY,
    scope VARCHAR(64) NOT NULL,
    idempotency_key VARCHAR(128) NOT NULL,
    request_hash VARCHAR(64) NOT NULL,
    resource_id UUID,
    response_status INT NOT NULL,
    response_body TEXT NOT NULL,
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_idempotency_scope_key UNIQUE (scope, idempotency_key)
);

CREATE INDEX idx_idempotency_expiry ON idempotency_records (expires_at);

CREATE TABLE core_event_inbox (
    id UUID PRIMARY KEY,
    event_id VARCHAR(128) NOT NULL,
    event_type VARCHAR(100) NOT NULL,
    event_version INT NOT NULL DEFAULT 1,
    aggregate_id UUID,
    correlation_id VARCHAR(64),
    payload TEXT,
    processed_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_core_event_inbox_event_id UNIQUE (event_id)
);

CREATE INDEX idx_core_event_inbox_aggregate ON core_event_inbox (aggregate_id, processed_at DESC);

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
    CONSTRAINT chk_core_outbox_events_status CHECK (status IN ('PENDING', 'PUBLISHED', 'FAILED'))
);

CREATE INDEX idx_core_outbox_events_dispatch ON outbox_events (status, next_attempt_at, created_at);
