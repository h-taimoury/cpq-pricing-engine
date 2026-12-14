#!/usr/bin/env bash
set -euo pipefail

BASE_URL="${1:-http://localhost:3001}"

echo "==> Running CPQ smoke verification against ${BASE_URL}"

echo "1. Checking /actuator/health..."
curl -sf "${BASE_URL}/actuator/health" | grep -q '"status":"UP"'
echo "   OK: Actuator UP"

echo "2. Checking /api/v1/status (v1.0.0 + 6 schema tables)..."
STATUS_JSON=$(curl -sf "${BASE_URL}/api/v1/status")
echo "${STATUS_JSON}" | grep -q '"version":"1.0.0"'
echo "${STATUS_JSON}" | grep -q '"schemaTables":6'
echo "   OK: ${STATUS_JSON}"

echo "3. Checking /api/v1/tenants (3 seeded B2B tenants)..."
TENANT_COUNT=$(curl -sf "${BASE_URL}/api/v1/tenants" | python3 -c 'import sys, json; print(len(json.load(sys.stdin)))')
if [ "${TENANT_COUNT}" -lt 3 ]; then
  echo "   FAIL: Expected >= 3 tenants, got ${TENANT_COUNT}" >&2
  exit 1
fi
echo "   OK: ${TENANT_COUNT} tenants active"

echo "4. Checking deterministic BigDecimal /api/v1/pricing/preview..."
PREVIEW_JSON=$(curl -sf -X POST "${BASE_URL}/api/v1/pricing/preview" \
  -H "Content-Type: application/json" \
  -H "X-Tenant-Id: acme-cloud" \
  -d '{"seats":50,"term_months":24,"addon_codes":[],"promo_discount_percent":"0.05"}')
echo "${PREVIEW_JSON}" | python3 -c 'import sys, json; d = json.load(sys.stdin); assert isinstance(d["grand_total"], str), "grand_total must be string"; print("   OK: grand_total=" + d["grand_total"] + " " + d["currency"])'

echo "5. Checking OpenAPI v3 & Prometheus metrics..."
test "$(curl -s -o /dev/null -w "%{http_code}" "${BASE_URL}/v3/api-docs")" -eq 200
curl -sf "${BASE_URL}/actuator/prometheus" | grep -q "cpq_rate_limit_rejected_total"
echo "   OK: OpenAPI + Prometheus healthy"

echo "==> All CPQ smoke checks passed."
