# FinCore — Payments & Risk Monitoring Platform

FinCore is a simulated PEN (Peruvian sol) payments platform with automatic transaction monitoring. No real money is involved.

- **Payments:** customers hold accounts and send transfers. Every transfer is recorded in a double-entry ledger and is safe to retry.
- **Risk monitoring:** each completed transfer is scored by deterministic rules. Suspicious ones become alerts that a human analyst reviews.
- **AI explanations:** an optional AI layer (Amazon Bedrock) explains why an alert fired. It never decides anything and never blocks a transfer.

**Stack:** Java 21, Spring Boot, PostgreSQL, plain-Java AWS Lambdas, DynamoDB, SQS, S3, Terraform, Amazon Bedrock. Locally, AWS is emulated with **Floci**, so running it costs \$0.

## Contents

1. [Quickstart (run locally)](#quickstart-run-locally)
2. [How it works](#how-it-works)
3. [Repository layout](#repository-layout)
4. [Design details](#design-details)
5. [REST endpoints](#rest-endpoints)
6. [Deploy to AWS (optional)](#deploy-to-aws-optional)
7. [Build and test](#build-and-test)

---

## Quickstart (run locally)

**You need:** Docker Desktop (or Docker Engine + Compose v2) and JDK 21.

**1. Start everything**

```bash
docker compose up --build -d
```

This starts PostgreSQL (`:5432`), Floci (`:4566`, pre-loaded with the queues, tables and bucket), a local token issuer `dev-jwt` (`:8090`), the Payments API (`:8080`, Swagger UI at http://localhost:8080/swagger-ui.html), the risk scorer, and the Risk & Alerts API (`:8081`).

**2. Run the interactive demo**

Open [`scripts/demo.http`](scripts/demo.http) in **IntelliJ HTTP Client** or **VS Code REST Client** and click **▶** on the requests in order. It fetches test tokens, deposits funds, runs transfers (including an idempotency replay and conflict, and a 5-transfer baseline that leads to a `HIGH` alert), reads the risk assessment, asks the analyst Q&A, moves the alert through review, and generates a daily report.

**3. (Optional) Check ledger integrity**

```bash
docker exec -i fincore-postgres psql -U payments_app -d fincore < scripts/reconcile.sql
```

All four checks (negative non-system balances, unbalanced transfers, wallet-vs-ledger mismatches, transfers missing an outbox event) must return `0 rows`.

<details>
<summary>Prefer curl over demo.http?</summary>

```bash
# Mint tokens (use .\scripts\mint-token.ps1 in PowerShell)
export CUST_A=$(./scripts/mint-token.sh --sub 11111111-1111-1111-1111-111111111111 --group CUSTOMER)
export ANALYST=$(./scripts/mint-token.sh --sub 33333333-3333-3333-3333-333333333333 --group ANALYST)
export ADMIN=$(./scripts/mint-token.sh --sub 44444444-4444-4444-4444-444444444444 --group ADMIN)

# Fund seeded account FC0000000001 (Admin)
curl -X POST http://localhost:8080/v1/deposits \
  -H "Authorization: Bearer $ADMIN" \
  -H "Idempotency-Key: 11111111-2222-4333-8444-555555555551" \
  -H "Content-Type: application/json" \
  -d '{"destinationAccountNumber":"FC0000000001","amount":"15000.00","currency":"PEN","reference":"Demo funding"}'

# Transfer 120.00 PEN to FC0000000002 (Customer A)
curl -X POST http://localhost:8080/v1/transfers \
  -H "Authorization: Bearer $CUST_A" \
  -H "Idempotency-Key: 11111111-2222-4333-8444-555555555552" \
  -H "Content-Type: application/json" \
  -d '{"sourceAccountId":"10000001-0000-4000-8000-000000000001","destinationAccountNumber":"FC0000000002","amount":"120.00","currency":"PEN","reference":"Demo transfer"}'

# Inspect risk assessment and OPEN alerts (Analyst)
curl -H "Authorization: Bearer $ANALYST" "http://localhost:8081/v1/risk/assessments/<transferId>"
curl -H "Authorization: Bearer $ANALYST" "http://localhost:8081/v1/alerts?status=OPEN&limit=20"
```

</details>

---

## How it works

1. A customer calls the **Payments** service (Spring Boot + PostgreSQL) to make a transfer. The transfer, its ledger entries, the balance changes and an "outbox" event are saved in **one database transaction**.
2. A background relay publishes that outbox event to an **SQS queue**. Payments never calls the risk service directly.
3. The **risk-scorer** Lambda reads the queue, applies the risk rules, and stores an assessment. If the score is high enough it also creates an **alert** in DynamoDB.
4. An analyst uses the **alerts-api** Lambda to review alerts, ask questions about them, and download daily reports from S3.

```mermaid
flowchart LR
    Client["Client"] -->|Bearer JWT| APIGW["API Gateway (AWS only)"]
    APIGW -->|"/v1/accounts, deposits, transfers, wallets"| Payments["Payments (Spring Boot)"]
    Payments -->|"Transfer + ledger + outbox (one transaction)"| PG[("PostgreSQL")]
    Payments -->|Outbox relay| SQS["SQS queue (+ DLQ)"]
    SQS --> Scorer["risk-scorer Lambda"]
    Scorer --> DDB[("DynamoDB")]
    APIGW -->|"/v1/alerts, assessments, reports"| AlertsAPI["alerts-api Lambda"]
    AlertsAPI --> DDB
    AlertsAPI --> S3[("S3 reports")]
    Scorer -.->|Optional explanation| Bedrock["Amazon Bedrock"]
    AlertsAPI -.->|Optional Q&A| Bedrock
```

The two services share no code. They only agree on versioned JSON Schemas in [`contracts/events/`](contracts/events/), and their HTTP APIs are described in [`contracts/openapi/`](contracts/openapi/).

---

## Repository layout

```text
.
├── .github/
│   ├── dependabot.yml          # Automated dependency updates
│   └── workflows/              # ci.yml, deploy.yml, destroy.yml, codeql.yml
├── contracts/
│   ├── events/                 # JSON Schemas (envelope v1, TransferCompleted, AccountOpened, AccountStatusChanged)
│   └── openapi/                # payments.v1.yaml, risk-alerts.v1.yaml
├── infrastructure/
│   ├── modules/                # Reusable TF modules: secure-s3-bucket, java-lambda
│   ├── persistent/             # One-time AWS setup: ECR, S3 artifacts, OIDC deploy role, Budgets, Cognito
│   └── ephemeral/              # Demo stack you create and destroy: VPC, RDS, ECS, API GW, SQS, DynamoDB, Lambdas, Bedrock
├── scripts/
│   ├── demo.http               # Interactive requests for the local stack (start here)
│   ├── demo-aws.http           # Interactive requests for the live AWS stack
│   ├── bootstrap-tf-state.sh   # One-time Terraform state bucket setup
│   ├── reconcile.sql           # Optional ledger integrity check
│   ├── mint-token.ps1 / .sh    # Optional CLI token helpers (not needed with demo.http)
│   └── dev-jwt/, floci-bootstrap.sh, smoke-aws.sh, post-destroy-verify.sh   # Used automatically by Docker/CI
├── services/
│   ├── payments/               # Spring Boot Payments service (Maven Wrapper)
│   └── risk-alerts/            # Plain Java 21 Lambdas: risk-core, risk-scorer, alerts-api
├── tests/e2e/                  # End-to-end test directory
└── docker-compose.yml          # Local stack
```

---

## Design details

### Payments (`services/payments`)

- **Double-entry ledger:** every transfer or deposit writes one immutable `transfers` row and one `DEBIT` plus one `CREDIT` in `ledger_entries` (`NUMERIC(19,4)`). Update/delete triggers keep these tables append-only. Only the seeded `TREASURY` wallet (`FC0000000000`) may go negative.
- **Single transaction:** transfer, ledger entries, wallet balances, idempotency record and outbox row commit together or not at all.
- **Concurrency:** wallets are locked with `SELECT ... FOR UPDATE` in ascending UUID order to avoid deadlocks, with a bounded retry on transient failures.
- **Idempotency:** money-moving `POST`s require an `Idempotency-Key`. The request is fingerprinted with SHA-256. Retrying the same request replays the saved response (`Idempotency-Replayed: true`). Reusing the key with a different request returns `409 IDEMPOTENCY_KEY_REUSED`.
- **Transactional outbox:** `TransferCompleted` v1 events are read with `FOR UPDATE SKIP LOCKED` and sent to SQS.
- **Accounts module:** creates, lists and freezes/unfreezes accounts behind an internal port. It never stores or returns balances.

### Risk & Alerts (`services/risk-alerts`)

A Maven multi-module build (`risk-core`, `risk-scorer`, `alerts-api`) in plain Java 21 with AWS SDK v2 and no Spring.

- **Deterministic scoring:** rule set `v1` checks `UNUSUAL_AMOUNT`, `LARGE_AMOUNT`, `HIGH_FREQUENCY`, `NEW_BENEFICIARY` and `ODD_HOURS`. Per-account baselines use Welford's online mean/variance. Results are saved with an atomic DynamoDB `TransactWriteItems`, and duplicates are skipped through `ProcessedEvent` (7-day TTL).
- **AI layer:** prompts (`alert-explanation/v2`, `alert-qa/v2`) are data-minimized and validated against JSON Schemas, and tested with a 15-case golden set. By default (locally and in CI) a template explainer is used (`StubExplainer`, `StubAnalystQa`). With Bedrock enabled, `amazon.nova-micro-v1:0` is used behind a Guardrail and a daily call cap, and falls back to the template on error or timeout.
- **Analyst workflow:** cursor-paginated alerts, optimistic-locked status changes (`OPEN -> IN_REVIEW -> DISMISSED | CONFIRMED`), grounded Q&A, and S3 daily reports with 15-minute pre-signed URLs.

### AWS infrastructure and CI/CD

Two Terraform stacks (`>= 1.10`) backed by reusable modules in [`infrastructure/modules`](infrastructure/modules/) (`secure-s3-bucket`, `java-lambda`):

- [`infrastructure/persistent`](infrastructure/persistent/): long-lived ECR repository, versioned S3 Lambda artifacts bucket, GitHub Actions OIDC deploy role, AWS Budgets alert, and a Cognito user pool (`CUSTOMER`, `ANALYST`, `ADMIN` groups).
- [`infrastructure/ephemeral`](infrastructure/ephemeral/): zero-NAT VPC (2 AZs), private RDS PostgreSQL 16, ALB protected by an `X-Origin-Verify` header, ECS Fargate Payments, API Gateway HTTP API with Cognito JWT authorizer, SQS + DLQ, 6 DynamoDB tables, arm64 Java 21 Lambdas, Bedrock Guardrail, S3 reports bucket, 7-day log groups, 6 alarms and a dashboard.

GitHub Actions: [`ci.yml`](.github/workflows/ci.yml) (verify and publish artifacts), [`deploy.yml`](.github/workflows/deploy.yml), [`destroy.yml`](.github/workflows/destroy.yml), and [`codeql.yml`](.github/workflows/codeql.yml).

---

## REST endpoints

All `4xx`/`5xx` responses use RFC 9457 `application/problem+json` with an application `code` and `correlationId`. On AWS, all `/v1/*` routes share one API Gateway URL.

### Payments (`http://localhost:8080` locally)

| Method | Path | Role | Notes |
|---|---|---|---|
| `POST` | `/v1/accounts` | `CUSTOMER` | Open a PEN account (max 5 per customer) |
| `GET` | `/v1/accounts`, `/v1/accounts/{id}` | `CUSTOMER`, `ADMIN` | List or read accounts (no balance exposed) |
| `PATCH` | `/v1/accounts/{id}/status` | `ADMIN` | Switch between `ACTIVE` and `FROZEN` |
| `POST` | `/v1/deposits` | `ADMIN` | Credit an account from `TREASURY` (`Idempotency-Key` required) |
| `POST` | `/v1/transfers` | `CUSTOMER` | Atomic PEN transfer (`Idempotency-Key` required) |
| `GET` | `/v1/transfers`, `/v1/transfers/{id}` | `CUSTOMER`, `ADMIN` | Filtered, cursor-paginated queries |
| `GET` | `/v1/wallets/{accountId}` | `CUSTOMER`, `ADMIN` | Wallet balance |
| `GET` | `/v1/wallets/{accountId}/ledger` | `CUSTOMER`, `ADMIN` | Cursor-paginated ledger entries |
| `GET` | `/actuator/health/readiness` | Public | Readiness probe (local/ALB only) |

Full contract: [`contracts/openapi/payments.v1.yaml`](contracts/openapi/payments.v1.yaml).

### Risk & Alerts (`http://localhost:8081` locally)

| Method | Path | Role | Notes |
|---|---|---|---|
| `GET` | `/v1/alerts` | `ANALYST`, `ADMIN` | Cursor-paginated, filter by `status` and optional `level` |
| `GET` | `/v1/alerts/{id}` | `ANALYST`, `ADMIN` | Alert detail, assessment, AI explanation, status history |
| `PATCH` | `/v1/alerts/{id}` | `ANALYST` | Transition status (`expectedVersion` required) |
| `POST` | `/v1/alerts/{id}/ask` | `ANALYST`, `ADMIN` | Grounded, non-decisive Q&A about an alert |
| `GET` | `/v1/risk/assessments/{transferId}` | `ANALYST`, `ADMIN` | Deterministic risk assessment |
| `POST` | `/v1/reports` | `ANALYST`, `ADMIN` | Generate the daily report for a UTC `date` and upload to S3 |
| `GET` | `/v1/reports/{id}` | `ANALYST`, `ADMIN` | 15-minute pre-signed download URL |
| `GET` | `/actuator/health/readiness` | Public | Readiness probe (local only) |

Full contract: [`contracts/openapi/risk-alerts.v1.yaml`](contracts/openapi/risk-alerts.v1.yaml).

---

## Deploy to AWS (optional)

> [!WARNING]
> RDS, the ALB and ECS Fargate bill hourly while running. Tear the stack down as soon as you finish testing (step 5).

**You need:** AWS CLI v2 with admin permissions for the one-time setup, Terraform `>= 1.10`, and a GitHub repository. If you use `enable_bedrock = true`, confirm access to `amazon.nova-micro-v1:0` in the Amazon Bedrock console (`us-east-1`).

### 1. One-time persistent setup (local terminal)

1. Create the Terraform state bucket:
   ```bash
   ./scripts/bootstrap-tf-state.sh fincore-tfstate-<ACCOUNT_ID> us-east-1
   ```
2. Set `bucket = "fincore-tfstate-<ACCOUNT_ID>"` in [`infrastructure/persistent/terraform.tf`](infrastructure/persistent/terraform.tf).
3. Copy [`infrastructure/persistent/terraform.tfvars.example`](infrastructure/persistent/terraform.tfvars.example) to `terraform.tfvars` in the same folder, fill in `github_repo`, `owner`, `tf_state_bucket_name` and `budget_alert_emails`, then apply:
   ```bash
   terraform -chdir=infrastructure/persistent init
   terraform -chdir=infrastructure/persistent apply
   terraform -chdir=infrastructure/persistent output
   ```

### 2. Create the 3 Cognito demo users (one-time)

Use `cognito_user_pool_id` from step 1. Passwords need at least 12 characters with upper, lower, number and symbol.

```bash
POOL_ID="<COGNITO_USER_POOL_ID>"

for spec in "admin@fincore.example:ADMIN:<ADMIN_PASS>" "customer@fincore.example:CUSTOMER:<CUST_PASS>" "analyst@fincore.example:ANALYST:<ANALYST_PASS>"; do
  IFS=: read -r EMAIL GROUP PASS <<< "$spec"
  aws cognito-idp admin-create-user --user-pool-id "$POOL_ID" --username "$EMAIL" --user-attributes Name=email,Value="$EMAIL" Name=email_verified,Value=true --message-action SUPPRESS
  aws cognito-idp admin-set-user-password --user-pool-id "$POOL_ID" --username "$EMAIL" --password "$PASS" --permanent
  aws cognito-idp admin-add-user-to-group --user-pool-id "$POOL_ID" --username "$EMAIL" --group-name "$GROUP"
done
```

### 3. Configure GitHub Actions variables and secrets

In GitHub, go to **Settings → Secrets and variables → Actions**:

| Kind | Name | Value |
|---|---|---|
| Variable | `AWS_REGION` | `us-east-1` |
| Variable | `AWS_DEPLOY_ROLE_ARN` | `github_deploy_role_arn` from step 1 output |
| Variable | `TF_STATE_BUCKET` | `fincore-tfstate-<ACCOUNT_ID>` |
| Variable | `LAMBDA_ARTIFACTS_BUCKET` | `lambda_artifacts_bucket_name` from step 1 output |
| Variable | `ECR_REPOSITORY_URL` | `ecr_repository_url` from step 1 output |
| Variable | `COGNITO_USER_POOL_ID` | `cognito_user_pool_id` from step 1 output |
| Variable | `COGNITO_APP_CLIENT_ID` | `cognito_app_client_id` from step 1 output |
| Variable *(optional)* | `SMOKE_ADMIN_EMAIL`, `SMOKE_CUSTOMER_EMAIL`, `SMOKE_ANALYST_EMAIL` | Cognito emails (runs [`scripts/smoke-aws.sh`](scripts/smoke-aws.sh) after each deploy) |
| Secret *(if `SMOKE_*_EMAIL` is set)* | `SMOKE_ADMIN_PASSWORD`, `SMOKE_CUSTOMER_PASSWORD`, `SMOKE_ANALYST_PASSWORD` | Matching Cognito passwords |

### 4. Build, deploy and test

1. Push to `main`. [`ci.yml`](.github/workflows/ci.yml) runs the tests, then publishes the Payments image to ECR and the Lambda JARs to S3.
2. In GitHub **Actions**, run **Deploy Ephemeral Stack** ([`deploy.yml`](.github/workflows/deploy.yml)). Set `enable_bedrock` to `false` (template explainer) or `true` (Bedrock + Guardrail).
3. Copy the `API Gateway URL` from the Job Summary, fetch Cognito `IdToken`s, and run [`scripts/demo-aws.http`](scripts/demo-aws.http):
   ```bash
   aws cognito-idp initiate-auth --region us-east-1 --auth-flow USER_PASSWORD_AUTH --client-id <COGNITO_APP_CLIENT_ID> --auth-parameters USERNAME=customer@fincore.example,PASSWORD='<CUST_PASS>' --query AuthenticationResult.IdToken --output text
   ```

### 5. Tear down

Run **Destroy Ephemeral Stack** ([`destroy.yml`](.github/workflows/destroy.yml)) on `main` and type `DESTROY-EPHEMERAL`. Then check that the **Post-Destroy Verification** section of the Job Summary shows no leftover resources.

---

## Build and test

Each service builds and verifies on its own. The checks cover Spotless formatting, Checkstyle, JUnit 5, ArchUnit boundary rules, JSON Schema contract validation, Testcontainers (PostgreSQL and Floci) integration and concurrency tests, and JaCoCo coverage gates.

```bash
# Payments (unit, ArchUnit, contract, Testcontainers PostgreSQL + Floci, JaCoCo >= 80%)
./services/payments/mvnw -B -f services/payments/pom.xml verify

# Risk & Alerts (unit, ArchUnit, 100% rules coverage, golden set, Testcontainers Floci)
./services/risk-alerts/mvnw -B -f services/risk-alerts/pom.xml verify

# Terraform formatting and validation
terraform fmt -check -recursive infrastructure/
terraform -chdir=infrastructure/persistent init -backend=false && terraform -chdir=infrastructure/persistent validate
terraform -chdir=infrastructure/ephemeral init -backend=false && terraform -chdir=infrastructure/ephemeral validate
```
