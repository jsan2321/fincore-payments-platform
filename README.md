# FinCore — Payments & Intelligent Transaction Monitoring Platform

Simulated PEN payments and event-driven transaction monitoring platform built with **Java 21**, **Spring Boot**, **PostgreSQL**, **Floci** (open-source local AWS emulation), **plain Java AWS Lambdas**, **Terraform**, and **Amazon Bedrock**.

## Architecture overview

FinCore is organized as a monorepo with independent bounded contexts and zero shared runtime libraries—cross-service contracts are shared exclusively as JSON Schemas under [`contracts/events/`](contracts/events/):

- **Payments (`services/payments`)** — Spring Boot (`4.1.3`) service owning the PostgreSQL `payments` schema:
  - **Double-entry ledger & ACID integrity:** Every transfer or deposit records an immutable `transfers` row, balanced `DEBIT`/`CREDIT` `ledger_entries` (protected by `UPDATE`/`DELETE` triggers and `CHECK` constraints), wallet balance updates, an idempotency record, and an outbox row in a single database transaction.
  - **Concurrency control:** Wallets are locked in deterministic ascending UUID order (`SELECT ... FOR UPDATE`) with bounded transient deadlock/serialization retries.
  - **Idempotency:** Money-moving `POST` endpoints require `Idempotency-Key` with SHA-256 request fingerprinting, replay responses (`Idempotency-Replayed: true`), and `409` conflict protection.
  - **Transactional Outbox:** `TransferCompleted` v1 events are polled with `FOR UPDATE SKIP LOCKED` and published to SQS (`q-payments-to-risk`).
  - **Isolated `accounts` module (MVP):** Exposes account creation, listing, and freeze/unfreeze behind `AccountRegistryPort` without ever storing or returning balances.
- **Risk & Alerts (`services/risk-alerts`)** — Plain Java 21 Lambdas (`risk-core`, `risk-scorer`, `alerts-api`, zero Spring) with deterministic rule scoring (`v1`), Welford behavior baselines, atomic DynamoDB `TransactWriteItems` + `ProcessedEvent` deduplication, data-minimized `AiExplainer` (`StubExplainer` + `BedrockExplainer` with 15-case golden set), analyst alert workflow, and S3 daily reports (`contracts/openapi/risk-alerts.v1.yaml`).
- **CI/CD & AWS Infrastructure (`infrastructure/`, `.github/workflows/`)** — Two-stack Terraform (`persistent` for ECR/OIDC/Cognito/Budgets + `ephemeral` for VPC without NAT Gateway, RDS, ECS Fargate, API Gateway HTTP API, SQS/DLQ, DynamoDB, Java 21 Lambdas, Bedrock Guardrail, S3 reports, and CloudWatch alarms/dashboard), plus hardened GitHub Actions (`ci.yml`, `deploy.yml`, `destroy.yml`, `codeql.yml`) using AWS OIDC.
- **Local AWS emulation (`docker-compose.yml`)** — PostgreSQL 16, **Floci** (`floci/floci:2.6.0` on `:4566` for SQS, DynamoDB, and S3), local RS256 JWKS/JWT issuer (`dev-jwt` on `:8090`), Payments (`:8080`), `risk-scorer-local`, and `alerts-api-local` (`:8081`).

## Repository layout

```text
.
├── .github/                  # Dependabot config & GitHub Actions workflows
├── contracts/
│   ├── events/               # JSON Schemas (draft 2020-12) & valid/invalid fixtures
│   └── openapi/              # Exported OpenAPI 3 specs (payments.v1.yaml)
├── infrastructure/           # Terraform persistent & ephemeral stacks
├── scripts/                  # Floci bootstrap, dev JWT issuer/minter, reconcile.sql
├── services/
│   ├── payments/             # Spring Boot Payments service (Maven Wrapper)
│   └── risk-alerts/          # Plain Java 21 Lambdas reactor (Maven Wrapper)
├── tests/e2e/                # Load & end-to-end test scripts
└── docker-compose.yml        # Local PostgreSQL + Floci + dev-jwt + Payments stack
```

## Quickstart (local stack)

**Prerequisites:** Docker Desktop (or Docker Engine + Compose v2) and JDK 21 (Maven Wrapper is bundled).

### 1. Start the local stack

```bash
docker compose up --build -d
```

