package com.cpq.pricing;

import com.cpq.pricing.PricingModels.ActiveRuleVersion;
import com.cpq.pricing.PricingModels.AddonRule;
import com.cpq.pricing.PricingModels.PricingBreakdown;
import com.cpq.pricing.PricingModels.PricingRequest;
import com.cpq.pricing.PricingModels.PricingRule;
import com.cpq.pricing.PricingModels.TenantSummary;
import com.cpq.pricing.PricingModels.VolumeTier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class TenantRuleService {

    private static final BigDecimal MAX_TERM_DISCOUNT = new BigDecimal("0.50");

    private final JdbcTemplate jdbcTemplate;
    private final JsonMapper jsonMapper;
    private final PricingEngine pricingEngine;

    public TenantRuleService(
            JdbcTemplate jdbcTemplate,
            JsonMapper jsonMapper,
            PricingEngine pricingEngine
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.jsonMapper = jsonMapper;
        this.pricingEngine = pricingEngine;
    }

    @Transactional(readOnly = true)
    public List<TenantSummary> listTenants() {
        String sql = """
                SELECT t.tenant_id, t.display_name, t.currency, t.webhook_mode,
                       r.version, r.checksum_sha256
                FROM tenants t
                JOIN pricing_rule_versions r
                  ON r.tenant_id = t.tenant_id AND r.is_active = TRUE
                ORDER BY t.tenant_id
                """;
        return jdbcTemplate.query(sql, (rs, rowNum) -> new TenantSummary(
                rs.getString("tenant_id"),
                rs.getString("display_name"),
                rs.getString("currency").trim(),
                rs.getString("webhook_mode"),
                rs.getInt("version"),
                rs.getString("checksum_sha256").trim()
        ));
    }

    @Transactional(readOnly = true)
    public ActiveRuleVersion getActiveRule(String tenantId) {
        ensureTenantExists(tenantId);
        return fetchActiveRule(tenantId);
    }

    @Transactional
    public ActiveRuleVersion publishNewRuleVersion(String tenantId, PricingRule newRule) {
        String tenantCurrency = lockTenantForUpdate(tenantId);
        validateRuleForPublish(tenantCurrency, newRule);

        Integer currentMax = jdbcTemplate.queryForObject(
                "SELECT COALESCE(MAX(version), 0) FROM pricing_rule_versions WHERE tenant_id = ?",
                Integer.class,
                tenantId
        );
        int nextVersion = (currentMax != null ? currentMax : 0) + 1;
        UUID newId = UUID.randomUUID();
        String canonicalJson = jsonMapper.writeValueAsString(newRule);
        String checksum = sha256Hex(canonicalJson);

        jdbcTemplate.update(
                "UPDATE pricing_rule_versions SET is_active = FALSE WHERE tenant_id = ? AND is_active = TRUE",
                tenantId
        );
        jdbcTemplate.update(
                """
                INSERT INTO pricing_rule_versions (id, tenant_id, version, rule_json, checksum_sha256, is_active)
                VALUES (?, ?, ?, CAST(? AS jsonb), ?, TRUE)
                """,
                newId, tenantId, nextVersion, canonicalJson, checksum
        );

        return fetchActiveRule(tenantId);
    }

    @Transactional(readOnly = true)
    public PricingBreakdown preview(String tenantId, PricingRequest request) {
        ActiveRuleVersion active = getActiveRule(tenantId);
        return pricingEngine.calculate(
                tenantId,
                active.ruleVersionId(),
                active.version(),
                active.checksumSha256(),
                active.rule(),
                request
        );
    }

    public String ensureTenantExists(String tenantId) {
        List<String> currencies = jdbcTemplate.query(
                "SELECT currency FROM tenants WHERE tenant_id = ?",
                (rs, rowNum) -> rs.getString("currency").trim(),
                tenantId
        );
        if (currencies.isEmpty()) {
            throw new TenantNotFoundException("Unknown tenant: " + tenantId);
        }
        return currencies.getFirst();
    }

    private String lockTenantForUpdate(String tenantId) {
        List<String> currencies = jdbcTemplate.query(
                "SELECT currency FROM tenants WHERE tenant_id = ? FOR UPDATE",
                (rs, rowNum) -> rs.getString("currency").trim(),
                tenantId
        );
        if (currencies.isEmpty()) {
            throw new TenantNotFoundException("Unknown tenant: " + tenantId);
        }
        return currencies.getFirst();
    }

    private ActiveRuleVersion fetchActiveRule(String tenantId) {
        String sql = """
                SELECT id, tenant_id, version, rule_json::text AS rule_text, checksum_sha256, created_at
                FROM pricing_rule_versions
                WHERE tenant_id = ? AND is_active = TRUE
                """;
        List<ActiveRuleVersion> rows = jdbcTemplate.query(sql, (rs, rowNum) -> {
            PricingRule rule = jsonMapper.readValue(rs.getString("rule_text"), PricingRule.class);
            return new ActiveRuleVersion(
                    UUID.fromString(rs.getString("id")),
                    rs.getString("tenant_id"),
                    rs.getInt("version"),
                    rs.getString("checksum_sha256").trim(),
                    rs.getObject("created_at", OffsetDateTime.class),
                    rule
            );
        }, tenantId);

        if (rows.isEmpty()) {
            throw new TenantNotFoundException("No active pricing rule found for tenant: " + tenantId);
        }
        return rows.getFirst();
    }

    static void validateRuleForPublish(String tenantCurrency, PricingRule rule) {
        if (!tenantCurrency.equals(rule.currency())) {
            throw new IllegalArgumentException(
                    "Rule currency '" + rule.currency() + "' must match tenant currency '" + tenantCurrency + "'"
            );
        }

        BigDecimal minProfitablePrice = rule.unitCost().divide(
                BigDecimal.ONE.subtract(rule.minMarginFloor()),
                2,
                RoundingMode.CEILING
        );
        if (rule.baseUnitPrice().compareTo(minProfitablePrice) < 0) {
            throw new IllegalArgumentException(
                    "base_unit_price (" + rule.baseUnitPrice() + ") must be >= minimum floor price (" + minProfitablePrice + ")"
            );
        }

        List<VolumeTier> sorted = rule.volumeTiers().stream()
                .sorted(Comparator.comparingInt(VolumeTier::minQty))
                .toList();
        for (int i = 0; i < sorted.size(); i++) {
            VolumeTier current = sorted.get(i);
            if (current.maxQty() != null && current.maxQty() < current.minQty()) {
                throw new IllegalArgumentException("Volume tier max_qty must be >= min_qty");
            }
            if (current.unitPrice().compareTo(minProfitablePrice) < 0) {
                throw new IllegalArgumentException(
                        "Volume tier unit_price (" + current.unitPrice() + ") must be >= minimum floor price (" + minProfitablePrice + ")"
                );
            }
            if (i + 1 < sorted.size()) {
                VolumeTier next = sorted.get(i + 1);
                if (current.maxQty() == null || current.maxQty() >= next.minQty()) {
                    throw new IllegalArgumentException("Volume tiers must be non-overlapping and ordered");
                }
            }
        }

        Set<String> seenAddonCodes = new HashSet<>();
        for (AddonRule addon : rule.addons()) {
            if (!seenAddonCodes.add(addon.code())) {
                throw new IllegalArgumentException("Duplicate addon code in rule: " + addon.code());
            }
        }

        for (Map.Entry<String, BigDecimal> entry : rule.termDiscounts().entrySet()) {
            int months;
            try {
                months = Integer.parseInt(entry.getKey());
            } catch (NumberFormatException ex) {
                throw new IllegalArgumentException("term_discounts key must be an integer month count: " + entry.getKey());
            }
            if (months < 1 || months > 60) {
                throw new IllegalArgumentException("term_discounts month key must be between 1 and 60: " + months);
            }
            BigDecimal rate = entry.getValue();
            if (rate == null || rate.compareTo(BigDecimal.ZERO) < 0 || rate.compareTo(MAX_TERM_DISCOUNT) > 0) {
                throw new IllegalArgumentException("term_discounts rate for month " + months + " must be between 0.00 and 0.50");
            }
        }
    }

    public static String sha256Hex(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
