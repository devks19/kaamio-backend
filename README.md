# Kaamio

## Table of Contents

1. [Overview](#overview)
2. [Problem Statement](#problem-statement)
3. [Project Running Procedure](#project-running-procedure)
4. [Tech Stack](#tech-stack)
5. [License](#license)

---

## Overview

**Kaamio** is a microservices-based service booking and workforce management platform that connects customers with skilled professionals for services such as plumbing, electrical repairs, maintenance, installation, and general labour.

The platform centralizes **service discovery, pricing, booking, provider assignment, order management, and payment workflows** through independently managed backend services.

### Project Flow

```mermaid

flowchart LR
    A([Customer]) --> B[Discover Services]
    B --> C[Select Service]
    C --> D[View Pricing]
    D --> E[Create Booking]
    E --> F[Provider Assignment]
    F --> G[Assignment Accepted]
    G --> H[Service Execution]
    H --> I[Order Completion]
    I --> J[Payment]
    J --> K([Notification])

    style A fill:#e8f5e9,stroke:#388e3c,color:#1b5e20
    style K fill:#e8f5e9,stroke:#388e3c,color:#1b5e20
    style E fill:#e3f2fd,stroke:#1976d2,color:#0d47a1
    style F fill:#e3f2fd,stroke:#1976d2,color:#0d47a1
    style J fill:#fff3e0,stroke:#ef6c00,color:#e65100
```

### Architecture Diagram

```mermaid
flowchart TB
    Client[External Client Applications]
    Gateway[API Gateway]

    subgraph Services[Business Microservices]
        Auth[Auth Service]
        User[User Service]
        Employee[Employee Service]
        Customer[Customer Service]
        Core[Core Service]
        Notification[Notification Service]
    end

    subgraph Infrastructure
        Config[Config Server]
        Eureka[Eureka Service Registry]
        Redis[(Redis)]
        RabbitMQ[RabbitMQ]
        S3[(AWS S3)]
    end

    subgraph Databases[Independent Databases]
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
    Gateway --> Redis

    Auth -.-> RabbitMQ
    User -.-> RabbitMQ
    Employee -.-> RabbitMQ
    Customer -.-> RabbitMQ
    Core -.-> RabbitMQ
    RabbitMQ -.-> Notification

    Gateway -.-> Eureka
    Services -.-> Eureka
    Config -.-> Services
```

**Architecture principles:** Database per service, domain-based service ownership, REST-based synchronous communication, RabbitMQ-based asynchronous communication, and centralized API routing.

## Problem Statement

Traditional local service markets often rely on manual coordination between **customers, contractors, and professionals**. This creates several challenges:

- Difficulty finding suitable and available professionals.
- Inconsistent pricing and limited transparency.
- Manual booking and provider assignment.
- Fragmented communication and service tracking.
- Inefficient order and payment management.
- Limited operational visibility as demand grows.

**Kaamio** addresses these challenges through a centralized platform that digitizes service booking and workforce coordination using a scalable microservices architecture.

## Project Running Procedure

### Prerequisites

- Java 21
- Maven
- PostgreSQL
- Redis
- RabbitMQ
- Git
- AWS credentials and S3 bucket, if document storage is enabled

### 1. Clone the Repository

```bash
git clone https://github.com/devks19/kaamio-backend.git
cd Kaamio
```

### 2. Configure Infrastructure

Start *PostgreSQL, Redis, and RabbitMQ*.

Configure the required databases, credentials, JWT settings, service URLs, and other environment-specific properties through the respective service configurations or Config Server.

For *AWS S3* integration, configure the bucket, region, and appropriate IAM permissions. Never commit credentials or secrets.

### 3. Start Services

Start the services in the following dependency order:

| Order | Service | Directory |
|---:|---|---|
| 1 | Config Server | `Config-Server` |
| 2 | Eureka Registry | `Service-Registry` |
| 3 | Auth Service | `Auth-Service` |
| 4 | User Service | `User-Service` |
| 5 | Employee Service | `Employee-Service` |
| 6 | Customer Service | `Customer-Service` |
| 7 | Core Service | `Core-Service` |
| 8 | Notification Service | `Notification-Service` |
| 9 | API Gateway | `API-Gateway` |

Run each service from its respective directory:

```bash
mvn spring-boot:run
```

Infrastructure dependencies must be available before starting the services. The API Gateway should be started after its downstream services are available.

### 4. Verify Application

| Component | Local Address |
|---|---|
| Eureka Dashboard | `http://localhost:8761` |
| API Gateway | `http://localhost:8080` |
| Gateway Health | `http://localhost:8080/actuator/health` |

The availability of individual health endpoints depends on the configured Actuator exposure.

## Tech Stack

| Category | Technologies |
|---|---|
| Language | Java 21 |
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
| Messaging | RabbitMQ |
| Inter-Service Communication | REST APIs, OpenFeign |
| Fault Tolerance | Resilience4j |
| File Storage | AWS S3 |
| API Specification | OpenAPI 3.0 |
| Monitoring | Actuator, Micrometer, Prometheus, Grafana |
| Distributed Tracing | OpenTelemetry |
| Testing | JUnit 5, Mockito, Testcontainers, WireMock |
| Build Tool | Maven |
| Containerization | Docker, where configured |

## License

This project is licensed under the terms specified in the [LICENSE](LICENSE) file.