This starts:
- `postgres` (`:5432`) — PostgreSQL 16 (`fincore` DB, `payments` schema migrated by Flyway + local demo accounts `FC0000000001`–`FC0000000003`)
- `floci` (`:4566`) + `floci-init` — bootstraps `q-payments-to-risk` (+ DLQ), DynamoDB tables, and S3 bucket `fincore-reports-local`
- `dev-jwt` (`:8090`) — local RS256 JWKS server (`/.well-known/jwks.json`)
- `payments` (`:8080`) — Payments API & Swagger UI (`http://localhost:8080/swagger-ui.html`)
- `risk-scorer-local` — polls Floci `q-payments-to-risk` and invokes `RiskScorerHandler`
- `alerts-api-local` (`:8081`) — Risk & Alerts HTTP API (`LocalHttpServer` -> `AlertsApiHandler`)

### 2. Mint local dev JWTs

**PowerShell:**
```powershell
$CUST_A = .\scripts\mint-token.ps1 -Sub "11111111-1111-1111-1111-111111111111" -Group CUSTOMER
$ADMIN  = .\scripts\mint-token.ps1 -Sub "44444444-4444-4444-4444-444444444444" -Group ADMIN
```

**Bash:**
```bash
export CUST_A=$(./scripts/mint-token.sh --sub 11111111-1111-1111-1111-111111111111 --group CUSTOMER)
export ADMIN=$(./scripts/mint-token.sh --sub 44444444-4444-4444-4444-444444444444 --group ADMIN)
```

### 3. Run a quick deposit & transfer

```bash
# Fund seeded account FC0000000001 (Admin)
curl -X POST http://localhost:8080/v1/deposits \
  -H "Authorization: Bearer $ADMIN" \
  -H "Idempotency-Key: 11111111-2222-4333-8444-555555555551" \
  -H "Content-Type: application/json" \
  -d '{"destinationAccountNumber":"FC0000000001","amount":"300.00","currency":"PEN","reference":"Demo funding"}'

# Transfer 120.00 PEN to FC0000000002 (Customer A)
curl -X POST http://localhost:8080/v1/transfers \
  -H "Authorization: Bearer $CUST_A" \
  -H "Idempotency-Key: 11111111-2222-4333-8444-555555555552" \
  -H "Content-Type: application/json" \
  -d '{"sourceAccountId":"10000001-0000-4000-8000-000000000001","destinationAccountNumber":"FC0000000002","amount":"120.00","currency":"PEN","reference":"Demo transfer"}'
```

### 4. Run ledger reconciliation

```bash
docker exec -i fincore-postgres psql -U payments_app -d fincore < scripts/reconcile.sql
```

All four checks (negative non-system balances, unbalanced transfers, wallet-vs-ledger mismatches, missing outbox events) must return `0 rows`.

## REST endpoints (Payments MVP)

| Method | Path | Role | Notes |
|---|---|---|---|
| `POST` | `/v1/accounts` | `CUSTOMER` | Open a PEN account (max 5 per customer) |
| `GET` | `/v1/accounts`, `/v1/accounts/{id}` | `CUSTOMER`, `ADMIN` | List or read accounts (no balance exposed) |
| `PATCH` | `/v1/accounts/{id}/status` | `ADMIN` | Transition account between `ACTIVE` and `FROZEN` |
| `POST` | `/v1/deposits` | `ADMIN` | Credit account from `TREASURY` (`Idempotency-Key` required) |
| `POST` | `/v1/transfers` | `CUSTOMER` | Atomic PEN transfer (`Idempotency-Key` required) |
| `GET` | `/v1/transfers`, `/v1/transfers/{id}` | `CUSTOMER`, `ADMIN` | Filtered, cursor-paginated transfer queries |
| `GET` | `/v1/wallets/{accountId}` | `CUSTOMER`, `ADMIN` | Wallet balance |
| `GET` | `/v1/wallets/{accountId}/ledger` | `CUSTOMER`, `ADMIN` | Cursor-paginated ledger entries |
| `GET` | `/actuator/health/readiness` | Public | Liveness / readiness probe |

All 4xx/5xx responses use RFC 9457 `application/problem+json` with `code` and `correlationId`. See [`contracts/openapi/payments.v1.yaml`](contracts/openapi/payments.v1.yaml) for the full OpenAPI 3 specification.

## Build & verification

Each service builds and verifies independently (Spotless formatting, Checkstyle, JUnit 5, ArchUnit boundary checks, JSON Schema contract validation, Testcontainers PostgreSQL & Floci integration/concurrency suites, and JaCoCo domain coverage):

```bash
# Payments (unit, ArchUnit, contract, Testcontainers PostgreSQL + Floci ITs, JaCoCo >= 80%)
./services/payments/mvnw -f services/payments/pom.xml verify

# Risk & Alerts (unit, ArchUnit, 100% rules coverage, golden set, Testcontainers Floci ITs)
./services/risk-alerts/mvnw -f services/risk-alerts/pom.xml verify
```
