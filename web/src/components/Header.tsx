import {
  Activity,
  Calculator,
  ExternalLink,
  FileJson2,
  Layers,
  Webhook,
} from "lucide-react";
import type { StatusResponse, TenantSummary } from "../types/api";

export type ActiveTab = "workspace" | "rules" | "webhooks";

interface HeaderProps {
  activeTab: ActiveTab;
  onTabChange: (tab: ActiveTab) => void;
  tenants: TenantSummary[];
  selectedTenantId: string;
  onSelectTenant: (tenantId: string) => void;
  status: StatusResponse | null;
}

export function Header({
  activeTab,
  onTabChange,
  tenants,
  selectedTenantId,
  onSelectTenant,
  status,
}: HeaderProps) {
  const isHealthy = status?.status === "ok" && status.database;

  return (
    <header className="border-b border-slate-200 bg-white shadow-xs">
      <a
        href="#main-content"
        className="sr-only focus:not-sr-only focus:absolute focus:left-4 focus:top-2 focus:z-50 focus:rounded-md focus:bg-indigo-700 focus:px-3 focus:py-2 focus:text-sm focus:font-medium focus:text-white"
      >
        Skip to main content
      </a>

      <div className="mx-auto flex max-w-7xl flex-wrap items-center justify-between gap-3 px-4 py-3">
        <div className="flex items-center gap-3">
          <div className="flex h-9 w-9 items-center justify-center rounded-lg bg-slate-900 text-white">
            <Layers className="h-4 w-4" aria-hidden="true" />
          </div>
          <div>
            <div className="flex items-center gap-2">
              <h1 className="text-sm font-semibold tracking-tight text-slate-900">
                CPQ Pricing &amp; Quote Engine
              </h1>
              {status?.version && (
                <span className="rounded bg-slate-100 px-1.5 py-0.5 font-mono text-[11px] font-medium text-slate-700">
                  v{status.version}
                </span>
              )}
            </div>
            <p className="text-xs text-slate-600">
              Java 25 · Spring Boot 4.1 · BigDecimal · Outbox PDF &amp; HMAC Webhooks
            </p>
          </div>
        </div>

        <div className="flex flex-wrap items-center gap-3">
          <div className="flex items-center gap-2">
            <label
              htmlFor="tenant-selector"
              className="text-xs font-medium text-slate-700"
            >
              Tenant
            </label>
            <select
              id="tenant-selector"
              value={selectedTenantId}
              onChange={(e) => onSelectTenant(e.target.value)}
              className="rounded-lg border border-slate-300 bg-white px-2.5 py-1.5 text-xs font-medium text-slate-900 shadow-xs hover:border-slate-400"
            >
              {tenants.map((t) => (
                <option key={t.tenant_id} value={t.tenant_id}>
                  {t.display_name} ({t.currency} · rule v{t.active_rule_version})
                </option>
              ))}
            </select>
          </div>

          <nav aria-label="Workspace views">
            <div
              role="tablist"
              aria-label="CPQ sections"
              className="flex items-center rounded-lg bg-slate-100 p-1"
            >
              <button
                type="button"
                role="tab"
                id="tab-workspace"
                aria-selected={activeTab === "workspace"}
                aria-controls="panel-workspace"
                onClick={() => onTabChange("workspace")}
                className={`flex items-center gap-1.5 rounded-md px-3 py-1.5 text-xs font-medium transition ${
                  activeTab === "workspace"
                    ? "bg-white text-slate-900 shadow-xs"
                    : "text-slate-700 hover:text-slate-900"
                }`}
              >
                <Calculator className="h-3.5 w-3.5" aria-hidden="true" />
                Configurator
              </button>
              <button
                type="button"
                role="tab"
                id="tab-rules"
                aria-selected={activeTab === "rules"}
                aria-controls="panel-rules"
                onClick={() => onTabChange("rules")}
                className={`flex items-center gap-1.5 rounded-md px-3 py-1.5 text-xs font-medium transition ${
                  activeTab === "rules"
                    ? "bg-white text-slate-900 shadow-xs"
                    : "text-slate-700 hover:text-slate-900"
                }`}
              >
                <FileJson2 className="h-3.5 w-3.5" aria-hidden="true" />
                Tenant Rules
              </button>
              <button
                type="button"
                role="tab"
                id="tab-webhooks"
                aria-selected={activeTab === "webhooks"}
                aria-controls="panel-webhooks"
                onClick={() => onTabChange("webhooks")}
                className={`flex items-center gap-1.5 rounded-md px-3 py-1.5 text-xs font-medium transition ${
                  activeTab === "webhooks"
                    ? "bg-white text-slate-900 shadow-xs"
                    : "text-slate-700 hover:text-slate-900"
                }`}
              >
                <Webhook className="h-3.5 w-3.5" aria-hidden="true" />
                Webhook Inspector
              </button>
            </div>
          </nav>

          <div className="flex items-center gap-2">
            <div
              className={`flex items-center gap-1.5 rounded-full border px-2.5 py-1 font-mono text-[11px] font-medium ${
                status === null
                  ? "border-slate-200 bg-slate-50 text-slate-600"
                  : isHealthy
                    ? "border-emerald-300 bg-emerald-50 text-emerald-900"
                    : "border-amber-300 bg-amber-50 text-amber-900"
              }`}
              title={
                status
                  ? `Database: ${status.database ? "UP" : "DOWN"} · Tables: ${status.schemaTables} · Java ${status.javaVersion}`
                  : "Checking /api/v1/status"
              }
            >
              <Activity className="h-3 w-3" aria-hidden="true" />
              <span>
                {status === null ? "Connecting…" : isHealthy ? "API Healthy" : "Degraded"}
              </span>
            </div>

            <a
              href="/swagger-ui.html"
              target="_blank"
              rel="noreferrer"
              className="hidden items-center gap-1 rounded-md border border-slate-300 px-2 py-1 text-xs font-medium text-slate-700 hover:bg-slate-50 hover:text-slate-900 lg:inline-flex"
            >
              OpenAPI
              <ExternalLink className="h-3 w-3" aria-hidden="true" />
            </a>
            <a
              href="/actuator/prometheus"
              target="_blank"
              rel="noreferrer"
              className="hidden items-center gap-1 rounded-md border border-slate-300 px-2 py-1 text-xs font-medium text-slate-700 hover:bg-slate-50 hover:text-slate-900 xl:inline-flex"
            >
              Metrics
              <ExternalLink className="h-3 w-3" aria-hidden="true" />
            </a>
          </div>
        </div>
      </div>
    </header>
  );
}
