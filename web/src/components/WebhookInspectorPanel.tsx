import {
  CheckCircle2,
  Clock,
  RefreshCw,
  RotateCw,
  ShieldCheck,
  ShieldX,
  Webhook,
} from "lucide-react";
import { useState } from "react";
import { formatTimestamp, shortUuid } from "../lib/formatters";
import { parseCpqSignatureHeader } from "../lib/hmac";
import type {
  TenantSummary,
  WebhookDeliveryRecord,
  WebhookMode,
} from "../types/api";

interface WebhookInspectorPanelProps {
  tenant: TenantSummary | null;
  deliveries: WebhookDeliveryRecord[];
  loading: boolean;
  updatingMode: boolean;
  replayingId: string | null;
  filterQuoteId: string | null;
  onClearQuoteFilter: () => void;
  onRefresh: () => void;
  onChangeMode: (mode: WebhookMode) => void;
  onReplay: (deliveryId: string) => void;
}

const MODE_OPTIONS: Array<{ value: WebhookMode; label: string; description: string }> = [
  {
    value: "OK",
    label: "200 OK (Immediate Accept)",
    description: "Verifies X-CPQ-Signature HMAC-SHA256 and marks DELIVERED on attempt 1.",
  },
  {
    value: "TRANSIENT_FAIL_TWICE",
    label: "500 Fail ×2 → Recover",
    description: "Fails attempts 1 & 2 with exponential backoff, succeeds on attempt 3.",
  },
  {
    value: "PERMANENT_FAIL",
    label: "503 Permanent → Dead Letter",
    description: "Exhausts 3 attempts and moves delivery to DEAD_LETTER for manual replay.",
  },
  {
    value: "BAD_SECRET",
    label: "401 HMAC Secret Mismatch",
    description: "Simulates rotated/mismatched signing secret rejected by Mock CRM receiver.",
  },
];

function badgeStyle(status: string): string {
  switch (status) {
    case "DELIVERED":
      return "border-emerald-300 bg-emerald-50 text-emerald-900";
    case "RETRYING":
    case "PENDING":
      return "border-amber-300 bg-amber-50 text-amber-900";
    default:
      return "border-rose-300 bg-rose-50 text-rose-900";
  }
}

