import {
  FileDown,
  GitBranch,
  RefreshCw,
  Webhook,
} from "lucide-react";
import {
  formatMoney,
  formatPercentString,
  formatTimestamp,
  shortUuid,
} from "../lib/formatters";
import type { QuoteSummary } from "../types/api";

interface QuoteHistoryPanelProps {
  quotes: QuoteSummary[];
  loading: boolean;
  downloadingQuoteId: string | null;
  pdfError: string | null;
  onRefresh: () => void;
  onStartRevision: (quote: QuoteSummary) => void;
  onDownloadPdf: (quote: QuoteSummary) => void;
  onInspectWebhook: (quoteId: string) => void;
}

function statusBadge(status: string): string {
  switch (status) {
    case "READY":
    case "DELIVERED":
      return "border-emerald-300 bg-emerald-50 text-emerald-900";
    case "RETRYING":
    case "PROCESSING":
    case "PENDING":
      return "border-amber-300 bg-amber-50 text-amber-900";
    default:
      return "border-rose-300 bg-rose-50 text-rose-900";
  }
}

export function QuoteHistoryPanel({
  quotes,
  loading,
  downloadingQuoteId,
  pdfError,
  onRefresh,
  onStartRevision,
  onDownloadPdf,
  onInspectWebhook,
}: QuoteHistoryPanelProps) {
  return (
    <section
      aria-labelledby="quote-history-heading"
      className="rounded-xl border border-slate-200 bg-white p-5 shadow-xs"
    >
      <div className="flex flex-wrap items-center justify-between gap-2 border-b border-slate-200 pb-3">
        <div>
          <h2 id="quote-history-heading" className="text-base font-semibold text-slate-900">
            Immutable Quote History
          </h2>
          <p className="text-xs text-slate-600">
            Scoped strictly to active <code className="font-mono">X-Tenant-Id</code> · Revisions
            append <code className="font-mono">v2+</code> without mutating prior records
          </p>
        </div>

        <button
          type="button"
          onClick={onRefresh}
          disabled={loading}
          className="inline-flex items-center gap-1.5 rounded-lg border border-slate-300 bg-white px-3 py-1.5 text-xs font-medium text-slate-800 hover:bg-slate-50 disabled:opacity-50"
        >
          <RefreshCw
            className={`h-3.5 w-3.5 ${loading ? "animate-spin" : ""}`}
            aria-hidden="true"
          />
          Refresh
        </button>
      </div>

      {pdfError && (
        <div
          role="alert"
          className="mt-3 rounded-md border border-rose-300 bg-rose-50 px-3 py-2 text-xs text-rose-950"
        >
          {pdfError}
        </div>
      )}

      {quotes.length === 0 ? (
        <p className="py-8 text-center text-xs text-slate-600">
          No quotes finalized for this tenant yet. Click <strong>Finalize Immutable Quote</strong>{" "}
          to generate a quote, async OpenPDF document, and HMAC-signed CRM webhook.
        </p>
      ) : (
        <div className="mt-3 overflow-x-auto rounded-lg border border-slate-200">
          <table className="w-full border-collapse text-left text-xs">
            <caption className="sr-only">Finalized immutable quotes for active tenant</caption>
            <thead className="bg-slate-100 text-slate-800">
              <tr>
                <th scope="col" className="px-3 py-2 font-semibold">
                  Quote / Version
                </th>
                <th scope="col" className="px-3 py-2 font-semibold">
                  Customer
                </th>
                <th scope="col" className="px-3 py-2 text-right font-semibold">
                  Grand Total
                </th>
                <th scope="col" className="px-3 py-2 text-right font-semibold">
                  Margin
                </th>
                <th scope="col" className="px-3 py-2 font-semibold">
                  Outbox Status
                </th>
                <th scope="col" className="px-3 py-2 text-right font-semibold">
                  Actions
                </th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-200">
              {quotes.map((q) => (
                <tr key={q.quote_id} className="hover:bg-slate-50">
                  <td className="px-3 py-2.5">
                    <div className="flex items-center gap-1.5 font-mono">
                      <span className="font-semibold text-slate-900">
                        {shortUuid(q.quote_id)}
                      </span>
                      <span className="rounded bg-indigo-100 px-1.5 py-0.5 text-[11px] font-semibold text-indigo-900">
                        v{q.version_number}
                      </span>
                    </div>
                    <div className="mt-0.5 font-mono text-[11px] text-slate-600">
                      group {shortUuid(q.quote_group_id)} · {formatTimestamp(q.created_at)}
                    </div>
                  </td>
                  <td className="px-3 py-2.5 font-medium text-slate-900">
                    {q.customer_name}
                  </td>
                  <td className="px-3 py-2.5 text-right font-mono font-semibold text-slate-900">
                    {formatMoney(q.grand_total, q.currency)}
                  </td>
                  <td className="px-3 py-2.5 text-right font-mono text-slate-800">
                    {formatPercentString(q.margin_percent)}
                  </td>
                  <td className="px-3 py-2.5">
                    <div className="flex flex-wrap gap-1">
                      <span
                        className={`rounded-full border px-2 py-0.5 font-mono text-[10px] font-semibold ${statusBadge(q.pdf_status)}`}
                      >
                        PDF: {q.pdf_status}
                      </span>
                      <span
                        className={`rounded-full border px-2 py-0.5 font-mono text-[10px] font-semibold ${statusBadge(q.webhook_status)}`}
                      >
                        WH: {q.webhook_status}
                      </span>
                    </div>
                  </td>
                  <td className="px-3 py-2.5 text-right">
                    <div className="inline-flex flex-wrap justify-end gap-1.5">
                      <button
                        type="button"
                        onClick={() => onStartRevision(q)}
                        className="inline-flex items-center gap-1 rounded border border-slate-300 bg-white px-2 py-1 text-[11px] font-medium text-slate-800 hover:bg-slate-100"
                      >
                        <GitBranch className="h-3 w-3 text-indigo-700" aria-hidden="true" />
                        Revise
                      </button>
                      <button
                        type="button"
                        disabled={downloadingQuoteId === q.quote_id}
                        onClick={() => onDownloadPdf(q)}
                        className="inline-flex items-center gap-1 rounded border border-slate-300 bg-white px-2 py-1 text-[11px] font-medium text-slate-800 hover:bg-slate-100 disabled:opacity-50"
                      >
                        <FileDown className="h-3 w-3 text-emerald-700" aria-hidden="true" />
                        {downloadingQuoteId === q.quote_id ? "Loading…" : "PDF"}
                      </button>
                      <button
                        type="button"
                        onClick={() => onInspectWebhook(q.quote_id)}
                        className="inline-flex items-center gap-1 rounded border border-slate-300 bg-white px-2 py-1 text-[11px] font-medium text-slate-800 hover:bg-slate-100"
                      >
                        <Webhook className="h-3 w-3 text-slate-700" aria-hidden="true" />
                        Webhook
                      </button>
                    </div>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </section>
  );
}
