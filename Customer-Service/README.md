# Customer Service

Independently deployable microservice owning customer business records, concurrency-safe customer code generation (`CUST-XXXXX`), guest and account-linked customer lifecycles (including multi-customer account ownership), customer addresses with atomic default management and geographic bounding-box radius queries, and reliable RabbitMQ event synchronization.

## Architecture Overview

Built with Feature-First Hexagonal Architecture under `com.customer.main`:

- `features/customer`: Customer onboarding (guest & account-linked), sequence-backed code generation (`customer_code_seq`), projection-based paginated search, profile completion tracking, business status lifecycle, multi-customer `/me` selection, explicit account link/unlink workflows, and change history auditing.
- `features/address`: Multiple typed customer addresses, coordinate validation, parent-row pessimistic locking (`findByIdForUpdate`) preserving single default-address invariants and automatic default promotion on deletion/deactivation, L1/L2 address list caching, and DB-side bounding-box + Haversine nearby queries.
- `features/lifecycle`: Transactional outbox (`outbox_events`) + scheduled non-transactional RabbitMQ publisher (`CustomerOutboxPublisher`), and idempotent event inbox (`customer_event_inbox`) consuming Auth/User events across all linked customer records with out-of-order protection and DLQ routing.
- `infrastructure/*`: HS256 JWT validation, Redis token revocation checks, bounded Auth permission cache, L1 Caffeine + L2 Redis two-level cache with failure backoff, OpenFeign internal secret propagation, and trace ID MDC propagation.
- `shared/*`: Standardized `ApiResponse<T>` envelope, `ResponseFactory`, structured `ErrorCode` enum, and centralized `GlobalExceptionHandler`.

## API Endpoints

### Customer APIs (`/api/v1/customers`)
- `POST /api/v1/customers` — Create guest or account-linked customer (`customer:write` for guests/admin creation, or self-registration)
- `GET /api/v1/customers` — Paginated search filtering by `status`, `customerType`, `linked`, `search` (`customer:read`)
- `GET /api/v1/customers/me` — Retrieve primary or `?customerId=` selected customer owned by authenticated caller
- `GET /api/v1/customers/me/profiles` — List all customer profiles linked to the authenticated caller
- `GET /api/v1/customers/{customerId}` — Retrieve customer details (owner or `customer:read`)
- `GET /api/v1/customers/{customerId}/summary` — Cached customer summary (owner or `customer:read`)
- `GET /api/v1/customers/code/{customerCode}` — Retrieve customer by `CUST-XXXXX` (`customer:read`)
- `PUT /api/v1/customers/{customerId}` & `PATCH /api/v1/customers/{customerId}` — Update customer details with optimistic `@Version` check
- `PATCH /api/v1/customers/{customerId}/status` — Transition customer status (`customer:status:write`)
- `GET /api/v1/customers/{customerId}/history` — Paginated audit history (owner or `customer:read`)

### Account Linking (`/api/v1/customers/{customerId}/link-account`)
- `POST /api/v1/customers/{customerId}/link-account` — Link customer (including upgrading `GUEST`) to verified Auth account (`customer:link:write`)
- `DELETE /api/v1/customers/{customerId}/link-account` — Unlink Auth account and promote replacement primary customer if needed (`customer:link:write`)

### Address APIs (`/api/v1/customers/{customerId}/addresses` & `/me/addresses`)
- `POST /api/v1/customers/{customerId}/addresses`, `POST /api/v1/customers/me/addresses`
- `GET /api/v1/customers/{customerId}/addresses`, `GET /api/v1/customers/me/addresses`
- `GET /api/v1/customers/{customerId}/addresses/{addressId}`
- `PUT /api/v1/customers/{customerId}/addresses/{addressId}`, `PATCH /api/v1/customers/{customerId}/addresses/{addressId}`
- `DELETE /api/v1/customers/{customerId}/addresses/{addressId}`
- `PATCH /api/v1/customers/{customerId}/addresses/{addressId}/default`
- `GET /api/v1/customers/addresses/nearby` — Paged DB-side bounding-box + Haversine spatial query (`customer:address:read`)

## Running Tests

```powershell
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-22'
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
cd Customer-Service
mvn -o "-Daether.syncContext.named.factory=rwlock-local" test
```
