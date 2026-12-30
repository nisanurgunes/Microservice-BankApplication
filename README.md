# Bank Application Microservices

Spring Boot microservices project with Config Server + Eureka + three business services:
- `accounts`
- `cards`
- `loans`

## Tech Stack
- Java 21
- Spring Boot 3.2.4
- Spring Cloud 2023.0.0
- Maven Wrapper (`mvnw`)
- MySQL
- Docker Compose (optional)

## Project Structure
- `accounts/` - Accounts service
- `cards/` - Cards service
- `loans/` - Loans service
- `configserver/` - Centralized configuration service
- `eurekaserver/` - Service discovery
- `gatewayserver/` - API gateway (single entry point)
- `config-repo/` - Externalized environment configs
- `docker-compose/staging/` - Staging compose setup

## Reliability
- **Transactional outbox** (`accounts`, `loans`): the event is written in the same transaction as the data; `OutboxRelay` sends it to Kafka, so no event is lost while Kafka is down. Delivery is at-least-once, so consumers are idempotent.
- **Loan Saga**: `loans` creates a `PENDING` loan -> `accounts` credits the balance -> the loan becomes `ACTIVE`, or `CANCELLED` if the credit is not possible.
- **Idempotency**: `POST /loans/create` accepts an optional `Idempotency-Key` header; unique indexes stop duplicate customers, cards and loan payments.
- **Circuit breaker** (`accounts` -> `cards`/`loans`): `/accounts/customer-details` still answers when one of them is down (`cardStatus` / `loanStatus`: `READY`, `NOT_FOUND`, `UNAVAILABLE`).
- **SOAP** account statement: `POST /ws`, WSDL at `/ws/statement.wsdl`.

## Security
Every request through the gateway needs a JWT. Get one with `POST /auth/token` (`{"username": "...", "password": "..."}`) and send it as `Authorization: Bearer <accessToken>`. It is valid for 30 minutes.

| User | Role | Can do |
|---|---|---|
| `calisan` | `USER` | Read, and create customers, cards and loans |
| `yonetici` | `ADMIN` | Also update, delete, `/cards/summary` and `/actuator` |

Local passwords are in `gatewayserver/src/main/resources/application-local.yml`. Elsewhere set `BANK_USER_PASSWORD`, `BANK_ADMIN_PASSWORD` and `JWT_PRIVATE_KEY`; a user without a password is not created. Create the key once and pass the file's content:

```bash
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out jwt-private-key.pem
```

Do not commit this file. Without a key the gateway creates a temporary one, and tokens stop working when it restarts.

`accounts`, `cards` and `loans` check the token again with the same rules, so calling their ports directly does not bypass the login. Only the gateway holds the private key; the services read the public key from `GET /auth/jwks` (`JWT_JWK_SET_URI`), so they can verify tokens but not create them. `accounts` passes the caller's token on when it calls `cards` and `loans`. Kafka messages carry no token.

Health checks, `/actuator/prometheus` and the Swagger pages of the services are open. In Swagger UI use **Authorize** to enter a token.

## Tests
`mvn verify` runs all tests. Integration tests start MySQL with Testcontainers and an embedded Kafka; they are skipped when Docker is not running.

## Kubernetes
```bash
kubectl create namespace bank
kubectl -n bank create secret generic bank-db --from-literal=root-password='<password>'
kubectl -n bank create secret generic bank-auth --from-file=jwt-private-key=jwt-private-key.pem \
  --from-literal=user-password='<password>' --from-literal=admin-password='<password>'
kubectl apply -k k8s
```
The images must be built from this code and pushed first.

## Default Ports
- Config Server: `8071`
- Eureka Server: `8070`
- Gateway Server: `8072`
- Accounts Service: `8080`
- Loans Service: `8090`
- Cards Service: `9000`

MySQL ports used in local profile:
- `accountsdb`: `3307`
- `cardsdb`: `3308`
- `loansdb`: `3309`

## Run Locally (Recommended for Development)
The service defaults are configured for `local` profile in `accounts`, `cards`, and `loans`.

### 1) Start databases
Start only DB containers:

```bash
docker compose -f docker-compose/staging/docker-compose.yml up -d accountsdb cardsdb loansdb
```

### 2) Start infrastructure services
Run in separate terminals:

```bash
cd configserver
./mvnw spring-boot:run
```

```bash
cd eurekaserver
./mvnw spring-boot:run
```

### 3) Start business services
Run each in separate terminals:

```bash
cd accounts
./mvnw spring-boot:run
```

```bash
cd cards
./mvnw spring-boot:run
```

```bash
cd loans
./mvnw spring-boot:run
```

## Run Full Stack with Docker Compose
From project root:

```bash
docker compose -f docker-compose/staging/docker-compose.yml up -d
```

The gateway image must exist locally or on Docker Hub. To build it locally:

```bash
mvn -pl gatewayserver compile jib:dockerBuild
```

Requests through the gateway: `http://localhost:8072/accounts/...`, `/loans/...` and `/cards/...`
(`/cards/fetch` is forwarded to the cards service as `/api/fetch`).

## Health Checks
- Config Server: `http://localhost:8071/actuator/health`
- Eureka Server: `http://localhost:8070/actuator/health`
- Gateway Server: `http://localhost:8072/actuator/health`
- Accounts: `http://localhost:8080/actuator/health`
- Loans: `http://localhost:8090/actuator/health`
- Cards: `http://localhost:9000/actuator/health`

## Common Issue
If you see `UnknownHostException: cardsdb` or `UnknownHostException: loansdb` while running from IDE:
- You are using a Docker hostname outside Docker network.
- Use `local` profile and `localhost` DB URLs (already configured in `application-local.yml` files).
- Make sure MySQL is running on the expected local ports (`3308`, `3309`).

## Build
Build all modules from root:

```bash
./mvnw clean install
```
