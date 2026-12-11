package com.cpq.pricing;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import tools.jackson.databind.annotation.JsonSerialize;
import tools.jackson.databind.ser.std.ToStringSerializer;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class PricingModels {

    private PricingModels() {}

    public record TenantSummary(
            @JsonProperty("tenant_id") String tenantId,
            @JsonProperty("display_name") String displayName,
            String currency,
            @JsonProperty("webhook_mode") String webhookMode,
            @JsonProperty("active_rule_version") int activeRuleVersion,
            @JsonProperty("active_rule_checksum_sha256") String activeRuleChecksumSha256
    ) {}

    public record ActiveRuleVersion(
            @JsonProperty("rule_version_id") UUID ruleVersionId,
            @JsonProperty("tenant_id") String tenantId,
            int version,
            @JsonProperty("checksum_sha256") String checksumSha256,
            @JsonProperty("created_at") OffsetDateTime createdAt,
            PricingRule rule
    ) {}

    public record VolumeTier(
            @JsonProperty("min_qty") @Min(1) int minQty,
            @JsonProperty("max_qty") Integer maxQty,
            @JsonProperty("unit_price")
            @JsonFormat(shape = JsonFormat.Shape.STRING)
            @NotNull @DecimalMin("0.01") BigDecimal unitPrice
    ) {}

    public record AddonRule(
            @NotBlank String code,
            @NotBlank String label,
            @JsonProperty("pricing_type") @NotBlank @Pattern(regexp = "FLAT|PER_SEAT") String pricingType,
            @JsonFormat(shape = JsonFormat.Shape.STRING)
            @NotNull @DecimalMin("0.00") BigDecimal amount
    ) {}

    public record RoiAssumptions(
            @JsonProperty("monthly_hours_saved_per_seat")
            @JsonFormat(shape = JsonFormat.Shape.STRING)
            @NotNull @DecimalMin("0.00") BigDecimal monthlyHoursSavedPerSeat,
            @JsonProperty("hourly_rate")
            @JsonFormat(shape = JsonFormat.Shape.STRING)
            @NotNull @DecimalMin("0.00") BigDecimal hourlyRate,
            @JsonProperty("implementation_fee")
            @JsonFormat(shape = JsonFormat.Shape.STRING)
            @NotNull @DecimalMin("0.00") BigDecimal implementationFee
    ) {}

    public record PricingRule(
            @NotBlank @Pattern(regexp = "EUR|USD") String currency,
            @JsonProperty("tax_rate")
            @JsonFormat(shape = JsonFormat.Shape.STRING)
            @NotNull @DecimalMin("0.00") @DecimalMax("1.00") BigDecimal taxRate,
            @JsonProperty("min_margin_floor")
            @JsonFormat(shape = JsonFormat.Shape.STRING)
            @NotNull @DecimalMin("0.00") @DecimalMax("0.95") BigDecimal minMarginFloor,
            @JsonProperty("unit_cost")
            @JsonFormat(shape = JsonFormat.Shape.STRING)
            @NotNull @DecimalMin("0.00") BigDecimal unitCost,
            @JsonProperty("base_unit_price")
            @JsonFormat(shape = JsonFormat.Shape.STRING)
            @NotNull @DecimalMin("0.01") BigDecimal baseUnitPrice,
            @JsonProperty("volume_tiers") @NotEmpty @Valid List<VolumeTier> volumeTiers,
            @NotNull @Valid List<AddonRule> addons,
            @JsonProperty("term_discounts")
            @JsonSerialize(contentUsing = ToStringSerializer.class)
            @NotNull Map<String, BigDecimal> termDiscounts,
            @JsonProperty("roi_assumptions") @NotNull @Valid RoiAssumptions roiAssumptions
    ) {}

    public record PricingRequest(
            @Min(1) @Max(100000) int seats,
            @JsonProperty("term_months") @Min(1) @Max(60) int termMonths,
            @JsonProperty("addon_codes") List<String> addonCodes,
            @JsonProperty("promo_discount_percent")
            @JsonFormat(shape = JsonFormat.Shape.STRING)
            @DecimalMin("0.00") @DecimalMax("0.50") BigDecimal promoDiscountPercent
    ) {}

    public record SelectedAddonLine(
            String code,
            String label,
            @JsonProperty("pricing_type") String pricingType,
            @JsonProperty("unit_amount") String unitAmount,
            @JsonProperty("line_total") String lineTotal
    ) {}

    public record AmortizationPoint(
            int month,
            @JsonProperty("monthly_amortized_cost") String monthlyAmortizedCost,
            @JsonProperty("cumulative_spend") String cumulativeSpend,
            @JsonProperty("cumulative_gross_savings") String cumulativeGrossSavings,
            @JsonProperty("net_cumulative_roi") String netCumulativeRoi
    ) {}

    public record PricingBreakdown(
            @JsonProperty("tenant_id") String tenantId,
            @JsonProperty("rule_version_id") UUID ruleVersionId,
            @JsonProperty("rule_version") int ruleVersion,
            @JsonProperty("rule_checksum_sha256") String ruleChecksumSha256,
            String currency,
            int seats,
            @JsonProperty("term_months") int termMonths,
            @JsonProperty("applied_unit_price") String appliedUnitPrice,
            @JsonProperty("seat_subtotal") String seatSubtotal,
            @JsonProperty("selected_addons") List<SelectedAddonLine> selectedAddons,
            @JsonProperty("addons_subtotal") String addonsSubtotal,
            @JsonProperty("gross_subtotal") String grossSubtotal,
            @JsonProperty("term_discount_rate") String termDiscountRate,
            @JsonProperty("promo_discount_rate") String promoDiscountRate,
            @JsonProperty("requested_discount_total") String requestedDiscountTotal,
            @JsonProperty("discount_total") String discountTotal,
            @JsonProperty("margin_floor_clamped") boolean marginFloorClamped,
            @JsonProperty("min_margin_floor_percent") String minMarginFloorPercent,
            @JsonProperty("realized_margin_percent") String realizedMarginPercent,
            @JsonProperty("net_subtotal") String netSubtotal,
            @JsonProperty("tax_rate") String taxRate,
            @JsonProperty("tax_total") String taxTotal,
            @JsonProperty("grand_total") String grandTotal,
            @JsonProperty("payback_month") Integer paybackMonth,
            @JsonProperty("amortization_schedule") List<AmortizationPoint> amortizationSchedule
    ) {}
}
