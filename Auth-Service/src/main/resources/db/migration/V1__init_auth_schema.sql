-- V1: Initial Auth Service Schema (Users, RBAC Roles/Permissions, Refresh Tokens, Verification Tokens, Transactional Outbox)

CREATE TABLE auth_users (
    id UUID PRIMARY KEY,
    email VARCHAR(255) NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    status VARCHAR(32) NOT NULL,
    email_verified BOOLEAN NOT NULL DEFAULT FALSE,
    email_verified_at TIMESTAMPTZ,
    failed_login_attempts INT NOT NULL DEFAULT 0,
    locked_until TIMESTAMPTZ,
    last_login_at TIMESTAMPTZ,
    password_changed_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    status_reason VARCHAR(255),
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_auth_users_email UNIQUE (email),
    CONSTRAINT chk_auth_users_status CHECK (status IN ('PENDING_VERIFICATION', 'ACTIVE', 'SUSPENDED', 'DEACTIVATED'))
);

CREATE INDEX idx_auth_users_status ON auth_users (status);

CREATE TABLE roles (
    id UUID PRIMARY KEY,
    name VARCHAR(64) NOT NULL,
    description VARCHAR(255),
    system_role BOOLEAN NOT NULL DEFAULT FALSE,
    hierarchy_level INT NOT NULL DEFAULT 10,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_roles_name UNIQUE (name),
    CONSTRAINT chk_roles_hierarchy CHECK (hierarchy_level >= 0 AND hierarchy_level <= 1000)
);

CREATE TABLE permissions (
    id UUID PRIMARY KEY,
    code VARCHAR(100) NOT NULL,
    resource VARCHAR(64) NOT NULL,
    action VARCHAR(64) NOT NULL,
    description VARCHAR(255),
    system_permission BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_permissions_code UNIQUE (code),
    CONSTRAINT uq_permissions_resource_action UNIQUE (resource, action)
);

CREATE TABLE role_permissions (
    role_id UUID NOT NULL,
    permission_id UUID NOT NULL,
    assigned_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (role_id, permission_id),
    CONSTRAINT fk_role_permissions_role FOREIGN KEY (role_id) REFERENCES roles (id) ON DELETE CASCADE,
    CONSTRAINT fk_role_permissions_permission FOREIGN KEY (permission_id) REFERENCES permissions (id) ON DELETE CASCADE
);

CREATE INDEX idx_role_permissions_permission_id ON role_permissions (permission_id);

CREATE TABLE user_roles (
    user_id UUID NOT NULL,
    role_id UUID NOT NULL,
    assigned_by UUID,
    assigned_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (user_id, role_id),
    CONSTRAINT fk_user_roles_user FOREIGN KEY (user_id) REFERENCES auth_users (id) ON DELETE CASCADE,
    CONSTRAINT fk_user_roles_role FOREIGN KEY (role_id) REFERENCES roles (id) ON DELETE RESTRICT
);

CREATE INDEX idx_user_roles_role_id ON user_roles (role_id);

CREATE TABLE refresh_tokens (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL,
    family_id UUID NOT NULL,
    token_hash VARCHAR(64) NOT NULL,
    replaced_by_token_hash VARCHAR(64),
    expires_at TIMESTAMPTZ NOT NULL,
    revoked_at TIMESTAMPTZ,
    revocation_reason VARCHAR(64),
    created_ip VARCHAR(64),
    user_agent VARCHAR(255),
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_refresh_tokens_hash UNIQUE (token_hash),
    CONSTRAINT fk_refresh_tokens_user FOREIGN KEY (user_id) REFERENCES auth_users (id) ON DELETE CASCADE
);

CREATE INDEX idx_refresh_tokens_user_active ON refresh_tokens (user_id, revoked_at, expires_at);
CREATE INDEX idx_refresh_tokens_family ON refresh_tokens (family_id);
CREATE INDEX idx_refresh_tokens_expires_at ON refresh_tokens (expires_at);

CREATE TABLE verification_tokens (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL,
    token_hash VARCHAR(64) NOT NULL,
    token_type VARCHAR(32) NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    consumed_at TIMESTAMPTZ,
    invalidated_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_verification_tokens_hash UNIQUE (token_hash),
    CONSTRAINT fk_verification_tokens_user FOREIGN KEY (user_id) REFERENCES auth_users (id) ON DELETE CASCADE,
    CONSTRAINT chk_verification_tokens_type CHECK (token_type IN ('EMAIL_VERIFICATION', 'PASSWORD_RESET'))
);

CREATE INDEX idx_verification_tokens_user_type ON verification_tokens (user_id, token_type, consumed_at, invalidated_at);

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
    next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    published_at TIMESTAMPTZ,
    last_error VARCHAR(500),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_outbox_events_status CHECK (status IN ('PENDING', 'PUBLISHED', 'FAILED'))
);

CREATE INDEX idx_outbox_events_dispatch ON outbox_events (status, next_attempt_at, created_at);

