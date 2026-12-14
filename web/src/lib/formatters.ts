import type { Currency } from "../types/api";

export function formatMoney(decimalString: string, currency: Currency): string {
  const cleaned = decimalString.trim();
  const match = /^(-)?(\d+)(?:\.(\d+))?$/.exec(cleaned);
  if (!match) {
    return `${currency} ${decimalString}`;
  }
  const sign = match[1] ?? "";
  const whole = match[2].replace(/\B(?=(\d{3})+(?!\d))/g, ",");
  const fraction = (match[3] ?? "00").padEnd(2, "0").slice(0, 2);
  const symbol = currency === "EUR" ? "€" : "$";
  return `${sign}${symbol}${whole}.${fraction}`;
}

export function formatRateAsPercent(decimalRate: string): string {
  const parsed = Number.parseFloat(decimalRate);
  if (!Number.isFinite(parsed)) {
    return decimalRate;
  }
  return `${(parsed * 100).toFixed(2)}%`;
}

export function formatPercentString(percentString: string): string {
  const parsed = Number.parseFloat(percentString);
  if (!Number.isFinite(parsed)) {
    return `${percentString}%`;
  }
  return `${parsed.toFixed(2)}%`;
}

export function shortUuid(id: string): string {
  return id.length >= 8 ? id.slice(0, 8) : id;
}

export function formatTimestamp(isoString: string | null): string {
  if (!isoString) {
    return "—";
  }
  const date = new Date(isoString);
  if (Number.isNaN(date.getTime())) {
    return isoString;
  }
  return date.toLocaleString(undefined, {
    month: "short",
    day: "2-digit",
    hour: "2-digit",
    minute: "2-digit",
    second: "2-digit",
  });
}

export function generateIdempotencyKey(prefix = "cpq"): string {
  if (typeof crypto !== "undefined" && typeof crypto.randomUUID === "function") {
    return `${prefix}-${crypto.randomUUID()}`;
  }
  return `${prefix}-${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 10)}`;
}

export function toPromoRateDecimal(percentWhole: number): string {
  const clamped = Math.min(50, Math.max(0, Number.isFinite(percentWhole) ? percentWhole : 0));
  return (clamped / 100).toFixed(2);
}
