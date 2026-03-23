package com.transacsim.reports;

import com.transacsim.model.ValidationCase;
import com.transacsim.validator.RegressionRunner;
import com.transacsim.validator.ValidationEngine;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.*;

import java.io.*;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * Exports regression and validation results to Excel (.xlsx).
 *
 * Sheets produced:
 *   1. Summary        — overall stats
 *   2. Results        — one row per test case with status, timing, diff count
 *   3. Messaging      — NEW: one section per case showing request + response payloads
 *   4. Failures       — field-level mismatches for failed cases
 */
public class ExcelReportExporter {

    private static final Logger log = LogManager.getLogger(ExcelReportExporter.class);
    private static final DateTimeFormatter DT_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    // ── Color palette (RGB bytes) ────────────────────────────
    private static final byte[] CLR_HDR       = {22,  27,  40};
    private static final byte[] CLR_ACCENT    = {82,  (byte)193, (byte)255};
    private static final byte[] CLR_SUCCESS   = {56,  (byte)195, 110};
    private static final byte[] CLR_FAIL      = {(byte)220, 60,  60};
    private static final byte[] CLR_WARNING   = {(byte)200, (byte)150, 20};
    private static final byte[] CLR_WHITE     = {(byte)255, (byte)255, (byte)255};
    private static final byte[] CLR_PASS_BG   = {(byte)220, (byte)245, (byte)228};
    private static final byte[] CLR_FAIL_BG   = {(byte)255, (byte)220, (byte)220};
    private static final byte[] CLR_ERR_BG    = {(byte)255, (byte)245, (byte)210};
    private static final byte[] CLR_ROW_ALT   = {(byte)245, (byte)246, (byte)249};
    private static final byte[] CLR_CODE_BG   = {28, 30, 40};
    private static final byte[] CLR_CODE_FG   = {(byte)190, (byte)205, (byte)220};
    private static final byte[] CLR_REQ_BG    = {20, 40, 70};
    private static final byte[] CLR_RESP_BG   = {15, 45, 30};
    private static final byte[] CLR_GRAY      = {100, 108, 120};

    // ═══════════════════════════════════════════════════════
    //  PUBLIC API
    // ═══════════════════════════════════════════════════════

    public File exportRegressionReport(RegressionRunner.RegressionReport report,
                                        String outputPath) throws IOException {
        File file = new File(outputPath);
        file.getParentFile().mkdirs();

        try (XSSFWorkbook wb = new XSSFWorkbook()) {

            buildSummarySheet(wb, report);
            buildResultsSheet(wb, report.results());
            buildMessagingSheet(wb, report.results());   // ← NEW
            buildFailuresSheet(wb, report.results());

            try (FileOutputStream fos = new FileOutputStream(file)) {
                wb.write(fos);
            }
        }

        log.info("Excel report exported: {}", outputPath);
        return file;
    }

    // ═══════════════════════════════════════════════════════
    //  SHEET 1 — Summary
    // ═══════════════════════════════════════════════════════

