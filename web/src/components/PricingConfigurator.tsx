import {
  AlertTriangle,
  CheckCircle2,
  CopyCheck,
  GitBranch,
  RefreshCw,
  ShieldAlert,
  Sparkles,
} from "lucide-react";
import {
  formatMoney,
  formatPercentString,
  formatRateAsPercent,
  shortUuid,
} from "../lib/formatters";
import type {
  ActiveRuleVersion,
  CreateQuoteResponse,
  PricingBreakdown,
  QuoteSummary,
} from "../types/api";

interface PricingConfiguratorProps {
  activeRule: ActiveRuleVersion | null;
  customerName: string;
  onCustomerNameChange: (val: string) => void;
  seats: number;
  onSeatsChange: (val: number) => void;
  termMonths: number;
  onTermMonthsChange: (val: number) => void;
  selectedAddons: string[];
  onToggleAddon: (code: string) => void;
  promoPercent: number;
  onPromoPercentChange: (val: number) => void;
  idempotencyKey: string;
  onIdempotencyKeyChange: (val: string) => void;
  onRegenerateKey: () => void;
  parentRevisionQuote: QuoteSummary | null;
  onCancelRevision: () => void;
  onApplyPreset: (preset: "standard" | "enterprise" | "floor") => void;
  breakdown: PricingBreakdown | null;
  previewLoading: boolean;
  previewError: string | null;
  submittingQuote: boolean;
  onCreateQuote: () => void;
  onReplaySameKey: () => void;
  onTriggerConflict: () => void;
  lastQuoteResult: CreateQuoteResponse | null;
  quoteError: { status: number; title: string; detail: string } | null;
}

