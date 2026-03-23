package com.transacsim.reports;

import com.itextpdf.kernel.colors.ColorConstants;
import com.itextpdf.kernel.colors.DeviceRgb;
import com.itextpdf.kernel.font.PdfFont;
import com.itextpdf.kernel.font.PdfFontFactory;
import com.itextpdf.kernel.geom.PageSize;
import com.itextpdf.kernel.pdf.*;
import com.itextpdf.kernel.pdf.canvas.draw.SolidLine;
import com.itextpdf.layout.Document;
import com.itextpdf.layout.borders.SolidBorder;
import com.itextpdf.layout.element.*;
import com.itextpdf.layout.properties.*;
import com.itextpdf.io.font.constants.StandardFonts;
import com.transacsim.model.ValidationCase;
import com.transacsim.validator.RegressionRunner;
import com.transacsim.validator.ValidationEngine;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.File;
import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * Generates professional PDF reports for:
 * - Single validation case results
 * - Full regression suite reports (with full request/response messaging per case)
 */
public class PDFReportExporter {

    private static final Logger log = LogManager.getLogger(PDFReportExporter.class);
    private static final DateTimeFormatter DT_FMT  = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    // ── Color palette ────────────────────────────────────────
    private static final DeviceRgb C_HEADER    = new DeviceRgb(22, 27, 40);
    private static final DeviceRgb C_ACCENT    = new DeviceRgb(82, 193, 255);
    private static final DeviceRgb C_SUCCESS   = new DeviceRgb(56, 195, 110);
    private static final DeviceRgb C_FAIL      = new DeviceRgb(250, 70,  70);
    private static final DeviceRgb C_WARNING   = new DeviceRgb(255, 193, 7);
    private static final DeviceRgb C_PENDING   = new DeviceRgb(160, 165, 175);
    private static final DeviceRgb C_ROW_ALT   = new DeviceRgb(245, 246, 249);
    private static final DeviceRgb C_TABLE_HDR = new DeviceRgb(32, 36, 50);
    private static final DeviceRgb C_TEXT_GRAY = new DeviceRgb(100, 108, 120);
    private static final DeviceRgb C_CODE_BG   = new DeviceRgb(24, 26, 32);
    private static final DeviceRgb C_CODE_FG   = new DeviceRgb(190, 200, 215);
    private static final DeviceRgb C_REQ_BAR   = new DeviceRgb(30, 100, 180);
    private static final DeviceRgb C_RESP_BAR  = new DeviceRgb(20, 140, 80);
    private static final DeviceRgb C_FAIL_BAR  = new DeviceRgb(180, 30,  30);
    private static final DeviceRgb C_PASS_BG   = new DeviceRgb(235, 250, 240);
    private static final DeviceRgb C_FAIL_BG   = new DeviceRgb(255, 240, 240);
    private static final DeviceRgb C_MISM_HDR  = new DeviceRgb(60, 15, 15);
    private static final DeviceRgb C_MISM_BG   = new DeviceRgb(255, 248, 248);
    private static final DeviceRgb C_MISM_BDR  = new DeviceRgb(255, 200, 200);
    private static final DeviceRgb C_WHITE      = new DeviceRgb(255, 255, 255);

    // ════════════════════════════════════════════════════════
    //  PUBLIC API
    // ════════════════════════════════════════════════════════

    /**
     * Export a full regression report to PDF.
     * Each test case now includes its outgoing request and received response.
     */
    public File exportRegressionReport(RegressionRunner.RegressionReport report,
                                        String outputPath) throws IOException {
        File file = new File(outputPath);
        file.getParentFile().mkdirs();

        try (PdfWriter writer = new PdfWriter(file);
             PdfDocument pdf  = new PdfDocument(writer);
             Document doc     = new Document(pdf, PageSize.A4)) {

            doc.setMargins(36, 36, 36, 36);
            PdfFont regular = font(StandardFonts.HELVETICA);
            PdfFont bold    = font(StandardFonts.HELVETICA_BOLD);
            PdfFont mono    = font(StandardFonts.COURIER);

            // ── Cover ──────────────────────────────────────
            addCoverHeader(doc, bold, regular,
                "REGRESSION TEST REPORT",
                "TransacSim — Financial Transaction Simulator");
            addSummaryCards(doc, bold, regular, report);

            // ── Results summary table ───────────────────────
            doc.add(new AreaBreak(AreaBreakType.NEXT_PAGE));
            doc.add(sectionTitle(bold, "Resumen de Casos de Prueba"));
            addResultsSummaryTable(doc, bold, regular, mono, report.results());

            // ── Per-case detail pages ───────────────────────
            // Every case gets its own section with request + response
            doc.add(new AreaBreak(AreaBreakType.NEXT_PAGE));
            doc.add(sectionTitle(bold, "Detalle por Caso de Prueba"));

            for (int idx = 0; idx < report.results().size(); idx++) {
                ValidationEngine.ValidationCaseResult r = report.results().get(idx);
                addCaseDetailBlock(doc, bold, regular, mono, r, idx + 1);

                // Page break between cases (not after the last one)
                if (idx < report.results().size() - 1) {
                    doc.add(new AreaBreak(AreaBreakType.NEXT_PAGE));
                }
            }

            addPageFooters(pdf, regular);
            log.info("Regression PDF exported: {}", outputPath);
        }
        return file;
    }