    private void buildSummarySheet(XSSFWorkbook wb,
                                    RegressionRunner.RegressionReport report) {
        XSSFSheet sheet = wb.createSheet("1_Summary");

        CellStyle titleSt  = cs(wb, true,  16, CLR_WHITE,   CLR_HDR);
        CellStyle subSt    = cs(wb, false, 10, CLR_GRAY,    null);
        CellStyle labelSt  = cs(wb, true,  11, CLR_WHITE,   CLR_HDR);
        CellStyle valueSt  = cs(wb, false, 11, null,        null);
        CellStyle passSt   = cs(wb, true,  12, CLR_SUCCESS, CLR_PASS_BG);
        CellStyle failSt   = cs(wb, true,  12, CLR_FAIL,    CLR_FAIL_BG);
        CellStyle warnSt   = cs(wb, true,  12, CLR_WARNING, CLR_ERR_BG);

        int r = 0;

        // Title
        cell(sheet, r, 0, "TransacSim — Regression Test Report", titleSt);
        sheet.addMergedRegion(new CellRangeAddress(r, r, 0, 5)); r++;
        cell(sheet, r, 0, "Generado: " + LocalDateTime.now().format(DT_FMT), subSt);
        sheet.addMergedRegion(new CellRangeAddress(r, r, 0, 5)); r++;
        r++;

        // Stats
        Object[][] stats = {
            {"Total Casos",   report.totalCount(),  valueSt},
            {"Pasaron",       report.passCount(),   passSt},
            {"Fallaron",      report.failCount(),   failSt},
            {"Errores",       report.errorCount(),  warnSt},
            {"Pass Rate",     String.format("%.1f%%", report.passRate()), valueSt},
            {"Avg Resp (ms)", String.format("%.0f", report.avgResponseMs()), valueSt},
            {"Min Resp (ms)", report.minResponseMs(), valueSt},
            {"Max Resp (ms)", report.maxResponseMs(), valueSt},
            {"Duración (s)",  report.durationMs() / 1000, valueSt},
            {"Inicio",        report.startTime().format(DT_FMT), valueSt},
            {"Fin",           report.endTime().format(DT_FMT), valueSt},
        };

        for (Object[] row : stats) {
            cell(sheet, r, 0, String.valueOf(row[0]), labelSt);
            cell(sheet, r, 1, row[1], (CellStyle) row[2]);
            r++;
        }

        sheet.setColumnWidth(0, 6000);
        sheet.setColumnWidth(1, 6000);
        sheet.createFreezePane(0, 3);
    }

    // ═══════════════════════════════════════════════════════
    //  SHEET 2 — Results (summary table)
    // ═══════════════════════════════════════════════════════

    private void buildResultsSheet(XSSFWorkbook wb,
                                    List<ValidationEngine.ValidationCaseResult> results) {
        XSSFSheet sheet = wb.createSheet("2_Results");

        CellStyle hdrSt   = cs(wb, true,  10, CLR_WHITE,   CLR_HDR);
        CellStyle passSt  = cs(wb, false, 10, CLR_SUCCESS, CLR_PASS_BG);
        CellStyle failSt  = cs(wb, false, 10, CLR_FAIL,    CLR_FAIL_BG);
        CellStyle errSt   = cs(wb, false, 10, CLR_WARNING, CLR_ERR_BG);
        CellStyle normSt  = cs(wb, false, 10, null,        null);
        CellStyle altSt   = cs(wb, false, 10, null,        CLR_ROW_ALT);

        String[] headers = {
            "#", "Nombre del Caso", "Descripción", "Estado",
            "Tiempo (ms)", "Nº Diffs", "Protocolo", "Error"
        };

        Row hdr = sheet.createRow(0);
        for (int i = 0; i < headers.length; i++) {
            Cell c = hdr.createCell(i);
            c.setCellValue(headers[i]);
            c.setCellStyle(hdrSt);
        }

        for (int i = 0; i < results.size(); i++) {
            ValidationEngine.ValidationCaseResult r = results.get(i);
            ValidationCase vc = r.validationCase();

            CellStyle rowSt = switch (r.result()) {
                case PASS  -> passSt;
                case FAIL  -> failSt;
                case ERROR -> errSt;
                default    -> (i % 2 == 0 ? normSt : altSt);
            };

            String statusIcon = switch (r.result()) {
                case PASS  -> "✓ PASS";
                case FAIL  -> "✗ FAIL";
                case ERROR -> "! ERROR";
                default    -> "○ PEND";
            };

            String protocol = vc.getTransaction() != null
                ? vc.getTransaction().getProtocol().name() : "—";

            Row row = sheet.createRow(i + 1);
            setCell(row, 0, i + 1, rowSt);
            setCell(row, 1, vc.getName(), rowSt);
            setCell(row, 2, vc.getDescription() != null ? vc.getDescription() : "", rowSt);
            setCell(row, 3, statusIcon, rowSt);
            setCell(row, 4, r.responseTimeMs(), rowSt);
            setCell(row, 5, r.mismatches().size(), rowSt);
            setCell(row, 6, protocol, rowSt);
            setCell(row, 7, r.errorMessage() != null ? r.errorMessage() : "—", rowSt);
        }

        int[] ws = {700, 7000, 9000, 3000, 3500, 2500, 3500, 10000};
        for (int i = 0; i < ws.length; i++) sheet.setColumnWidth(i, ws[i]);
        sheet.createFreezePane(0, 1);
        sheet.setAutoFilter(new CellRangeAddress(0, 0, 0, headers.length - 1));
    }

