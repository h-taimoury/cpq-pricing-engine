package com.cpq.pdf;

import com.cpq.pricing.PricingModels.AmortizationPoint;
import com.cpq.pricing.PricingModels.PricingBreakdown;
import com.cpq.pricing.PricingModels.SelectedAddonLine;
import com.cpq.quote.QuoteModels.QuoteDetail;
import org.openpdf.text.Document;
import org.openpdf.text.Element;
import org.openpdf.text.Font;
import org.openpdf.text.FontFactory;
import org.openpdf.text.PageSize;
import org.openpdf.text.Paragraph;
import org.openpdf.text.Phrase;
import org.openpdf.text.pdf.PdfPCell;
import org.openpdf.text.pdf.PdfPTable;
import org.openpdf.text.pdf.PdfWriter;
import org.springframework.stereotype.Component;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

@Component
public class QuotePdfGenerator {

    private static final Color BRAND_NAVY = new Color(15, 23, 42);
    private static final Color SLATE_MUTED = new Color(71, 85, 105);
    private static final Color SURFACE_LIGHT = new Color(241, 245, 249);
    private static final Color BORDER_GRAY = new Color(203, 213, 225);
    private static final Color AMBER_BG = new Color(254, 243, 199);

    public byte[] generate(QuoteDetail quote, String tenantDisplayName) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Document document = new Document(PageSize.A4, 42, 42, 44, 44);
        try {
            PdfWriter.getInstance(document, out);
            document.open();

            Font titleFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 18, BRAND_NAVY);
            Font subtitleFont = FontFactory.getFont(FontFactory.HELVETICA, 10, SLATE_MUTED);
            Font sectionFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 11, BRAND_NAVY);
            Font headerFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 9, Color.WHITE);
            Font bodyFont = FontFactory.getFont(FontFactory.HELVETICA, 9, Color.BLACK);
            Font boldFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 9, Color.BLACK);
            Font monoFont = FontFactory.getFont(FontFactory.COURIER, 8, SLATE_MUTED);

            Paragraph title = new Paragraph(tenantDisplayName + " — Commercial Quote", titleFont);
            title.setSpacingAfter(4f);
            document.add(title);

            PricingBreakdown b = quote.breakdown();
            String checksumShort = b.ruleChecksumSha256() != null && b.ruleChecksumSha256().length() >= 12
                    ? b.ruleChecksumSha256().substring(0, 12)
                    : String.valueOf(b.ruleChecksumSha256());

            Paragraph meta = new Paragraph(
                    "Quote ID: " + quote.quoteId()
                            + "  |  Revision: v" + quote.versionNumber()
                            + "  |  Status: " + quote.status()
                            + "\nTenant: " + quote.tenantId()
                            + "  |  Rule Version: v" + b.ruleVersion() + " (" + checksumShort + ")"
                            + "  |  Issued: " + quote.createdAt().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME),
                    subtitleFont
            );
            meta.setSpacingAfter(14f);
            document.add(meta);

            PdfPTable summaryTable = new PdfPTable(new float[]{1.4f, 2.2f, 1.4f, 1.6f});
            summaryTable.setWidthPercentage(100);
            summaryTable.setSpacingAfter(14f);
            addKvPair(summaryTable, "Customer", quote.customerName(), "Currency", quote.currency(), boldFont, bodyFont);
            addKvPair(summaryTable, "Seats / Term", b.seats() + " seats / " + b.termMonths() + " mo",
                    "Applied Unit Price", b.appliedUnitPrice() + " " + quote.currency() + "/seat/mo", boldFont, bodyFont);
            addKvPair(summaryTable, "Realized Margin", b.realizedMarginPercent() + "% (floor " + b.minMarginFloorPercent() + "%)",
                    "Payback Month", b.paybackMonth() != null ? "Month " + b.paybackMonth() : "Beyond Term", boldFont, bodyFont);
            document.add(summaryTable);

            if (b.marginFloorClamped()) {
                PdfPTable banner = new PdfPTable(1);
                banner.setWidthPercentage(100);
                banner.setSpacingAfter(12f);
                PdfPCell warnCell = new PdfPCell(new Phrase(
                        "Margin Floor Guardrail Active: Requested discount (" + b.requestedDiscountTotal() + " "
                                + quote.currency() + ") was clamped to " + b.discountTotal() + " " + quote.currency()
                                + " to preserve the " + b.minMarginFloorPercent() + "% minimum gross margin.",
                        boldFont
                ));
                warnCell.setBackgroundColor(AMBER_BG);
                warnCell.setBorderColor(BORDER_GRAY);
                warnCell.setPadding(8f);
                banner.addCell(warnCell);
                document.add(banner);
            }

            Paragraph lineHeading = new Paragraph("Itemized Commercial Breakdown", sectionFont);
            lineHeading.setSpacingAfter(6f);
            document.add(lineHeading);

            PdfPTable items = new PdfPTable(new float[]{3.2f, 1.6f, 1.4f, 1.6f});
            items.setWidthPercentage(100);
            items.setSpacingAfter(14f);
            addHeaderRow(items, headerFont, "Line Item", "Basis", "Rate (" + quote.currency() + ")", "Total (" + quote.currency() + ")");

            addRow(items, bodyFont,
                    "Core Subscription (" + b.seats() + " seats x " + b.termMonths() + " months)",
                    "Volume Tier",
                    b.appliedUnitPrice(),
                    b.seatSubtotal());

            for (SelectedAddonLine addon : b.selectedAddons()) {
                addRow(items, bodyFont,
                        addon.label() + " [" + addon.code() + "]",
                        addon.pricingType(),
                        addon.unitAmount(),
                        addon.lineTotal());
            }

            addTotalRow(items, boldFont, "Gross Subtotal", b.grossSubtotal() + " " + quote.currency(), SURFACE_LIGHT);
            addTotalRow(items, bodyFont,
                    "Discounts (Term " + b.termDiscountRate() + "% + Promo " + b.promoDiscountRate() + "%)",
                    "-" + b.discountTotal() + " " + quote.currency(),
                    Color.WHITE);
            addTotalRow(items, boldFont, "Net Subtotal", b.netSubtotal() + " " + quote.currency(), SURFACE_LIGHT);
            addTotalRow(items, bodyFont, "Tax / VAT (" + b.taxRate() + "%)", b.taxTotal() + " " + quote.currency(), Color.WHITE);
            addTotalRow(items, boldFont, "Grand Total (" + quote.currency() + ")", b.grandTotal() + " " + quote.currency(), SURFACE_LIGHT);
            document.add(items);

            List<AmortizationPoint> milestones = selectMilestones(b.amortizationSchedule());
            if (!milestones.isEmpty()) {
                Paragraph roiHeading = new Paragraph("Amortization & Cumulative ROI Milestones (" + quote.currency() + ")", sectionFont);
                roiHeading.setSpacingAfter(6f);
                document.add(roiHeading);

                PdfPTable roiTable = new PdfPTable(new float[]{1.0f, 1.6f, 1.6f, 1.7f, 1.7f});
                roiTable.setWidthPercentage(100);
                roiTable.setSpacingAfter(14f);
                addHeaderRow(roiTable, headerFont, "Month", "Monthly Cost", "Cumul. Spend", "Cumul. Savings", "Net ROI");
                for (AmortizationPoint pt : milestones) {
                    addRow(roiTable, bodyFont,
                            "M" + pt.month(),
                            pt.monthlyAmortizedCost(),
                            pt.cumulativeSpend(),
                            pt.cumulativeGrossSavings(),
                            pt.netCumulativeRoi());
                }
                document.add(roiTable);
            }

            Paragraph footer = new Paragraph(
                    "Generated deterministically via Java 25 BigDecimal pricing engine & OpenPDF 4.0.0. "
                            + "Immutable Quote Group: " + quote.quoteGroupId(),
                    monoFont
            );
            footer.setSpacingBefore(8f);
            document.add(footer);

            document.close();
            return out.toByteArray();
        } catch (Exception e) {
            throw new IllegalStateException("Failed to render PDF for quote " + quote.quoteId(), e);
        } finally {
            if (document.isOpen()) {
                document.close();
            }
        }
    }

    private static List<AmortizationPoint> selectMilestones(List<AmortizationPoint> full) {
        if (full == null || full.isEmpty()) {
            return List.of();
        }
        int total = full.size();
        if (total <= 6) {
            return full;
        }
        List<AmortizationPoint> picks = new ArrayList<>();
        int step = Math.max(1, total / 6);
        for (int i = 0; i < total; i += step) {
            picks.add(full.get(i));
        }
        AmortizationPoint last = full.get(total - 1);
        if (picks.get(picks.size() - 1).month() != last.month()) {
            picks.add(last);
        }
        return picks;
    }

    private static void addKvPair(
            PdfPTable table, String k1, String v1, String k2, String v2, Font keyFont, Font valFont
    ) {
        table.addCell(styledCell(k1, keyFont, SURFACE_LIGHT, Element.ALIGN_LEFT));
        table.addCell(styledCell(v1, valFont, Color.WHITE, Element.ALIGN_LEFT));
        table.addCell(styledCell(k2, keyFont, SURFACE_LIGHT, Element.ALIGN_LEFT));
        table.addCell(styledCell(v2, valFont, Color.WHITE, Element.ALIGN_LEFT));
    }

    private static void addHeaderRow(PdfPTable table, Font font, String... headers) {
        for (int i = 0; i < headers.length; i++) {
            int align = i == 0 ? Element.ALIGN_LEFT : Element.ALIGN_RIGHT;
            table.addCell(styledCell(headers[i], font, BRAND_NAVY, align));
        }
    }

    private static void addRow(PdfPTable table, Font font, String... cols) {
        for (int i = 0; i < cols.length; i++) {
            int align = i == 0 ? Element.ALIGN_LEFT : Element.ALIGN_RIGHT;
            table.addCell(styledCell(cols[i], font, Color.WHITE, align));
        }
    }

    private static void addTotalRow(PdfPTable table, Font font, String label, String amount, Color bg) {
        PdfPCell labelCell = styledCell(label, font, bg, Element.ALIGN_RIGHT);
        labelCell.setColspan(3);
        table.addCell(labelCell);
        table.addCell(styledCell(amount, font, bg, Element.ALIGN_RIGHT));
    }

    private static PdfPCell styledCell(String text, Font font, Color bg, int align) {
        PdfPCell cell = new PdfPCell(new Phrase(text != null ? text : "", font));
        cell.setBackgroundColor(bg);
        cell.setBorderColor(BORDER_GRAY);
        cell.setHorizontalAlignment(align);
        cell.setPadding(6f);
        return cell;
    }
}
