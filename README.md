# HexOrders

[![CI](https://github.com/SebastianOrtiz2194/hexorders/actions/workflows/ci.yml/badge.svg)](https://github.com/SebastianOrtiz2194/hexorders/actions/workflows/ci.yml)

An order management service in **Java 21** and **Spring Boot 4**, structured with **Hexagonal Architecture (Ports and Adapters)** and **Domain-Driven Design**. The domain is plain Java; PostgreSQL, Redis and Kafka sit behind ports.

---

## Architecture Design

The system enforces a strict separation of concerns to maximize maintainability and testability:
- **Core Domain (`com.oms.domain`)**: Contains the pure business rules (`Order`, `OrderItem`). `Order` is the aggregate root and protects its own rules: `Order.create` rejects an order without a customer name or items and computes the total, while `updateStatus` only accepts the transitions defined in `OrderStatus`. It is framework-agnostic and relies entirely on pure Java.
- **Use Cases & Ports (`com.oms.application`)**: The orchestration layer. Defines the interfaces (Contracts) specifying input requirements (REST Use Cases) and output necessities (Database, Cache, Messaging).
- **Infrastructure Adapters (`com.oms.infrastructure`)**: Pluggable technical modules. Relational storage via Spring Data JPA, caching via Redis, and asynchronous event distribution via Apache Kafka.

---

## Run It

### Everything with Docker
```bash
docker compose up -d
```
This builds the application and starts it with PostgreSQL, Redis, Kafka, Kafka UI and Jaeger. The first time takes a few minutes. The API is at `http://localhost:8080`, and its documentation at `http://localhost:8080/swagger-ui.html`.

### The Application from the Source
For development, start only what the application needs. This way needs **Java 21**:
```bash
docker compose up -d postgres redis kafka jaeger
./mvnw spring-boot:run
```

### Configuration (optional)
Nothing needs to be configured on your machine: both ways use the `local` profile, which has credentials for development.

To change a value, such as a port or a password, create a `.env` file in the project root. Docker Compose and the `local` profile both read it, and Git ignores it. The names of the variables are in `docker-compose.yml` and `src/main/resources/application.yml`.

---

## Security

The API is secured as an **OAuth2 Resource Server** utilizing **JWT Bearer tokens** (HMAC-SHA256). Every request to `/api/v1/**` must present a valid token via the `Authorization: Bearer` header. Authentication is fully stateless — no server-side sessions are held.

### 1. Obtain an Access Token
Exchange the seeded admin credentials at the public token endpoint:
```bash
curl -X POST http://localhost:8080/api/v1/auth/token \
-H "Content-Type: application/json" \
-d '{"username": "admin", "password": "admin123"}'
```
**Expected Response (200 OK):**
```json
{
  "access_token": "eyJhbGciOiJIUzI1NiJ9...",
  "token_type": "Bearer",
  "expires_in": 3600
}
```

### 2. Authorize Requests
Attach the token to every subsequent call:
```bash
TOKEN=<paste access_token here>
curl -H "Authorization: Bearer $TOKEN" http://localhost:8080/api/v1/orders
```

### 3. Credentials Outside Your Machine
Without the `local` profile, the application needs its own credentials and does not start until it has them:

| Variable | Value |
|---|---|
| `OMS_SECURITY_USER`, `OMS_SECURITY_PASS` | The credentials of the only user |
| `OMS_JWT_SECRET` | Signs the tokens, at least 32 bytes |
| `OMS_JWT_ISSUER` | Optional, `oms` by default. Tokens of another issuer are rejected |
| `OMS_JWT_EXPIRATION_MINUTES` | Optional, `60` by default |

A real deployment would leave the tokens to an identity provider, such as Keycloak, and check them with its public key.

---

## Core API Endpoints

### 1. Create a New Order
**Request:**
```bash
curl -X POST http://localhost:8080/api/v1/orders \
-H "Authorization: Bearer $TOKEN" \
-H "Content-Type: application/json" \
-d '{
  "customerName": "John Doe",
  "items": [
    {
      "productId": "PROD-001",
      "productName": "Laptop Mac",
      "quantity": 1,
      "unitPrice": 1200.50
    }
  ]
}'
```
| Field | Limit |
|---|---|
| `customerName`, `productId`, `productName` | Required, up to 255 characters |
| `items` | 1 to 100 |
| `quantity` | 1 to 1,000,000 |
| `unitPrice` | Above 0, up to 8 digits and 2 decimals |

Any other value, or an unknown field, returns **400 Bad Request**.

**System Effects:**
- Stores the order and its `OrderCreatedEvent` in PostgreSQL in one transaction (transactional outbox).
- A background relay sends the event to the `order-events` Kafka topic. If Kafka is down, the order is still accepted and the event is sent once Kafka is back. An event can arrive more than once, never zero times.
- A Kafka consumer reads the event and puts the order in Redis, so the first read already comes from the cache.

**Expected Response (201 Created):**
```json
{
  "id": "313f5c26-e624-4959-af4e-538219477baf",
  "customerName": "John Doe",
  "items": [...],
  "status": "PENDING",
  "totalAmount": 1200.50,
  "createdAt": "2026-04-10T11:48:26.261",
  "updatedAt": "2026-04-10T11:48:26.261"
}
```

### 2. Fetch Order Details (by UUID)
Returns one order from **Redis**, or from PostgreSQL when it is not cached or Redis is down (cache-aside).

**Request:**
```bash
curl -H "Authorization: Bearer $TOKEN" http://localhost:8080/api/v1/orders/{UUID}
```

### 3. List Orders
Returns orders one page at a time, newest first. Add `status` to get only the orders in that status.
**Request:**
```bash
curl -H "Authorization: Bearer $TOKEN" "http://localhost:8080/api/v1/orders?page=0&size=20&status=CONFIRMED"
```
| Parameter | Default | Allowed values |
|---|---|---|
| `page` | `0` | Zero-based page number, `0` or greater |
| `size` | `20` | `1` to `100` |
| `status` | none (all orders) | `PENDING`, `CONFIRMED`, `SHIPPED`, `DELIVERED` or `CANCELLED`, in any letter case |

Any other value returns **400 Bad Request**.

**Expected Response (200 OK):**
```json
{
  "content": [...],
  "currentPage": 0,
  "totalPages": 1,
  "totalElements": 1
}
```

### 4. Update Order Status
Mutates an order's lifecycle utilizing the domain's strict logical state machine.
**Request:**
```bash
curl -X PATCH http://localhost:8080/api/v1/orders/{UUID}/status \
-H "Authorization: Bearer $TOKEN" \
-H "Content-Type: application/json" \
-d '{"status": "CONFIRMED"}'
```
If another request changes the order while this one is being processed, the API returns **409 Conflict** and leaves the order as the other request left it (optimistic locking on a `version` column). Fetch the order again and retry.

The new status is written to Redis too. The cache never replaces an order with an older version of it, so an event that arrives late cannot bring an old status back.

### Errors
Every error has the same format, [Problem Details (RFC 9457)](https://www.rfc-editor.org/rfc/rfc9457), with the content type `application/problem+json`. Invalid values are listed in `errors`:
```json
{
  "title": "Bad Request",
  "status": 400,
  "detail": "The request has invalid values",
  "errors": [
    { "field": "items[0].quantity", "message": "Quantity must be strictly positive" }
  ]
}
```
The one exception is the 401 for a missing or invalid token. It has no body, and its `WWW-Authenticate` header says what is wrong.

---

## Observability

- **Traces:** **OpenTelemetry** sends them to Jaeger. Its page at `http://localhost:16686` shows each request and, in the same trace, the processing of the event it created. The trace is stored with the event in the outbox, so it is not lost while Kafka is down.
- **Logs:** every line has the trace and span ID, for example `[hex-orders,5f1c...,a2b0...]`, so a request and its event can be found with one search.
- **Health:** `http://localhost:8080/actuator/health` is public and says whether PostgreSQL and Redis are up. With a login it shows each one. Kafka is not part of it, because orders are accepted without Kafka.
- **Metrics:** `http://localhost:8080/actuator/prometheus` has the application metrics in Prometheus format. It needs a token, or the username and password with Basic authentication, which Prometheus supports. Besides the ones of Spring Boot, it has:

  | Metric | Meaning |
  |---|---|
  | `orders_placed_total` | Orders created |
  | `orders_cache_reads_total` | Reads of the cache, by `result`: `hit`, `miss` or `error` |
  | `orders_events_sent_total` | Events sent to Kafka, by `result`: `success` or `failure` |
  | `orders_events_waiting` | Events in the outbox. It grows while Kafka is down |

- **Kafka UI:** `http://localhost:8090` shows the topics and their messages.

---

## Tests and Tools
### Automated Tests
Run every test with `./mvnw verify`. CI runs the same build on every pull request and every push to `main`.
- **Unit tests** cover the domain model, the application services, the Kafka consumer, the REST mappers, error handling and JWT authentication. They do not need Docker.
- **Integration tests** (`*IT`) need Docker and start real containers with **Testcontainers**. Most use PostgreSQL 16 and check the Flyway migrations, the persistence adapter and the REST API. `OrderLifecycleIT` adds real Kafka and Redis and follows an order from the request to its event and its cache entry.
- **Coverage:** JaCoCo fails the build when line coverage of the domain and application packages drops below 70%.

### API Collection
`hexorders.collection.json` holds a request for every endpoint. It is in the Postman v2.1 format, which **Postman** and **Bruno** both import.

Run **Get Access Token** first, then the others in order. The collection saves the token and the ID of the created order, so there is nothing to copy. The address of the API is in the `baseUrl` variable.

---
