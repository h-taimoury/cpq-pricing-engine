import { BarChart3, Table2 } from "lucide-react";
import { useState } from "react";
import {
  Area,
  CartesianGrid,
  ComposedChart,
  Legend,
  Line,
  ReferenceLine,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
} from "recharts";
import { formatMoney } from "../lib/formatters";
import type { PricingBreakdown } from "../types/api";

interface RoiChartPanelProps {
  breakdown: PricingBreakdown | null;
}

export function RoiChartPanel({ breakdown }: RoiChartPanelProps) {
  const [viewMode, setViewMode] = useState<"chart" | "table">("chart");

  const chartData = (breakdown?.amortization_schedule ?? []).map((pt) => ({
    month: pt.month,
    label: `M${pt.month}`,
    cumulativeSpend: Number.parseFloat(pt.cumulative_spend),
    cumulativeSavings: Number.parseFloat(pt.cumulative_gross_savings),
    netRoi: Number.parseFloat(pt.net_cumulative_roi),
    raw: pt,
  }));

  return (
    <section
      aria-labelledby="roi-panel-heading"
      className="rounded-xl border border-slate-200 bg-white p-5 shadow-xs"
    >
      <div className="flex flex-wrap items-center justify-between gap-2 border-b border-slate-200 pb-3">
        <div>
          <h2 id="roi-panel-heading" className="text-base font-semibold text-slate-900">
            Amortization &amp; Cumulative ROI Curve
          </h2>
          <p className="text-xs text-slate-600">
            {breakdown
              ? `${breakdown.term_months}-month schedule in ${breakdown.currency}${
                  breakdown.payback_month !== null
                    ? ` · Break-even at Month ${breakdown.payback_month}`
                    : " · Break-even beyond term"
                }`
              : "Awaiting live pricing preview"}
          </p>
        </div>

        <div
          role="group"
          aria-label="ROI presentation format"
          className="inline-flex rounded-lg bg-slate-100 p-1"
        >
          <button
            type="button"
            aria-pressed={viewMode === "chart"}
            onClick={() => setViewMode("chart")}
            className={`inline-flex items-center gap-1.5 rounded-md px-2.5 py-1 text-xs font-medium transition ${
              viewMode === "chart"
                ? "bg-white text-slate-900 shadow-xs"
                : "text-slate-700 hover:text-slate-900"
            }`}
          >
            <BarChart3 className="h-3.5 w-3.5" aria-hidden="true" />
            Chart
          </button>
          <button
            type="button"
            aria-pressed={viewMode === "table"}
            onClick={() => setViewMode("table")}
            className={`inline-flex items-center gap-1.5 rounded-md px-2.5 py-1 text-xs font-medium transition ${
              viewMode === "table"
                ? "bg-white text-slate-900 shadow-xs"
                : "text-slate-700 hover:text-slate-900"
            }`}
          >
            <Table2 className="h-3.5 w-3.5" aria-hidden="true" />
            Accessible Table
          </button>
        </div>
      </div>

      {!breakdown || chartData.length === 0 ? (
        <p className="py-10 text-center text-xs text-slate-600">
          No amortization data available yet.
        </p>
      ) : viewMode === "chart" ? (
        <figure
          className="mt-4"
          aria-label={`Cumulative spend, gross savings, and net ROI over ${breakdown.term_months} months`}
        >
          <div className="h-64 w-full">
            <ResponsiveContainer width="100%" height="100%">
              <ComposedChart
                data={chartData}
                margin={{ top: 8, right: 16, left: 8, bottom: 4 }}
              >
                <CartesianGrid strokeDasharray="3 3" stroke="#e2e8f0" />
                <XAxis
                  dataKey="label"
                  tick={{ fontSize: 11, fill: "#334155" }}
                  interval="preserveStartEnd"
                />
                <YAxis
                  tick={{ fontSize: 11, fill: "#334155" }}
                  tickFormatter={(v: number) =>
                    `${breakdown.currency === "EUR" ? "€" : "$"}${Math.round(v / 1000)}k`
                  }
                />
                <Tooltip
                  formatter={(value: number | string | Array<number | string>, name: string) => [
                    formatMoney(String(Array.isArray(value) ? value[0] : value), breakdown.currency),
                    name,
                  ]}
                  contentStyle={{
                    borderRadius: "0.5rem",
                    borderColor: "#cbd5e1",
                    fontSize: "12px",
                  }}
                />
                <Legend wrapperStyle={{ fontSize: "12px" }} />
                <ReferenceLine y={0} stroke="#64748b" strokeDasharray="4 4" />
                <Area
                  type="monotone"
                  dataKey="cumulativeSavings"
                  name="Cumulative Savings"
                  fill="#d1fae5"
                  stroke="#047857"
                  strokeWidth={2}
                />
                <Line
                  type="monotone"
                  dataKey="cumulativeSpend"
                  name="Cumulative Spend"
                  stroke="#4338ca"
                  strokeWidth={2}
                  dot={false}
                />
                <Line
                  type="monotone"
                  dataKey="netRoi"
                  name="Net Cumulative ROI"
                  stroke="#0f172a"
                  strokeWidth={2.5}
                  dot={false}
                />
              </ComposedChart>
            </ResponsiveContainer>
          </div>
          <figcaption className="mt-2 text-xs text-slate-600">
            Exact decimal values from the backend amortization schedule. Switch to{" "}
            <strong>Accessible Table</strong> for full keyboard-navigable month-by-month figures.
          </figcaption>
        </figure>
      ) : (
        <div
          tabIndex={0}
          role="region"
          aria-label="Monthly amortization and cumulative ROI schedule"
          className="mt-4 max-h-72 overflow-auto rounded-lg border border-slate-200"
        >
          <table className="w-full border-collapse text-left text-xs">
            <caption className="sr-only">
              Monthly amortization and cumulative ROI schedule
            </caption>
            <thead className="sticky top-0 bg-slate-100 text-slate-800">
              <tr>
                <th scope="col" className="px-3 py-2 font-semibold">
                  Month
                </th>
                <th scope="col" className="px-3 py-2 text-right font-semibold">
                  Monthly Cost
                </th>
                <th scope="col" className="px-3 py-2 text-right font-semibold">
                  Cumulative Spend
                </th>
                <th scope="col" className="px-3 py-2 text-right font-semibold">
                  Cumulative Savings
                </th>
                <th scope="col" className="px-3 py-2 text-right font-semibold">
                  Net ROI
                </th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-200 font-mono">
              {breakdown.amortization_schedule.map((row) => (
                <tr key={row.month} className="hover:bg-slate-50">
                  <th scope="row" className="px-3 py-1.5 font-medium text-slate-900">
                    Month {row.month}
                  </th>
                  <td className="px-3 py-1.5 text-right text-slate-800">
                    {formatMoney(row.monthly_amortized_cost, breakdown.currency)}
                  </td>
                  <td className="px-3 py-1.5 text-right text-slate-800">
                    {formatMoney(row.cumulative_spend, breakdown.currency)}
                  </td>
                  <td className="px-3 py-1.5 text-right text-emerald-800">
                    {formatMoney(row.cumulative_gross_savings, breakdown.currency)}
                  </td>
                  <td
                    className={`px-3 py-1.5 text-right font-semibold ${
                      row.net_cumulative_roi.startsWith("-")
                        ? "text-rose-800"
                        : "text-emerald-900"
                    }`}
                  >
                    {formatMoney(row.net_cumulative_roi, breakdown.currency)}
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
