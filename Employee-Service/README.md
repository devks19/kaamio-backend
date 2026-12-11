# Employee Service

Independently deployable microservice owning employee records, concurrency-safe employee code generation (`EMP-XXXX`), organizational structure (departments, designations, reporting hierarchy), document metadata + S3 presigned URL workflows, and idempotent cross-service lifecycle messaging for the Kaamio platform.

## Architecture Overview

Follows Feature-First Hexagonal Architecture under `com.employee.main`:

- `features/organization`: Department and Designation management with L1/L2 catalog caching and referential deletion protection (`DEPARTMENT_IN_USE`, `DESIGNATION_IN_USE`).
- `features/employee`: Employee onboarding, sequence-backed `employee_code` generation (`employee_code_seq`), projection-based paginated search, employment status state machine, history auditing, and deterministic ordered-lock manager reassignment with recursive SQL CTE hierarchy checks.
- `features/document`: Document category/extension/MIME validation, `PENDING_UPLOAD` -> S3 `HeadObject` verification -> `ACTIVE` confirmation, replacement, authorization-gated download presigning, deletion, and scheduled orphan cleanup.
- `features/lifecycle`: Transactional outbox (`outbox_events`) + scheduled non-transactional RabbitMQ dispatcher (`EmployeeOutboxPublisher`), and idempotent inbox (`employee_event_inbox`) consumer (`EmployeeEventsRabbitConsumer`) with out-of-order timestamp protection and DLQ routing.
- `infrastructure/*`: HS256 JWT validation, shared Redis token revocation checks, bounded Auth permission cache, L1 Caffeine + L2 Redis two-level cache with failure backoff, AWS S3 (`S3Client`/`S3Presigner`) & local stub adapter, OpenFeign internal secret propagation, and trace ID MDC filter.
- `shared/*`: Standardized `ApiResponse<T>` envelope, `ResponseFactory`, structured `ErrorCode` enum, and centralized `GlobalExceptionHandler`.

## API Endpoints

### Employees (`/api/v1/employees`)
- `POST /api/v1/employees` — Onboard employee & generate sequence code (`employee:write`)
- `GET /api/v1/employees` — Paginated search by `status`, `departmentId`, `designationId`, `employmentType`, `search` (`employee:read`)
- `GET /api/v1/employees/me` — Retrieve authenticated caller's own employee record
- `GET /api/v1/employees/{employeeId}` — Retrieve employee details (owner or `employee:read`)
- `GET /api/v1/employees/{employeeId}/summary` — Cached employee summary (owner or `employee:read`)
- `GET /api/v1/employees/code/{employeeCode}` — Retrieve employee by `EMP-XXXX` (`employee:read`)
- `PUT /api/v1/employees/{employeeId}` — Full update (`employee:write`)
- `PATCH /api/v1/employees/{employeeId}` — Partial update (`employee:write`)
- `PATCH /api/v1/employees/{employeeId}/status` — Transition employment status & record history (`employee:status:write`)
- `GET /api/v1/employees/{employeeId}/history` — Paginated employment change audit trail (owner or `employee:read`)

### Organizational Catalog & Assignments
- `GET /api/v1/departments`, `GET /api/v1/departments/{departmentId}` (`department:read`)
- `POST /api/v1/departments`, `PUT /api/v1/departments/{departmentId}`, `DELETE /api/v1/departments/{departmentId}` (`department:write`)
- `GET /api/v1/designations`, `GET /api/v1/designations/{designationId}` (`designation:read`)
- `POST /api/v1/designations`, `PUT /api/v1/designations/{designationId}`, `DELETE /api/v1/designations/{designationId}` (`designation:write`)
- `PUT /api/v1/employees/{employeeId}/department` (`employee:write`)
- `PUT /api/v1/employees/{employeeId}/designation` (`employee:write`)
- `PUT /api/v1/employees/{employeeId}/manager` (`employee:write`)
- `GET /api/v1/employees/{employeeId}/hierarchy` — Management chain + direct reports + subtree reports via recursive CTE (owner or `employee:read`)

### Documents (`/api/v1/employees/{employeeId}/documents`)
- `POST /api/v1/employees/{employeeId}/documents/upload-url` — Validate file & issue presigned PUT URL (owner or `employee:document:write`)
- `POST /api/v1/employees/{employeeId}/documents` — Verify storage `HeadObject`, optionally replace existing doc, confirm `ACTIVE` (owner or `employee:document:write`)
- `GET /api/v1/employees/{employeeId}/documents` — List active documents filtered by sensitivity clearance (owner or `employee:document:read` / `employee:document:sensitive:read`)
- `GET /api/v1/employees/{employeeId}/documents/{documentId}/download-url` — Issue short-lived presigned GET URL (`employee:document:sensitive:read` or owner required for sensitive categories)
- `DELETE /api/v1/employees/{employeeId}/documents/{documentId}` — Soft-delete metadata & purge object from storage (owner or `employee:document:write`)

## Database Schema & Migrations

Managed by Flyway (`src/main/resources/db/migration/V1__init_employee_schema.sql`):
- `employee_code_seq`: PostgreSQL sequence driving concurrent collision-free `EMP-XXXX` generation
- `departments`, `designations`
- `employees` (unique `auth_user_id`, `employee_code`, `work_email`; optimistic `@Version`; self-manager check constraint; strict status/type/account constraints)
- `employment_history`
- `employee_documents` (S3 object keys only, status/category constraints, pending expiry cleanup index)
- `employee_event_inbox` (unique `event_id` deduplication)
- `outbox_events` (transactional event queue)

## Running Tests

```powershell
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-22'
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
cd Employee-Service
mvn -o "-Daether.syncContext.named.factory=rwlock-local" test
```
