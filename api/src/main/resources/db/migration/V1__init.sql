-- Contract A: Multi-Tenant Dynamic Pricing & Quote Engine (CPQ)

CREATE TABLE tenants (
    tenant_id      TEXT PRIMARY KEY,
    display_name   TEXT NOT NULL,
    currency       CHAR(3) NOT NULL CHECK (currency IN ('EUR', 'USD')),
    webhook_url    TEXT NOT NULL,
    webhook_secret TEXT NOT NULL,
    webhook_mode   TEXT NOT NULL DEFAULT 'OK'
                   CHECK (webhook_mode IN ('OK', 'TRANSIENT_FAIL_TWICE', 'PERMANENT_FAIL', 'BAD_SECRET')),
    created_at     TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE pricing_rule_versions (
    id              UUID PRIMARY KEY,
    tenant_id       TEXT NOT NULL REFERENCES tenants(tenant_id) ON DELETE CASCADE,
    version         INT NOT NULL CHECK (version >= 1),
    rule_json       JSONB NOT NULL,
    checksum_sha256 CHAR(64) NOT NULL,
    is_active       BOOLEAN NOT NULL DEFAULT FALSE,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (tenant_id, version)
);

CREATE UNIQUE INDEX uq_active_rule_per_tenant
    ON pricing_rule_versions (tenant_id)
    WHERE is_active = TRUE;

CREATE TABLE quotes (
    id              UUID PRIMARY KEY,
    tenant_id       TEXT NOT NULL REFERENCES tenants(tenant_id) ON DELETE CASCADE,
    quote_group_id  UUID NOT NULL,
    version_number  INT NOT NULL CHECK (version_number >= 1),
    rule_version_id UUID NOT NULL REFERENCES pricing_rule_versions(id),
    customer_name   TEXT NOT NULL,
    request_json    JSONB NOT NULL,
    breakdown_json  JSONB NOT NULL,
    currency        CHAR(3) NOT NULL CHECK (currency IN ('EUR', 'USD')),
    subtotal        NUMERIC(14, 2) NOT NULL,
    discount_total  NUMERIC(14, 2) NOT NULL,
    tax_total       NUMERIC(14, 2) NOT NULL,
    grand_total     NUMERIC(14, 2) NOT NULL,
    margin_percent  NUMERIC(6, 2) NOT NULL,
    status          TEXT NOT NULL DEFAULT 'FINALIZED' CHECK (status IN ('FINALIZED')),
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (tenant_id, quote_group_id, version_number),
    UNIQUE (tenant_id, id)
);

CREATE INDEX idx_quotes_tenant_created ON quotes (tenant_id, created_at DESC);

CREATE TABLE idempotency_records (
    tenant_id           TEXT NOT NULL,
    idempotency_key     TEXT NOT NULL,
    request_hash_sha256 CHAR(64) NOT NULL,
    quote_id            UUID NOT NULL,
    response_json       JSONB NOT NULL,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (tenant_id, idempotency_key),
    FOREIGN KEY (tenant_id, quote_id) REFERENCES quotes (tenant_id, id) ON DELETE CASCADE
);

CREATE TABLE pdf_jobs (
    id            UUID PRIMARY KEY,
    tenant_id     TEXT NOT NULL,
    quote_id      UUID NOT NULL,
    status        TEXT NOT NULL DEFAULT 'PENDING'
                  CHECK (status IN ('PENDING', 'PROCESSING', 'READY', 'FAILED')),
    pdf_bytes     BYTEA,
    attempt_count INT NOT NULL DEFAULT 0,
    next_run_at   TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_error    TEXT,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at    TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (tenant_id, quote_id),
    FOREIGN KEY (tenant_id, quote_id) REFERENCES quotes (tenant_id, id) ON DELETE CASCADE
);

CREATE INDEX idx_pdf_jobs_poll ON pdf_jobs (status, next_run_at);

CREATE TABLE webhook_deliveries (
    id               UUID PRIMARY KEY,
    tenant_id        TEXT NOT NULL,
    quote_id         UUID NOT NULL,
    event_type       TEXT NOT NULL DEFAULT 'quote.created',
    target_url       TEXT NOT NULL,
    payload_json     JSONB NOT NULL,
    signature_header TEXT,
    status           TEXT NOT NULL DEFAULT 'PENDING'
                     CHECK (status IN ('PENDING', 'RETRYING', 'DELIVERED', 'DEAD_LETTER')),
    attempt_count    INT NOT NULL DEFAULT 0,
    max_attempts     INT NOT NULL DEFAULT 3,
    last_http_status INT,
    last_latency_ms  INT,
    last_error       TEXT,
    next_attempt_at  TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    delivered_at     TIMESTAMPTZ,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    FOREIGN KEY (tenant_id, quote_id) REFERENCES quotes (tenant_id, id) ON DELETE CASCADE
);

CREATE INDEX idx_webhook_deliveries_poll ON webhook_deliveries (status, next_attempt_at);
CREATE INDEX idx_webhook_deliveries_tenant_created ON webhook_deliveries (tenant_id, created_at DESC);
