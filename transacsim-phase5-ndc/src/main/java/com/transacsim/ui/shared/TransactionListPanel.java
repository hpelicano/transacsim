package com.transacsim.ui.shared;

import com.transacsim.db.TransactionDAO;
import com.transacsim.model.Transaction;
import com.transacsim.ui.UIConstants;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.*;
import java.awt.*;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;

/**
 * Reusable panel showing a filterable list of transactions.
 * Used by both EmitterWindow and AcquirerWindow.
 */
public class TransactionListPanel extends JPanel {

    private final String defaultProtocol;
    private final TransactionDAO dao = new TransactionDAO();
    private Consumer<Transaction> onSelectionChanged;
    private Consumer<Transaction> onDeleteRequested;
    private Consumer<Transaction> onRenameRequested;

    private JTable table;
    private TransactionTableModel tableModel;
    private JTextField searchField;
    private JComboBox<String> protocolFilter;
    private List<Transaction> allTransactions = new ArrayList<>();

    public TransactionListPanel(String defaultProtocol) {
        this.defaultProtocol = defaultProtocol;
        initUI();
    }

    private void initUI() {
        setLayout(new BorderLayout());
        setBackground(UIConstants.COLOR_PANEL_BG);
        setBorder(BorderFactory.createMatteBorder(0, 0, 0, 1, UIConstants.COLOR_BORDER));
        setPreferredSize(new Dimension(380, 0));

        // Header
        JPanel header = new JPanel(new BorderLayout());
        header.setBackground(UIConstants.COLOR_HEADER_BG);
        header.setBorder(new EmptyBorder(8, 12, 8, 12));

        JLabel title = new JLabel("Transactions");
        title.setFont(UIConstants.FONT_SECTION);
        title.setForeground(UIConstants.COLOR_TEXT_PRIMARY);
        header.add(title, BorderLayout.WEST);

        JButton refreshBtn = new JButton("↺");
        refreshBtn.setFont(UIConstants.FONT_BODY);
        refreshBtn.setForeground(UIConstants.COLOR_ACCENT);
        refreshBtn.setBorder(new EmptyBorder(2, 6, 2, 6));
        refreshBtn.setFocusPainted(false);
        refreshBtn.setContentAreaFilled(false);
        refreshBtn.addActionListener(e -> reload());
        header.add(refreshBtn, BorderLayout.EAST);

        add(header, BorderLayout.NORTH);

        // Filter bar
        JPanel filterBar = new JPanel(new BorderLayout(5, 0));
        filterBar.setBackground(UIConstants.COLOR_PANEL_BG);
        filterBar.setBorder(new EmptyBorder(8, 8, 4, 8));

        searchField = new JTextField();
        searchField.putClientProperty("JTextField.placeholderText", "Search...");
        searchField.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) { applyFilter(); }
            public void removeUpdate(javax.swing.event.DocumentEvent e) { applyFilter(); }
            public void changedUpdate(javax.swing.event.DocumentEvent e) { applyFilter(); }
        });

        protocolFilter = new JComboBox<>(new String[]{"ALL", "ISO8583", "SPDH", "HPDH", "PSTM", "STM"});
        protocolFilter.setSelectedItem(defaultProtocol);
        protocolFilter.setPreferredSize(new Dimension(90, 0));
        protocolFilter.addActionListener(e -> applyFilter());

        filterBar.add(searchField, BorderLayout.CENTER);
        filterBar.add(protocolFilter, BorderLayout.EAST);
        add(filterBar, BorderLayout.NORTH);

        // Use a panel for both header and filter
        JPanel topPanel = new JPanel(new BorderLayout());
        topPanel.add(header, BorderLayout.NORTH);
        topPanel.add(filterBar, BorderLayout.CENTER);
        add(topPanel, BorderLayout.NORTH);

        // Table
        tableModel = new TransactionTableModel();
        table = new JTable(tableModel);
        table.setFont(UIConstants.FONT_SMALL);
        table.setRowHeight(28);
        table.setShowGrid(false);
        table.setIntercellSpacing(new Dimension(0, 0));
        table.setSelectionBackground(UIConstants.COLOR_TABLE_SELECTED);
        table.setSelectionForeground(UIConstants.COLOR_TEXT_PRIMARY);
        table.setBackground(UIConstants.COLOR_PANEL_BG);
        table.setForeground(UIConstants.COLOR_TEXT_PRIMARY);
        table.getTableHeader().setBackground(UIConstants.COLOR_TABLE_HEADER);
        table.getTableHeader().setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        table.getTableHeader().setFont(UIConstants.FONT_SMALL);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);

        // Column widths
        table.getColumnModel().getColumn(0).setMaxWidth(45);
        table.getColumnModel().getColumn(1).setPreferredWidth(70);
        table.getColumnModel().getColumn(2).setPreferredWidth(180);

        // Row striping
        table.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable t, Object val, boolean sel, boolean foc, int row, int col) {
                Component c = super.getTableCellRendererComponent(t, val, sel, foc, row, col);
                if (!sel) {
                    c.setBackground(row % 2 == 0 ? UIConstants.COLOR_PANEL_BG : UIConstants.COLOR_TABLE_ROW_ALT);
                }
                setBorder(new EmptyBorder(0, 8, 0, 8));
                return c;
            }
        });

        // Selection listener
        table.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting() && onSelectionChanged != null) {
                int row = table.getSelectedRow();
                if (row >= 0) {
                    Transaction tx = tableModel.getTransaction(row);
                    onSelectionChanged.accept(tx);
                }
            }
        });

        // Right-click context menu: Renombrar / Eliminar
        table.addMouseListener(new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e)  { maybeShowPopup(e); }
            @Override public void mouseReleased(MouseEvent e) { maybeShowPopup(e); }

            private void maybeShowPopup(MouseEvent e) {
                if (!e.isPopupTrigger()) return;
                int row = table.rowAtPoint(e.getPoint());
                if (row < 0) return;
                table.setRowSelectionInterval(row, row);
                Transaction tx = tableModel.getTransaction(row);

                JPopupMenu menu = new JPopupMenu();

                JMenuItem renameItem = new JMenuItem("✎  Renombrar / cambiar grupo");
                renameItem.setFont(UIConstants.FONT_SMALL);
                renameItem.addActionListener(ev -> {
                    if (onRenameRequested != null) onRenameRequested.accept(tx);
                });

                JMenuItem deleteItem = new JMenuItem("✕  Eliminar transacción");
                deleteItem.setFont(UIConstants.FONT_SMALL);
                deleteItem.setForeground(UIConstants.COLOR_DANGER);
                deleteItem.addActionListener(ev -> {
                    if (onDeleteRequested != null) onDeleteRequested.accept(tx);
                });

                menu.add(renameItem);
                menu.addSeparator();
                menu.add(deleteItem);
                menu.show(table, e.getX(), e.getY());
            }
        });

        JScrollPane scroll = new JScrollPane(table);
        scroll.setBorder(null);
        scroll.getViewport().setBackground(UIConstants.COLOR_PANEL_BG);
        add(scroll, BorderLayout.CENTER);

        // Count label
        JLabel countLabel = new JLabel("0 records");
        countLabel.setFont(UIConstants.FONT_SMALL);
        countLabel.setForeground(UIConstants.COLOR_TEXT_MUTED);
        countLabel.setBorder(new EmptyBorder(4, 10, 4, 10));
        add(countLabel, BorderLayout.SOUTH);

        tableModel.addTableModelListener(e -> countLabel.setText(tableModel.getRowCount() + " records"));
    }

    public void loadTransactions(List<Transaction> transactions) {
        this.allTransactions = transactions;
        applyFilter();
    }

    public void loadBatch(String batchName) {
        SwingWorker<List<Transaction>, Void> worker = new SwingWorker<>() {
            protected List<Transaction> doInBackground() throws Exception {
                return dao.findAll(batchName, null);
            }
            protected void done() {
                try { loadTransactions(get()); }
                catch (Exception e) { e.printStackTrace(); }
            }
        };
        worker.execute();
    }

    private void reload() {
        SwingWorker<List<Transaction>, Void> worker = new SwingWorker<>() {
            protected List<Transaction> doInBackground() throws Exception {
                String proto = (String) protocolFilter.getSelectedItem();
                return dao.findAll(null, "ALL".equals(proto) ? null : proto);
            }
            protected void done() {
                try { loadTransactions(get()); }
                catch (Exception e) { e.printStackTrace(); }
            }
        };
        worker.execute();
    }

    private void applyFilter() {
        String query = searchField.getText().toLowerCase();
        String proto = (String) protocolFilter.getSelectedItem();

        List<Transaction> filtered = allTransactions.stream()
            .filter(tx -> {
                boolean matchesProto = "ALL".equals(proto) || proto.equals(tx.getProtocol().name());
                boolean matchesSearch = query.isEmpty()
                    || (tx.getName() != null && tx.getName().toLowerCase().contains(query))
                    || (tx.getMessageType() != null && tx.getMessageType().toLowerCase().contains(query))
                    || (tx.getBatchName() != null && tx.getBatchName().toLowerCase().contains(query));
                return matchesProto && matchesSearch;
            })
            .toList();

        tableModel.setTransactions(filtered);
    }

    public void setOnSelectionChanged(Consumer<Transaction> handler) {
        this.onSelectionChanged = handler;
    }

    public void setOnDeleteRequested(Consumer<Transaction> handler) {
        this.onDeleteRequested = handler;
    }

    public void setOnRenameRequested(Consumer<Transaction> handler) {
        this.onRenameRequested = handler;
    }

    // ---- Table Model ----

    static class TransactionTableModel extends AbstractTableModel {
        private final String[] columns = {"#", "Type", "Name"};
        private List<Transaction> transactions = new ArrayList<>();

        public void setTransactions(List<Transaction> list) {
            this.transactions = list;
            fireTableDataChanged();
        }

        public Transaction getTransaction(int row) { return transactions.get(row); }

        @Override public int getRowCount() { return transactions.size(); }
        @Override public int getColumnCount() { return columns.length; }
        @Override public String getColumnName(int col) { return columns[col]; }

        @Override
        public Object getValueAt(int row, int col) {
            Transaction tx = transactions.get(row);
            return switch (col) {
                case 0 -> tx.getId() != null ? tx.getId() : "-";
                case 1 -> tx.getMessageType() != null ? tx.getMessageType() : "-";
                case 2 -> tx.getName() != null ? tx.getName() : "-";
                default -> "";
            };
        }
    }
}
