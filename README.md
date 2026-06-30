# LinkedIn Backend

Backend implementation of a LinkedIn-like social networking platform built using a Java/Spring Boot microservices architecture. The system demonstrates a scalable distributed design with service discovery, API Gateway, JWT-based authentication, event-driven communication using Apache Kafka, graph-based connection management with Neo4j, media uploads through Cloudinary, and deployment using Docker and Kubernetes.

---

# Architecture

The application is composed of independently deployable Spring Boot microservices, registered with Eureka and exposed through a central API Gateway.

| Service | Responsibility |
|---------|----------------|
| DiscoverServer | Eureka service registry for service discovery |
| APIGateway | Spring Cloud Gateway for routing requests and JWT validation |
| userService | User registration, authentication, authorization, and profile management |
| postsService | Creating, updating, retrieving, and managing posts |
| ConnectionsService | Manages user connections and recommendation graph using Neo4j |
| notification-service | Consumes Kafka events and delivers notifications |
| uploader-service | Handles media uploads and integrates with Cloudinary |

Services communicate synchronously through REST APIs and asynchronously using Apache Kafka for event-driven workflows such as notifications triggered by post creation and connection events.

PostgreSQL is used as the primary relational database for services such as **userService**, **postsService**, and **notification-service**. **Neo4j** is used by **ConnectionsService** to efficiently model and query user relationships, enabling features such as first-degree connections, mutual connections, and connection recommendations. **Cloudinary** is used by **uploader-service** for storing and serving uploaded media.

---

# Tech Stack

### Language & Framework

- Java 21
- Spring Boot
- Spring Security
- Spring Cloud
- Spring Data JPA

### Service Discovery

- Netflix Eureka

### API Gateway

- Spring Cloud Gateway

### Messaging

- Apache Kafka

### Databases

- PostgreSQL
- Neo4j

### Media Storage

- Cloudinary

### Authentication

- JWT (JSON Web Token)

### DevOps

- Docker
- Docker Compose
- Kubernetes
- Nginx

---

# Project Highlights

- Microservices-based architecture
- JWT Authentication & Authorization
- API Gateway with centralized routing
- Service Discovery using Eureka
- Event-driven communication using Apache Kafka
- Graph-based user connections and recommendations with Neo4j
- Media uploads using Cloudinary
- Polyglot persistence with PostgreSQL and Neo4j
- Dockerized services
- Kubernetes deployment

---
