package com.transacsim.ui.simulator;

import com.transacsim.simulator.NonStopSimulator;
import com.transacsim.ui.UIConstants;
import org.fife.ui.rsyntaxtextarea.RSyntaxTextArea;
import org.fife.ui.rsyntaxtextarea.SyntaxConstants;
import org.fife.ui.rtextarea.RTextScrollPane;

import javax.swing.*;
import javax.swing.border.*;
import javax.swing.table.*;
import java.awt.*;
import java.util.*;
import java.util.List;

/**
 * NonStop DB Simulator Window.
 *
 * Tabs:
 *   🖥 Control     — start/stop server, copy JDBC URL
 *   🗂 Schema      — table stats, truncate, preview
 *   🔢 Generador   — generate test data per table and scenario
 *   📋 SQL Console — direct SQL against the simulator
 *   ℹ  Guía        — step-by-step usage guide
 */
public class NonStopSimulatorWindow extends JFrame {

    private NonStopSimulator sim;

    // ── Control tab ───────────────────────────────────────────
    private JSpinner   spPort;
    private JRadioButton rbMemory, rbFile;
    private JTextField fDataPath, fSchema;
    private JButton    btnStart, btnStop;
    private JLabel     lblStatus;
    private JTextArea  jdbcUrlArea;
    private JTextArea  connInfoArea;

    // ── Schema tab ────────────────────────────────────────────
    private JTable     statsTable;
    private DefaultTableModel statsModel;

    // ── Generator tab ─────────────────────────────────────────
    private JComboBox<String>                       cbGenTable;
    private JSpinner                                spGenRows;
    private JComboBox<NonStopSimulator.DataScenario> cbScenario;
    private JProgressBar                            genProgress;
    private JLabel                                  lblGenStatus;

    // ── Sync Lab ──────────────────────────────────────────────
    private JComboBox<String>  cbSyncDirection;
    private JComboBox<String>  cbSyncStrategy;
    private JComboBox<String>  cbSyncLocalTable;
    private JComboBox<String>  cbSyncRemoteTable;
    private JTextField         fSyncKeyCol, fSyncWhere;
    private JProgressBar       syncLabProgress;
    private JTextArea          syncLabLog;
    private JLabel             lblSyncLabStatus;

    // ── SQL Console ───────────────────────────────────────────
    private RSyntaxTextArea sqlEditor;
    private JTable          sqlResultTable;
    private DynamicTableModel sqlResultModel;
    private JLabel          lblSqlStatus;

    // ── Shared log ────────────────────────────────────────────
    private JTextArea logArea;
    private javax.swing.Timer statsRefreshTimer;

    // ─────────────────────────────────────────────────────────

    public NonStopSimulatorWindow(Frame parent) {
        super("TransacSim — NonStop DB Simulator");
        initUI();
        setSize(1100, 780);
        setMinimumSize(new Dimension(900, 650));
        setLocationRelativeTo(parent);
    }

    // ════════════════════════════════════════════════════════
    //  UI BUILD
    // ════════════════════════════════════════════════════════

    private void initUI() {
        setLayout(new BorderLayout());
        add(buildHeader(), BorderLayout.NORTH);

        JTabbedPane tabs = new JTabbedPane();
        tabs.setFont(UIConstants.FONT_BODY);
        tabs.addTab("🖥  Control",       buildControlTab());
        tabs.addTab("🗂  Schema",        buildSchemaTab());
        tabs.addTab("🔢  Generador",     buildGeneratorTab());
        tabs.addTab("🔄  Sync Lab",      buildSyncLabTab());
        tabs.addTab("📋  SQL Console",   buildSqlConsoleTab());
        tabs.addTab("ℹ  Guía de Uso",   buildGuideTab());
        add(tabs, BorderLayout.CENTER);
        add(buildLogPanel(), BorderLayout.SOUTH);
    }

    private JPanel buildHeader() {
        JPanel p = new JPanel(new BorderLayout());
        p.setBackground(UIConstants.COLOR_HEADER_BG);
        p.setBorder(new EmptyBorder(10, 16, 10, 16));

        JPanel left = new JPanel(new GridLayout(2, 1));
        left.setOpaque(false);
        JLabel title = new JLabel("🧪  NonStop DB Simulator");
        title.setFont(UIConstants.FONT_TITLE);
        title.setForeground(new Color(130, 200, 255));
        JLabel sub = new JLabel(
            "Servidor SQL embebido (H2) que emula HP NonStop SQL/MP · SQL/MX — practicá sync sin host real");
        sub.setFont(UIConstants.FONT_SMALL);
        sub.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        left.add(title); left.add(sub);
        p.add(left, BorderLayout.WEST);

        lblStatus = new JLabel("  STOPPED  ");
        lblStatus.setFont(UIConstants.FONT_MONO_SMALL);
        lblStatus.setForeground(UIConstants.COLOR_DANGER);
        lblStatus.setBorder(BorderFactory.createLineBorder(UIConstants.COLOR_DANGER, 1));
        p.add(lblStatus, BorderLayout.EAST);
        return p;
    }

    // ── Tab 1: Control ────────────────────────────────────────

