package com.cpq.webhook;

import com.cpq.pricing.TenantNotFoundException;
import com.cpq.pricing.TenantRuleService;
import com.cpq.webhook.WebhookModels.MockCrmResponse;
import com.cpq.webhook.WebhookModels.TenantWebhookConfig;
import com.cpq.webhook.WebhookModels.UpdateWebhookModeRequest;
import com.cpq.webhook.WebhookModels.WebhookDeliveryRecord;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Service
public class WebhookService {

    public record MockCrmResult(HttpStatus httpStatus, MockCrmResponse body) {}

    private final JdbcTemplate jdbcTemplate;
    private final JsonMapper jsonMapper;
    private final TenantRuleService tenantRuleService;

    public WebhookService(
            JdbcTemplate jdbcTemplate,
            JsonMapper jsonMapper,
            TenantRuleService tenantRuleService
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.jsonMapper = jsonMapper;
        this.tenantRuleService = tenantRuleService;
    }

    @Transactional(readOnly = true)
    public List<WebhookDeliveryRecord> listDeliveries(String tenantId, UUID quoteId, int limit) {
        tenantRuleService.ensureTenantExists(tenantId);
        int boundedLimit = Math.clamp(limit, 1, 100);
        String baseSql = """
                SELECT id, tenant_id, quote_id, event_type, target_url, signature_header,
                       status, attempt_count, max_attempts, last_http_status, last_latency_ms,
                       last_error, next_attempt_at, delivered_at, created_at,
                       payload_json::text AS payload_text
                FROM webhook_deliveries
                WHERE tenant_id = ?
                """;
        if (quoteId != null) {
            return jdbcTemplate.query(
                    baseSql + " AND quote_id = ? ORDER BY created_at DESC LIMIT ?",
                    (rs, rowNum) -> mapDelivery(rs),
                    tenantId,
                    quoteId,
                    boundedLimit
            );
        }
        return jdbcTemplate.query(
                baseSql + " ORDER BY created_at DESC LIMIT ?",
                (rs, rowNum) -> mapDelivery(rs),
                tenantId,
                boundedLimit
        );
    }

    @Transactional(readOnly = true)
    public WebhookDeliveryRecord getDelivery(String tenantId, UUID deliveryId) {
        tenantRuleService.ensureTenantExists(tenantId);
        List<WebhookDeliveryRecord> rows = jdbcTemplate.query(
                """
                SELECT id, tenant_id, quote_id, event_type, target_url, signature_header,
                       status, attempt_count, max_attempts, last_http_status, last_latency_ms,
                       last_error, next_attempt_at, delivered_at, created_at,
                       payload_json::text AS payload_text
                FROM webhook_deliveries
                WHERE tenant_id = ? AND id = ?
                """,
                (rs, rowNum) -> mapDelivery(rs),
                tenantId,
                deliveryId
        );
        if (rows.isEmpty()) {
            throw new WebhookNotFoundException("Webhook delivery not found for tenant: " + deliveryId);
        }
        return rows.getFirst();
    }

    @Transactional
    public WebhookDeliveryRecord replayDelivery(String tenantId, UUID deliveryId) {
        tenantRuleService.ensureTenantExists(tenantId);
        int updated = jdbcTemplate.update(
                """
                UPDATE webhook_deliveries
                SET status = 'PENDING',
                    attempt_count = 0,
                    last_http_status = NULL,
                    last_latency_ms = NULL,
                    last_error = NULL,
                    delivered_at = NULL,
                    next_attempt_at = NOW()
                WHERE tenant_id = ? AND id = ?
                """,
                tenantId,
                deliveryId
        );
        if (updated == 0) {
            throw new WebhookNotFoundException("Webhook delivery not found for tenant: " + deliveryId);
        }
        return getDelivery(tenantId, deliveryId);
    }

