<picture>
  <source media="(prefers-color-scheme: dark)" srcset=".github/images/banner-dark.svg">
  <img src=".github/images/banner-light.svg" alt="HexOrders. An order API that loses nothing when Kafka goes down." width="100%">
</picture>

[![CI](https://img.shields.io/github/actions/workflow/status/SebastianOrtiz2194/hexorders/ci.yml?branch=main&label=CI)](https://github.com/SebastianOrtiz2194/hexorders/actions/workflows/ci.yml)
![Java 21](https://img.shields.io/badge/Java-21-0F766E)
![Spring Boot 4](https://img.shields.io/badge/Spring_Boot-4-0F766E)
[![MIT license](https://img.shields.io/badge/License-MIT-4E6664)](LICENSE)

HexOrders is a REST API that creates orders and moves them through their lifecycle. It is built with **hexagonal architecture** and **domain-driven design**: the order rules are plain Java, and PostgreSQL, Redis and Kafka sit behind ports.

## How it works

```mermaid
flowchart LR
    client([Client]) -- create --> api[REST API]
    api -- "one<br>transaction" --> db[("PostgreSQL<br>order + event")]
    db -- outbox --> kafka[[Kafka]]
    kafka -- consumer --> cache[(Redis)]
    client -- read --> cache
```

An order and its event are saved together, so creating an order never waits for Kafka. The event then fills the cache, so the first read already comes from Redis. Without a copy there, reads go to PostgreSQL.

| Layer | What it holds | Depends on |
|---|---|---|
| [`domain`](src/main/java/com/oms/domain) | Orders, their rules and their status changes | No other layer |
| [`application`](src/main/java/com/oms/application) | One service per use case, and the ports they need | `domain` |
| [`infrastructure`](src/main/java/com/oms/infrastructure) | REST, PostgreSQL, Redis, Kafka and security | Both |

### Worth a look in the code

- **No event is lost when Kafka is down.** They wait in an outbox until Kafka confirms them. After a crash an event can arrive twice, and the second copy never replaces a newer order in the cache. [Code](src/main/java/com/oms/infrastructure/adapter/output/messaging/OutboxRelay.java) · [Test](src/test/java/com/oms/infrastructure/fullstack/KafkaOutageIT.java)
- **A late event can't bring an old status back.** Redis compares versions in one atomic step. [Code](src/main/java/com/oms/infrastructure/adapter/output/cache/RedisOrderAdapter.java) · [Test](src/test/java/com/oms/infrastructure/fullstack/OrderLifecycleIT.java)
- **Two updates at once can't overwrite each other.** One wins and the other gets a `409`. [Code](src/main/java/com/oms/infrastructure/adapter/output/persistence/JpaOrderRepository.java) · [Test](src/test/java/com/oms/infrastructure/persistence/PostgresOrderAdapterIT.java)
- **One bad message never stops the others.** It moves to a dead-letter topic with its original bytes. [Code](src/main/java/com/oms/infrastructure/config/KafkaConfig.java) · [Test](src/test/java/com/oms/infrastructure/fullstack/UnreadableEventIT.java)
- **One trace covers the request and its event**, even across the outbox. [Code](src/main/java/com/oms/infrastructure/adapter/output/messaging/OutboxOrderEventPublisher.java) · [Test](src/test/java/com/oms/infrastructure/fullstack/OrderTracingIT.java)
- **The use cases don't know Spring.** A test fails if one of them gets a Spring annotation. [Code](src/main/java/com/oms/infrastructure/config/BeanConfig.java) · [Test](src/test/java/com/oms/application/service/ApplicationServiceStereotypeTest.java)

## Run it

You only need Docker.

```bash
git clone https://github.com/SebastianOrtiz2194/hexorders.git
cd hexorders
docker compose up -d
```

The first time takes a few minutes. Then open:

| Address | What it is |
|---|---|
| [localhost:8080/swagger-ui.html](http://localhost:8080/swagger-ui.html) | API documentation. Get a token with `admin` / `admin123`, then press **Authorize** |
| [localhost:16686](http://localhost:16686) | Traces, in Jaeger |
| [localhost:8090](http://localhost:8090) | Topics and messages, in Kafka UI |

To stop, run `docker compose down`. Add `-v` to delete the data too.

<details>
<summary><b>Run it for development</b></summary>

<br>

This also needs JDK 21. Start only what the application uses, then the application:

```bash
docker compose up -d postgres redis kafka jaeger
./mvnw spring-boot:run
```

</details>

<details>
<summary><b>Settings</b></summary>

<br>

Both ways of running use the `local` profile, which needs no settings. To change a port or a password, put the variable in a `.env` file in the project root. The names are in [`docker-compose.yml`](docker-compose.yml) and [`application.yml`](src/main/resources/application.yml).

Without the `local` profile, the application starts only when it has its own credentials:

| Variable | Needed | What it is |
|---|---|---|
| `OMS_SECURITY_USER`, `OMS_SECURITY_PASS` | Yes | Username and password |
| `OMS_JWT_SECRET` | Yes | Signs the tokens. At least 32 bytes |
| `OMS_JWT_ISSUER` | No | Issuer of the tokens. `oms` by default |
| `OMS_JWT_EXPIRATION_MINUTES` | No | How long a token lasts. `60` by default |

</details>

## API

| Request | What it does |
|---|---|
| `POST /api/v1/auth/token` | Returns a JWT, which every other request needs |
| `POST /api/v1/orders` | Creates an order |
| `GET /api/v1/orders/{id}` | Returns one order |
| `GET /api/v1/orders` | Lists orders, newest first. Takes `page`, `size` and `status` |
| `PATCH /api/v1/orders/{id}/status` | Moves an order to another status |

An order goes from `PENDING` to `CONFIRMED`, `SHIPPED` and `DELIVERED`. It can be `CANCELLED` at any point before delivery.

To try every request, import [`hexorders.collection.json`](hexorders.collection.json) into **Postman** or **Bruno** and run them in order. The token and the order ID are filled in for you.

<details>
<summary><b>Example, limits and errors</b></summary>

<br>

```bash
TOKEN=$(curl -s http://localhost:8080/api/v1/auth/token -H "Content-Type: application/json" \
  -d '{"username": "admin", "password": "admin123"}' | jq -r .access_token)

curl http://localhost:8080/api/v1/orders \
  -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" \
  -d '{
    "customerName": "Ada Lovelace",
    "items": [
      {"productId": "P-1", "productName": "Keyboard", "quantity": 2, "unitPrice": 150.00}
    ]
  }'
```

| Field | Limit |
|---|---|
| `customerName`, `productId`, `productName` | Required, up to 255 characters |
| `items` | 1 to 100 |
| `quantity` | 1 to 1,000,000 |
| `unitPrice` | Above 0, up to 8 digits and 2 decimals |
| `page`, when listing | 0 to 1,000,000 |
| `size`, when listing | 1 to 100 |

Errors use the standard [Problem Details](https://www.rfc-editor.org/rfc/rfc9457) format:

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

</details>

<details>
<summary><b>Health and metrics</b></summary>

<br>

`/actuator/health` is public and checks PostgreSQL and Redis. Kafka is left out, because orders are accepted without it. `/actuator/prometheus` needs a token or Basic authentication. Besides the metrics of Spring Boot, it has:

| Metric | What it counts |
|---|---|
| `orders_placed_total` | Orders created |
| `orders_cache_reads_total` | Cache reads, by `result`: `hit`, `miss` or `error` |
| `orders_events_sent_total` | Events sent to Kafka, by `result`: `success` or `failure` |
| `orders_events_waiting` | Events still in the outbox |

</details>

## Tests

```bash
./mvnw test     # unit tests
./mvnw verify   # also the integration tests, which need Docker
```

The integration tests start real containers with Testcontainers: PostgreSQL for all of them, and Kafka and Redis too for the ones that follow an order from end to end. CI runs everything on every pull request, and the build fails when line coverage of `domain` and `application` drops below 70%.

## License

[MIT](LICENSE)