export function PricingConfigurator({
  activeRule,
  customerName,
  onCustomerNameChange,
  seats,
  onSeatsChange,
  termMonths,
  onTermMonthsChange,
  selectedAddons,
  onToggleAddon,
  promoPercent,
  onPromoPercentChange,
  idempotencyKey,
  onIdempotencyKeyChange,
  onRegenerateKey,
  parentRevisionQuote,
  onCancelRevision,
  onApplyPreset,
  breakdown,
  previewLoading,
  previewError,
  submittingQuote,
  onCreateQuote,
  onReplaySameKey,
  onTriggerConflict,
  lastQuoteResult,
  quoteError,
}: PricingConfiguratorProps) {
  const rule = activeRule?.rule;
  const termOptions = rule
    ? Object.keys(rule.term_discounts)
        .map((k) => Number.parseInt(k, 10))
        .filter((n) => Number.isFinite(n))
        .sort((a, b) => a - b)
    : [12, 24, 36];

  return (
    <section
      aria-labelledby="configurator-heading"
      className="flex flex-col gap-4 rounded-xl border border-slate-200 bg-white p-5 shadow-xs"
    >
      <div className="flex flex-wrap items-start justify-between gap-2 border-b border-slate-200 pb-3">
        <div>
          <h2
            id="configurator-heading"
            className="text-base font-semibold text-slate-900"
          >
            Quote Configurator
          </h2>
          <p className="text-xs text-slate-600">
            Deterministic server-side <code className="font-mono">BigDecimal</code> engine
            {activeRule ? ` · Rule v${activeRule.version}` : ""}
          </p>
        </div>

        <div className="flex flex-wrap gap-1.5" role="group" aria-label="One-click demo presets">
          <button
            type="button"
            onClick={() => onApplyPreset("standard")}
            className="inline-flex items-center gap-1 rounded-md border border-slate-300 bg-slate-50 px-2.5 py-1 text-xs font-medium text-slate-800 hover:bg-slate-100"
          >
            <Sparkles className="h-3 w-3 text-indigo-700" aria-hidden="true" />
            1. Standard (25 seats)
          </button>
          <button
            type="button"
            onClick={() => onApplyPreset("enterprise")}
            className="inline-flex items-center gap-1 rounded-md border border-slate-300 bg-slate-50 px-2.5 py-1 text-xs font-medium text-slate-800 hover:bg-slate-100"
          >
            <Sparkles className="h-3 w-3 text-indigo-700" aria-hidden="true" />
            2. Enterprise 36m
          </button>
          <button
            type="button"
            onClick={() => onApplyPreset("floor")}
            className="inline-flex items-center gap-1 rounded-md border border-amber-300 bg-amber-50 px-2.5 py-1 text-xs font-medium text-amber-900 hover:bg-amber-100"
          >
            <AlertTriangle className="h-3 w-3 text-amber-800" aria-hidden="true" />
            3. Margin Floor Clamp
          </button>
        </div>
      </div>

      {parentRevisionQuote && (
        <div
          role="status"
          className="flex flex-wrap items-center justify-between gap-2 rounded-lg border border-indigo-200 bg-indigo-50 px-3 py-2 text-xs text-indigo-950"
        >
          <div className="flex items-center gap-2">
            <GitBranch className="h-4 w-4 text-indigo-700" aria-hidden="true" />
            <span>
              Creating immutable revision{" "}
              <strong>v{parentRevisionQuote.version_number + 1}</strong> from{" "}
              <span className="font-mono">
                {shortUuid(parentRevisionQuote.quote_id)}
              </span>{" "}
              ({parentRevisionQuote.customer_name}). Prior version stays immutable.
            </span>
          </div>
          <button
            type="button"
            onClick={onCancelRevision}
            className="rounded border border-indigo-300 bg-white px-2 py-0.5 font-medium text-indigo-800 hover:bg-indigo-100"
          >
            Cancel Revision
          </button>
        </div>
      )}

      <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
        <div className="sm:col-span-2">
          <label
            htmlFor="customer-name-input"
            className="mb-1 block text-xs font-medium text-slate-800"
          >
            Customer / Account Name
          </label>
          <input
            id="customer-name-input"
            type="text"
            value={customerName}
            onChange={(e) => onCustomerNameChange(e.target.value)}
            maxLength={200}
            className="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm text-slate-900 shadow-xs"
            placeholder="e.g. DACH Enterprise GmbH"
          />
        </div>

        <div>
          <label
            htmlFor="seats-input"
            className="mb-1 flex items-center justify-between text-xs font-medium text-slate-800"
          >
            <span>Seats / Units</span>
            <span className="font-mono text-slate-600">1 – 100,000</span>
          </label>
          <input
            id="seats-input"
            type="number"
            min={1}
            max={100000}
            value={seats}
            onChange={(e) => {
              const next = Number.parseInt(e.target.value, 10);
              onSeatsChange(Number.isFinite(next) ? Math.max(1, Math.min(100000, next)) : 1);
            }}
            className="w-full rounded-lg border border-slate-300 px-3 py-2 font-mono text-sm text-slate-900 shadow-xs"
          />
        </div>

        <div>
          <label
            htmlFor="term-select"
            className="mb-1 block text-xs font-medium text-slate-800"
          >
            Contract Term (Months)
          </label>
          <select
            id="term-select"
            value={termMonths}
            onChange={(e) => onTermMonthsChange(Number.parseInt(e.target.value, 10))}
            className="w-full rounded-lg border border-slate-300 bg-white px-3 py-2 text-sm text-slate-900 shadow-xs"
          >
            {termOptions.map((m) => (
              <option key={m} value={m}>
                {m} months
                {rule?.term_discounts[String(m)]
                  ? ` (${formatRateAsPercent(rule.term_discounts[String(m)])} term discount)`
                  : ""}
              </option>
            ))}
          </select>
        </div>

        <div className="sm:col-span-2">
          <div className="mb-1 flex items-center justify-between">
            <label
              htmlFor="promo-range"
              className="text-xs font-medium text-slate-800"
            >
              Promotional Discount
            </label>
            <span className="font-mono text-xs font-semibold text-slate-900">
              {promoPercent}% (max 50%)
            </span>
          </div>
          <input
            id="promo-range"
            type="range"
            min={0}
            max={50}
            step={1}
            value={promoPercent}
            onChange={(e) => onPromoPercentChange(Number.parseInt(e.target.value, 10))}
            className="w-full accent-indigo-700"
          />
          <p className="mt-0.5 text-[11px] text-slate-600">
            Combined term + promo discount is automatically clamped if gross margin would drop below{" "}
            <strong className="font-mono">
              {rule ? formatRateAsPercent(rule.min_margin_floor) : "—"}
            </strong>
            .
          </p>
        </div>
      </div>

      {rule && rule.addons.length > 0 && (
        <fieldset className="rounded-lg border border-slate-200 bg-slate-50/70 p-3">
          <legend className="px-1 text-xs font-semibold text-slate-800">
            Optional Add-ons
          </legend>
          <div className="mt-1 grid grid-cols-1 gap-2 sm:grid-cols-2">
            {rule.addons.map((addon) => {
              const checked = selectedAddons.includes(addon.code);
              return (
                <label
                  key={addon.code}
                  className={`flex cursor-pointer items-start gap-2.5 rounded-lg border p-2.5 text-xs transition ${
                    checked
                      ? "border-indigo-400 bg-indigo-50/70 text-slate-900"
                      : "border-slate-200 bg-white text-slate-800 hover:border-slate-300"
                  }`}
                >
                  <input
                    type="checkbox"
                    checked={checked}
                    onChange={() => onToggleAddon(addon.code)}
                    className="mt-0.5 h-4 w-4 rounded border-slate-300 accent-indigo-700"
                  />
                  <span className="flex flex-col">
                    <span className="font-medium">{addon.label}</span>
                    <span className="font-mono text-[11px] text-slate-600">
                      {formatMoney(addon.amount, rule.currency)}{" "}
                      {addon.pricing_type === "PER_SEAT" ? "/ seat / mo" : "flat"}
                    </span>
                  </span>
                </label>
              );
            })}
          </div>
        </fieldset>
      )}

      <div
        aria-live="polite"
        aria-atomic="true"
        className="rounded-xl border border-slate-200 bg-slate-900 p-4 text-slate-50"
      >
        <div className="flex items-center justify-between gap-2">
          <h3 className="text-xs font-semibold uppercase tracking-wider text-slate-300">
            Live BigDecimal Quote Breakdown
          </h3>
          {previewLoading && (
            <span className="font-mono text-[11px] text-indigo-300">
              Recalculating…
            </span>
          )}
        </div>

        {previewError ? (
          <p role="alert" className="mt-2 text-xs text-rose-300">
            {previewError}
          </p>
        ) : breakdown ? (
          <div className="mt-3 space-y-2 text-xs">
            <div className="flex items-baseline justify-between border-b border-slate-700 pb-2.5">
              <div>
                <p className="text-slate-300">Grand Total (incl. tax)</p>
                <p className="font-mono text-2xl font-bold tracking-tight text-white">
                  {formatMoney(breakdown.grand_total, breakdown.currency)}
                </p>
              </div>
              <div className="text-right">
                <p className="text-slate-300">Realized Margin</p>
                <p
                  className={`font-mono text-base font-semibold ${
                    breakdown.margin_floor_clamped ? "text-amber-300" : "text-emerald-300"
                  }`}
                >
                  {formatPercentString(breakdown.realized_margin_percent)}
                </p>
              </div>
            </div>

            {breakdown.margin_floor_clamped && (
              <div className="flex items-start gap-2 rounded-md border border-amber-400/40 bg-amber-500/15 px-2.5 py-2 text-xs text-amber-200">
                <AlertTriangle className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
                <span>
                  <strong>Margin Floor Guardrail Active:</strong> Requested discount (
                  {formatMoney(breakdown.requested_discount_total, breakdown.currency)}) was
                  clamped to{" "}
                  <strong>{formatMoney(breakdown.discount_total, breakdown.currency)}</strong> to
                  protect the {formatPercentString(breakdown.min_margin_floor_percent)} floor.
                </span>
              </div>
            )}

            <dl className="grid grid-cols-2 gap-x-4 gap-y-1.5 pt-1 font-mono text-xs">
              <dt className="text-slate-300">Applied Unit Price</dt>
              <dd className="text-right text-white">
                {formatMoney(breakdown.applied_unit_price, breakdown.currency)} / seat / mo
              </dd>

              <dt className="text-slate-300">Seats Subtotal</dt>
              <dd className="text-right text-white">
                {formatMoney(breakdown.seat_subtotal, breakdown.currency)}
              </dd>

              <dt className="text-slate-300">Add-ons Subtotal</dt>
              <dd className="text-right text-white">
                {formatMoney(breakdown.addons_subtotal, breakdown.currency)}
              </dd>

              <dt className="text-slate-300">Gross Subtotal</dt>
              <dd className="text-right text-white">
                {formatMoney(breakdown.gross_subtotal, breakdown.currency)}
              </dd>

              <dt className="text-slate-300">
                Discount ({formatRateAsPercent(breakdown.term_discount_rate)} term +{" "}
                {formatRateAsPercent(breakdown.promo_discount_rate)} promo)
              </dt>
              <dd className="text-right text-emerald-300">
                -{formatMoney(breakdown.discount_total, breakdown.currency)}
              </dd>

              <dt className="text-slate-300">Net Subtotal</dt>
              <dd className="text-right text-white">
                {formatMoney(breakdown.net_subtotal, breakdown.currency)}
              </dd>

              <dt className="text-slate-300">
                Tax / VAT ({formatRateAsPercent(breakdown.tax_rate)})
              </dt>
              <dd className="text-right text-white">
                {formatMoney(breakdown.tax_total, breakdown.currency)}
              </dd>

              <dt className="text-slate-300">Estimated Payback</dt>
              <dd className="text-right text-indigo-200">
                {breakdown.payback_month !== null
                  ? `Month ${breakdown.payback_month}`
                  : "Beyond term"}
              </dd>
            </dl>
          </div>
        ) : (
          <p className="mt-2 text-xs text-slate-300">Loading tenant pricing rules…</p>
        )}
      </div>

      <div className="space-y-3 rounded-lg border border-slate-200 bg-slate-50 p-3.5">
        <div>
          <label
            htmlFor="idempotency-key-input"
            className="mb-1 flex items-center justify-between text-xs font-medium text-slate-800"
          >
            <span>
              <code className="font-mono">Idempotency-Key</code> Header
            </span>
            <button
              type="button"
              onClick={onRegenerateKey}
              className="inline-flex items-center gap-1 text-xs font-medium text-indigo-700 hover:text-indigo-900"
            >
              <RefreshCw className="h-3 w-3" aria-hidden="true" />
              New Key
            </button>
          </label>
          <input
            id="idempotency-key-input"
            type="text"
            value={idempotencyKey}
            onChange={(e) => onIdempotencyKeyChange(e.target.value)}
            className="w-full rounded-md border border-slate-300 bg-white px-2.5 py-1.5 font-mono text-xs text-slate-900"
          />
        </div>

        <div className="flex flex-wrap items-center gap-2">
          <button
            type="button"
            disabled={submittingQuote || !breakdown || !customerName.trim()}
            onClick={onCreateQuote}
            className="inline-flex flex-1 items-center justify-center gap-2 rounded-lg bg-indigo-700 px-4 py-2 text-xs font-semibold text-white shadow-xs hover:bg-indigo-800 disabled:cursor-not-allowed disabled:opacity-50"
          >
            <CheckCircle2 className="h-4 w-4" aria-hidden="true" />
            {submittingQuote
              ? "Finalizing…"
              : parentRevisionQuote
                ? `Finalize Revision v${parentRevisionQuote.version_number + 1}`
                : "Finalize Immutable Quote"}
          </button>

          <button
            type="button"
            disabled={submittingQuote || !lastQuoteResult}
            onClick={onReplaySameKey}
            title="Resend exact same payload and Idempotency-Key to prove 200 OK replay"
            className="inline-flex items-center gap-1.5 rounded-lg border border-slate-300 bg-white px-3 py-2 text-xs font-medium text-slate-800 hover:bg-slate-100 disabled:cursor-not-allowed disabled:opacity-50"
          >
            <CopyCheck className="h-3.5 w-3.5 text-emerald-700" aria-hidden="true" />
            Replay Key (200)
          </button>

          <button
            type="button"
            disabled={submittingQuote || !lastQuoteResult}
            onClick={onTriggerConflict}
            title="Reuse same Idempotency-Key with modified seats to prove RFC 9457 409 Conflict"
            className="inline-flex items-center gap-1.5 rounded-lg border border-rose-300 bg-rose-50 px-3 py-2 text-xs font-medium text-rose-900 hover:bg-rose-100 disabled:cursor-not-allowed disabled:opacity-50"
          >
            <ShieldAlert className="h-3.5 w-3.5 text-rose-700" aria-hidden="true" />
            Test 409 Conflict
          </button>
        </div>

        {lastQuoteResult && (
          <div
            role="status"
            className={`rounded-md border px-3 py-2 text-xs ${
              lastQuoteResult.replayed
                ? "border-emerald-300 bg-emerald-50 text-emerald-950"
                : "border-indigo-200 bg-indigo-50 text-indigo-950"
            }`}
          >
            <div className="flex flex-wrap items-center justify-between gap-2">
              <span className="font-semibold">
                {lastQuoteResult.replayed
                  ? "HTTP 200 OK · Idempotency Replayed (X-Idempotency-Replayed: true)"
                  : `HTTP ${lastQuoteResult.httpStatus} Created · Quote v${lastQuoteResult.quote.version_number} Finalized`}
              </span>
              <span className="font-mono text-[11px]">
                id: {shortUuid(lastQuoteResult.quote.quote_id)}
              </span>
            </div>
            <p className="mt-0.5 text-[11px]">
              Transactional outbox staged async OpenPDF generation + HMAC-SHA256 webhook delivery.
            </p>
          </div>
        )}

        {quoteError && (
          <div
            role="alert"
            className="rounded-md border border-rose-300 bg-rose-50 px-3 py-2 text-xs text-rose-950"
          >
            <p className="font-semibold">
              HTTP {quoteError.status} — {quoteError.title}
            </p>
            <p className="mt-0.5">{quoteError.detail}</p>
          </div>
        )}
      </div>
    </section>
  );
}
