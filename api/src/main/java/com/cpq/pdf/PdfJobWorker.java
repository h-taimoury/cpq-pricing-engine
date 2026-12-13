package com.cpq.pdf;

import com.cpq.quote.QuoteModels.QuoteDetail;
import com.cpq.quote.QuoteService;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.UUID;

@Component
public class PdfJobWorker {

    private static final Logger log = LoggerFactory.getLogger(PdfJobWorker.class);
    private static final int MAX_ATTEMPTS = 3;

    private final JdbcTemplate jdbcTemplate;
    private final TransactionTemplate transactionTemplate;
    private final QuoteService quoteService;
    private final QuotePdfGenerator pdfGenerator;
    private final MeterRegistry meterRegistry;
    private volatile boolean stopping = false;

    public PdfJobWorker(
            JdbcTemplate jdbcTemplate,
            TransactionTemplate transactionTemplate,
            QuoteService quoteService,
            QuotePdfGenerator pdfGenerator,
            MeterRegistry meterRegistry
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.transactionTemplate = transactionTemplate;
        this.quoteService = quoteService;
        this.pdfGenerator = pdfGenerator;
        this.meterRegistry = meterRegistry;
    }

    @PreDestroy
    void onShutdown() {
        stopping = true;
    }

    @Scheduled(fixedDelayString = "${cpq.workers.pdf-poll-ms:500}")
    public void pollAndProcess() {
        if (stopping) {
            return;
        }
        processNextBatch();
    }

    public int processNextBatch() {
        if (stopping) {
            return 0;
        }
        List<ClaimedPdfJob> claimed = transactionTemplate.execute(status -> claimBatch());
        if (claimed == null || claimed.isEmpty()) {
            return 0;
        }
        for (ClaimedPdfJob job : claimed) {
            if (stopping) {
                break;
            }
            processSingleJob(job);
        }
        return claimed.size();
    }

    private List<ClaimedPdfJob> claimBatch() {
        String sql = """
                WITH due AS (
                    SELECT id
                    FROM pdf_jobs
                    WHERE (status = 'PENDING' AND next_run_at <= NOW())
                       OR (status = 'PROCESSING' AND updated_at < NOW() - INTERVAL '30 seconds')
                    ORDER BY next_run_at ASC
                    FOR UPDATE SKIP LOCKED
                    LIMIT 5
                )
                UPDATE pdf_jobs p
                SET status = 'PROCESSING',
                    attempt_count = p.attempt_count + 1,
                    updated_at = NOW()
                FROM due
                WHERE p.id = due.id
                RETURNING p.id, p.tenant_id, p.quote_id, p.attempt_count
                """;
        return jdbcTemplate.query(sql, (rs, rowNum) -> new ClaimedPdfJob(
                UUID.fromString(rs.getString("id")),
                rs.getString("tenant_id"),
                UUID.fromString(rs.getString("quote_id")),
                rs.getInt("attempt_count")
        ));
    }

    private void processSingleJob(ClaimedPdfJob job) {
        long startNanos = System.nanoTime();
        try {
            QuoteDetail quote = quoteService.getQuote(job.tenantId(), job.quoteId());
            String displayName = jdbcTemplate.queryForObject(
                    "SELECT display_name FROM tenants WHERE tenant_id = ?",
                    String.class,
                    job.tenantId()
            );
            byte[] pdfBytes = pdfGenerator.generate(quote, displayName != null ? displayName : job.tenantId());

            transactionTemplate.executeWithoutResult(status -> jdbcTemplate.update(
                    """
                    UPDATE pdf_jobs
                    SET status = 'READY',
                        pdf_bytes = ?,
                        last_error = NULL,
                        updated_at = NOW()
                    WHERE id = ?
                    """,
                    pdfBytes,
                    job.jobId()
            ));

            meterRegistry.counter("cpq_pdf_jobs_completed_total", "tenant", job.tenantId(), "status", "READY").increment();
            long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L;
            log.atInfo()
                    .addKeyValue("tenant_id", job.tenantId())
                    .addKeyValue("quote_id", job.quoteId().toString())
                    .addKeyValue("pdf_bytes", pdfBytes.length)
                    .addKeyValue("duration_ms", elapsedMs)
                    .log("pdf_job_ready");
        } catch (Exception ex) {
            boolean terminal = job.attemptCount() >= MAX_ATTEMPTS;
            String nextStatus = terminal ? "FAILED" : "PENDING";
            String errorMsg = ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
            if (errorMsg.length() > 500) {
                errorMsg = errorMsg.substring(0, 500);
            }
            final String safeError = errorMsg;
            transactionTemplate.executeWithoutResult(status -> jdbcTemplate.update(
                    """
                    UPDATE pdf_jobs
                    SET status = ?,
                        last_error = ?,
                        next_run_at = NOW() + (? * INTERVAL '1 second'),
                        updated_at = NOW()
                    WHERE id = ?
                    """,
                    nextStatus,
                    safeError,
                    job.attemptCount(),
                    job.jobId()
            ));
            meterRegistry.counter("cpq_pdf_jobs_completed_total", "tenant", job.tenantId(), "status", nextStatus).increment();
            log.atWarn()
                    .addKeyValue("tenant_id", job.tenantId())
                    .addKeyValue("quote_id", job.quoteId().toString())
                    .addKeyValue("attempt", job.attemptCount())
                    .addKeyValue("status", nextStatus)
                    .log("pdf_job_failed");
        }
    }

    private record ClaimedPdfJob(UUID jobId, String tenantId, UUID quoteId, int attemptCount) {}
}
