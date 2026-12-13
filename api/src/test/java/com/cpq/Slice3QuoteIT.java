package com.cpq;

import com.cpq.pricing.PricingModels.ActiveRuleVersion;
import com.cpq.pricing.PricingModels.PricingRule;
import com.cpq.pricing.PricingModels.VolumeTier;
import com.cpq.pricing.TenantRuleService;
import com.cpq.quote.QuoteModels.CreateQuoteRequest;
import com.cpq.quote.QuoteModels.CreateQuoteResult;
import com.cpq.quote.QuoteService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Testcontainers
@SpringBootTest(properties = {
        "cpq.rate-limit.per-minute=1000",
        "cpq.workers.enabled=false"
})
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class Slice3QuoteIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private QuoteService quoteService;

    @Autowired
    private TenantRuleService tenantRuleService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private JsonMapper jsonMapper;

    @Test
    void stagesAcidOutboxReplaysIdempotentlyAndRejectsPayloadConflict() throws Exception {
        String key = "it-idem-" + UUID.randomUUID();
        String payloadA = """
                {
                  "customer_name": "RheinMetall Digital GmbH",
                  "seats": 50,
                  "term_months": 24,
                  "addon_codes": ["DEDICATED_VPC", "SSO_SAML"],
                  "promo_discount_percent": "0.02"
                }
                """;
        String payloadSemanticallySame = """
                {
                  "customer_name": "  RheinMetall Digital GmbH  ",
                  "seats": 50,
                  "term_months": 24,
                  "addon_codes": ["SSO_SAML", "DEDICATED_VPC"],
                  "promo_discount_percent": "0.020"
                }
                """;
        String payloadDifferent = """
                {
                  "customer_name": "RheinMetall Digital GmbH",
                  "seats": 55,
                  "term_months": 24,
                  "addon_codes": ["DEDICATED_VPC", "SSO_SAML"],
                  "promo_discount_percent": "0.02"
                }
                """;

        MvcResult created = mockMvc.perform(post("/api/v1/quotes")
                        .header("X-Tenant-Id", "acme-cloud")
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payloadA))
                .andExpect(status().isCreated())
                .andExpect(header().string("X-Idempotency-Replayed", "false"))
                .andExpect(jsonPath("$.grand_total").value("142978.50"))
                .andExpect(jsonPath("$.pdf_status").value("PENDING"))
                .andExpect(jsonPath("$.webhook_status").value("PENDING"))
                .andReturn();

        UUID quoteId = UUID.fromString(jsonMapper.readTree(created.getResponse().getContentAsString()).get("quote_id").asString());

        // Semantic replay returns 200 OK with exact same quote_id and creates zero duplicate outbox rows
        mockMvc.perform(post("/api/v1/quotes")
                        .header("X-Tenant-Id", "acme-cloud")
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payloadSemanticallySame))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Idempotency-Replayed", "true"))
                .andExpect(jsonPath("$.quote_id").value(quoteId.toString()))
                .andExpect(jsonPath("$.grand_total").value("142978.50"));

        // Different payload with same Idempotency-Key returns 409 Conflict ProblemDetail
        mockMvc.perform(post("/api/v1/quotes")
                        .header("X-Tenant-Id", "acme-cloud")
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payloadDifferent))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Idempotency Conflict"));

        // Verify ACID outbox rows: exactly 1 pdf_job and 1 webhook_delivery for quoteId
        Integer pdfCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM pdf_jobs WHERE tenant_id = 'acme-cloud' AND quote_id = ?",
                Integer.class, quoteId
        );
        Integer webhookCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM webhook_deliveries WHERE tenant_id = 'acme-cloud' AND quote_id = ?",
                Integer.class, quoteId
        );
        assertThat(pdfCount).isEqualTo(1);
        assertThat(webhookCount).isEqualTo(1);
    }

    @Test
    void handlesConcurrentIdempotencyStormWithoutDuplicateQuotesOrOutboxRows() throws Exception {
        String sharedKey = "it-storm-" + UUID.randomUUID();
        CreateQuoteRequest req = new CreateQuoteRequest(
                "Concurrent Buyers AG", null, 30, 12, List.of("SSO_SAML"), new BigDecimal("0.00")
        );

        int threads = 10;
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<CreateQuoteResult>> futures = new ArrayList<>();

        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await();
                    return quoteService.createQuote("acme-cloud", sharedKey, req);
                }));
            }
            ready.await();
            start.countDown();

            List<CreateQuoteResult> results = new ArrayList<>();
            for (Future<CreateQuoteResult> f : futures) {
                results.add(f.get());
            }

            Set<UUID> distinctQuoteIds = results.stream()
                    .map(r -> r.quote().quoteId())
                    .collect(Collectors.toSet());
            long freshCount = results.stream().filter(r -> !r.replayed()).count();
            long replayCount = results.stream().filter(CreateQuoteResult::replayed).count();

            assertThat(distinctQuoteIds).hasSize(1);
            assertThat(freshCount).isEqualTo(1);
            assertThat(replayCount).isEqualTo(threads - 1);

            UUID singleQuoteId = distinctQuoteIds.iterator().next();
            Integer pdfRows = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM pdf_jobs WHERE quote_id = ?", Integer.class, singleQuoteId
            );
            Integer webhookRows = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM webhook_deliveries WHERE quote_id = ?", Integer.class, singleQuoteId
            );
            assertThat(pdfRows).isEqualTo(1);
            assertThat(webhookRows).isEqualTo(1);
        }
    }

    @Test
    void chainsImmutableRevisionsAcrossRuleVersionsAndConcurrentUpdates() throws Exception {
        CreateQuoteResult v1 = quoteService.createQuote(
                "nordic-medtech",
                "rev-v1-" + UUID.randomUUID(),
                new CreateQuoteRequest("Karolinska Clinics", null, 15, 24, List.of("EU_MDR_AUDIT"), new BigDecimal("0.00"))
        );
        assertThat(v1.quote().versionNumber()).isEqualTo(1);

        // Publish a new pricing rule v2 for nordic-medtech (higher mid-tier unit price)
        ActiveRuleVersion active = tenantRuleService.getActiveRule("nordic-medtech");
        PricingRule oldRule = active.rule();
        PricingRule updatedRule = new PricingRule(
                oldRule.currency(),
                oldRule.taxRate(),
                oldRule.minMarginFloor(),
                oldRule.unitCost(),
                oldRule.baseUnitPrice(),
                List.of(
                        new VolumeTier(1, 9, new BigDecimal("420.00")),
                        new VolumeTier(10, 49, new BigDecimal("395.00")),
                        new VolumeTier(50, null, new BigDecimal("340.00"))
                ),
                oldRule.addons(),
                oldRule.termDiscounts(),
                oldRule.roiAssumptions()
        );
        ActiveRuleVersion ruleV2 = tenantRuleService.publishNewRuleVersion("nordic-medtech", updatedRule);
        assertThat(ruleV2.version()).isEqualTo(2);

        // Create revision v2 chained to v1
        CreateQuoteResult v2 = quoteService.createQuote(
                "nordic-medtech",
                "rev-v2-" + UUID.randomUUID(),
                new CreateQuoteRequest("Karolinska Clinics", v1.quote().quoteId(), 15, 24, List.of("EU_MDR_AUDIT"), new BigDecimal("0.00"))
        );

        assertThat(v2.quote().quoteGroupId()).isEqualTo(v1.quote().quoteGroupId());
        assertThat(v2.quote().versionNumber()).isEqualTo(2);
        assertThat(v2.quote().breakdown().ruleVersion()).isEqualTo(2);
        assertThat(v2.quote().grandTotal()).isNotEqualTo(v1.quote().grandTotal());

        // Reload v1 and verify it remained 100% immutable
        var v1Reloaded = quoteService.getQuote("nordic-medtech", v1.quote().quoteId());
        assertThat(v1Reloaded.grandTotal()).isEqualTo(v1.quote().grandTotal());
        assertThat(v1Reloaded.breakdown().ruleVersion()).isEqualTo(1);

        // Concurrent revisions on the same quote_group_id produce gap-free versions 3..7
        int concurrentRevs = 5;
        CountDownLatch ready = new CountDownLatch(concurrentRevs);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<CreateQuoteResult>> revFutures = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(concurrentRevs)) {
            for (int i = 0; i < concurrentRevs; i++) {
                final int seats = 20 + i;
                revFutures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await();
                    return quoteService.createQuote(
                            "nordic-medtech",
                            "rev-conc-" + UUID.randomUUID(),
                            new CreateQuoteRequest("Karolinska Clinics", v1.quote().quoteId(), seats, 24, List.of(), BigDecimal.ZERO)
                    );
                }));
            }
            ready.await();
            start.countDown();

            Set<Integer> versions = new java.util.HashSet<>();
            for (Future<CreateQuoteResult> f : revFutures) {
                versions.add(f.get().quote().versionNumber());
            }
            assertThat(versions).containsExactlyInAnyOrder(3, 4, 5, 6, 7);
        }
    }

    @Test
    void enforcesStrictCrossTenantIsolationForReadsRevisionsAndIdempotencyKeys() throws Exception {
        String sharedKeyAcrossTenants = "cross-tenant-key-" + UUID.randomUUID();

        MvcResult acmeCreated = mockMvc.perform(post("/api/v1/quotes")
                        .header("X-Tenant-Id", "acme-cloud")
                        .header("Idempotency-Key", sharedKeyAcrossTenants)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customer_name\":\"Acme Secret Client\",\"seats\":25,\"term_months\":12,\"addon_codes\":[]}"))
                .andExpect(status().isCreated())
                .andReturn();

        JsonNode acmeNode = jsonMapper.readTree(acmeCreated.getResponse().getContentAsString());
        String acmeQuoteId = acmeNode.get("quote_id").asString();

        // Another tenant cannot fetch acme-cloud's quote by ID
        mockMvc.perform(get("/api/v1/quotes/" + acmeQuoteId)
                        .header("X-Tenant-Id", "apex-logistics"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Quote Not Found"));

        // Another tenant cannot chain a revision off acme-cloud's quote
        mockMvc.perform(post("/api/v1/quotes")
                        .header("X-Tenant-Id", "apex-logistics")
                        .header("Idempotency-Key", "hijack-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customer_name\":\"Hijack Attempt\",\"parent_quote_id\":\"" + acmeQuoteId + "\",\"seats\":25,\"term_months\":12,\"addon_codes\":[]}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Quote Not Found"));

        // Another tenant CAN reuse the exact same Idempotency-Key string independently
        mockMvc.perform(post("/api/v1/quotes")
                        .header("X-Tenant-Id", "apex-logistics")
                        .header("Idempotency-Key", sharedKeyAcrossTenants)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customer_name\":\"Apex Freight Client\",\"seats\":60,\"term_months\":12,\"addon_codes\":[]}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("X-Idempotency-Replayed", "false"))
                .andExpect(jsonPath("$.tenant_id").value("apex-logistics"))
                .andExpect(jsonPath("$.currency").value("USD"));
    }
}
