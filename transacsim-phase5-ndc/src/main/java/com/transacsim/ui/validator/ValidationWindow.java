package com.transacsim.ui.validator;

import com.transacsim.db.TransactionDAO;
import com.transacsim.db.ValidationCaseDAO;
import com.transacsim.model.Transaction;
import com.transacsim.model.ValidationCase;
import com.transacsim.network.HostConnection;
import com.transacsim.ui.UIConstants;
import com.transacsim.validator.ValidationEngine;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.*;
import java.awt.*;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Validation Module Window.
 * Create/edit validation cases, run them, see pass/fail results with icons.
 */
public class ValidationWindow extends JFrame {

    private final HostConnection connection;
    private final ValidationCaseDAO vcDao = new ValidationCaseDAO();
    private final TransactionDAO txDao = new TransactionDAO();

    private JTable caseTable;
    private CaseTableModel tableModel;
    private JPanel detailPanel;
    private JLabel resultSummaryLabel;
    private JTextArea logArea;
    private List<ValidationCase> cases = new ArrayList<>();

    public ValidationWindow(HostConnection connection, Frame parent) {
        super("Validation Module — " + connection.getProfile().getName());
        this.connection = connection;
        initUI();
        loadCases();
        setSize(1300, 820);
        setMinimumSize(new Dimension(900, 600));
        setLocationRelativeTo(parent);
    }

    private void initUI() {
        setLayout(new BorderLayout());

        // Header
        JPanel header = new JPanel(new BorderLayout());
        header.setBackground(UIConstants.COLOR_HEADER_BG);
        header.setBorder(new EmptyBorder(10, 16, 10, 16));
        JLabel title = new JLabel("✓  Validation Module");
        title.setFont(UIConstants.FONT_TITLE);
        title.setForeground(UIConstants.COLOR_SUCCESS);
        header.add(title, BorderLayout.WEST);
        add(header, BorderLayout.NORTH);

        // Main layout
        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT);
        split.setDividerLocation(500);
        split.setBorder(null);
        split.setLeftComponent(buildCaseListPanel());
        split.setRightComponent(buildDetailPanel());
        add(split, BorderLayout.CENTER);

