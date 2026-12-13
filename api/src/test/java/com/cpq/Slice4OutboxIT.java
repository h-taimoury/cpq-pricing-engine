package com.cpq;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.test.annotation.DirtiesContext;
import org.openpdf.text.pdf.PdfReader;
import org.openpdf.text.pdf.parser.PdfTextExtractor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "cpq.rate-limit.per-minute=1000",
                "cpq.workers.enabled=true",
                "cpq.workers.pdf-poll-ms=100",
                "cpq.workers.webhook-poll-ms=100",
                "cpq.workers.webhook-base-backoff-ms=150"
        }
)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class Slice4OutboxIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @LocalServerPort
    private int port;

    @Autowired
    private JsonMapper jsonMapper;

    private static final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();

    @AfterAll
    static void closeHttpClient() {
        http.shutdownNow();
    }

    private String baseUrl() {
        return "http://127.0.0.1:" + port;
    }

    @Test
    void rendersAsyncPdfEnforcesTenantIsolationAndDeliversSignedOkWebhook() throws Exception {
        String quoteId = createQuote("acme-cloud", "Bosch Rexroth AG", 50, 24);

        byte[] pdfBytes = pollUntilPdfReady("acme-cloud", quoteId);
        assertThat(new String(pdfBytes, 0, 5, StandardCharsets.US_ASCII)).isEqualTo("%PDF-");
        try (PdfReader reader = new PdfReader(pdfBytes)) {
            String text = new PdfTextExtractor(reader).getTextFromPage(1);
            assertThat(text).contains("Bosch Rexroth AG");
            assertThat(text).contains("134003.52");
        }

        HttpResponse<String> crossTenantPdf = http.send(
                HttpRequest.newBuilder(URI.create(baseUrl() + "/api/v1/quotes/" + quoteId + "/pdf"))
                        .header("X-Tenant-Id", "apex-logistics")
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertThat(crossTenantPdf.statusCode()).isEqualTo(404);

        JsonNode delivery = pollDeliveryUntilStatus("acme-cloud", quoteId, "DELIVERED");
        assertThat(delivery.get("attempt_count").asInt()).isEqualTo(1);
        assertThat(delivery.get("last_http_status").asInt()).isEqualTo(200);
        assertThat(delivery.get("signature_header").asString()).startsWith("t=").contains(",v1=");
    }

    @Test
    void retriesTransientFailuresWithExponentialBackoffUntilDelivered() throws Exception {
        String quoteId = createQuote("nordic-medtech", "Uppsala Med Center", 12, 12);

        JsonNode delivery = pollDeliveryUntilStatus("nordic-medtech", quoteId, "DELIVERED");
        assertThat(delivery.get("attempt_count").asInt()).isEqualTo(3);
        assertThat(delivery.get("last_http_status").asInt()).isEqualTo(200);
        assertThat(delivery.get("signature_header").asString()).contains(",v1=");
    }

    @Test
    void movesPermanentFailureToDeadLetterAndRecoversOnOneClickReplay() throws Exception {
        patchWebhookMode("apex-logistics", "PERMANENT_FAIL");
        String quoteId = createQuote("apex-logistics", "Maersk Contract Freight", 60, 12);

        JsonNode deadLetter = pollDeliveryUntilStatus("apex-logistics", quoteId, "DEAD_LETTER");
        assertThat(deadLetter.get("attempt_count").asInt()).isEqualTo(3);
        assertThat(deadLetter.get("last_http_status").asInt()).isEqualTo(503);
        String deliveryId = deadLetter.get("delivery_id").asString();

        patchWebhookMode("apex-logistics", "OK");

        HttpResponse<String> replayResp = http.send(
                HttpRequest.newBuilder(URI.create(baseUrl() + "/api/v1/webhooks/deliveries/" + deliveryId + "/replay"))
                        .header("X-Tenant-Id", "apex-logistics")
                        .POST(HttpRequest.BodyPublishers.noBody())
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertThat(replayResp.statusCode()).isEqualTo(202);

        JsonNode recovered = pollDeliveryUntilStatus("apex-logistics", quoteId, "DELIVERED");
        assertThat(recovered.get("attempt_count").asInt()).isEqualTo(1);
        assertThat(recovered.get("last_http_status").asInt()).isEqualTo(200);
    }

    @Test
    void rejectsBadSecretHmacWith401AndMovesToDeadLetter() throws Exception {
        patchWebhookMode("apex-logistics", "BAD_SECRET");
        String quoteId = createQuote("apex-logistics", "Tampered Secret Audit", 20, 12);

        JsonNode deadLetter = pollDeliveryUntilStatus("apex-logistics", quoteId, "DEAD_LETTER");
        assertThat(deadLetter.get("attempt_count").asInt()).isEqualTo(3);
        assertThat(deadLetter.get("last_http_status").asInt()).isEqualTo(401);
        assertThat(deadLetter.get("last_error").asString()).contains("401");

        patchWebhookMode("apex-logistics", "OK");
    }

    private String createQuote(String tenantId, String customer, int seats, int termMonths) throws Exception {
        String body = "{\"customer_name\":\"" + customer + "\",\"seats\":" + seats
                + ",\"term_months\":" + termMonths + ",\"addon_codes\":[],\"promo_discount_percent\":\"0.00\"}";
        HttpResponse<String> resp = http.send(
                HttpRequest.newBuilder(URI.create(baseUrl() + "/api/v1/quotes"))
                        .header("Content-Type", "application/json")
                        .header("X-Tenant-Id", tenantId)
                        .header("Idempotency-Key", "it4-" + UUID.randomUUID())
                        .POST(HttpRequest.BodyPublishers.ofString(body))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertThat(resp.statusCode()).isEqualTo(201);
        return jsonMapper.readTree(resp.body()).get("quote_id").asString();
    }

    private void patchWebhookMode(String tenantId, String mode) throws Exception {
        HttpResponse<String> resp = http.send(
                HttpRequest.newBuilder(URI.create(baseUrl() + "/api/v1/tenants/webhook-mode"))
                        .header("Content-Type", "application/json")
                        .header("X-Tenant-Id", tenantId)
                        .method("PATCH", HttpRequest.BodyPublishers.ofString("{\"webhook_mode\":\"" + mode + "\"}"))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertThat(resp.statusCode()).isEqualTo(200);
    }

    private byte[] pollUntilPdfReady(String tenantId, String quoteId) throws Exception {
        long deadline = System.currentTimeMillis() + 10_000L;
        while (System.currentTimeMillis() < deadline) {
            HttpResponse<byte[]> resp = http.send(
                    HttpRequest.newBuilder(URI.create(baseUrl() + "/api/v1/quotes/" + quoteId + "/pdf"))
                            .header("X-Tenant-Id", tenantId)
                            .GET()
                            .build(),
                    HttpResponse.BodyHandlers.ofByteArray()
            );
            if (resp.statusCode() == 200) {
                assertThat(resp.headers().firstValue("Content-Type").orElse("")).contains("application/pdf");
                return resp.body();
            }
            assertThat(resp.statusCode()).isEqualTo(202);
            Thread.sleep(150L);
        }
        throw new AssertionError("Timed out waiting for async PDF to become READY for quote " + quoteId);
    }

    private JsonNode pollDeliveryUntilStatus(String tenantId, String quoteId, String expectedStatus) throws Exception {
        long deadline = System.currentTimeMillis() + 12_000L;
        JsonNode last = null;
        while (System.currentTimeMillis() < deadline) {
            HttpResponse<String> resp = http.send(
                    HttpRequest.newBuilder(URI.create(baseUrl() + "/api/v1/webhooks/deliveries?quote_id=" + quoteId))
                            .header("X-Tenant-Id", tenantId)
                            .GET()
                            .build(),
                    HttpResponse.BodyHandlers.ofString()
            );
            assertThat(resp.statusCode()).isEqualTo(200);
            JsonNode list = jsonMapper.readTree(resp.body());
            if (list.isArray() && list.size() > 0) {
                last = list.get(0);
                if (expectedStatus.equals(last.get("status").asString())) {
                    return last;
                }
            }
            Thread.sleep(150L);
        }
        throw new AssertionError("Timed out waiting for webhook status=" + expectedStatus + ", last=" + last);
    }
}
