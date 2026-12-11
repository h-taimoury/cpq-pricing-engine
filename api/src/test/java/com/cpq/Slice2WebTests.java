package com.cpq;

import com.cpq.pricing.PricingController;
import com.cpq.pricing.PricingModels.PricingBreakdown;
import com.cpq.pricing.TenantNotFoundException;
import com.cpq.pricing.TenantRuleService;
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

import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = PricingController.class)
@Import(Slice2WebTests.MetricsTestConfig.class)
class Slice2WebTests {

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
    private TenantRuleService tenantRuleService;

    @Test
    void returns400ProblemDetailWhenTenantHeaderMissing() throws Exception {
        mockMvc.perform(get("/api/v1/rules/active"))
                .andExpect(status().isBadRequest())
                .andExpect(header().exists("X-Correlation-ID"))
                .andExpect(jsonPath("$.title").value("Bad Request"))
                .andExpect(jsonPath("$.detail").value("Header X-Tenant-Id is required"));
    }

    @Test
    void returns404ProblemDetailForUnknownTenant() throws Exception {
        when(tenantRuleService.getActiveRule("ghost-tenant"))
                .thenThrow(new TenantNotFoundException("Unknown tenant: ghost-tenant"));

        mockMvc.perform(get("/api/v1/rules/active").header("X-Tenant-Id", "ghost-tenant"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Tenant Not Found"))
                .andExpect(jsonPath("$.detail").value("Unknown tenant: ghost-tenant"));
    }

    @Test
    void returns400WithFieldErrorsWhenPreviewRequestInvalid() throws Exception {
        mockMvc.perform(post("/api/v1/pricing/preview")
                        .header("X-Tenant-Id", "acme-cloud")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"seats\":0,\"term_months\":24,\"addon_codes\":[]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Validation Error"))
                .andExpect(jsonPath("$.errors[0]").exists());
    }

    @Test
    void returns200WithStringEncodedDecimalsForValidPreview() throws Exception {
        PricingBreakdown stub = new PricingBreakdown(
                "acme-cloud",
                UUID.fromString("11111111-1111-1111-1111-111111111101"),
                1,
                "abc123",
                "EUR",
                50,
                24,
                "102.00",
                "122400.00",
                List.of(),
                "0.00",
                "122400.00",
                "8.00",
                "0.00",
                "9792.00",
                "9792.00",
                false,
                "28.00",
                "52.00",
                "112608.00",
                "19.00",
                "21395.52",
                "134003.52",
                1,
                List.of()
        );
        when(tenantRuleService.preview(eq("acme-cloud"), any())).thenReturn(stub);

        mockMvc.perform(post("/api/v1/pricing/preview")
                        .header("X-Tenant-Id", "acme-cloud")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"seats\":50,\"term_months\":24,\"addon_codes\":[],\"promo_discount_percent\":\"0.00\"}"))
                .andExpect(status().isOk())
                .andExpect(header().exists("X-Correlation-ID"))
                .andExpect(jsonPath("$.tenant_id").value("acme-cloud"))
                .andExpect(jsonPath("$.grand_total").value("134003.52"));
    }
}
