import { describe, expect, it } from "vitest";
import {
  formatMoney,
  formatRateAsPercent,
  shortUuid,
  toPromoRateDecimal,
} from "../formatters";
import { parseCpqSignatureHeader } from "../hmac";

describe("formatters", () => {
  it("formats fixed-scale BigDecimal strings without floating-point drift", () => {
    expect(formatMoney("14280.50", "EUR")).toBe("€14,280.50");
    expect(formatMoney("-1234567.89", "USD")).toBe("-$1,234,567.89");
    expect(formatMoney("99", "EUR")).toBe("€99.00");
  });

  it("formats decimal rates and clamps promo discount rates to 0.00..0.50", () => {
    expect(formatRateAsPercent("0.19")).toBe("19.00%");
    expect(formatRateAsPercent("0.0825")).toBe("8.25%");
    expect(toPromoRateDecimal(15)).toBe("0.15");
    expect(toPromoRateDecimal(80)).toBe("0.50");
    expect(toPromoRateDecimal(-5)).toBe("0.00");
    expect(shortUuid("12345678-aaaa-bbbb-cccc-1234567890ab")).toBe("12345678");
  });
});

describe("parseCpqSignatureHeader", () => {
  it("parses well-formed X-CPQ-Signature headers with epoch and 64-hex v1 HMAC", () => {
    const digest = "a".repeat(64);
    const parsed = parseCpqSignatureHeader(`t=1765480000,v1=${digest}`);
    expect(parsed.wellFormed).toBe(true);
    expect(parsed.timestamp).toBe("1765480000");
    expect(parsed.timestampIso).toBe(new Date(1765480000 * 1000).toISOString());
    expect(parsed.digestV1).toBe(digest);
    expect(parsed.digestShort).toBe("aaaaaaaaaaaa…aaaaaaaa");
  });

  it("flags null or malformed signatures cleanly", () => {
    expect(parseCpqSignatureHeader(null).wellFormed).toBe(false);
    expect(parseCpqSignatureHeader("t=notanumber,v1=short").wellFormed).toBe(false);
  });
});
