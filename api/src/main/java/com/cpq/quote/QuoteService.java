package com.cpq.quote;

import com.cpq.pricing.PricingEngine;
import com.cpq.pricing.PricingModels.ActiveRuleVersion;
import com.cpq.pricing.PricingModels.PricingBreakdown;
import com.cpq.pricing.PricingModels.PricingRequest;
import com.cpq.pricing.TenantNotFoundException;
import com.cpq.pricing.TenantRuleService;
import com.cpq.quote.QuoteModels.CreateQuoteRequest;
import com.cpq.quote.QuoteModels.CreateQuoteResult;
import com.cpq.quote.QuoteModels.QuoteDetail;
import com.cpq.quote.QuoteModels.QuoteSummary;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class QuoteService {

    private final JdbcTemplate jdbcTemplate;
    private final JsonMapper jsonMapper;
    private final TenantRuleService tenantRuleService;
    private final PricingEngine pricingEngine;
    private final MeterRegistry meterRegistry;

    public QuoteService(
            JdbcTemplate jdbcTemplate,
            JsonMapper jsonMapper,
            TenantRuleService tenantRuleService,
            PricingEngine pricingEngine,
            MeterRegistry meterRegistry
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.jsonMapper = jsonMapper;
        this.tenantRuleService = tenantRuleService;
        this.pricingEngine = pricingEngine;
        this.meterRegistry = meterRegistry;
    }

    @Transactional
    public CreateQuoteResult createQuote(
            String tenantId,
            String rawIdempotencyKey,
            CreateQuoteRequest request
    ) {
        String idempotencyKey = validateIdempotencyKey(rawIdempotencyKey);
        String webhookUrl = fetchTenantWebhookUrl(tenantId);

        // Serialize concurrent retries sharing the exact (tenant_id, idempotency_key)
        jdbcTemplate.queryForObject(
                "SELECT pg_advisory_xact_lock(hashtextextended(?, 0))",
                Object.class,
                tenantId + ":" + idempotencyKey
        );

        String requestHash = computeCanonicalRequestHash(request, jsonMapper);

        List<IdempotencyMatch> existing = jdbcTemplate.query(
                """
                SELECT request_hash_sha256, response_json::text AS response_text
                FROM idempotency_records
                WHERE tenant_id = ? AND idempotency_key = ?
                """,
                (rs, rowNum) -> new IdempotencyMatch(
                        rs.getString("request_hash_sha256").trim(),
                        rs.getString("response_text")
                ),
                tenantId,
                idempotencyKey
        );

        if (!existing.isEmpty()) {
            IdempotencyMatch match = existing.getFirst();
            if (!match.requestHash().equals(requestHash)) {
                throw new IdempotencyConflictException(
                        "Idempotency-Key '" + idempotencyKey + "' was already used with a different request payload."
                );
            }
            QuoteDetail replayed = jsonMapper.readValue(match.responseJson(), QuoteDetail.class);
            meterRegistry.counter("cpq_quotes_idempotency_replayed_total", "tenant", tenantId).increment();
            return new CreateQuoteResult(replayed, true);
        }

        UUID quoteGroupId;
        int versionNumber;
        if (request.parentQuoteId() == null) {
            quoteGroupId = UUID.randomUUID();
            versionNumber = 1;
        } else {
            List<UUID> parentGroups = jdbcTemplate.query(
                    "SELECT quote_group_id FROM quotes WHERE tenant_id = ? AND id = ?",
                    (rs, rowNum) -> UUID.fromString(rs.getString("quote_group_id")),
                    tenantId,
                    request.parentQuoteId()
            );
            if (parentGroups.isEmpty()) {
                throw new QuoteNotFoundException("Parent quote not found for tenant: " + request.parentQuoteId());
            }
            quoteGroupId = parentGroups.getFirst();
            // Serialize concurrent revisions on the same quote group
            jdbcTemplate.queryForObject(
                    "SELECT pg_advisory_xact_lock(hashtextextended(?, 1))",
                    Object.class,
                    tenantId + ":" + quoteGroupId
            );
            Integer maxVer = jdbcTemplate.queryForObject(
                    "SELECT COALESCE(MAX(version_number), 0) FROM quotes WHERE tenant_id = ? AND quote_group_id = ?",
                    Integer.class,
                    tenantId,
                    quoteGroupId
            );
            versionNumber = (maxVer != null ? maxVer : 0) + 1;
        }

        ActiveRuleVersion activeRule = tenantRuleService.getActiveRule(tenantId);
        PricingRequest pricingRequest = new PricingRequest(
                request.seats(),
                request.termMonths(),
                request.addonCodes() != null ? request.addonCodes() : List.of(),
                request.promoDiscountPercent() != null ? request.promoDiscountPercent() : BigDecimal.ZERO
        );
        PricingBreakdown breakdown = pricingEngine.calculate(
                tenantId,
                activeRule.ruleVersionId(),
                activeRule.version(),
                activeRule.checksumSha256(),
                activeRule.rule(),
                pricingRequest
        );

        UUID quoteId = UUID.randomUUID();
        OffsetDateTime createdAt = OffsetDateTime.now(ZoneOffset.UTC);
        CreateQuoteRequest normalizedRequest = new CreateQuoteRequest(
                request.customerName().trim(),
                request.parentQuoteId(),
                request.seats(),
                request.termMonths(),
                request.addonCodes() != null ? request.addonCodes() : List.of(),
                request.promoDiscountPercent() != null
                        ? request.promoDiscountPercent().setScale(2, RoundingMode.HALF_UP)
                        : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
        );

        String requestJson = jsonMapper.writeValueAsString(normalizedRequest);
        String breakdownJson = jsonMapper.writeValueAsString(breakdown);

        jdbcTemplate.update(
                """
                INSERT INTO quotes (
                    id, tenant_id, quote_group_id, version_number, rule_version_id,
                    customer_name, request_json, breakdown_json, currency,
                    subtotal, discount_total, tax_total, grand_total, margin_percent,
                    status, created_at
                ) VALUES (
                    ?, ?, ?, ?, ?,
                    ?, CAST(? AS jsonb), CAST(? AS jsonb), ?,
                    ?, ?, ?, ?, ?,
                    'FINALIZED', ?
                )
                """,
                quoteId,
                tenantId,
                quoteGroupId,
                versionNumber,
                activeRule.ruleVersionId(),
                normalizedRequest.customerName(),
                requestJson,
                breakdownJson,
                breakdown.currency(),
                new BigDecimal(breakdown.grossSubtotal()),
                new BigDecimal(breakdown.discountTotal()),
                new BigDecimal(breakdown.taxTotal()),
                new BigDecimal(breakdown.grandTotal()),
                new BigDecimal(breakdown.realizedMarginPercent()),
                createdAt
        );

        // Stage async PDF job in the same ACID transaction (executed by Slice 4 worker)
        jdbcTemplate.update(
                """
                INSERT INTO pdf_jobs (id, tenant_id, quote_id, status, attempt_count, next_run_at, created_at, updated_at)
                VALUES (?, ?, ?, 'PENDING', 0, NOW(), ?, ?)
                """,
                UUID.randomUUID(),
                tenantId,
                quoteId,
                createdAt,
                createdAt
        );

        // Stage HMAC webhook delivery outbox row in the same ACID transaction (dispatched by Slice 4 worker)
        UUID deliveryId = UUID.randomUUID();
        Map<String, Object> webhookPayload = new LinkedHashMap<>();
        webhookPayload.put("event_id", deliveryId.toString());
        webhookPayload.put("event_type", "quote.created");
        webhookPayload.put("occurred_at", createdAt.toString());
        webhookPayload.put("tenant_id", tenantId);
        webhookPayload.put("quote_id", quoteId.toString());
        webhookPayload.put("quote_group_id", quoteGroupId.toString());
        webhookPayload.put("version_number", versionNumber);
        webhookPayload.put("customer_name", normalizedRequest.customerName());
        webhookPayload.put("currency", breakdown.currency());
        webhookPayload.put("grand_total", breakdown.grandTotal());
        webhookPayload.put("margin_percent", breakdown.realizedMarginPercent());
        String webhookPayloadJson = jsonMapper.writeValueAsString(webhookPayload);

        jdbcTemplate.update(
                """
                INSERT INTO webhook_deliveries (
                    id, tenant_id, quote_id, event_type, target_url,
                    payload_json, status, attempt_count, max_attempts, next_attempt_at, created_at
                ) VALUES (
                    ?, ?, ?, 'quote.created', ?,
                    CAST(? AS jsonb), 'PENDING', 0, 3, NOW(), ?
                )
                """,
                deliveryId,
                tenantId,
                quoteId,
                webhookUrl,
                webhookPayloadJson,
                createdAt
        );

        QuoteDetail response = new QuoteDetail(
                quoteId,
                tenantId,
                quoteGroupId,
                versionNumber,
                activeRule.ruleVersionId(),
                normalizedRequest.customerName(),
                breakdown.currency(),
                breakdown.grossSubtotal(),
                breakdown.discountTotal(),
                breakdown.taxTotal(),
                breakdown.grandTotal(),
                breakdown.realizedMarginPercent(),
                "FINALIZED",
                "PENDING",
                "PENDING",
                createdAt,
                normalizedRequest,
                breakdown
        );

        jdbcTemplate.update(
                """
                INSERT INTO idempotency_records (
                    tenant_id, idempotency_key, request_hash_sha256, quote_id, response_json, created_at
                ) VALUES (?, ?, ?, ?, CAST(? AS jsonb), ?)
                """,
                tenantId,
                idempotencyKey,
                requestHash,
                quoteId,
                jsonMapper.writeValueAsString(response),
                createdAt
        );

        meterRegistry.counter("cpq_quotes_created_total", "tenant", tenantId).increment();
        return new CreateQuoteResult(response, false);
    }

    @Transactional(readOnly = true)
    public List<QuoteSummary> listQuotes(String tenantId, UUID quoteGroupId, int limit) {
        tenantRuleService.ensureTenantExists(tenantId);
        int boundedLimit = Math.clamp(limit, 1, 100);

        String baseSql = """
                SELECT q.id, q.tenant_id, q.quote_group_id, q.version_number, q.rule_version_id,
                       q.customer_name, q.currency, q.subtotal, q.discount_total, q.tax_total,
                       q.grand_total, q.margin_percent, q.status, q.created_at,
                       COALESCE(p.status, 'PENDING') AS pdf_status,
                       COALESCE(w.status, 'PENDING') AS webhook_status
                FROM quotes q
                LEFT JOIN pdf_jobs p
                  ON p.tenant_id = q.tenant_id AND p.quote_id = q.id
                LEFT JOIN LATERAL (
                    SELECT wd.status
                    FROM webhook_deliveries wd
                    WHERE wd.tenant_id = q.tenant_id AND wd.quote_id = q.id
                    ORDER BY wd.created_at DESC
                    LIMIT 1
                ) w ON TRUE
                WHERE q.tenant_id = ?
                """;

        if (quoteGroupId != null) {
            return jdbcTemplate.query(
                    baseSql + " AND q.quote_group_id = ? ORDER BY q.version_number DESC LIMIT ?",
                    (rs, rowNum) -> mapSummary(rs),
                    tenantId,
                    quoteGroupId,
                    boundedLimit
            );
        }

        return jdbcTemplate.query(
                baseSql + " ORDER BY q.created_at DESC, q.version_number DESC LIMIT ?",
                (rs, rowNum) -> mapSummary(rs),
                tenantId,
                boundedLimit
        );
    }

    @Transactional(readOnly = true)
    public QuoteDetail getQuote(String tenantId, UUID quoteId) {
        tenantRuleService.ensureTenantExists(tenantId);
        String sql = """
                SELECT q.id, q.tenant_id, q.quote_group_id, q.version_number, q.rule_version_id,
                       q.customer_name, q.currency, q.subtotal, q.discount_total, q.tax_total,
                       q.grand_total, q.margin_percent, q.status, q.created_at,
                       q.request_json::text AS request_text,
                       q.breakdown_json::text AS breakdown_text,
                       COALESCE(p.status, 'PENDING') AS pdf_status,
                       COALESCE(w.status, 'PENDING') AS webhook_status
                FROM quotes q
                LEFT JOIN pdf_jobs p
                  ON p.tenant_id = q.tenant_id AND p.quote_id = q.id
                LEFT JOIN LATERAL (
                    SELECT wd.status
                    FROM webhook_deliveries wd
                    WHERE wd.tenant_id = q.tenant_id AND wd.quote_id = q.id
                    ORDER BY wd.created_at DESC
                    LIMIT 1
                ) w ON TRUE
                WHERE q.tenant_id = ? AND q.id = ?
                """;

        List<QuoteDetail> rows = jdbcTemplate.query(sql, (rs, rowNum) -> new QuoteDetail(
                UUID.fromString(rs.getString("id")),
                rs.getString("tenant_id"),
                UUID.fromString(rs.getString("quote_group_id")),
                rs.getInt("version_number"),
                UUID.fromString(rs.getString("rule_version_id")),
                rs.getString("customer_name"),
                rs.getString("currency").trim(),
                PricingEngine.formatMoney(rs.getBigDecimal("subtotal")),
                PricingEngine.formatMoney(rs.getBigDecimal("discount_total")),
                PricingEngine.formatMoney(rs.getBigDecimal("tax_total")),
                PricingEngine.formatMoney(rs.getBigDecimal("grand_total")),
                PricingEngine.formatMoney(rs.getBigDecimal("margin_percent")),
                rs.getString("status"),
                rs.getString("pdf_status"),
                rs.getString("webhook_status"),
                rs.getObject("created_at", OffsetDateTime.class),
                jsonMapper.readValue(rs.getString("request_text"), CreateQuoteRequest.class),
                jsonMapper.readValue(rs.getString("breakdown_text"), PricingBreakdown.class)
        ), tenantId, quoteId);

        if (rows.isEmpty()) {
            throw new QuoteNotFoundException("Quote not found for tenant: " + quoteId);
        }
        return rows.getFirst();
    }

    public static String computeCanonicalRequestHash(CreateQuoteRequest request, JsonMapper mapper) {
        List<String> sortedUniqueAddons = request.addonCodes() == null
                ? List.of()
                : request.addonCodes().stream().distinct().sorted().toList();
        BigDecimal normalizedPromo = request.promoDiscountPercent() != null
                ? request.promoDiscountPercent().setScale(4, RoundingMode.HALF_UP)
                : BigDecimal.ZERO.setScale(4, RoundingMode.HALF_UP);

        Map<String, Object> canonical = new LinkedHashMap<>();
        canonical.put("customer_name", request.customerName() != null ? request.customerName().trim() : "");
        canonical.put("parent_quote_id", request.parentQuoteId() != null ? request.parentQuoteId().toString() : null);
        canonical.put("seats", request.seats());
        canonical.put("term_months", request.termMonths());
        canonical.put("addon_codes", sortedUniqueAddons);
        canonical.put("promo_discount_percent", normalizedPromo.toPlainString());

        return TenantRuleService.sha256Hex(mapper.writeValueAsString(canonical));
    }

    private String fetchTenantWebhookUrl(String tenantId) {
        List<String> urls = jdbcTemplate.query(
                "SELECT webhook_url FROM tenants WHERE tenant_id = ?",
                (rs, rowNum) -> rs.getString("webhook_url"),
                tenantId
        );
        if (urls.isEmpty()) {
            throw new TenantNotFoundException("Unknown tenant: " + tenantId);
        }
        return urls.getFirst();
    }

    private static String validateIdempotencyKey(String rawKey) {
        if (rawKey == null || rawKey.isBlank()) {
            throw new IllegalArgumentException("Header Idempotency-Key is required");
        }
        String trimmed = rawKey.trim();
        if (trimmed.length() > 128) {
            throw new IllegalArgumentException("Header Idempotency-Key must be at most 128 characters");
        }
        return trimmed;
    }

    private static QuoteSummary mapSummary(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new QuoteSummary(
                UUID.fromString(rs.getString("id")),
                rs.getString("tenant_id"),
                UUID.fromString(rs.getString("quote_group_id")),
                rs.getInt("version_number"),
                UUID.fromString(rs.getString("rule_version_id")),
                rs.getString("customer_name"),
                rs.getString("currency").trim(),
                PricingEngine.formatMoney(rs.getBigDecimal("subtotal")),
                PricingEngine.formatMoney(rs.getBigDecimal("discount_total")),
                PricingEngine.formatMoney(rs.getBigDecimal("tax_total")),
                PricingEngine.formatMoney(rs.getBigDecimal("grand_total")),
                PricingEngine.formatMoney(rs.getBigDecimal("margin_percent")),
                rs.getString("status"),
                rs.getString("pdf_status"),
                rs.getString("webhook_status"),
                rs.getObject("created_at", OffsetDateTime.class)
        );
    }

    private record IdempotencyMatch(String requestHash, String responseJson) {}
}
