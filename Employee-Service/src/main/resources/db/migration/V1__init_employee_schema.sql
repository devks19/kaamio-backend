-- V1: Initial Employee Service Schema (Departments, Designations, Employees, History, Documents, Inbox, Outbox)

CREATE SEQUENCE employee_code_seq START WITH 1 INCREMENT BY 1;

CREATE TABLE departments (
    id UUID PRIMARY KEY,
    code VARCHAR(32) NOT NULL,
    name VARCHAR(120) NOT NULL,
    description VARCHAR(255),
    active BOOLEAN NOT NULL DEFAULT TRUE,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_departments_code UNIQUE (code),
    CONSTRAINT uq_departments_name UNIQUE (name)
);

CREATE TABLE designations (
    id UUID PRIMARY KEY,
    code VARCHAR(32) NOT NULL,
    title VARCHAR(120) NOT NULL,
    grade_level INT NOT NULL DEFAULT 1,
    description VARCHAR(255),
    active BOOLEAN NOT NULL DEFAULT TRUE,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_designations_code UNIQUE (code),
    CONSTRAINT uq_designations_title UNIQUE (title),
    CONSTRAINT chk_designations_grade CHECK (grade_level >= 1 AND grade_level <= 100)
);

CREATE TABLE employees (
    id UUID PRIMARY KEY,
    auth_user_id UUID NOT NULL,
    user_profile_id UUID,
    employee_code VARCHAR(32) NOT NULL,
    work_email VARCHAR(255) NOT NULL,
    full_name VARCHAR(160) NOT NULL,
    job_title VARCHAR(120),
    department_id UUID,
    designation_id UUID,
    manager_id UUID,
    employment_type VARCHAR(32) NOT NULL,
    employment_status VARCHAR(32) NOT NULL,
    account_status VARCHAR(32) NOT NULL,
    joining_date DATE NOT NULL,
    termination_date DATE,
    work_location VARCHAR(120),
    last_auth_event_at TIMESTAMP WITH TIME ZONE,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_employees_auth_user_id UNIQUE (auth_user_id),
    CONSTRAINT uq_employees_code UNIQUE (employee_code),
    CONSTRAINT uq_employees_work_email UNIQUE (work_email),
    CONSTRAINT fk_employees_department FOREIGN KEY (department_id) REFERENCES departments (id) ON DELETE RESTRICT,
    CONSTRAINT fk_employees_designation FOREIGN KEY (designation_id) REFERENCES designations (id) ON DELETE RESTRICT,
    CONSTRAINT fk_employees_manager FOREIGN KEY (manager_id) REFERENCES employees (id) ON DELETE RESTRICT,
    CONSTRAINT chk_employees_not_self_manager CHECK (manager_id IS NULL OR manager_id <> id),
    CONSTRAINT chk_employees_type CHECK (employment_type IN ('FULL_TIME', 'PART_TIME', 'CONTRACT', 'INTERN', 'FREELANCE')),
    CONSTRAINT chk_employees_status CHECK (employment_status IN ('ONBOARDING', 'ACTIVE', 'ON_LEAVE', 'SUSPENDED', 'TERMINATED', 'RESIGNED')),
    CONSTRAINT chk_employees_account_status CHECK (account_status IN ('PENDING_VERIFICATION', 'ACTIVE', 'SUSPENDED', 'DEACTIVATED', 'DELETED'))
);

CREATE INDEX idx_employees_status_dept ON employees (employment_status, department_id, created_at DESC);
CREATE INDEX idx_employees_manager_id ON employees (manager_id);
CREATE INDEX idx_employees_designation_id ON employees (designation_id);
CREATE INDEX idx_employees_full_name ON employees (full_name);

CREATE TABLE employment_history (
    id UUID PRIMARY KEY,
    employee_id UUID NOT NULL,
    action VARCHAR(48) NOT NULL,
    previous_value VARCHAR(255),
    new_value VARCHAR(255),
    reason VARCHAR(255),
    changed_by UUID,
    changed_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_employment_history_employee FOREIGN KEY (employee_id) REFERENCES employees (id) ON DELETE CASCADE
);

CREATE INDEX idx_employment_history_employee_time ON employment_history (employee_id, changed_at DESC);

CREATE TABLE employee_documents (
    id UUID PRIMARY KEY,
    employee_id UUID NOT NULL,
    category VARCHAR(48) NOT NULL,
    status VARCHAR(32) NOT NULL,
    object_key VARCHAR(512) NOT NULL,
    original_file_name VARCHAR(255) NOT NULL,
    content_type VARCHAR(128) NOT NULL,
    file_size_bytes BIGINT NOT NULL,
    checksum_sha256 VARCHAR(64),
    uploaded_by UUID NOT NULL,
    upload_expires_at TIMESTAMP WITH TIME ZONE,
    verified BOOLEAN NOT NULL DEFAULT FALSE,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_employee_documents_object_key UNIQUE (object_key),
    CONSTRAINT fk_employee_documents_employee FOREIGN KEY (employee_id) REFERENCES employees (id) ON DELETE CASCADE,
    CONSTRAINT chk_employee_documents_category CHECK (category IN ('PROFILE_PHOTO', 'IDENTITY_DOCUMENT', 'EDUCATIONAL_CERTIFICATE', 'EMPLOYMENT_DOCUMENT', 'OTHER')),
    CONSTRAINT chk_employee_documents_status CHECK (status IN ('PENDING_UPLOAD', 'ACTIVE', 'REPLACED', 'DELETED')),
    CONSTRAINT chk_employee_documents_size CHECK (file_size_bytes > 0)
);

CREATE INDEX idx_employee_documents_emp_cat_status ON employee_documents (employee_id, category, status);
CREATE INDEX idx_employee_documents_pending_expiry ON employee_documents (status, upload_expires_at);

CREATE TABLE employee_event_inbox (
    id UUID PRIMARY KEY,
    event_id VARCHAR(128) NOT NULL,
    event_type VARCHAR(100) NOT NULL,
    event_version INT NOT NULL DEFAULT 1,
    aggregate_id UUID,
    correlation_id VARCHAR(64),
    payload TEXT,
    processed_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_employee_event_inbox_event_id UNIQUE (event_id)
);

CREATE INDEX idx_employee_event_inbox_aggregate ON employee_event_inbox (aggregate_id, processed_at DESC);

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
    CONSTRAINT chk_employee_outbox_events_status CHECK (status IN ('PENDING', 'PUBLISHED', 'FAILED'))
);

CREATE INDEX idx_employee_outbox_events_dispatch ON outbox_events (status, next_attempt_at, created_at);
