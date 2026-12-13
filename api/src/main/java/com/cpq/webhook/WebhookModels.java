package com.cpq.webhook;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import tools.jackson.databind.JsonNode;

import java.time.OffsetDateTime;
import java.util.UUID;

public final class WebhookModels {

    private WebhookModels() {}

    public record WebhookDeliveryRecord(
            @JsonProperty("delivery_id") UUID deliveryId,
            @JsonProperty("tenant_id") String tenantId,
            @JsonProperty("quote_id") UUID quoteId,
            @JsonProperty("event_type") String eventType,
            @JsonProperty("target_url") String targetUrl,
            @JsonProperty("signature_header") String signatureHeader,
            String status,
            @JsonProperty("attempt_count") int attemptCount,
            @JsonProperty("max_attempts") int maxAttempts,
            @JsonProperty("last_http_status") Integer lastHttpStatus,
            @JsonProperty("last_latency_ms") Integer lastLatencyMs,
            @JsonProperty("last_error") String lastError,
            @JsonProperty("next_attempt_at") OffsetDateTime nextAttemptAt,
            @JsonProperty("delivered_at") OffsetDateTime deliveredAt,
            @JsonProperty("created_at") OffsetDateTime createdAt,
            JsonNode payload
    ) {}

    public record UpdateWebhookModeRequest(
            @JsonProperty("webhook_mode")
            @NotBlank
            @Pattern(regexp = "OK|TRANSIENT_FAIL_TWICE|PERMANENT_FAIL|BAD_SECRET")
            String webhookMode,
            @JsonProperty("webhook_url") String webhookUrl
    ) {}

    public record TenantWebhookConfig(
            @JsonProperty("tenant_id") String tenantId,
            @JsonProperty("webhook_mode") String webhookMode,
            @JsonProperty("webhook_url") String webhookUrl
    ) {}

    public record MockCrmResponse(
            boolean received,
            @JsonProperty("signature_verified") boolean signatureVerified,
            @JsonProperty("tenant_id") String tenantId,
            String mode,
            int attempt,
            String message
    ) {}
}
