# Notification Service

Independently deployable microservice (`com.notification.main`, port `8086`) responsible for multi-channel notification delivery (`EMAIL`, `SMS`), versioned safe templating, user channel/category notification preferences, reliable RabbitMQ event consumption across upstream Kaamio services, and database-backed retry scheduling.

## Architecture Overview

- `features/template`: Safe `{{variable}}` templating (`SafeTemplateRenderer`), immutable version history (`notification_template_versions`), preview before activation, L1 Caffeine + L2 Redis caching, and seed templates in `V2__seed_default_templates.sql`.
- `features/preference`: Notification-specific channel/category opt-in/opt-out matrix (`PreferenceEvaluationPolicy`) with mandatory `SECURITY` safeguard and account deactivation suppression.
- `features/delivery`: Swappable `NotificationProviderPort` adapters (`SmtpEmailProviderAdapter` via JavaMailSender, `HttpEmailProviderAdapter`, `HttpSmsProviderAdapter`), Resilience4j circuit breakers, failure classification, and sliding-window rate limiters.
- `features/notification`: Concurrent DB-atomic claim (`PROCESSING`) worker pool executing provider I/O outside database transactions, bounded exponential backoff + jitter retries, stuck-processing crash recovery, expiry enforcement, PII/token redaction, and retention cleanup.
- `features/lifecycle`: Durable queue listeners (`AUTH_QUEUE`, `USER_QUEUE`, `EMPLOYEE_QUEUE`, `CUSTOMER_QUEUE`, `CORE_QUEUE`) backed by `kaamio.notification.dlx` dead-letter queues and idempotent `notification_event_inbox` deduplication.

## Running Tests

```powershell
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-22'
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
cd Notification-Service
mvn -o "-Daether.syncContext.named.factory=rwlock-local" test
```
