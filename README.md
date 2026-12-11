# Kaamio Platform

### A Scalable Microservices-Based Service Booking and Workforce Management Platform

Kaamio is a microservices-based service management platform designed to connect customers with skilled professionals and service providers for everyday service requirements such as plumbing, electrical repairs, maintenance, installation, and general labour.

The platform provides a centralized digital ecosystem where customers can discover services, submit service requests, receive provider assignments, manage bookings, and track service-related activities.

Built using **Java 21, Spring Boot, Spring Cloud, PostgreSQL, Redis, RabbitMQ, and AWS**, Kaamio follows a distributed architecture designed around independent services, clear domain ownership, secure communication, and asynchronous event processing.

---

## Table of Contents

1. [Overview](#overview)
2. [Problem Statement](#problem-statement)
3. [Key Features](#key-features)
4. [Technology Stack](#technology-stack)
5. [System Architecture](#system-architecture)
6. [Microservices Overview](#microservices-overview)
7. [Application Structure](#application-structure)
8. [Application Workflow](#application-workflow)
9. [API Response Structure](#api-response-structure)
10. [Database Architecture](#database-architecture)
11. [Communication Architecture](#communication-architecture)
12. [Security Architecture](#security-architecture)
13. [Project Setup](#project-setup)
14. [Environment Configuration](#environment-configuration)
15. [Running the Application](#running-the-application)
16. [Testing](#testing)
17. [Real-World Use Case](#real-world-use-case)
18. [Reliability and Scalability](#reliability-and-scalability)
19. [Contributing](#contributing)
20. [License](#license)

---

## Overview

Kaamio is designed to digitize the traditional service-booking and workforce-management ecosystem.

In conventional service markets, customers often depend on personal contacts, local contractors, or physical labour markets to find professionals. This creates problems involving availability, pricing transparency, service tracking, communication, and accountability.

Kaamio addresses these challenges through a centralized platform that supports:

- Customer and user account management.
- Secure authentication and authorization.
- Service catalog and pricing management.
- Service requests and booking workflows.
- Professional discovery and assignment.
- Order lifecycle management.
- Payment processing and financial workflows.
- Email and other notification channels.
- Independent microservices with dedicated responsibilities.

The system is designed to support multiple types of users, including customers, administrators, employees, service providers, and operational managers.

---

## Problem Statement

Traditional local service-booking systems face several operational challenges:

- Customers struggle to find verified professionals.
- Service availability is difficult to determine.
- Pricing is often inconsistent or unclear.
- Service providers lack a centralized platform to manage requests.
- Booking updates and communication are fragmented.
- Manual assignment processes become inefficient as demand increases.
- Payment tracking and service completion records are difficult to maintain.

Kaamio aims to solve these problems by introducing a structured, scalable, and event-driven service management platform.

---

## Key Features

### 1. Authentication and Authorization

- Secure account registration and login.
- JWT-based authentication.
- Access-token and refresh-token management.
- Role-based access control.
- Permission-based authorization.
- Account activation and lifecycle management.
- Secure password management.
- Token revocation and logout handling.

### 2. User Management

- Centralized user profile management.
- User contact information.
- Profile information and preferences.
- User lifecycle synchronization.
- Separation of authentication credentials and profile information.

### 3. Employee Management

- Employee onboarding and management.
- Employee profile and employment information.
- Employee identification and organizational records.
- Department and designation management.
- Reporting hierarchy.
- Employee document management.
- Secure document upload using AWS S3 presigned URLs.

### 4. Customer Management

- Customer registration and management.
- Customer profile management.
- Address management.
- Multiple customer addresses where supported.
- Customer lifecycle management.
- Association with authenticated user accounts.

### 5. Service Catalog Management

- Service category management.
- Service offering management.
- Service availability and activation controls.
- Service descriptions and configurable attributes.
- Centralized service discovery.

### 6. Dynamic Pricing Engine

- Configurable service pricing.
- Fixed-price services.
- Hourly pricing.
- Quantity-based pricing.
- Quotation-based pricing.
- Pricing calculation and validation.
- Immutable pricing snapshots for bookings.

### 7. Service Requests and Booking

- Customer service requests.
- Booking creation and confirmation.
- Service requirement management.
- Booking validation.
- Duplicate booking protection.
- Availability checks.
- Booking status tracking.

### 8. Provider Discovery and Assignment

- Professional discovery.
- Provider eligibility validation.
- Service capability matching.
- Location-based discovery where supported.
- Provider assignment.
- Assignment acceptance and rejection.
- Reassignment workflows.

### 9. Order Management

- Order creation and tracking.
- Order lifecycle management.
- Controlled status transitions.
- Cancellation workflows.
- Order history and audit records.
- Service completion tracking.

### 10. Payment Management

- Payment initiation and processing.
- Payment status tracking.
- Idempotent payment operations.
- Payment webhook handling.
- Refund workflows.
- Financial reconciliation.

### 11. Notification Management

- Centralized notification processing.
- Event-driven notifications.
- Email notification integration.
- Template-based messages.
- Delivery status tracking.
- Retry handling.
- Dead-letter queue support.
- Extensible notification channels.

### 12. Platform Infrastructure

- Service discovery through Eureka.
- Centralized configuration through Spring Cloud Config.
- API routing through Spring Cloud Gateway.
- Redis-based caching and rate limiting where configured.
- RabbitMQ-based asynchronous communication.
- Distributed tracing and application metrics.
- Health monitoring through Spring Boot Actuator.

---

## Technology Stack

| Category | Technologies |
|---|---|
| Programming Language | Java 21 |
| Backend Framework | Spring Boot |
| Microservices Framework | Spring Cloud |
| API Gateway | Spring Cloud Gateway |
| Service Discovery | Netflix Eureka |
| Centralized Configuration | Spring Cloud Config |
| Security | Spring Security, JWT |
| ORM | Spring Data JPA, Hibernate |
| Database | PostgreSQL |
| Database Migration | Flyway |
| Caching | Redis, Spring Cache |
| Message Broker | RabbitMQ |
| Inter-Service Communication | REST APIs, OpenFeign |
| Fault Tolerance | Resilience4j |
| File Storage | AWS S3 |
| API Specification | OpenAPI 3.0 |
| Monitoring | Spring Boot Actuator, Micrometer, Prometheus, Grafana |
| Distributed Tracing | OpenTelemetry |
| Testing | JUnit 5, Mockito, Testcontainers, WireMock |
| Build Tool | Maven |
| Containerization | Docker, where configured |

---

## System Architecture

Kaamio follows a distributed microservices architecture.

Each business domain is managed by an independent service with its own database ownership. Services communicate through REST APIs for synchronous operations and RabbitMQ events for asynchronous workflows.

### High-Level Architecture

```mermaid
flowchart TB
    Client[External Client Applications]
    Gateway[API Gateway]

    subgraph Infrastructure
        Config[Config Server]
        Eureka[Eureka Discovery]
        Redis[(Redis)]
        RabbitMQ[RabbitMQ]
        S3[(AWS S3)]
    end

    subgraph Business Services
        Auth[Auth Service]
        User[User Service]
        Employee[Employee Service]
        Customer[Customer Service]
        Core[Core Service]
        Notification[Notification Service]
    end

    subgraph Databases
        AuthDB[(Auth DB)]
        UserDB[(User DB)]
        EmployeeDB[(Employee DB)]
        CustomerDB[(Customer DB)]
        CoreDB[(Core DB)]
        NotificationDB[(Notification DB)]
    end

    Client --> Gateway

    Gateway --> Auth
    Gateway --> User
    Gateway --> Employee
    Gateway --> Customer
    Gateway --> Core
    Gateway --> Notification

    Auth --> AuthDB
    User --> UserDB
    Employee --> EmployeeDB
    Customer --> CustomerDB
    Core --> CoreDB
    Notification --> NotificationDB

    Employee --> S3

    Auth -.-> RabbitMQ
    User -.-> RabbitMQ
    Employee -.-> RabbitMQ
    Customer -.-> RabbitMQ
    Core -.-> RabbitMQ
    RabbitMQ -.-> Notification

    Gateway --> Redis
    Gateway -.-> Eureka
    Auth -.-> Eureka
    User -.-> Eureka
    Employee -.-> Eureka
    Customer -.-> Eureka
    Core -.-> Eureka
    Notification -.-> Eureka

    Config -.-> Auth
    Config -.-> User
    Config -.-> Employee
    Config -.-> Customer
    Config -.-> Core
    Config -.-> Notification
```

### Architectural Principles

- **Independent service ownership:** Every microservice owns its business logic and persistent data.
- **Database per service:** Services do not directly query or modify another service's database.
- **API Gateway:** External clients communicate through a centralized entry point.
- **Service discovery:** Eureka enables dynamic service registration and discovery.
- **Centralized configuration:** Config Server manages externalized service configuration.
- **Event-driven communication:** RabbitMQ handles asynchronous business events.
- **Fault tolerance:** Resilience4j provides controlled retry, circuit breaker, and bulkhead mechanisms where appropriate.
- **Distributed consistency:** Cross-service workflows use events, idempotency, and compensating actions rather than distributed database transactions.

---

## Microservices Overview

| Service | Responsibility |
|---|---|
| Config Server | Centralized configuration management |
| Eureka Server | Service registration and discovery |
| API Gateway | Routing, authentication integration, request filtering, and rate limiting |
| Auth Service | Authentication, JWT, refresh tokens, roles, and permissions |
| User Service | General user profile and preferences |
| Employee Service | Employee records, organizational structure, and documents |
| Customer Service | Customer profiles and addresses |
| Core Service | Service catalog, pricing, bookings, orders, provider assignment, and payments |
| Notification Service | Notification templates, processing, and delivery tracking |

### Service Ownership

**Auth Service**
- Credentials
- Authentication
- JWT and refresh tokens
- Roles and permissions
- Account security

**User Service**
- General user profile
- Contact details
- Preferences

**Employee Service**
- Employment information
- Departments and designations
- Reporting relationships
- Employee documents

**Customer Service**
- Customer records
- Customer addresses
- Customer-specific information

**Core Service**
- Service catalog
- Pricing
- Service requests
- Bookings
- Orders
- Provider assignments
- Payment workflows

**Notification Service**
- Notification records
- Templates
- Delivery history
- Provider integration
- Retry and delivery processing

---

## Application Structure

The repository is organized around independently deployable microservices.

```text
Kaamio/
│
├── Config-Server/
│   ├── src/
│   ├── pom.xml
│   └── ...
│
├── Service-Registry/
│   ├── src/
│   ├── pom.xml
│   └── ...
│
├── API-Gateway/
│   ├── src/
│   ├── pom.xml
│   └── ...
│
├── Auth-Service/
│   ├── src/
│   ├── pom.xml
│   └── ...
│
├── User-Service/
│   ├── src/
│   ├── pom.xml
│   └── ...
│
├── Employee-Service/
│   ├── src/
│   ├── pom.xml
│   └── ...
│
├── Customer-Service/
│   ├── src/
│   ├── pom.xml
│   └── ...
│
├── Core-Service/
│   ├── src/
│   ├── pom.xml
│   └── ...
│
├── Notification-Service/
│   ├── src/
│   ├── pom.xml
│   └── ...
│
├── docker-compose.yml
├── README.md
└── .gitignore
```

*The tree represents the logical backend repository layout. Actual module names and additional deployment/configuration files should match the checked-out repository.*

### Recommended Internal Service Organization

Each business service follows a layered structure that separates API handling, business logic, persistence, and integrations.

```text
src/
└── main/
    ├── java/
    │   └── com/kaamio/<service>/
    │       │
    │       ├── config/
    │       ├── controller/
    │       ├── dto/
    │       │   ├── request/
    │       │   └── response/
    │       ├── entity/
    │       ├── repository/
    │       ├── service/
    │       ├── exception/
    │       ├── security/
    │       ├── client/
    │       ├── event/
    │       │   ├── publisher/
    │       │   └── consumer/
    │       ├── mapper/
    │       ├── validation/
    │       ├── util/
    │       └── <Service>Application.java
    │
    └── resources/
        ├── application.yml
        ├── db/
        │   └── migration/
        └── ...
```

The internal structure may vary by service. Infrastructure-only services such as Eureka and Config Server do not need every business-layer package.

---

## Application Workflow

### 1. Account Registration and Authentication

```mermaid
sequenceDiagram
    actor Customer
    participant Gateway as API Gateway
    participant Auth as Auth Service
    participant DB as Auth Database
    participant Queue as RabbitMQ
    participant User as User Service

    Customer->>Gateway: Register Account
    Gateway->>Auth: Forward Registration
    Auth->>DB: Validate and Create Account
    Auth->>Queue: Publish Account Event
    Auth-->>Gateway: Registration Response
    Gateway-->>Customer: API Response
    Queue-->>User: Consume Account Event
    User->>User: Create or Synchronize Profile
```

The Auth Service manages account credentials and security. The User Service manages the corresponding profile information.

### 2. Customer Service Booking

```mermaid
flowchart TD
    A[Customer Login] --> B[Browse Service Catalog]
    B --> C[Select Service]
    C --> D[View Pricing]
    D --> E[Submit Service Request]
    E --> F[Validate Request and Availability]
    F --> G[Create Booking]
    G --> H[Create Order]
    H --> I[Discover Eligible Providers]
    I --> J[Assign Provider]
    J --> K[Provider Accepts Assignment]
    K --> L[Service Execution]
    L --> M[Service Completion]
    M --> N[Payment and Reconciliation]
    N --> O[Send Notifications]
```

### 3. Provider Assignment

1. Core Service receives a booking or assignment request.
2. It identifies the required service capabilities.
3. Eligible providers are evaluated against the service requirements.
4. Location and availability criteria are considered where supported.
5. An assignment is created.
6. The provider accepts or rejects the assignment.
7. Rejected or expired assignments can enter a controlled reassignment workflow.
8. Assignment history is retained for auditing.

### 4. Payment Workflow

1. The customer initiates payment for an applicable booking or order.
2. Core Service creates a payment record.
3. The configured payment provider processes the transaction.
4. The provider sends a webhook.
5. The application validates the webhook and processes it idempotently.
6. Payment status is updated.
7. Refund and reconciliation workflows handle exceptional cases.
8. Relevant events are published for downstream processing.

### 5. Notification Workflow

1. A business service publishes an event.
2. RabbitMQ delivers the event to Notification Service.
3. Notification Service identifies the appropriate template and channel.
4. Required message variables are resolved.
5. The notification provider is called.
6. Delivery status is recorded.
7. Failed deliveries follow bounded retry policies.
8. Messages that exceed retry limits are moved to a dead-letter queue.

---

## API Response Structure

Kaamio uses a consistent response envelope for API operations.

### Successful Response

```json
{
  "isError": false,
  "message": "Employees retrieved successfully",
  "data": {
    "id": "uuid",
    "name": "Employee Name"
  },
  "metadata": {
    "timestamp": "2026-12-08T10:00:00Z",
    "path": "/api/v1/employees",
    "traceId": "trace-id"
  }
}
```

### Error Response

```json
{
  "isError": true,
  "message": "Employee not found",
  "data": null,
  "metadata": {
    "timestamp": "2026-12-08T10:00:00Z",
    "path": "/api/v1/employees/123",
    "traceId": "trace-id",
    "errorCode": "EMPLOYEE_NOT_FOUND"
  }
}
```

### Response Fields

| Field | Description |
|---|---|
| `isError` | Indicates whether the operation resulted in an error |
| `message` | Human-readable response message |
| `data` | Response payload or null |
| `metadata.timestamp` | Response timestamp |
| `metadata.path` | Request path |
| `metadata.traceId` | Request correlation/trace identifier |
| `metadata.errorCode` | Stable machine-readable error code, when applicable |

HTTP status codes communicate the actual outcome of the operation. Validation failures, authentication failures, authorization failures, resource conflicts, and server errors should use appropriate HTTP statuses.

A successful operation that intentionally returns no content may use HTTP 204 without a response body.

---

## Database Architecture

Kaamio follows the Database-per-Service pattern.

Each service is responsible for its own database and schema migrations.

| Service | Database Ownership |
|---|---|
| Auth Service | Accounts, credentials, roles, permissions, refresh tokens |
| User Service | User profiles and preferences |
| Employee Service | Employee records, organization data, document metadata |
| Customer Service | Customer records and addresses |
| Core Service | Catalog, pricing, bookings, orders, assignments, payments |
| Notification Service | Templates, notification records, delivery history |

### Database Design Principles

- PostgreSQL is used for relational persistence.
- Spring Data JPA and Hibernate handle ORM operations.
- Flyway manages database migrations.
- UUID identifiers are used for cross-service references.
- Foreign keys are maintained within service-owned databases.
- Services do not directly access other services' databases.
- Database transactions are kept local to their owning service.
- Cross-service consistency is managed through APIs and events.

---

## Communication Architecture

Kaamio uses two primary communication patterns.

### Synchronous Communication

REST APIs and OpenFeign are used when a service needs an immediate response from another service.

Examples:

- Validating an authenticated account.
- Retrieving information needed to complete an operation.
- Checking a dependency before confirming a business action.

### Asynchronous Communication

RabbitMQ is used for event-driven workflows that do not require an immediate response.

Examples:

- Account lifecycle events.
- Profile synchronization.
- Employee onboarding events.
- Booking-related notifications.
- Order status updates.
- Payment status notifications.

### Event Reliability

The architecture is designed to support:

- Event identifiers and versioning.
- Idempotent message consumers.
- Retry policies with bounded attempts.
- Dead-letter queues.
- Correlation identifiers.
- Outbox/inbox patterns where required.
- Duplicate message protection.
- Failure recovery and reconciliation.

---

## Security Architecture

Security is implemented through Spring Security and JWT-based authentication.

Key security considerations include:

- Stateless authentication for protected APIs.
- Secure password hashing.
- Access-token validation.
- Refresh-token rotation and revocation.
- Role-based and permission-based access control.
- Authorization checks inside business services.
- Validation of request data.
- Protection against unauthorized identity-header injection.
- Controlled access to employee documents and S3 objects.
- Rate limiting and request protection at the API Gateway.
- Secure management of secrets and external credentials.

The API Gateway provides a centralized security boundary for external traffic, but downstream services must still enforce authorization for their own business operations.

---

## Project Setup

### Prerequisites

Install the following before running the application.

| Requirement | Purpose |
|---|---|
| Java 21 | Backend runtime |
| Maven | Build and dependency management |
| PostgreSQL | Persistent database |
| Redis | Caching and related infrastructure |
| RabbitMQ | Asynchronous messaging |
| Git | Source code management |
| IDE | IntelliJ IDEA or another Java IDE |
| AWS Account | S3 storage integration, if enabled |

Docker and Docker Compose are recommended for running infrastructure dependencies consistently.

### 1. Clone the Repository

```bash
git clone <REPOSITORY_URL>
cd Kaamio
```

Replace `<REPOSITORY_URL>` with the actual Git repository URL.

### 2. Configure PostgreSQL

Create separate databases for the business services.

Example:

```sql
CREATE DATABASE kaamio_auth;
CREATE DATABASE kaamio_user;
CREATE DATABASE kaamio_employee;
CREATE DATABASE kaamio_customer;
CREATE DATABASE kaamio_core;
CREATE DATABASE kaamio_notification;
```

These names are illustrative. Use the actual database names configured in each service.

Configure database credentials through environment variables or the appropriate externalized configuration files.

Flyway should manage the database schema migrations when each service starts.

### 3. Configure Redis

Start Redis locally or through Docker.

Example connection:

```text
Host: localhost
Port: 6379
```

Verify connectivity:

```bash
redis-cli ping
```

Expected output:

```text
PONG
```

### 4. Configure RabbitMQ

Start RabbitMQ and enable the management plugin if you need the web dashboard.

Default local development addresses are commonly:

```text
AMQP:        localhost:5672
Management:  http://localhost:15672
```

Use the configured username and password for your environment.

Verify that the required exchanges, queues, bindings, retry queues, and dead-letter queues are created by the application or its infrastructure configuration.

### 5. Configure AWS S3

If employee document storage is enabled:

1. Create an S3 bucket.
2. Configure an IAM identity with the minimum required permissions.
3. Configure the AWS region.
4. Provide credentials through a secure environment or IAM role.
5. Configure the bucket name in the Employee Service.

Do not commit AWS access keys or secret keys to source control.

The application should use presigned URLs for controlled file upload and download workflows rather than exposing private bucket objects publicly.

### 6. Configure Spring Cloud Config

Ensure Config Server can access the configured configuration repository.

Example configuration repository:

```text
https://github.com/<GITHUB_USERNAME>/<CONFIG_REPOSITORY>.git
```

Check that the configuration files for each service exist and that the Config Server can retrieve them.

### 7. Configure Environment Variables

Use the environment configuration section below as a reference. Actual variable names must match those referenced by the application.

---

## Environment Configuration

The following table describes the main configuration values required by the platform.

| Variable | Description |
|---|---|
| `DB_HOST` | PostgreSQL host |
| `DB_PORT` | PostgreSQL port |
| `DB_USERNAME` | PostgreSQL username |
| `DB_PASSWORD` | PostgreSQL password |
| `REDIS_HOST` | Redis host |
| `REDIS_PORT` | Redis port |
| `RABBITMQ_HOST` | RabbitMQ host |
| `RABBITMQ_PORT` | RabbitMQ port |
| `RABBITMQ_USERNAME` | RabbitMQ username |
| `RABBITMQ_PASSWORD` | RabbitMQ password |
| `JWT_SECRET` | JWT signing secret or key configuration |
| `AWS_REGION` | AWS region |
| `AWS_S3_BUCKET` | S3 bucket name |
| `AWS_ACCESS_KEY_ID` | AWS access key, when using static credentials |
| `AWS_SECRET_ACCESS_KEY` | AWS secret key, when using static credentials |
| `EUREKA_URI` | Eureka server URL |
| `CONFIG_SERVER_URI` | Config Server URL |

Example local environment file:

```env
# PostgreSQL
DB_HOST=localhost
DB_PORT=5432
DB_USERNAME=postgres
DB_PASSWORD=change_me

# Redis
REDIS_HOST=localhost
REDIS_PORT=6379

# RabbitMQ
RABBITMQ_HOST=localhost
RABBITMQ_PORT=5672
RABBITMQ_USERNAME=guest
RABBITMQ_PASSWORD=guest

# Service Discovery
EUREKA_URI=http://localhost:8761/eureka

# Config Server
CONFIG_SERVER_URI=http://localhost:8085/

# AWS
AWS_REGION=ap-south-1
AWS_S3_BUCKET=your-bucket-name
```

This is an illustrative template, not a guaranteed copy-paste configuration. Adapt it to the actual property names and secret-management strategy used by each service.

Never commit real credentials, JWT secrets, cloud keys, or production connection strings.

---

## Running the Application

Start infrastructure and platform services in dependency order.

### Recommended Startup Order

```text
1. PostgreSQL
2. Redis
3. RabbitMQ
4. Config Server
5. Eureka Service Registry
6. Auth Service
7. User Service
8. Employee Service
9. Customer Service
10. Core Service
11. Notification Service
12. API Gateway
```

This order is a practical local-development sequence. Services that have no startup dependency on one another may be started concurrently once their infrastructure dependencies are ready.

### 1. Start Infrastructure

Start PostgreSQL, Redis, and RabbitMQ using your local installations or Docker Compose configuration.

Verify that each service is reachable before starting the application.

### 2. Start Config Server

```bash
cd Config-Server
mvn spring-boot:run
```

Verify that the Config Server is running on its configured port.

### 3. Start Eureka Server

```bash
cd Service-Registry
mvn spring-boot:run
```

Open the Eureka dashboard:

```text
http://localhost:8761
```

Verify that the registry is accessible.

### 4. Start Business Microservices

Start each service from its respective directory.

Example:

```bash
cd Auth-Service
mvn spring-boot:run
```

Repeat for:

```text
User-Service
Employee-Service
Customer-Service
Core-Service
Notification-Service
```

Verify that each service:

- Connects to its own PostgreSQL database.
- Retrieves configuration successfully.
- Registers with Eureka.
- Initializes its required RabbitMQ infrastructure.
- Passes its health checks.

### 5. Start API Gateway

```bash
cd API-Gateway
mvn spring-boot:run
```

The API Gateway is configured to expose the public API through:

```text
http://localhost:8080
```

### 6. Verify the Application

Check the Eureka dashboard:

```text
http://localhost:8761
```

Check Gateway health:

```text
http://localhost:8080/actuator/health
```

The exact Actuator exposure depends on the active service configuration.

---

## Testing

Kaamio uses a combination of unit, integration, and distributed-system testing.

### Unit Testing

- Service-layer business logic.
- Validation rules.
- Pricing calculations.
- Authorization rules.
- State transitions.
- Event processing logic.

### Integration Testing

- Repository and database integration.
- REST API behavior.
- Feign client communication.
- RabbitMQ event publishing and consumption.
- Redis integration.
- Flyway migrations.

### Distributed Workflow Testing

- Account registration and profile synchronization.
- Employee onboarding.
- Customer onboarding.
- Booking creation.
- Provider assignment.
- Order completion.
- Payment processing.
- Notification delivery.

### Test Technologies

- JUnit 5
- Mockito
- Spring Boot Test
- Testcontainers
- WireMock

Run tests:

```bash
mvn test
```

Run a clean build and tests:

```bash
mvn clean verify
```

---

## Real-World Use Case

### Scenario: A Customer Needs an Electrician

Consider a customer who needs an electrician to repair a faulty electrical connection at their home.

In a traditional system, the customer may need to contact multiple local electricians, negotiate pricing, check availability, and coordinate the visit manually.

With Kaamio, the workflow becomes structured.

**Step 1: Account Access**

The customer registers and authenticates through the Auth Service.

The User Service maintains the customer's profile.

**Step 2: Service Discovery**

The customer browses the available services through Core Service and selects electrical repair.

**Step 3: Pricing**

The platform evaluates the applicable pricing model and presents the relevant estimated or fixed price.

The applicable price is captured for the booking so that later catalog changes do not silently alter an existing order.

**Step 4: Booking Creation**

The customer submits the service request with the required details and service location.

Core Service validates the request and creates the booking.

**Step 5: Professional Assignment**

The platform identifies eligible electricians based on service capability and applicable availability and location criteria.

An eligible professional receives an assignment.

**Step 6: Assignment Confirmation**

The professional accepts the assignment.

The booking and order progress through their permitted lifecycle transitions.

**Step 7: Service Execution**

The electrician visits the customer, performs the required repair, and updates the service status.

**Step 8: Payment**

The customer completes payment through the configured payment workflow.

Payment confirmation is processed through the payment provider's integration and validated webhook.

**Step 9: Notifications**

The customer and relevant operational users receive appropriate notifications about booking confirmation, assignment, service progress, and completion.

**Step 10: Record Management**

The platform retains booking, assignment, order, payment, and notification records for operational tracking and future reference.

### Business Value

Kaamio provides:

- Easier access to service professionals.
- Centralized booking management.
- Better service and pricing visibility.
- Structured provider assignment.
- Reduced manual coordination.
- Trackable service and payment records.
- A scalable foundation for multiple service categories and locations.

---

## Reliability and Scalability

The platform is designed with production-oriented reliability considerations.

### Fault Tolerance

- Resilience4j circuit breakers for dependent service calls.
- Bounded retry policies.
- Configurable connection and response timeouts.
- Bulkheads where appropriate.
- Controlled failure responses instead of indefinite waiting.

### Data Consistency

- Database ownership per service.
- Local ACID transactions.
- Event-driven cross-service synchronization.
- Idempotent event processing.
- Outbox/inbox patterns where necessary.
- Compensating workflows for distributed business operations.

### Performance

- Redis caching for suitable read-heavy operations.
- Database indexing and query optimization.
- Pagination for collection endpoints.
- Connection pool management.
- Asynchronous processing for non-blocking workflows.
- Controlled API rate limiting.

### Monitoring and Observability

- Spring Boot Actuator health endpoints.
- Micrometer application metrics.
- Prometheus metrics collection.
- Grafana dashboards.
- OpenTelemetry distributed tracing.
- Correlation identifiers for cross-service request tracking.

### Security and Recovery

- JWT validation and authorization.
- Secure secret management.
- Message retry and dead-letter handling.
- Payment idempotency and reconciliation.
- Database migration tracking.
- Audit records for important business operations.

---

## Contributing

Contributions should follow the existing service boundaries and architectural conventions.

Before submitting changes:

1. Review the ownership of the affected business domain.
2. Avoid accessing another service's database directly.
3. Reuse existing API and event contracts.
4. Add or update database migrations when required.
5. Implement validation and authorization.
6. Add tests for normal and failure scenarios.
7. Verify that existing API contracts remain compatible.
8. Update relevant technical documentation when behavior changes.

### Development Guidelines

- Follow established Java and Spring Boot conventions.
- Keep controllers focused on HTTP handling.
- Place business logic in service classes.
- Use DTOs instead of exposing persistence entities.
- Keep transactions within service boundaries.
- Make message consumers idempotent.
- Use structured exceptions and stable error codes.
- Avoid unnecessary abstractions and service fragmentation.

---

## License

See the [LICENSE](LICENSE) file for details.