    /**
     * Export a single validation case result to PDF.
     */
    public File exportValidationCase(ValidationEngine.ValidationCaseResult result,
                                      String outputPath) throws IOException {
        File file = new File(outputPath);
        file.getParentFile().mkdirs();

        try (PdfWriter writer = new PdfWriter(file);
             PdfDocument pdf  = new PdfDocument(writer);
             Document doc     = new Document(pdf, PageSize.A4)) {

            doc.setMargins(36, 36, 36, 36);
            PdfFont regular = font(StandardFonts.HELVETICA);
            PdfFont bold    = font(StandardFonts.HELVETICA_BOLD);
            PdfFont mono    = font(StandardFonts.COURIER);

            addCoverHeader(doc, bold, regular,
                "VALIDATION CASE REPORT",
                "Case: " + result.validationCase().getName());

            addCaseDetailBlock(doc, bold, regular, mono, result, 1);
            addPageFooters(pdf, regular);
        }
        return file;
    }

    // ════════════════════════════════════════════════════════
    //  CASE DETAIL BLOCK  (the key new method)
    // ════════════════════════════════════════════════════════

    /**
     * Renders a complete block for one test case:
     *   1. Case header with status badge, name, time
     *   2. Request payload (outgoing message)
     *   3. Response payload (received message)
     *   4. Field mismatch table (if FAIL/ERROR)
     */
    private void addCaseDetailBlock(Document doc, PdfFont bold, PdfFont regular,
                                     PdfFont mono,
                                     ValidationEngine.ValidationCaseResult r, int caseNumber) {
        ValidationCase vc = r.validationCase();

        // ── Case header bar ─────────────────────────────────
        String statusLabel = switch (r.result()) {
            case PASS    -> "✓  PASS";
            case FAIL    -> "✗  FAIL";
            case ERROR   -> "!  ERROR";
            default      -> "○  PENDING";
        };
        DeviceRgb statusColor = switch (r.result()) {
            case PASS  -> C_SUCCESS;
            case FAIL  -> C_FAIL;
            case ERROR -> C_WARNING;
            default    -> C_PENDING;
        };
        DeviceRgb caseBg = r.isPassed() ? C_PASS_BG : C_FAIL_BG;

        Table caseHeader = new Table(new float[]{30f, 310f, 80f, 80f}).useAllAvailableWidth();

        // Case number badge
        caseHeader.addCell(new Cell()
            .setBackgroundColor(C_TABLE_HDR).setBorder(null)
            .setPadding(8).setVerticalAlignment(VerticalAlignment.MIDDLE)
            .add(new Paragraph("#" + caseNumber)
                .setFont(bold).setFontSize(11).setFontColor(C_ACCENT)
                .setTextAlignment(TextAlignment.CENTER).setMargin(0)));

        // Case name + description
        Cell nameCell = new Cell().setBackgroundColor(C_HEADER).setBorder(null).setPadding(8);
        nameCell.add(new Paragraph(vc.getName())
            .setFont(bold).setFontSize(11).setFontColor(ColorConstants.WHITE).setMargin(0));
        if (vc.getDescription() != null && !vc.getDescription().isBlank()) {
            nameCell.add(new Paragraph(vc.getDescription())
                .setFont(regular).setFontSize(8).setFontColor(C_TEXT_GRAY).setMarginTop(2).setMarginBottom(0));
        }
        caseHeader.addCell(nameCell);

        // Response time
        caseHeader.addCell(new Cell()
            .setBackgroundColor(C_TABLE_HDR).setBorder(null)
            .setPadding(8).setVerticalAlignment(VerticalAlignment.MIDDLE)
            .add(new Paragraph(r.responseTimeMs() + " ms")
                .setFont(regular).setFontSize(9).setFontColor(C_TEXT_GRAY)
                .setTextAlignment(TextAlignment.CENTER).setMargin(0)));

        // Status badge
        caseHeader.addCell(new Cell()
            .setBackgroundColor(statusColor).setBorder(null)
            .setPadding(8).setVerticalAlignment(VerticalAlignment.MIDDLE)
            .add(new Paragraph(statusLabel)
                .setFont(bold).setFontSize(10).setFontColor(ColorConstants.WHITE)
                .setTextAlignment(TextAlignment.CENTER).setMargin(0)));

        doc.add(caseHeader);

        // ── Error message (if any) ──────────────────────────
        if (r.isError() && r.errorMessage() != null) {
            doc.add(new Paragraph("Error: " + r.errorMessage())
                .setFont(regular).setFontSize(9).setFontColor(C_WARNING)
                .setBackgroundColor(new DeviceRgb(40, 30, 10))
                .setBorder(new SolidBorder(C_WARNING, 0.5f))
                .setPadding(7).setMarginBottom(6));
        }

        // ── REQUEST payload ─────────────────────────────────
        addMessageBlock(doc, bold, mono,
            "▶  MENSAJE ENVIADO (Request)",
            r.requestPayload(),
            C_REQ_BAR,
            new DeviceRgb(18, 26, 40),
            r.requestPayload() == null ? "(sin datos de request)" : null);

        // ── RESPONSE payload ────────────────────────────────
        addMessageBlock(doc, bold, mono,
            "◀  MENSAJE RECIBIDO (Response)",
            r.responsePayload(),
            C_RESP_BAR,
            new DeviceRgb(16, 28, 22),
            r.responsePayload() == null ? "(sin respuesta — timeout o error de red)" : null);

        // ── Field mismatch table (FAIL cases only) ──────────
        if (!r.mismatches().isEmpty()) {
            doc.add(new Paragraph("Campos con Discrepancia")
                .setFont(bold).setFontSize(10).setFontColor(C_FAIL)
                .setMarginTop(10).setMarginBottom(4));

            Table mismatchTable = new Table(new float[]{55f, 115f, 120f, 120f, 90f})
                .useAllAvailableWidth();

            for (String h : new String[]{"Campo", "Nombre del Campo", "Valor Esperado", "Valor Recibido", "Estado"}) {
                mismatchTable.addHeaderCell(new Cell()
                    .setBackgroundColor(C_MISM_HDR).setBorder(null).setPadding(6)
                    .add(new Paragraph(h).setFont(bold).setFontSize(8)
                        .setFontColor(ColorConstants.WHITE).setMargin(0)));
            }

            for (ValidationCase.FieldMismatch m : r.mismatches()) {
                boolean matched = m.expected().equals(m.actual());
                String matchLabel = matched ? "✓ Match" : "✗ Diff";
                DeviceRgb matchColor = matched ? C_SUCCESS : C_FAIL;

                for (Object val : new Object[]{m.field(), m.fieldName(), m.expected(), m.actual(), matchLabel}) {
                    boolean isStatus = val == matchLabel;
                    mismatchTable.addCell(new Cell()
                        .setBackgroundColor(C_MISM_BG)
                        .setBorder(new SolidBorder(C_MISM_BDR, 0.5f))
                        .setPadding(5)
                        .add(new Paragraph(String.valueOf(val))
                            .setFont(isStatus ? bold : mono).setFontSize(8)
                            .setFontColor(isStatus ? matchColor : C_FAIL).setMargin(0)));
                }
            }
            doc.add(mismatchTable);
        }

        // Separator between cases
        doc.add(new Paragraph(" ").setFontSize(4));
    }

