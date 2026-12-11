package com.cpq.quote;

import com.cpq.pricing.PricingModels.PricingBreakdown;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public final class QuoteModels {

    private QuoteModels() {}

    public record CreateQuoteRequest(
            @JsonProperty("customer_name") @NotBlank @Size(max = 200) String customerName,
            @JsonProperty("parent_quote_id") UUID parentQuoteId,
            @Min(1) @Max(100000) int seats,
            @JsonProperty("term_months") @Min(1) @Max(60) int termMonths,
            @JsonProperty("addon_codes") List<String> addonCodes,
            @JsonProperty("promo_discount_percent")
            @JsonFormat(shape = JsonFormat.Shape.STRING)
            @DecimalMin("0.00") @DecimalMax("0.50") BigDecimal promoDiscountPercent
    ) {}

    public record QuoteSummary(
            @JsonProperty("quote_id") UUID quoteId,
            @JsonProperty("tenant_id") String tenantId,
            @JsonProperty("quote_group_id") UUID quoteGroupId,
            @JsonProperty("version_number") int versionNumber,
            @JsonProperty("rule_version_id") UUID ruleVersionId,
            @JsonProperty("customer_name") String customerName,
            String currency,
            String subtotal,
            @JsonProperty("discount_total") String discountTotal,
            @JsonProperty("tax_total") String taxTotal,
            @JsonProperty("grand_total") String grandTotal,
            @JsonProperty("margin_percent") String marginPercent,
            String status,
            @JsonProperty("pdf_status") String pdfStatus,
            @JsonProperty("webhook_status") String webhookStatus,
            @JsonProperty("created_at") OffsetDateTime createdAt
    ) {}

    public record QuoteDetail(
            @JsonProperty("quote_id") UUID quoteId,
            @JsonProperty("tenant_id") String tenantId,
            @JsonProperty("quote_group_id") UUID quoteGroupId,
            @JsonProperty("version_number") int versionNumber,
            @JsonProperty("rule_version_id") UUID ruleVersionId,
            @JsonProperty("customer_name") String customerName,
            String currency,
            String subtotal,
            @JsonProperty("discount_total") String discountTotal,
            @JsonProperty("tax_total") String taxTotal,
            @JsonProperty("grand_total") String grandTotal,
            @JsonProperty("margin_percent") String marginPercent,
            String status,
            @JsonProperty("pdf_status") String pdfStatus,
            @JsonProperty("webhook_status") String webhookStatus,
            @JsonProperty("created_at") OffsetDateTime createdAt,
            CreateQuoteRequest request,
            PricingBreakdown breakdown
    ) {}

    public record CreateQuoteResult(
            QuoteDetail quote,
            boolean replayed
    ) {}
}