export function WebhookInspectorPanel({
  tenant,
  deliveries,
  loading,
  updatingMode,
  replayingId,
  filterQuoteId,
  onClearQuoteFilter,
  onRefresh,
  onChangeMode,
  onReplay,
}: WebhookInspectorPanelProps) {
  const [expandedId, setExpandedId] = useState<string | null>(null);

  return (
    <section
      id="panel-webhooks"
      role="tabpanel"
      aria-labelledby="tab-webhooks"
      className="space-y-5"
    >
      <div className="rounded-xl border border-slate-200 bg-white p-5 shadow-xs">
        <div className="flex flex-wrap items-start justify-between gap-3 border-b border-slate-200 pb-3">
          <div>
            <h2 className="text-base font-semibold text-slate-900">
              Built-In Mock CRM Receiver Mode
            </h2>
            <p className="text-xs text-slate-600">
              Deterministic receiver at <code className="font-mono">/internal/mock-crm</code> with
              SSRF guard &amp; real <code className="font-mono">X-CPQ-Signature</code> verification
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
            Refresh Log
          </button>
        </div>

        <fieldset className="mt-4" disabled={updatingMode || !tenant}>
          <legend className="sr-only">Select Mock CRM delivery simulation mode</legend>
          <div className="grid grid-cols-1 gap-2.5 sm:grid-cols-2 lg:grid-cols-4">
            {MODE_OPTIONS.map((opt) => {
              const active = tenant?.webhook_mode === opt.value;
              return (
                <label
                  key={opt.value}
                  className={`flex cursor-pointer flex-col gap-1 rounded-lg border p-3 text-xs transition ${
                    active
                      ? "border-indigo-500 bg-indigo-50 text-slate-900 shadow-xs"
                      : "border-slate-200 bg-slate-50/70 text-slate-800 hover:border-slate-300"
                  }`}
                >
                  <span className="flex items-center gap-2 font-semibold">
                    <input
                      type="radio"
                      name="webhook-mode"
                      value={opt.value}
                      checked={active}
                      onChange={() => onChangeMode(opt.value)}
                      className="h-3.5 w-3.5 accent-indigo-700"
                    />
                    {opt.label}
                  </span>
                  <span className="pl-5 text-[11px] text-slate-600">
                    {opt.description}
                  </span>
                </label>
              );
            })}
          </div>
        </fieldset>
      </div>

      <div className="rounded-xl border border-slate-200 bg-white p-5 shadow-xs">
        <div className="flex flex-wrap items-center justify-between gap-2 border-b border-slate-200 pb-3">
          <div className="flex items-center gap-2">
            <Webhook className="h-5 w-5 text-indigo-700" aria-hidden="true" />
            <div>
              <h3 className="text-base font-semibold text-slate-900">
                Outbox Webhook Deliveries
              </h3>
              <p className="text-xs text-slate-600">
                PostgreSQL <code className="font-mono">FOR UPDATE SKIP LOCKED</code> Virtual-Thread
                worker log
              </p>
            </div>
          </div>

          {filterQuoteId && (
            <div className="flex items-center gap-2 rounded-full border border-indigo-200 bg-indigo-50 px-3 py-1 text-xs text-indigo-900">
              <span>
                Filtered by quote <code className="font-mono">{shortUuid(filterQuoteId)}</code>
              </span>
              <button
                type="button"
                onClick={onClearQuoteFilter}
                className="font-semibold underline hover:text-indigo-700"
              >
                Show all
              </button>
            </div>
          )}
        </div>

        {deliveries.length === 0 ? (
          <p className="py-8 text-center text-xs text-slate-600">
            No webhook deliveries recorded yet for this tenant. Finalize a quote in the{" "}
            <strong>Configurator</strong> tab to dispatch an HMAC-signed event.
          </p>
        ) : (
          <div className="mt-4 space-y-3">
            {deliveries.map((d) => {
              const sig = parseCpqSignatureHeader(d.signature_header);
              const isExpanded = expandedId === d.delivery_id;

              return (
                <article
                  key={d.delivery_id}
                  className="rounded-lg border border-slate-200 bg-slate-50/50 p-4"
                >
                  <div className="flex flex-wrap items-start justify-between gap-3">
                    <div className="space-y-1">
                      <div className="flex flex-wrap items-center gap-2">
                        <span
                          className={`rounded-full border px-2.5 py-0.5 font-mono text-[11px] font-semibold ${badgeStyle(d.status)}`}
                        >
                          {d.status}
                        </span>
                        <span className="font-mono text-xs font-semibold text-slate-900">
                          {d.event_type}
                        </span>
                        <span className="font-mono text-[11px] text-slate-600">
                          quote {shortUuid(d.quote_id)} · delivery {shortUuid(d.delivery_id)}
                        </span>
                      </div>

                      <div className="flex flex-wrap items-center gap-x-4 gap-y-1 font-mono text-[11px] text-slate-700">
                        <span>
                          Attempts: <strong>{d.attempt_count}/{d.max_attempts}</strong>
                        </span>
                        <span>
                          HTTP: <strong>{d.last_http_status ?? "—"}</strong>
                        </span>
                        <span className="inline-flex items-center gap-1">
                          <Clock className="h-3 w-3" aria-hidden="true" />
                          {d.last_latency_ms !== null ? `${d.last_latency_ms} ms` : "pending"}
                        </span>
                        <span>Created: {formatTimestamp(d.created_at)}</span>
                        {d.delivered_at && (
                          <span className="inline-flex items-center gap-1 text-emerald-800">
                            <CheckCircle2 className="h-3 w-3" aria-hidden="true" />
                            Delivered: {formatTimestamp(d.delivered_at)}
                          </span>
                        )}
                      </div>
                    </div>

                    <div className="flex items-center gap-2">
                      <button
                        type="button"
                        onClick={() =>
                          setExpandedId(isExpanded ? null : d.delivery_id)
                        }
                        aria-expanded={isExpanded}
                        className="rounded-md border border-slate-300 bg-white px-2.5 py-1.5 text-xs font-medium text-slate-800 hover:bg-slate-100"
                      >
                        {isExpanded ? "Hide Payload" : "Inspect Payload"}
                      </button>
                      <button
                        type="button"
                        disabled={replayingId === d.delivery_id}
                        onClick={() => onReplay(d.delivery_id)}
                        className="inline-flex items-center gap-1.5 rounded-md bg-indigo-700 px-3 py-1.5 text-xs font-semibold text-white hover:bg-indigo-800 disabled:opacity-50"
                      >
                        <RotateCw
                          className={`h-3.5 w-3.5 ${replayingId === d.delivery_id ? "animate-spin" : ""}`}
                          aria-hidden="true"
                        />
                        Replay
                      </button>
                    </div>
                  </div>

                  <div className="mt-3 flex flex-wrap items-center gap-2 rounded-md border border-slate-200 bg-white px-3 py-2 font-mono text-[11px]">
                    {sig.wellFormed ? (
                      <ShieldCheck
                        className="h-4 w-4 shrink-0 text-emerald-700"
                        aria-hidden="true"
                      />
                    ) : (
                      <ShieldX
                        className="h-4 w-4 shrink-0 text-amber-700"
                        aria-hidden="true"
                      />
                    )}
                    <span className="font-semibold text-slate-800">X-CPQ-Signature:</span>
                    {sig.wellFormed ? (
                      <span className="text-slate-700">
                        t={sig.timestamp}, v1={sig.digestShort}
                      </span>
                    ) : (
                      <span className="text-slate-600">Awaiting first signing attempt</span>
                    )}
                  </div>

                  {d.last_error && (
                    <div
                      role="alert"
                      className="mt-2 rounded-md border border-rose-200 bg-rose-50 px-3 py-1.5 font-mono text-[11px] text-rose-900"
                    >
                      Last error: {d.last_error}
                    </div>
                  )}

                  {isExpanded && (
                    <pre className="mt-3 overflow-x-auto rounded-lg bg-slate-950 p-3 font-mono text-[11px] leading-relaxed text-slate-100">
                      {JSON.stringify(
                        {
                          target_url: d.target_url,
                          signature_header: d.signature_header,
                          payload: d.payload,
                        },
                        null,
                        2,
                      )}
                    </pre>
                  )}
                </article>
              );
            })}
          </div>
        )}
      </div>
    </section>
  );
}