    /**
     * Renders a labeled message block (request or response) with monospaced content.
     */
    private void addMessageBlock(Document doc, PdfFont bold, PdfFont mono,
                                  String label, String payload,
                                  DeviceRgb barColor, DeviceRgb bgColor,
                                  String emptyText) {
        // Label bar
        Table labelBar = new Table(new float[]{5f, 495f}).useAllAvailableWidth();
        labelBar.setMarginTop(8);
        labelBar.addCell(new Cell().setHeight(20).setBackgroundColor(barColor).setBorder(null));
        labelBar.addCell(new Cell().setBackgroundColor(new DeviceRgb(30, 34, 46)).setBorder(null)
            .setPadding(4).setPaddingLeft(10)
            .add(new Paragraph(label).setFont(bold).setFontSize(9)
                .setFontColor(ColorConstants.WHITE).setMargin(0)));
        doc.add(labelBar);

        // Content block
        String content = (payload != null && !payload.isBlank())
            ? formatPayload(payload)
            : (emptyText != null ? emptyText : "(vacío)");

        Div block = new Div()
            .setBackgroundColor(bgColor)
            .setBorder(new SolidBorder(barColor, 1f))
            .setPadding(10).setMarginBottom(2);
        block.add(new Paragraph(content)
            .setFont(mono).setFontSize(8).setFontColor(C_CODE_FG)
            .setMargin(0).setKeepTogether(false));
        doc.add(block);
    }