    private JPanel buildControlTab() {
        JPanel root = new JPanel(new BorderLayout(12, 12));
        root.setBackground(UIConstants.COLOR_PANEL_BG);
        root.setBorder(new EmptyBorder(14, 14, 14, 14));

        // Left: config
        JPanel left = new JPanel();
        left.setLayout(new BoxLayout(left, BoxLayout.Y_AXIS));
        left.setOpaque(false);
        left.setPreferredSize(new Dimension(360, 0));

        // Server config section
        JPanel cfgCard = sec("⚙  Configuración del Servidor");
        spPort = new JSpinner(new SpinnerNumberModel(9092, 1024, 65535, 1));
        fSchema = new JTextField("NEO");
        cfgCard.add(row("Puerto TCP:", spPort));
        cfgCard.add(row("Schema:", fSchema));
        left.add(cfgCard);
        left.add(vgap(10));

        // Persistence mode
        JPanel modeCard = sec("💾  Modo de Persistencia");
        rbMemory = new JRadioButton("In-Memory (rápido, datos volátiles)", true);
        rbFile   = new JRadioButton("File (persiste entre sesiones)");
        rbMemory.setFont(UIConstants.FONT_SMALL); rbMemory.setOpaque(false);
        rbMemory.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        rbFile.setFont(UIConstants.FONT_SMALL);   rbFile.setOpaque(false);
        rbFile.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        ButtonGroup bg = new ButtonGroup();
        bg.add(rbMemory); bg.add(rbFile);

        fDataPath = new JTextField("simulator/nonstop_sim");
        fDataPath.setFont(UIConstants.FONT_MONO_SMALL);
        fDataPath.setEnabled(false);
        rbFile.addChangeListener(e -> fDataPath.setEnabled(rbFile.isSelected()));

        JPanel rbPanel = new JPanel(new GridLayout(2, 1, 0, 4));
        rbPanel.setOpaque(false);
        rbPanel.setMaximumSize(new Dimension(Integer.MAX_VALUE, 50));
        rbPanel.add(rbMemory); rbPanel.add(rbFile);
        modeCard.add(rbPanel);
        modeCard.add(vgap(4));
        modeCard.add(row("Ruta de datos:", fDataPath));
        left.add(modeCard);
        left.add(vgap(10));

        // Start / Stop buttons
        JPanel btns = new JPanel(new GridLayout(1, 2, 8, 0));
        btns.setOpaque(false);
        btns.setMaximumSize(new Dimension(Integer.MAX_VALUE, 44));

        btnStart = new JButton("▶  INICIAR SERVIDOR");
        btnStart.setFont(UIConstants.FONT_BUTTON);
        btnStart.setBackground(UIConstants.COLOR_SUCCESS);
        btnStart.setForeground(Color.WHITE);
        btnStart.setFocusPainted(false);
        btnStart.addActionListener(e -> startSimulator());

        btnStop = new JButton("■  DETENER");
        btnStop.setFont(UIConstants.FONT_BUTTON);
        btnStop.setBackground(UIConstants.COLOR_DANGER);
        btnStop.setForeground(Color.WHITE);
        btnStop.setFocusPainted(false);
        btnStop.setEnabled(false);
        btnStop.addActionListener(e -> stopSimulator());

        btns.add(btnStart); btns.add(btnStop);
        left.add(btns);
        left.add(Box.createVerticalGlue());
        root.add(left, BorderLayout.WEST);

        // Right: connection info
        JPanel right = new JPanel(new BorderLayout(0, 10));
        right.setOpaque(false);

        // JDBC URL box
        JPanel urlCard = sec("🔗  JDBC URL para External DB");
        jdbcUrlArea = new JTextArea(2, 40);
        jdbcUrlArea.setFont(new Font("JetBrains Mono", Font.PLAIN, 12));
        jdbcUrlArea.setBackground(new Color(24, 28, 38));
        jdbcUrlArea.setForeground(new Color(130, 200, 255));
        jdbcUrlArea.setEditable(false);
        jdbcUrlArea.setLineWrap(true);
        jdbcUrlArea.setText("(Iniciá el servidor para ver el URL)");
        jdbcUrlArea.setBorder(new EmptyBorder(8, 10, 8, 10));
        JScrollPane urlScroll = new JScrollPane(jdbcUrlArea);
        urlScroll.setBorder(BorderFactory.createLineBorder(UIConstants.COLOR_BORDER));
        urlScroll.setMaximumSize(new Dimension(Integer.MAX_VALUE, 70));

        JButton copyBtn = new JButton("📋  Copiar URL");
        copyBtn.setFont(UIConstants.FONT_SMALL);
        copyBtn.setForeground(UIConstants.COLOR_ACCENT);
        copyBtn.addActionListener(e -> {
            java.awt.datatransfer.Clipboard cb =
                Toolkit.getDefaultToolkit().getSystemClipboard();
            cb.setContents(new java.awt.datatransfer.StringSelection(jdbcUrlArea.getText()), null);
            logLine("✓ JDBC URL copiado al portapapeles");
        });

        urlCard.add(urlScroll);
        urlCard.add(vgap(6));
        urlCard.add(copyBtn);
        right.add(urlCard, BorderLayout.NORTH);

        // Full connection info box
        JPanel infoCard = sec("📋  Parámetros de Conexión Completos");
        connInfoArea = new JTextArea(8, 40);
        connInfoArea.setFont(new Font("JetBrains Mono", Font.PLAIN, 11));
        connInfoArea.setBackground(new Color(20, 24, 34));
        connInfoArea.setForeground(new Color(180, 195, 210));
        connInfoArea.setEditable(false);
        connInfoArea.setBorder(new EmptyBorder(8, 10, 8, 10));
        connInfoArea.setText(
            "Host:     localhost\n" +
            "Port:     9092\n" +
            "Driver:   org.h2.Driver\n" +
            "URL:      (iniciá el servidor)\n" +
            "User:     SA\n" +
            "Password: (vacío)\n\n" +
            "En External DB → Connection:\n" +
            "  Seleccioná 'Generic JDBC'\n" +
            "  Pegá el JDBC URL en 'Custom URL'");
        JScrollPane infoScroll = new JScrollPane(connInfoArea);
        infoScroll.setBorder(BorderFactory.createLineBorder(UIConstants.COLOR_BORDER));
        infoCard.add(infoScroll);
        right.add(infoCard, BorderLayout.CENTER);

        root.add(right, BorderLayout.CENTER);
        return root;
    }

    // ── Tab 2: Schema ─────────────────────────────────────────

    private JPanel buildSchemaTab() {
        JPanel root = new JPanel(new BorderLayout(0, 10));
        root.setBackground(UIConstants.COLOR_PANEL_BG);
        root.setBorder(new EmptyBorder(14, 14, 14, 14));

        // Stats table
        String[] cols = {"Tabla", "Filas", "Columnas", "Descripción"};
        statsModel = new DefaultTableModel(cols, 0) {
            @Override public boolean isCellEditable(int r, int c) { return false; }
        };
        statsTable = new JTable(statsModel);
        statsTable.setFont(UIConstants.FONT_MONO_SMALL);
        statsTable.setRowHeight(30);
        statsTable.setShowGrid(false);
        statsTable.setBackground(UIConstants.COLOR_PANEL_BG);
        statsTable.setForeground(UIConstants.COLOR_TEXT_PRIMARY);
        statsTable.setSelectionBackground(UIConstants.COLOR_TABLE_SELECTED);
        statsTable.getTableHeader().setBackground(UIConstants.COLOR_TABLE_HEADER);
        statsTable.getTableHeader().setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        statsTable.getTableHeader().setFont(UIConstants.FONT_SMALL);
        statsTable.getColumnModel().getColumn(0).setPreferredWidth(160);
        statsTable.getColumnModel().getColumn(1).setPreferredWidth(80);
        statsTable.getColumnModel().getColumn(2).setPreferredWidth(80);
        statsTable.getColumnModel().getColumn(3).setPreferredWidth(400);

        loadSchemaStats();
        JScrollPane tableScroll = new JScrollPane(statsTable);
        tableScroll.setBorder(BorderFactory.createLineBorder(UIConstants.COLOR_BORDER));
        root.add(tableScroll, BorderLayout.CENTER);

        // Buttons
        JPanel btns = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        btns.setOpaque(false);

        JButton refreshBtn = schemaBtn("↺  Actualizar", UIConstants.COLOR_ACCENT);
        refreshBtn.addActionListener(e -> refreshStats());

        JButton previewBtn = schemaBtn("👁  Ver datos (TOP 100)", UIConstants.COLOR_INFO);
        previewBtn.addActionListener(e -> previewSelectedTable());

        JButton truncateBtn = schemaBtn("🗑  Vaciar tabla", UIConstants.COLOR_DANGER);
        truncateBtn.addActionListener(e -> truncateSelectedTable());

        btns.add(refreshBtn);
        btns.add(previewBtn);
        btns.add(truncateBtn);

        JLabel hint = new JLabel("  Seleccioná una tabla para ver datos o vaciarla");
        hint.setFont(UIConstants.FONT_SMALL);
        hint.setForeground(UIConstants.COLOR_TEXT_MUTED);
        btns.add(hint);

        root.add(btns, BorderLayout.SOUTH);
        return root;
    }

    // ── Tab 3: Generator ──────────────────────────────────────

