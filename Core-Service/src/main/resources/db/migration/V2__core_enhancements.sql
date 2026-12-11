-- V2: Pricing Rule History, Calculation Audit Log, Order Items & Lifecycle Scan Indexes

CREATE TABLE service_pricing_history (
    id UUID PRIMARY KEY,
    service_id UUID NOT NULL,
    pricing_version INT NOT NULL,
    pricing_model VARCHAR(32) NOT NULL,
    currency VARCHAR(3) NOT NULL,
    base_price NUMERIC(12, 2) NOT NULL,
    unit_price NUMERIC(12, 2) NOT NULL,
    min_price NUMERIC(12, 2) NOT NULL,
    max_price NUMERIC(12, 2) NOT NULL,
    tax_rate_percent NUMERIC(5, 2) NOT NULL,
    platform_fee_percent NUMERIC(5, 2) NOT NULL,
    min_quantity INT NOT NULL,
    max_quantity INT NOT NULL,
    change_reason VARCHAR(255),
    changed_by UUID,
    effective_from TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_sph_service_version UNIQUE (service_id, pricing_version),
    CONSTRAINT fk_sph_service FOREIGN KEY (service_id) REFERENCES service_offerings (id) ON DELETE CASCADE,
    CONSTRAINT chk_sph_pricing_model CHECK (pricing_model IN ('FIXED', 'HOURLY', 'QUANTITY_BASED', 'CUSTOM_QUOTE'))
);

CREATE INDEX idx_sph_service_version ON service_pricing_history (service_id, pricing_version DESC);

CREATE TABLE pricing_calculations (
    id UUID PRIMARY KEY,
    service_id UUID NOT NULL,
    pricing_version INT NOT NULL,
    pricing_model VARCHAR(32) NOT NULL,
    reference_type VARCHAR(32) NOT NULL,
    reference_id UUID,
    customer_id UUID,
    currency VARCHAR(3) NOT NULL,
    quantity NUMERIC(10, 2) NOT NULL,
    proposed_quote_amount NUMERIC(12, 2),
    base_price NUMERIC(12, 2) NOT NULL,
    unit_price NUMERIC(12, 2) NOT NULL,
    subtotal_amount NUMERIC(12, 2) NOT NULL,
    platform_fee_amount NUMERIC(12, 2) NOT NULL,
    tax_amount NUMERIC(12, 2) NOT NULL,
    total_amount NUMERIC(12, 2) NOT NULL,
    calculated_by UUID,
    calculated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_pc_service FOREIGN KEY (service_id) REFERENCES service_offerings (id) ON DELETE CASCADE,
    CONSTRAINT chk_pc_reference_type CHECK (reference_type IN ('QUOTE_PREVIEW', 'SERVICE_REQUEST', 'ORDER', 'ORDER_ITEM')),
    CONSTRAINT chk_pc_amounts CHECK (subtotal_amount >= 0 AND platform_fee_amount >= 0 AND tax_amount >= 0 AND total_amount >= 0)
);

CREATE INDEX idx_pc_service_time ON pricing_calculations (service_id, calculated_at DESC);
CREATE INDEX idx_pc_reference ON pricing_calculations (reference_type, reference_id, calculated_at DESC);

CREATE TABLE order_items (
    id UUID PRIMARY KEY,
    order_id UUID NOT NULL,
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
    notes VARCHAR(500),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_order_items_order FOREIGN KEY (order_id) REFERENCES orders (id) ON DELETE CASCADE,
    CONSTRAINT fk_order_items_service FOREIGN KEY (service_id) REFERENCES service_offerings (id) ON DELETE RESTRICT,
    CONSTRAINT chk_order_items_qty_totals CHECK (quantity > 0 AND subtotal_amount >= 0 AND platform_fee_amount >= 0 AND tax_amount >= 0 AND total_amount >= 0)
);

CREATE INDEX idx_order_items_order ON order_items (order_id, created_at ASC);

CREATE INDEX idx_bookings_customer_overlap ON bookings (customer_id, status, scheduled_start_at, scheduled_end_at);
CREATE INDEX idx_bookings_expiry_scan ON bookings (status, expires_at);
CREATE INDEX idx_payments_reconcile_scan ON payments (status, updated_at);
