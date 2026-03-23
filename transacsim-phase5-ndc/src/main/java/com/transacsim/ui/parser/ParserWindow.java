package com.transacsim.ui.parser;

import com.transacsim.model.Transaction;
import com.transacsim.protocol.MessageParser;
import com.transacsim.protocol.ParserRegistry;
import com.transacsim.ui.UIConstants;
import org.fife.ui.rsyntaxtextarea.RSyntaxTextArea;
import org.fife.ui.rsyntaxtextarea.SyntaxConstants;
import org.fife.ui.rtextarea.RTextScrollPane;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.*;
import java.awt.*;
import java.util.*;
import java.util.List;

/**
 * Interactive Message Parser Window.
 * Paste any raw message, select protocol, and get a full field breakdown.
 */
public class ParserWindow extends JDialog {

    private JComboBox<String> protocolCombo;
    private RSyntaxTextArea inputArea;
    private RSyntaxTextArea formattedArea;
    private JTable fieldTable;
    private FieldTableModel tableModel;
    private JLabel statusLabel;

    public ParserWindow(Frame parent) {
        super(parent, "Message Parser", false);
        initUI();
        setSize(1100, 750);
        setMinimumSize(new Dimension(800, 550));
        setLocationRelativeTo(parent);
    }

    private void initUI() {
        setLayout(new BorderLayout());

        // Header
        JPanel header = new JPanel(new BorderLayout());
        header.setBackground(UIConstants.COLOR_HEADER_BG);
        header.setBorder(new EmptyBorder(10, 16, 10, 16));
        JLabel title = new JLabel("🔍 Message Parser & Inspector");
        title.setFont(UIConstants.FONT_TITLE);
        title.setForeground(UIConstants.COLOR_ACCENT);
        header.add(title, BorderLayout.WEST);

        // Protocol selector
        JPanel controls = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        controls.setOpaque(false);
        controls.add(new JLabel("Protocol:") {{
            setFont(UIConstants.FONT_SMALL);
            setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        }});
        protocolCombo = new JComboBox<>(new String[]{"ISO8583", "SPDH", "HPDH", "PSTM", "STM"});
        protocolCombo.setFont(UIConstants.FONT_MONO_SMALL);
        controls.add(protocolCombo);

        JButton parseBtn = new JButton("Parse ▶");
        parseBtn.setFont(UIConstants.FONT_BUTTON);
        parseBtn.setForeground(Color.WHITE);
        parseBtn.setBackground(UIConstants.COLOR_ACCENT);
        parseBtn.setFocusPainted(false);
        parseBtn.setBorder(new EmptyBorder(5, 14, 5, 14));
        parseBtn.addActionListener(e -> parseMessage());
        controls.add(parseBtn);

        JButton clearBtn = new JButton("Clear");
        clearBtn.setFont(UIConstants.FONT_BUTTON);
        clearBtn.addActionListener(e -> clearAll());
        controls.add(clearBtn);

        header.add(controls, BorderLayout.EAST);
        add(header, BorderLayout.NORTH);

        // Main split: input left | output right
        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT);
        split.setDividerLocation(450);
        split.setResizeWeight(0.4);
        split.setBorder(null);

        split.setLeftComponent(buildInputPanel());
        split.setRightComponent(buildOutputPanel());
        add(split, BorderLayout.CENTER);

        // Status bar
        JPanel statusBar = new JPanel(new BorderLayout());
        statusBar.setBackground(UIConstants.COLOR_HEADER_BG);
        statusBar.setBorder(new EmptyBorder(4, 12, 4, 12));
        statusLabel = new JLabel("Paste a raw message and click Parse");
        statusLabel.setFont(UIConstants.FONT_SMALL);
        statusLabel.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        statusBar.add(statusLabel, BorderLayout.WEST);

        JLabel hint = new JLabel("Supports: ISO8583, SPDH, HPDH, PSTM, STM");
        hint.setFont(UIConstants.FONT_SMALL);
        hint.setForeground(UIConstants.COLOR_TEXT_MUTED);
        statusBar.add(hint, BorderLayout.EAST);