    // ═══════════════════════════════════════════════════════
    //  SHEET 3 — Messaging  ← NEW
    // ═══════════════════════════════════════════════════════

    /**
     * One section per test case containing:
     *   - Case header row (number, name, status, time)
     *   - REQUEST label + payload rows
     *   - RESPONSE label + payload rows
     *   - Blank separator row
     */
    private void buildMessagingSheet(XSSFWorkbook wb,
                                      List<ValidationEngine.ValidationCaseResult> results) {
        XSSFSheet sheet = wb.createSheet("3_Messaging");

        // Styles
        CellStyle caseHdrSt = cs(wb, true,  11, CLR_WHITE,   CLR_HDR);
        CellStyle passHdrSt = cs(wb, true,  11, CLR_WHITE,   bytesOf(56, 160, 90));
        CellStyle failHdrSt = cs(wb, true,  11, CLR_WHITE,   bytesOf(180, 40, 40));
        CellStyle errHdrSt  = cs(wb, true,  11, CLR_WHITE,   bytesOf(160, 120, 20));
        CellStyle reqLblSt  = cs(wb, true,   9, CLR_WHITE,   bytesOf(20, 70, 150));
        CellStyle respLblSt = cs(wb, true,   9, CLR_WHITE,   bytesOf(20, 120, 60));
        CellStyle reqSt     = cs(wb, false,  9, CLR_CODE_FG, CLR_REQ_BG);
        CellStyle respSt    = cs(wb, false,  9, CLR_CODE_FG, CLR_RESP_BG);
        CellStyle noDataSt  = cs(wb, false,  9, CLR_GRAY,    CLR_CODE_BG);
        CellStyle blankSt   = cs(wb, false,  8, null,        null);

        // Set column widths: col 0=label, col 1=content (wide)
        sheet.setColumnWidth(0,  4000);
        sheet.setColumnWidth(1, 30000);

        int rowNum = 0;

        for (int idx = 0; idx < results.size(); idx++) {
            ValidationEngine.ValidationCaseResult r = results.get(idx);
            ValidationCase vc = r.validationCase();

            // ── Case header ──────────────────────────────
            String statusIcon = switch (r.result()) {
                case PASS  -> "✓ PASS";
                case FAIL  -> "✗ FAIL";
                case ERROR -> "! ERROR";
                default    -> "○ PEND";
            };
            CellStyle statusSt = switch (r.result()) {
                case PASS  -> passHdrSt;
                case FAIL  -> failHdrSt;
                case ERROR -> errHdrSt;
                default    -> caseHdrSt;
            };

            Row caseRow = sheet.createRow(rowNum++);
            caseRow.setHeightInPoints(18);

            Cell numCell = caseRow.createCell(0);
            numCell.setCellValue("CASO #" + (idx + 1));
            numCell.setCellStyle(caseHdrSt);

            Cell infoCell = caseRow.createCell(1);
            infoCell.setCellValue(
                vc.getName()
                + "   |   Estado: " + statusIcon
                + "   |   Tiempo: " + r.responseTimeMs() + " ms"
                + (vc.getDescription() != null && !vc.getDescription().isBlank()
                    ? "   |   " + vc.getDescription() : ""));
            infoCell.setCellStyle(statusSt);

            // ── REQUEST ──────────────────────────────────
            Row reqLabel = sheet.createRow(rowNum++);
            reqLabel.setHeightInPoints(14);
            Cell rl = reqLabel.createCell(0);
            rl.setCellValue("▶ REQUEST");
            rl.setCellStyle(reqLblSt);
            Cell rlInfo = reqLabel.createCell(1);
            rlInfo.setCellValue("Mensaje enviado al host (outgoing)");
            rlInfo.setCellStyle(reqLblSt);

            if (r.requestPayload() != null && !r.requestPayload().isBlank()) {
                // Split payload into 120-char wrapped lines
                for (String line : wrapPayload(r.requestPayload(), 120)) {
                    Row pr = sheet.createRow(rowNum++);
                    pr.setHeightInPoints(13);
                    Cell lc = pr.createCell(0);
                    lc.setCellValue("");
                    lc.setCellStyle(reqSt);
                    Cell vc2 = pr.createCell(1);
                    vc2.setCellValue(line);
                    vc2.setCellStyle(reqSt);
                }
            } else {
                Row pr = sheet.createRow(rowNum++);
                Cell nc = pr.createCell(1);
                nc.setCellValue("(sin datos de request)");
                nc.setCellStyle(noDataSt);
            }

            // ── RESPONSE ─────────────────────────────────
            Row respLabel = sheet.createRow(rowNum++);
            respLabel.setHeightInPoints(14);
            Cell rsl = respLabel.createCell(0);
            rsl.setCellValue("◀ RESPONSE");
            rsl.setCellStyle(respLblSt);
            Cell rsInfo = respLabel.createCell(1);
            rsInfo.setCellValue("Mensaje recibido del host (incoming)");
            rsInfo.setCellStyle(respLblSt);

            if (r.responsePayload() != null && !r.responsePayload().isBlank()) {
                for (String line : wrapPayload(r.responsePayload(), 120)) {
                    Row pr = sheet.createRow(rowNum++);
                    pr.setHeightInPoints(13);
                    Cell lc = pr.createCell(0);
                    lc.setCellValue("");
                    lc.setCellStyle(respSt);
                    Cell vc3 = pr.createCell(1);
                    vc3.setCellValue(line);
                    vc3.setCellStyle(respSt);
                }
            } else {
                Row pr = sheet.createRow(rowNum++);
                pr.setHeightInPoints(13);
                Cell nc = pr.createCell(1);
                nc.setCellValue("(sin respuesta — timeout o error de red)");
                nc.setCellStyle(noDataSt);
            }

            // ── Field mismatches (if FAIL) ────────────────
            if (!r.mismatches().isEmpty()) {
                Row mHdr = sheet.createRow(rowNum++);
                mHdr.setHeightInPoints(14);
                for (int c = 0; c < 2; c++) {
                    Cell mc = mHdr.createCell(c);
                    mc.setCellValue(c == 0 ? "✗ CAMPO" : "Esperado  →  Recibido");
                    mc.setCellStyle(failHdrSt);
                }
                CellStyle mSt = cs(wb, false, 9, CLR_FAIL, CLR_FAIL_BG);
                for (ValidationCase.FieldMismatch m : r.mismatches()) {
                    Row mr = sheet.createRow(rowNum++);
                    mr.setHeightInPoints(13);
                    Cell fc = mr.createCell(0);
                    fc.setCellValue(m.field() + "  " + m.fieldName());
                    fc.setCellStyle(mSt);
                    Cell vc4 = mr.createCell(1);
                    vc4.setCellValue("Esperado: [" + m.expected() + "]   →   Recibido: [" + m.actual() + "]");
                    vc4.setCellStyle(mSt);
                }
            }

            // ── Blank separator row ───────────────────────
            Row sep = sheet.createRow(rowNum++);
            sep.setHeightInPoints(10);
            sep.createCell(0).setCellStyle(blankSt);
        }

        sheet.createFreezePane(0, 0);
    }

