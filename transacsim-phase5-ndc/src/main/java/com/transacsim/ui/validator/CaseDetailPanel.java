package com.transacsim.ui.validator;

import com.transacsim.config.AppConfig;
import com.transacsim.model.ValidationCase;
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
import java.util.List;

/**
 * Right-panel that shows the detail of a single validation case:
 * - Case metadata
 * - Expected fields
 * - Last run mismatches
 * - Export buttons
 */
public class CaseDetailPanel extends JPanel {

    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final ValidationCase vc;

    public CaseDetailPanel(ValidationCase vc) {
        this.vc = vc;
        setLayout(new BorderLayout());
        setBackground(UIConstants.COLOR_PANEL_BG);
        build();
    }

    private void build() {
        // Header with result badge
        JPanel header = new JPanel(new BorderLayout());
        header.setBackground(UIConstants.COLOR_HEADER_BG);
        header.setBorder(new EmptyBorder(10, 14, 10, 14));

        JLabel name = new JLabel(vc.getName());
        name.setFont(UIConstants.FONT_SECTION);
        name.setForeground(UIConstants.COLOR_TEXT_PRIMARY);

        JLabel badge = createResultBadge(vc.getLastResult());
        header.add(name, BorderLayout.WEST);
        header.add(badge, BorderLayout.EAST);
        add(header, BorderLayout.NORTH);

        // Scrollable content
        JPanel content = new JPanel();
        content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
        content.setBorder(new EmptyBorder(12, 14, 12, 14));
        content.setBackground(UIConstants.COLOR_PANEL_BG);

        // Metadata
        content.add(sectionLabel("Case Info"));
        content.add(infoRow("Description", vc.getDescription() != null ? vc.getDescription() : "—"));
        content.add(infoRow("Transaction ID", vc.getTransactionId() != null ? "#" + vc.getTransactionId() : "—"));
        content.add(infoRow("Last Run", vc.getLastRun() != null ? vc.getLastRun().format(FMT) : "Never"));
        content.add(infoRow("Runs / Pass / Fail",
            vc.getRunCount() + " / " + vc.getPassCount() + " / " + vc.getFailCount()));
        content.add(infoRow("Pass Rate", String.format("%.1f%%", vc.getPassRate())));

        content.add(Box.createRigidArea(new Dimension(0, 14)));

        // Expected fields
        content.add(sectionLabel("Expected Response Fields"));
        if (vc.getExpectedFields().isEmpty()) {
            content.add(muted("No expected fields configured."));
        } else {
            JTable exTable = buildSimpleTable(
                new String[]{"Field", "Expected Value"},
                vc.getExpectedFields().entrySet().stream()
                    .map(e -> new Object[]{e.getKey(), e.getValue()})
                    .toArray(Object[][]::new)
            );
            content.add(tableInScroll(exTable, 120));
        }

        content.add(Box.createRigidArea(new Dimension(0, 14)));

        // Last mismatches
        if (!vc.getLastMismatches().isEmpty()) {
            content.add(sectionLabel("Last Run — Field Mismatches"));
            JTable mismatchTable = buildSimpleTable(
                new String[]{"Field", "Name", "Expected", "Actual"},
                vc.getLastMismatches().stream()
                    .map(m -> new Object[]{m.field(), m.fieldName(), m.expected(), m.actual()})
                    .toArray(Object[][]::new)
            );
            // Color actual column red
            mismatchTable.getColumnModel().getColumn(3).setCellRenderer(new DefaultTableCellRenderer() {
                @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean f, int r, int c) {
                    Component comp = super.getTableCellRendererComponent(t, v, sel, f, r, c);
                    comp.setForeground(UIConstants.COLOR_DANGER);
                    return comp;
                }
            });
            content.add(tableInScroll(mismatchTable, 140));
        }

        content.add(Box.createRigidArea(new Dimension(0, 16)));