-- Seed system roles
INSERT INTO roles (id, name, description, system_role, hierarchy_level) VALUES
    ('10000000-0000-0000-0000-000000000001', 'ROLE_CUSTOMER', 'Default customer account role', TRUE, 10),
    ('10000000-0000-0000-0000-000000000002', 'ROLE_EMPLOYEE', 'Platform service employee role', TRUE, 20),
    ('10000000-0000-0000-0000-000000000003', 'ROLE_ADMIN', 'Administrative operator role', TRUE, 80),
    ('10000000-0000-0000-0000-000000000004', 'ROLE_SUPER_ADMIN', 'Unrestricted platform super administrator', TRUE, 100);

-- Seed core Auth RBAC & Account Lifecycle permissions
INSERT INTO permissions (id, code, resource, action, description, system_permission) VALUES
    ('20000000-0000-0000-0000-000000000001', 'auth:role:read', 'role', 'read', 'Read roles and role permissions', TRUE),
    ('20000000-0000-0000-0000-000000000002', 'auth:role:write', 'role', 'write', 'Create, update, and delete roles', TRUE),
    ('20000000-0000-0000-0000-000000000003', 'auth:permission:read', 'permission', 'read', 'Read permissions catalog', TRUE),
    ('20000000-0000-0000-0000-000000000004', 'auth:permission:write', 'permission', 'write', 'Create, update, and delete permissions', TRUE),
    ('20000000-0000-0000-0000-000000000005', 'auth:user-role:assign', 'user-role', 'assign', 'Assign and revoke user roles', TRUE),
    ('20000000-0000-0000-0000-000000000006', 'auth:permission:evaluate', 'permission', 'evaluate', 'Evaluate user permissions', TRUE),
    ('20000000-0000-0000-0000-000000000007', 'auth:account:read', 'account', 'read', 'Read account status and details', TRUE),
    ('20000000-0000-0000-0000-000000000008', 'auth:account:activate', 'account', 'activate', 'Activate accounts', TRUE),
    ('20000000-0000-0000-0000-000000000009', 'auth:account:suspend', 'account', 'suspend', 'Suspend accounts', TRUE),
    ('20000000-0000-0000-0000-000000000010', 'auth:account:deactivate', 'account', 'deactivate', 'Deactivate accounts', TRUE),
    ('20000000-0000-0000-0000-000000000011', 'auth:self:manage', 'self', 'manage', 'Manage own authentication session and password', TRUE);

-- Map default permissions to roles
INSERT INTO role_permissions (role_id, permission_id) VALUES
    -- ROLE_CUSTOMER
    ('10000000-0000-0000-0000-000000000001', '20000000-0000-0000-0000-000000000011'),
    -- ROLE_EMPLOYEE
    ('10000000-0000-0000-0000-000000000002', '20000000-0000-0000-0000-000000000011'),
    -- ROLE_ADMIN
    ('10000000-0000-0000-0000-000000000003', '20000000-0000-0000-0000-000000000001'),
    ('10000000-0000-0000-0000-000000000003', '20000000-0000-0000-0000-000000000002'),
    ('10000000-0000-0000-0000-000000000003', '20000000-0000-0000-0000-000000000003'),
    ('10000000-0000-0000-0000-000000000003', '20000000-0000-0000-0000-000000000005'),
    ('10000000-0000-0000-0000-000000000003', '20000000-0000-0000-0000-000000000006'),
    ('10000000-0000-0000-0000-000000000003', '20000000-0000-0000-0000-000000000007'),
    ('10000000-0000-0000-0000-000000000003', '20000000-0000-0000-0000-000000000008'),
    ('10000000-0000-0000-0000-000000000003', '20000000-0000-0000-0000-000000000009'),
    ('10000000-0000-0000-0000-000000000003', '20000000-0000-0000-0000-000000000010'),
    ('10000000-0000-0000-0000-000000000003', '20000000-0000-0000-0000-000000000011'),
    -- ROLE_SUPER_ADMIN (all permissions)
    ('10000000-0000-0000-0000-000000000004', '20000000-0000-0000-0000-000000000001'),
    ('10000000-0000-0000-0000-000000000004', '20000000-0000-0000-0000-000000000002'),
    ('10000000-0000-0000-0000-000000000004', '20000000-0000-0000-0000-000000000003'),
    ('10000000-0000-0000-0000-000000000004', '20000000-0000-0000-0000-000000000004'),
    ('10000000-0000-0000-0000-000000000004', '20000000-0000-0000-0000-000000000005'),
    ('10000000-0000-0000-0000-000000000004', '20000000-0000-0000-0000-000000000006'),
    ('10000000-0000-0000-0000-000000000004', '20000000-0000-0000-0000-000000000007'),
    ('10000000-0000-0000-0000-000000000004', '20000000-0000-0000-0000-000000000008'),
    ('10000000-0000-0000-0000-000000000004', '20000000-0000-0000-0000-000000000009'),
    ('10000000-0000-0000-0000-000000000004', '20000000-0000-0000-0000-000000000010'),
    ('10000000-0000-0000-0000-000000000004', '20000000-0000-0000-0000-000000000011');
