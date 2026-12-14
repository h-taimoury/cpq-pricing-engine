import { useCallback, useEffect, useRef, useState } from "react";
import { Header, type ActiveTab } from "./components/Header";
import { PricingConfigurator } from "./components/PricingConfigurator";
import { QuoteHistoryPanel } from "./components/QuoteHistoryPanel";
import { RoiChartPanel } from "./components/RoiChartPanel";
import { RuleEditorPanel } from "./components/RuleEditorPanel";
import { WebhookInspectorPanel } from "./components/WebhookInspectorPanel";
import {
  ApiError,
  createQuote,
  downloadQuotePdf,
  fetchActiveRule,
  fetchQuoteDetail,
  fetchQuotes,
  fetchStatus,
  fetchTenants,
  fetchWebhookDeliveries,
  previewPricing,
  publishRuleVersion,
  replayWebhookDelivery,
  updateTenantWebhookMode,
} from "./lib/api";
import { generateIdempotencyKey, toPromoRateDecimal } from "./lib/formatters";
import type {
  ActiveRuleVersion,
  CreateQuoteResponse,
  PricingBreakdown,
  PricingRule,
  QuoteSummary,
  StatusResponse,
  TenantSummary,
  WebhookDeliveryRecord,
  WebhookMode,
} from "./types/api";