        // Export buttons
        content.add(sectionLabel("Export"));
        JPanel exportBtns = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        exportBtns.setOpaque(false);
        exportBtns.setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));

        JButton pdfBtn = new JButton("📄 Export PDF");
        pdfBtn.setFont(UIConstants.FONT_BUTTON);
        pdfBtn.setForeground(UIConstants.COLOR_DANGER);
        pdfBtn.addActionListener(e -> exportPDF());

        JButton xlsBtn = new JButton("📊 Export Excel");
        xlsBtn.setFont(UIConstants.FONT_BUTTON);
        xlsBtn.setForeground(UIConstants.COLOR_SUCCESS);
        xlsBtn.addActionListener(e -> exportExcel());

        exportBtns.add(pdfBtn);
        exportBtns.add(xlsBtn);
        content.add(exportBtns);

        add(new JScrollPane(content), BorderLayout.CENTER);
    }

    private JLabel createResultBadge(ValidationCase.Result result) {
        String text; Color color;
        switch (result) {
            case PASS  -> { text = "✓ PASS";   color = UIConstants.COLOR_SUCCESS; }
            case FAIL  -> { text = "✗ FAIL";   color = UIConstants.COLOR_DANGER;  }
            case ERROR -> { text = "! ERROR";  color = UIConstants.COLOR_WARNING; }
            default    -> { text = "○ PENDING"; color = UIConstants.COLOR_TEXT_MUTED; }
        }
        JLabel lbl = new JLabel(text);
        lbl.setFont(UIConstants.FONT_MONO_SMALL);
        lbl.setForeground(color);
        lbl.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createLineBorder(color, 1, true),
            new EmptyBorder(3, 10, 3, 10)
        ));
        return lbl;
    }

    private JPanel sectionLabel(String text) {
        JPanel p = new JPanel(new BorderLayout());
        p.setOpaque(false);
        p.setMaximumSize(new Dimension(Integer.MAX_VALUE, 28));
        JLabel lbl = new JLabel(text);
        lbl.setFont(UIConstants.FONT_SECTION);
        lbl.setForeground(UIConstants.COLOR_TEXT_PRIMARY);
        p.add(lbl, BorderLayout.WEST);
        JSeparator sep = new JSeparator();
        sep.setForeground(UIConstants.COLOR_BORDER);
        p.add(sep, BorderLayout.SOUTH);
        return p;
    }

    private JPanel infoRow(String label, String value) {
        JPanel row = new JPanel(new BorderLayout());
        row.setOpaque(false);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 24));
        row.setBorder(new EmptyBorder(2, 0, 2, 0));
        JLabel lbl = new JLabel(label + ":  ");
        lbl.setFont(UIConstants.FONT_SMALL);
        lbl.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        lbl.setPreferredSize(new Dimension(130, 0));
        JLabel val = new JLabel(value);
        val.setFont(UIConstants.FONT_MONO_SMALL);
        val.setForeground(UIConstants.COLOR_TEXT_PRIMARY);
        row.add(lbl, BorderLayout.WEST);
        row.add(val, BorderLayout.CENTER);
        return row;
    }

    private JLabel muted(String text) {
        JLabel lbl = new JLabel(text);
        lbl.setFont(UIConstants.FONT_SMALL);
        lbl.setForeground(UIConstants.COLOR_TEXT_MUTED);
        return lbl;
    }

    private JTable buildSimpleTable(String[] cols, Object[][] data) {
        JTable table = new JTable(new DefaultTableModel(data, cols) {
            @Override public boolean isCellEditable(int r, int c) { return false; }
        });
        table.setFont(UIConstants.FONT_MONO_SMALL);
        table.setRowHeight(24);
        table.setShowGrid(false);
        table.setBackground(UIConstants.COLOR_PANEL_BG);
        table.setForeground(UIConstants.COLOR_TEXT_PRIMARY);
        table.getTableHeader().setBackground(UIConstants.COLOR_TABLE_HEADER);
        table.getTableHeader().setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        table.getTableHeader().setFont(UIConstants.FONT_SMALL);
        table.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean f, int r, int c) {
                Component comp = super.getTableCellRendererComponent(t, v, sel, f, r, c);
                if (!sel) comp.setBackground(r % 2 == 0 ? UIConstants.COLOR_PANEL_BG : UIConstants.COLOR_TABLE_ROW_ALT);
                comp.setForeground(c == 0 ? UIConstants.COLOR_ACCENT : UIConstants.COLOR_TEXT_PRIMARY);
                setBorder(new EmptyBorder(0, 6, 0, 6));
                return comp;
            }
        });
        return table;
    }

    private JScrollPane tableInScroll(JTable table, int height) {
        JScrollPane sp = new JScrollPane(table);
        sp.setBorder(BorderFactory.createLineBorder(UIConstants.COLOR_BORDER));
        sp.setMaximumSize(new Dimension(Integer.MAX_VALUE, height));
        sp.setPreferredSize(new Dimension(0, height));
        return sp;
    }

    private void exportPDF() {
        if (vc.getLastResult() == ValidationCase.Result.PENDING) {
            JOptionPane.showMessageDialog(this, "Run the case first before exporting.");
            return;
        }
        JFileChooser fc = new JFileChooser(AppConfig.getInstance().get("export.dir", "exports"));
        fc.setSelectedFile(new File("validation_" + vc.getId() + ".pdf"));
        if (fc.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
            SwingWorker<File, Void> w = new SwingWorker<>() {
                protected File doInBackground() throws Exception {
                    PDFReportExporter exporter = new PDFReportExporter();
                    // Build a minimal result for export
                    ValidationEngine.ValidationCaseResult result = new ValidationEngine.ValidationCaseResult(
                        vc, vc.getLastResult(), vc.getLastMismatches(),
                        vc.getLastResponseTimeMs(), null, null, vc.getLastErrorMessage());
                    return exporter.exportValidationCase(result, fc.getSelectedFile().getAbsolutePath());
                }
                protected void done() {
                    try {
                        get();
                        JOptionPane.showMessageDialog(CaseDetailPanel.this, "PDF exported successfully.");
                    } catch (Exception e) {
                        JOptionPane.showMessageDialog(CaseDetailPanel.this, "Export error: " + e.getMessage(),
                            "Error", JOptionPane.ERROR_MESSAGE);
                    }
                }
            };
            w.execute();
        }
    }

    private void exportExcel() {
        JOptionPane.showMessageDialog(this, "Excel export is available from the Regression Runner after running a full suite.");
    }
}