    private JPanel buildGeneratorTab() {
        JPanel root = new JPanel(new BorderLayout(12, 12));
        root.setBackground(UIConstants.COLOR_PANEL_BG);
        root.setBorder(new EmptyBorder(14, 14, 14, 14));

        JPanel left = new JPanel();
        left.setLayout(new BoxLayout(left, BoxLayout.Y_AXIS));
        left.setOpaque(false);
        left.setPreferredSize(new Dimension(380, 0));

        JPanel cfgCard = sec("🔢  Parámetros de Generación");

        cbGenTable = new JComboBox<>(new String[]{
            "TRANSACTIONS", "CARD_TABLE", "TERMINAL_TABLE", "AUDIT_LOG"});
        cbGenTable.setFont(UIConstants.FONT_MONO_SMALL);

        spGenRows = new JSpinner(new SpinnerNumberModel(100, 1, 100_000, 100));

        cbScenario = new JComboBox<>(NonStopSimulator.DataScenario.values());
        cbScenario.setFont(UIConstants.FONT_SMALL);
        cbScenario.addActionListener(e -> {
            var s = (NonStopSimulator.DataScenario) cbScenario.getSelectedItem();
            if (s != null) lblGenStatus.setText(s.description);
        });

        cfgCard.add(row("Tabla destino:",  cbGenTable));
        cfgCard.add(row("Cantidad filas:", spGenRows));
        cfgCard.add(row("Escenario:",      cbScenario));
        left.add(cfgCard);
        left.add(vgap(10));

        // Scenario descriptions
        JPanel descCard = sec("ℹ  Escenarios Disponibles");
        for (NonStopSimulator.DataScenario s : NonStopSimulator.DataScenario.values()) {
            JPanel item = new JPanel(new BorderLayout(6, 0));
            item.setOpaque(false);
            item.setMaximumSize(new Dimension(Integer.MAX_VALUE, 26));
            JLabel key = new JLabel(s.label + ":");
            key.setFont(UIConstants.FONT_MONO_SMALL);
            key.setForeground(UIConstants.COLOR_ACCENT);
            key.setPreferredSize(new Dimension(180, 0));
            JLabel val = new JLabel("<html><font size='2' color='#888888'>"
                + s.description + "</font></html>");
            item.add(key, BorderLayout.WEST);
            item.add(val, BorderLayout.CENTER);
            descCard.add(item);
        }
        left.add(descCard);
        left.add(vgap(10));

        genProgress = new JProgressBar(0, 100);
        genProgress.setStringPainted(true);
        genProgress.setString("");
        genProgress.setMaximumSize(new Dimension(Integer.MAX_VALUE, 22));

        lblGenStatus = new JLabel("Seleccioná tabla, cantidad y escenario");
        lblGenStatus.setFont(UIConstants.FONT_SMALL);
        lblGenStatus.setForeground(UIConstants.COLOR_TEXT_MUTED);
        lblGenStatus.setMaximumSize(new Dimension(Integer.MAX_VALUE, 20));

        JButton genBtn = new JButton("▶  Generar Datos");
        genBtn.setFont(UIConstants.FONT_BUTTON);
        genBtn.setBackground(UIConstants.COLOR_SUCCESS);
        genBtn.setForeground(Color.WHITE);
        genBtn.setFocusPainted(false);
        genBtn.setMaximumSize(new Dimension(Integer.MAX_VALUE, 44));
        genBtn.addActionListener(e -> generateData());

        JButton genAllBtn = new JButton("★  Generar todas las tablas (100 filas c/u)");
        genAllBtn.setFont(UIConstants.FONT_SMALL);
        genAllBtn.setForeground(UIConstants.COLOR_WARNING);
        genAllBtn.setFocusPainted(false);
        genAllBtn.setMaximumSize(new Dimension(Integer.MAX_VALUE, 34));
        genAllBtn.addActionListener(e -> generateAllTables());

        left.add(genProgress);
        left.add(vgap(4));
        left.add(lblGenStatus);
        left.add(vgap(8));
        left.add(genBtn);
        left.add(vgap(6));
        left.add(genAllBtn);
        left.add(Box.createVerticalGlue());
        root.add(left, BorderLayout.WEST);

        // Right: preview after generation
        JPanel right = sec("👁  Vista Previa (últimas filas generadas)");
        right.setLayout(new BorderLayout());

        sqlResultModel = new DynamicTableModel();
        sqlResultTable = new JTable(sqlResultModel);
        sqlResultTable.setFont(UIConstants.FONT_MONO_SMALL);
        sqlResultTable.setRowHeight(26);
        sqlResultTable.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        sqlResultTable.setShowGrid(false);
        sqlResultTable.setBackground(UIConstants.COLOR_PANEL_BG);
        sqlResultTable.setForeground(UIConstants.COLOR_TEXT_PRIMARY);
        sqlResultTable.getTableHeader().setBackground(UIConstants.COLOR_TABLE_HEADER);
        sqlResultTable.getTableHeader().setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        sqlResultTable.getTableHeader().setFont(UIConstants.FONT_SMALL);

        JScrollPane tableScroll = new JScrollPane(sqlResultTable,
            JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,
            JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED);
        tableScroll.setBorder(BorderFactory.createLineBorder(UIConstants.COLOR_BORDER));
        right.add(tableScroll, BorderLayout.CENTER);
        root.add(right, BorderLayout.CENTER);

        return root;
    }

    // ── Tab 4: Sync Lab ──────────────────────────────────────

