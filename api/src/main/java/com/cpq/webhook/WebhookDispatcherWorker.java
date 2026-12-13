package com.cpq.webhook;

import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.server.context.WebServerInitializedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;

@Component
public class WebhookDispatcherWorker {

    private static final Logger log = LoggerFactory.getLogger(WebhookDispatcherWorker.class);

    private final JdbcTemplate jdbcTemplate;
    private final TransactionTemplate transactionTemplate;
    private final MeterRegistry meterRegistry;
    private final long baseBackoffMs;
    private final HttpClient httpClient;
    private final AtomicInteger serverPort = new AtomicInteger(-1);
    private volatile boolean stopping = false;

    public WebhookDispatcherWorker(
            JdbcTemplate jdbcTemplate,
            TransactionTemplate transactionTemplate,
            MeterRegistry meterRegistry,
            @Value("${cpq.workers.webhook-base-backoff-ms:500}") long baseBackoffMs
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.transactionTemplate = transactionTemplate;
        this.meterRegistry = meterRegistry;
        this.baseBackoffMs = Math.max(50L, baseBackoffMs);
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(3))
                .build();
    }

    @EventListener
    public void onWebServerInitialized(WebServerInitializedEvent event) {
        serverPort.set(event.getWebServer().getPort());
    }

    @PreDestroy
    void onShutdown() {
        stopping = true;
        httpClient.shutdownNow();
    }

    @Scheduled(fixedDelayString = "${cpq.workers.webhook-poll-ms:500}")
    public void pollAndDispatch() {
        if (stopping || serverPort.get() <= 0) {
            return;
        }
        processNextBatch();
    }

    public int processNextBatch() {
        if (stopping) {
            return 0;
        }
        List<ClaimedDelivery> claimed = transactionTemplate.execute(status -> claimBatch());
        if (claimed == null || claimed.isEmpty()) {
            return 0;
        }
        for (ClaimedDelivery delivery : claimed) {
            if (stopping) {
                break;
            }
            dispatchSingle(delivery);
        }
        return claimed.size();
    }

    private List<ClaimedDelivery> claimBatch() {
        String sql = """
                WITH due AS (
                    SELECT id
                    FROM webhook_deliveries
                    WHERE status IN ('PENDING', 'RETRYING')
                      AND next_attempt_at <= NOW()
                    ORDER BY next_attempt_at ASC
                    FOR UPDATE SKIP LOCKED
                    LIMIT 5
                )
                UPDATE webhook_deliveries w
                SET attempt_count = w.attempt_count + 1,
                    next_attempt_at = NOW() + INTERVAL '30 seconds'
                FROM due, tenants t
                WHERE w.id = due.id
                  AND t.tenant_id = w.tenant_id
                RETURNING w.id, w.tenant_id, w.quote_id, w.event_type, w.target_url,
                          w.payload_json::text AS payload_text, w.attempt_count, w.max_attempts,
                          t.webhook_secret, t.webhook_mode
                """;
        return jdbcTemplate.query(sql, (rs, rowNum) -> new ClaimedDelivery(
                UUID.fromString(rs.getString("id")),
                rs.getString("tenant_id"),
                UUID.fromString(rs.getString("quote_id")),
                rs.getString("event_type"),
                rs.getString("target_url"),
                rs.getString("payload_text"),
                rs.getInt("attempt_count"),
                rs.getInt("max_attempts"),
                rs.getString("webhook_secret"),
                rs.getString("webhook_mode")
        ));
    }

    private void dispatchSingle(ClaimedDelivery item) {
        long startNanos = System.nanoTime();
        String signingSecret = "BAD_SECRET".equals(item.webhookMode())
                ? item.webhookSecret() + "_simulated_mismatch"
                : item.webhookSecret();
        String signatureHeader = HmacSignature.sign(
                signingSecret,
                Instant.now().getEpochSecond(),
                item.payloadJson()
        );

        Integer httpStatus = null;
        String errorMessage = null;
        boolean succeeded = false;

        try {
            URI validatedUri = WebhookUrlValidator.validate(item.targetUrl());
            URI targetUri = resolveDispatchUri(validatedUri);

            HttpRequest request = HttpRequest.newBuilder(targetUri)
                    .timeout(Duration.ofSeconds(5))
                    .header("Content-Type", "application/json")
                    .header("X-Tenant-Id", item.tenantId())
                    .header(HmacSignature.SIGNATURE_HEADER, signatureHeader)
                    .header("X-CPQ-Delivery-Id", item.deliveryId().toString())
                    .header("X-CPQ-Event", item.eventType())
                    .header("X-CPQ-Attempt", String.valueOf(item.attemptCount()))
                    .POST(HttpRequest.BodyPublishers.ofString(item.payloadJson()))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            httpStatus = response.statusCode();
            if (httpStatus >= 200 && httpStatus < 300) {
                succeeded = true;
            } else {
                String bodySnippet = response.body() != null ? response.body().trim() : "";
                if (bodySnippet.length() > 240) {
                    bodySnippet = bodySnippet.substring(0, 240);
                }
                errorMessage = "HTTP " + httpStatus + (bodySnippet.isEmpty() ? "" : ": " + bodySnippet);
            }
        } catch (Exception ex) {
            errorMessage = ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
            if (errorMessage.length() > 300) {
                errorMessage = errorMessage.substring(0, 300);
            }
        }

        int latencyMs = (int) Math.max(1L, (System.nanoTime() - startNanos) / 1_000_000L);
        final Integer finalHttpStatus = httpStatus;
        final String finalError = errorMessage;

        if (succeeded) {
            transactionTemplate.executeWithoutResult(status -> jdbcTemplate.update(
                    """
                    UPDATE webhook_deliveries
                    SET status = 'DELIVERED',
                        signature_header = ?,
                        last_http_status = ?,
                        last_latency_ms = ?,
                        last_error = NULL,
                        delivered_at = NOW()
                    WHERE id = ?
                    """,
                    signatureHeader,
                    finalHttpStatus,
                    latencyMs,
                    item.deliveryId()
            ));
            meterRegistry.counter("cpq_webhook_deliveries_total", "tenant", item.tenantId(), "status", "DELIVERED").increment();
            log.atInfo()
                    .addKeyValue("tenant_id", item.tenantId())
                    .addKeyValue("delivery_id", item.deliveryId().toString())
                    .addKeyValue("attempt", item.attemptCount())
                    .addKeyValue("http_status", finalHttpStatus)
                    .addKeyValue("latency_ms", latencyMs)
                    .log("webhook_delivered");
            return;
        }

        boolean deadLetter = item.attemptCount() >= item.maxAttempts();
        String nextStatus = deadLetter ? "DEAD_LETTER" : "RETRYING";
        long jitterMs = ThreadLocalRandom.current().nextLong(25L, 125L);
        long backoffMs = (baseBackoffMs << Math.min(item.attemptCount() - 1, 5)) + jitterMs;

        transactionTemplate.executeWithoutResult(status -> jdbcTemplate.update(
                """
                UPDATE webhook_deliveries
                SET status = ?,
                    signature_header = ?,
                    last_http_status = ?,
                    last_latency_ms = ?,
                    last_error = ?,
                    next_attempt_at = CASE
                        WHEN ? = 'RETRYING' THEN NOW() + (? * INTERVAL '1 millisecond')
                        ELSE next_attempt_at
                    END
                WHERE id = ?
                """,
                nextStatus,
                signatureHeader,
                finalHttpStatus,
                latencyMs,
                finalError,
                nextStatus,
                backoffMs,
                item.deliveryId()
        ));

        meterRegistry.counter("cpq_webhook_deliveries_total", "tenant", item.tenantId(), "status", nextStatus).increment();
        log.atWarn()
                .addKeyValue("tenant_id", item.tenantId())
                .addKeyValue("delivery_id", item.deliveryId().toString())
                .addKeyValue("attempt", item.attemptCount())
                .addKeyValue("status", nextStatus)
                .addKeyValue("http_status", finalHttpStatus)
                .log("webhook_attempt_failed");
    }

    private URI resolveDispatchUri(URI validatedUri) {
        if (WebhookUrlValidator.isInternalMockCrm(validatedUri)) {
            int port = serverPort.get() > 0 ? serverPort.get() : 8080;
            return URI.create("http://127.0.0.1:" + port + WebhookUrlValidator.INTERNAL_MOCK_PATH);
        }
        return validatedUri;
    }

    private record ClaimedDelivery(
            UUID deliveryId,
            String tenantId,
            UUID quoteId,
            String eventType,
            String targetUrl,
            String payloadJson,
            int attemptCount,
            int maxAttempts,
            String webhookSecret,
            String webhookMode
    ) {}
}
