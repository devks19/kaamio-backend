# Auth-Service

Production-grade authentication, RBAC authorization, and account lifecycle microservice built with Java 21, Spring Boot 4.1.2, Spring Security, Spring Data JPA, Flyway, PostgreSQL, Redis + Caffeine two-level caching, and RabbitMQ Transactional Outbox.

## Architecture (Feature-First Hexagonal)

```
src/main/java/com/auth/main/
├── AuthServiceApplication.java
├── features/
│   ├── authentication/
│   │   ├── api/controller/           # AuthController
│   │   ├── api/dto/{request,response}/
│   │   ├── application/port/out/     # UserRoleAssignmentPort, VerificationDispatchPort
│   │   ├── application/service/      # AuthenticationApplicationService, SecurityAuditTransactionHelper
│   │   ├── domain/{enums,service}/   # AccountStatus, TokenRevocationReason, PasswordPolicyValidator
│   │   └── infrastructure/persistence/{entity,repository}/
│   ├── rbac/
│   │   ├── api/controller/           # RoleController, PermissionController, UserRoleController
│   │   ├── api/dto/{request,response}/
│   │   ├── application/service/      # RoleManagementService, PermissionManagementService, UserRoleService, PermissionEvaluationService
│   │   ├── domain/policy/            # PrivilegeEscalationPolicy
│   │   └── infrastructure/persistence/{entity,repository}/
│   └── lifecycle/
│       ├── api/controller/           # VerificationController, AccountLifecycleController
│       ├── api/dto/{request,response}/
│       ├── application/port/out/     # NotificationDispatchPort
│       ├── application/service/      # AccountLifecycleService, VerificationTokenService, TokenCleanupScheduler
│       ├── domain/enums/             # VerificationTokenType
│       └── infrastructure/{messaging,persistence}/
├── infrastructure/
│   ├── cache/                        # TwoLevelCacheService, RateLimiterService, RedisFallbackGuard
│   ├── config/                       # AuthProperties, ClockConfig, RabbitMqConfig, SecurityConfig
│   ├── messaging/                    # OutboxEventEntity, OutboxEventRepository, OutboxService, OutboxPublisher
│   ├── observability/                # TraceIdFilter
│   └── security/                     # JwtTokenService, JwtAuthenticationFilter, InternalServiceAuthFilter, SecurityAccessEvaluator, TokenRevocationCacheService, RestSecurityExceptionHandler
└── shared/
    ├── constants/                    # CacheConstants, MessagingConstants, SecurityConstants
    ├── exception/                    # ErrorCode, BaseAuthException hierarchy, GlobalExceptionHandler
    ├── response/                     # ApiResponse, ApiMetadata, PaginationMetadata, ResponseFactory
    └── utility/                      # HashUtils, RequestUtils
```

## Database Schema (Flyway Migrations)

- `V1__init_auth_schema.sql`:
  - `auth_users`: UUID primary key, unique `email`, BCrypt `password_hash`, `status` (`PENDING_VERIFICATION`, `ACTIVE`, `SUSPENDED`, `DEACTIVATED`), independent `email_verified` / `email_verified_at`, brute-force tracking (`failed_login_attempts`, `locked_until`), `version` optimistic lock.
  - `roles`: UUID primary key, unique `name`, `system_role`, `hierarchy_level` (0–1000), `version`. Seeded with `ROLE_CUSTOMER` (10), `ROLE_EMPLOYEE` (20), `ROLE_ADMIN` (80), `ROLE_SUPER_ADMIN` (100).
  - `permissions`: UUID primary key, unique `code`, unique `(resource, action)`, `system_permission`. Seeded with 11 core permissions (`auth:role:read/write`, `auth:permission:read/write/evaluate`, `auth:user-role:assign`, `auth:account:read/activate/suspend/deactivate`, `auth:self:manage`).
  - `role_permissions`: Composite `(role_id, permission_id)` FK join table (`ON DELETE CASCADE`).
  - `user_roles`: Composite `(user_id, role_id)` FK join table (`ON DELETE RESTRICT` on role so in-use roles cannot be deleted).
  - `refresh_tokens`: UUID PK, `family_id`, unique SHA-256 `token_hash`, `replaced_by_token_hash`, `expires_at`, `revoked_at`, `revocation_reason`, `version`.
  - `verification_tokens`: UUID PK, unique SHA-256 `token_hash`, `token_type` (`EMAIL_VERIFICATION`, `PASSWORD_RESET`), `expires_at`, `consumed_at`, `invalidated_at`.
  - `outbox_events`: Transactional outbox table (`PENDING`, `PUBLISHED`, `FAILED`, retry count, backoff `next_attempt_at`, `correlation_id`).
- `V2__token_cleanup_indexes.sql`:
  - Indexes `idx_verification_tokens_expires_at` and `idx_refresh_tokens_revoked_at` supporting scheduled stale token purges.

## API Endpoints

All responses follow `ApiResponse<T>` (`isError`, `message`, `data`, `metadata`) except `204 No Content` deletions which return an empty body.

