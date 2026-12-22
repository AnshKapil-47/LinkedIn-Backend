# LinkedIn Backend — Spring Boot Microservices

A backend for a LinkedIn-style social network, built as a set of **Spring Boot 4 / Java 21 microservices**. It covers user sign-up and login with JWT, posts with image uploads, likes, a **Neo4j graph** for connections, and **Kafka events** that drive notifications. It runs locally with Docker Compose and on **Kubernetes (GKE)**.

![Java](https://img.shields.io/badge/Java-21-orange?logo=openjdk)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-4.1-6DB33F?logo=springboot)
![Spring Cloud](https://img.shields.io/badge/Spring%20Cloud-2025.1-6DB33F?logo=spring)
![Kafka](https://img.shields.io/badge/Apache%20Kafka-KRaft-231F20?logo=apachekafka)
![PostgreSQL](https://img.shields.io/badge/PostgreSQL-17-4169E1?logo=postgresql)
![Neo4j](https://img.shields.io/badge/Neo4j-5.26-008CC1?logo=neo4j)
![Kubernetes](https://img.shields.io/badge/Kubernetes-GKE-326CE5?logo=kubernetes)

---

## Table of Contents

- [Architecture](#architecture)
- [Services](#services)
- [How a Request Flows](#how-a-request-flows)
- [Event-Driven Flows (Kafka)](#event-driven-flows-kafka)
- [Data Model](#data-model)
- [API Reference](#api-reference)
- [Tech Stack](#tech-stack)
- [Project Structure](#project-structure)
- [Running Locally](#running-locally)
- [Configuration](#configuration)
- [Building Docker Images](#building-docker-images)
- [Deploying to Kubernetes](#deploying-to-kubernetes)
- [Design Decisions](#design-decisions)
- [Known Gaps and Roadmap](#known-gaps-and-roadmap)

---

## Architecture

```mermaid
flowchart LR
    Client([Client]) --> Ingress[GKE Ingress]
    Ingress --> GW[API Gateway<br/>:8080<br/>JWT validation]

    GW -->|/api/v1/users/**| US[User Service<br/>:9020]
    GW -->|/api/v1/posts/**| PS[Posts Service<br/>:9010]
    GW -->|/api/v1/connections/**| CS[Connections Service<br/>:9030]

    PS -->|Feign: upload image| UP[Uploader Service<br/>:9050]
    PS -->|Feign: first-degree connections| CS
    UP --> CLD[(Cloudinary)]

    US --> UDB[(PostgreSQL<br/>userdb)]
    PS --> PDB[(PostgreSQL<br/>postsdb)]
    CS --> NEO[(Neo4j)]
    NS[Notification Service<br/>:9040] --> NDB[(PostgreSQL<br/>notificationdb)]

    US -. user_created_topic .-> K{{Kafka}}
    PS -. post_created_topic<br/>post_liked_topic .-> K
    K -. user_created_topic .-> CS
    K -. post_created / post_liked .-> NS

    EU[Eureka<br/>Discovery Server<br/>:8761] -.- GW
```

Every service is a separate Spring Boot app with its own database (**database-per-service**). Services talk to each other in two ways:

- **Synchronous (REST through OpenFeign):** for calls that need an answer right away, such as the Posts Service asking the Uploader Service for an image URL.
- **Asynchronous (Kafka):** for side effects that can happen later, such as creating a graph node when a user signs up, or notifying connections when a post is published.

When running locally, services find each other through **Eureka**. On Kubernetes, Eureka is switched off (`k8s` profile) and services use **Kubernetes Service DNS names** instead (`http://user-service`, `http://posts-service`, and so on).

---

## Services

| Service | Folder | Port | Context path | Storage | What it does |
|---|---|---|---|---|---|
| **Discovery Server** | `DiscoverServer` | 8761 | — | — | Netflix Eureka registry for local development |
| **API Gateway** | `APIGateway` | 8080 | — | — | Spring Cloud Gateway (WebFlux). Routes requests, validates JWTs, adds the `X-User-Id` header |
| **User Service** | `userService` | 9020 | `/users` | PostgreSQL `userdb` | Sign-up, login, BCrypt password hashing, JWT issuing, publishes `user_created_topic` |
| **Posts Service** | `postsService` | 9010 | `/posts` | PostgreSQL `postsdb` | Create and read posts, like and unlike, publishes `post_created_topic` and `post_liked_topic` |
| **Connections Service** | `ConnectionsService` | 9030 | `/connections` | Neo4j | Connection graph: send, accept and reject requests, list first-degree connections |
| **Notification Service** | `notification-service` | 9040 | `/notifications` | PostgreSQL `notificationdb` | Consumes post events from Kafka and saves notifications |
| **Uploader Service** | `uploader-service` | 9050 | `/uploads` | Cloudinary | Takes a multipart file, uploads it to Cloudinary, returns the secure URL |

---

## How a Request Flows

### Authentication

```mermaid
sequenceDiagram
    autonumber
    participant C as Client
    participant G as API Gateway
    participant U as User Service
    participant S as Posts / Connections Service

    C->>G: POST /api/v1/users/auth/login {email, password}
    G->>U: POST /users/auth/login (no auth filter)
    U->>U: Check BCrypt hash, sign JWT (sub = userId)
    U-->>C: JWT access token

    C->>G: GET /api/v1/posts/core/42<br/>Authorization: Bearer <JWT>
    G->>G: AuthenticationFilter checks signature and expiry
    G->>S: GET /posts/core/42 + header X-User-Id: <userId>
    S->>S: RequestInterceptor puts userId in AuthContextHolder (ThreadLocal)
    S-->>C: 200 OK
```

How it works:

1. **User Service** signs an HS256 JWT. The subject is the user ID, there is an `email` claim, and the token is valid for **100 minutes**.
2. **API Gateway** runs `AuthenticationFilter` on the posts and connections routes. A missing, malformed or expired token gets **401 Unauthorized**. A valid token is turned into an `X-User-Id` header, and the request is forwarded with `StripPrefix=2`, which removes `/api/v1`.
3. **Downstream services never parse JWTs.** A Spring MVC `RequestInterceptor` reads `X-User-Id` into a `ThreadLocal` (`AuthContextHolder`) and clears it once the request completes.
4. **Service-to-service calls keep the identity.** A Feign `RequestInterceptor` copies the current user ID into the `X-User-Id` header of outgoing Feign calls.

### Creating a post

```mermaid
sequenceDiagram
    autonumber
    participant C as Client
    participant P as Posts Service
    participant UP as Uploader Service
    participant CL as Cloudinary
    participant CS as Connections Service
    participant K as Kafka
    participant N as Notification Service

    C->>P: POST /posts/core (multipart: post JSON + file)
    P->>UP: Feign POST /uploads/file
    UP->>CL: upload(bytes)
    CL-->>UP: secure_url
    UP-->>P: image URL
    P->>P: Save Post(content, imageUrl, userId)
    P->>CS: Feign GET /connections/core/{userId}/first-degree
    CS-->>P: List of connections
    loop for each connection
        P->>K: PostCreated → post_created_topic
    end
    K->>N: PostCreated
    N->>N: Save Notification for that connection
    P-->>C: 201 Created (PostDto)
```

---

## Event-Driven Flows (Kafka)

Kafka runs in **KRaft mode** (no ZooKeeper). Message keys are `Long` and values are JSON (`JsonSerializer` / `JsonDeserializer`). Topics are created at startup as `NewTopic` beans, each with **3 partitions** and replication factor 1.

| Topic | Producer | Consumer | Payload | Effect |
|---|---|---|---|---|
| `user_created_topic` | User Service (after sign-up) | Connections Service | `UserCreatedEvent { userId, name }` | Creates a `(:Person)` node in Neo4j, so the user exists in the graph |
| `post_created_topic` | Posts Service (one event per first-degree connection) | Notification Service | `PostCreated { ownerUserId, postId, userId, content }` | Saves a notification: *"Your connection with ID X has created this post: …"* |
| `post_liked_topic` | Posts Service (on like) | Notification Service | `PostLiked { postId, ownerUserId, likedByUserId }` | Saves a notification for the post owner: *"User with ID X has liked your post with ID Y"* |

Each consumer uses its application name as the consumer group (`spring.application.name`) with `auto-offset-reset: earliest`. The JSON deserializer only trusts `com.anshkapil.linkedInProject.*` packages, which is why consumers keep a copy of each event class under the **producer's package name** (for example, `notification-service/.../postsService/event/PostCreated.java`).

---

## Data Model

### PostgreSQL (JPA, `ddl-auto: update`)

```mermaid
erDiagram
    USERS {
        bigint id PK
        varchar name
        varchar email UK
        varchar password "BCrypt hash"
    }
    POST {
        bigint id PK
        varchar content
        varchar image_url "Cloudinary URL"
        bigint user_id
        timestamp created_at
    }
    POST_LIKES {
        bigint id PK
        bigint user_id
        bigint post_id
    }
    NOTIFICATION {
        bigint id PK
        bigint user_id "recipient"
        text message
        timestamp created_at
    }
```

Each table lives in a **different database** (`userdb`, `postsdb`, `notificationdb`). Cross-service references such as `post.user_id` are plain IDs, not foreign keys, because each service owns its own data.

### Neo4j (connection graph)

```
(:Person {userId, name})
(:Person)-[:REQUESTED_TO]->(:Person)   // pending request, has a direction
(:Person)-[:CONNECTED_TO]-(:Person)    // accepted connection, read in both directions
```

Main Cypher queries in `PersonRepository`:

| Operation | Query idea |
|---|---|
| First-degree connections | `MATCH (a:Person)-[:CONNECTED_TO]-(b:Person) WHERE a.userId = $userId RETURN b` |
| Send request | `MERGE (p1)-[:REQUESTED_TO]->(p2)` |
| Accept request | Delete the `REQUESTED_TO` edge, then `CREATE (p1)-[:CONNECTED_TO]->(p2)` |
| Reject request | Delete the `REQUESTED_TO` edge |

A graph database fits here because questions like "who is connected to whom" and "connections of connections" are simple edge walks in Neo4j, where SQL would need recursive self-joins.

---

## API Reference

All public endpoints go through the gateway at `http://localhost:8080` (local) or the Ingress IP (Kubernetes). 🔒 means `Authorization: Bearer <token>` is required.

### Auth — User Service

| Method | Endpoint | Body | Response |
|---|---|---|---|
| `POST` | `/api/v1/users/auth/signup` | `{ "name", "email", "password" }` | `201` → `{ id, name, email }` |
| `POST` | `/api/v1/users/auth/login` | `{ "email", "password" }` | `200` → JWT token (plain string) |

### Posts — Posts Service 🔒

| Method | Endpoint | Description |
|---|---|---|
| `POST` | `/api/v1/posts/core` | Create a post. **Multipart**: part `post` (JSON `{ "content": "..." }`) and part `file` (image) |
| `GET` | `/api/v1/posts/core/{postId}` | Get one post |
| `GET` | `/api/v1/posts/core/users/{userId}/allPosts` | Get all posts by a user |
| `POST` | `/api/v1/posts/likes/{postId}` | Like a post → `204` (`400` if already liked) |
| `DELETE` | `/api/v1/posts/likes/{postId}` | Unlike a post → `204` (`400` if not liked) |

### Connections — Connections Service 🔒

| Method | Endpoint | Description |
|---|---|---|
| `GET` | `/api/v1/connections/core/{userId}/first-degree` | List a user's direct connections |
| `POST` | `/api/v1/connections/core/request/{userId}` | Send a connection request to `userId` |
| `POST` | `/api/v1/connections/core/accept/{userId}` | Accept a request **from** `userId` |
| `POST` | `/api/v1/connections/core/reject/{userId}` | Reject a request **from** `userId` |

### Internal only (not routed through the gateway)

| Method | Endpoint | Called by |
|---|---|---|
| `POST` | `uploader-service /uploads/file` (multipart `file`) → image URL | Posts Service (Feign) |

### Example session (curl)

```bash
# 1. Sign up two users
curl -X POST localhost:8080/api/v1/users/auth/signup -H "Content-Type: application/json" \
     -d '{"name":"Alice","email":"alice@mail.com","password":"pass123"}'
curl -X POST localhost:8080/api/v1/users/auth/signup -H "Content-Type: application/json" \
     -d '{"name":"Bob","email":"bob@mail.com","password":"pass123"}'

# 2. Log in as Alice and keep the token
TOKEN=$(curl -s -X POST localhost:8080/api/v1/users/auth/login -H "Content-Type: application/json" \
     -d '{"email":"alice@mail.com","password":"pass123"}')

# 3. Alice sends Bob (userId 2) a connection request
curl -X POST localhost:8080/api/v1/connections/core/request/2 -H "Authorization: Bearer $TOKEN"

# 4. Create a post with an image
curl -X POST localhost:8080/api/v1/posts/core -H "Authorization: Bearer $TOKEN" \
     -F 'post={"content":"Hello LinkedIn!"};type=application/json' \
     -F 'file=@./photo.jpg'
```

### Error format

Every service has a `@RestControllerAdvice` that returns errors in the same shape:

```json
{
  "timeStamp": "2026-06-30T20:15:42.123",
  "error": "Post not found with ID: 99",
  "statusCode": "NOT_FOUND"
}
```

`ResourceNotFoundException` → 404, `BadRequestException` → 400, any other `RuntimeException` → 500.

---

## Tech Stack

| Area | Technology |
|---|---|
| Language | Java 21 |
| Framework | Spring Boot 4.1, Spring Web MVC, Spring Data JPA, Spring Data Neo4j |
| Microservices | Spring Cloud 2025.1: Gateway (WebFlux), Netflix Eureka, OpenFeign |
| Security | JWT (jjwt, HS256), BCrypt password hashing, gateway-level auth filter |
| Messaging | Apache Kafka (Confluent 7.5, KRaft mode), Spring Kafka |
| Databases | PostgreSQL 17 (users, posts, notifications), Neo4j 5.26 (connections graph) |
| Media | Cloudinary |
| Mapping / boilerplate | ModelMapper, Lombok |
| Containers | Jib Maven plugin (no Dockerfiles needed), Docker Compose |
| Orchestration | Kubernetes on Google Kubernetes Engine (Deployments, StatefulSets, Services, GCE Ingress) |

---

## Project Structure

```
LinkedIn-Backend/
├── APIGateway/              # Spring Cloud Gateway + JWT AuthenticationFilter
├── DiscoverServer/          # Eureka server
├── userService/             # Auth: signup/login, JWT, BCrypt, Kafka producer
├── postsService/            # Posts and likes, Feign clients, Kafka producer
├── ConnectionsService/      # Neo4j graph, Kafka consumer (user_created)
├── notification-service/    # Kafka consumer (post_created, post_liked)
├── uploader-service/        # Cloudinary uploads
├── init-db/init.sql         # Creates userDB, postsDB, notificationDB
├── docker-compose.yml       # Local PostgreSQL + Kafka
└── k8s/                     # Kubernetes manifests
    ├── *-db.yml             # StatefulSets for the 3 PostgreSQL DBs + Neo4j
    ├── kafka.yml            # 2-node KRaft Kafka StatefulSet
    ├── *-service.yml        # Deployment + ClusterIP Service per microservice
    ├── api-gateway.yml
    └── ingress.yml          # GCE Ingress → api-gateway
```

Each service follows the same layered layout:

```
controller/  → REST endpoints
service/     → business logic
repository/  → Spring Data JPA / Neo4j repositories
entity/      → JPA entities / Neo4j nodes
dto/         → request and response objects
event/       → Kafka event payloads
consumer/    → @KafkaListener classes
client/      → OpenFeign clients
auth/        → X-User-Id interceptors + AuthContextHolder
exception/   → custom exceptions + GlobalExceptionHandler
config/      → beans (ModelMapper, Kafka topics, Cloudinary)
```

---

## Running Locally

### Prerequisites

- JDK 21
- Docker and Docker Compose
- A free [Cloudinary](https://cloudinary.com/) account (for image uploads)

### 1. Start the infrastructure

```bash
# PostgreSQL on localhost:7001 (creates the three databases) + Kafka on localhost:9092
docker compose up -d

# Neo4j is not in docker-compose yet, so run it on its own
docker run -d --name neo4j -p 7474:7474 -p 7687:7687 \
  -e NEO4J_AUTH=neo4j/password neo4j:5.26-community
```

### 2. Choose a JWT secret

The User Service signs tokens and the API Gateway verifies them, so both need the **same** `JWT_SECRET`. It must be at least 32 characters long. Generate one and keep it out of Git:

```bash
openssl rand -hex 32
```

### 3. Start the services in this order

Each service has a Maven wrapper. Run each one in its own terminal, from the project root:

```bash
# 1. Service registry (wait until it is up at http://localhost:8761)
cd DiscoverServer && ./mvnw spring-boot:run

# 2. Business services
cd userService && JWT_SECRET=<your-jwt-secret> DB_USERNAME=testUser DB_PASSWORD=testPassword ./mvnw spring-boot:run
cd postsService && DB_USERNAME=testUser DB_PASSWORD=testPassword ./mvnw spring-boot:run
cd notification-service && DB_USERNAME=testUser DB_PASSWORD=testPassword ./mvnw spring-boot:run

cd ConnectionsService && ./mvnw spring-boot:run -Dspring-boot.run.arguments="\
  --spring.neo4j.uri=bolt://localhost:7687 \
  --NEO4J-USERNAME=neo4j --NEO4J-PASSWORD=password"

cd uploader-service && CLOUDINARY_CLOUD_NAME=<your-cloud> CLOUDINARY_API_KEY=<your-key> \
  CLOUDINARY_API_SECRET=<your-secret> ./mvnw spring-boot:run

# 3. Gateway, started last
cd APIGateway && JWT_SECRET=<your-jwt-secret> ./mvnw spring-boot:run
```

> `NEO4J-USERNAME` and `NEO4J-PASSWORD` contain a hyphen, so most shells cannot set them as environment variables. Pass them as command-line arguments as shown above.
>
> The Connections Service creates a unique constraint on `Person.userId` at startup. If your Neo4j database already has two `Person` nodes with the same `userId`, remove the duplicates first, otherwise the service will not start.

Open the Eureka dashboard at **http://localhost:8761**. All services should be listed there. Then send requests to **http://localhost:8080**.

---

## Configuration

| Variable | Used by | Description |
|---|---|---|
| `DB_USERNAME`, `DB_PASSWORD` | user, posts, notification | PostgreSQL credentials (`testUser` / `testPassword` with docker-compose) |
| `DB_SERVER`, `DB_NAME` | user, posts, notification, connections (`k8s` profile) | Database host and name inside the cluster |
| `NEO4J-USERNAME`, `NEO4J-PASSWORD` | connections | Neo4j credentials |
| `CLOUDINARY_CLOUD_NAME`, `CLOUDINARY_API_KEY`, `CLOUDINARY_API_SECRET` | uploader | Cloudinary credentials. On Kubernetes they come from the `cloudinary-secret` Secret |
| `JWT_SECRET` | user, gateway | HMAC secret, at least 32 characters. **Must match** in both services. On Kubernetes both read it from the `jwt-secret` Secret |
| `SPRING_PROFILES_ACTIVE=k8s` | all | Turns off Eureka, switches to Kubernetes DNS URIs and in-cluster Kafka (`kafka:9092`) |
| `*_SERVICE_URI` | gateway, posts | Override service URLs. Defaults to Eureka load-balanced `lb://SERVICE-NAME` |

---

## Building Docker Images

Images are built with **Google Jib**, so no Dockerfile or local Docker daemon is needed for the build. Images are tagged `docker.io/anshkapil47/linkedin-app-<service>:<version>`.

```bash
cd userService
./mvnw compile jib:build          # build and push to Docker Hub
# or
./mvnw compile jib:dockerBuild    # build into the local Docker daemon
```

Do the same for `postsService`, `ConnectionsService`, `notification-service`, `uploader-service` and `APIGateway`. The Discovery Server is not needed on Kubernetes.

---

## Deploying to Kubernetes

The `k8s/` manifests target **Google Kubernetes Engine**.

| Kind | Resources |
|---|---|
| **StatefulSet + headless Service** | `user-db`, `posts-db`, `notification-db` (PostgreSQL 17), `connections-db` (Neo4j 5.26), `kafka` (2 brokers in KRaft mode, each acting as broker and controller) |
| **Deployment + ClusterIP Service** | `user-service`, `posts-service`, `connections-service`, `notification-service`, `uploader-service`, `api-gateway` (each exposed on port 80) |
| **Ingress** | GCE Ingress sending `/` to `api-gateway:80` |

Every Deployment sets CPU and memory requests and limits (for example, 100m/200Mi requested and 200m/400Mi limit for `user-service`) and runs with `SPRING_PROFILES_ACTIVE=k8s`.

```bash
# 0. Secrets (create them once, never commit the values)
kubectl create secret generic jwt-secret --from-literal=JWT_SECRET="$(openssl rand -hex 32)"
kubectl create secret generic cloudinary-secret \
  --from-literal=CLOUDINARY_CLOUD_NAME=<your-cloud> \
  --from-literal=CLOUDINARY_API_KEY=<your-key> \
  --from-literal=CLOUDINARY_API_SECRET=<your-secret>

# 1. Stateful infrastructure first
kubectl apply -f k8s/user-db.yml -f k8s/posts-db.yml -f k8s/notification-db.yml \
              -f k8s/connections-db.yml -f k8s/kafka.yml

# 2. Microservices
kubectl apply -f k8s/user-service.yml -f k8s/posts-service.yml \
              -f k8s/connections-service.yml -f k8s/notification-service.yml \
              -f k8s/uploader-service.yml -f k8s/api-gateway.yml

# 3. Public entry point
kubectl apply -f k8s/ingress.yml

kubectl get pods
kubectl get ingress myingress   # use the ADDRESS column as the base URL
```

---

## Design Decisions

- **Auth is checked once, at the edge.** Only the gateway checks JWT signatures. Internal services trust the `X-User-Id` header, which keeps them simple and stateless. This assumes services are reachable only from inside the cluster (ClusterIP).
- **Database-per-service.** Each service owns its schema, so services can be deployed and scaled separately, and no service can reach into another's tables.
- **Polyglot persistence.** Relational data goes to PostgreSQL; the social graph goes to Neo4j, where relationship walks are cheap.
- **Events for side effects.** Sign-up does not call the Connections Service directly. It publishes an event. If the Connections Service is down, Kafka keeps the event and the node is created once the service is back.
- **Fan-out on write for notifications.** When a post is created, one event is sent per connection, so each notification is ready to read later.
- **Discovery that fits the environment.** Eureka is used locally; Kubernetes DNS is used in the cluster, with no registry to run.

---

## Known Gaps and Roadmap

- [ ] Add gateway routes for `notification-service` and a read endpoint for a user's notifications.
- [ ] Add Neo4j to `docker-compose.yml` so local setup is a single command.
- [ ] Move the database passwords in `k8s/*.yml` into Kubernetes Secrets instead of committed YAML.
- [ ] Features planned for the graph: mutual connections, 2nd and 3rd-degree suggestions ("People You May Know"), a feed service, comments.
- [ ] Add resilience (Resilience4j circuit breakers on Feign calls), distributed tracing, and centralized config.
- [ ] Add integration tests with Testcontainers (PostgreSQL, Kafka, Neo4j).

---

## Author

**Ansh Kapil** — [GitHub @AnshKapil-47](https://github.com/AnshKapil-47)