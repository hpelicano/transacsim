package com.transacsim.ui.external;

import com.transacsim.db.external.ExternalDbProfile;
import com.transacsim.db.external.NonStopConnector;
import com.transacsim.db.TransactionDAO;
import com.transacsim.model.Transaction;
import com.transacsim.ui.UIConstants;
import net.miginfocom.swing.MigLayout;
import org.fife.ui.rsyntaxtextarea.RSyntaxTextArea;
import org.fife.ui.rsyntaxtextarea.SyntaxConstants;
import org.fife.ui.rtextarea.RTextScrollPane;

import javax.swing.*;
import javax.swing.border.*;
import javax.swing.table.*;
import javax.swing.tree.DefaultTreeModel;
import java.awt.*;
import java.util.*;
import java.util.List;

/**
 * External Database Query Window.
 *
 * SQL workbench for querying HP NonStop SQL/MP, SQL/MX and other external databases.
 * Features:
 * - Connection configuration panel (host, port, driver, catalog, schema)
 * - SQL editor with syntax highlighting
 * - Results grid with sorting and column resizing
 * - Import query results as TransacSim transaction batch
 * - Schema browser (tables, columns)
 * - Query history
 */
public class ExternalDbWindow extends JFrame {

    private NonStopConnector connector;
    private final TransactionDAO txDao = new TransactionDAO();

    // Connection panel
    private JTextField fHost, fPort, fUser, fPassword, fCatalog, fSchema, fDSN, fCustomUrl, fTestQuery;
    private JComboBox<NonStopConnector.DriverType> cbDriver;
    private JSpinner spPoolSize, spConnTimeout, spQueryTimeout;
    private JLabel lblConnStatus;

    // Query panel
    private RSyntaxTextArea sqlEditor;
    private JSpinner spMaxRows;
    private JLabel lblRowCount, lblExecTime;
    private JProgressBar queryProgress;

    // Results
    private JTable resultsTable;
    private DynamicTableModel resultsModel;

    // Schema browser
    private JTree schemaTree;
    private DefaultTreeModel schemaTreeModel;

    // Query history
    private DefaultListModel<String> historyModel;
    private JList<String> historyList;

    // Import options
    private JTextField fBatchName, fTxName, fProtocol, fMsgType;
    private JComboBox<String> cbJsonField;

    private JTextArea logArea;

    // ── Sync tab fields ──────────────────────────────────────
    private JComboBox<com.transacsim.db.external.SyncEngine.SyncDirection>  cbSyncDir;
    private JComboBox<com.transacsim.db.external.SyncEngine.SyncStrategy>   cbSyncStrategy;
    private JComboBox<String>  cbLocalTable;
    private JTextField         fRemoteTable, fKeyColumn, fWhereClause;
    private JSpinner           spSyncBatchSize, spSyncMaxRows;
    private JCheckBox          chkCreateIfMissing;
    private JProgressBar       syncProgress;
    private JTextArea          syncLog;
    private JLabel             lblSyncStatus;
    private com.transacsim.db.external.SyncEngine currentSyncEngine;

    public ExternalDbWindow(Frame parent) {
        super("TransacSim — External Database Query (HP NonStop SQL/MP)");
        initUI();
        setSize(1450, 900);
        setMinimumSize(new Dimension(1000, 680));
        setLocationRelativeTo(parent);
    }

    private void initUI() {
        setLayout(new BorderLayout());
        add(buildHeader(), BorderLayout.NORTH);

        // Main tabbed layout
        JTabbedPane tabs = new JTabbedPane();
        tabs.setFont(UIConstants.FONT_BODY);

        tabs.addTab("🔌 Connection",      buildConnectionTab());
        tabs.addTab("📝 SQL Query",       buildQueryTab());
        tabs.addTab("📁 Schema",          buildSchemaTab());
        tabs.addTab("📥 Import Batch",    buildImportTab());
        tabs.addTab("🔄 Sincronización",  buildSyncTab());
        tabs.addTab("📋 History",         buildHistoryTab());

        add(tabs, BorderLayout.CENTER);
        add(buildStatusBar(), BorderLayout.SOUTH);
    }

    private JPanel buildHeader() {
        JPanel p = new JPanel(new BorderLayout());
        p.setBackground(UIConstants.COLOR_HEADER_BG);
        p.setBorder(new EmptyBorder(10, 16, 10, 16));

        JPanel left = new JPanel(new GridLayout(2, 1));
        left.setOpaque(false);
        JLabel title = new JLabel("🛢  External Database — HP NonStop SQL/MP · SQL/MX · Trafodion");
        title.setFont(UIConstants.FONT_TITLE);
        title.setForeground(new Color(255, 165, 50));
        JLabel sub = new JLabel("Connect via IP/Port · Execute SQL · Import results as transaction batches");
        sub.setFont(UIConstants.FONT_SMALL);
        sub.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        left.add(title);
        left.add(sub);
        p.add(left, BorderLayout.WEST);

        lblConnStatus = new JLabel("  DISCONNECTED  ");
        lblConnStatus.setFont(UIConstants.FONT_MONO_SMALL);
        lblConnStatus.setForeground(UIConstants.COLOR_DANGER);
        lblConnStatus.setBorder(BorderFactory.createLineBorder(UIConstants.COLOR_DANGER, 1));
        p.add(lblConnStatus, BorderLayout.EAST);
        return p;
    }

    // ---- Connection Tab ----

