export type Currency = "EUR" | "USD";

export type WebhookMode =
  | "OK"
  | "TRANSIENT_FAIL_TWICE"
  | "PERMANENT_FAIL"
  | "BAD_SECRET";

export type PdfStatus = "PENDING" | "PROCESSING" | "READY" | "FAILED";

export type WebhookStatus =
  | "PENDING"
  | "RETRYING"
  | "DELIVERED"
  | "DEAD_LETTER";

export interface StatusResponse {
  service: string;
  version: string;
  status: string;
  database: boolean;
  schemaTables: number;
  javaVersion: string;
}

export interface TenantSummary {
  tenant_id: string;
  display_name: string;
  currency: Currency;
  webhook_mode: WebhookMode;
  active_rule_version: number;
  active_rule_checksum_sha256: string;
}

export interface VolumeTier {
  min_qty: number;
  max_qty: number | null;
  unit_price: string;
}

export interface AddonRule {
  code: string;
  label: string;
  pricing_type: "FLAT" | "PER_SEAT";
  amount: string;
}

export interface RoiAssumptions {
  monthly_hours_saved_per_seat: string;
  hourly_rate: string;
  implementation_fee: string;
}

export interface PricingRule {
  currency: Currency;
  tax_rate: string;
  min_margin_floor: string;
  unit_cost: string;
  base_unit_price: string;
  volume_tiers: VolumeTier[];
  addons: AddonRule[];
  term_discounts: Record<string, string>;
  roi_assumptions: RoiAssumptions;
}

export interface ActiveRuleVersion {
  rule_version_id: string;
  tenant_id: string;
  version: number;
  checksum_sha256: string;
  created_at: string;
  rule: PricingRule;
}

export interface PricingRequest {
  seats: number;
  term_months: number;
  addon_codes: string[];
  promo_discount_percent: string;
}

export interface SelectedAddonLine {
  code: string;
  label: string;
  pricing_type: "FLAT" | "PER_SEAT";
  unit_amount: string;
  line_total: string;
}

export interface AmortizationPoint {
  month: number;
  monthly_amortized_cost: string;
  cumulative_spend: string;
  cumulative_gross_savings: string;
  net_cumulative_roi: string;
}

export interface PricingBreakdown {
  tenant_id: string;
  rule_version_id: string;
  rule_version: number;
  rule_checksum_sha256: string;
  currency: Currency;
  seats: number;
  term_months: number;
  applied_unit_price: string;
  seat_subtotal: string;
  selected_addons: SelectedAddonLine[];
  addons_subtotal: string;
  gross_subtotal: string;
  term_discount_rate: string;
  promo_discount_rate: string;
  requested_discount_total: string;
  discount_total: string;
  margin_floor_clamped: boolean;
  min_margin_floor_percent: string;
  realized_margin_percent: string;
  net_subtotal: string;
  tax_rate: string;
  tax_total: string;
  grand_total: string;
  payback_month: number | null;
  amortization_schedule: AmortizationPoint[];
}

export interface CreateQuoteRequest {
  customer_name: string;
  parent_quote_id: string | null;
  seats: number;
  term_months: number;
  addon_codes: string[];
  promo_discount_percent: string;
}

export interface QuoteSummary {
  quote_id: string;
  tenant_id: string;
  quote_group_id: string;
  version_number: number;
  rule_version_id: string;
  customer_name: string;
  currency: Currency;
  subtotal: string;
  discount_total: string;
  tax_total: string;
  grand_total: string;
  margin_percent: string;
  status: string;
  pdf_status: PdfStatus;
  webhook_status: WebhookStatus;
  created_at: string;
}

export interface QuoteDetail extends QuoteSummary {
  request: CreateQuoteRequest;
  breakdown: PricingBreakdown;
}

export interface CreateQuoteResponse {
  quote: QuoteDetail;
  replayed: boolean;
  httpStatus: number;
  correlationId: string | null;
}

export interface WebhookDeliveryRecord {
  delivery_id: string;
  tenant_id: string;
  quote_id: string;
  event_type: string;
  target_url: string;
  signature_header: string | null;
  status: WebhookStatus;
  attempt_count: number;
  max_attempts: number;
  last_http_status: number | null;
  last_latency_ms: number | null;
  last_error: string | null;
  next_attempt_at: string;
  delivered_at: string | null;
  created_at: string;
  payload: Record<string, unknown>;
}

export interface TenantWebhookConfig {
  tenant_id: string;
  webhook_mode: WebhookMode;
  webhook_url: string;
}

export interface ProblemDetailError {
  type?: string;
  title?: string;
  status?: number;
  detail?: string;
  errors?: string[];
  correlation_id?: string;
}
