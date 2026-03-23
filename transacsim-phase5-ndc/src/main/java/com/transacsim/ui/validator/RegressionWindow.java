package com.transacsim.ui.validator;

import com.transacsim.config.AppConfig;
import com.transacsim.db.TransactionDAO;
import com.transacsim.db.ValidationCaseDAO;
import com.transacsim.model.ValidationCase;
import com.transacsim.network.HostConnection;
import com.transacsim.reports.ExcelReportExporter;
import com.transacsim.reports.PDFReportExporter;
import com.transacsim.ui.UIConstants;
import com.transacsim.validator.RegressionRunner;
import com.transacsim.validator.ValidationEngine;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.*;
import java.awt.*;
import java.io.File;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * Regression Runner Window.
 * Load all validation cases, configure run options, execute, and view results.
 * Export to PDF and Excel.
 */
public class RegressionWindow extends JFrame {

    private final HostConnection connection;
    private final ValidationCaseDAO vcDao = new ValidationCaseDAO();
    private final TransactionDAO txDao = new TransactionDAO();
    private final TransactionDAO txdao = new TransactionDAO();

    private JTable resultsTable;
    private ResultsTableModel tableModel;
    private JTextArea logArea;
    private JLabel summaryLabel;
    private JProgressBar progressBar;
    private JButton runBtn, stopBtn, exportPdfBtn, exportXlsBtn;
    private JSpinner concurrencySpinner;
    private JRadioButton seqBtn, concBtn;

    private RegressionRunner runner;
    private RegressionRunner.RegressionReport lastReport;
    private List<ValidationCase> loadedCases = new ArrayList<>();

    public RegressionWindow(HostConnection connection, Frame parent) {
        super("Regression Runner — " + connection.getProfile().getName());
        this.connection = connection;
        initUI();
        loadCases();
        setSize(1200, 780);
        setMinimumSize(new Dimension(900, 600));
        setLocationRelativeTo(parent);
    }

    private void initUI() {
        setLayout(new BorderLayout());

        // Header
        JPanel header = new JPanel(new BorderLayout());
        header.setBackground(UIConstants.COLOR_HEADER_BG);
        header.setBorder(new EmptyBorder(10, 16, 10, 16));
        JLabel title = new JLabel("🔁  Regression Runner");
        title.setFont(UIConstants.FONT_TITLE);
        title.setForeground(UIConstants.COLOR_INFO);
        header.add(title, BorderLayout.WEST);
        add(header, BorderLayout.NORTH);

        // Toolbar
        add(buildToolbar(), BorderLayout.NORTH);

        // Main split
        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT);
        split.setDividerLocation(480);
        split.setBorder(null);
        split.setTopComponent(buildResultsPanel());
        split.setBottomComponent(buildLogPanel());
        add(split, BorderLayout.CENTER);

