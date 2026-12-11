# Core Service

Independently deployable microservice owning the service catalog, pricing rules & snapshots, service requests, bookings, orders lifecycle, deterministic provider assignment, payment workflow orchestration, and transactional RabbitMQ events for the Kaamio platform.

## Architecture Overview

Implemented using Feature-First Hexagonal Architecture (`com.core.main`, port `8083`):

- `features/catalog`: Service categories, service offerings, BigDecimal server-side `PricingCalculator` supporting `FIXED`, `HOURLY`, `QUANTITY_BASED`, and `CUSTOM_QUOTE`, pricing rule version history (`service_pricing_history`), calculation audit log & quote preview (`pricing_calculations`), L1/L2 catalog caching, and immutable pricing snapshots copied to orders at booking creation.
- `features/order`: Service requests (`DRAFT -> SUBMITTED -> CONVERTED/CANCELLED`), bookings (`REQUESTED -> CONFIRMED -> CANCELLED/EXPIRED/COMPLETED/FAILED`), overlapping customer window prevention, scheduled booking expiry sweepers, orders & `order_items` management, lifecycle transitions (`OrderStateTransitionPolicy`), audit history (`order_status_history`), and `Idempotency-Key` protection.
- `features/assignment`: Provider capability & availability registry (`EMPLOYEE` & `CONTRACTOR`), location-based provider discovery (`GET /api/v1/providers/discover`), single-query SQL candidate filtering (capability + capacity + bounding-box Haversine distance + overlapping time-slot exclusion), deterministic scoring with UUID tie-breaker (`ProviderScoringPolicy`), pessimistic row locking on capacity counters, and reassignment/acceptance/rejection workflows.
- `features/payment`: Provider-independent `PaymentGatewayPort`, Resilience4j-protected `HttpPaymentGatewayAdapter` + dev `SandboxPaymentGatewayAdapter`, paginated payment queries (`GET /api/v1/payments`), constant-time HMAC-SHA256 webhook verification (`WebhookSignatureVerifier`), idempotent webhook deduplication, out-of-order transition guard, timeout reconciliation (`REQUIRES_RECONCILIATION`) + scheduled reconciliation sweeper, and idempotent partial/full refunds.
- `features/lifecycle`: Transactional `outbox_events` dispatcher (`CoreOutboxPublisher` running RabbitMQ network sends outside DB transactions) and idempotent `core_event_inbox` consumer syncing upstream Auth/Employee/Customer events.

## Order State Machine

```
DRAFT ──► REQUESTED ──► CONFIRMED ──► ASSIGNED ──► IN_PROGRESS ──► COMPLETED
  │          │             │            │   ▲  │          │
  │          ├──► CANCELLED / REJECTED / EXPIRED / FAILED │
  └───────────────────────────────────────────────────────┘
```

## API Endpoints

- **Catalog & Pricing**: `/api/v1/service-categories`, `/api/v1/services`, `/api/v1/services/{serviceId}`, `/api/v1/services/{serviceId}/status`, `/api/v1/services/{serviceId}/pricing`, `/api/v1/services/{serviceId}/pricing/history`, `/api/v1/services/{serviceId}/pricing/calculate`, `/api/v1/services/{serviceId}/pricing/calculations`
- **Service Requests**: `/api/v1/service-requests`, `/api/v1/service-requests/{requestId}`, `/api/v1/service-requests/{requestId}/submit`
- **Bookings & Orders**: `/api/v1/bookings`, `/api/v1/bookings/{bookingId}`, `/api/v1/bookings/{bookingId}/confirm`, `/api/v1/bookings/{bookingId}/cancel`, `/api/v1/bookings/expire-overdue`, `/api/v1/orders`, `/api/v1/orders/{orderId}`, `/api/v1/orders/{orderId}/items`, `/api/v1/orders/{orderId}/items/{itemId}`, `/api/v1/orders/{orderId}/history`, `/api/v1/orders/{orderId}/start`, `/api/v1/orders/{orderId}/complete`, `/api/v1/orders/{orderId}/reject`
- **Provider Availability & Assignment**: `/api/v1/providers/discover`, `/api/v1/providers/{providerId}/availability`, `/api/v1/orders/{orderId}/assign`, `/api/v1/orders/{orderId}/reassign`, `/api/v1/orders/{orderId}/assignments`, `/api/v1/orders/{orderId}/assignments/{assignmentId}/respond`
- **Payments & Webhooks**: `/api/v1/payments`, `/api/v1/payments/initiate`, `/api/v1/payments/{paymentId}`, `/api/v1/payments/{paymentId}/reconcile`, `/api/v1/payments/{paymentId}/cancel`, `/api/v1/payments/{paymentId}/refund`, `/api/v1/payments/webhooks/{provider}`

## Running Tests

```powershell
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-22'
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
cd Core-Service
mvn -o "-Daether.syncContext.named.factory=rwlock-local" test
```
