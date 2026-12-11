package com.cpq.pricing;

import com.cpq.pricing.PricingModels.AddonRule;
import com.cpq.pricing.PricingModels.AmortizationPoint;
import com.cpq.pricing.PricingModels.PricingBreakdown;
import com.cpq.pricing.PricingModels.PricingRequest;
import com.cpq.pricing.PricingModels.PricingRule;
import com.cpq.pricing.PricingModels.SelectedAddonLine;
import com.cpq.pricing.PricingModels.VolumeTier;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Component
public class PricingEngine {

    private static final int INTERMEDIATE_SCALE = 6;
    private static final int CURRENCY_SCALE = 2;
    private static final BigDecimal HUNDRED = new BigDecimal("100");
    private static final BigDecimal MAX_PROMO_RATE = new BigDecimal("0.50");

    public PricingBreakdown calculate(
            String tenantId,
            UUID ruleVersionId,
            int ruleVersion,
            String ruleChecksumSha256,
            PricingRule rule,
            PricingRequest request
    ) {
        if (request.seats() < 1 || request.seats() > 100_000) {
            throw new IllegalArgumentException("seats must be between 1 and 100000");
        }
        if (request.termMonths() < 1 || request.termMonths() > 60) {
            throw new IllegalArgumentException("term_months must be between 1 and 60");
        }

        BigDecimal promoRate = request.promoDiscountPercent() != null
                ? request.promoDiscountPercent()
                : BigDecimal.ZERO;
        if (promoRate.compareTo(BigDecimal.ZERO) < 0 || promoRate.compareTo(MAX_PROMO_RATE) > 0) {
            throw new IllegalArgumentException("promo_discount_percent must be between 0.00 and 0.50");
        }

        BigDecimal seatsBd = BigDecimal.valueOf(request.seats());
        BigDecimal monthsBd = BigDecimal.valueOf(request.termMonths());

        BigDecimal unitPrice = resolveUnitPrice(rule, request.seats());
        BigDecimal seatSubtotal = unitPrice
                .multiply(seatsBd)
                .multiply(monthsBd)
                .setScale(CURRENCY_SCALE, RoundingMode.HALF_UP);

        Map<String, AddonRule> addonCatalog = rule.addons().stream()
                .collect(Collectors.toMap(AddonRule::code, Function.identity(), (a, b) -> a));

        List<String> requestedCodes = request.addonCodes() != null ? request.addonCodes() : List.of();
        LinkedHashSet<String> uniqueCodes = new LinkedHashSet<>(requestedCodes);

        List<SelectedAddonLine> selectedLines = new ArrayList<>();
        BigDecimal addonsSubtotal = BigDecimal.ZERO.setScale(CURRENCY_SCALE, RoundingMode.HALF_UP);

        for (String code : uniqueCodes) {
            AddonRule addon = addonCatalog.get(code);
            if (addon == null) {
                throw new IllegalArgumentException("Unknown addon code for tenant '" + tenantId + "': " + code);
            }
            BigDecimal lineTotal = switch (addon.pricingType()) {
                case "FLAT" -> addon.amount().setScale(CURRENCY_SCALE, RoundingMode.HALF_UP);
                case "PER_SEAT" -> addon.amount()
                        .multiply(seatsBd)
                        .multiply(monthsBd)
                        .setScale(CURRENCY_SCALE, RoundingMode.HALF_UP);
                default -> throw new IllegalArgumentException("Unsupported addon pricing_type: " + addon.pricingType());
            };
            addonsSubtotal = addonsSubtotal.add(lineTotal);
            selectedLines.add(new SelectedAddonLine(
                    addon.code(),
                    addon.label(),
                    addon.pricingType(),
                    formatMoney(addon.amount()),
                    formatMoney(lineTotal)
            ));
        }

        BigDecimal grossSubtotal = seatSubtotal.add(addonsSubtotal);
        BigDecimal termRate = rule.termDiscounts()
                .getOrDefault(String.valueOf(request.termMonths()), BigDecimal.ZERO);
        BigDecimal combinedRate = termRate.add(promoRate);

        BigDecimal requestedDiscountTotal = grossSubtotal
                .multiply(combinedRate)
                .setScale(CURRENCY_SCALE, RoundingMode.HALF_UP);
        BigDecimal rawNetSubtotal = grossSubtotal.subtract(requestedDiscountTotal);

        BigDecimal totalCost = rule.unitCost()
                .multiply(seatsBd)
                .multiply(monthsBd)
                .setScale(CURRENCY_SCALE, RoundingMode.HALF_UP);

        BigDecimal oneMinusFloor = BigDecimal.ONE.subtract(rule.minMarginFloor());
        BigDecimal minAllowedNet = totalCost.divide(oneMinusFloor, CURRENCY_SCALE, RoundingMode.CEILING);

        boolean marginFloorClamped = false;
        BigDecimal netSubtotal;
        BigDecimal effectiveDiscountTotal;

        if (rawNetSubtotal.compareTo(minAllowedNet) < 0) {
            marginFloorClamped = true;
            netSubtotal = minAllowedNet.min(grossSubtotal);
            effectiveDiscountTotal = grossSubtotal.subtract(netSubtotal);
        } else {
            netSubtotal = rawNetSubtotal;
            effectiveDiscountTotal = requestedDiscountTotal;
        }

        BigDecimal realizedMarginPercent = netSubtotal.compareTo(BigDecimal.ZERO) > 0
                ? netSubtotal.subtract(totalCost)
                        .divide(netSubtotal, INTERMEDIATE_SCALE, RoundingMode.HALF_UP)
                        .multiply(HUNDRED)
                        .setScale(CURRENCY_SCALE, RoundingMode.HALF_UP)
                : BigDecimal.ZERO.setScale(CURRENCY_SCALE, RoundingMode.HALF_UP);

        BigDecimal taxTotal = netSubtotal
                .multiply(rule.taxRate())
                .setScale(CURRENCY_SCALE, RoundingMode.HALF_UP);
        BigDecimal grandTotal = netSubtotal.add(taxTotal);

        BigDecimal baseMonthlyCost = netSubtotal.divide(monthsBd, CURRENCY_SCALE, RoundingMode.DOWN);
        BigDecimal amortizationRemainder = netSubtotal.subtract(baseMonthlyCost.multiply(monthsBd));

        BigDecimal monthlyGrossSavings = rule.roiAssumptions().monthlyHoursSavedPerSeat()
                .multiply(seatsBd)
                .multiply(rule.roiAssumptions().hourlyRate())
                .setScale(CURRENCY_SCALE, RoundingMode.HALF_UP);

        BigDecimal cumulativeSpend = rule.roiAssumptions().implementationFee()
                .setScale(CURRENCY_SCALE, RoundingMode.HALF_UP);
        BigDecimal cumulativeSavings = BigDecimal.ZERO.setScale(CURRENCY_SCALE, RoundingMode.HALF_UP);
        Integer paybackMonth = null;

        List<AmortizationPoint> schedule = new ArrayList<>(request.termMonths());
        for (int month = 1; month <= request.termMonths(); month++) {
            BigDecimal monthlyCost = (month == request.termMonths())
                    ? baseMonthlyCost.add(amortizationRemainder)
                    : baseMonthlyCost;

            cumulativeSpend = cumulativeSpend.add(monthlyCost);
            cumulativeSavings = cumulativeSavings.add(monthlyGrossSavings);
            BigDecimal netRoi = cumulativeSavings.subtract(cumulativeSpend);

            if (paybackMonth == null && netRoi.compareTo(BigDecimal.ZERO) >= 0) {
                paybackMonth = month;
            }

            schedule.add(new AmortizationPoint(
                    month,
                    formatMoney(monthlyCost),
                    formatMoney(cumulativeSpend),
                    formatMoney(cumulativeSavings),
                    formatMoney(netRoi)
            ));
        }

        return new PricingBreakdown(
                tenantId,
                ruleVersionId,
                ruleVersion,
                ruleChecksumSha256,
                rule.currency(),
                request.seats(),
                request.termMonths(),
                formatMoney(unitPrice),
                formatMoney(seatSubtotal),
                selectedLines,
                formatMoney(addonsSubtotal),
                formatMoney(grossSubtotal),
                formatPercent(termRate),
                formatPercent(promoRate),
                formatMoney(requestedDiscountTotal),
                formatMoney(effectiveDiscountTotal),
                marginFloorClamped,
                formatPercent(rule.minMarginFloor()),
                realizedMarginPercent.toPlainString(),
                formatMoney(netSubtotal),
                formatPercent(rule.taxRate()),
                formatMoney(taxTotal),
                formatMoney(grandTotal),
                paybackMonth,
                schedule
        );
    }

    private BigDecimal resolveUnitPrice(PricingRule rule, int seats) {
        List<VolumeTier> sortedTiers = rule.volumeTiers().stream()
                .sorted(Comparator.comparingInt(VolumeTier::minQty))
                .toList();
        for (VolumeTier tier : sortedTiers) {
            boolean meetsMin = seats >= tier.minQty();
            boolean meetsMax = tier.maxQty() == null || seats <= tier.maxQty();
            if (meetsMin && meetsMax) {
                return tier.unitPrice();
            }
        }
        return rule.baseUnitPrice();
    }

    public static String formatMoney(BigDecimal value) {
        return value.setScale(CURRENCY_SCALE, RoundingMode.HALF_UP).toPlainString();
    }

    private static String formatPercent(BigDecimal rate) {
        return rate.multiply(HUNDRED).setScale(CURRENCY_SCALE, RoundingMode.HALF_UP).toPlainString();
    }
}
