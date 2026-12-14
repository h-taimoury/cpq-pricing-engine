from __future__ import annotations

import random
import uuid

from locust import HttpUser, between, task

TENANTS = ["acme-cloud", "nordic-medtech", "apex-logistics"]
TERMS = [12, 24, 36]


class CpqUser(HttpUser):
    wait_time = between(0.1, 0.4)

    def on_start(self) -> None:
        self._replay_tenant = "acme-cloud"
        self._replay_key = f"locust-replay-{uuid.uuid4()}"
        self._replay_payload = {
            "customer_name": "Locust Replay Benchmark GmbH",
            "parent_quote_id": None,
            "seats": 50,
            "term_months": 24,
            "addon_codes": [],
            "promo_discount_percent": "0.05",
        }
        self.client.post(
            "/api/v1/quotes",
            headers={
                "X-Tenant-Id": self._replay_tenant,
                "Idempotency-Key": self._replay_key,
            },
            json=self._replay_payload,
            name="POST /api/v1/quotes [seed]",
        )

    @task(55)
    def preview_pricing(self) -> None:
        tenant = random.choice(TENANTS)
        payload = {
            "seats": random.choice([10, 25, 50, 120, 250]),
            "term_months": random.choice(TERMS),
            "addon_codes": [],
            "promo_discount_percent": random.choice(["0.00", "0.05", "0.15", "0.40"]),
        }
        with self.client.post(
            "/api/v1/pricing/preview",
            headers={"X-Tenant-Id": tenant},
            json=payload,
            name="POST /api/v1/pricing/preview",
            catch_response=True,
        ) as resp:
            if resp.status_code != 200:
                resp.failure(f"HTTP {resp.status_code}")
                return
            data = resp.json()
            if not isinstance(data.get("grand_total"), str):
                resp.failure("grand_total is not a decimal string")

    @task(10)
    def create_unique_quote(self) -> None:
        tenant = random.choice(TENANTS)
        payload = {
            "customer_name": f"Locust Corp {random.randint(1000, 9999)}",
            "parent_quote_id": None,
            "seats": random.choice([25, 75, 150]),
            "term_months": random.choice(TERMS),
            "addon_codes": [],
            "promo_discount_percent": "0.05",
        }
        with self.client.post(
            "/api/v1/quotes",
            headers={
                "X-Tenant-Id": tenant,
                "Idempotency-Key": f"locust-new-{uuid.uuid4()}",
            },
            json=payload,
            name="POST /api/v1/quotes [create 201]",
            catch_response=True,
        ) as resp:
            if resp.status_code != 201:
                resp.failure(f"Expected 201, got {resp.status_code}")

    @task(10)
    def replay_idempotent_quote(self) -> None:
        with self.client.post(
            "/api/v1/quotes",
            headers={
                "X-Tenant-Id": self._replay_tenant,
                "Idempotency-Key": self._replay_key,
            },
            json=self._replay_payload,
            name="POST /api/v1/quotes [replay 200]",
            catch_response=True,
        ) as resp:
            if resp.status_code != 200:
                resp.failure(f"Expected 200 replay, got {resp.status_code}")
            elif resp.headers.get("X-Idempotency-Replayed") != "true":
                resp.failure("Missing X-Idempotency-Replayed: true header")

    @task(15)
    def list_quotes_and_webhooks(self) -> None:
        tenant = random.choice(TENANTS)
        self.client.get(
            "/api/v1/quotes?limit=20",
            headers={"X-Tenant-Id": tenant},
            name="GET /api/v1/quotes",
        )
        self.client.get(
            "/api/v1/webhooks/deliveries?limit=20",
            headers={"X-Tenant-Id": tenant},
            name="GET /api/v1/webhooks/deliveries",
        )

    @task(10)
    def read_tenants_and_status(self) -> None:
        self.client.get("/api/v1/tenants", name="GET /api/v1/tenants")
        self.client.get("/api/v1/status", name="GET /api/v1/status")