    /**
     * Formats a raw payload string for display:
     * - Replaces non-printable separators (FS, GS, RS) with visible markers
     * - Wraps long strings at 100 chars
     */
    private String formatPayload(String raw) {
        if (raw == null) return "";
        String visible = raw
            .replace("\u001C", " [FS] ")
            .replace("\u001D", " [GS] ")
            .replace("\u001E", " [RS] ")
            .replace("\u001F", " [US] ")
            .replace("\u0002", "[STX] ")
            .replace("\u0003", " [ETX]");

        // Wrap at 100 chars
        StringBuilder sb = new StringBuilder();
        int len = visible.length();
        for (int i = 0; i < len; i += 100) {
            sb.append(visible, i, Math.min(i + 100, len));
            if (i + 100 < len) sb.append("\n");
        }
        return sb.toString();
    }

    // ════════════════════════════════════════════════════════
    //  SUMMARY TABLE (page 2 overview)
    // ════════════════════════════════════════════════════════

    private void addResultsSummaryTable(Document doc, PdfFont bold, PdfFont regular,
                                         PdfFont mono,
                                         List<ValidationEngine.ValidationCaseResult> results) {
        Table table = new Table(new float[]{20f, 160f, 55f, 55f, 45f, 90f, 75f})
            .useAllAvailableWidth().setMarginBottom(16);

        for (String h : new String[]{"#", "Nombre del Caso", "Estado", "Tiempo", "Diffs", "Error", "Protocolo"}) {
            table.addHeaderCell(new Cell()
                .setBackgroundColor(C_TABLE_HDR).setBorder(null).setPadding(7)
                .add(new Paragraph(h).setFont(bold).setFontSize(8)
                    .setFontColor(ColorConstants.WHITE).setMargin(0)));
        }

        for (int i = 0; i < results.size(); i++) {
            ValidationEngine.ValidationCaseResult r = results.get(i);
            boolean alt = i % 2 != 0;
            DeviceRgb bg = alt ? C_ROW_ALT : C_WHITE;

            DeviceRgb resultColor = switch (r.result()) {
                case PASS  -> C_SUCCESS;
                case FAIL  -> C_FAIL;
                case ERROR -> C_WARNING;
                default    -> C_PENDING;
            };
            String resultIcon = switch (r.result()) {
                case PASS  -> "✓ PASS";
                case FAIL  -> "✗ FAIL";
                case ERROR -> "! ERROR";
                default    -> "○ PEND";
            };

            String protocol = r.validationCase().getTransaction() != null
                ? r.validationCase().getTransaction().getProtocol().name()
                : "—";

            Object[] vals = {
                i + 1,
                r.validationCase().getName(),
                resultIcon,
                r.responseTimeMs() + " ms",
                r.mismatches().size(),
                r.errorMessage() != null ? truncate(r.errorMessage(), 35) : "—",
                protocol
            };

            for (int col = 0; col < vals.length; col++) {
                boolean isResult = col == 2;
                Paragraph p = new Paragraph(String.valueOf(vals[col]))
                    .setFont(isResult ? bold : regular)
                    .setFontSize(8)
                    .setFontColor(isResult ? resultColor : new DeviceRgb(30, 32, 38))
                    .setMargin(0);
                table.addCell(new Cell()
                    .setBackgroundColor(bg)
                    .setBorder(new SolidBorder(new DeviceRgb(220, 222, 230), 0.4f))
                    .setPadding(6).add(p));
            }
        }
        doc.add(table);
    }

    // ════════════════════════════════════════════════════════
    //  COVER & SUMMARY CARDS
    // ════════════════════════════════════════════════════════

