package com.cpq.quote;

import com.cpq.quote.QuoteModels.CreateQuoteRequest;
import com.cpq.quote.QuoteModels.CreateQuoteResult;
import com.cpq.quote.QuoteModels.QuoteDetail;
import com.cpq.quote.QuoteModels.QuoteSummary;
import com.cpq.tenant.TenantContext;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/quotes")
public class QuoteController {

    public static final String IDEMPOTENCY_KEY_HEADER = "Idempotency-Key";
    public static final String IDEMPOTENCY_REPLAYED_HEADER = "X-Idempotency-Replayed";

    private final QuoteService quoteService;

    public QuoteController(QuoteService quoteService) {
        this.quoteService = quoteService;
    }

    @PostMapping
    public ResponseEntity<QuoteDetail> createQuote(
            @RequestHeader(value = IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody CreateQuoteRequest request
    ) {
        String tenantId = requireTenant();
        CreateQuoteResult result = quoteService.createQuote(tenantId, idempotencyKey, request);
        HttpStatus status = result.replayed() ? HttpStatus.OK : HttpStatus.CREATED;
        return ResponseEntity.status(status)
                .header(IDEMPOTENCY_REPLAYED_HEADER, String.valueOf(result.replayed()))
                .body(result.quote());
    }

    @GetMapping
    public List<QuoteSummary> listQuotes(
            @RequestParam(name = "quote_group_id", required = false) UUID quoteGroupId,
            @RequestParam(name = "limit", defaultValue = "50") int limit
    ) {
        return quoteService.listQuotes(requireTenant(), quoteGroupId, limit);
    }

    @GetMapping("/{quoteId}")
    public QuoteDetail getQuote(@PathVariable UUID quoteId) {
        return quoteService.getQuote(requireTenant(), quoteId);
    }

    private static String requireTenant() {
        return TenantContext.getTenantId()
                .orElseThrow(() -> new IllegalArgumentException("Header X-Tenant-Id is required"));
    }
}
