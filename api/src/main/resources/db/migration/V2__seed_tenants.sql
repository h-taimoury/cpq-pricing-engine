-- Seed 3 distinct B2B tenants and their immutable v1 active pricing rule configurations

INSERT INTO tenants (tenant_id, display_name, currency, webhook_url, webhook_secret, webhook_mode)
VALUES
    ('acme-cloud', 'Acme Cloud Infrastructure GmbH', 'EUR', 'http://127.0.0.1:8080/internal/mock-crm', 'whsec_acme_cloud_demo_2026', 'OK'),
    ('nordic-medtech', 'Nordic MedTech Diagnostics AB', 'EUR', 'http://127.0.0.1:8080/internal/mock-crm', 'whsec_nordic_medtech_demo_2026', 'TRANSIENT_FAIL_TWICE'),
    ('apex-logistics', 'Apex Freight & Supply Chain Inc.', 'USD', 'http://127.0.0.1:8080/internal/mock-crm', 'whsec_apex_logistics_demo_2026', 'OK')
ON CONFLICT (tenant_id) DO NOTHING;

WITH seed_rules(id, tenant_id, rule_json) AS (
    VALUES
        (
            '11111111-1111-1111-1111-111111111101'::uuid,
            'acme-cloud',
            '{
              "currency": "EUR",
              "tax_rate": "0.19",
              "min_margin_floor": "0.28",
              "unit_cost": "45.00",
              "base_unit_price": "120.00",
              "volume_tiers": [
                {"min_qty": 1, "max_qty": 24, "unit_price": "120.00"},
                {"min_qty": 25, "max_qty": 99, "unit_price": "102.00"},
                {"min_qty": 100, "max_qty": null, "unit_price": "85.00"}
              ],
              "addons": [
                {"code": "DEDICATED_VPC", "label": "Dedicated EU Sovereign VPC", "pricing_type": "FLAT", "amount": "1500.00"},
                {"code": "SSO_SAML", "label": "Enterprise SAML/OIDC SSO", "pricing_type": "PER_SEAT", "amount": "8.00"},
                {"code": "PREMIUM_24X7", "label": "24/7 SRE Incident Response", "pricing_type": "PER_SEAT", "amount": "15.00"}
              ],
              "term_discounts": {
                "12": "0.00",
                "24": "0.08",
                "36": "0.15"
              },
              "roi_assumptions": {
                "monthly_hours_saved_per_seat": "6.50",
                "hourly_rate": "85.00",
                "implementation_fee": "2500.00"
              }
            }'::jsonb
        ),
        (
            '22222222-2222-2222-2222-222222222201'::uuid,
            'nordic-medtech',
            '{
              "currency": "EUR",
              "tax_rate": "0.25",
              "min_margin_floor": "0.35",
              "unit_cost": "180.00",
              "base_unit_price": "420.00",
              "volume_tiers": [
                {"min_qty": 1, "max_qty": 9, "unit_price": "420.00"},
                {"min_qty": 10, "max_qty": 49, "unit_price": "375.00"},
                {"min_qty": 50, "max_qty": null, "unit_price": "330.00"}
              ],
              "addons": [
                {"code": "EU_MDR_AUDIT", "label": "EU MDR & ISO 13485 Compliance Pack", "pricing_type": "FLAT", "amount": "4500.00"},
                {"code": "HARDWARE_ONSITE_SLA", "label": "4-Hour Onsite Calibration SLA", "pricing_type": "PER_SEAT", "amount": "45.00"},
                {"code": "HL7_FHIR_BRIDGE", "label": "Hospital HL7/FHIR Gateway", "pricing_type": "FLAT", "amount": "2200.00"}
              ],
              "term_discounts": {
                "12": "0.00",
                "24": "0.05",
                "36": "0.12"
              },
              "roi_assumptions": {
                "monthly_hours_saved_per_seat": "14.00",
                "hourly_rate": "110.00",
                "implementation_fee": "6000.00"
              }
            }'::jsonb
        ),
        (
            '33333333-3333-3333-3333-333333333301'::uuid,
            'apex-logistics',
            '{
              "currency": "USD",
              "tax_rate": "0.0825",
              "min_margin_floor": "0.22",
              "unit_cost": "28.00",
              "base_unit_price": "75.00",
              "volume_tiers": [
                {"min_qty": 1, "max_qty": 49, "unit_price": "75.00"},
                {"min_qty": 50, "max_qty": 199, "unit_price": "62.00"},
                {"min_qty": 200, "max_qty": null, "unit_price": "49.00"}
              ],
              "addons": [
                {"code": "CUSTOMS_EDI", "label": "Automated Customs & EDI Filing", "pricing_type": "FLAT", "amount": "1800.00"},
                {"code": "COLD_CHAIN_TELEMETRY", "label": "IoT Cold-Chain Sensor Stream", "pricing_type": "PER_SEAT", "amount": "12.50"},
                {"code": "ERP_SAP_CONNECTOR", "label": "SAP S/4HANA Real-Time Sync", "pricing_type": "FLAT", "amount": "3200.00"}
              ],
              "term_discounts": {
                "12": "0.00",
                "24": "0.10",
                "36": "0.18"
              },
              "roi_assumptions": {
                "monthly_hours_saved_per_seat": "8.00",
                "hourly_rate": "72.00",
                "implementation_fee": "3000.00"
              }
            }'::jsonb
        )
)
INSERT INTO pricing_rule_versions (id, tenant_id, version, rule_json, checksum_sha256, is_active)
SELECT
    id,
    tenant_id,
    1,
    rule_json,
    encode(sha256(convert_to(rule_json::text, 'UTF8')), 'hex'),
    TRUE
FROM seed_rules
ON CONFLICT (tenant_id, version) DO NOTHING;
