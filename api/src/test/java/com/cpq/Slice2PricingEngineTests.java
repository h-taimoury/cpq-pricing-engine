package com.cpq;

import com.cpq.pricing.PricingEngine;
import com.cpq.pricing.PricingModels.AddonRule;
import com.cpq.pricing.PricingModels.PricingBreakdown;
import com.cpq.pricing.PricingModels.PricingRequest;
import com.cpq.pricing.PricingModels.PricingRule;
import com.cpq.pricing.PricingModels.RoiAssumptions;
import com.cpq.pricing.PricingModels.VolumeTier;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class Slice2PricingEngineTests {

    private final PricingEngine engine = new PricingEngine();
    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    private PricingRule sampleAcmeRule() {
        return new PricingRule(
                "EUR",
                new BigDecimal("0.19"),
                new BigDecimal("0.28"),
                new BigDecimal("45.00"),
                new BigDecimal("120.00"),
                List.of(
                        new VolumeTier(1, 24, new BigDecimal("120.00")),
                        new VolumeTier(25, 99, new BigDecimal("102.00")),
                        new VolumeTier(100, null, new BigDecimal("85.00"))
                ),
                List.of(
                        new AddonRule("DEDICATED_VPC", "Dedicated VPC", "FLAT", new BigDecimal("1500.00")),
                        new AddonRule("SSO_SAML", "SSO SAML", "PER_SEAT", new BigDecimal("8.00"))
                ),
                Map.of("12", new BigDecimal("0.00"), "24", new BigDecimal("0.08"), "36", new BigDecimal("0.15")),
                new RoiAssumptions(new BigDecimal("6.50"), new BigDecimal("85.00"), new BigDecimal("2500.00"))
        );
    }

    @Test
    void calculatesVolumeTierAddonsTaxAndRoiWithExactDecimalStrings() {
        PricingRule rule = sampleAcmeRule();
        PricingRequest req = new PricingRequest(
                50,
                24,
                List.of("DEDICATED_VPC", "SSO_SAML"),
                new BigDecimal("0.02")
        );

        PricingBreakdown out = engine.calculate(
                "acme-cloud",
                UUID.fromString("11111111-1111-1111-1111-111111111101"),
                1,
                "abc123",
                rule,
                req
        );

        assertThat(out.appliedUnitPrice()).isEqualTo("102.00");
        assertThat(out.seatSubtotal()).isEqualTo("122400.00");
        assertThat(out.addonsSubtotal()).isEqualTo("11100.00");
        assertThat(out.grossSubtotal()).isEqualTo("133500.00");
        assertThat(out.discountTotal()).isEqualTo("13350.00");
        assertThat(out.marginFloorClamped()).isFalse();
        assertThat(out.netSubtotal()).isEqualTo("120150.00");
        assertThat(out.taxTotal()).isEqualTo("22828.50");
        assertThat(out.grandTotal()).isEqualTo("142978.50");
        assertThat(out.amortizationSchedule()).hasSize(24);
        assertThat(out.paybackMonth()).isEqualTo(1);
    }

    @Test
    void clampsDiscountWhenCombinedDiscountWouldBreachMinMarginFloor() {
        PricingRule rule = sampleAcmeRule();
        PricingRequest req = new PricingRequest(
                120,
                36,
                List.of(),
                new BigDecimal("0.40")
        );

        PricingBreakdown out = engine.calculate(
                "acme-cloud",
                UUID.randomUUID(),
                1,
                "abc123",
                rule,
                req
        );

        assertThat(out.marginFloorClamped()).isTrue();
        assertThat(out.grossSubtotal()).isEqualTo("367200.00");
        assertThat(out.requestedDiscountTotal()).isEqualTo("201960.00");
        assertThat(out.netSubtotal()).isEqualTo("270000.00");
        assertThat(out.discountTotal()).isEqualTo("97200.00");
        assertThat(new BigDecimal(out.realizedMarginPercent())).isGreaterThanOrEqualTo(new BigDecimal("28.00"));
    }

    @Test
    void reconcilesPennyRoundingAcrossAllAmortizationMonths() {
        // 1 seat * 10.03 * 36 months with 1% promo = 357.47 net (indivisible by 36 -> remainder reconciled in month 36)
        PricingRule rule = new PricingRule(
                "USD",
                new BigDecimal("0.0825"),
                new BigDecimal("0.10"),
                new BigDecimal("2.00"),
                new BigDecimal("10.03"),
                List.of(new VolumeTier(1, null, new BigDecimal("10.03"))),
                List.of(),
                Map.of(),
                new RoiAssumptions(new BigDecimal("1.00"), new BigDecimal("5.00"), new BigDecimal("100.00"))
        );

        PricingBreakdown out = engine.calculate(
                "apex-logistics",
                UUID.randomUUID(),
                1,
                "def456",
                rule,
                new PricingRequest(1, 36, List.of(), new BigDecimal("0.01"))
        );

        assertThat(out.netSubtotal()).isEqualTo("357.47");
        BigDecimal sumOfMonths = out.amortizationSchedule().stream()
                .map(p -> new BigDecimal(p.monthlyAmortizedCost()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(sumOfMonths).isEqualByComparingTo(new BigDecimal(out.netSubtotal()));
        assertThat(out.paybackMonth()).isNull();
    }

    @Test
    void resolvesVolumeTiersDeterministicallyRegardlessOfInputOrder() {
        PricingRule unsortedRule = new PricingRule(
                "EUR",
                new BigDecimal("0.19"),
                new BigDecimal("0.20"),
                new BigDecimal("30.00"),
                new BigDecimal("120.00"),
                List.of(
                        new VolumeTier(100, null, new BigDecimal("85.00")),
                        new VolumeTier(1, 24, new BigDecimal("120.00")),
                        new VolumeTier(25, 99, new BigDecimal("102.00"))
                ),
                List.of(),
                Map.of(),
                new RoiAssumptions(new BigDecimal("4.00"), new BigDecimal("60.00"), new BigDecimal("500.00"))
        );

        PricingBreakdown out = engine.calculate(
                "acme-cloud",
                UUID.randomUUID(),
                1,
                "abc123",
                unsortedRule,
                new PricingRequest(50, 12, List.of(), BigDecimal.ZERO)
        );

        assertThat(out.appliedUnitPrice()).isEqualTo("102.00");
    }

    @Test
    void rejectsUnknownAddonCode() {
        PricingRule rule = sampleAcmeRule();
        PricingRequest req = new PricingRequest(10, 12, List.of("NON_EXISTENT_ADDON"), BigDecimal.ZERO);

        assertThatThrownBy(() -> engine.calculate("acme-cloud", UUID.randomUUID(), 1, "abc", rule, req))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("NON_EXISTENT_ADDON");
    }

    @Test
    void serializesPricingRuleDecimalsAsJsonStringsNotFloats() {
        String json = jsonMapper.writeValueAsString(sampleAcmeRule());

        assertThat(json).contains("\"tax_rate\":\"0.19\"");
        assertThat(json).contains("\"min_margin_floor\":\"0.28\"");
        assertThat(json).contains("\"unit_price\":\"102.00\"");
        assertThat(json).contains("\"amount\":\"1500.00\"");
        assertThat(json).contains("\"24\":\"0.08\"");
        assertThat(json).contains("\"implementation_fee\":\"2500.00\"");
    }
}
