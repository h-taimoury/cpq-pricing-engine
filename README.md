# Multi-Tenant Dynamic Pricing & Quote Engine (CPQ)

> **2026 Public Reference Architecture** — Refactored into a standalone Dockerized service for public demonstration.

Java 25 LTS + Spring Boot 4.1.3 + PostgreSQL 16 (Flyway + Transactional Outbox) + React 19 TypeScript workspace.

## Local Quickstart

```bash
cp .env.example .env
docker compose up --build -d
```

- Web UI / Proxy: `http://localhost:3001`
- Swagger OpenAPI: `http://localhost:3001/swagger-ui.html`
- Health: `http://localhost:3001/actuator/health`
- Prometheus Metrics: `http://localhost:3001/actuator/prometheus`