    private void addCoverHeader(Document doc, PdfFont bold, PdfFont regular,
                                 String title, String subtitle) {
        Table bar = new Table(new float[]{5f, 495f}).useAllAvailableWidth();
        bar.addCell(new Cell().setHeight(70).setBackgroundColor(C_ACCENT).setBorder(null));
        bar.addCell(new Cell().setBackgroundColor(C_HEADER).setBorder(null)
            .add(new Paragraph(title).setFont(bold).setFontSize(18)
                .setFontColor(ColorConstants.WHITE).setMarginLeft(16).setMarginTop(12).setMarginBottom(4))
            .add(new Paragraph(subtitle).setFont(regular).setFontSize(10)
                .setFontColor(new DeviceRgb(170, 180, 195)).setMarginLeft(16)));
        doc.add(bar);

        doc.add(new Paragraph("Generado: " + LocalDateTime.now().format(DT_FMT)
            + "  |  TransacSim v1.0.0")
            .setFont(regular).setFontSize(9).setFontColor(C_TEXT_GRAY)
            .setMarginTop(6).setMarginBottom(16));
    }

    private void addSummaryCards(Document doc, PdfFont bold, PdfFont regular,
                                  RegressionRunner.RegressionReport report) {
        // Top row: key metrics
        Table top = new Table(6).useAllAvailableWidth().setMarginBottom(8);
        addCard(top, bold, regular, "TOTAL CASOS",    String.valueOf(report.totalCount()),    C_TEXT_GRAY);
        addCard(top, bold, regular, "PASARON",        String.valueOf(report.passCount()),     C_SUCCESS);
        addCard(top, bold, regular, "FALLARON",       String.valueOf(report.failCount()),     C_FAIL);
        addCard(top, bold, regular, "ERRORES",        String.valueOf(report.errorCount()),    C_WARNING);
        addCard(top, bold, regular, "PASS RATE",      String.format("%.1f%%", report.passRate()), C_SUCCESS);
        addCard(top, bold, regular, "DURACIÓN",       report.durationMs() / 1000 + "s",      C_TEXT_GRAY);
        doc.add(top);

        // Bottom row: timing
        Table timing = new Table(4).useAllAvailableWidth().setMarginBottom(12);
        addCard(timing, bold, regular, "AVG RESPONSE", String.format("%.0f ms", report.avgResponseMs()), C_TEXT_GRAY);
        addCard(timing, bold, regular, "MIN RESPONSE", report.minResponseMs() + " ms",  C_TEXT_GRAY);
        addCard(timing, bold, regular, "MAX RESPONSE", report.maxResponseMs() + " ms",  C_TEXT_GRAY);
        addCard(timing, bold, regular, "INICIO",       report.startTime().format(DateTimeFormatter.ofPattern("HH:mm:ss")), C_TEXT_GRAY);
        doc.add(timing);
    }

    private void addCard(Table table, PdfFont bold, PdfFont regular,
                          String label, String value, DeviceRgb color) {
        table.addCell(new Cell()
            .setBackgroundColor(new DeviceRgb(245, 246, 249))
            .setBorder(new SolidBorder(new DeviceRgb(215, 218, 225), 1))
            .setPadding(10).setTextAlignment(TextAlignment.CENTER)
            .add(new Paragraph(value).setFont(bold).setFontSize(20)
                .setFontColor(color).setMarginBottom(3).setMargin(0))
            .add(new Paragraph(label).setFont(regular).setFontSize(7)
                .setFontColor(C_TEXT_GRAY).setMargin(0)));
    }

    // ════════════════════════════════════════════════════════
    //  PAGE FOOTERS
    // ════════════════════════════════════════════════════════

    private void addPageFooters(PdfDocument pdf, PdfFont regular) {
        int pages = pdf.getNumberOfPages();
        for (int i = 1; i <= pages; i++) {
            try {
                new com.itextpdf.kernel.pdf.canvas.PdfCanvas(pdf.getPage(i))
                    .beginText()
                    .setFontAndSize(regular, 7)
                    .moveText(36, 20)
                    .showText("TransacSim v1.0.0  |  Página " + i + " de " + pages
                        + "  |  " + LocalDateTime.now().format(DT_FMT))
                    .endText()
                    .release();
            } catch (Exception ignored) {}
        }
    }

    // ════════════════════════════════════════════════════════
    //  HELPERS
    // ════════════════════════════════════════════════════════

    private Paragraph sectionTitle(PdfFont bold, String title) {
        return new Paragraph(title)
            .setFont(bold).setFontSize(13)
            .setFontColor(C_HEADER)
            .setMarginTop(4).setMarginBottom(10)
            .setBorderBottom(new SolidBorder(C_ACCENT, 1.5f));
    }

    private PdfFont font(String name) {
        try { return PdfFontFactory.createFont(name); }
        catch (Exception e) { throw new RuntimeException("Font not found: " + name, e); }
    }

    private String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() > max ? s.substring(0, max) + "…" : s;
    }
}
