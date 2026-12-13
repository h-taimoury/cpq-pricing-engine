package com.cpq;

import com.cpq.pdf.QuotePdfGenerator;
import com.cpq.pricing.PricingModels.AmortizationPoint;
import com.cpq.pricing.PricingModels.PricingBreakdown;
import com.cpq.pricing.PricingModels.SelectedAddonLine;
import com.cpq.quote.QuoteModels.CreateQuoteRequest;
import com.cpq.quote.QuoteModels.QuoteDetail;
import com.cpq.webhook.HmacSignature;
import com.cpq.webhook.WebhookUrlValidator;
import org.junit.jupiter.api.Test;
import org.openpdf.text.pdf.PdfReader;
import org.openpdf.text.pdf.parser.PdfTextExtractor;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class Slice4OutboxUnitTests {

    @Test
    void hmacSignsAndVerifiesConstantTimeAndRejectsTamperingOrReplay() {
        String secret = "whsec_unit_test_secret";
        String body = "{\"event_type\":\"quote.created\",\"grand_total\":\"142978.50\"}";
        long now = 1_800_000_000L;

        String header = HmacSignature.sign(secret, now, body);
        assertThat(header).startsWith("t=1800000000,v1=");
        assertThat(HmacSignature.verify(secret, header, body, now + 5, 300L)).isTrue();

        assertThat(HmacSignature.verify(secret, header, body + " ", now + 5, 300L)).isFalse();
        assertThat(HmacSignature.verify("wrong_secret", header, body, now + 5, 300L)).isFalse();
        assertThat(HmacSignature.verify(secret, header, body, now + 600, 300L)).isFalse();
        assertThat(HmacSignature.verify(secret, "malformed", body, now, 300L)).isFalse();
    }

    @Test
    void ssrfValidatorAllowsBuiltInMockCrmAndBlocksPrivateOrMetadataHosts() {
        assertThat(WebhookUrlValidator.validate("http://127.0.0.1:8080/internal/mock-crm").getPath())
                .isEqualTo("/internal/mock-crm");

        List<String> blockedUrls = List.of(
                "http://169.254.169.254/latest/meta-data/",
                "http://10.0.0.1/internal",
                "http://172.16.0.5:5432/",
                "http://192.168.1.10/hook",
                "http://127.0.0.1:5432/not-mock-crm",
                "file:///etc/passwd"
        );
        for (String url : blockedUrls) {
            assertThatThrownBy(() -> WebhookUrlValidator.validate(url))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void openPdf4RendersValidReadableCommercialQuotePdf() throws Exception {
        QuotePdfGenerator generator = new QuotePdfGenerator();
        UUID quoteId = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa4");
        UUID groupId = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbb4");
        UUID ruleId = UUID.fromString("11111111-1111-1111-1111-111111111101");

        PricingBreakdown breakdown = new PricingBreakdown(
                "acme-cloud", ruleId, 1, "abc123def4567890", "EUR", 50, 24,
                "102.00", "122400.00",
                List.of(new SelectedAddonLine("DEDICATED_VPC", "Dedicated EU Sovereign VPC", "FLAT", "1500.00", "1500.00")),
                "1500.00", "123900.00", "8.00", "2.00", "12390.00", "12390.00",
                true, "28.00", "28.00", "111510.00", "19.00", "21186.90", "132696.90", 2,
                List.of(
                        new AmortizationPoint(1, "4646.25", "7146.25", "27625.00", "20478.75"),
                        new AmortizationPoint(24, "4646.25", "114010.00", "663000.00", "548990.00")
                )
        );
        QuoteDetail detail = new QuoteDetail(
                quoteId, "acme-cloud", groupId, 2, ruleId, "Siemens Mobility GmbH",
                "EUR", "123900.00", "12390.00", "21186.90", "132696.90", "28.00",
                "FINALIZED", "PENDING", "PENDING",
                OffsetDateTime.of(2026, 12, 11, 18, 0, 0, 0, ZoneOffset.UTC),
                new CreateQuoteRequest("Siemens Mobility GmbH", null, 50, 24, List.of("DEDICATED_VPC"), new BigDecimal("0.02")),
                breakdown
        );

        byte[] pdfBytes = generator.generate(detail, "Acme Cloud Infrastructure GmbH");
        assertThat(pdfBytes.length).isGreaterThan(1500);
        assertThat(new String(pdfBytes, 0, 5, StandardCharsets.US_ASCII)).isEqualTo("%PDF-");

        try (PdfReader reader = new PdfReader(pdfBytes)) {
            assertThat(reader.getNumberOfPages()).isGreaterThanOrEqualTo(1);
            String pageText = new PdfTextExtractor(reader).getTextFromPage(1);
            assertThat(pageText).contains("Acme Cloud Infrastructure GmbH");
            assertThat(pageText).contains("Siemens Mobility GmbH");
            assertThat(pageText).contains("132696.90");
            assertThat(pageText).contains("Margin Floor Guardrail Active");
        }
    }
}