    // ═══════════════════════════════════════════════════════
    //  SHEET 4 — Failures (field-level diff table)
    // ═══════════════════════════════════════════════════════

    private void buildFailuresSheet(XSSFWorkbook wb,
                                     List<ValidationEngine.ValidationCaseResult> results) {
        XSSFSheet sheet = wb.createSheet("4_Failures");

        CellStyle hdrSt  = cs(wb, true,  10, CLR_WHITE, bytesOf(90, 15, 15));
        CellStyle dataSt = cs(wb, false,  9, CLR_FAIL,  CLR_FAIL_BG);
        CellStyle passSt = cs(wb, false,  9, CLR_SUCCESS, CLR_PASS_BG);

        String[] headers = {"Caso", "Campo", "Nombre del Campo", "Valor Esperado", "Valor Recibido", "Match?"};
        Row hdr = sheet.createRow(0);
        for (int i = 0; i < headers.length; i++) {
            Cell c = hdr.createCell(i);
            c.setCellValue(headers[i]);
            c.setCellStyle(hdrSt);
        }

        int rowNum = 1;
        for (ValidationEngine.ValidationCaseResult r : results) {
            if (r.isPassed() || r.mismatches().isEmpty()) continue;
            for (ValidationCase.FieldMismatch m : r.mismatches()) {
                boolean matched = m.expected().equals(m.actual());
                CellStyle st = matched ? passSt : dataSt;
                Row row = sheet.createRow(rowNum++);
                setCell(row, 0, r.validationCase().getName(), st);
                setCell(row, 1, m.field(), st);
                setCell(row, 2, m.fieldName(), st);
                setCell(row, 3, m.expected(), st);
                setCell(row, 4, m.actual(), st);
                setCell(row, 5, matched ? "✓ OK" : "✗ DIFF", st);
            }
        }

        int[] ws = {7000, 3000, 7000, 5000, 5000, 3000};
        for (int i = 0; i < ws.length; i++) sheet.setColumnWidth(i, ws[i]);
        sheet.createFreezePane(0, 1);
        if (rowNum > 1)
            sheet.setAutoFilter(new CellRangeAddress(0, 0, 0, headers.length - 1));
    }

