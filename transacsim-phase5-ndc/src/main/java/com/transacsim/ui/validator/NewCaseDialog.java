package com.transacsim.ui.validator;

import com.transacsim.model.Transaction;
import com.transacsim.model.ValidationCase;
import com.transacsim.protocol.MessageParser;
import com.transacsim.protocol.ParserRegistry;
import com.transacsim.ui.UIConstants;
import net.miginfocom.swing.MigLayout;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.*;
import java.awt.*;
import java.util.*;
import java.util.List;

/**
 * Dialog to create/edit a validation case.
 * User selects a transaction, then configures which response fields to validate and their expected values.
 */
public class NewCaseDialog extends JDialog {

    private ValidationCase result;
    private final List<Transaction> transactions;

    private JTextField nameField;
    private JTextArea descField;
    private JComboBox<Transaction> txCombo;
    private JTable expectedTable;
    private ExpectedFieldTableModel tableModel;
    private JLabel hintLabel;

    public NewCaseDialog(Frame parent, List<Transaction> transactions) {
        super(parent, "New Validation Case", true);
        this.transactions = transactions;
        initUI();
        setSize(750, 620);
        setMinimumSize(new Dimension(600, 500));
        setLocationRelativeTo(parent);
    }

    private void initUI() {
        setLayout(new BorderLayout());

        // Header
        JPanel header = new JPanel(new BorderLayout());
        header.setBackground(UIConstants.COLOR_HEADER_BG);
        header.setBorder(new EmptyBorder(10, 14, 10, 14));
        JLabel title = new JLabel("Create Validation Case");
        title.setFont(UIConstants.FONT_SECTION);
        title.setForeground(UIConstants.COLOR_SUCCESS);
        header.add(title, BorderLayout.WEST);
        add(header, BorderLayout.NORTH);

        // Form
        JPanel form = new JPanel(new MigLayout("insets 16, fillx", "[120][grow]"));

        form.add(label("Case Name:"));
        nameField = new JTextField("New Validation Case");
        form.add(nameField, "growx, wrap");

        form.add(label("Description:"), "aligny top");
        descField = new JTextArea(2, 20);
        descField.setLineWrap(true);
        form.add(new JScrollPane(descField), "growx, wrap");

        form.add(label("Transaction:"));
        txCombo = new JComboBox<>(transactions.toArray(new Transaction[0]));
        txCombo.setRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> l, Object v, int i, boolean s, boolean f) {
                super.getListCellRendererComponent(l, v, i, s, f);
                if (v instanceof Transaction tx) setText("[" + tx.getMessageType() + "] " + tx.getName());
                return this;
            }
        });
        txCombo.addActionListener(e -> onTransactionSelected());
        form.add(txCombo, "growx, wrap 12");

        // Expected fields section
        form.add(new JLabel("Expected Response Fields:"), "span, gapbottom 4");

        hintLabel = new JLabel("  Select a transaction to see available fields. Edit 'Expected Value' column.");
        hintLabel.setFont(UIConstants.FONT_SMALL);
        hintLabel.setForeground(UIConstants.COLOR_TEXT_MUTED);
        form.add(hintLabel, "span, wrap 4");

        // Table of expected fields
        tableModel = new ExpectedFieldTableModel();
        expectedTable = new JTable(tableModel);
        expectedTable.setFont(UIConstants.FONT_MONO_SMALL);
        expectedTable.setRowHeight(26);
        expectedTable.setShowGrid(false);
        expectedTable.setBackground(UIConstants.COLOR_PANEL_BG);
        expectedTable.setForeground(UIConstants.COLOR_TEXT_PRIMARY);
        expectedTable.getTableHeader().setBackground(UIConstants.COLOR_TABLE_HEADER);
        expectedTable.getTableHeader().setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        expectedTable.setSelectionBackground(UIConstants.COLOR_TABLE_SELECTED);

        // Col widths
        expectedTable.getColumnModel().getColumn(0).setMaxWidth(45);
        expectedTable.getColumnModel().getColumn(0).setCellRenderer(new CheckboxRenderer());
        expectedTable.getColumnModel().getColumn(0).setCellEditor(new DefaultCellEditor(new JCheckBox()));
        expectedTable.getColumnModel().getColumn(1).setPreferredWidth(70);
        expectedTable.getColumnModel().getColumn(2).setPreferredWidth(160);
        expectedTable.getColumnModel().getColumn(3).setPreferredWidth(80);
        expectedTable.getColumnModel().getColumn(4).setPreferredWidth(140);

        // Row renderer
        expectedTable.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean f, int row, int col) {
                Component c = super.getTableCellRendererComponent(t, v, sel, f, row, col);
                if (!sel) {
                    c.setBackground(row % 2 == 0 ? UIConstants.COLOR_PANEL_BG : UIConstants.COLOR_TABLE_ROW_ALT);
                    c.setForeground(col == 1 ? UIConstants.COLOR_ACCENT : UIConstants.COLOR_TEXT_PRIMARY);
                }
                setBorder(new EmptyBorder(0, 6, 0, 6));
                return c;
            }
        });

        JScrollPane tableScroll = new JScrollPane(expectedTable);
        tableScroll.setPreferredSize(new Dimension(0, 220));
        form.add(tableScroll, "span, growx, wrap 6");

        // Wildcard hint
        JLabel wildcardHint = new JLabel(
            "  Wildcards: * = any value | 00* = starts with 00 | *APPROVED* = contains APPROVED");
        wildcardHint.setFont(UIConstants.FONT_SMALL);
        wildcardHint.setForeground(UIConstants.COLOR_TEXT_MUTED);
        form.add(wildcardHint, "span, wrap");

        add(new JScrollPane(form), BorderLayout.CENTER);

        // Buttons
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 10));
        JButton cancelBtn = new JButton("Cancel");
        cancelBtn.addActionListener(e -> dispose());

        JButton saveBtn = new JButton("Create Case");
        saveBtn.setBackground(UIConstants.COLOR_SUCCESS);
        saveBtn.setForeground(Color.WHITE);
        saveBtn.addActionListener(e -> onSave());
        getRootPane().setDefaultButton(saveBtn);

        buttons.add(cancelBtn);
        buttons.add(saveBtn);
        add(buttons, BorderLayout.SOUTH);

        // Trigger initial load
        if (!transactions.isEmpty()) onTransactionSelected();
    }

    private void onTransactionSelected() {
        Transaction tx = (Transaction) txCombo.getSelectedItem();
        if (tx == null) return;

        MessageParser parser = ParserRegistry.getParser(tx.getProtocol());
        Map<String, MessageParser.FieldDescriptor> descriptors = parser.getFieldDescriptors();

        // Build expected field rows from response fields (fields present in selected tx)
        List<ExpectedFieldRow> rows = new ArrayList<>();
        for (Map.Entry<String, String> entry : tx.getFields().entrySet()) {
            String key = entry.getKey();
            MessageParser.FieldDescriptor desc = descriptors.get(key);
            String name = desc != null ? desc.name() : key;
            String format = desc != null ? desc.format() : "ans";
            // Pre-fill common response fields with defaults
            String defaultExpected = getDefaultExpected(key);
            rows.add(new ExpectedFieldRow(false, key, name, format, defaultExpected));
        }

        // Always add DE39 (Response Code) at top if ISO8583
        if (tx.getProtocol() == Transaction.Protocol.ISO8583) {
            boolean hasDE39 = rows.stream().anyMatch(r -> "DE39".equals(r.field));
            if (!hasDE39) {
                rows.add(0, new ExpectedFieldRow(true, "DE39", "Response Code", "an", "00"));
            } else {
                rows.stream().filter(r -> "DE39".equals(r.field)).findFirst().ifPresent(r -> {
                    r.enabled = true;
                    r.expected = "00";
                });
            }
        }

        tableModel.setRows(rows);
        hintLabel.setText("  " + rows.size() + " fields available. Check fields to validate and set expected values.");
    }

    private String getDefaultExpected(String field) {
        return switch (field) {
            case "DE39" -> "00";          // Approved
            case "DE38" -> "*";           // Auth code (any)
            case "DE37" -> "*";           // RRN (any)
            default -> "";
        };
    }

    private void onSave() {
        String name = nameField.getText().trim();
        if (name.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Case name is required.");
            return;
        }

        Transaction tx = (Transaction) txCombo.getSelectedItem();
        if (tx == null) {
            JOptionPane.showMessageDialog(this, "Select a transaction.");
            return;
        }

        // Collect enabled expected fields
        Map<String, String> expectedFields = new LinkedHashMap<>();
        for (ExpectedFieldRow row : tableModel.getRows()) {
            if (row.enabled && !row.expected.isBlank()) {
                expectedFields.put(row.field, row.expected);
            }
        }

        if (expectedFields.isEmpty()) {
            int ok = JOptionPane.showConfirmDialog(this,
                "No expected fields selected. The case will always PASS.\nContinue?",
                "No Expectations", JOptionPane.YES_NO_OPTION);
            if (ok != JOptionPane.YES_OPTION) return;
        }

        result = new ValidationCase();
        result.setName(name);
        result.setDescription(descField.getText().trim());
        result.setTransactionId(tx.getId());
        result.setTransaction(tx);
        result.setExpectedFields(expectedFields);

        dispose();
    }

    private JLabel label(String text) {
        JLabel lbl = new JLabel(text);
        lbl.setFont(UIConstants.FONT_SMALL);
        return lbl;
    }

    public ValidationCase getResult() { return result; }

    // ---- Table Model ----

    static class ExpectedFieldRow {
        boolean enabled;
        String field, name, format, expected;
        ExpectedFieldRow(boolean enabled, String field, String name, String format, String expected) {
            this.enabled = enabled; this.field = field; this.name = name;
            this.format = format; this.expected = expected;
        }
    }

    static class ExpectedFieldTableModel extends AbstractTableModel {
        private final String[] cols = {"✓", "Field", "Name", "Fmt", "Expected Value"};
        private List<ExpectedFieldRow> rows = new ArrayList<>();

        void setRows(List<ExpectedFieldRow> r) { rows = r; fireTableDataChanged(); }
        List<ExpectedFieldRow> getRows() { return rows; }

        @Override public int getRowCount() { return rows.size(); }
        @Override public int getColumnCount() { return cols.length; }
        @Override public String getColumnName(int c) { return cols[c]; }
        @Override public Class<?> getColumnClass(int c) { return c == 0 ? Boolean.class : String.class; }
        @Override public boolean isCellEditable(int r, int c) { return c == 0 || c == 4; }

        @Override public Object getValueAt(int r, int c) {
            ExpectedFieldRow row = rows.get(r);
            return switch (c) {
                case 0 -> row.enabled;
                case 1 -> row.field;
                case 2 -> row.name;
                case 3 -> row.format;
                case 4 -> row.expected;
                default -> "";
            };
        }

        @Override public void setValueAt(Object val, int r, int c) {
            ExpectedFieldRow row = rows.get(r);
            if (c == 0) row.enabled = Boolean.TRUE.equals(val);
            if (c == 4) row.expected = val != null ? val.toString() : "";
            fireTableCellUpdated(r, c);
        }
    }

    static class CheckboxRenderer extends JCheckBox implements TableCellRenderer {
        CheckboxRenderer() { setHorizontalAlignment(SwingConstants.CENTER); setOpaque(true); }
        @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean f, int r, int c) {
            setSelected(Boolean.TRUE.equals(v));
            setBackground(sel ? UIConstants.COLOR_TABLE_SELECTED : (r % 2 == 0 ? UIConstants.COLOR_PANEL_BG : UIConstants.COLOR_TABLE_ROW_ALT));
            return this;
        }
    }
}