    @Transactional
    public TenantWebhookConfig updateTenantWebhookMode(String tenantId, UpdateWebhookModeRequest request) {
        tenantRuleService.ensureTenantExists(tenantId);
        if (request.webhookUrl() != null && !request.webhookUrl().isBlank()) {
            WebhookUrlValidator.validate(request.webhookUrl());
            jdbcTemplate.update(
                    "UPDATE tenants SET webhook_mode = ?, webhook_url = ? WHERE tenant_id = ?",
                    request.webhookMode(),
                    request.webhookUrl().trim(),
                    tenantId
            );
        } else {
            jdbcTemplate.update(
                    "UPDATE tenants SET webhook_mode = ? WHERE tenant_id = ?",
                    request.webhookMode(),
                    tenantId
            );
        }
        return jdbcTemplate.queryForObject(
                "SELECT tenant_id, webhook_mode, webhook_url FROM tenants WHERE tenant_id = ?",
                (rs, rowNum) -> new TenantWebhookConfig(
                        rs.getString("tenant_id"),
                        rs.getString("webhook_mode"),
                        rs.getString("webhook_url")
                ),
                tenantId
        );
    }

    @Transactional(readOnly = true)
    public MockCrmResult handleMockCrmReceipt(
            String tenantId,
            String signatureHeader,
            int attempt,
            String rawBody
    ) {
        if (tenantId == null || tenantId.isBlank()) {
            return new MockCrmResult(
                    HttpStatus.BAD_REQUEST,
                    new MockCrmResponse(false, false, "unknown", "UNKNOWN", attempt, "Missing X-Tenant-Id header")
            );
        }

        List<TenantSecretRow> rows = jdbcTemplate.query(
                "SELECT webhook_secret, webhook_mode FROM tenants WHERE tenant_id = ?",
                (rs, rowNum) -> new TenantSecretRow(rs.getString("webhook_secret"), rs.getString("webhook_mode")),
                tenantId
        );
        if (rows.isEmpty()) {
            throw new TenantNotFoundException("Unknown tenant: " + tenantId);
        }

        TenantSecretRow tenant = rows.getFirst();
        boolean validSig = HmacSignature.verify(
                tenant.secret(),
                signatureHeader,
                rawBody,
                Instant.now().getEpochSecond(),
                HmacSignature.DEFAULT_TOLERANCE_SECONDS
        );

        if (!validSig) {
            return new MockCrmResult(
                    HttpStatus.UNAUTHORIZED,
                    new MockCrmResponse(false, false, tenantId, tenant.mode(), attempt, "Invalid X-CPQ-Signature HMAC-SHA256 digest")
            );
        }

        return switch (tenant.mode()) {
            case "PERMANENT_FAIL" -> new MockCrmResult(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    new MockCrmResponse(false, true, tenantId, tenant.mode(), attempt, "Simulated permanent CRM outage (503)")
            );
            case "TRANSIENT_FAIL_TWICE" -> {
                if (attempt < 3) {
                    yield new MockCrmResult(
                            HttpStatus.INTERNAL_SERVER_ERROR,
                            new MockCrmResponse(false, true, tenantId, tenant.mode(), attempt, "Simulated transient CRM failure on attempt " + attempt)
                    );
                }
                yield new MockCrmResult(
                        HttpStatus.OK,
                        new MockCrmResponse(true, true, tenantId, tenant.mode(), attempt, "Recovered and accepted on attempt " + attempt)
                );
            }
            default -> new MockCrmResult(
                    HttpStatus.OK,
                    new MockCrmResponse(true, true, tenantId, tenant.mode(), attempt, "Webhook accepted and HMAC-SHA256 verified")
            );
        };
    }

    private WebhookDeliveryRecord mapDelivery(ResultSet rs) throws SQLException {
        Integer httpStatus = rs.getObject("last_http_status") != null ? rs.getInt("last_http_status") : null;
        Integer latencyMs = rs.getObject("last_latency_ms") != null ? rs.getInt("last_latency_ms") : null;
        return new WebhookDeliveryRecord(
                UUID.fromString(rs.getString("id")),
                rs.getString("tenant_id"),
                UUID.fromString(rs.getString("quote_id")),
                rs.getString("event_type"),
                rs.getString("target_url"),
                rs.getString("signature_header"),
                rs.getString("status"),
                rs.getInt("attempt_count"),
                rs.getInt("max_attempts"),
                httpStatus,
                latencyMs,
                rs.getString("last_error"),
                rs.getObject("next_attempt_at", OffsetDateTime.class),
                rs.getObject("delivered_at", OffsetDateTime.class),
                rs.getObject("created_at", OffsetDateTime.class),
                jsonMapper.readTree(rs.getString("payload_text"))
        );
    }

    private record TenantSecretRow(String secret, String mode) {}
}
