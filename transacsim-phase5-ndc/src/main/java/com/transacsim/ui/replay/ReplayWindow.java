package com.transacsim.ui.replay;

import com.transacsim.config.AppConfig;
import com.transacsim.db.TransactionDAO;
import com.transacsim.model.Transaction;
import com.transacsim.network.HostConnection;
import com.transacsim.replay.ReplayEngine;
import com.transacsim.reports.ExcelReportExporter;
import com.transacsim.reports.PDFReportExporter;
import com.transacsim.ui.UIConstants;

import javax.swing.*;
import javax.swing.border.*;
import javax.swing.table.*;
import java.awt.*;
import java.awt.event.*;
import java.io.File;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Transaction Replay Window.
 * Load historical transactions, configure replay options, execute and analyze results.
 */
public class ReplayWindow extends JFrame {

    private final HostConnection connection;
    private final TransactionDAO dao = new TransactionDAO();
    private ReplayEngine engine;
    private ReplayEngine.ReplayReport lastReport;

    // Transaction selection
    private JTable txTable;
    private TxSelectionModel txModel;
    private JComboBox<String> batchCombo;
    private JComboBox<String> protocolFilter;
    private List<Transaction> loadedTx = new ArrayList<>();

    // Config
    private JCheckBox chkSTAN, chkDateTime, chkRRN, chkStopOnError, chkCompare;
    private JSpinner spRepeat, spConcurrency, spDelay;
    private JRadioButton rbSequential, rbConcurrent;

    // Results
    private JTable resultsTable;
    private ResultsTableModel resultsModel;
    private JLabel lblSent, lblSuccess, lblFailed, lblAvg, lblP95, lblP99, lblTps;
    private JProgressBar progressBar;
    private JLabel statusLabel;
    private JTextArea logArea;

    // Controls
    private JButton btnRun, btnAbort, btnExportPDF, btnExportXLS;

    public ReplayWindow(HostConnection connection, Frame parent) {
        super("Replay — " + connection.getProfile().getName());
        this.connection = connection;
        initUI();
        loadBatches();
        setSize(1400, 860);
        setMinimumSize(new Dimension(1000, 650));
        setLocationRelativeTo(parent);
    }