    private JPanel buildSyncLabTab() {
        JPanel root = new JPanel(new BorderLayout(10, 10));
        root.setBackground(UIConstants.COLOR_PANEL_BG);
        root.setBorder(new EmptyBorder(12, 14, 12, 14));

        // ── Top: config panels ───────────────────────────────
        JPanel topRow = new JPanel(new GridLayout(1, 2, 10, 0));
        topRow.setOpaque(false);
        topRow.setPreferredSize(new Dimension(0, 220));

        // Left: direction + strategy
        JPanel dirCard = sec("🔀  Operación de Sincronización");

        cbSyncDirection = new JComboBox<>(new String[]{
            "⬇  IMPORT — Simulador → MySQL Local",
            "⬆  EXPORT — MySQL Local → Simulador",
            "⚖  COMPARE — Solo comparar (sin escribir)"
        });
        cbSyncDirection.setFont(UIConstants.FONT_SMALL);

        cbSyncStrategy = new JComboBox<>(new String[]{
            "Incremental (solo filas nuevas)",
            "Upsert (INSERT + UPDATE)",
            "Reemplazo completo (TRUNCATE + INSERT)",
            "Solo comparar"
        });
        cbSyncStrategy.setFont(UIConstants.FONT_SMALL);
        cbSyncDirection.addActionListener(e -> {
            boolean isCompare = cbSyncDirection.getSelectedIndex() == 2;
            cbSyncStrategy.setEnabled(!isCompare);
            if (isCompare) cbSyncStrategy.setSelectedIndex(3);
        });

        dirCard.add(row("Dirección:", cbSyncDirection));
        dirCard.add(row("Estrategia:", cbSyncStrategy));

        // Direction description
        JLabel[] dirDescs = {
            new JLabel("<html><font color='#888' size='2'>⬇ IMPORT: trae datos del simulador a tu MySQL local.<br>Ideal para probar cómo recibís datos del NonStop real.</font></html>"),
            new JLabel("<html><font color='#888' size='2'>⬆ EXPORT: envía datos de MySQL local al simulador.<br>Ideal para probar cómo publicás datos hacia el NonStop.</font></html>"),
            new JLabel("<html><font color='#888' size='2'>⚖ COMPARE: solo muestra diferencias entre ambas tablas.<br>No modifica ningún dato. Útil para auditoría.</font></html>")
        };
        JLabel dirDesc = dirDescs[0];
        dirDesc.setFont(UIConstants.FONT_SMALL);
        dirDesc.setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));
        dirDesc.setBorder(new EmptyBorder(6, 0, 0, 0));
        dirCard.add(dirDesc);
        cbSyncDirection.addActionListener(e -> {
            int idx = cbSyncDirection.getSelectedIndex();
            dirDesc.setText(dirDescs[idx].getText());
        });
        topRow.add(dirCard);

        // Right: table mapping
        JPanel mapCard = sec("🗂  Mapeo de Tablas");
        cbSyncLocalTable  = new JComboBox<>(new String[]{
            "transactions", "validation_cases", "batch_tags", "ndc_sessions"});
        cbSyncLocalTable.setFont(UIConstants.FONT_MONO_SMALL);
        cbSyncLocalTable.setEditable(true);
        cbSyncRemoteTable = new JComboBox<>(new String[]{
            "NEO.TRANSACTIONS", "NEO.CARD_TABLE", "NEO.TERMINAL_TABLE", "NEO.AUDIT_LOG"});
        cbSyncRemoteTable.setFont(UIConstants.FONT_MONO_SMALL);
        cbSyncRemoteTable.setEditable(true);
        fSyncKeyCol = new JTextField("id");
        fSyncKeyCol.setFont(UIConstants.FONT_MONO_SMALL);
        fSyncWhere  = new JTextField();
        fSyncWhere.setFont(UIConstants.FONT_MONO_SMALL);
        fSyncWhere.putClientProperty("JTextField.placeholderText", "Opcional: ej. TX_DATE > '20260101'");

        mapCard.add(row("Tabla LOCAL (MySQL):",   cbSyncLocalTable));
        mapCard.add(row("Tabla REMOTA (Sim.):",   cbSyncRemoteTable));
        mapCard.add(row("Columna clave (PK):",    fSyncKeyCol));
        mapCard.add(row("WHERE (opcional):",       fSyncWhere));
        topRow.add(mapCard);

        root.add(topRow, BorderLayout.NORTH);

        // ── Middle: log ──────────────────────────────────────
        JPanel logCard = new JPanel(new BorderLayout());
        logCard.setOpaque(false);
        TitledBorder lb = BorderFactory.createTitledBorder(
            BorderFactory.createLineBorder(UIConstants.COLOR_BORDER), "📋  Log de Sincronización");
        lb.setTitleColor(UIConstants.COLOR_TEXT_SECONDARY);
        lb.setTitleFont(UIConstants.FONT_SMALL);
        logCard.setBorder(lb);

        syncLabLog = new JTextArea();
        syncLabLog.setEditable(false);
        syncLabLog.setFont(UIConstants.FONT_MONO_SMALL);
        syncLabLog.setBackground(new Color(18, 20, 28));
        syncLabLog.setForeground(new Color(190, 200, 215));
        syncLabLog.setBorder(new EmptyBorder(6, 8, 6, 8));
        JScrollPane logScroll = new JScrollPane(syncLabLog);
        logScroll.setBorder(null);
        logCard.add(logScroll, BorderLayout.CENTER);
        root.add(logCard, BorderLayout.CENTER);

        // ── Bottom: progress + buttons ───────────────────────
        JPanel bottom = new JPanel(new BorderLayout(10, 0));
        bottom.setOpaque(false);
        bottom.setBorder(new EmptyBorder(8, 0, 0, 0));

        syncLabProgress = new JProgressBar(0, 100);
        syncLabProgress.setStringPainted(true);
        syncLabProgress.setString("");
        syncLabProgress.setPreferredSize(new Dimension(0, 22));
        lblSyncLabStatus = new JLabel("Iniciá el simulador y configurá el mapeo");
        lblSyncLabStatus.setFont(UIConstants.FONT_SMALL);
        lblSyncLabStatus.setForeground(UIConstants.COLOR_TEXT_SECONDARY);

        JPanel statusRow = new JPanel(new BorderLayout(6, 0));
        statusRow.setOpaque(false);
        statusRow.add(lblSyncLabStatus,  BorderLayout.WEST);
        statusRow.add(syncLabProgress,   BorderLayout.CENTER);
        bottom.add(statusRow, BorderLayout.CENTER);

        JPanel btnRow = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        btnRow.setOpaque(false);

        JButton previewBtn = syncLabBtn("🔍  Preview", new Color(80, 130, 220));
        JButton runBtn     = syncLabBtn("▶  Ejecutar Sync", UIConstants.COLOR_SUCCESS);
        JButton clearBtn   = syncLabBtn("✕  Limpiar log", UIConstants.COLOR_TEXT_MUTED);

        previewBtn.addActionListener(e -> runSyncLab(true));
        runBtn.addActionListener(e    -> runSyncLab(false));
        clearBtn.addActionListener(e  -> syncLabLog.setText(""));

        btnRow.add(previewBtn);
        btnRow.add(runBtn);
        btnRow.add(clearBtn);
        bottom.add(btnRow, BorderLayout.EAST);
        root.add(bottom, BorderLayout.SOUTH);

        // Pre-populate with example scenarios
        syncLabLog("▸ Sync Lab listo. Configurá el mapeo y click '🔍 Preview' para ver diferencias.");
        syncLabLog("  Ejemplo rápido: IMPORT NEO.TRANSACTIONS → transactions (MySQL local)");

        return root;
    }

    // ── Sync Lab actions ──────────────────────────────────────

    private void runSyncLab(boolean previewOnly) {
        if (!checkRunning()) return;

        String localTable  = (String) cbSyncLocalTable.getSelectedItem();
        String remoteTable = (String) cbSyncRemoteTable.getSelectedItem();
        String keyCol      = fSyncKeyCol.getText().trim().isBlank() ? "id" : fSyncKeyCol.getText().trim();
        String where       = fSyncWhere.getText().trim();

        if (localTable == null || localTable.isBlank() || remoteTable == null || remoteTable.isBlank()) {
            JOptionPane.showMessageDialog(this, "Configurá ambas tablas antes de sincronizar.");
            return;
        }

        // Resolve direction
        int dirIdx = cbSyncDirection.getSelectedIndex();
        com.transacsim.db.external.SyncEngine.SyncDirection direction = switch (dirIdx) {
            case 0 -> com.transacsim.db.external.SyncEngine.SyncDirection.IMPORT;
            case 1 -> com.transacsim.db.external.SyncEngine.SyncDirection.EXPORT;
            default -> com.transacsim.db.external.SyncEngine.SyncDirection.COMPARE;
        };

        // Resolve strategy
        com.transacsim.db.external.SyncEngine.SyncStrategy strategy;
        if (previewOnly || dirIdx == 2) {
            strategy = com.transacsim.db.external.SyncEngine.SyncStrategy.COMPARE_ONLY;
            direction = com.transacsim.db.external.SyncEngine.SyncDirection.COMPARE;
        } else {
            strategy = switch (cbSyncStrategy.getSelectedIndex()) {
                case 0 -> com.transacsim.db.external.SyncEngine.SyncStrategy.INCREMENTAL;
                case 1 -> com.transacsim.db.external.SyncEngine.SyncStrategy.UPSERT;
                case 2 -> com.transacsim.db.external.SyncEngine.SyncStrategy.FULL_REPLACE;
                default -> com.transacsim.db.external.SyncEngine.SyncStrategy.COMPARE_ONLY;
            };
        }

        // Confirm FULL_REPLACE
        if (strategy == com.transacsim.db.external.SyncEngine.SyncStrategy.FULL_REPLACE) {
            int confirm = JOptionPane.showConfirmDialog(this,
                "<html>⚠  <b>FULL REPLACE</b> eliminará todos los datos de la tabla destino.<br>"
                + "¿Confirmás?</html>",
                "Confirmar", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
            if (confirm != JOptionPane.YES_OPTION) return;
        }

        // Build a NonStopConnector pointing to the simulator
        com.transacsim.db.external.ExternalDbProfile simProfile =
            new com.transacsim.db.external.ExternalDbProfile();
        simProfile.setName("Simulator");
        simProfile.setDriverType(com.transacsim.db.external.NonStopConnector.DriverType.GENERIC_JDBC);
        simProfile.setCustomJdbcUrl(sim.getJdbcUrl());
        simProfile.setUsername("SA");
        simProfile.setPassword("");
        simProfile.setSchema(sim.getSchema());
        simProfile.setPoolSize(3);
        simProfile.setConnectTimeoutMs(5000);
        simProfile.setQueryTimeoutSec(30);

        var syncConfig = new com.transacsim.db.external.SyncEngine.SyncConfig(
            direction, strategy,
            localTable, remoteTable, keyCol,
            500, 0, false, where
        );

        syncLabLog("─".repeat(60));
        syncLabLog(String.format("▶ %s: %s  ↔  %s  [%s]",
            previewOnly ? "PREVIEW" : direction.name(),
            localTable, remoteTable, strategy.label));

        syncLabProgress.setValue(0);
        syncLabProgress.setString("Ejecutando...");
        lblSyncLabStatus.setText("▶ Sincronizando...");
        lblSyncLabStatus.setForeground(UIConstants.COLOR_SUCCESS);

        new SwingWorker<com.transacsim.db.external.SyncEngine.SyncResult, Void>() {
            protected com.transacsim.db.external.SyncEngine.SyncResult doInBackground() throws Exception {
                var connector = new com.transacsim.db.external.NonStopConnector(simProfile);
                connector.connect();
                var engine = new com.transacsim.db.external.SyncEngine(connector);
                engine.setOnProgress(msg -> SwingUtilities.invokeLater(() -> syncLabLog(msg)));
                engine.setOnPercent(pct  -> SwingUtilities.invokeLater(() -> {
                    syncLabProgress.setValue(pct);
                    syncLabProgress.setString(pct + "%");
                }));
                return engine.sync(syncConfig);
            }
            protected void done() {
                try {
                    var result = get();
                    syncLabProgress.setValue(100);
                    if (result.success()) {
                        String summary = previewOnly
                            ? String.format("✓ Preview completado — %d local / %d remoto",
                                result.rowsRead(), result.rowsRead())
                            : String.format("✓ Sync OK — Leídas: %d | Insertadas: %d | Actualizadas: %d | Omitidas: %d | %.1f s",
                                result.rowsRead(), result.rowsInserted(), result.rowsUpdated(),
                                result.rowsSkipped(), result.durationMs() / 1000.0);
                        syncLabProgress.setString("✓ Listo");
                        lblSyncLabStatus.setText(summary);
                        lblSyncLabStatus.setForeground(UIConstants.COLOR_SUCCESS);
                        syncLabLog("─".repeat(60));
                        syncLabLog(summary);
                        refreshStats();
                    } else {
                        syncLabProgress.setString("✗ Error");
                        lblSyncLabStatus.setText("✗ " + result.errorMessage());
                        lblSyncLabStatus.setForeground(UIConstants.COLOR_DANGER);
                        syncLabLog("✗ ERROR: " + result.errorMessage());
                    }
                } catch (Exception ex) {
                    syncLabProgress.setString("✗ Error");
                    lblSyncLabStatus.setText("✗ " + ex.getMessage());
                    lblSyncLabStatus.setForeground(UIConstants.COLOR_DANGER);
                    syncLabLog("✗ " + ex.getMessage());
                }
            }
        }.execute();
    }

    private void syncLabLog(String msg) {
        SwingUtilities.invokeLater(() -> {
            syncLabLog.append(msg + "\n");
            syncLabLog.setCaretPosition(syncLabLog.getDocument().getLength());
        });
    }

    private JButton syncLabBtn(String text, Color color) {
        JButton b = new JButton(text);
        b.setFont(UIConstants.FONT_SMALL);
        b.setForeground(color);
        b.setFocusPainted(false);
        b.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createLineBorder(color.darker(), 1),
            new EmptyBorder(5, 12, 5, 12)));
        return b;
    }

    // ── Tab 5: SQL Console ────────────────────────────────────

    private JPanel buildSqlConsoleTab() {
        JPanel root = new JPanel(new BorderLayout(0, 8));
        root.setBackground(UIConstants.COLOR_PANEL_BG);
        root.setBorder(new EmptyBorder(10, 12, 10, 12));

        // SQL editor
        sqlEditor = new RSyntaxTextArea(8, 80);
        sqlEditor.setSyntaxEditingStyle(SyntaxConstants.SYNTAX_STYLE_SQL);
        sqlEditor.setCodeFoldingEnabled(true);
        sqlEditor.setFont(new Font("JetBrains Mono", Font.PLAIN, 13));
        sqlEditor.setText(
            "-- Ejemplos de consultas contra el simulador NonStop\n\n" +
            "SELECT COUNT(*) AS TOTAL FROM NEO.TRANSACTIONS;\n\n" +
            "SELECT TX_DATE, PAN, AMOUNT, RESPONSE_CODE\n" +
            "FROM NEO.TRANSACTIONS\n" +
            "WHERE RESPONSE_CODE = '000'\n" +
            "ORDER BY TX_DATE DESC\n" +
            "FETCH FIRST 20 ROWS ONLY;\n\n" +
            "SELECT CARD_STATUS, COUNT(*) FROM NEO.CARD_TABLE GROUP BY CARD_STATUS;\n"
        );

        RTextScrollPane editorScroll = new RTextScrollPane(sqlEditor);
        editorScroll.setBorder(BorderFactory.createLineBorder(UIConstants.COLOR_BORDER));
        editorScroll.setPreferredSize(new Dimension(0, 220));

        // Toolbar
        JPanel toolbar = new JPanel(new BorderLayout(8, 0));
        toolbar.setOpaque(false);
        toolbar.setBorder(new EmptyBorder(0, 0, 6, 0));

        JButton runBtn = new JButton("▶  Ejecutar (F5)");
        runBtn.setFont(UIConstants.FONT_SMALL);
        runBtn.setForeground(UIConstants.COLOR_SUCCESS);
        runBtn.setFocusPainted(false);
        runBtn.addActionListener(e -> runSqlQuery());
        sqlEditor.getInputMap().put(
            javax.swing.KeyStroke.getKeyStroke("F5"), "runSql");
        sqlEditor.getActionMap().put("runSql",
            new javax.swing.AbstractAction() {
                public void actionPerformed(java.awt.event.ActionEvent e) { runSqlQuery(); }
            });

        JButton clearBtn = new JButton("✕ Limpiar");
        clearBtn.setFont(UIConstants.FONT_SMALL);
        clearBtn.setForeground(UIConstants.COLOR_TEXT_MUTED);
        clearBtn.addActionListener(e -> sqlEditor.setText(""));

        lblSqlStatus = new JLabel("Listo — F5 para ejecutar");
        lblSqlStatus.setFont(UIConstants.FONT_SMALL);
        lblSqlStatus.setForeground(UIConstants.COLOR_TEXT_SECONDARY);

        JPanel btnPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        btnPanel.setOpaque(false);
        btnPanel.add(runBtn); btnPanel.add(clearBtn);

        // Quick query buttons
        JPanel quickBtns = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        quickBtns.setOpaque(false);
        quickBtns.setBorder(new EmptyBorder(0, 0, 4, 0));
        for (String[] q : new String[][]{
            {"Contar TX",          "SELECT COUNT(*) AS TOTAL FROM NEO.TRANSACTIONS;"},
            {"TX aprobadas",       "SELECT * FROM NEO.TRANSACTIONS WHERE RESPONSE_CODE = '000' FETCH FIRST 20 ROWS ONLY;"},
            {"TX rechazadas",      "SELECT * FROM NEO.TRANSACTIONS WHERE RESPONSE_CODE <> '000' FETCH FIRST 20 ROWS ONLY;"},
            {"Estado tarjetas",    "SELECT CARD_STATUS, COUNT(*) AS CANTIDAD FROM NEO.CARD_TABLE GROUP BY CARD_STATUS;"},
            {"Terminales activos", "SELECT * FROM NEO.TERMINAL_TABLE WHERE TERMINAL_STATUS = 'A' FETCH FIRST 20 ROWS ONLY;"},
            {"Audit log",          "SELECT * FROM NEO.AUDIT_LOG ORDER BY LOG_TIMESTAMP DESC FETCH FIRST 30 ROWS ONLY;"},
        }) {
            JButton qb = new JButton(q[0]);
            qb.setFont(UIConstants.FONT_SMALL);
            qb.setFocusPainted(false);
            final String sql = q[1];
            qb.addActionListener(e -> { sqlEditor.setText(sql); runSqlQuery(); });
            quickBtns.add(qb);
        }

        toolbar.add(btnPanel, BorderLayout.WEST);
        toolbar.add(lblSqlStatus, BorderLayout.EAST);

        // Results table
        DynamicTableModel sqlModel = new DynamicTableModel();
        JTable sqlTable = new JTable(sqlModel);
        sqlTable.setFont(UIConstants.FONT_MONO_SMALL);
        sqlTable.setRowHeight(26);
        sqlTable.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        sqlTable.setShowGrid(false);
        sqlTable.setBackground(UIConstants.COLOR_PANEL_BG);
        sqlTable.setForeground(UIConstants.COLOR_TEXT_PRIMARY);
        sqlTable.getTableHeader().setBackground(UIConstants.COLOR_TABLE_HEADER);
        sqlTable.getTableHeader().setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        sqlTable.getTableHeader().setFont(UIConstants.FONT_SMALL);

        JScrollPane resultScroll = new JScrollPane(sqlTable,
            JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,
            JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED);
        resultScroll.setBorder(BorderFactory.createLineBorder(UIConstants.COLOR_BORDER));

        // Store ref for runSqlQuery
        this.sqlResultModel = sqlModel;
        this.sqlResultTable = sqlTable;

        root.add(quickBtns,    BorderLayout.NORTH);
        root.add(toolbar,      BorderLayout.BEFORE_FIRST_LINE);

        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT);
        split.setDividerLocation(240);
        split.setBorder(null);
        split.setTopComponent(editorScroll);
        split.setBottomComponent(resultScroll);

        JPanel center = new JPanel(new BorderLayout(0, 6));
        center.setOpaque(false);
        center.add(toolbar, BorderLayout.NORTH);
        center.add(split,   BorderLayout.CENTER);
        root.add(center, BorderLayout.CENTER);

        return root;
    }

    // ── Tab 5: Guide ──────────────────────────────────────────

    private JPanel buildGuideTab() {
        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(UIConstants.COLOR_PANEL_BG);

        JTextArea guide = new JTextArea();
        guide.setEditable(false);
        guide.setFont(UIConstants.FONT_SMALL);
        guide.setBackground(UIConstants.COLOR_PANEL_BG);
        guide.setForeground(UIConstants.COLOR_TEXT_PRIMARY);
        guide.setLineWrap(true);
        guide.setWrapStyleWord(true);
        guide.setBorder(new EmptyBorder(16, 20, 16, 20));
        guide.setText(
            "═══════════════════════════════════════════════════════════════════\n" +
            "  GUÍA DE USO — NonStop DB Simulator\n" +
            "═══════════════════════════════════════════════════════════════════\n\n" +
            "OBJETIVO\n" +
            "  Practicar las funcionalidades del módulo External DB (sincronización,\n" +
            "  import/export, SQL queries) contra una base de datos local que emula\n" +
            "  el comportamiento de HP NonStop SQL/MP y SQL/MX.\n\n" +
            "PASO 1 — Iniciar el simulador\n" +
            "  1. Pestaña 🖥 Control\n" +
            "  2. Configurar puerto (default: 9092) y schema (default: NEO)\n" +
            "  3. Elegir modo: In-Memory (rápido) o File (persiste datos)\n" +
            "  4. Click en '▶ INICIAR SERVIDOR'\n" +
            "  5. Copiar el JDBC URL generado\n\n" +
            "PASO 2 — Conectar el módulo External DB al simulador\n" +
            "  1. Abrir External DB desde el menú Modules\n" +
            "  2. Pestaña 🔌 Connection\n" +
            "  3. Driver: 'Generic JDBC'\n" +
            "  4. Custom URL: pegar el JDBC URL copiado del Control\n" +
            "     Ejemplo: jdbc:h2:tcp://localhost:9092/NONSTOP;SCHEMA=NEO\n" +
            "  5. User: SA  |  Password: (vacío)\n" +
            "  6. Click 'Connect'\n\n" +
            "PASO 3 — Generar datos de prueba\n" +
            "  1. Pestaña 🔢 Generador en este módulo\n" +
            "  2. Seleccionar tabla (TRANSACTIONS, CARD_TABLE, etc.)\n" +
            "  3. Elegir cantidad de filas (ej: 1000)\n" +
            "  4. Elegir escenario:\n" +
            "     - 'Mixto' para simular tráfico real (80% aprobadas)\n" +
            "     - 'Rechazadas' para probar el manejo de errores\n" +
            "     - 'Timeouts' para probar timeouts del host\n" +
            "  5. Click '▶ Generar Datos'\n\n" +
            "PASO 4 — Practicar sincronización\n" +
            "  En External DB → pestaña 🔄 Sincronización:\n\n" +
            "  A) IMPORT (NonStop → Local MySQL)\n" +
            "     - Dirección: IMPORT\n" +
            "     - Tabla LOCAL: transactions (MySQL local de TransacSim)\n" +
            "     - Tabla REMOTA: NEO.TRANSACTIONS\n" +
            "     - Estrategia: Incremental\n" +
            "     - Click '🔍 Preview' para ver diferencias primero\n" +
            "     - Click '▶ Ejecutar Sync' para sincronizar\n\n" +
            "  B) EXPORT (Local MySQL → NonStop)\n" +
            "     - Dirección: EXPORT\n" +
            "     - Tabla LOCAL: batch_tags (o cualquier tabla local)\n" +
            "     - Tabla REMOTA: NEO.BATCH_TAGS (crear en SQL Console si no existe)\n" +
            "     - Estrategia: Full Replace\n\n" +
            "  C) COMPARE (solo diferencias)\n" +
            "     - Dirección: COMPARE\n" +
            "     - Muestra cuántas filas hay en cada lado y cuáles faltan\n\n" +
            "PASO 5 — Verificar con SQL Console\n" +
            "  Pestaña 📋 SQL Console:\n" +
            "  - Usar los botones rápidos (Contar TX, TX aprobadas, etc.)\n" +
            "  - Escribir queries propios para verificar datos\n" +
            "  - Presionar F5 para ejecutar\n\n" +
            "PASO 6 — Conectar al NonStop real\n" +
            "  Una vez que las sincronizaciones funcionan correctamente con el\n" +
            "  simulador, volver a External DB → Connection y cambiar el URL al\n" +
            "  host NonStop de producción. La configuración es idéntica.\n\n" +
            "═══════════════════════════════════════════════════════════════════\n" +
            "  TABLAS DISPONIBLES EN EL SIMULADOR\n" +
            "═══════════════════════════════════════════════════════════════════\n\n" +
            "  NEO.TRANSACTIONS    — Registros de autorización financiera\n" +
            "     TX_ID, TX_DATE, TX_TIME, PAN, AMOUNT, CURRENCY, STAN,\n" +
            "     AUTH_CODE, RESPONSE_CODE, TERMINAL_ID, MERCHANT_ID,\n" +
            "     CARD_TYPE, ENTRY_MODE, PROCESSING_CODE, REVERSAL_FLAG\n\n" +
            "  NEO.CARD_TABLE      — Maestro de tarjetas\n" +
            "     CARD_ID, PAN, CARD_STATUS, EXPIRY_DATE, CREDIT_LIMIT,\n" +
            "     AVAILABLE_LIMIT, DAILY_LIMIT, PIN_TRIES, CARD_TYPE, ISSUER_ID\n\n" +
            "  NEO.TERMINAL_TABLE  — Configuración de terminales\n" +
            "     TERMINAL_ID, TERMINAL_TYPE, TERMINAL_STATUS, MERCHANT_ID,\n" +
            "     MERCHANT_NAME, CITY, COUNTRY_CODE, IP_ADDRESS, ACQUIRER_ID\n\n" +
            "  NEO.AUDIT_LOG       — Log de auditoría\n" +
            "     LOG_ID, LOG_TIMESTAMP, OPERATION, TABLE_NAME, RECORD_KEY,\n" +
            "     USER_ID, RESULT, DETAILS, SESSION_ID\n\n" +
            "═══════════════════════════════════════════════════════════════════\n" +
            "  DIFERENCIAS ENTRE H2 Y NONSTOP REAL\n" +
            "═══════════════════════════════════════════════════════════════════\n\n" +
            "  El simulador usa H2 en modo MSSQLServer para máxima compatibilidad.\n" +
            "  Diferencias menores con NonStop:\n\n" +
            "  - NonStop usa 'FIRST N ROWS' o 'ROWS M TO N'\n" +
            "     → H2 usa 'FETCH FIRST N ROWS ONLY' (SQL estándar)\n" +
            "  - En NonStop las tablas se referencian como CAT.SCHEMA.TABLE\n" +
            "     → En H2: solo SCHEMA.TABLE\n" +
            "  - NonStop soporta SQL/MP y SQL/MX con dialectos distintos\n" +
            "     → H2 implementa SQL ANSI compatible con SQL/MX\n\n"
        );

        root.add(new JScrollPane(guide), BorderLayout.CENTER);
        return root;
    }

    // ── Shared log panel ──────────────────────────────────────

    private JPanel buildLogPanel() {
        JPanel p = new JPanel(new BorderLayout());
        p.setBackground(UIConstants.COLOR_HEADER_BG);
        p.setPreferredSize(new Dimension(0, 110));

        JLabel title = new JLabel("  Log del Simulador");
        title.setFont(UIConstants.FONT_SMALL);
        title.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        title.setBorder(new EmptyBorder(4, 0, 2, 0));
        p.add(title, BorderLayout.NORTH);

        logArea = new JTextArea();
        logArea.setEditable(false);
        logArea.setFont(UIConstants.FONT_MONO_SMALL);
        logArea.setBackground(new Color(16, 18, 26));
        logArea.setForeground(new Color(180, 195, 210));
        logArea.setBorder(new EmptyBorder(4, 8, 4, 8));
        p.add(new JScrollPane(logArea), BorderLayout.CENTER);
        return p;
    }

    // ════════════════════════════════════════════════════════
    //  ACTIONS
    // ════════════════════════════════════════════════════════

    private void startSimulator() {
        int port = (Integer) spPort.getValue();
        String schema = fSchema.getText().trim().isBlank() ? "NEO" : fSchema.getText().trim().toUpperCase();
        boolean fileMode = rbFile.isSelected();
        String dataPath = fDataPath.getText().trim();

        btnStart.setEnabled(false);
        logLine("▶ Iniciando simulador en puerto " + port + "...");

        new SwingWorker<Void, String>() {
            NonStopSimulator s;
            protected Void doInBackground() throws Exception {
                s = new NonStopSimulator()
                    .port(port)
                    .fileMode(fileMode)
                    .dataPath(dataPath)
                    .schema(schema)
                    .onLog(msg -> SwingUtilities.invokeLater(() -> logLine(msg)));
                s.start();
                return null;
            }
            protected void done() {
                try {
                    get();
                    sim = s;
                    btnStart.setEnabled(false);
                    btnStop.setEnabled(true);
                    spPort.setEnabled(false);
                    rbMemory.setEnabled(false);
                    rbFile.setEnabled(false);
                    fSchema.setEnabled(false);

                    updateStatus(true);
                    jdbcUrlArea.setText(sim.getJdbcUrl());
                    connInfoArea.setText(sim.getConnectionInfo());
                    refreshStats();
                    startStatsTimer();
                } catch (Exception ex) {
                    btnStart.setEnabled(true);
                    logLine("✗ Error al iniciar: " + ex.getMessage());
                    JOptionPane.showMessageDialog(NonStopSimulatorWindow.this,
                        "Error al iniciar el simulador:\n" + ex.getMessage(),
                        "Error", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    private void stopSimulator() {
        if (sim != null) sim.stop();
        sim = null;
        btnStart.setEnabled(true);
        btnStop.setEnabled(false);
        spPort.setEnabled(true);
        rbMemory.setEnabled(true);
        rbFile.setEnabled(true);
        fSchema.setEnabled(true);
        if (statsRefreshTimer != null) statsRefreshTimer.stop();
        updateStatus(false);
        jdbcUrlArea.setText("(Iniciá el servidor para ver el URL)");
        statsModel.setRowCount(0);
    }

    private void generateData() {
        if (!checkRunning()) return;
        String table    = (String) cbGenTable.getSelectedItem();
        int rowCount    = (Integer) spGenRows.getValue();
        var scenario    = (NonStopSimulator.DataScenario) cbScenario.getSelectedItem();

        genProgress.setValue(0);
        genProgress.setString("Generando...");
        lblGenStatus.setText("Generando " + rowCount + " filas en " + table + "...");

        new SwingWorker<Integer, Void>() {
            protected Integer doInBackground() throws Exception {
                return sim.generateData(table, rowCount, scenario);
            }
            protected void done() {
                try {
                    int inserted = get();
                    genProgress.setValue(100);
                    genProgress.setString("✓ " + inserted + " filas");
                    lblGenStatus.setText("✓ Generadas " + inserted + " filas en " + table);
                    logLine("✓ " + inserted + " filas generadas en " + table + " (" + scenario + ")");
                    refreshStats();
                    previewTable(table);
                } catch (Exception ex) {
                    genProgress.setString("✗ Error");
                    lblGenStatus.setText("✗ " + ex.getMessage());
                    logLine("✗ Error generando datos: " + ex.getMessage());
                }
            }
        }.execute();
    }

    private void generateAllTables() {
        if (!checkRunning()) return;
        var scenario = (NonStopSimulator.DataScenario) cbScenario.getSelectedItem();
        int rows = (Integer) spGenRows.getValue();
        logLine("★ Generando " + rows + " filas en todas las tablas (escenario: " + scenario + ")...");

        genProgress.setValue(0);
        genProgress.setString("Iniciando...");
        lblGenStatus.setText("Generando en todas las tablas...");

        new SwingWorker<Void, String>() {
            protected Void doInBackground() throws Exception {
                String[] tables = {"TRANSACTIONS","CARD_TABLE","TERMINAL_TABLE","AUDIT_LOG"};
                for (int i = 0; i < tables.length; i++) {
                    String t = tables[i];
                    SwingUtilities.invokeLater(() -> {
                        lblGenStatus.setText("Generando " + t + "...");
                        genProgress.setString(t);
                    });
                    sim.generateData(t, rows, scenario);
                    final int pct = (i + 1) * 25;
                    SwingUtilities.invokeLater(() -> genProgress.setValue(pct));
                }
                return null;
            }
            protected void done() {
                try {
                    get();
                    genProgress.setValue(100);
                    genProgress.setString("✓ Listo");
                    lblGenStatus.setText("✓ " + rows + " filas generadas en cada tabla");
                    refreshStats();
                    logLine("✓ Todas las tablas generadas — " + rows + " filas c/u");
                    // Auto-preview TRANSACTIONS
                    previewTable("TRANSACTIONS");
                } catch (Exception ex) {
                    genProgress.setString("✗ Error");
                    logLine("✗ " + ex.getMessage());
                }
            }
        }.execute();
    }

    private void runSqlQuery() {
        if (!checkRunning()) return;
        String sql = sqlEditor.getSelectedText();
        if (sql == null || sql.isBlank()) sql = sqlEditor.getText().trim();
        if (sql.isBlank()) return;

        final String finalSql = sql;
        lblSqlStatus.setText("Ejecutando...");

        new SwingWorker<List<Map<String, Object>>, Void>() {
            long t0 = System.currentTimeMillis();
            protected List<Map<String, Object>> doInBackground() throws Exception {
                return finalSql.trim().toUpperCase().startsWith("SELECT")
                    ? sim.executeQuery(finalSql)
                    : List.of(Map.of("AFFECTED_ROWS",
                        (Object)(sim.executeUpdate(finalSql) + " filas afectadas")));
            }
            protected void done() {
                try {
                    List<Map<String, Object>> rows = get();
                    long ms = System.currentTimeMillis() - t0;
                    populateTable(sqlResultTable, rows);
                    lblSqlStatus.setText("✓ " + rows.size() + " filas — " + ms + " ms");
                    logLine("✓ Query ejecutada: " + rows.size() + " filas en " + ms + "ms");
                } catch (Exception ex) {
                    lblSqlStatus.setText("✗ " + ex.getMessage());
                    logLine("✗ SQL Error: " + ex.getMessage());
                }
            }
        }.execute();
    }

    private void refreshStats() {
        if (sim == null || !sim.isRunning()) { statsModel.setRowCount(0); return; }
        new SwingWorker<Map<String, Long>, Void>() {
            protected Map<String, Long> doInBackground() throws Exception {
                return sim.getTableStats();
            }
            protected void done() {
                try {
                    Map<String, Long> stats = get();
                    statsModel.setRowCount(0);
                    Map<String, String[]> meta = Map.of(
                        "TRANSACTIONS",   new String[]{"17", "Registros de autorización financiera"},
                        "CARD_TABLE",     new String[]{"12", "Maestro de tarjetas (PAN, estado, límites)"},
                        "TERMINAL_TABLE", new String[]{"13", "Configuración de terminales POS/ATM"},
                        "AUDIT_LOG",      new String[]{"9",  "Log de auditoría de operaciones"}
                    );
                    for (Map.Entry<String, Long> e : stats.entrySet()) {
                        String[] m = meta.getOrDefault(e.getKey(), new String[]{"?", ""});
                        String schema = sim != null ? sim.getSchema() : "NEO";
                        statsModel.addRow(new Object[]{
                            schema + "." + e.getKey(),
                            e.getValue() < 0 ? "—" : String.valueOf(e.getValue()),
                            m[0], m[1]
                        });
                    }
                } catch (Exception ignored) {}
            }
        }.execute();
    }

    private void previewSelectedTable() {
        if (!checkRunning()) return;
        int row = statsTable.getSelectedRow();
        if (row < 0) { logLine("Seleccioná una tabla primero."); return; }
        String full = (String) statsModel.getValueAt(row, 0);
        String table = full.contains(".") ? full.split("\\.")[1] : full;
        previewTable(table);
    }

    private void previewTable(String table) {
        if (!checkRunning()) return;
        String schema = sim.getSchema();
        new SwingWorker<List<Map<String, Object>>, Void>() {
            protected List<Map<String, Object>> doInBackground() throws Exception {
                return sim.executeQuery("SELECT * FROM " + schema + "." + table
                    + " ORDER BY 1 DESC FETCH FIRST 100 ROWS ONLY");
            }
            protected void done() {
                try { populateTable(sqlResultTable, get()); }
                catch (Exception ex) { logLine("✗ " + ex.getMessage()); }
            }
        }.execute();
    }

    private void truncateSelectedTable() {
        if (!checkRunning()) return;
        int row = statsTable.getSelectedRow();
        if (row < 0) { logLine("Seleccioná una tabla primero."); return; }
        String full = (String) statsModel.getValueAt(row, 0);
        String table = full.contains(".") ? full.split("\\.")[1] : full;

        int confirm = JOptionPane.showConfirmDialog(this,
            "<html>¿Vaciar la tabla <b>" + full + "</b>?<br>"
            + "<font color='red'>Se eliminarán TODOS los datos.</font></html>",
            "Confirmar", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
        if (confirm != JOptionPane.YES_OPTION) return;

        new SwingWorker<Void, Void>() {
            protected Void doInBackground() throws Exception { sim.truncateTable(table); return null; }
            protected void done() {
                try { get(); logLine("✓ Tabla " + full + " vaciada"); refreshStats(); }
                catch (Exception ex) { logLine("✗ " + ex.getMessage()); }
            }
        }.execute();
    }

    private void populateTable(JTable table, List<Map<String, Object>> rows) {
        DynamicTableModel model = (DynamicTableModel) table.getModel();
        model.setData(rows);
        // Auto-size columns (max 200px)
        for (int c = 0; c < table.getColumnCount(); c++) {
            int w = 60;
            for (int r = 0; r < Math.min(rows.size(), 20); r++) {
                Object v = model.getValueAt(r, c);
                if (v != null) w = Math.max(w, Math.min(200, v.toString().length() * 8 + 16));
            }
            table.getColumnModel().getColumn(c).setPreferredWidth(w);
        }
    }

    private void loadSchemaStats() {
        statsModel.setRowCount(0);
        String[][] defaults = {
            {"NEO.TRANSACTIONS",   "—", "17", "Registros de autorización financiera"},
            {"NEO.CARD_TABLE",     "—", "12", "Maestro de tarjetas (PAN, estado, límites)"},
            {"NEO.TERMINAL_TABLE", "—", "13", "Configuración de terminales POS/ATM"},
            {"NEO.AUDIT_LOG",      "—",  "9", "Log de auditoría de operaciones"},
        };
        for (String[] r : defaults) statsModel.addRow(r);
    }

    private void startStatsTimer() {
        statsRefreshTimer = new javax.swing.Timer(5000, e -> refreshStats());
        statsRefreshTimer.start();
    }

    private boolean checkRunning() {
        if (sim == null || !sim.isRunning()) {
            JOptionPane.showMessageDialog(this,
                "El simulador no está activo.\nInicialo desde la pestaña 🖥 Control.",
                "Simulador detenido", JOptionPane.WARNING_MESSAGE);
            return false;
        }
        return true;
    }

    private void updateStatus(boolean running) {
        Color c = running ? UIConstants.COLOR_SUCCESS : UIConstants.COLOR_DANGER;
        lblStatus.setText(running ? "  RUNNING  " : "  STOPPED  ");
        lblStatus.setForeground(c);
        lblStatus.setBorder(BorderFactory.createLineBorder(c, 1));
    }

    private void logLine(String msg) {
        SwingUtilities.invokeLater(() -> {
            logArea.append(msg + "\n");
            logArea.setCaretPosition(logArea.getDocument().getLength());
        });
    }

    // ── UI helpers ────────────────────────────────────────────

    private JPanel sec(String title) {
        JPanel p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        p.setOpaque(false);
        p.setMaximumSize(new Dimension(Integer.MAX_VALUE, Integer.MAX_VALUE));
        TitledBorder b = BorderFactory.createTitledBorder(
            BorderFactory.createLineBorder(UIConstants.COLOR_BORDER), title);
        b.setTitleColor(UIConstants.COLOR_TEXT_SECONDARY);
        b.setTitleFont(UIConstants.FONT_SMALL);
        p.setBorder(BorderFactory.createCompoundBorder(b, new EmptyBorder(5, 8, 7, 8)));
        return p;
    }

    private JPanel row(String label, JComponent field) {
        JPanel r = new JPanel(new BorderLayout(8, 0));
        r.setOpaque(false);
        r.setMaximumSize(new Dimension(Integer.MAX_VALUE, 30));
        r.setBorder(new EmptyBorder(3, 0, 3, 0));
        JLabel l = new JLabel(label);
        l.setFont(UIConstants.FONT_SMALL);
        l.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        l.setPreferredSize(new Dimension(130, 0));
        r.add(l, BorderLayout.WEST);
        r.add(field, BorderLayout.CENTER);
        return r;
    }

    private JButton schemaBtn(String text, Color color) {
        JButton b = new JButton(text);
        b.setFont(UIConstants.FONT_SMALL);
        b.setForeground(color);
        b.setFocusPainted(false);
        b.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createLineBorder(UIConstants.COLOR_BORDER),
            new EmptyBorder(4, 10, 4, 10)));
        return b;
    }

    private static Component vgap(int h) {
        return Box.createRigidArea(new Dimension(0, h));
    }

    // ── Dynamic Table Model ───────────────────────────────────

    static class DynamicTableModel extends AbstractTableModel {
        private List<String>   columns = new ArrayList<>();
        private List<Object[]> data    = new ArrayList<>();

        void setData(List<Map<String, Object>> rows) {
            columns.clear(); data.clear();
            if (rows == null || rows.isEmpty()) { fireTableStructureChanged(); return; }
            columns.addAll(rows.get(0).keySet());
            for (Map<String, Object> row : rows) {
                Object[] arr = new Object[columns.size()];
                for (int i = 0; i < columns.size(); i++)
                    arr[i] = row.get(columns.get(i));
                data.add(arr);
            }
            fireTableStructureChanged();
        }

        @Override public int    getRowCount()     { return data.size(); }
        @Override public int    getColumnCount()  { return columns.size(); }
        @Override public String getColumnName(int c) { return c < columns.size() ? columns.get(c) : ""; }
        @Override public Object getValueAt(int r, int c) {
            return r < data.size() && c < data.get(r).length ? data.get(r)[c] : null;
        }
    }
}
