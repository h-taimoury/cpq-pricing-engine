package com.cpq.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI cpqOpenApi(@Value("${cpq.version:0.1.0}") String version) {
        return new OpenAPI()
                .info(new Info()
                        .title("Multi-Tenant Dynamic Pricing & Quote Engine (CPQ)")
                        .version(version)
                        .description("Deterministic BigDecimal B2B pricing engine, immutable quote versions, idempotency, async PDF generation, and HMAC-signed CRM webhooks."));
    }
}