### Authentication & Verification (`/api/v1/auth`)
- `POST /api/v1/auth/register` (public) — Register `CUSTOMER` or `EMPLOYEE` account, assign default role, persist `AccountRegistered` outbox event, dispatch verification token.
- `POST /api/v1/auth/login` (public) — Validate credentials with BCrypt(12), brute-force lockout protection, active & email verification enforcement, issue JWT + refresh token family.
- `POST /api/v1/auth/refresh` (public) — Atomic refresh token rotation with reuse detection (revokes full token family + access tokens on replay/race).
- `POST /api/v1/auth/logout` (authenticated user) — Blacklist current JWT `jti` and optionally revoke refresh token.
- `POST /api/v1/auth/logout-all` (authenticated user) — Revoke all active refresh tokens and user-level access tokens.
- `POST /api/v1/auth/password/change` (`auth:self:manage`) — Change password and revoke all active sessions.
- `GET /api/v1/auth/me` (authenticated user) — Current user summary, roles, and permissions.
- `POST /api/v1/auth/verify-email` (public) — Single-use atomic email verification (`PENDING_VERIFICATION` -> `ACTIVE`).
- `POST /api/v1/auth/resend-verification` (public) — Anti-enumeration verification token reissue (invalidates prior unconsumed tokens).
- `POST /api/v1/auth/password/forgot` (public) — Anti-enumeration password reset token dispatch.
- `POST /api/v1/auth/password/reset` (public) — Single-use atomic password reset, clears lockout, revokes all active sessions.

### RBAC (`/api/v1/rbac`)
- `POST /api/v1/rbac/roles` (`auth:role:write`) — Create custom role (hierarchy & permission escalation enforced).
- `GET /api/v1/rbac/roles` (`auth:role:read`) — Paginated role listing.
- `GET /api/v1/rbac/roles/{roleId}` (`auth:role:read`) — Role details with permission codes.
- `PUT /api/v1/rbac/roles/{roleId}` (`auth:role:write`) — Update role metadata and invalidate holder caches.
- `PUT /api/v1/rbac/roles/{roleId}/permissions` (`auth:role:write`) — Replace role permissions with pessimistic role lock, cache eviction, and outbox invalidation event.
- `DELETE /api/v1/rbac/roles/{roleId}` (`auth:role:write`) — Delete non-system unused role (`204 No Content`).
- `POST /api/v1/rbac/permissions` (`auth:permission:write`) — Create permission.
- `GET /api/v1/rbac/permissions` (`auth:permission:read`) — Paginated permission catalog.
- `GET /api/v1/rbac/permissions/{permissionId}` (`auth:permission:read`) — Permission details.
- `PUT /api/v1/rbac/permissions/{permissionId}` (`auth:permission:write`) — Update non-system permission description.
- `DELETE /api/v1/rbac/permissions/{permissionId}` (`auth:permission:write`) — Delete non-system unused permission (`204 No Content`).
- `GET /api/v1/rbac/users/{userId}/roles` (self, `auth:role:read`, or `INTERNAL_SERVICE`) — Assigned roles and effective permissions.
- `PUT /api/v1/rbac/users/{userId}/roles` (`auth:user-role:assign`) — Replace user roles with privilege escalation protection.
- `POST /api/v1/rbac/users/{userId}/roles/{roleId}` (`auth:user-role:assign`) — Assign role to user.
- `DELETE /api/v1/rbac/users/{userId}/roles/{roleId}` (`auth:user-role:assign`) — Revoke role from user (`204 No Content`).
- `POST /api/v1/rbac/permissions/evaluate` (self, `auth:permission:evaluate`, or `INTERNAL_SERVICE`) — Cached two-level permission evaluation.

### Account Lifecycle (`/api/v1/accounts`)
- `GET /api/v1/accounts/{userId}` (self, `auth:account:read`, or `INTERNAL_SERVICE`) — Account status and verification details.
- `POST /api/v1/accounts/{userId}/activate` (`auth:account:activate`) — Activate account without mutating `emailVerified`.
- `POST /api/v1/accounts/{userId}/suspend` (`auth:account:suspend`) — Suspend account and revoke all active sessions.
- `POST /api/v1/accounts/{userId}/deactivate` (self non-super-admin or `auth:account:deactivate`) — Deactivate account and revoke all active sessions.

## Required Configuration (`application.properties` / Config Server)

- PostgreSQL datasource (`spring.datasource.url`, `username`, `password`)
- Redis (`REDIS_HOST`, `REDIS_PORT`, `REDIS_PASSWORD`)
- RabbitMQ (`RABBITMQ_HOST`, `RABBITMQ_PORT`, `RABBITMQ_USERNAME`, `RABBITMQ_PASSWORD`, `AUTH_MESSAGING_ENABLED`)
- Security secrets (`AUTH_JWT_SECRET` >= 32 bytes, `AUTH_INTERNAL_SERVICE_SECRET`)
