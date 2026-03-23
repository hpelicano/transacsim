package com.transacsim.ui.shared;

import com.transacsim.model.Transaction;
import com.transacsim.protocol.MessageParser;
import com.transacsim.ui.UIConstants;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.*;
import java.awt.*;
import java.util.*;
import java.util.List;

/**
 * Panel for displaying and editing transaction fields.
 * Shows field number, name, format, and editable value.
 */
public class FieldEditorPanel extends JPanel {

    private final MessageParser parser;
    private Transaction currentTransaction;

    private JTable fieldTable;
    private FieldTableModel tableModel;
    private JLabel txInfoLabel;
    private JLabel protocolLabel;

    public FieldEditorPanel(MessageParser parser) {
        this.parser = parser;
        initUI();
    }

    private void initUI() {
        setLayout(new BorderLayout());
        setBackground(UIConstants.COLOR_PANEL_BG);

        // Header
        JPanel header = new JPanel(new BorderLayout());
        header.setBackground(UIConstants.COLOR_HEADER_BG);
        header.setBorder(new EmptyBorder(8, 12, 8, 12));

        txInfoLabel = new JLabel("No transaction selected");
        txInfoLabel.setFont(UIConstants.FONT_SECTION);
        txInfoLabel.setForeground(UIConstants.COLOR_TEXT_PRIMARY);

        protocolLabel = new JLabel(parser.getProtocolName());
        protocolLabel.setFont(UIConstants.FONT_MONO_SMALL);
        protocolLabel.setForeground(UIConstants.COLOR_ACCENT);

        header.add(txInfoLabel, BorderLayout.WEST);
        header.add(protocolLabel, BorderLayout.EAST);
        add(header, BorderLayout.NORTH);

        // Field table
        tableModel = new FieldTableModel();
        fieldTable = new JTable(tableModel);
        fieldTable.setFont(UIConstants.FONT_MONO_SMALL);
        fieldTable.setRowHeight(26);
        fieldTable.setShowGrid(false);
        fieldTable.setIntercellSpacing(new Dimension(0, 1));
        fieldTable.setSelectionBackground(UIConstants.COLOR_TABLE_SELECTED);
        fieldTable.setSelectionForeground(UIConstants.COLOR_TEXT_PRIMARY);
        fieldTable.setBackground(UIConstants.COLOR_PANEL_BG);
        fieldTable.setForeground(UIConstants.COLOR_TEXT_PRIMARY);
        fieldTable.getTableHeader().setBackground(UIConstants.COLOR_TABLE_HEADER);
        fieldTable.getTableHeader().setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        fieldTable.getTableHeader().setFont(UIConstants.FONT_SMALL);

        // Column widths
        fieldTable.getColumnModel().getColumn(0).setPreferredWidth(65);
        fieldTable.getColumnModel().getColumn(0).setMaxWidth(65);
        fieldTable.getColumnModel().getColumn(1).setPreferredWidth(200);
        fieldTable.getColumnModel().getColumn(2).setPreferredWidth(60);
        fieldTable.getColumnModel().getColumn(2).setMaxWidth(60);
        fieldTable.getColumnModel().getColumn(3).setPreferredWidth(300);

        // Custom renderer with row coloring
        DefaultTableCellRenderer renderer = new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable t, Object val, boolean sel, boolean foc, int row, int col) {
                Component c = super.getTableCellRendererComponent(t, val, sel, foc, row, col);
                if (!sel) {
                    c.setBackground(row % 2 == 0 ? UIConstants.COLOR_PANEL_BG : UIConstants.COLOR_TABLE_ROW_ALT);
                    // Highlight field key column
                    c.setForeground(col == 0 ? UIConstants.COLOR_ACCENT : UIConstants.COLOR_TEXT_PRIMARY);
                }
                setBorder(new EmptyBorder(0, 8, 0, 8));
                return c;
            }
        };
        fieldTable.setDefaultRenderer(Object.class, renderer);

        // Make value column editable
        fieldTable.getColumnModel().getColumn(3).setCellEditor(new DefaultCellEditor(new JTextField()) {
            {
                setClickCountToStart(1);
            }
        });

        JScrollPane scroll = new JScrollPane(fieldTable);
        scroll.setBorder(null);
        scroll.getViewport().setBackground(UIConstants.COLOR_PANEL_BG);
        add(scroll, BorderLayout.CENTER);

        // Bottom hint
        JLabel hint = new JLabel("  Double-click Value to edit  |  Changes apply to sent message");
        hint.setFont(UIConstants.FONT_SMALL);
        hint.setForeground(UIConstants.COLOR_TEXT_MUTED);
        hint.setBorder(new EmptyBorder(4, 0, 4, 0));
        add(hint, BorderLayout.SOUTH);
    }

    public void loadTransaction(Transaction tx) {
        this.currentTransaction = tx;
        txInfoLabel.setText(tx.getMessageType() + " — " + tx.getName());

        Map<String, MessageParser.FieldDescriptor> descriptors = parser.getFieldDescriptors();
        List<FieldRow> rows = new ArrayList<>();

        for (Map.Entry<String, String> entry : tx.getFields().entrySet()) {
            MessageParser.FieldDescriptor desc = descriptors.get(entry.getKey());
            String name = desc != null ? desc.name() : entry.getKey();
            String format = desc != null ? desc.format() : "ans";
            rows.add(new FieldRow(entry.getKey(), name, format, entry.getValue()));
        }

        tableModel.setRows(rows);
    }

    public void clearFields() {
        currentTransaction = null;
        txInfoLabel.setText("No transaction selected");
        tableModel.setRows(new ArrayList<>());
    }

    public Transaction getCurrentTransaction() {
        if (currentTransaction == null) return null;

        // Sync edited values back to transaction
        if (fieldTable.isEditing()) {
            fieldTable.getCellEditor().stopCellEditing();
        }

        for (FieldRow row : tableModel.getRows()) {
            currentTransaction.setField(row.key, row.value);
        }

        return currentTransaction;
    }

    // ---- Data Classes ----

    static class FieldRow {
        String key, name, format, value;

        FieldRow(String key, String name, String format, String value) {
            this.key = key;
            this.name = name;
            this.format = format;
            this.value = value;
        }
    }

    static class FieldTableModel extends AbstractTableModel {
        private final String[] columns = {"Field", "Name", "Format", "Value"};
        private List<FieldRow> rows = new ArrayList<>();

        public void setRows(List<FieldRow> rows) {
            this.rows = rows;
            fireTableDataChanged();
        }

        public List<FieldRow> getRows() { return rows; }

        @Override public int getRowCount() { return rows.size(); }
        @Override public int getColumnCount() { return columns.length; }
        @Override public String getColumnName(int col) { return columns[col]; }
        @Override public boolean isCellEditable(int row, int col) { return col == 3; }

        @Override
        public Object getValueAt(int row, int col) {
            FieldRow r = rows.get(row);
            return switch (col) {
                case 0 -> r.key;
                case 1 -> r.name;
                case 2 -> r.format;
                case 3 -> r.value;
                default -> "";
            };
        }

        @Override
        public void setValueAt(Object val, int row, int col) {
            if (col == 3) {
                rows.get(row).value = val != null ? val.toString() : "";
                fireTableCellUpdated(row, col);
            }
        }
    }
}
