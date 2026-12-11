# User-Service

Independently deployable user profile, contact, preference, and lifecycle microservice built with Java 21, Spring Boot 4.1.2, Spring Security, Spring Data JPA, Flyway, PostgreSQL, Redis + Caffeine caching, OpenFeign, and RabbitMQ.

## Architecture (Feature-First Hexagonal)

```
src/main/java/com/user/main/
├── UserServiceApplication.java
├── features/
│   ├── profile/
│   │   ├── api/controller/           # UserProfileController
│   │   ├── api/dto/{request,response}/
│   │   ├── application/port/out/     # AuthAccountClientPort
│   │   ├── application/service/      # UserProfileService
│   │   ├── domain/{enums,service}/   # AccountLifecycleState, ProfileStatus, ProfileVisibility, ProfileCompletionEvaluator
│   │   └── infrastructure/{client,persistence}/
│   ├── contact/
│   │   ├── api/controller/           # UserContactController
│   │   ├── api/dto/{request,response}/
│   │   ├── application/service/      # UserContactService, UserPreferencesService
│   │   ├── domain/enums/             # ContactChannel, DigestFrequency
│   │   └── infrastructure/persistence/
│   └── lifecycle/
│       ├── application/service/      # AuthLifecycleEventHandlerService, UserOutboxService
│       └── infrastructure/{messaging,persistence}/
├── infrastructure/
│   ├── cache/                        # RedisFallbackGuard, TwoLevelCacheService
│   ├── config/                       # AuthSecurityProperties, UserProperties, ClockConfig, FeignConfig, RabbitMqConfig, SecurityConfig
│   ├── observability/                # TraceIdFilter
│   └── security/                     # JwtTokenService, JwtAuthenticationFilter, InternalServiceAuthFilter, AuthzSnapshotService, SecurityAccessEvaluator, TokenRevocationCheckService, RestSecurityExceptionHandler
└── shared/
    ├── constants/                    # CacheConstants, MessagingConstants, SecurityConstants
    ├── exception/                    # ErrorCode, BaseUserException hierarchy, GlobalExceptionHandler
    └── response/                     # ApiResponse, ApiMetadata, PaginationMetadata, ResponseFactory
```

## Database Schema (`V1__init_user_schema.sql`)

- `user_profiles`: Internal UUID PK `id`, unique external `auth_user_id` UUID (Auth Service reference, never exposed as internal DB ID in responses), `primary_email`, personal profile fields, synced `account_status` + `email_verified`, `profile_status`, `profile_completed`, `completion_percentage`, `visibility`, `last_auth_event_at`, `@Version`.
- `user_contacts`: 1:1 with `user_profiles` (`ON DELETE CASCADE`), `primary_phone`, `secondary_email`, `secondary_phone`, `preferred_contact_channel`, address fields, `@Version`.
- `user_preferences`: 1:1 with `user_profiles` (`ON DELETE CASCADE`), `preferred_language`, `timezone`, `currency_code`, notification toggles, `digest_frequency`, `show_email_publicly`, `show_phone_publicly`, `@Version`.
- `user_event_inbox`: Unique `event_id` deduplication table guaranteeing idempotent event consumption.
- `outbox_events`: Transactional outbox for `UserProfileCreated`, `UserProfileUpdated`, `UserProfileActivated`, and `UserProfileDeactivated` events.

## Auth Service & Messaging Integration

- **JWT & Internal Auth**: Validates HS256 JWTs issued by Auth Service (`JwtTokenService`), checks Redis token blacklists (`auth:token:blacklist:*`), and supports internal service calls (`X-Internal-Service-Secret`).
- **RBAC Permission Evaluation**: `AuthServiceFeignClient` calls Auth Service `/api/v1/rbac/permissions/evaluate` and `/api/v1/accounts/{userId}` with failure backoff and cached two-level `user:authz:v1:{userId}` snapshots.
- **RabbitMQ Consumer** (`kaamio.auth.events`): Consumes `AccountRegistered`, `AccountStatusChanged`, `AccountActivated`, `AccountSuspended`, `AccountDeactivated`, `AccountDeleted`, and `UserPermissionsInvalidated` with DLQ routing (`kaamio.user.events.dlx`), duplicate protection, and out-of-order reconciliation.

## API Endpoints

- `POST /api/v1/users` — Create profile for authenticated user (`201 Created`, `409` on duplicate).
- `GET /api/v1/users/me` — Retrieve authenticated user's profile (cached `user:profile:v1:{userId}`).
- `PUT /api/v1/users/me`, `PATCH /api/v1/users/me` — Full / partial profile update with optimistic version check.
- `DELETE /api/v1/users/me` — Deactivate own profile (`204 No Content`).
- `GET /api/v1/users/me/contact`, `PUT /api/v1/users/me/contact` — Retrieve/update own contact info.
- `GET /api/v1/users/me/preferences`, `PUT /api/v1/users/me/preferences`, `PATCH /api/v1/users/me/preferences` — Retrieve/update preferences (cached `user:prefs:v1:{userId}`).
- `GET /api/v1/users/{userId}` — Retrieve profile (owner, admin `user:profile:read`, or `INTERNAL_SERVICE`).
- `GET /api/v1/users/{userId}/public` — Visibility- and preference-aware public view.
- `GET /api/v1/users` — Admin paginated & DB-filtered summary listing (`user:profile:read`).
- `POST /api/v1/users/{userId}/activate`, `POST /api/v1/users/{userId}/deactivate` — Admin profile lifecycle (`user:profile:write`).
