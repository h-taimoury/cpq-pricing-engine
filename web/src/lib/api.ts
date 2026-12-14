import type {
  ActiveRuleVersion,
  CreateQuoteRequest,
  CreateQuoteResponse,
  PricingBreakdown,
  PricingRequest,
  PricingRule,
  ProblemDetailError,
  QuoteDetail,
  QuoteSummary,
  StatusResponse,
  TenantSummary,
  TenantWebhookConfig,
  WebhookDeliveryRecord,
  WebhookMode,
} from "../types/api";

export class ApiError extends Error {
  readonly status: number;
  readonly title: string;
  readonly detail: string;
  readonly errors: string[];
  readonly correlationId: string | null;

  constructor(
    status: number,
    title: string,
    detail: string,
    errors: string[] = [],
    correlationId: string | null = null,
  ) {
    super(detail || title || `HTTP ${status}`);
    this.name = "ApiError";
    this.status = status;
    this.title = title;
    this.detail = detail;
    this.errors = errors;
    this.correlationId = correlationId;
  }
}

async function parseError(response: Response): Promise<ApiError> {
  const correlationId = response.headers.get("X-Correlation-ID");
  const contentType = response.headers.get("content-type") ?? "";
  if (contentType.includes("json")) {
    try {
      const body = (await response.json()) as ProblemDetailError;
      return new ApiError(
        body.status ?? response.status,
        body.title ?? `HTTP ${response.status}`,
        body.detail ?? response.statusText,
        Array.isArray(body.errors) ? body.errors : [],
        body.correlation_id ?? correlationId,
      );
    } catch {
      // Fallback below
    }
  }
  const text = await response.text().catch(() => "");
  return new ApiError(
    response.status,
    `HTTP ${response.status}`,
    text || response.statusText || "Request failed",
    [],
    correlationId,
  );
}

async function requestJson<T>(
  url: string,
  options: {
    method?: string;
    tenantId?: string;
    idempotencyKey?: string;
    body?: unknown;
    signal?: AbortSignal;
  } = {},
): Promise<{ data: T; response: Response }> {
  const headers: Record<string, string> = {
    Accept: "application/json",
  };
  if (options.tenantId) {
    headers["X-Tenant-Id"] = options.tenantId;
  }
  if (options.idempotencyKey) {
    headers["Idempotency-Key"] = options.idempotencyKey;
  }
  if (options.body !== undefined) {
    headers["Content-Type"] = "application/json";
  }

  const response = await fetch(url, {
    method: options.method ?? "GET",
    headers,
    body: options.body !== undefined ? JSON.stringify(options.body) : undefined,
    signal: options.signal,
  });

  if (!response.ok) {
    throw await parseError(response);
  }
  const data = (await response.json()) as T;
  return { data, response };
}

export async function fetchStatus(): Promise<StatusResponse> {
  const { data } = await requestJson<StatusResponse>("/api/v1/status");
  return data;
}

export async function fetchTenants(): Promise<TenantSummary[]> {
  const { data } = await requestJson<TenantSummary[]>("/api/v1/tenants");
  return data;
}

export async function fetchActiveRule(tenantId: string): Promise<ActiveRuleVersion> {
  const { data } = await requestJson<ActiveRuleVersion>("/api/v1/rules/active", { tenantId });
  return data;
}

export async function publishRuleVersion(
  tenantId: string,
  rule: PricingRule,
): Promise<ActiveRuleVersion> {
  const { data } = await requestJson<ActiveRuleVersion>("/api/v1/rules", {
    method: "PUT",
    tenantId,
    body: rule,
  });
  return data;
}

export async function previewPricing(
  tenantId: string,
  payload: PricingRequest,
  signal?: AbortSignal,
): Promise<PricingBreakdown> {
  const { data } = await requestJson<PricingBreakdown>("/api/v1/pricing/preview", {
    method: "POST",
    tenantId,
    body: payload,
    signal,
  });
  return data;
}

export async function createQuote(
  tenantId: string,
  idempotencyKey: string,
  payload: CreateQuoteRequest,
): Promise<CreateQuoteResponse> {
  const { data, response } = await requestJson<QuoteDetail>("/api/v1/quotes", {
    method: "POST",
    tenantId,
    idempotencyKey,
    body: payload,
  });
  return {
    quote: data,
    replayed: response.headers.get("X-Idempotency-Replayed") === "true",
    httpStatus: response.status,
    correlationId: response.headers.get("X-Correlation-ID"),
  };
}

export async function fetchQuotes(tenantId: string, limit = 50): Promise<QuoteSummary[]> {
  const { data } = await requestJson<QuoteSummary[]>(`/api/v1/quotes?limit=${limit}`, {
    tenantId,
  });
  return data;
}

export async function fetchQuoteDetail(tenantId: string, quoteId: string): Promise<QuoteDetail> {
  const { data } = await requestJson<QuoteDetail>(`/api/v1/quotes/${quoteId}`, { tenantId });
  return data;
}

export async function downloadQuotePdf(
  tenantId: string,
  quoteId: string,
  maxPolls = 12,
  pollDelayMs = 600,
): Promise<{ blob: Blob; filename: string }> {
  for (let attempt = 1; attempt <= maxPolls; attempt++) {
    const response = await fetch(`/api/v1/quotes/${quoteId}/pdf`, {
      headers: {
        "X-Tenant-Id": tenantId,
        Accept: "application/pdf, application/json",
      },
    });

    if (response.status === 200) {
      const blob = await response.blob();
      const disposition = response.headers.get("Content-Disposition") ?? "";
      const filenameMatch = /filename="?([^";]+)"?/i.exec(disposition);
      const filename = filenameMatch?.[1] ?? `quote-${quoteId.slice(0, 8)}.pdf`;
      return { blob, filename };
    }

    if (response.status === 202 && attempt < maxPolls) {
      await new Promise((resolve) => setTimeout(resolve, pollDelayMs));
      continue;
    }

    throw await parseError(response);
  }

  throw new ApiError(202, "PDF Still Processing", "Async PDF worker did not finish in time. Try again in a moment.");
}

export async function fetchWebhookDeliveries(
  tenantId: string,
  quoteId?: string,
  limit = 50,
): Promise<WebhookDeliveryRecord[]> {
  const params = new URLSearchParams({ limit: String(limit) });
  if (quoteId) {
    params.set("quote_id", quoteId);
  }
  const { data } = await requestJson<WebhookDeliveryRecord[]>(
    `/api/v1/webhooks/deliveries?${params.toString()}`,
    { tenantId },
  );
  return data;
}

export async function replayWebhookDelivery(
  tenantId: string,
  deliveryId: string,
): Promise<WebhookDeliveryRecord> {
  const { data } = await requestJson<WebhookDeliveryRecord>(
    `/api/v1/webhooks/deliveries/${deliveryId}/replay`,
    {
      method: "POST",
      tenantId,
    },
  );
  return data;
}

export async function updateTenantWebhookMode(
  tenantId: string,
  webhookMode: WebhookMode,
): Promise<TenantWebhookConfig> {
  const { data } = await requestJson<TenantWebhookConfig>("/api/v1/tenants/webhook-mode", {
    method: "PATCH",
    tenantId,
    body: { webhook_mode: webhookMode },
  });
  return data;
}