        // Bottom log
        add(buildLogPanel(), BorderLayout.SOUTH);
    }

    private JPanel buildCaseListPanel() {
        JPanel panel = new JPanel(new BorderLayout());
        panel.setBackground(UIConstants.COLOR_PANEL_BG);

        // Toolbar
        JToolBar toolbar = new JToolBar();
        toolbar.setFloatable(false);
        toolbar.setBackground(UIConstants.COLOR_HEADER_BG);
        toolbar.setBorder(new EmptyBorder(5, 8, 5, 8));

        JButton newBtn = toolbarBtn("+ New Case", UIConstants.COLOR_SUCCESS);
        newBtn.addActionListener(e -> newCase());

        JButton runSelectedBtn = toolbarBtn("▶ Run Selected", UIConstants.COLOR_ACCENT);
        runSelectedBtn.addActionListener(e -> runSelected());

        JButton runAllBtn = toolbarBtn("▶▶ Run All", UIConstants.COLOR_WARNING);
        runAllBtn.addActionListener(e -> runAll());

        JButton deleteBtn = toolbarBtn("✕ Delete", UIConstants.COLOR_DANGER);
        deleteBtn.addActionListener(e -> deleteSelected());

        toolbar.add(newBtn);
        toolbar.addSeparator();
        toolbar.add(runSelectedBtn);
        toolbar.add(runAllBtn);
        toolbar.addSeparator();
        toolbar.add(deleteBtn);

        // Summary
        resultSummaryLabel = new JLabel("  No cases loaded");
        resultSummaryLabel.setFont(UIConstants.FONT_SMALL);
        resultSummaryLabel.setForeground(UIConstants.COLOR_TEXT_MUTED);
        toolbar.add(Box.createHorizontalGlue());
        toolbar.add(resultSummaryLabel);

        panel.add(toolbar, BorderLayout.NORTH);

        // Table
        tableModel = new CaseTableModel();
        caseTable = new JTable(tableModel);
        caseTable.setFont(UIConstants.FONT_SMALL);
        caseTable.setRowHeight(32);
        caseTable.setShowGrid(false);
        caseTable.setBackground(UIConstants.COLOR_PANEL_BG);
        caseTable.setForeground(UIConstants.COLOR_TEXT_PRIMARY);
        caseTable.getTableHeader().setBackground(UIConstants.COLOR_TABLE_HEADER);
        caseTable.getTableHeader().setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        caseTable.getTableHeader().setFont(UIConstants.FONT_SMALL);
        caseTable.setSelectionBackground(UIConstants.COLOR_TABLE_SELECTED);
        caseTable.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);

        // Result icon renderer
        caseTable.getColumnModel().getColumn(0).setMaxWidth(40);
        caseTable.getColumnModel().getColumn(0).setCellRenderer(new ResultIconRenderer());
        caseTable.getColumnModel().getColumn(3).setMaxWidth(70);
        caseTable.getColumnModel().getColumn(4).setMaxWidth(80);

        caseTable.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                int row = caseTable.getSelectedRow();
                if (row >= 0) loadCaseDetail(cases.get(row));
            }
        });

        JScrollPane scroll = new JScrollPane(caseTable);
        scroll.setBorder(null);
        panel.add(scroll, BorderLayout.CENTER);

        return panel;
    }

    private JPanel buildDetailPanel() {
        detailPanel = new JPanel(new BorderLayout());
        detailPanel.setBackground(UIConstants.COLOR_PANEL_BG);
        detailPanel.setBorder(BorderFactory.createMatteBorder(0, 1, 0, 0, UIConstants.COLOR_BORDER));

        JLabel placeholder = new JLabel("Select a case to view details");
        placeholder.setForeground(UIConstants.COLOR_TEXT_MUTED);
        placeholder.setFont(UIConstants.FONT_BODY);
        placeholder.setHorizontalAlignment(SwingConstants.CENTER);
        detailPanel.add(placeholder, BorderLayout.CENTER);

        return detailPanel;
    }

    private JPanel buildLogPanel() {
        JPanel panel = new JPanel(new BorderLayout());
        panel.setPreferredSize(new Dimension(0, 130));
        panel.setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, UIConstants.COLOR_BORDER));

        JPanel header = new JPanel(new BorderLayout());
        header.setBackground(UIConstants.COLOR_HEADER_BG);
        header.setBorder(new EmptyBorder(4, 12, 4, 12));
        JLabel title = new JLabel("Run Log");
        title.setFont(UIConstants.FONT_SMALL);
        title.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        header.add(title, BorderLayout.WEST);

        JButton clearBtn = new JButton("Clear");
        clearBtn.setFont(UIConstants.FONT_SMALL);
        clearBtn.addActionListener(e -> logArea.setText(""));
        header.add(clearBtn, BorderLayout.EAST);
        panel.add(header, BorderLayout.NORTH);

        logArea = new JTextArea();
        logArea.setFont(UIConstants.FONT_MONO_SMALL);
        logArea.setEditable(false);
        logArea.setBackground(new Color(22, 23, 25));
        logArea.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        panel.add(new JScrollPane(logArea), BorderLayout.CENTER);

        return panel;
    }

    // ---- Case Management ----

    private void newCase() {
        try {
            List<Transaction> txList = txDao.findAll(null, null);
            if (txList.isEmpty()) {
                JOptionPane.showMessageDialog(this, "No transactions in DB. Create transactions first.");
                return;
            }
            NewCaseDialog dialog = new NewCaseDialog(this, txList);
            dialog.setVisible(true);
            if (dialog.getResult() != null) {
                vcDao.save(dialog.getResult());
                loadCases();
                appendLog("✓ Created: " + dialog.getResult().getName());
            }
        } catch (Exception e) {
            appendLog("✗ Error: " + e.getMessage());
        }
    }

    private void runSelected() {
        int[] rows = caseTable.getSelectedRows();
        if (rows.length == 0) return;
        List<ValidationCase> selected = new ArrayList<>();
        for (int row : rows) selected.add(cases.get(row));
        runCases(selected);
    }

    private void runAll() {
        if (cases.isEmpty()) return;
        runCases(new ArrayList<>(cases));
    }

    private void runCases(List<ValidationCase> toRun) {
        ValidationEngine engine = new ValidationEngine(connection);

        SwingWorker<Void, ValidationEngine.ValidationCaseResult> worker = new SwingWorker<>() {
            protected Void doInBackground() throws Exception {
                // Load transactions
                for (ValidationCase vc : toRun) {
                    if (vc.getTransactionId() != null) {
                        txDao.findById(vc.getTransactionId()).ifPresent(vc::setTransaction);
                    }
                }
                for (ValidationCase vc : toRun) {
                    ValidationEngine.ValidationCaseResult result = engine.runCase(vc);
                    publish(result);
                }
                return null;
            }

            protected void process(List<ValidationEngine.ValidationCaseResult> results) {
                for (ValidationEngine.ValidationCaseResult r : results) {
                    String icon = r.isPassed() ? "✓" : "✗";
                    String color = r.isPassed() ? "PASS" : "FAIL";
                    appendLog(icon + " [" + color + "] " + r.validationCase().getName()
                        + " | " + r.responseTimeMs() + "ms"
                        + (r.mismatches().isEmpty() ? "" : " | Mismatches: " + r.mismatches().size()));
                }
                tableModel.fireTableDataChanged();
                updateSummary();
            }

            protected void done() {
                try { get(); }
                catch (Exception e) { appendLog("✗ Run error: " + e.getMessage()); }
            }
        };
        worker.execute();
    }

    private void deleteSelected() {
        int row = caseTable.getSelectedRow();
        if (row < 0) return;
        ValidationCase vc = cases.get(row);
        int confirm = JOptionPane.showConfirmDialog(this,
            "Delete case: " + vc.getName() + "?", "Delete", JOptionPane.YES_NO_OPTION);
        if (confirm == JOptionPane.YES_OPTION) {
            try {
                vcDao.delete(vc.getId());
                loadCases();
                appendLog("Deleted: " + vc.getName());
            } catch (Exception e) {
                appendLog("✗ Delete error: " + e.getMessage());
            }
        }
    }

    private void loadCaseDetail(ValidationCase vc) {
        detailPanel.removeAll();
        detailPanel.add(new CaseDetailPanel(vc), BorderLayout.CENTER);
        detailPanel.revalidate();
        detailPanel.repaint();
    }

    private void loadCases() {
        SwingWorker<List<ValidationCase>, Void> w = new SwingWorker<>() {
            protected List<ValidationCase> doInBackground() throws Exception { return vcDao.findAll(); }
            protected void done() {
                try {
                    cases = get();
                    tableModel.setCases(cases);
                    updateSummary();
                } catch (Exception e) { appendLog("Load error: " + e.getMessage()); }
            }
        };
        w.execute();
    }

    private void updateSummary() {
        long pass = cases.stream().filter(c -> c.getLastResult() == ValidationCase.Result.PASS).count();
        long fail = cases.stream().filter(c -> c.getLastResult() == ValidationCase.Result.FAIL).count();
        resultSummaryLabel.setText(String.format("  %d total | ✓ %d pass | ✗ %d fail", cases.size(), pass, fail));
    }

    private void appendLog(String msg) {
        SwingUtilities.invokeLater(() -> {
            logArea.append(msg + "\n");
            logArea.setCaretPosition(logArea.getDocument().getLength());
        });
    }

    private JButton toolbarBtn(String text, Color color) {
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

    // ---- Table Model ----

    static class CaseTableModel extends AbstractTableModel {
        private final String[] cols = {"", "Case Name", "Transaction", "Runs", "Pass%", "Last Result"};
        private List<ValidationCase> cases = new ArrayList<>();
        void setCases(List<ValidationCase> c) { cases = c; fireTableDataChanged(); }
        @Override public int getRowCount() { return cases.size(); }
        @Override public int getColumnCount() { return cols.length; }
        @Override public String getColumnName(int c) { return cols[c]; }
        @Override public Object getValueAt(int r, int c) {
            ValidationCase vc = cases.get(r);
            return switch (c) {
                case 0 -> vc.getLastResult();
                case 1 -> vc.getName();
                case 2 -> vc.getTransactionId() != null ? "TX#" + vc.getTransactionId() : "—";
                case 3 -> vc.getRunCount();
                case 4 -> String.format("%.0f%%", vc.getPassRate());
                case 5 -> vc.getLastRun() != null ? vc.getLastRun().toString().substring(0, 16) : "Never";
                default -> "";
            };
        }
    }

    // ---- Result Icon Renderer ----

    static class ResultIconRenderer extends DefaultTableCellRenderer {
        @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean f, int row, int col) {
            JLabel lbl = new JLabel();
            lbl.setHorizontalAlignment(SwingConstants.CENTER);
            lbl.setFont(new Font("Segoe UI Emoji", Font.PLAIN, 16));
            if (v instanceof ValidationCase.Result result) {
                switch (result) {
                    case PASS  -> { lbl.setText("✓"); lbl.setForeground(UIConstants.COLOR_SUCCESS); }
                    case FAIL  -> { lbl.setText("✗"); lbl.setForeground(UIConstants.COLOR_DANGER); lbl.setBackground(new Color(80, 20, 20)); lbl.setOpaque(true); }
                    case ERROR -> { lbl.setText("!"); lbl.setForeground(UIConstants.COLOR_WARNING); }
                    default    -> { lbl.setText("○"); lbl.setForeground(UIConstants.COLOR_TEXT_MUTED); }
                }
            }
            return lbl;
        }
    }
}