        // Status bar
        JPanel statusBar = new JPanel(new BorderLayout());
        statusBar.setBackground(UIConstants.COLOR_HEADER_BG);
        statusBar.setBorder(new EmptyBorder(4, 12, 4, 12));
        statusBar.setPreferredSize(new Dimension(0, 28));
        summaryLabel = new JLabel("Load cases and press Run");
        summaryLabel.setFont(UIConstants.FONT_SMALL);
        summaryLabel.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        progressBar = new JProgressBar();
        progressBar.setStringPainted(true);
        progressBar.setPreferredSize(new Dimension(200, 16));
        statusBar.add(summaryLabel, BorderLayout.WEST);
        statusBar.add(progressBar, BorderLayout.EAST);
        add(statusBar, BorderLayout.SOUTH);
    }

    private JToolBar buildToolbar() {
        JToolBar tb = new JToolBar();
        tb.setFloatable(false);
        tb.setBackground(UIConstants.COLOR_HEADER_BG);
        tb.setBorder(new EmptyBorder(6, 10, 6, 10));

        runBtn = toolBtn("▶  Run Regression", UIConstants.COLOR_SUCCESS);
        runBtn.addActionListener(e -> startRegression());

        stopBtn = toolBtn("■  Stop", UIConstants.COLOR_DANGER);
        stopBtn.setEnabled(false);
        stopBtn.addActionListener(e -> stopRegression());

        JButton reloadBtn = toolBtn("↺  Reload Cases", UIConstants.COLOR_ACCENT);
        reloadBtn.addActionListener(e -> loadCases());

        exportPdfBtn = toolBtn("📄 Export PDF", UIConstants.COLOR_DANGER);
        exportPdfBtn.setEnabled(false);
        exportPdfBtn.addActionListener(e -> exportPDF());

        exportXlsBtn = toolBtn("📊 Export Excel", UIConstants.COLOR_SUCCESS);
        exportXlsBtn.setEnabled(false);
        exportXlsBtn.addActionListener(e -> exportExcel());

        // Run mode
        seqBtn = new JRadioButton("Sequential");
        concBtn = new JRadioButton("Concurrent");
        seqBtn.setOpaque(false);
        concBtn.setOpaque(false);
        seqBtn.setFont(UIConstants.FONT_SMALL);
        concBtn.setFont(UIConstants.FONT_SMALL);
        seqBtn.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        concBtn.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        ButtonGroup modeGroup = new ButtonGroup();
        modeGroup.add(seqBtn);
        modeGroup.add(concBtn);
        seqBtn.setSelected(true);

        JLabel concLabel = new JLabel("  Threads:");
        concLabel.setFont(UIConstants.FONT_SMALL);
        concLabel.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        concurrencySpinner = new JSpinner(new SpinnerNumberModel(4, 1, 50, 1));
        concurrencySpinner.setPreferredSize(new Dimension(55, 24));

        tb.add(runBtn);
        tb.add(stopBtn);
        tb.addSeparator();
        tb.add(reloadBtn);
        tb.addSeparator();
        tb.add(seqBtn);
        tb.add(concBtn);
        tb.add(concLabel);
        tb.add(concurrencySpinner);
        tb.addSeparator();
        tb.add(exportPdfBtn);
        tb.add(exportXlsBtn);

        return tb;
    }

    private JPanel buildResultsPanel() {
        JPanel panel = new JPanel(new BorderLayout());
        panel.setBackground(UIConstants.COLOR_PANEL_BG);

        JLabel title = new JLabel("  Results");
        title.setFont(UIConstants.FONT_SECTION);
        title.setForeground(UIConstants.COLOR_TEXT_PRIMARY);
        title.setBorder(new EmptyBorder(6, 8, 6, 8));
        title.setOpaque(true);
        title.setBackground(UIConstants.COLOR_HEADER_BG);
        panel.add(title, BorderLayout.NORTH);

        tableModel = new ResultsTableModel();
        resultsTable = new JTable(tableModel);
        resultsTable.setFont(UIConstants.FONT_SMALL);
        resultsTable.setRowHeight(30);
        resultsTable.setShowGrid(false);
        resultsTable.setBackground(UIConstants.COLOR_PANEL_BG);
        resultsTable.setForeground(UIConstants.COLOR_TEXT_PRIMARY);
        resultsTable.getTableHeader().setBackground(UIConstants.COLOR_TABLE_HEADER);
        resultsTable.getTableHeader().setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        resultsTable.getTableHeader().setFont(UIConstants.FONT_SMALL);
        resultsTable.setSelectionBackground(UIConstants.COLOR_TABLE_SELECTED);

        resultsTable.getColumnModel().getColumn(0).setMaxWidth(40);
        resultsTable.getColumnModel().getColumn(0).setCellRenderer(new ResultIconCellRenderer());
        resultsTable.getColumnModel().getColumn(2).setMaxWidth(90);
        resultsTable.getColumnModel().getColumn(3).setMaxWidth(90);
        resultsTable.getColumnModel().getColumn(4).setMaxWidth(90);

        resultsTable.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean f, int r, int c) {
                Component comp = super.getTableCellRendererComponent(t, v, sel, f, r, c);
                if (!sel) comp.setBackground(r % 2 == 0 ? UIConstants.COLOR_PANEL_BG : UIConstants.COLOR_TABLE_ROW_ALT);
                setBorder(new EmptyBorder(0, 8, 0, 8));
                return comp;
            }
        });

        JScrollPane scroll = new JScrollPane(resultsTable);
        scroll.setBorder(null);
        panel.add(scroll, BorderLayout.CENTER);
        return panel;
    }

    private JPanel buildLogPanel() {
        JPanel panel = new JPanel(new BorderLayout());
        panel.setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, UIConstants.COLOR_BORDER));

        JLabel title = new JLabel("  Run Log");
        title.setFont(UIConstants.FONT_SMALL);
        title.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        title.setBorder(new EmptyBorder(5, 8, 5, 8));
        title.setOpaque(true);
        title.setBackground(UIConstants.COLOR_HEADER_BG);
        panel.add(title, BorderLayout.NORTH);

        logArea = new JTextArea();
        logArea.setFont(UIConstants.FONT_MONO_SMALL);
        logArea.setEditable(false);
        logArea.setBackground(new Color(20, 21, 23));
        logArea.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        logArea.setBorder(new EmptyBorder(4, 8, 4, 8));

        panel.add(new JScrollPane(logArea), BorderLayout.CENTER);
        return panel;
    }

    // ---- Logic ----

    private void startRegression() {
        if (loadedCases.isEmpty()) {
            JOptionPane.showMessageDialog(this, "No validation cases loaded.");
            return;
        }

        tableModel.clearResults();
        runner = new RegressionRunner(connection);

        runner.setOnCaseComplete(result -> SwingUtilities.invokeLater(() -> {
            tableModel.addResult(result);
            resultsTable.scrollRectToVisible(resultsTable.getCellRect(tableModel.getRowCount() - 1, 0, true));
            updateProgress();
        }));

        runner.setOnComplete(report -> SwingUtilities.invokeLater(() -> {
            lastReport = report;
            runBtn.setEnabled(true);
            stopBtn.setEnabled(false);
            exportPdfBtn.setEnabled(true);
            exportXlsBtn.setEnabled(true);
            progressBar.setValue(100);
            progressBar.setString("Complete");
            summaryLabel.setText(String.format(
                "Complete — %d/%d passed (%.1f%%) | Avg: %.0fms | Duration: %ds",
                report.passCount(), report.totalCount(), report.passRate(),
                report.avgResponseMs(), report.durationMs() / 1000));
        }));

        runner.setOnProgress(msg -> SwingUtilities.invokeLater(() -> {
            logArea.append(msg + "\n");
            logArea.setCaretPosition(logArea.getDocument().getLength());
        }));

        runBtn.setEnabled(false);
        stopBtn.setEnabled(true);
        exportPdfBtn.setEnabled(false);
        exportXlsBtn.setEnabled(false);
        progressBar.setValue(0);
        progressBar.setString("Running...");

        // Load transactions into cases
        List<ValidationCase> toRun = new ArrayList<>(loadedCases);
        boolean concurrent = concBtn.isSelected();
        int concurrency = (Integer) concurrencySpinner.getValue();

        new Thread(() -> {
            try {
                for (ValidationCase vc : toRun) {
                    if (vc.getTransactionId() != null) {
                        txDao.findById(vc.getTransactionId()).ifPresent(vc::setTransaction);
                    }
                }
            } catch (Exception e) { log("Load error: " + e.getMessage()); }

            if (concurrent) runner.runConcurrent(toRun, concurrency);
            else runner.runSequential(toRun);
        }, "RegressionRunner").start();
    }

    private void stopRegression() {
        if (runner != null) runner.abort();
        runBtn.setEnabled(true);
        stopBtn.setEnabled(false);
        log("⚠ Regression stopped by user");
    }

    private void updateProgress() {
        int done = tableModel.getRowCount();
        int total = loadedCases.size();
        if (total > 0) {
            int pct = (done * 100) / total;
            progressBar.setValue(pct);
            progressBar.setString(done + "/" + total);
        }
    }

    private void loadCases() {
        SwingWorker<List<ValidationCase>, Void> w = new SwingWorker<>() {
            protected List<ValidationCase> doInBackground() throws Exception { return vcDao.findAll(); }
            protected void done() {
                try {
                    loadedCases = get();
                    tableModel.setLoadedCases(loadedCases);
                    summaryLabel.setText(loadedCases.size() + " cases loaded. Press Run to start.");
                    log("Loaded " + loadedCases.size() + " validation cases");
                } catch (Exception e) { log("Load error: " + e.getMessage()); }
            }
        };
        w.execute();
    }

    private void exportPDF() {
        if (lastReport == null) return;
        JFileChooser fc = new JFileChooser(AppConfig.getInstance().get("export.dir", "exports"));
        fc.setSelectedFile(new File("regression_report_" +
            LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")) + ".pdf"));
        if (fc.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
            SwingWorker<File, Void> w = new SwingWorker<>() {
                protected File doInBackground() throws Exception {
                    return new PDFReportExporter().exportRegressionReport(lastReport, fc.getSelectedFile().getAbsolutePath());
                }
                protected void done() {
                    try { get(); log("✓ PDF exported: " + fc.getSelectedFile().getName()); }
                    catch (Exception e) { log("✗ PDF export error: " + e.getMessage()); }
                }
            };
            w.execute();
        }
    }

    private void exportExcel() {
        if (lastReport == null) return;
        JFileChooser fc = new JFileChooser(AppConfig.getInstance().get("export.dir", "exports"));
        fc.setSelectedFile(new File("regression_report_" +
            LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")) + ".xlsx"));
        if (fc.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
            SwingWorker<File, Void> w = new SwingWorker<>() {
                protected File doInBackground() throws Exception {
                    return new ExcelReportExporter().exportRegressionReport(lastReport, fc.getSelectedFile().getAbsolutePath());
                }
                protected void done() {
                    try { get(); log("✓ Excel exported: " + fc.getSelectedFile().getName()); }
                    catch (Exception e) { log("✗ Excel export error: " + e.getMessage()); }
                }
            };
            w.execute();
        }
    }

    private void log(String msg) {
        SwingUtilities.invokeLater(() -> {
            logArea.append(msg + "\n");
            logArea.setCaretPosition(logArea.getDocument().getLength());
        });
    }

    private JButton toolBtn(String text, Color color) {
        JButton btn = new JButton(text);
        btn.setFont(UIConstants.FONT_BUTTON);
        btn.setForeground(color);
        btn.setBorder(new EmptyBorder(5, 10, 5, 10));
        btn.setFocusPainted(false);
        btn.setContentAreaFilled(false);
        btn.addMouseListener(new java.awt.event.MouseAdapter() {
            public void mouseEntered(java.awt.event.MouseEvent e) { btn.setContentAreaFilled(true); }
            public void mouseExited(java.awt.event.MouseEvent e) { btn.setContentAreaFilled(false); }
        });
        return btn;
    }

    // ---- Table Models ----

    static class ResultsTableModel extends AbstractTableModel {
        private final String[] cols = {"", "Case Name", "Result", "Time (ms)", "Mismatches", "Error"};
        private final List<ValidationEngine.ValidationCaseResult> results = new ArrayList<>();
        private List<ValidationCase> loadedCases = new ArrayList<>();

        void addResult(ValidationEngine.ValidationCaseResult r) { results.add(r); fireTableRowsInserted(results.size()-1, results.size()-1); }
        void clearResults() { results.clear(); fireTableDataChanged(); }
        void setLoadedCases(List<ValidationCase> cases) { loadedCases = cases; clearResults(); }

        @Override public int getRowCount() { return results.size(); }
        @Override public int getColumnCount() { return cols.length; }
        @Override public String getColumnName(int c) { return cols[c]; }

        @Override public Object getValueAt(int r, int c) {
            ValidationEngine.ValidationCaseResult res = results.get(r);
            return switch (c) {
                case 0 -> res.result();
                case 1 -> res.validationCase().getName();
                case 2 -> res.result().name();
                case 3 -> res.responseTimeMs();
                case 4 -> res.mismatches().size();
                case 5 -> res.errorMessage() != null ? res.errorMessage() : "";
                default -> "";
            };
        }
    }

    static class ResultIconCellRenderer extends DefaultTableCellRenderer {
        @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean f, int r, int c) {
            JLabel lbl = new JLabel();
            lbl.setHorizontalAlignment(SwingConstants.CENTER);
            lbl.setFont(new Font("Segoe UI Emoji", Font.PLAIN, 16));
            if (v instanceof ValidationCase.Result result) {
                switch (result) {
                    case PASS  -> { lbl.setText("✓"); lbl.setForeground(UIConstants.COLOR_SUCCESS); }
                    case FAIL  -> { lbl.setText("✗"); lbl.setForeground(UIConstants.COLOR_DANGER); lbl.setOpaque(true); lbl.setBackground(new Color(70, 20, 20)); }
                    case ERROR -> { lbl.setText("!"); lbl.setForeground(UIConstants.COLOR_WARNING); }
                    default    -> { lbl.setText("○"); lbl.setForeground(UIConstants.COLOR_TEXT_MUTED); }
                }
            }
            return lbl;
        }
    }
}
