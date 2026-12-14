# Multi-Tenant Dynamic Pricing & Quote Engine (CPQ)

> **2026 Public Reference Architecture** — Refactored into a standalone Dockerized service for public demonstration.

[![CI](https://github.com/h-taimoury/cpq-pricing-engine/actions/workflows/ci.yml/badge.svg)](https://github.com/h-taimoury/cpq-pricing-engine/actions/workflows/ci.yml)

Enterprise B2B CPQ engine built on **Java 25 LTS**, **Spring Boot 4.1.3**, **PostgreSQL 16 (Flyway + Transactional Outbox)**, **OpenPDF 4.0.0**, and a **WCAG 2.2 AA React 19 / TypeScript** workspace. Designed for zero floating-point drift, strict multi-tenant isolation, race-safe idempotency, immutable quote versioning, async PDF generation, and HMAC-SHA256 signed webhook delivery with dead-letter replay.

---

## 60-Second Reviewer Walkthrough

Boot locally on `http://localhost:3001` (zero login wall) and exercise all five core engineering guarantees:

1. **Deterministic `BigDecimal` & Margin Floor Guardrail:** Click **3. Margin Floor Clamp** to see the backend clamp combined term + promo discounts so gross margin never breaches `min_margin_floor`, updating the Recharts 36-month ROI curve and keyboard-accessible **Accessible Table** live.
2. **Race-Safe Idempotency & RFC 9457 `409 Conflict`:** Click **Finalize Immutable Quote** (`HTTP 201 Created`) -> click **Replay Key (200)** (`X-Idempotency-Replayed: true`) -> click **Test 409 Conflict** (`HTTP 409 — Idempotency Conflict` on payload hash mismatch).
3. **Immutable Revisions (`v1 -> v2`) & Async OpenPDF:** Click **PDF** on any quote to download the OpenPDF 4.0.0 document (`GET /api/v1/quotes/{id}/pdf`), then click **Revise** to append an immutable `v2` without mutating `v1`.
4. **Multi-Tenant Isolation & Versioned Rules:** Switch the **Tenant** dropdown (`acme-cloud` EUR SaaS, `nordic-medtech` EUR Hardware+SLA, `apex-logistics` USD Usage-Tiered) to verify strict `X-Tenant-Id` data isolation and inspect/publish immutable JSON rules under **Tenant Rules**.
5. **Live Webhook Delivery Inspector & Dead-Letter Replay:** Open **Webhook Inspector**, switch Mock CRM to **503 Permanent -> Dead Letter**, create a quote, watch retries move to `DEAD_LETTER` with full `X-CPQ-Signature: t=...,v1=...` inspection, restore **200 OK**, and click **Replay** to transition to `DELIVERED`.

---

## System Architecture

```mermaid
flowchart LR
    U[Browser / React 19 SPA<br/>WCAG 2.2 AA + Recharts] -->|HTTPS| C[Shared Caddy Edge TLS]
    C -->|X-Forwarded-For| N[Nginx 1.27<br/>real_ip + Static SPA]
    N --> A[Spring Boot 4.1.3 / Java 25<br/>Virtual Threads + Rate Limiter]

    subgraph API [Core API Pipeline]
      T[TenantHeaderFilter<br/>X-Tenant-Id + MDC] --> P[PricingEngine<br/>BigDecimal Scale 6 -> 2]
      P --> Q[QuoteService<br/>pg_advisory_xact_lock<br/>Idempotency + Revisions]
    end

    A --> T
    Q -->|Single ACID Tx| PG[(PostgreSQL 16<br/>tenants, pricing_rule_versions,<br/>quotes, idempotency_records,<br/>pdf_jobs, webhook_deliveries)]

    subgraph Workers [Java 25 Virtual-Thread Outbox Workers]
      PW[PdfJobWorker<br/>SKIP LOCKED + OpenPDF 4.0.0]
      WW[WebhookDispatcherWorker<br/>SKIP LOCKED + Backoff + SSRF Guard]
    end

    PG <--> PW
    PG <--> WW
    WW -->|X-CPQ-Signature HMAC-SHA256| CRM[Built-In Mock CRM<br/>/internal/mock-crm]
```

---

## Verified Quality & Performance Benchmarks

### 1. Automated Verification Suite

| Layer | Tooling | Scope | Result |
| --- | --- | --- | --- |
| **Backend Unit & WebMvc** | JUnit 5, Spring Boot 4 `@WebMvcTest`, Jackson 3 | `BigDecimal` invariants, margin clamp, rate limiter, HMAC-SHA256, SSRF guard, OpenPDF | **21 / 21 PASS** |
| **Database & Concurrency IT** | Testcontainers 2.x (`postgres:16-alpine`), Maven Failsafe | Concurrent idempotency lock, revision chains, cross-tenant 404 isolation, async outbox retries & replay | **8 / 8 PASS** |
| **Frontend Unit & Types** | TypeScript 5.7 strict, Vitest 3 | Decimal string formatters, promo clamping, `X-CPQ-Signature` parser | **4 / 4 PASS** |
| **Browser E2E & Accessibility** | Playwright + `@axe-core/playwright` | Full configurator, PDF download, v2 revisions, tenant isolation, dead-letter replay + **WCAG 2.2 AA** | **4 / 4 PASS (0 violations)** |

### 2. Locust Sustained Load Benchmark (`loadtest/locustfile.py`)

Workload: 55% `BigDecimal` pricing preview across 3 tenants, 10% unique quote creation (ACID + outbox staging), 10% idempotent quote replays, 15% quote/webhook history reads, 10% tenant/status reads (temporary rate-limit override for throughput test; separate burst verifies `HTTP 429` + `Retry-After` on request #121).

| Endpoint / Workload | Requests | Failures | p50 (ms) | p95 (ms) | p99 (ms) | RPS |
| --- | --- | --- | --- | --- | --- | --- |
| `POST /api/v1/pricing/preview` | 570 | 0 (0.00%) | 6 | 11 | 14 | 19.58 |
| `POST /api/v1/quotes` (create 201 + outbox) | 107 | 0 (0.00%) | 11 | 18 | 19 | 3.68 |
| `POST /api/v1/quotes` (idempotent replay 200) | 100 | 0 (0.00%) | 7 | 12 | 22 | 3.44 |
| `POST /api/v1/quotes` (cold-start seed) | 10 | 0 (0.00%) | 23 | 150 | 150 | 0.34 |
| `GET /api/v1/quotes` | 154 | 0 (0.00%) | 6 | 13 | 20 | 5.29 |
| `GET /api/v1/webhooks/deliveries` | 154 | 0 (0.00%) | 5 | 10 | 13 | 5.29 |
| `GET /api/v1/tenants` | 105 | 0 (0.00%) | 5 | 11 | 12 | 3.61 |
| `GET /api/v1/status` | 105 | 0 (0.00%) | 5 | 8 | 10 | 3.61 |
| **Aggregated (10 users, 30s)** | **1,305** | **0 (0.00%)** | **6** | **12** | **19** | **44.84** |

> **Rate-Limit Enforcement Verified:** Restoring `CPQ_RATE_LIMIT_PER_MIN=120` returned `HTTP 200` on requests #1–120 and `HTTP 429 Too Many Requests` starting on request #121.

---

## Architecture Decision Records (ADRs)

1. **ADR-01 — `BigDecimal` Scale-6/Scale-2 Engine & String Wire Format:** JavaScript `number` is IEEE-754 floating-point and drifts on multi-year amortization. All math executes server-side in Java `BigDecimal` (`scale=6` intermediate, `scale=2` `RoundingMode.HALF_UP`) and serializes monetary fields as fixed-scale JSON strings via Jackson 3 (`tools.jackson.*`).
2. **ADR-02 — Header-Scoped Multi-Tenancy (`X-Tenant-Id`) + Composite Keys:** Every API request validates `X-Tenant-Id` into a request-scoped `TenantContext` + SLF4J MDC, backed by PostgreSQL composite foreign keys `(tenant_id, quote_id)` so cross-tenant reads or revisions fail closed with `404 Not Found`.
3. **ADR-03 — Advisory-Locked Idempotency & Immutable Revisions:** `POST /api/v1/quotes` acquires transaction-scoped `pg_advisory_xact_lock` on `(tenant_id, idempotency_key)` before checking `idempotency_records`. Identical SHA-256 canonical payload hashes replay `200 OK` (`X-Idempotency-Replayed: true`); mismatched hashes return RFC 9457 `409 Conflict`. Quote edits always append `v2+` under `quote_group_id`.
4. **ADR-04 — PostgreSQL Transactional Outbox Over Kafka/RabbitMQ:** Quote creation writes `quotes`, `idempotency_records`, `pdf_jobs`, and `webhook_deliveries` in one ACID transaction. Java 25 Virtual-Thread workers poll with `FOR UPDATE SKIP LOCKED` and 30-second visibility leases—delivering crash-safe retries and dead-letter replay at €0.00 and zero broker RAM overhead.
5. **ADR-05 — In-Process OpenPDF 4.0.0 Within Shared VPS RAM Budget:** Rendering quote PDFs in-process with OpenPDF 4.0.0 (Java 25 native, `<50 ms`, ~15 MB heap) avoids a 500+ MB headless Chromium sidecar, keeping the entire 3-container stack capped at **1.28 GB RAM** (`api` 768M, `postgres` 384M, `web` 128M) alongside App 1 on a single 8 GB Hetzner CX33 VPS.
6. **ADR-06 — HMAC-SHA256 Webhooks, SSRF Guard & Multi-App `edge_proxy` Alias:** Every outbound delivery signs `t + "." + rawBody` (`X-CPQ-Signature: t=<epoch>,v1=<hex>`), blocks RFC 1918 / loopback / link-local (`169.254.169.254`) targets for external URLs, ships a built-in deterministic `/internal/mock-crm` receiver, and attaches `web` to Caddy's `edge_proxy` network under the unique alias `cpq-web` with `ports: !reset []`.

---

## Local Quickstart

```zsh
cp .env.example .env
docker compose up --build -d
until curl -sf http://localhost:3001/actuator/health | grep -q '"status":"UP"'; do sleep 2; done
bash deploy/smoke_test.sh http://localhost:3001
```

- Web Workspace: `http://localhost:3001`
- OpenAPI Swagger UI: `http://localhost:3001/swagger-ui.html`
- Actuator Health: `http://localhost:3001/actuator/health`
- Prometheus Metrics: `http://localhost:3001/actuator/prometheus`

### Running Tests Locally

```zsh
(cd api && ./mvnw -B verify)
(cd web && npm run typecheck && npm run test && npm run test:e2e)
```

---

## Shared Hetzner CX33 Production Deployment (With Shared Caddy TLS)

Zero edits to tracked files are required once you point a DNS A record (`CPQ_DOMAIN`) to your Hetzner CX33 VPS:

```bash
git clone https://github.com/h-taimoury/cpq-pricing-engine.git
cd cpq-pricing-engine
cp .env.prod.example .env
# Edit .env: set CPQ_DOMAIN, CORS_ORIGINS, and a strong POSTGRES_PASSWORD
bash deploy/hetzner-deploy.sh
```

Append `deploy/Caddyfile.cpq.snippet` to your shared Caddy edge config and reload Caddy, then verify the live HTTPS deployment:

```zsh
bash deploy/smoke_test.sh https://cpq.yourdomain.de
(cd web && BASE_URL=https://cpq.yourdomain.de npm run test:e2e)
```