    private JPanel buildConnectionTab() {
        JPanel p = new JPanel(new MigLayout("insets 20, fillx", "[160][grow][160][grow]"));

        // Driver selection
        p.add(sectionLabel("Driver / Protocol"), "span 4, wrap, gapbottom 4");
        p.add(label("Driver Type:"), "");
        cbDriver = new JComboBox<>(NonStopConnector.DriverType.values());
        cbDriver.setRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> l, Object v, int i, boolean s, boolean f) {
                super.getListCellRendererComponent(l, v, i, s, f);
                if (v instanceof NonStopConnector.DriverType dt) setText(dt.displayName);
                return this;
            }
        });
        p.add(cbDriver, "span 3, growx, wrap 12");

        // Host/Port
        p.add(sectionLabel("Server"), "span 4, wrap, gapbottom 4");
        p.add(label("Host:")); fHost = field(""); p.add(fHost, "growx");
        p.add(label("Port:")); fPort = field("18650"); p.add(fPort, "growx, wrap");

        p.add(label("Username:")); fUser = field(""); p.add(fUser, "growx");
        p.add(label("Password:")); fPassword = new JPasswordField(); p.add(fPassword, "growx, wrap 12");

        // Catalog / Schema / DSN
        p.add(sectionLabel("Database"), "span 4, wrap, gapbottom 4");
        p.add(label("Catalog:")); fCatalog = field(""); p.add(fCatalog, "growx");
        p.add(label("Schema:")); fSchema = field(""); p.add(fSchema, "growx, wrap");
        p.add(label("Server DSN:")); fDSN = field(""); p.add(fDSN, "growx, wrap");
        p.add(label("Custom JDBC URL:")); fCustomUrl = field(""); p.add(fCustomUrl, "span 3, growx, wrap 12");

        // Advanced
        p.add(sectionLabel("Advanced"), "span 4, wrap, gapbottom 4");
        p.add(label("Pool Size:")); spPoolSize = new JSpinner(new SpinnerNumberModel(5,1,50,1)); p.add(spPoolSize, "");
        p.add(label("Connect Timeout (ms):")); spConnTimeout = new JSpinner(new SpinnerNumberModel(10000,1000,60000,1000)); p.add(spConnTimeout, "growx, wrap");
        p.add(label("Query Timeout (sec):")); spQueryTimeout = new JSpinner(new SpinnerNumberModel(60,5,600,5)); p.add(spQueryTimeout, "");
        //p.add(label("Test Query:")); fTestQuery = field("SELECT 1"); fTestQuery.setPreferredSize(new Dimension(220, 26)); p.add(fTestQuery, "wmax 260, wrap 16");
        p.add(label("Test Query:")); fTestQuery = field("SELECT 1"); fTestQuery.setPreferredSize(new Dimension(220, 26)); p.add(fTestQuery, "growx, wrap");

        // Buttons
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        buttons.setOpaque(false);

        JButton connectBtn = btn("🔌  Connect", UIConstants.COLOR_SUCCESS);
        connectBtn.addActionListener(e -> connect());

        JButton disconnectBtn = btn("✕  Disconnect", UIConstants.COLOR_DANGER);
        disconnectBtn.addActionListener(e -> disconnect());

        JButton testBtn = btn("✓  Test", UIConstants.COLOR_ACCENT);
        testBtn.addActionListener(e -> testConnection());

        buttons.add(connectBtn);
        buttons.add(disconnectBtn);
        buttons.add(testBtn);
        p.add(buttons, "span 4, wrap");

        // NonStop help
        JTextArea help = new JTextArea("""
HP NonStop T4JDBC (default port 18650):
  jdbc:t4jdbc://<host>:18650/;serverDataSource=<DSN>;schema=<SCHEMA>
  Driver JAR: jdbc_t4.jar (request from HP/HPE support)

Apache Trafodion (port 23400):
  jdbc:trafodion://<host>:23400/;catalog=TRAFODION;schema=SEABASE
  Driver JAR: jdbcT4-*.jar (available on Apache Trafodion project)

NonStop ODBC Gateway:
  Configure ODBC DSN in your OS before using this option.

For SQL/MP direct queries, use schema format: CATALOG.SUBVOLUME.TABLE
Example: TANDEM.PAYMENTS.PTLF, NEO.BASISPAY.TRANSACTIONS
""");
        help.setFont(UIConstants.FONT_SMALL);
        help.setEditable(false);
        help.setBackground(new Color(28, 29, 32));
        help.setForeground(UIConstants.COLOR_TEXT_MUTED);
        help.setBorder(new EmptyBorder(8, 8, 8, 8));
        p.add(new JScrollPane(help), "span 4, growx, hmin 160, wrap 16");

        // ── NonStop Simulator quick-connect ──────────────────────────────────
        p.add(sectionLabel("🧪  Conexión Rápida al Simulador"), "span 4, wrap, gapbottom 6");

        JSpinner simPort = new JSpinner(new SpinnerNumberModel(9092, 1024, 65535, 1));
        simPort.setPreferredSize(new Dimension(90, 26));
        JTextField simSchema = new JTextField("NEO", 6);
        simSchema.setFont(UIConstants.FONT_MONO_SMALL);

        JButton quickConnectBtn = new JButton("⚡  Cargar parámetros del Simulador");
        quickConnectBtn.setFont(UIConstants.FONT_SMALL);
        quickConnectBtn.setForeground(new Color(100, 200, 255));
        quickConnectBtn.setFocusPainted(false);
        quickConnectBtn.addActionListener(e -> {
            int port = (Integer) simPort.getValue();
            String schema2 = simSchema.getText().trim().isEmpty() ? "NEO"
                : simSchema.getText().trim().toUpperCase();
            String jdbcUrl = "jdbc:h2:tcp://localhost:" + port + "/mem:NONSTOP";
            cbDriver.setSelectedItem(NonStopConnector.DriverType.GENERIC_JDBC);
            fHost.setText("localhost");
            fPort.setText(String.valueOf(port));
            fUser.setText("SA");
            ((JPasswordField) fPassword).setText("");
            fSchema.setText(schema2);
            fCatalog.setText("");
            fCustomUrl.setText(jdbcUrl);
            fTestQuery.setText("SELECT 1");
            log("⚡ Parámetros cargados — URL: " + jdbcUrl);
            log("   Ahora hacé click en '🔌 Connect'");
        });

        p.add(label("Puerto simulador:"), "");
        p.add(simPort, "");
        p.add(label("Schema:"), "");
        p.add(simSchema, "growx, wrap 2");
        p.add(quickConnectBtn, "span 4, wrap");
        p.add(label("ℹ  El simulador debe estar activo (pestaña 🧪 Simulator)."),
            "span 4, wrap, gapbottom 8");

        return p;
    }

    // ---- Query Tab ----

    private JPanel buildQueryTab() {
        JPanel p = new JPanel(new BorderLayout(0, 0));

        // SQL Editor
        JPanel editorPanel = new JPanel(new BorderLayout());
        editorPanel.setBorder(BorderFactory.createTitledBorder(
            BorderFactory.createLineBorder(UIConstants.COLOR_BORDER), "SQL Editor"));

        sqlEditor = new RSyntaxTextArea();
        sqlEditor.setSyntaxEditingStyle(SyntaxConstants.SYNTAX_STYLE_SQL);
        sqlEditor.setFont(UIConstants.FONT_MONO);
        sqlEditor.setBackground(new Color(25, 26, 28));
        sqlEditor.setForeground(UIConstants.COLOR_TEXT_PRIMARY);
        sqlEditor.setCurrentLineHighlightColor(new Color(35, 36, 40));
        sqlEditor.setAntiAliasingEnabled(true);
        sqlEditor.setCodeFoldingEnabled(true);
        sqlEditor.setText("""
-- HP NonStop SQL/MP Query Examples
-- Use CATALOG.SCHEMA.TABLE notation for NonStop objects

-- Query last 100 transactions from PTLF
SELECT TOP 100
    TXID, CARDNUMBER, AMOUNT, RESPCODE, DATETIME, TERMINAL
FROM TANDEM.PAYMENTS.PTLF
WHERE DATETIME >= ?
ORDER BY DATETIME DESC;

-- Query by transaction ID
-- SELECT * FROM NEO.BASISPAY.TRANSACTIONS WHERE TXID = ?

-- List all tables in a schema
-- SELECT * FROM SYSTEM_.SYSTEM_SCHEMA_COLS WHERE SCHEMA_NAME = 'PAYMENTS'
""");

        RTextScrollPane editorScroll = new RTextScrollPane(sqlEditor);
        editorScroll.setPreferredSize(new Dimension(0, 220));
        editorPanel.add(editorScroll, BorderLayout.CENTER);

        // Query controls
        JPanel controls = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
        controls.setBackground(UIConstants.COLOR_HEADER_BG);

        JButton runBtn = btn("▶  Execute (F5)", UIConstants.COLOR_SUCCESS);
        runBtn.addActionListener(e -> executeQuery());
        // Registrar F5 como atajo — setAccelerator solo existe en JMenuItem, no en JButton
        runBtn.registerKeyboardAction(
            e2 -> executeQuery(),
            KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_F5, 0),
            JComponent.WHEN_IN_FOCUSED_WINDOW
        );
        controls.add(runBtn);

        JButton stopBtn = btn("■  Cancel", UIConstants.COLOR_DANGER);
        controls.add(stopBtn);

        controls.add(new JLabel("Max Rows:") {{ setFont(UIConstants.FONT_SMALL); setForeground(UIConstants.COLOR_TEXT_SECONDARY); }});
        spMaxRows = new JSpinner(new SpinnerNumberModel(500, 1, 50000, 100));
        spMaxRows.setPreferredSize(new Dimension(80, 26));
        controls.add(spMaxRows);

        controls.add(new JSeparator(JSeparator.VERTICAL));

        lblRowCount = new JLabel("0 rows");
        lblRowCount.setFont(UIConstants.FONT_MONO_SMALL);
        lblRowCount.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        controls.add(lblRowCount);

        lblExecTime = new JLabel("0ms");
        lblExecTime.setFont(UIConstants.FONT_MONO_SMALL);
        lblExecTime.setForeground(UIConstants.COLOR_TEXT_MUTED);
        controls.add(lblExecTime);

        queryProgress = new JProgressBar();
        queryProgress.setIndeterminate(false);
        queryProgress.setPreferredSize(new Dimension(100, 16));
        controls.add(queryProgress);

        editorPanel.add(controls, BorderLayout.SOUTH);
        p.add(editorPanel, BorderLayout.NORTH);

        // Results table
        resultsModel = new DynamicTableModel();
        resultsTable = new JTable(resultsModel);
        resultsTable.setFont(UIConstants.FONT_MONO_SMALL);
        resultsTable.setRowHeight(24);
        resultsTable.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        resultsTable.setShowGrid(true);
        resultsTable.setGridColor(UIConstants.COLOR_BORDER);
        resultsTable.setBackground(UIConstants.COLOR_PANEL_BG);
        resultsTable.setForeground(UIConstants.COLOR_TEXT_PRIMARY);
        resultsTable.getTableHeader().setBackground(UIConstants.COLOR_TABLE_HEADER);
        resultsTable.getTableHeader().setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        resultsTable.setSelectionBackground(UIConstants.COLOR_TABLE_SELECTED);
        resultsTable.setAutoCreateRowSorter(true);
        resultsTable.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean f, int r, int c) {
                Component comp = super.getTableCellRendererComponent(t, v, sel, f, r, c);
                if (!sel) comp.setBackground(r % 2 == 0 ? UIConstants.COLOR_PANEL_BG : UIConstants.COLOR_TABLE_ROW_ALT);
                setBorder(new EmptyBorder(0, 6, 0, 6));
                return comp;
            }
        });

        JScrollPane resultScroll = new JScrollPane(resultsTable);
        resultScroll.setBorder(null);
        p.add(resultScroll, BorderLayout.CENTER);

        // Log
        logArea = new JTextArea(4, 0);
        logArea.setFont(UIConstants.FONT_MONO_SMALL);
        logArea.setEditable(false);
        logArea.setBackground(new Color(20, 21, 23));
        logArea.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        JScrollPane logScroll = new JScrollPane(logArea);
        logScroll.setPreferredSize(new Dimension(0, 80));
        logScroll.setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, UIConstants.COLOR_BORDER));
        p.add(logScroll, BorderLayout.SOUTH);

        return p;
    }

    // ---- Schema Browser Tab ----

    private JPanel buildSchemaTab() {
        JPanel p = new JPanel(new BorderLayout());

        JPanel toolbar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 6));
        toolbar.setBackground(UIConstants.COLOR_HEADER_BG);
        JButton loadBtn = btn("↺  Load Schema", UIConstants.COLOR_ACCENT);
        loadBtn.addActionListener(e -> loadSchema());
        toolbar.add(loadBtn);
        p.add(toolbar, BorderLayout.NORTH);

        schemaTreeModel = new DefaultTreeModel(new javax.swing.tree.DefaultMutableTreeNode("Database"));
        schemaTree = new JTree(schemaTreeModel);
        schemaTree.setFont(UIConstants.FONT_MONO_SMALL);
        schemaTree.setBackground(UIConstants.COLOR_PANEL_BG);
        schemaTree.setForeground(UIConstants.COLOR_TEXT_PRIMARY);

        // Double-click to load table preview
        schemaTree.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override public void mouseClicked(java.awt.event.MouseEvent e) {
                if (e.getClickCount() == 2) {
                    var path = schemaTree.getSelectionPath();
                    if (path != null && path.getPathCount() >= 2) {
                        String tableName = path.getLastPathComponent().toString();
                        sqlEditor.setText("SELECT * FROM " +
                            (fSchema.getText().isBlank() ? "" : fSchema.getText() + ".") +
                            tableName + "\nFOR READ ONLY");
                    }
                }
            }
        });

        p.add(new JScrollPane(schemaTree), BorderLayout.CENTER);
        return p;
    }

    // ---- Import Tab ----

    private JPanel buildImportTab() {
        JPanel p = new JPanel(new MigLayout("insets 20, fillx", "[180][grow]"));

        p.add(new JLabel("<html><b>Import Query Results as Transaction Batch</b><br>" +
            "<font color='gray'>Execute a query on the Query tab, then configure and import the results " +
            "as a new transaction batch into TransacSim's database.</font></html>"),
            "span 2, wrap 15");

        p.add(sectionLabel("Batch Configuration"), "span 2, wrap, gapbottom 4");
        p.add(label("Batch Name:")); fBatchName = field("NonStop_Import_" + System.currentTimeMillis() % 10000); p.add(fBatchName, "growx, wrap");
        p.add(label("Transaction Name Prefix:")); fTxName = field("TX"); p.add(fTxName, "growx, wrap");
        p.add(label("Protocol:")); 
        fProtocol = new JTextField("ISO8583");
        p.add(fProtocol, "growx, wrap");
        p.add(label("Default Message Type:")); fMsgType = field("0200"); p.add(fMsgType, "growx, wrap 12");

        p.add(sectionLabel("Field Mapping"), "span 2, wrap, gapbottom 4");
        p.add(new JLabel("<html><font color='gray'>The query results will be mapped to transaction fields.<br>" +
            "Column names will be used as field keys. If a column named 'JSON' exists, its content<br>" +
            "will be parsed as a JSON field map automatically.</font></html>"), "span 2, wrap 8");

        p.add(label("JSON Column (optional):"));
        cbJsonField = new JComboBox<>(new String[]{"(none)", "JSON", "PAYLOAD", "DATA", "FIELDS"});
        p.add(cbJsonField, "growx, wrap 16");

        JButton importBtn = btn("📥  Import Results as Batch", UIConstants.COLOR_SUCCESS);
        importBtn.setFont(UIConstants.FONT_BUTTON);
        importBtn.addActionListener(e -> importAsBatch());
        p.add(importBtn, "span 2, wrap");

        JTextArea importLog = new JTextArea(8, 0);
        importLog.setFont(UIConstants.FONT_MONO_SMALL);
        importLog.setEditable(false);
        importLog.setBackground(new Color(22, 23, 25));
        importLog.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        p.add(new JScrollPane(importLog), "span 2, growx");

        return p;
    }

    // ---- History Tab ----

    private JPanel buildHistoryTab() {
        JPanel p = new JPanel(new BorderLayout());

        historyModel = new DefaultListModel<>();
        historyList = new JList<>(historyModel);
        historyList.setFont(UIConstants.FONT_MONO_SMALL);
        historyList.setBackground(UIConstants.COLOR_PANEL_BG);
        historyList.setForeground(UIConstants.COLOR_TEXT_PRIMARY);
        historyList.setSelectionBackground(UIConstants.COLOR_TABLE_SELECTED);
        historyList.setCellRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> l, Object v, int i, boolean s, boolean f) {
                JLabel lbl = (JLabel) super.getListCellRendererComponent(l, v, i, s, f);
                String sql = v.toString();
                lbl.setText((i+1) + ". " + (sql.length() > 80 ? sql.substring(0, 80) + "..." : sql));
                lbl.setBorder(new EmptyBorder(4, 8, 4, 8));
                return lbl;
            }
        });

        historyList.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override public void mouseClicked(java.awt.event.MouseEvent e) {
                if (e.getClickCount() == 2 && historyList.getSelectedValue() != null) {
                    sqlEditor.setText(historyList.getSelectedValue());
                }
            }
        });

        JPanel toolbar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
        toolbar.setBackground(UIConstants.COLOR_HEADER_BG);
        JButton clearBtn = btn("🗑 Clear History", UIConstants.COLOR_TEXT_SECONDARY);
        clearBtn.addActionListener(e -> historyModel.clear());
        toolbar.add(clearBtn);
        toolbar.add(new JLabel("Double-click to load into editor") {{
            setFont(UIConstants.FONT_SMALL); setForeground(UIConstants.COLOR_TEXT_MUTED); }});
        p.add(toolbar, BorderLayout.NORTH);
        p.add(new JScrollPane(historyList), BorderLayout.CENTER);
        return p;
    }

    private JPanel buildStatusBar() {
        JPanel p = new JPanel(new BorderLayout());
        p.setBackground(UIConstants.COLOR_HEADER_BG);
        p.setBorder(new EmptyBorder(3, 12, 3, 12));
        p.setPreferredSize(new Dimension(0, 26));
        JLabel status = new JLabel("Configure connection on the Connection tab, then execute SQL queries");
        status.setFont(UIConstants.FONT_SMALL);
        status.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        p.add(status, BorderLayout.WEST);
        return p;
    }

    // ---- Logic ----

    private void connect() {
        ExternalDbProfile profile = buildProfile();
        connector = new NonStopConnector(profile);

        setStatus("Connecting...", null);
        queryProgress.setIndeterminate(true);

        new SwingWorker<Boolean, Void>() {
            String error;
            protected Boolean doInBackground() throws Exception {
                try { return connector.connect(); }
                catch (Exception e) { error = e.getMessage(); return false; }
            }
            protected void done() {
                queryProgress.setIndeterminate(false);
                try {
                    boolean ok = get();
                    if (ok) {
                        setStatus("Connected to " + profile.getHost() + ":" + profile.getPort(), true);
                        log("✓ Connected: " + profile);
                    } else {
                        setStatus("Connection failed: " + error, false);
                        log("✗ " + error);
                    }
                } catch (Exception e) {
                    setStatus("Error: " + e.getMessage(), false);
                }
            }
        }.execute();
    }

    private void disconnect() {
        if (connector != null) connector.disconnect();
        setStatus("Disconnected", false);
        log("Disconnected");
    }

    private void testConnection() {
        if (connector == null) { log("Not connected"); return; }
        boolean ok = connector.testConnection();
        log(ok ? "✓ Connection is alive" : "✗ Connection test failed");
    }

    private void executeQuery() {
        if (connector == null) {
            JOptionPane.showMessageDialog(this, "Connect to a database first.");
            return;
        }
        String sql = sqlEditor.getSelectedText();
        if (sql == null || sql.isBlank()) sql = sqlEditor.getText().trim();
        if (sql.isBlank()) return;

        final String finalSql = sql;
        queryProgress.setIndeterminate(true);
        long startMs = System.currentTimeMillis();
        int maxRows = (Integer) spMaxRows.getValue();

        new SwingWorker<List<Map<String, Object>>, Void>() {
            protected List<Map<String, Object>> doInBackground() throws Exception {
                return connector.executeQuery(finalSql, List.of(), maxRows);
            }
            protected void done() {
                long elapsed = System.currentTimeMillis() - startMs;
                queryProgress.setIndeterminate(false);
                try {
                    List<Map<String, Object>> rows = get();
                    resultsModel.setData(rows);
                    autoResizeColumns();
                    lblRowCount.setText(rows.size() + " rows");
                    lblExecTime.setText(elapsed + "ms");
                    log("✓ Query returned " + rows.size() + " rows in " + elapsed + "ms");
                    // Add to history
                    historyModel.add(0, finalSql);
                    if (historyModel.size() > 100) historyModel.remove(100);
                } catch (Exception e) {
                    log("✗ Query error: " + e.getMessage());
                    lblRowCount.setText("error");
                }
            }
        }.execute();
    }

    private void loadSchema() {
        if (connector == null) { log("Not connected"); return; }
        new SwingWorker<List<String>, Void>() {
            protected List<String> doInBackground() throws Exception { return connector.listTables(); }
            protected void done() {
                try {
                    List<String> tables = get();
                    var root = new javax.swing.tree.DefaultMutableTreeNode(
                        fSchema.getText().isBlank() ? "Tables" : fSchema.getText());
                    for (String t : tables) root.add(new javax.swing.tree.DefaultMutableTreeNode(t));
                    schemaTreeModel.setRoot(root);
                    log("✓ Loaded schema: " + tables.size() + " objects");
                } catch (Exception e) { log("✗ Schema error: " + e.getMessage()); }
            }
        }.execute();
    }

    private void importAsBatch() {
        List<Map<String, Object>> data = resultsModel.getData();
        if (data.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Execute a query first to get results to import.");
            return;
        }

        String batchName = fBatchName.getText().trim();
        String namePrefix = fTxName.getText().trim();
        String protocol = fProtocol.getText().trim();
        String msgType = fMsgType.getText().trim();
        String jsonCol = (String) cbJsonField.getSelectedItem();

        new SwingWorker<Integer, Void>() {
            protected Integer doInBackground() throws Exception {
                int saved = 0;
                for (int i = 0; i < data.size(); i++) {
                    Map<String, Object> row = data.get(i);
                    Transaction tx = new Transaction();
                    tx.setName(namePrefix + "_" + (i + 1));
                    tx.setProtocol(Transaction.Protocol.valueOf(protocol));
                    tx.setMessageType(msgType);
                    tx.setBatchName(batchName);
                    tx.setBatchOrder(i + 1);

                    // Try JSON column first
                    if (!"(none)".equals(jsonCol) && row.containsKey(jsonCol)) {
                        try {
                            var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
                            @SuppressWarnings("unchecked")
                            Map<String, String> fields = mapper.readValue(
                                String.valueOf(row.get(jsonCol)), Map.class);
                            tx.setFields(fields);
                        } catch (Exception e) {
                            // Fall through to column mapping
                        }
                    }

                    // Map columns as fields
                    if (tx.getFields().isEmpty()) {
                        for (Map.Entry<String, Object> e : row.entrySet()) {
                            tx.setField(e.getKey(), e.getValue() != null ? String.valueOf(e.getValue()) : "");
                        }
                    }

                    txDao.save(tx);
                    saved++;
                }
                return saved;
            }
            protected void done() {
                try {
                    int saved = get();
                    log("✓ Imported " + saved + " transactions into batch: " + batchName);
                    JOptionPane.showMessageDialog(ExternalDbWindow.this,
                        "Successfully imported " + saved + " transactions\ninto batch: " + batchName);
                } catch (Exception e) {
                    log("✗ Import error: " + e.getMessage());
                }
            }
        }.execute();
    }

    private ExternalDbProfile buildProfile() {
        ExternalDbProfile p = new ExternalDbProfile();
        p.setName("NonStop-" + fHost.getText());
        p.setHost(fHost.getText().trim());
        try { p.setPort(Integer.parseInt(fPort.getText().trim())); } catch (NumberFormatException e) { p.setPort(18650); }
        p.setUsername(fUser.getText().trim());
        p.setPassword(new String(((JPasswordField)fPassword).getPassword()));
        p.setDriverType((NonStopConnector.DriverType) cbDriver.getSelectedItem());
        p.setCatalog(fCatalog.getText().trim());
        p.setSchema(fSchema.getText().trim());
        p.setServerDataSource(fDSN.getText().trim());
        p.setCustomJdbcUrl(fCustomUrl.getText().trim());
        p.setPoolSize((Integer) spPoolSize.getValue());
        p.setConnectTimeoutMs((Integer) spConnTimeout.getValue());
        p.setQueryTimeoutSec((Integer) spQueryTimeout.getValue());
        p.setTestQuery(fTestQuery.getText().trim());
        return p;
    }

    private void setStatus(String msg, Boolean connected) {
        SwingUtilities.invokeLater(() -> {
            if (connected == null) {
                lblConnStatus.setText("  CONNECTING...  ");
                lblConnStatus.setForeground(UIConstants.COLOR_WARNING);
                lblConnStatus.setBorder(BorderFactory.createLineBorder(UIConstants.COLOR_WARNING, 1));
            } else if (connected) {
                lblConnStatus.setText("  CONNECTED  ");
                lblConnStatus.setForeground(UIConstants.COLOR_SUCCESS);
                lblConnStatus.setBorder(BorderFactory.createLineBorder(UIConstants.COLOR_SUCCESS, 1));
            } else {
                lblConnStatus.setText("  DISCONNECTED  ");
                lblConnStatus.setForeground(UIConstants.COLOR_DANGER);
                lblConnStatus.setBorder(BorderFactory.createLineBorder(UIConstants.COLOR_DANGER, 1));
            }
        });
    }

    private void log(String msg) {
        SwingUtilities.invokeLater(() -> {
            if (logArea != null) {
                logArea.append(msg + "\n");
                logArea.setCaretPosition(logArea.getDocument().getLength());
            }
        });
    }

    private void autoResizeColumns() {
        TableColumnModel cm = resultsTable.getColumnModel();
        for (int col = 0; col < resultsTable.getColumnCount(); col++) {
            int width = 80;
            TableCellRenderer hRenderer = resultsTable.getTableHeader().getDefaultRenderer();
            Component hc = hRenderer.getTableCellRendererComponent(resultsTable,
                cm.getColumn(col).getHeaderValue(), false, false, -1, col);
            width = Math.max(width, hc.getPreferredSize().width + 10);
            for (int row = 0; row < Math.min(50, resultsTable.getRowCount()); row++) {
                TableCellRenderer renderer = resultsTable.getCellRenderer(row, col);
                Component c = resultsTable.prepareRenderer(renderer, row, col);
                width = Math.max(width, c.getPreferredSize().width + 10);
            }
            cm.getColumn(col).setPreferredWidth(Math.min(width, 300));
        }
    }

    // ---- UI Helpers ----

    private JLabel sectionLabel(String text) {
        JLabel lbl = new JLabel(text);
        lbl.setFont(UIConstants.FONT_SECTION);
        lbl.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        return lbl;
    }

    private JLabel label(String text) {
        JLabel lbl = new JLabel(text);
        lbl.setFont(UIConstants.FONT_SMALL);
        lbl.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        return lbl;
    }

    private JTextField field(String placeholder) {
        JTextField f = new JTextField();
        if (!placeholder.isBlank()) f.putClientProperty("JTextField.placeholderText", placeholder);
        return f;
    }

    private JButton btn(String text, Color color) {
        JButton b = new JButton(text);
        b.setFont(UIConstants.FONT_BUTTON);
        b.setForeground(color);
        b.setFocusPainted(false);
        b.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createLineBorder(UIConstants.COLOR_BORDER),
            new EmptyBorder(5, 12, 5, 12)
        ));
        return b;
    }

    // ---- Dynamic Table Model ----

    static class DynamicTableModel extends AbstractTableModel {
        private List<String> columns = new ArrayList<>();
        private List<List<Object>> rows = new ArrayList<>();
        private List<Map<String, Object>> rawData = new ArrayList<>();

        void setData(List<Map<String, Object>> data) {
            rawData = data;
            columns = data.isEmpty() ? List.of() : new ArrayList<>(data.get(0).keySet());
            rows = new ArrayList<>();
            for (Map<String, Object> row : data) {
                List<Object> r = new ArrayList<>();
                for (String col : columns) r.add(row.get(col));
                rows.add(r);
            }
            fireTableStructureChanged();
        }

        List<Map<String, Object>> getData() { return rawData; }

        @Override public int getRowCount() { return rows.size(); }
        @Override public int getColumnCount() { return columns.size(); }
        @Override public String getColumnName(int c) { return c < columns.size() ? columns.get(c) : ""; }
        @Override public Object getValueAt(int r, int c) {
            if (r >= rows.size() || c >= columns.size()) return null;
            return rows.get(r).get(c);
        }
    }

    // ════════════════════════════════════════════════════════
    //  SYNC TAB — Exportar/Sincronizar con HP NonStop
    // ════════════════════════════════════════════════════════

    private JPanel buildSyncTab() {
        JPanel root = new JPanel(new BorderLayout(8, 8));
        root.setBackground(UIConstants.COLOR_PANEL_BG);
        root.setBorder(new EmptyBorder(12, 14, 12, 14));

        root.add(buildSyncConfigPanel(), BorderLayout.NORTH);
        root.add(buildSyncLogPanel(),    BorderLayout.CENTER);
        return root;
    }

    private JPanel buildSyncConfigPanel() {
        JPanel outer = new JPanel(new BorderLayout(10, 10));
        outer.setOpaque(false);

        // ── TOP ROW: direction + strategy ───────────────────
        JPanel topRow = new JPanel(new GridLayout(1, 2, 10, 0));
        topRow.setOpaque(false);

        // Direction card
        JPanel dirCard = card("🔀  Dirección de Sincronización");
        cbSyncDir = new JComboBox<>(com.transacsim.db.external.SyncEngine.SyncDirection.values());
        cbSyncDir.setRenderer(new javax.swing.DefaultListCellRenderer() {
            @Override public java.awt.Component getListCellRendererComponent(
                    JList<?> l, Object v, int i, boolean s, boolean f) {
                super.getListCellRendererComponent(l, v, i, s, f);
                if (v instanceof com.transacsim.db.external.SyncEngine.SyncDirection d)
                    setText(switch (d) {
                        case IMPORT  -> "⬇  IMPORT — NonStop → MySQL Local";
                        case EXPORT  -> "⬆  EXPORT — MySQL Local → NonStop";
                        case COMPARE -> "⚖  COMPARE — Comparar sin modificar";
                    });
                return this;
            }
        });
        cbSyncDir.setFont(UIConstants.FONT_SMALL);
        cbSyncDir.addActionListener(e -> onSyncDirChanged());
        addSyncRow(dirCard, "Dirección:", cbSyncDir);

        cbSyncStrategy = new JComboBox<>(com.transacsim.db.external.SyncEngine.SyncStrategy.values());
        cbSyncStrategy.setFont(UIConstants.FONT_SMALL);
        cbSyncStrategy.addActionListener(e -> {
            var s = (com.transacsim.db.external.SyncEngine.SyncStrategy) cbSyncStrategy.getSelectedItem();
            if (s != null) syncLogLine("  Estrategia: " + s.description);
        });
        addSyncRow(dirCard, "Estrategia:", cbSyncStrategy);

        JLabel dirHint = new JLabel(
            "<html><font color='#888888' size='2'>IMPORT: trae datos del NonStop a MySQL local<br>"
            + "EXPORT: empuja datos locales al NonStop<br>"
            + "COMPARE: solo muestra diferencias, sin escribir</font></html>");
        dirHint.setBorder(new EmptyBorder(6, 0, 0, 0));
        dirCard.add(dirHint);
        topRow.add(dirCard);

        // Strategy / options card
        JPanel optCard = card("⚙  Opciones");
        fKeyColumn = new JTextField("id");
        fKeyColumn.setFont(UIConstants.FONT_MONO_SMALL);
        fWhereClause = new JTextField();
        fWhereClause.setFont(UIConstants.FONT_MONO_SMALL);
        fWhereClause.putClientProperty("JTextField.placeholderText", "Ej: created_at > '2026-01-01'");
        spSyncBatchSize = new JSpinner(new SpinnerNumberModel(500, 10, 5000, 100));
        spSyncMaxRows   = new JSpinner(new SpinnerNumberModel(0, 0, 1000000, 1000));
        chkCreateIfMissing = new JCheckBox("Crear tabla local si no existe", false);
        chkCreateIfMissing.setFont(UIConstants.FONT_SMALL);
        chkCreateIfMissing.setOpaque(false);
        chkCreateIfMissing.setForeground(UIConstants.COLOR_TEXT_SECONDARY);

        addSyncRow(optCard, "Columna clave (PK):", fKeyColumn);
        addSyncRow(optCard, "WHERE (opcional):",   fWhereClause);
        addSyncRow(optCard, "Batch size:",         spSyncBatchSize);
        addSyncRow(optCard, "Máx. filas (0=todo):", spSyncMaxRows);
        optCard.add(chkCreateIfMissing);
        topRow.add(optCard);

        outer.add(topRow, BorderLayout.NORTH);

        // ── MIDDLE ROW: table mapping ────────────────────────
        JPanel mapCard = card("🗂  Mapeo de Tablas");
        mapCard.setLayout(new BoxLayout(mapCard, BoxLayout.Y_AXIS));

        // ── Fields: local combo | swap button | remote field ──
        // Using a 3-column panel with fixed center width for the swap button
        cbLocalTable = new JComboBox<>(getLocalTableNames());
        cbLocalTable.setFont(UIConstants.FONT_MONO_SMALL);
        cbLocalTable.setEditable(true);

        fRemoteTable = new JTextField();
        fRemoteTable.setFont(UIConstants.FONT_MONO_SMALL);
        fRemoteTable.putClientProperty("JTextField.placeholderText",
            "Ej: NEO.PAYMENTS.TRANSACTIONS  o  SQLMX.SCHEMA.TABLE");

        // Label row
        JPanel labelRow = new JPanel(new BorderLayout(0, 0));
        labelRow.setOpaque(false);
        labelRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 22));
        labelRow.setBorder(new EmptyBorder(4, 0, 2, 0));

        JLabel lblLocal = new JLabel("Tabla LOCAL (MySQL):");
        lblLocal.setFont(UIConstants.FONT_SMALL);
        lblLocal.setForeground(UIConstants.COLOR_TEXT_SECONDARY);

        // Center placeholder (same width as swap button)
        JLabel lblCenter = new JLabel("");
        lblCenter.setPreferredSize(new Dimension(110, 0));

        JLabel lblRemote = new JLabel("Tabla REMOTA (NonStop):");
        lblRemote.setFont(UIConstants.FONT_SMALL);
        lblRemote.setForeground(UIConstants.COLOR_TEXT_SECONDARY);

        labelRow.add(lblLocal,  BorderLayout.WEST);
        labelRow.add(lblCenter, BorderLayout.CENTER);
        labelRow.add(lblRemote, BorderLayout.EAST);
        mapCard.add(labelRow);

        // Field row: [combo] [swap button] [text field]
        JPanel fieldRow = new JPanel(new BorderLayout(6, 0));
        fieldRow.setOpaque(false);
        fieldRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 34));
        fieldRow.setBorder(new EmptyBorder(0, 0, 6, 0));

        fieldRow.add(cbLocalTable, BorderLayout.CENTER);

        // Swap button — fixed width, centered
        JButton swapBtn = new JButton("⇄  Intercambiar");
        swapBtn.setFont(UIConstants.FONT_SMALL);
        swapBtn.setForeground(UIConstants.COLOR_ACCENT);
        swapBtn.setFocusPainted(false);
        swapBtn.setToolTipText("Intercambiar dirección IMPORT ↔ EXPORT");
        swapBtn.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createLineBorder(UIConstants.COLOR_BORDER),
            new EmptyBorder(4, 10, 4, 10)));
        swapBtn.addActionListener(e -> {
            var cur = (com.transacsim.db.external.SyncEngine.SyncDirection) cbSyncDir.getSelectedItem();
            if (cur == com.transacsim.db.external.SyncEngine.SyncDirection.IMPORT)
                cbSyncDir.setSelectedItem(com.transacsim.db.external.SyncEngine.SyncDirection.EXPORT);
            else if (cur == com.transacsim.db.external.SyncEngine.SyncDirection.EXPORT)
                cbSyncDir.setSelectedItem(com.transacsim.db.external.SyncEngine.SyncDirection.IMPORT);
        });

        JPanel swapPanel = new JPanel(new FlowLayout(FlowLayout.CENTER, 0, 0));
        swapPanel.setOpaque(false);
        swapPanel.setPreferredSize(new Dimension(150, 34));
        swapPanel.add(swapBtn);
        fieldRow.add(swapPanel, BorderLayout.WEST);

        // Put remote field on the right half
        JPanel rightSide = new JPanel(new BorderLayout());
        rightSide.setOpaque(false);
        rightSide.add(fRemoteTable, BorderLayout.CENTER);

        // Re-arrange: local on left, swap in center, remote on right
        // Override with a proper 3-panel layout
        JPanel threeCol = new JPanel(new BorderLayout(6, 0));
        threeCol.setOpaque(false);
        threeCol.setMaximumSize(new Dimension(Integer.MAX_VALUE, 34));
        threeCol.setBorder(new EmptyBorder(0, 0, 6, 0));
        threeCol.add(cbLocalTable,  BorderLayout.CENTER);
        threeCol.add(swapPanel,     BorderLayout.EAST);

        JPanel remotePanel = new JPanel(new BorderLayout(6, 0));
        remotePanel.setOpaque(false);
        remotePanel.setMaximumSize(new Dimension(Integer.MAX_VALUE, 34));
        remotePanel.setBorder(new EmptyBorder(0, 0, 6, 0));
        remotePanel.add(threeCol,    BorderLayout.CENTER);
        remotePanel.add(fRemoteTable, BorderLayout.EAST);
        fRemoteTable.setPreferredSize(new Dimension(440, 30));

        mapCard.add(remotePanel);

        // Button row
        JPanel btnRow = new JPanel(new BorderLayout(8, 0));
        btnRow.setOpaque(false);
        btnRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 30));

        JButton refreshLocal = new JButton("↺  Recargar tablas locales");
        refreshLocal.setFont(UIConstants.FONT_SMALL);
        refreshLocal.setForeground(UIConstants.COLOR_ACCENT);
        refreshLocal.setFocusPainted(false);
        refreshLocal.addActionListener(e -> {
            String[] names = getLocalTableNames();
            cbLocalTable.removeAllItems();
            for (String n : names) cbLocalTable.addItem(n);
        });

        JButton browseRemote = new JButton("📁  Explorar tablas del NonStop");
        browseRemote.setFont(UIConstants.FONT_SMALL);
        browseRemote.setForeground(UIConstants.COLOR_ACCENT);
        browseRemote.setFocusPainted(false);
        browseRemote.addActionListener(e -> browseRemoteTables());

        btnRow.add(refreshLocal,  BorderLayout.WEST);
        btnRow.add(browseRemote, BorderLayout.EAST);
        mapCard.add(btnRow);

        outer.add(mapCard, BorderLayout.CENTER);

        // ── BOTTOM ROW: action buttons + status ─────────────
        JPanel bottom = new JPanel(new BorderLayout(10, 0));
        bottom.setOpaque(false);
        bottom.setBorder(new EmptyBorder(8, 0, 0, 0));

        lblSyncStatus = new JLabel("Listo");
        lblSyncStatus.setFont(UIConstants.FONT_SMALL);
        lblSyncStatus.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        bottom.add(lblSyncStatus, BorderLayout.WEST);

        syncProgress = new JProgressBar(0, 100);
        syncProgress.setStringPainted(true);
        syncProgress.setString("");
        syncProgress.setPreferredSize(new Dimension(0, 20));
        bottom.add(syncProgress, BorderLayout.CENTER);

        JPanel actionBtns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        actionBtns.setOpaque(false);

        JButton previewBtn = syncBtn("🔍 Preview (COMPARE)", new Color(80, 120, 200));
        previewBtn.addActionListener(e -> runSync(true));

        JButton syncBtn = syncBtn("▶  Ejecutar Sync", UIConstants.COLOR_SUCCESS);
        syncBtn.addActionListener(e -> runSync(false));

        JButton cancelBtn = syncBtn("■  Cancelar", UIConstants.COLOR_DANGER);
        cancelBtn.setEnabled(false);
        cancelBtn.addActionListener(e -> {
            if (currentSyncEngine != null) currentSyncEngine.cancel();
            syncLogLine("■ Cancelado por el usuario.");
            cancelBtn.setEnabled(false);
        });

        actionBtns.add(previewBtn);
        actionBtns.add(syncBtn);
        actionBtns.add(cancelBtn);
        bottom.add(actionBtns, BorderLayout.EAST);

        outer.add(bottom, BorderLayout.SOUTH);
        return outer;
    }

    private JPanel buildSyncLogPanel() {
        JPanel p = new JPanel(new BorderLayout());
        p.setBackground(UIConstants.COLOR_PANEL_BG);

        JPanel header = new JPanel(new BorderLayout());
        header.setBackground(UIConstants.COLOR_HEADER_BG);
        header.setBorder(new EmptyBorder(4, 10, 4, 10));
        JLabel title = new JLabel("📋  Log de Sincronización");
        title.setFont(UIConstants.FONT_SMALL);
        title.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        JButton clearBtn = new JButton("Clear");
        clearBtn.setFont(UIConstants.FONT_SMALL);
        clearBtn.setForeground(UIConstants.COLOR_TEXT_MUTED);
        clearBtn.setBorder(new EmptyBorder(2, 6, 2, 6));
        clearBtn.addActionListener(e -> syncLog.setText(""));
        header.add(title,    BorderLayout.WEST);
        header.add(clearBtn, BorderLayout.EAST);
        p.add(header, BorderLayout.NORTH);

        syncLog = new JTextArea();
        syncLog.setEditable(false);
        syncLog.setFont(UIConstants.FONT_MONO_SMALL);
        syncLog.setBackground(new Color(18, 20, 28));
        syncLog.setForeground(new Color(190, 200, 215));
        syncLog.setBorder(new EmptyBorder(8, 10, 8, 10));
        JScrollPane scroll = new JScrollPane(syncLog);
        scroll.setBorder(null);
        p.add(scroll, BorderLayout.CENTER);
        return p;
    }

    // ── Sync actions ──────────────────────────────────────────

    private void onSyncDirChanged() {
        var dir = (com.transacsim.db.external.SyncEngine.SyncDirection) cbSyncDir.getSelectedItem();
        if (dir == null) return;
        // COMPARE forces COMPARE_ONLY strategy
        if (dir == com.transacsim.db.external.SyncEngine.SyncDirection.COMPARE) {
            cbSyncStrategy.setSelectedItem(com.transacsim.db.external.SyncEngine.SyncStrategy.COMPARE_ONLY);
            cbSyncStrategy.setEnabled(false);
        } else {
            cbSyncStrategy.setEnabled(true);
        }
    }

    private void runSync(boolean compareOnly) {
        if (connector == null || !connector.isConnected()) {
            JOptionPane.showMessageDialog(this,
                "Conectate al NonStop primero desde la pestaña 🔌 Connection.",
                "Sin conexión", JOptionPane.WARNING_MESSAGE);
            return;
        }

        String localTable  = (String) cbLocalTable.getSelectedItem();
        String remoteTable = fRemoteTable.getText().trim();
        if (localTable == null || localTable.isBlank()) {
            JOptionPane.showMessageDialog(this, "Seleccioná la tabla LOCAL.", "Error", JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (remoteTable.isBlank()) {
            JOptionPane.showMessageDialog(this,
                "Ingresá el nombre de la tabla REMOTA (ej: NEO.PAYMENTS.TRANSACTIONS).",
                "Error", JOptionPane.WARNING_MESSAGE);
            return;
        }

        var dir = compareOnly
            ? com.transacsim.db.external.SyncEngine.SyncDirection.COMPARE
            : (com.transacsim.db.external.SyncEngine.SyncDirection) cbSyncDir.getSelectedItem();
        var strategy = compareOnly
            ? com.transacsim.db.external.SyncEngine.SyncStrategy.COMPARE_ONLY
            : (com.transacsim.db.external.SyncEngine.SyncStrategy) cbSyncStrategy.getSelectedItem();

        // Confirmation for destructive operations
        if (!compareOnly && strategy == com.transacsim.db.external.SyncEngine.SyncStrategy.FULL_REPLACE) {
            int confirm = JOptionPane.showConfirmDialog(this,
                "<html>⚠  <b>FULL REPLACE</b> va a eliminar TODOS los datos de la tabla destino antes de insertar.<br>"
                + "Tabla: <b>" + (dir == com.transacsim.db.external.SyncEngine.SyncDirection.IMPORT
                    ? localTable : remoteTable) + "</b><br><br>"
                + "¿Confirmás esta operación?</html>",
                "Confirmar FULL REPLACE", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
            if (confirm != JOptionPane.YES_OPTION) return;
        }

        var config = new com.transacsim.db.external.SyncEngine.SyncConfig(
            dir, strategy, localTable, remoteTable,
            fKeyColumn.getText().trim().isBlank() ? "id" : fKeyColumn.getText().trim(),
            ((Number) spSyncBatchSize.getValue()).intValue(),
            ((Number) spSyncMaxRows.getValue()).intValue(),
            chkCreateIfMissing.isSelected(),
            fWhereClause.getText().trim()
        );

        syncLog.setText("");
        syncProgress.setValue(0);
        syncProgress.setString("Iniciando...");
        lblSyncStatus.setText("▶ Ejecutando...");
        lblSyncStatus.setForeground(UIConstants.COLOR_SUCCESS);

        currentSyncEngine = new com.transacsim.db.external.SyncEngine(connector);
        currentSyncEngine.setOnProgress(msg -> SwingUtilities.invokeLater(() -> syncLogLine(msg)));
        currentSyncEngine.setOnPercent(pct -> SwingUtilities.invokeLater(() -> {
            syncProgress.setValue(pct);
            syncProgress.setString(pct + "%");
        }));

        SwingWorker<com.transacsim.db.external.SyncEngine.SyncResult, Void> worker = new SwingWorker<>() {
            protected com.transacsim.db.external.SyncEngine.SyncResult doInBackground() {
                return currentSyncEngine.sync(config);
            }
            protected void done() {
                try {
                    var result = get();
                    syncProgress.setValue(100);
                    if (result.success()) {
                        syncProgress.setString("✓ Completado");
                        lblSyncStatus.setText("✓ Sync completado");
                        lblSyncStatus.setForeground(UIConstants.COLOR_SUCCESS);
                        syncLogLine("─".repeat(60));
                        syncLogLine(String.format(
                            "✓ RESULTADO — Leídas: %d | Insertadas: %d | Actualizadas: %d | Omitidas: %d | Eliminadas: %d | Tiempo: %.1f s",
                            result.rowsRead(), result.rowsInserted(), result.rowsUpdated(),
                            result.rowsSkipped(), result.rowsDeleted(), result.durationMs() / 1000.0));
                    } else {
                        syncProgress.setString("✗ Error");
                        lblSyncStatus.setText("✗ Error en sync");
                        lblSyncStatus.setForeground(UIConstants.COLOR_DANGER);
                        syncLogLine("✗ ERROR: " + result.errorMessage());
                    }
                } catch (Exception ex) {
                    lblSyncStatus.setText("✗ Error inesperado");
                    lblSyncStatus.setForeground(UIConstants.COLOR_DANGER);
                    syncLogLine("✗ Excepción: " + ex.getMessage());
                }
            }
        };
        worker.execute();
    }

    private void browseRemoteTables() {
        if (connector == null || !connector.isConnected()) {
            JOptionPane.showMessageDialog(this, "Conectate al NonStop primero.", "Sin conexión", JOptionPane.WARNING_MESSAGE);
            return;
        }
        new SwingWorker<java.util.List<String>, Void>() {
            protected java.util.List<String> doInBackground() throws Exception {
                return connector.listTables();
            }
            protected void done() {
                try {
                    java.util.List<String> tables = get();
                    if (tables.isEmpty()) {
                        JOptionPane.showMessageDialog(ExternalDbWindow.this,
                            "No se encontraron tablas en el esquema remoto configurado.",
                            "Sin tablas", JOptionPane.INFORMATION_MESSAGE);
                        return;
                    }
                    String selected = (String) JOptionPane.showInputDialog(
                        ExternalDbWindow.this,
                        "Seleccioná la tabla remota:",
                        "Tablas en NonStop",
                        JOptionPane.PLAIN_MESSAGE, null,
                        tables.toArray(), tables.get(0));
                    if (selected != null) fRemoteTable.setText(selected);
                } catch (Exception ex) {
                    JOptionPane.showMessageDialog(ExternalDbWindow.this,
                        "Error al listar tablas: " + ex.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    private String[] getLocalTableNames() {
        java.util.List<String> names = new java.util.ArrayList<>();
        try (java.sql.Connection conn = com.transacsim.db.DatabaseManager.getInstance().getConnection()) {
            // DatabaseMetaData is not AutoCloseable — obtain it normally
            java.sql.DatabaseMetaData meta = conn.getMetaData();
            try (java.sql.ResultSet rs = meta.getTables(null, null, "%",
                    new String[]{"TABLE"})) {
                while (rs.next()) names.add(rs.getString("TABLE_NAME"));
            }
        } catch (Exception e) {
            // fallback to known tables if local DB is not reachable
            names = java.util.Arrays.asList(
                "transactions", "validation_cases", "batch_tags",
                "ndc_sessions", "run_results");
        }
        return names.toArray(new String[0]);
    }

    private void syncLogLine(String msg) {
        syncLog.append(msg + "\n");
        syncLog.setCaretPosition(syncLog.getDocument().getLength());
    }

    // ── Sync UI helpers ───────────────────────────────────────

    private JPanel card(String title) {
        JPanel p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        p.setOpaque(false);
        TitledBorder b = BorderFactory.createTitledBorder(
            BorderFactory.createLineBorder(UIConstants.COLOR_BORDER), title);
        b.setTitleColor(UIConstants.COLOR_TEXT_SECONDARY);
        b.setTitleFont(UIConstants.FONT_SMALL);
        p.setBorder(BorderFactory.createCompoundBorder(b, new EmptyBorder(6, 8, 8, 8)));
        return p;
    }

    private void addSyncRow(JPanel p, String label, JComponent field) {
        JPanel row = new JPanel(new BorderLayout(8, 0));
        row.setOpaque(false);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 30));
        row.setBorder(new EmptyBorder(3, 0, 3, 0));
        JLabel lbl = new JLabel(label);
        lbl.setFont(UIConstants.FONT_SMALL);
        lbl.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        lbl.setPreferredSize(new Dimension(155, 0));
        row.add(lbl, BorderLayout.WEST);
        row.add(field, BorderLayout.CENTER);
        p.add(row);
    }

    private JButton syncBtn(String text, Color color) {
        JButton b = new JButton(text);
        b.setFont(UIConstants.FONT_BUTTON);
        b.setForeground(color);
        b.setFocusPainted(false);
        b.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createLineBorder(color.darker(), 1),
            new EmptyBorder(6, 14, 6, 14)));
        return b;
    }


}