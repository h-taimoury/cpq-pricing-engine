package com.cpq;

import com.cpq.pricing.PricingModels.PricingBreakdown;
import com.cpq.quote.IdempotencyConflictException;
import com.cpq.quote.QuoteController;
import com.cpq.quote.QuoteModels.CreateQuoteRequest;
import com.cpq.quote.QuoteModels.CreateQuoteResult;
import com.cpq.quote.QuoteModels.QuoteDetail;
import com.cpq.quote.QuoteService;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = QuoteController.class)
@Import(Slice3QuoteWebTests.MetricsTestConfig.class)
class Slice3QuoteWebTests {

    @TestConfiguration
    static class MetricsTestConfig {
        @Bean
        MeterRegistry meterRegistry() {
            return new SimpleMeterRegistry();
        }
    }

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private QuoteService quoteService;

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    private QuoteDetail sampleDetail() {
        UUID quoteId = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa1");
        UUID groupId = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbb1");
        UUID ruleId = UUID.fromString("11111111-1111-1111-1111-111111111101");
        CreateQuoteRequest req = new CreateQuoteRequest("Siemens Mobility GmbH", null, 50, 24, List.of("SSO_SAML"), new BigDecimal("0.02"));
        PricingBreakdown breakdown = new PricingBreakdown(
                "acme-cloud", ruleId, 1, "abc", "EUR", 50, 24,
                "102.00", "122400.00", List.of(), "9600.00", "132000.00",
                "8.00", "2.00", "13200.00", "13200.00", false, "28.00", "54.55",
                "118800.00", "19.00", "22572.00", "141372.00", 1, List.of()
        );
        return new QuoteDetail(
                quoteId, "acme-cloud", groupId, 1, ruleId, "Siemens Mobility GmbH",
                "EUR", "132000.00", "13200.00", "22572.00", "141372.00", "54.55",
                "FINALIZED", "PENDING", "PENDING",
                OffsetDateTime.of(2026, 12, 11, 12, 0, 0, 0, ZoneOffset.UTC),
                req, breakdown
        );
    }

    @Test
    void returns201WithReplayFalseOnFreshQuoteAnd200WithReplayTrueOnDuplicate() throws Exception {
        QuoteDetail detail = sampleDetail();
        when(quoteService.createQuote(eq("acme-cloud"), eq("key-1"), any()))
                .thenReturn(new CreateQuoteResult(detail, false))
                .thenReturn(new CreateQuoteResult(detail, true));

        String body = "{\"customer_name\":\"Siemens Mobility GmbH\",\"seats\":50,\"term_months\":24,\"addon_codes\":[\"SSO_SAML\"],\"promo_discount_percent\":\"0.02\"}";

        mockMvc.perform(post("/api/v1/quotes")
                        .header("X-Tenant-Id", "acme-cloud")
                        .header("Idempotency-Key", "key-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(header().string("X-Idempotency-Replayed", "false"))
                .andExpect(jsonPath("$.quote_id").value(detail.quoteId().toString()))
                .andExpect(jsonPath("$.grand_total").value("141372.00"));

        mockMvc.perform(post("/api/v1/quotes")
                        .header("X-Tenant-Id", "acme-cloud")
                        .header("Idempotency-Key", "key-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Idempotency-Replayed", "true"))
                .andExpect(jsonPath("$.quote_id").value(detail.quoteId().toString()));
    }

    @Test
    void returns409ProblemDetailOnIdempotencyConflict() throws Exception {
        when(quoteService.createQuote(eq("acme-cloud"), eq("key-conflict"), any()))
                .thenThrow(new IdempotencyConflictException("Key reused with different payload"));

        mockMvc.perform(post("/api/v1/quotes")
                        .header("X-Tenant-Id", "acme-cloud")
                        .header("Idempotency-Key", "key-conflict")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customer_name\":\"Bosch\",\"seats\":10,\"term_months\":12,\"addon_codes\":[]}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Idempotency Conflict"))
                .andExpect(jsonPath("$.status").value(409));
    }

    @Test
    void canonicalRequestHashNormalizesAddonOrderWhitespaceAndPromoScale() {
        CreateQuoteRequest r1 = new CreateQuoteRequest("  ACME Corp ", null, 50, 24, List.of("SSO_SAML", "DEDICATED_VPC"), new BigDecimal("0.02"));
        CreateQuoteRequest r2 = new CreateQuoteRequest("ACME Corp", null, 50, 24, List.of("DEDICATED_VPC", "SSO_SAML", "SSO_SAML"), new BigDecimal("0.0200"));
        CreateQuoteRequest r3 = new CreateQuoteRequest("ACME Corp", null, 51, 24, List.of("DEDICATED_VPC", "SSO_SAML"), new BigDecimal("0.02"));

        String h1 = QuoteService.computeCanonicalRequestHash(r1, jsonMapper);
        String h2 = QuoteService.computeCanonicalRequestHash(r2, jsonMapper);
        String h3 = QuoteService.computeCanonicalRequestHash(r3, jsonMapper);

        assertThat(h1).isEqualTo(h2);
        assertThat(h1).isNotEqualTo(h3);
    }
}
