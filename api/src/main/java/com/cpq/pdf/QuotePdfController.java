package com.cpq.pdf;

import com.cpq.quote.QuoteNotFoundException;
import com.cpq.tenant.TenantContext;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/quotes")
public class QuotePdfController {

    public record PdfPendingResponse(
            @JsonProperty("quote_id") UUID quoteId,
            String status,
            String message
    ) {}

    private final JdbcTemplate jdbcTemplate;

    public QuotePdfController(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @GetMapping("/{quoteId}/pdf")
    public ResponseEntity<?> getQuotePdf(@PathVariable UUID quoteId) {
        String tenantId = TenantContext.getTenantId()
                .orElseThrow(() -> new IllegalArgumentException("Header X-Tenant-Id is required"));

        String sql = """
                SELECT q.version_number, p.status, p.pdf_bytes, p.last_error
                FROM quotes q
                LEFT JOIN pdf_jobs p
                  ON p.tenant_id = q.tenant_id AND p.quote_id = q.id
                WHERE q.tenant_id = ? AND q.id = ?
                """;

        List<PdfRow> rows = jdbcTemplate.query(sql, (rs, rowNum) -> new PdfRow(
                rs.getInt("version_number"),
                rs.getString("status"),
                rs.getBytes("pdf_bytes"),
                rs.getString("last_error")
        ), tenantId, quoteId);

        if (rows.isEmpty()) {
            throw new QuoteNotFoundException("Quote not found for tenant: " + quoteId);
        }

        PdfRow row = rows.getFirst();
        String status = row.status() != null ? row.status() : "PENDING";

        if ("READY".equals(status) && row.pdfBytes() != null && row.pdfBytes().length > 0) {
            String shortId = quoteId.toString().substring(0, 8);
            String filename = "quote-" + shortId + "-v" + row.versionNumber() + ".pdf";
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_PDF);
            headers.setContentDisposition(ContentDisposition.inline().filename(filename).build());
            headers.setCacheControl(CacheControl.maxAge(Duration.ofMinutes(5)).cachePrivate());
            return new ResponseEntity<>(row.pdfBytes(), headers, HttpStatus.OK);
        }

        if ("FAILED".equals(status)) {
            ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                    HttpStatus.INTERNAL_SERVER_ERROR,
                    row.lastError() != null ? row.lastError() : "Async PDF rendering failed"
            );
            problem.setTitle("PDF Generation Failed");
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                    .body(problem);
        }

        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .header("Retry-After", "1")
                .body(new PdfPendingResponse(quoteId, status, "PDF is being generated asynchronously. Retry shortly."));
    }

    private record PdfRow(int versionNumber, String status, byte[] pdfBytes, String lastError) {}
}