    private void initUI() {
        setLayout(new BorderLayout());
        add(buildHeader(), BorderLayout.NORTH);

        JSplitPane main = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT);
        main.setDividerLocation(420);
        main.setBorder(null);
        main.setLeftComponent(buildLeftPanel());
        main.setRightComponent(buildRightPanel());
        add(main, BorderLayout.CENTER);
        add(buildStatusBar(), BorderLayout.SOUTH);
    }

    private JPanel buildHeader() {
        JPanel p = new JPanel(new BorderLayout());
        p.setBackground(UIConstants.COLOR_HEADER_BG);
        p.setBorder(new EmptyBorder(10, 16, 10, 16));

        JPanel left = new JPanel(new GridLayout(2, 1));
        left.setOpaque(false);
        JLabel title = new JLabel("⏪  Transaction Replay");
        title.setFont(UIConstants.FONT_TITLE);
        title.setForeground(UIConstants.COLOR_ACCENT);
        JLabel sub = new JLabel("Replay historical transactions with field substitution and full result analysis");
        sub.setFont(UIConstants.FONT_SMALL);
        sub.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        left.add(title);
        left.add(sub);
        p.add(left, BorderLayout.WEST);

        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        right.setOpaque(false);
        btnExportPDF = toolBtn("📄 PDF", UIConstants.COLOR_DANGER);
        btnExportPDF.setEnabled(false);
        btnExportPDF.addActionListener(e -> exportPDF());
        btnExportXLS = toolBtn("📊 Excel", UIConstants.COLOR_SUCCESS);
        btnExportXLS.setEnabled(false);
        btnExportXLS.addActionListener(e -> exportExcel());
        right.add(btnExportPDF);
        right.add(btnExportXLS);
        p.add(right, BorderLayout.EAST);
        return p;
    }

    // ---- Left panel: tx selection + config ----

    private JSplitPane buildLeftPanel() {
        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT);
        split.setDividerLocation(380);
        split.setBorder(null);
        split.setTopComponent(buildTxSelectionPanel());
        split.setBottomComponent(buildConfigPanel());
        return split;
    }

    private JPanel buildTxSelectionPanel() {
        JPanel p = new JPanel(new BorderLayout());
        p.setBackground(UIConstants.COLOR_PANEL_BG);

        // Filter bar
        JPanel filterBar = new JPanel(new BorderLayout(5, 0));
        filterBar.setBackground(UIConstants.COLOR_HEADER_BG);
        filterBar.setBorder(new EmptyBorder(6, 8, 6, 8));

        JLabel title = new JLabel("Select Transactions");
        title.setFont(UIConstants.FONT_SECTION);
        title.setForeground(UIConstants.COLOR_TEXT_PRIMARY);

        batchCombo = new JComboBox<>(new String[]{"(all)"});
        batchCombo.setFont(UIConstants.FONT_SMALL);
        batchCombo.addActionListener(e -> filterTxList());

        protocolFilter = new JComboBox<>(new String[]{"ALL", "ISO8583", "SPDH", "HPDH", "PSTM", "STM"});
        protocolFilter.setFont(UIConstants.FONT_SMALL);
        protocolFilter.addActionListener(e -> filterTxList());

        JPanel filters = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        filters.setOpaque(false);
        filters.add(new JLabel("Batch:") {{ setFont(UIConstants.FONT_SMALL); setForeground(UIConstants.COLOR_TEXT_SECONDARY); }});
        filters.add(batchCombo);
        filters.add(new JLabel("Proto:") {{ setFont(UIConstants.FONT_SMALL); setForeground(UIConstants.COLOR_TEXT_SECONDARY); }});
        filters.add(protocolFilter);

        filterBar.add(title, BorderLayout.WEST);
        filterBar.add(filters, BorderLayout.EAST);
        p.add(filterBar, BorderLayout.NORTH);

        // Tx table with checkboxes
        txModel = new TxSelectionModel();
        txTable = new JTable(txModel);
        txTable.setFont(UIConstants.FONT_SMALL);
        txTable.setRowHeight(26);
        txTable.setShowGrid(false);
        txTable.setBackground(UIConstants.COLOR_PANEL_BG);
        txTable.setForeground(UIConstants.COLOR_TEXT_PRIMARY);
        txTable.getTableHeader().setBackground(UIConstants.COLOR_TABLE_HEADER);
        txTable.getTableHeader().setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        txTable.getTableHeader().setFont(UIConstants.FONT_SMALL);
        txTable.setSelectionBackground(UIConstants.COLOR_TABLE_SELECTED);
        txTable.getColumnModel().getColumn(0).setMaxWidth(35);
        txTable.getColumnModel().getColumn(1).setMaxWidth(55);
        txTable.getColumnModel().getColumn(2).setMaxWidth(70);
        txTable.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean f, int r, int c) {
                Component comp = super.getTableCellRendererComponent(t, v, sel, f, r, c);
                if (!sel) comp.setBackground(r % 2 == 0 ? UIConstants.COLOR_PANEL_BG : UIConstants.COLOR_TABLE_ROW_ALT);
                if (!sel && c == 2) comp.setForeground(UIConstants.COLOR_ACCENT);
                setBorder(new EmptyBorder(0, 6, 0, 6));
                return comp;
            }
        });

        JScrollPane scroll = new JScrollPane(txTable);
        scroll.setBorder(null);
        p.add(scroll, BorderLayout.CENTER);

        // Select all / none buttons
        JPanel selectBtns = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4));
        selectBtns.setBackground(UIConstants.COLOR_HEADER_BG);
        JButton selAll = new JButton("Select All");
        selAll.setFont(UIConstants.FONT_SMALL);
        selAll.addActionListener(e -> txModel.selectAll(true));
        JButton selNone = new JButton("None");
        selNone.setFont(UIConstants.FONT_SMALL);
        selNone.addActionListener(e -> txModel.selectAll(false));
        JLabel countLbl = new JLabel();
        countLbl.setFont(UIConstants.FONT_SMALL);
        countLbl.setForeground(UIConstants.COLOR_TEXT_MUTED);
        txModel.addTableModelListener(e -> {
            long sel = txModel.getSelected().size();
            countLbl.setText(sel + " / " + txModel.getRowCount() + " selected");
        });
        selectBtns.add(selAll);
        selectBtns.add(selNone);
        selectBtns.add(countLbl);
        p.add(selectBtns, BorderLayout.SOUTH);
        return p;
    }

    private JPanel buildConfigPanel() {
        JPanel p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        p.setBackground(UIConstants.COLOR_PANEL_BG);
        p.setBorder(new EmptyBorder(10, 10, 10, 10));

        // Field substitution
        JPanel subSection = section("Field Substitution");
        chkSTAN = check("Auto-increment STAN (DE11)", true);
        chkDateTime = check("Substitute current Date/Time (DE7, DE12, DE13)", true);
        chkRRN = check("Substitute RRN (DE37)", false);
        chkCompare = check("Compare response vs original", false);
        subSection.add(chkSTAN);
        subSection.add(chkDateTime);
        subSection.add(chkRRN);
        subSection.add(chkCompare);
        p.add(subSection);
        p.add(Box.createRigidArea(new Dimension(0, 8)));

        // Execution options
        JPanel execSection = section("Execution");
        rbSequential = new JRadioButton("Sequential"); rbSequential.setOpaque(false); rbSequential.setSelected(true);
        rbConcurrent = new JRadioButton("Concurrent"); rbConcurrent.setOpaque(false);
        rbSequential.setFont(UIConstants.FONT_SMALL); rbConcurrent.setFont(UIConstants.FONT_SMALL);
        rbSequential.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        rbConcurrent.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        ButtonGroup bg = new ButtonGroup();
        bg.add(rbSequential); bg.add(rbConcurrent);
        JPanel modeRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        modeRow.setOpaque(false);
        modeRow.add(rbSequential); modeRow.add(rbConcurrent);
        modeRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 28));
        execSection.add(modeRow);

        spRepeat = spinner(1, 1, 10000, 1, "Repeat Count:");
        spConcurrency = spinner(1, 1, 200, 1, "Concurrency:");
        spDelay = spinner(0, 0, 60000, 100, "Inter-Tx Delay (ms):");
        addSpinnerRow(execSection, "Repeat Count:", spRepeat);
        addSpinnerRow(execSection, "Concurrency:", spConcurrency);
        addSpinnerRow(execSection, "Inter-Tx Delay (ms):", spDelay);

        chkStopOnError = check("Stop on first error", false);
        execSection.add(chkStopOnError);
        p.add(execSection);
        p.add(Box.createRigidArea(new Dimension(0, 10)));

        // Run/Abort buttons
        JPanel btns = new JPanel(new GridLayout(1, 2, 8, 0));
        btns.setOpaque(false);
        btns.setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));
        btnRun = new JButton("▶  START REPLAY");
        btnRun.setFont(UIConstants.FONT_BUTTON);
        btnRun.setBackground(UIConstants.COLOR_SUCCESS);
        btnRun.setForeground(Color.WHITE);
        btnRun.setFocusPainted(false);
        btnRun.addActionListener(e -> startReplay());
        btnAbort = new JButton("■  ABORT");
        btnAbort.setFont(UIConstants.FONT_BUTTON);
        btnAbort.setBackground(UIConstants.COLOR_DANGER);
        btnAbort.setForeground(Color.WHITE);
        btnAbort.setFocusPainted(false);
        btnAbort.setEnabled(false);
        btnAbort.addActionListener(e -> abortReplay());
        btns.add(btnRun);
        btns.add(btnAbort);
        p.add(btns);
        return p;
    }

    // ---- Right panel: metrics + results ----

    private JPanel buildRightPanel() {
        JPanel p = new JPanel(new BorderLayout(0, 0));
        p.setBackground(UIConstants.COLOR_PANEL_BG);

        // Metrics cards row
        p.add(buildMetricsRow(), BorderLayout.NORTH);

        // Results table + log split
        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT);
        split.setDividerLocation(400);
        split.setBorder(null);
        split.setTopComponent(buildResultsPanel());
        split.setBottomComponent(buildLogPanel());
        p.add(split, BorderLayout.CENTER);
        return p;
    }

    private JPanel buildMetricsRow() {
        JPanel p = new JPanel(new GridLayout(1, 7, 4, 0));
        p.setBackground(UIConstants.COLOR_PANEL_BG);
        p.setBorder(new EmptyBorder(8, 8, 4, 8));
        p.setPreferredSize(new Dimension(0, 80));

        lblSent    = metricCard(p, "Sent",     "0",  UIConstants.COLOR_ACCENT);
        lblSuccess = metricCard(p, "Success",  "0",  UIConstants.COLOR_SUCCESS);
        lblFailed  = metricCard(p, "Failed",   "0",  UIConstants.COLOR_DANGER);
        lblAvg     = metricCard(p, "Avg (ms)", "—",  UIConstants.COLOR_INFO);
        lblP95     = metricCard(p, "P95 (ms)", "—",  UIConstants.COLOR_WARNING);
        lblP99     = metricCard(p, "P99 (ms)", "—",  UIConstants.COLOR_DANGER);
        lblTps     = metricCard(p, "TPS",      "0",  UIConstants.COLOR_EMITTER);
        return p;
    }

    private JLabel metricCard(JPanel parent, String label, String initial, Color color) {
        JPanel card = new JPanel(new BorderLayout());
        card.setBackground(UIConstants.COLOR_CARD_BG);
        card.setBorder(BorderFactory.createLineBorder(UIConstants.COLOR_BORDER));
        JLabel val = new JLabel(initial, SwingConstants.CENTER);
        val.setFont(new Font("JetBrains Mono", Font.BOLD, 18));
        val.setForeground(color);
        JLabel lbl = new JLabel(label, SwingConstants.CENTER);
        lbl.setFont(UIConstants.FONT_SMALL);
        lbl.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        card.add(val, BorderLayout.CENTER);
        card.add(lbl, BorderLayout.SOUTH);
        parent.add(card);
        return val;
    }

    private JPanel buildResultsPanel() {
        JPanel p = new JPanel(new BorderLayout());
        p.setBackground(UIConstants.COLOR_PANEL_BG);

        JLabel title = new JLabel("  Results");
        title.setFont(UIConstants.FONT_SECTION);
        title.setForeground(UIConstants.COLOR_TEXT_PRIMARY);
        title.setOpaque(true);
        title.setBackground(UIConstants.COLOR_HEADER_BG);
        title.setBorder(new EmptyBorder(6, 8, 6, 8));

        progressBar = new JProgressBar(0, 100);
        progressBar.setStringPainted(true);
        progressBar.setForeground(UIConstants.COLOR_SUCCESS);

        JPanel header = new JPanel(new BorderLayout(8, 0));
        header.setBackground(UIConstants.COLOR_HEADER_BG);
        header.add(title, BorderLayout.WEST);
        header.add(progressBar, BorderLayout.EAST);
        p.add(header, BorderLayout.NORTH);

        resultsModel = new ResultsTableModel();
        resultsTable = new JTable(resultsModel);
        resultsTable.setFont(UIConstants.FONT_MONO_SMALL);
        resultsTable.setRowHeight(26);
        resultsTable.setShowGrid(false);
        resultsTable.setBackground(UIConstants.COLOR_PANEL_BG);
        resultsTable.setForeground(UIConstants.COLOR_TEXT_PRIMARY);
        resultsTable.getTableHeader().setBackground(UIConstants.COLOR_TABLE_HEADER);
        resultsTable.getTableHeader().setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        resultsTable.setSelectionBackground(UIConstants.COLOR_TABLE_SELECTED);
        resultsTable.getColumnModel().getColumn(0).setMaxWidth(40);
        resultsTable.getColumnModel().getColumn(0).setCellRenderer(new StatusIconRenderer());
        resultsTable.getColumnModel().getColumn(2).setMaxWidth(90);
        resultsTable.getColumnModel().getColumn(3).setMaxWidth(90);
        resultsTable.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean f, int r, int c) {
                Component comp = super.getTableCellRendererComponent(t, v, sel, f, r, c);
                if (!sel) comp.setBackground(r % 2 == 0 ? UIConstants.COLOR_PANEL_BG : UIConstants.COLOR_TABLE_ROW_ALT);
                setBorder(new EmptyBorder(0, 6, 0, 6));
                return comp;
            }
        });

        JScrollPane scroll = new JScrollPane(resultsTable);
        scroll.setBorder(null);
        p.add(scroll, BorderLayout.CENTER);
        return p;
    }

    private JPanel buildLogPanel() {
        JPanel p = new JPanel(new BorderLayout());
        p.setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, UIConstants.COLOR_BORDER));
        JLabel title = new JLabel("  Run Log");
        title.setFont(UIConstants.FONT_SMALL);
        title.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        title.setOpaque(true);
        title.setBackground(UIConstants.COLOR_HEADER_BG);
        title.setBorder(new EmptyBorder(5, 8, 5, 8));
        p.add(title, BorderLayout.NORTH);
        logArea = new JTextArea();
        logArea.setFont(UIConstants.FONT_MONO_SMALL);
        logArea.setEditable(false);
        logArea.setBackground(new Color(20, 21, 23));
        logArea.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        logArea.setBorder(new EmptyBorder(4, 8, 4, 8));
        p.add(new JScrollPane(logArea), BorderLayout.CENTER);
        return p;
    }

    private JPanel buildStatusBar() {
        JPanel p = new JPanel(new BorderLayout());
        p.setBackground(UIConstants.COLOR_HEADER_BG);
        p.setBorder(new EmptyBorder(3, 12, 3, 12));
        p.setPreferredSize(new Dimension(0, 26));
        statusLabel = new JLabel("Ready — select transactions and configure options");
        statusLabel.setFont(UIConstants.FONT_SMALL);
        statusLabel.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        p.add(statusLabel, BorderLayout.WEST);
        return p;
    }

    // ---- Replay Logic ----

    private void startReplay() {
        List<Transaction> selected = txModel.getSelected();
        if (selected.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Select at least one transaction.");
            return;
        }
        if (!connection.isConnected()) {
            JOptionPane.showMessageDialog(this, "Connection is not active.");
            return;
        }

        resultsModel.clear();
        resetMetrics();
        btnRun.setEnabled(false);
        btnAbort.setEnabled(true);
        btnExportPDF.setEnabled(false);
        btnExportXLS.setEnabled(false);
        progressBar.setValue(0);
        progressBar.setString("Running...");

        int total = selected.size() * spRepeat.getValue().hashCode();
        AtomicInteger done = new java.util.concurrent.atomic.AtomicInteger(0);

        engine = new ReplayEngine(connection)
            .setSubstituteSTAN(chkSTAN.isSelected())
            .setSubstituteDateTime(chkDateTime.isSelected())
            .setSubstituteRRN(chkRRN.isSelected())
            .setStopOnFirstError(chkStopOnError.isSelected())
            .setCompareWithOriginal(chkCompare.isSelected())
            .setRepeatCount((Integer) spRepeat.getValue())
            .setConcurrency((Integer) spConcurrency.getValue())
            .setInterTxDelayMs(((Number) spDelay.getValue()).longValue())
            .setOnResult(r -> SwingUtilities.invokeLater(() -> {
                resultsModel.addResult(r);
                resultsTable.scrollRectToVisible(
                    resultsTable.getCellRect(resultsModel.getRowCount() - 1, 0, true));
                updateMetrics();
                int d = done.incrementAndGet();
                progressBar.setValue(Math.min(100, d * 100 / Math.max(1,
                    selected.size() * (Integer) spRepeat.getValue())));
            }))
            .setOnComplete(report -> SwingUtilities.invokeLater(() -> {
                lastReport = report;
                btnRun.setEnabled(true);
                btnAbort.setEnabled(false);
                btnExportPDF.setEnabled(true);
                btnExportXLS.setEnabled(true);
                progressBar.setValue(100);
                progressBar.setString("Complete");
                updateMetrics();
                statusLabel.setText(String.format(
                    "Complete — %d sent | %d success (%.1f%%) | %.1f TPS | Avg %.0fms",
                    report.totalSent(), report.successCount(), report.successRate(),
                    report.actualTps(), report.avgResponseMs()));
            }))
            .setOnProgress(msg -> SwingUtilities.invokeLater(() -> {
                logArea.append(msg + "\n");
                logArea.setCaretPosition(logArea.getDocument().getLength());
            }));

        boolean concurrent = rbConcurrent.isSelected();
        new Thread(() -> {
            if (concurrent) engine.replayConcurrent(selected);
            else engine.replaySequential(selected);
        }, "ReplayEngine").start();

        statusLabel.setText("Replaying " + selected.size() + " transactions...");
    }

    private void abortReplay() {
        if (engine != null) engine.abort();
        btnRun.setEnabled(true);
        btnAbort.setEnabled(false);
        log("⚠ Replay aborted by user");
        statusLabel.setText("Aborted");
    }

    private void updateMetrics() {
        if (lastReport == null && resultsModel.getRowCount() == 0) return;
        long s = resultsModel.successCount();
        long f = resultsModel.failCount();
        long tot = s + f;
        lblSent.setText(String.valueOf(tot));
        lblSuccess.setText(String.valueOf(s));
        lblFailed.setText(String.valueOf(f));
        if (lastReport != null) {
            lblAvg.setText(String.format("%.0f", lastReport.avgResponseMs()));
            lblP95.setText(String.valueOf(lastReport.p95ResponseMs()));
            lblP99.setText(String.valueOf(lastReport.p99ResponseMs()));
            lblTps.setText(String.format("%.1f", lastReport.actualTps()));
        }
    }

    private void resetMetrics() {
        for (JLabel l : List.of(lblSent, lblSuccess, lblFailed)) l.setText("0");
        for (JLabel l : List.of(lblAvg, lblP95, lblP99)) l.setText("—");
        lblTps.setText("0");
    }

    private void exportPDF() {
        if (lastReport == null) return;
        JFileChooser fc = new JFileChooser(AppConfig.getInstance().get("export.dir", "exports"));
        fc.setSelectedFile(new File("replay_report_" +
            LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")) + ".pdf"));
        if (fc.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
            new SwingWorker<Void, Void>() {
                protected Void doInBackground() throws Exception {
                    // Build a regression-compatible report for the PDF exporter
                    exportReplayAsPDF(lastReport, fc.getSelectedFile().getAbsolutePath());
                    return null;
                }
                protected void done() {
                    try { get(); log("✓ PDF exported: " + fc.getSelectedFile().getName()); }
                    catch (Exception e) { log("✗ PDF error: " + e.getMessage()); }
                }
            }.execute();
        }
    }

    private void exportExcel() {
        if (lastReport == null) return;
        JFileChooser fc = new JFileChooser(AppConfig.getInstance().get("export.dir", "exports"));
        fc.setSelectedFile(new File("replay_report_" +
            LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")) + ".xlsx"));
        if (fc.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
            new SwingWorker<Void, Void>() {
                protected Void doInBackground() throws Exception {
                    exportReplayAsExcel(lastReport, fc.getSelectedFile().getAbsolutePath());
                    return null;
                }
                protected void done() {
                    try { get(); log("✓ Excel exported: " + fc.getSelectedFile().getName()); }
                    catch (Exception e) { log("✗ Excel error: " + e.getMessage()); }
                }
            }.execute();
        }
    }

    private void exportReplayAsPDF(ReplayEngine.ReplayReport report, String path) throws Exception {
        try (var writer = new com.itextpdf.kernel.pdf.PdfWriter(path);
             var pdf = new com.itextpdf.kernel.pdf.PdfDocument(writer);
             var doc = new com.itextpdf.layout.Document(pdf, com.itextpdf.kernel.geom.PageSize.A4)) {
            doc.setMargins(40, 40, 40, 40);
            var bold = com.itextpdf.kernel.font.PdfFontFactory.createFont(
                com.itextpdf.io.font.constants.StandardFonts.HELVETICA_BOLD);
            var regular = com.itextpdf.kernel.font.PdfFontFactory.createFont(
                com.itextpdf.io.font.constants.StandardFonts.HELVETICA);
            var mono = com.itextpdf.kernel.font.PdfFontFactory.createFont(
                com.itextpdf.io.font.constants.StandardFonts.COURIER);

            doc.add(new com.itextpdf.layout.element.Paragraph("Transaction Replay Report")
                .setFont(bold).setFontSize(20));
            doc.add(new com.itextpdf.layout.element.Paragraph(String.format(
                "Total: %d | Success: %d (%.1f%%) | Failed: %d | Avg: %.0fms | P95: %dms | TPS: %.1f",
                report.totalSent(), report.successCount(), report.successRate(),
                report.failCount(), report.avgResponseMs(), report.p95ResponseMs(), report.actualTps()))
                .setFont(regular).setFontSize(11).setMarginBottom(16));

            // Results table
            var table = new com.itextpdf.layout.element.Table(
                new float[]{30f, 160f, 60f, 70f, 70f, 110f}).useAllAvailableWidth();
            for (String h : new String[]{"#", "Transaction", "Result", "Time (ms)", "RC", "Error"}) {
                table.addHeaderCell(new com.itextpdf.layout.element.Cell()
                    .add(new com.itextpdf.layout.element.Paragraph(h).setFont(bold).setFontSize(8))
                    .setBackgroundColor(new com.itextpdf.kernel.colors.DeviceRgb(40, 42, 50)));
            }
            for (int i = 0; i < report.results().size(); i++) {
                var r = report.results().get(i);
                var rc = r.responsePayload() != null ? extractRC(r.responsePayload()) : "—";
                var color = r.success()
                    ? new com.itextpdf.kernel.colors.DeviceRgb(200, 240, 210)
                    : new com.itextpdf.kernel.colors.DeviceRgb(255, 215, 215);
                for (String val : new String[]{
                    String.valueOf(i + 1),
                    r.original().getName(),
                    r.success() ? "✓ OK" : "✗ FAIL",
                    String.valueOf(r.responseTimeMs()),
                    rc,
                    r.errorMessage() != null ? r.errorMessage() : ""
                }) {
                    table.addCell(new com.itextpdf.layout.element.Cell()
                        .add(new com.itextpdf.layout.element.Paragraph(val).setFont(mono).setFontSize(8))
                        .setBackgroundColor(color));
                }
            }
            doc.add(table);
        }
    }

    private void exportReplayAsExcel(ReplayEngine.ReplayReport report, String path) throws Exception {
        try (var wb = new org.apache.poi.xssf.usermodel.XSSFWorkbook()) {
            var sheet = wb.createSheet("Replay Results");
            var row0 = sheet.createRow(0);
            for (int i = 0; i < new String[]{"#","Name","Protocol","MTI","Result","Time(ms)","RC","Error","Diffs"}.length; i++) {
                row0.createCell(i).setCellValue(new String[]{"#","Name","Protocol","MTI","Result","Time(ms)","RC","Error","Diffs"}[i]);
            }
            for (int i = 0; i < report.results().size(); i++) {
                var r = report.results().get(i);
                var row = sheet.createRow(i + 1);
                row.createCell(0).setCellValue(i + 1);
                row.createCell(1).setCellValue(r.original().getName());
                row.createCell(2).setCellValue(r.original().getProtocol().name());
                row.createCell(3).setCellValue(r.original().getMessageType());
                row.createCell(4).setCellValue(r.success() ? "SUCCESS" : "FAIL");
                row.createCell(5).setCellValue(r.responseTimeMs());
                row.createCell(6).setCellValue(extractRC(r.responsePayload()));
                row.createCell(7).setCellValue(r.errorMessage() != null ? r.errorMessage() : "");
                row.createCell(8).setCellValue(r.responseDiffs().toString());
            }
            try (var fos = new java.io.FileOutputStream(path)) { wb.write(fos); }
        }
    }

    private String extractRC(String payload) {
        if (payload == null) return "—";
        // Quick heuristic: look for 2-char RC at common positions
        try {
            var tx = com.transacsim.protocol.ParserRegistry
                .getParser(connection.getProfile().getProtocol().name()).parse(payload);
            String rc = tx.getField("DE39");
            if (!rc.isEmpty()) return rc;
            rc = tx.getField("RESP_CODE");
            return rc.isEmpty() ? "—" : rc;
        } catch (Exception e) { return "—"; }
    }

    private void reloadBatchCombo() { loadBatches(); }

    private void loadBatches() {
        new SwingWorker<List<String>, Void>() {
            protected List<String> doInBackground() throws Exception { return dao.findAllBatchNames(); }
            protected void done() {
                try {
                    batchCombo.removeAllItems();
                    batchCombo.addItem("(all)");
                    get().forEach(batchCombo::addItem);
                    filterTxList();
                } catch (Exception e) { log("Error loading batches: " + e.getMessage()); }
            }
        }.execute();
    }

    private void filterTxList() {
        String batch = (String) batchCombo.getSelectedItem();
        String proto = (String) protocolFilter.getSelectedItem();
        new SwingWorker<List<Transaction>, Void>() {
            protected List<Transaction> doInBackground() throws Exception {
                return dao.findAll(
                    "(all)".equals(batch) ? null : batch,
                    "ALL".equals(proto) ? null : proto
                );
            }
            protected void done() {
                try {
                    loadedTx = get();
                    txModel.setTransactions(loadedTx);
                } catch (Exception e) { log("Error: " + e.getMessage()); }
            }
        }.execute();
    }

    private void log(String msg) {
        SwingUtilities.invokeLater(() -> {
            logArea.append(msg + "\n");
            logArea.setCaretPosition(logArea.getDocument().getLength());
        });
    }

    // ---- UI helpers ----

    private JButton toolBtn(String text, Color color) {
        JButton btn = new JButton(text);
        btn.setFont(UIConstants.FONT_BUTTON);
        btn.setForeground(color);
        btn.setBorder(new EmptyBorder(5, 10, 5, 10));
        btn.setFocusPainted(false);
        btn.setContentAreaFilled(false);
        return btn;
    }

    private JPanel section(String title) {
        JPanel p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        p.setOpaque(false);
        p.setMaximumSize(new Dimension(Integer.MAX_VALUE, Integer.MAX_VALUE));
        TitledBorder b = BorderFactory.createTitledBorder(
            BorderFactory.createLineBorder(UIConstants.COLOR_BORDER), title);
        b.setTitleColor(UIConstants.COLOR_TEXT_SECONDARY);
        b.setTitleFont(UIConstants.FONT_SMALL);
        p.setBorder(BorderFactory.createCompoundBorder(b, new EmptyBorder(4, 6, 6, 6)));
        return p;
    }

    private JCheckBox check(String text, boolean selected) {
        JCheckBox cb = new JCheckBox(text, selected);
        cb.setFont(UIConstants.FONT_SMALL);
        cb.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        cb.setOpaque(false);
        cb.setMaximumSize(new Dimension(Integer.MAX_VALUE, 24));
        return cb;
    }

    private JSpinner spinner(int val, int min, int max, int step, String label) {
        return new JSpinner(new SpinnerNumberModel(val, min, max, step));
    }

    private void addSpinnerRow(JPanel p, String label, JSpinner spinner) {
        JPanel row = new JPanel(new BorderLayout(8, 0));
        row.setOpaque(false);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 28));
        row.setBorder(new EmptyBorder(2, 0, 2, 0));
        JLabel lbl = new JLabel(label);
        lbl.setFont(UIConstants.FONT_SMALL);
        lbl.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        lbl.setPreferredSize(new Dimension(140, 0));
        row.add(lbl, BorderLayout.WEST);
        row.add(spinner, BorderLayout.CENTER);
        p.add(row);
    }

    // ---- Table Models ----

    static class TxSelectionModel extends AbstractTableModel {
        private final String[] cols = {"✓", "ID", "Type", "Name"};
        private List<Transaction> txList = new ArrayList<>();
        private final Set<Integer> selected = new HashSet<>();

        void setTransactions(List<Transaction> list) {
            txList = list; selected.clear();
            for (int i = 0; i < list.size(); i++) selected.add(i); // default select all
            fireTableDataChanged();
        }

        void selectAll(boolean sel) {
            selected.clear();
            if (sel) for (int i = 0; i < txList.size(); i++) selected.add(i);
            fireTableDataChanged();
        }

        List<Transaction> getSelected() {
            List<Transaction> result = new ArrayList<>();
            for (int i : new TreeSet<>(selected)) if (i < txList.size()) result.add(txList.get(i));
            return result;
        }

        @Override public int getRowCount() { return txList.size(); }
        @Override public int getColumnCount() { return cols.length; }
        @Override public String getColumnName(int c) { return cols[c]; }
        @Override public Class<?> getColumnClass(int c) { return c == 0 ? Boolean.class : String.class; }
        @Override public boolean isCellEditable(int r, int c) { return c == 0; }
        @Override public Object getValueAt(int r, int c) {
            Transaction tx = txList.get(r);
            return switch (c) {
                case 0 -> selected.contains(r);
                case 1 -> tx.getId() != null ? tx.getId().toString() : "—";
                case 2 -> tx.getMessageType() != null ? tx.getMessageType() : "—";
                case 3 -> tx.getName() != null ? tx.getName() : "—";
                default -> "";
            };
        }
        @Override public void setValueAt(Object val, int r, int c) {
            if (c == 0) { if (Boolean.TRUE.equals(val)) selected.add(r); else selected.remove(r); fireTableCellUpdated(r, c); }
        }
    }

    static class ResultsTableModel extends AbstractTableModel {
        private final String[] cols = {"", "Transaction", "Result", "Time (ms)", "RC", "Diffs", "Error"};
        private final List<ReplayEngine.ReplayResult> results = new ArrayList<>();

        void addResult(ReplayEngine.ReplayResult r) { results.add(r); fireTableRowsInserted(results.size()-1, results.size()-1); }
        void clear() { results.clear(); fireTableDataChanged(); }
        long successCount() { return results.stream().filter(ReplayEngine.ReplayResult::success).count(); }
        long failCount() { return results.stream().filter(r -> !r.success()).count(); }

        @Override public int getRowCount() { return results.size(); }
        @Override public int getColumnCount() { return cols.length; }
        @Override public String getColumnName(int c) { return cols[c]; }
        @Override public Object getValueAt(int r, int c) {
            var res = results.get(r);
            return switch (c) {
                case 0 -> res.success();
                case 1 -> res.original().getName();
                case 2 -> res.success() ? "✓ OK" : (res.errorMessage() != null ? "! ERR" : "✗ FAIL");
                case 3 -> res.responseTimeMs();
                case 4 -> "—";
                case 5 -> res.responseDiffs().isEmpty() ? "—" : res.responseDiffs().size() + " diff(s)";
                case 6 -> res.errorMessage() != null ? res.errorMessage() : "";
                default -> "";
            };
        }
    }

    static class StatusIconRenderer extends DefaultTableCellRenderer {
        @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean f, int r, int c) {
            JLabel lbl = new JLabel();
            lbl.setHorizontalAlignment(SwingConstants.CENTER);
            lbl.setFont(new Font("Segoe UI Emoji", Font.PLAIN, 14));
            if (Boolean.TRUE.equals(v)) { lbl.setText("✓"); lbl.setForeground(UIConstants.COLOR_SUCCESS); }
            else { lbl.setText("✗"); lbl.setForeground(UIConstants.COLOR_DANGER); lbl.setOpaque(true); lbl.setBackground(new Color(70, 20, 20)); }
            return lbl;
        }
    }
}