    // ═══════════════════════════════════════════════════════
    //  HELPERS
    // ═══════════════════════════════════════════════════════

    /**
     * Wrap a raw payload into lines of maxLen chars, replacing non-printable separators.
     */
    private String[] wrapPayload(String raw, int maxLen) {
        if (raw == null) return new String[]{""};
        String visible = raw
            .replace("\u001C", "[FS]")
            .replace("\u001D", "[GS]")
            .replace("\u001E", "[RS]")
            .replace("\u001F", "[US]")
            .replace("\u0002", "[STX]")
            .replace("\u0003", "[ETX]");
        int len = visible.length();
        if (len <= maxLen) return new String[]{visible};
        int lines = (len + maxLen - 1) / maxLen;
        String[] result = new String[lines];
        for (int i = 0; i < lines; i++)
            result[i] = visible.substring(i * maxLen, Math.min((i + 1) * maxLen, len));
        return result;
    }

    private CellStyle cs(XSSFWorkbook wb, boolean bold, int size,
                          byte[] fontColor, byte[] bgColor) {
        XSSFCellStyle st = wb.createCellStyle();
        XSSFFont font = wb.createFont();
        font.setBold(bold);
        font.setFontHeightInPoints((short) size);
        font.setFontName("Consolas");
        if (fontColor != null) font.setColor(new XSSFColor(fontColor, null));
        st.setFont(font);
        if (bgColor != null) {
            st.setFillForegroundColor(new XSSFColor(bgColor, null));
            st.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        }
        st.setBorderBottom(BorderStyle.THIN);
        st.setBorderLeft(BorderStyle.THIN);
        st.setVerticalAlignment(VerticalAlignment.CENTER);
        st.setWrapText(false);
        return st;
    }

    private static byte[] bytesOf(int r, int g, int b) {
        return new byte[]{(byte)r, (byte)g, (byte)b};
    }

    private void cell(XSSFSheet sheet, int rowIdx, int colIdx, Object value, CellStyle style) {
        Row row = sheet.getRow(rowIdx);
        if (row == null) row = sheet.createRow(rowIdx);
        Cell c = row.createCell(colIdx);
        if (value instanceof Number n) c.setCellValue(n.doubleValue());
        else c.setCellValue(String.valueOf(value));
        c.setCellStyle(style);
    }

    private void setCell(Row row, int col, Object value, CellStyle style) {
        Cell c = row.createCell(col);
        if (value instanceof Number n) c.setCellValue(n.doubleValue());
        else c.setCellValue(String.valueOf(value));
        c.setCellStyle(style);
    }
}
