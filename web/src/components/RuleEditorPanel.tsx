import { CheckCircle2, FileJson2, RotateCcw, Upload } from "lucide-react";
import { useEffect, useState } from "react";
import { formatTimestamp } from "../lib/formatters";
import type { ActiveRuleVersion, PricingRule } from "../types/api";

interface RuleEditorPanelProps {
  activeRule: ActiveRuleVersion | null;
  publishing: boolean;
  error: string | null;
  successMessage: string | null;
  onPublish: (rule: PricingRule) => Promise<void>;
}

export function RuleEditorPanel({
  activeRule,
  publishing,
  error,
  successMessage,
  onPublish,
}: RuleEditorPanelProps) {
  const [jsonText, setJsonText] = useState("");
  const [parseError, setParseError] = useState<string | null>(null);

  useEffect(() => {
    if (activeRule) {
      setJsonText(JSON.stringify(activeRule.rule, null, 2));
      setParseError(null);
    }
  }, [activeRule]);

  const handlePublish = async () => {
    setParseError(null);
    let parsed: PricingRule;
    try {
      parsed = JSON.parse(jsonText) as PricingRule;
    } catch (err) {
      setParseError(err instanceof Error ? err.message : "Invalid JSON syntax");
      return;
    }
    await onPublish(parsed);
  };

  return (
    <section
      id="panel-rules"
      role="tabpanel"
      aria-labelledby="tab-rules"
      className="grid grid-cols-1 gap-5 lg:grid-cols-12"
    >
      <div className="space-y-4 rounded-xl border border-slate-200 bg-white p-5 shadow-xs lg:col-span-4">
        <div className="flex items-center gap-2 border-b border-slate-200 pb-3">
          <FileJson2 className="h-5 w-5 text-indigo-700" aria-hidden="true" />
          <h2 className="text-base font-semibold text-slate-900">
            Active Rule Version
          </h2>
        </div>

        {activeRule ? (
          <>
            <dl className="space-y-2.5 text-xs">
              <div>
                <dt className="font-medium text-slate-600">Tenant</dt>
                <dd className="mt-0.5 font-mono font-semibold text-slate-900">
                  {activeRule.tenant_id}
                </dd>
              </div>
              <div>
                <dt className="font-medium text-slate-600">Immutable Version</dt>
                <dd className="mt-0.5 font-mono font-semibold text-indigo-800">
                  v{activeRule.version}
                </dd>
              </div>
              <div>
                <dt className="font-medium text-slate-600">Published At</dt>
                <dd className="mt-0.5 font-mono text-slate-800">
                  {formatTimestamp(activeRule.created_at)}
                </dd>
              </div>
              <div>
                <dt className="font-medium text-slate-600">SHA-256 Checksum</dt>
                <dd className="mt-0.5 break-all rounded bg-slate-100 p-2 font-mono text-[11px] text-slate-800">
                  {activeRule.checksum_sha256}
                </dd>
              </div>
            </dl>
            <p className="rounded-lg border border-slate-200 bg-slate-50 p-3 text-xs text-slate-700">
              Publishing edited JSON calls{" "}
              <code className="font-mono font-semibold">PUT /api/v1/rules</code> and appends a new
              immutable version (<code className="font-mono">v{activeRule.version + 1}</code>).
              Existing quotes stay pinned to the rule version used at creation time.
            </p>
          </>
        ) : (
          <p className="text-xs text-slate-600">Loading active pricing rule…</p>
        )}
      </div>

      <div className="flex flex-col gap-3 rounded-xl border border-slate-200 bg-white p-5 shadow-xs lg:col-span-8">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <label
            htmlFor="rule-json-editor"
            className="text-sm font-semibold text-slate-900"
          >
            Tenant Pricing Rule JSON Schema
          </label>
          <div className="flex items-center gap-2">
            <button
              type="button"
              onClick={() => {
                if (activeRule) {
                  setJsonText(JSON.stringify(activeRule.rule, null, 2));
                  setParseError(null);
                }
              }}
              className="inline-flex items-center gap-1 rounded-lg border border-slate-300 bg-white px-3 py-1.5 text-xs font-medium text-slate-800 hover:bg-slate-50"
            >
              <RotateCcw className="h-3.5 w-3.5" aria-hidden="true" />
              Reset
            </button>
            <button
              type="button"
              disabled={publishing || !activeRule}
              onClick={() => void handlePublish()}
              className="inline-flex items-center gap-1.5 rounded-lg bg-indigo-700 px-3.5 py-1.5 text-xs font-semibold text-white hover:bg-indigo-800 disabled:opacity-50"
            >
              <Upload className="h-3.5 w-3.5" aria-hidden="true" />
              {publishing
                ? "Publishing…"
                : `Publish v${(activeRule?.version ?? 0) + 1}`}
            </button>
          </div>
        </div>

        <textarea
          id="rule-json-editor"
          rows={22}
          value={jsonText}
          onChange={(e) => setJsonText(e.target.value)}
          spellCheck={false}
          className="w-full rounded-lg border border-slate-300 bg-slate-950 p-3.5 font-mono text-xs leading-relaxed text-slate-100"
        />

        {parseError && (
          <div
            role="alert"
            className="rounded-md border border-rose-300 bg-rose-50 px-3 py-2 text-xs text-rose-950"
          >
            JSON syntax error: {parseError}
          </div>
        )}

        {error && (
          <div
            role="alert"
            className="rounded-md border border-rose-300 bg-rose-50 px-3 py-2 text-xs text-rose-950"
          >
            {error}
          </div>
        )}

        {successMessage && (
          <div
            role="status"
            className="flex items-center gap-2 rounded-md border border-emerald-300 bg-emerald-50 px-3 py-2 text-xs text-emerald-950"
          >
            <CheckCircle2 className="h-4 w-4 text-emerald-700" aria-hidden="true" />
            <span>{successMessage}</span>
          </div>
        )}
      </div>
    </section>
  );
}
