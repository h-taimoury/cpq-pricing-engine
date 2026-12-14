import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";

async function assertWcag22AA(page: Page, contextLabel: string) {
  const results = await new AxeBuilder({ page })
    .withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa"])
    .analyze();

  const seriousOrCritical = results.violations.filter(
    (v) => v.impact === "critical" || v.impact === "serious",
  );
  expect(
    seriousOrCritical,
    `WCAG 2.2 AA violations on ${contextLabel}: ${JSON.stringify(seriousOrCritical, null, 2)}`,
  ).toEqual([]);
}

test.describe("CPQ Pricing & Quote Engine E2E + WCAG 2.2 AA", () => {
  test.afterAll(async ({ request, baseURL }) => {
    await request.patch(`${baseURL}/api/v1/tenants/webhook-mode`, {
      headers: { "X-Tenant-Id": "acme-cloud" },
      data: { webhook_mode: "OK" },
    });
  });

  test("1. Landing state, Margin Floor Clamp, ROI Table toggle, and WCAG 2.2 AA audit", async ({
    page,
  }) => {
    await page.goto("/");

    await expect(
      page.getByRole("heading", { name: "CPQ Pricing & Quote Engine" }),
    ).toBeVisible();
    await expect(page.getByText("API Healthy")).toBeVisible();
    await expect(page.getByText("Grand Total (incl. tax)")).toBeVisible();

    await page.getByRole("button", { name: /3\. Margin Floor Clamp/i }).click();
    await expect(page.getByText("Margin Floor Guardrail Active:")).toBeVisible();

    await page.getByRole("button", { name: "Accessible Table" }).click();
    await expect(page.getByRole("rowheader", { name: "Month 1", exact: true })).toBeVisible();

    await assertWcag22AA(page, "Configurator Tab (Accessible Table)");

    await page.getByRole("button", { name: "Chart" }).click();
    await assertWcag22AA(page, "Configurator Tab (Recharts)");
  });

  test("2. Idempotent quote creation, 200 replay, 409 conflict, PDF download, and v2 revision", async ({
    page,
  }) => {
    const uniqueCustomer = `Playwright AG ${Date.now()}`;
    await page.goto("/");
    await expect(page.getByText("API Healthy")).toBeVisible();

    await page.getByLabel("Customer / Account Name").fill(uniqueCustomer);
    await page.getByLabel(/Seats \/ Units/i).fill("40");

    await page.getByRole("button", { name: /Finalize Immutable Quote/i }).click();
    await expect(page.getByText(/HTTP 201 Created · Quote v1 Finalized/i)).toBeVisible();

    await page.getByRole("button", { name: /Replay Key \(200\)/i }).click();
    await expect(page.getByText(/HTTP 200 OK · Idempotency Replayed/i)).toBeVisible();

    await page.getByRole("button", { name: /Test 409 Conflict/i }).click();
    await expect(page.getByText(/HTTP 409 — Idempotency Conflict/i)).toBeVisible();

    const quoteRow = page.locator("tbody tr", { hasText: uniqueCustomer }).first();
    await expect(quoteRow).toBeVisible();
    await expect(quoteRow.getByText("v1", { exact: true })).toBeVisible();

    const [download] = await Promise.all([
      page.waitForEvent("download"),
      quoteRow.getByRole("button", { name: "PDF" }).click(),
    ]);
    expect(download.suggestedFilename()).toMatch(/^quote-.*-v1\.pdf$/);

    await quoteRow.getByRole("button", { name: "Revise" }).click();
    await expect(page.getByText(/Creating immutable revision/i)).toBeVisible();
    await page.getByLabel(/Seats \/ Units/i).fill("60");
    await page.getByRole("button", { name: /Finalize Revision v2/i }).click();
    await expect(page.getByText(/HTTP 201 Created · Quote v2 Finalized/i)).toBeVisible();

    await expect(page.locator("tbody tr", { hasText: uniqueCustomer })).toHaveCount(2);
  });

  test("3. Multi-tenant isolation and Tenant Rules JSON inspector WCAG 2.2 AA audit", async ({
    page,
  }) => {
    await page.goto("/");
    await expect(page.getByText("API Healthy")).toBeVisible();

    await page.getByLabel("Tenant").selectOption("apex-logistics");
    await expect(page.getByText(/\$[\d,]+\.\d{2}/).first()).toBeVisible();

    await page.getByRole("tab", { name: "Tenant Rules" }).click();
    await expect(page.getByRole("heading", { name: "Active Rule Version" })).toBeVisible();
    await expect(page.getByLabel("Tenant Pricing Rule JSON Schema")).toContainText('"USD"');

    await assertWcag22AA(page, "Tenant Rules Tab");
  });

  test("4. Webhook Delivery Inspector: DEAD_LETTER simulation, HMAC signature readout, and Replay", async ({
    page,
  }) => {
    const dlCustomer = `DeadLetter GmbH ${Date.now()}`;
    await page.goto("/");
    await expect(page.getByText("API Healthy")).toBeVisible();

    await page.getByRole("tab", { name: "Webhook Inspector" }).click();
    await expect(page.getByRole("heading", { name: "Built-In Mock CRM Receiver Mode" })).toBeVisible();

    await assertWcag22AA(page, "Webhook Inspector Tab");

    await Promise.all([
      page.waitForResponse(
        (res) =>
          res.url().includes("/api/v1/tenants/webhook-mode") &&
          res.request().method() === "PATCH" &&
          res.status() === 200,
      ),
      page.getByLabel(/503 Permanent → Dead Letter/i).check(),
    ]);
    await expect(page.getByLabel(/503 Permanent → Dead Letter/i)).toBeChecked();

    await page.getByRole("tab", { name: "Configurator" }).click();
    await page.getByLabel("Customer / Account Name").fill(dlCustomer);
    await page.getByRole("button", { name: /Finalize Immutable Quote/i }).click();
    await expect(page.getByText(/HTTP 201 Created · Quote v1 Finalized/i)).toBeVisible();

    const quoteRow = page.locator("tbody tr", { hasText: dlCustomer }).first();
    await quoteRow.getByRole("button", { name: "Webhook" }).click();

    const deliveryCard = page.locator("article").first();
    await expect(deliveryCard.getByText("DEAD_LETTER", { exact: true })).toBeVisible({
      timeout: 20_000,
    });
    await expect(deliveryCard.getByText(/X-CPQ-Signature:/)).toBeVisible();

    await Promise.all([
      page.waitForResponse(
        (res) =>
          res.url().includes("/api/v1/tenants/webhook-mode") &&
          res.request().method() === "PATCH" &&
          res.status() === 200,
      ),
      page.getByLabel(/200 OK \(Immediate Accept\)/i).check(),
    ]);
    await expect(page.getByLabel(/200 OK \(Immediate Accept\)/i)).toBeChecked();

    await deliveryCard.getByRole("button", { name: "Replay" }).click();
    await expect(deliveryCard.getByText("DELIVERED", { exact: true })).toBeVisible({
      timeout: 15_000,
    });
  });
});