        add(statusBar, BorderLayout.SOUTH);
    }

    private JPanel buildInputPanel() {
        JPanel panel = new JPanel(new BorderLayout());
        panel.setBackground(UIConstants.COLOR_PANEL_BG);
        panel.setBorder(BorderFactory.createMatteBorder(0, 0, 0, 1, UIConstants.COLOR_BORDER));

        JLabel label = new JLabel("  Raw Message Input");
        label.setFont(UIConstants.FONT_SECTION);
        label.setForeground(UIConstants.COLOR_TEXT_PRIMARY);
        label.setBorder(new EmptyBorder(8, 8, 8, 8));
        label.setOpaque(true);
        label.setBackground(UIConstants.COLOR_HEADER_BG);
        panel.add(label, BorderLayout.NORTH);

        inputArea = new RSyntaxTextArea();
        inputArea.setSyntaxEditingStyle(SyntaxConstants.SYNTAX_STYLE_NONE);
        inputArea.setFont(UIConstants.FONT_MONO);
        inputArea.setBackground(new Color(25, 26, 28));
        inputArea.setForeground(UIConstants.COLOR_TEXT_PRIMARY);
        inputArea.setCaretColor(UIConstants.COLOR_ACCENT);
        inputArea.setLineWrap(true);
        inputArea.setWrapStyleWord(false);
        inputArea.setAntiAliasingEnabled(true);

        // Add sample messages for reference
        inputArea.setText(
            "# Paste raw message here. Examples:\n" +
            "# ISO8583: 02007238000108E180001234567890123456000000010000101256789012AB123456781234567890123456789VISA MERCHANT\n" +
            "# SPDH: 10000001142658TERM01BANK01\n"
        );

        RTextScrollPane scroll = new RTextScrollPane(inputArea);
        scroll.setBorder(null);
        panel.add(scroll, BorderLayout.CENTER);

        // Sample buttons
        JPanel samples = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 4));
        samples.setBackground(UIConstants.COLOR_HEADER_BG);
        samples.add(new JLabel("Samples:") {{ setFont(UIConstants.FONT_SMALL); setForeground(UIConstants.COLOR_TEXT_MUTED); }});
        addSampleBtn(samples, "ISO Auth", getSampleISO8583Auth());
        addSampleBtn(samples, "ISO Echo", getSampleISO8583Echo());
        panel.add(samples, BorderLayout.SOUTH);

        return panel;
    }

    private void addSampleBtn(JPanel parent, String label, String sample) {
        JButton btn = new JButton(label);
        btn.setFont(UIConstants.FONT_SMALL);
        btn.setBorder(new EmptyBorder(2, 8, 2, 8));
        btn.setFocusPainted(false);
        btn.addActionListener(e -> {
            inputArea.setText(sample);
            protocolCombo.setSelectedItem("ISO8583");
            parseMessage();
        });
        parent.add(btn);
    }

    private JPanel buildOutputPanel() {
        JPanel panel = new JPanel(new BorderLayout());
        panel.setBackground(UIConstants.COLOR_PANEL_BG);

        JTabbedPane tabs = new JTabbedPane();
        tabs.setFont(UIConstants.FONT_SMALL);

        // Tab 1: Field breakdown table
        tableModel = new FieldTableModel();
        fieldTable = new JTable(tableModel);
        fieldTable.setFont(UIConstants.FONT_MONO_SMALL);
        fieldTable.setRowHeight(26);
        fieldTable.setShowGrid(false);
        fieldTable.setBackground(UIConstants.COLOR_PANEL_BG);
        fieldTable.setForeground(UIConstants.COLOR_TEXT_PRIMARY);
        fieldTable.getTableHeader().setBackground(UIConstants.COLOR_TABLE_HEADER);
        fieldTable.getTableHeader().setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        fieldTable.getTableHeader().setFont(UIConstants.FONT_SMALL);
        fieldTable.setSelectionBackground(UIConstants.COLOR_TABLE_SELECTED);

        // Column widths
        fieldTable.getColumnModel().getColumn(0).setMaxWidth(65);
        fieldTable.getColumnModel().getColumn(2).setMaxWidth(60);

        // Row renderer
        fieldTable.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean f, int row, int col) {
                Component c = super.getTableCellRendererComponent(t, v, sel, f, row, col);
                if (!sel) {
                    c.setBackground(row % 2 == 0 ? UIConstants.COLOR_PANEL_BG : UIConstants.COLOR_TABLE_ROW_ALT);
                    c.setForeground(col == 0 ? UIConstants.COLOR_ACCENT : UIConstants.COLOR_TEXT_PRIMARY);
                }
                setBorder(new EmptyBorder(0, 8, 0, 8));
                return c;
            }
        });

        JScrollPane tableScroll = new JScrollPane(fieldTable);
        tableScroll.setBorder(null);
        tabs.addTab("Fields", tableScroll);

        // Tab 2: Formatted output
        formattedArea = new RSyntaxTextArea();
        formattedArea.setSyntaxEditingStyle(SyntaxConstants.SYNTAX_STYLE_NONE);
        formattedArea.setFont(UIConstants.FONT_MONO_SMALL);
        formattedArea.setBackground(new Color(25, 26, 28));
        formattedArea.setForeground(UIConstants.COLOR_TEXT_PRIMARY);
        formattedArea.setEditable(false);
        formattedArea.setAntiAliasingEnabled(true);
        tabs.addTab("Formatted", new RTextScrollPane(formattedArea));

        panel.add(tabs, BorderLayout.CENTER);
        return panel;
    }

    private void parseMessage() {
        String raw = inputArea.getText().trim();
        // Strip comment lines
        String filtered = Arrays.stream(raw.split("\n"))
            .filter(line -> !line.startsWith("#"))
            .findFirst()
            .map(String::trim)
            .orElse("");

        if (filtered.isEmpty()) {
            statusLabel.setText("⚠ No message to parse (remove comment lines)");
            statusLabel.setForeground(UIConstants.COLOR_WARNING);
            return;
        }

        String protocol = (String) protocolCombo.getSelectedItem();
        MessageParser parser = ParserRegistry.getParser(protocol);

        try {
            Transaction tx = parser.parse(filtered);
            Map<String, MessageParser.FieldDescriptor> descriptors = parser.getFieldDescriptors();

            // Build rows
            List<FieldRow> rows = new ArrayList<>();
            for (Map.Entry<String, String> entry : tx.getFields().entrySet()) {
                MessageParser.FieldDescriptor desc = descriptors.get(entry.getKey());
                String name = desc != null ? desc.name() : entry.getKey();
                String format = desc != null ? desc.format() : "ans";
                rows.add(new FieldRow(entry.getKey(), name, format, entry.getValue()));
            }

            tableModel.setRows(rows);
            formattedArea.setText(parser.format(filtered));

            statusLabel.setText("✓ Parsed successfully — " + protocol + " | MTI/Type: "
                + tx.getMessageType() + " | Fields: " + tx.getFields().size());
            statusLabel.setForeground(UIConstants.COLOR_SUCCESS);

        } catch (Exception e) {
            tableModel.setRows(new ArrayList<>());
            formattedArea.setText("Parse error: " + e.getMessage());
            statusLabel.setText("✗ Parse failed: " + e.getMessage());
            statusLabel.setForeground(UIConstants.COLOR_DANGER);
        }
    }

    private void clearAll() {
        inputArea.setText("");
        formattedArea.setText("");
        tableModel.setRows(new ArrayList<>());
        statusLabel.setText("Paste a raw message and click Parse");
        statusLabel.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
    }

    // ---- Table Model ----
    static class FieldRow { String key, name, format, value;
        FieldRow(String k, String n, String f, String v) { key=k; name=n; format=f; value=v; } }

    static class FieldTableModel extends AbstractTableModel {
        private final String[] cols = {"Field", "Name", "Fmt", "Value"};
        private List<FieldRow> rows = new ArrayList<>();
        void setRows(List<FieldRow> r) { rows = r; fireTableDataChanged(); }
        @Override public int getRowCount() { return rows.size(); }
        @Override public int getColumnCount() { return cols.length; }
        @Override public String getColumnName(int c) { return cols[c]; }
        @Override public Object getValueAt(int r, int c) {
            FieldRow row = rows.get(r);
            return switch (c) { case 0->row.key; case 1->row.name; case 2->row.format; case 3->row.value; default->""; };
        }
    }

    // ---- Sample Messages ----
    private String getSampleISO8583Auth() {
        return "02007238000108E1800012345678901234560000000100001012567890124912AB123456789012345678901234567VISA MERCHANT         NY     US";
    }

    private String getSampleISO8583Echo() {
        return "08004000000020000000000001";
    }
}