export function App() {
  const [activeTab, setActiveTab] = useState<ActiveTab>("workspace");
  const [status, setStatus] = useState<StatusResponse | null>(null);
  const [tenants, setTenants] = useState<TenantSummary[]>([]);
  const [selectedTenantId, setSelectedTenantId] = useState<string>("");
  const [activeRule, setActiveRule] = useState<ActiveRuleVersion | null>(null);

  const [customerName, setCustomerName] = useState("DACH Enterprise GmbH");
  const [seats, setSeats] = useState(50);
  const [termMonths, setTermMonths] = useState(24);
  const [selectedAddons, setSelectedAddons] = useState<string[]>([]);
  const [promoPercent, setPromoPercent] = useState(5);
  const [idempotencyKey, setIdempotencyKey] = useState(() => generateIdempotencyKey());
  const [parentRevisionQuote, setParentRevisionQuote] = useState<QuoteSummary | null>(null);

  const [breakdown, setBreakdown] = useState<PricingBreakdown | null>(null);
  const [previewLoading, setPreviewLoading] = useState(false);
  const [previewError, setPreviewError] = useState<string | null>(null);

  const [submittingQuote, setSubmittingQuote] = useState(false);
  const [lastQuoteResult, setLastQuoteResult] = useState<CreateQuoteResponse | null>(null);
  const [quoteError, setQuoteError] = useState<{
    status: number;
    title: string;
    detail: string;
  } | null>(null);

  const [quotes, setQuotes] = useState<QuoteSummary[]>([]);
  const [quotesLoading, setQuotesLoading] = useState(false);
  const [downloadingQuoteId, setDownloadingQuoteId] = useState<string | null>(null);
  const [pdfError, setPdfError] = useState<string | null>(null);

  const [publishingRule, setPublishingRule] = useState(false);
  const [ruleError, setRuleError] = useState<string | null>(null);
  const [ruleSuccess, setRuleSuccess] = useState<string | null>(null);

  const [deliveries, setDeliveries] = useState<WebhookDeliveryRecord[]>([]);
  const [deliveriesLoading, setDeliveriesLoading] = useState(false);
  const [updatingWebhookMode, setUpdatingWebhookMode] = useState(false);
  const [replayingId, setReplayingId] = useState<string | null>(null);
  const [filterQuoteId, setFilterQuoteId] = useState<string | null>(null);

  const previewAbortRef = useRef<AbortController | null>(null);

  const selectedTenant =
    tenants.find((t) => t.tenant_id === selectedTenantId) ?? null;

  const refreshTenants = useCallback(async () => {
    const list = await fetchTenants();
    setTenants(list);
    setSelectedTenantId((prev) =>
      prev && list.some((t) => t.tenant_id === prev) ? prev : (list[0]?.tenant_id ?? ""),
    );
  }, []);

  useEffect(() => {
    void fetchStatus()
      .then(setStatus)
      .catch(() => setStatus(null));
    void refreshTenants().catch(() => setTenants([]));
  }, [refreshTenants]);

  const loadQuotes = useCallback(async (tenantId: string) => {
    setQuotesLoading(true);
    try {
      const data = await fetchQuotes(tenantId);
      setQuotes(data);
    } catch {
      setQuotes([]);
    } finally {
      setQuotesLoading(false);
    }
  }, []);

  const loadDeliveries = useCallback(
    async (tenantId: string, quoteId: string | null) => {
      setDeliveriesLoading(true);
      try {
        const data = await fetchWebhookDeliveries(tenantId, quoteId ?? undefined);
        setDeliveries(data);
      } catch {
        setDeliveries([]);
      } finally {
        setDeliveriesLoading(false);
      }
    },
    [],
  );

  useEffect(() => {
    if (!selectedTenantId) {
      return;
    }
    setParentRevisionQuote(null);
    setLastQuoteResult(null);
    setQuoteError(null);
    setPdfError(null);
    setRuleError(null);
    setRuleSuccess(null);
    setFilterQuoteId(null);
    setIdempotencyKey(generateIdempotencyKey());

    void fetchActiveRule(selectedTenantId)
      .then((ruleVer) => {
        setActiveRule(ruleVer);
        const firstAddon = ruleVer.rule.addons[0]?.code;
        setSelectedAddons(firstAddon ? [firstAddon] : []);
        const terms = Object.keys(ruleVer.rule.term_discounts)
          .map((k) => Number.parseInt(k, 10))
          .filter((n) => Number.isFinite(n))
          .sort((a, b) => a - b);
        if (terms.length > 0) {
          setTermMonths(terms.includes(24) ? 24 : terms[0]);
        }
      })
      .catch(() => setActiveRule(null));

    void loadQuotes(selectedTenantId);
    void loadDeliveries(selectedTenantId, null);
  }, [selectedTenantId, loadQuotes, loadDeliveries]);

  useEffect(() => {
    if (!selectedTenantId || !activeRule) {
      return;
    }
    const validAddonSet = new Set(activeRule.rule.addons.map((a) => a.code));
    const safeAddons = selectedAddons.filter((c) => validAddonSet.has(c));

    previewAbortRef.current?.abort();
    const controller = new AbortController();
    previewAbortRef.current = controller;

    const timer = setTimeout(() => {
      setPreviewLoading(true);
      setPreviewError(null);
      void previewPricing(
        selectedTenantId,
        {
          seats,
          term_months: termMonths,
          addon_codes: safeAddons,
          promo_discount_percent: toPromoRateDecimal(promoPercent),
        },
        controller.signal,
      )
        .then((res) => {
          setBreakdown(res);
          setPreviewLoading(false);
        })
        .catch((err: unknown) => {
          if (err instanceof DOMException && err.name === "AbortError") {
            return;
          }
          setPreviewLoading(false);
          setPreviewError(err instanceof Error ? err.message : "Failed to calculate preview");
        });
    }, 120);

    return () => {
      clearTimeout(timer);
      controller.abort();
    };
  }, [selectedTenantId, activeRule, seats, termMonths, selectedAddons, promoPercent]);

  useEffect(() => {
    if (!selectedTenantId) {
      return;
    }
    const hasPendingOutbox =
      quotes.some((q) => q.pdf_status === "PENDING" || q.pdf_status === "PROCESSING" || q.webhook_status === "PENDING" || q.webhook_status === "RETRYING") ||
      deliveries.some((d) => d.status === "PENDING" || d.status === "RETRYING");

    if (!hasPendingOutbox) {
      return;
    }
    const timer = setTimeout(() => {
      void loadQuotes(selectedTenantId);
      void loadDeliveries(selectedTenantId, filterQuoteId);
    }, 1200);
    return () => clearTimeout(timer);
  }, [selectedTenantId, quotes, deliveries, filterQuoteId, loadQuotes, loadDeliveries]);

  const handleToggleAddon = (code: string) => {
    setSelectedAddons((prev) =>
      prev.includes(code) ? prev.filter((c) => c !== code) : [...prev, code],
    );
  };

  const handleApplyPreset = (preset: "standard" | "enterprise" | "floor") => {
    const addons = activeRule?.rule.addons ?? [];
    setParentRevisionQuote(null);
    setQuoteError(null);
    setIdempotencyKey(generateIdempotencyKey());
    if (preset === "standard") {
      setCustomerName("Mittelstand Cloud GmbH");
      setSeats(25);
      setTermMonths(12);
      setSelectedAddons(addons.slice(0, 1).map((a) => a.code));
      setPromoPercent(0);
    } else if (preset === "enterprise") {
      setCustomerName("Rheinland Global AG");
      setSeats(150);
      setTermMonths(36);
      setSelectedAddons(addons.map((a) => a.code));
      setPromoPercent(5);
    } else {
      setCustomerName("Aggressive Discount Corp");
      setSeats(250);
      setTermMonths(36);
      setSelectedAddons([]);
      setPromoPercent(45);
    }
  };

  const submitQuotePayload = async (overrideSeats?: number) => {
    if (!selectedTenantId || !activeRule) {
      return;
    }
    const validAddonSet = new Set(activeRule.rule.addons.map((a) => a.code));
    const safeAddons = selectedAddons.filter((c) => validAddonSet.has(c));

    setSubmittingQuote(true);
    setQuoteError(null);
    try {
      const result = await createQuote(selectedTenantId, idempotencyKey.trim(), {
        customer_name: customerName.trim(),
        parent_quote_id: parentRevisionQuote?.quote_id ?? null,
        seats: overrideSeats ?? seats,
        term_months: termMonths,
        addon_codes: safeAddons,
        promo_discount_percent: toPromoRateDecimal(promoPercent),
      });
      setLastQuoteResult(result);
      if (!result.replayed) {
        setParentRevisionQuote(null);
      }
      await Promise.all([
        loadQuotes(selectedTenantId),
        loadDeliveries(selectedTenantId, filterQuoteId),
      ]);
    } catch (err: unknown) {
      if (err instanceof ApiError) {
        setQuoteError({ status: err.status, title: err.title, detail: err.detail });
      } else {
        setQuoteError({
          status: 500,
          title: "Request Failed",
          detail: err instanceof Error ? err.message : "Unknown error",
        });
      }
    } finally {
      setSubmittingQuote(false);
    }
  };

  const handleStartRevision = async (quote: QuoteSummary) => {
    if (!selectedTenantId) {
      return;
    }
    try {
      const detail = await fetchQuoteDetail(selectedTenantId, quote.quote_id);
      setParentRevisionQuote(quote);
      setCustomerName(detail.request.customer_name);
      setSeats(detail.request.seats);
      setTermMonths(detail.request.term_months);
      setSelectedAddons(detail.request.addon_codes ?? []);
      setPromoPercent(
        Math.round(Number.parseFloat(detail.request.promo_discount_percent || "0") * 100),
      );
      setIdempotencyKey(generateIdempotencyKey("rev"));
      setLastQuoteResult(null);
      setQuoteError(null);
      window.scrollTo({ top: 0, behavior: "smooth" });
    } catch (err: unknown) {
      setQuoteError({
        status: 500,
        title: "Could Not Load Quote",
        detail: err instanceof Error ? err.message : "Failed to load quote detail",
      });
    }
  };

  const handleDownloadPdf = async (quote: QuoteSummary) => {
    if (!selectedTenantId) {
      return;
    }
    setDownloadingQuoteId(quote.quote_id);
    setPdfError(null);
    try {
      const { blob, filename } = await downloadQuotePdf(selectedTenantId, quote.quote_id);
      const url = URL.createObjectURL(blob);
      const link = document.createElement("a");
      link.href = url;
      link.download = filename;
      document.body.appendChild(link);
      link.click();
      link.remove();
      setTimeout(() => URL.revokeObjectURL(url), 5000);
      await loadQuotes(selectedTenantId);
    } catch (err: unknown) {
      setPdfError(err instanceof Error ? err.message : "Failed to download quote PDF");
    } finally {
      setDownloadingQuoteId(null);
    }
  };

  const handlePublishRule = async (rule: PricingRule) => {
    if (!selectedTenantId) {
      return;
    }
    setPublishingRule(true);
    setRuleError(null);
    setRuleSuccess(null);
    try {
      const next = await publishRuleVersion(selectedTenantId, rule);
      setActiveRule(next);
      setRuleSuccess(`Published immutable rule version v${next.version} (${next.checksum_sha256.slice(0, 12)}…).`);
      await refreshTenants();
    } catch (err: unknown) {
      if (err instanceof ApiError && err.errors.length > 0) {
        setRuleError(`${err.detail}: ${err.errors.join("; ")}`);
      } else {
        setRuleError(err instanceof Error ? err.message : "Failed to publish pricing rule");
      }
    } finally {
      setPublishingRule(false);
    }
  };

  const handleChangeWebhookMode = async (mode: WebhookMode) => {
    if (!selectedTenantId) {
      return;
    }
    const previousMode = selectedTenant?.webhook_mode;
    setTenants((prev) =>
      prev.map((t) =>
        t.tenant_id === selectedTenantId ? { ...t, webhook_mode: mode } : t,
      ),
    );
    setUpdatingWebhookMode(true);
    try {
      await updateTenantWebhookMode(selectedTenantId, mode);
      await refreshTenants();
    } catch {
      if (previousMode) {
        setTenants((prev) =>
          prev.map((t) =>
            t.tenant_id === selectedTenantId ? { ...t, webhook_mode: previousMode } : t,
          ),
        );
      }
    } finally {
      setUpdatingWebhookMode(false);
    }
  };

  const handleReplayDelivery = async (deliveryId: string) => {
    if (!selectedTenantId) {
      return;
    }
    setReplayingId(deliveryId);
    try {
      await replayWebhookDelivery(selectedTenantId, deliveryId);
      await loadDeliveries(selectedTenantId, filterQuoteId);
    } finally {
      setReplayingId(null);
    }
  };

  return (
    <div className="min-h-screen bg-slate-50 text-slate-900">
      <Header
        activeTab={activeTab}
        onTabChange={setActiveTab}
        tenants={tenants}
        selectedTenantId={selectedTenantId}
        onSelectTenant={setSelectedTenantId}
        status={status}
      />

      <main id="main-content" className="mx-auto max-w-7xl px-4 py-6">
        {activeTab === "workspace" && (
          <div
            id="panel-workspace"
            role="tabpanel"
            aria-labelledby="tab-workspace"
            className="grid grid-cols-1 gap-6 lg:grid-cols-12"
          >
            <div className="lg:col-span-5">
              <PricingConfigurator
                activeRule={activeRule}
                customerName={customerName}
                onCustomerNameChange={setCustomerName}
                seats={seats}
                onSeatsChange={setSeats}
                termMonths={termMonths}
                onTermMonthsChange={setTermMonths}
                selectedAddons={selectedAddons}
                onToggleAddon={handleToggleAddon}
                promoPercent={promoPercent}
                onPromoPercentChange={setPromoPercent}
                idempotencyKey={idempotencyKey}
                onIdempotencyKeyChange={setIdempotencyKey}
                onRegenerateKey={() => {
                  setIdempotencyKey(generateIdempotencyKey());
                  setLastQuoteResult(null);
                  setQuoteError(null);
                }}
                parentRevisionQuote={parentRevisionQuote}
                onCancelRevision={() => setParentRevisionQuote(null)}
                onApplyPreset={handleApplyPreset}
                breakdown={breakdown}
                previewLoading={previewLoading}
                previewError={previewError}
                submittingQuote={submittingQuote}
                onCreateQuote={() => void submitQuotePayload()}
                onReplaySameKey={() => void submitQuotePayload()}
                onTriggerConflict={() => void submitQuotePayload(seats + 1)}
                lastQuoteResult={lastQuoteResult}
                quoteError={quoteError}
              />
            </div>

            <div className="flex flex-col gap-6 lg:col-span-7">
              <RoiChartPanel breakdown={breakdown} />
              <QuoteHistoryPanel
                quotes={quotes}
                loading={quotesLoading}
                downloadingQuoteId={downloadingQuoteId}
                pdfError={pdfError}
                onRefresh={() => {
                  if (selectedTenantId) {
                    void loadQuotes(selectedTenantId);
                  }
                }}
                onStartRevision={(q) => void handleStartRevision(q)}
                onDownloadPdf={(q) => void handleDownloadPdf(q)}
                onInspectWebhook={(quoteId) => {
                  setFilterQuoteId(quoteId);
                  setActiveTab("webhooks");
                  if (selectedTenantId) {
                    void loadDeliveries(selectedTenantId, quoteId);
                  }
                }}
              />
            </div>
          </div>
        )}

        {activeTab === "rules" && (
          <RuleEditorPanel
            activeRule={activeRule}
            publishing={publishingRule}
            error={ruleError}
            successMessage={ruleSuccess}
            onPublish={handlePublishRule}
          />
        )}

        {activeTab === "webhooks" && (
          <WebhookInspectorPanel
            tenant={selectedTenant}
            deliveries={deliveries}
            loading={deliveriesLoading}
            updatingMode={updatingWebhookMode}
            replayingId={replayingId}
            filterQuoteId={filterQuoteId}
            onClearQuoteFilter={() => {
              setFilterQuoteId(null);
              if (selectedTenantId) {
                void loadDeliveries(selectedTenantId, null);
              }
            }}
            onRefresh={() => {
              if (selectedTenantId) {
                void loadDeliveries(selectedTenantId, filterQuoteId);
              }
            }}
            onChangeMode={(mode) => void handleChangeWebhookMode(mode)}
            onReplay={(id) => void handleReplayDelivery(id)}
          />
        )}
      </main>
    </div>
  );
}
