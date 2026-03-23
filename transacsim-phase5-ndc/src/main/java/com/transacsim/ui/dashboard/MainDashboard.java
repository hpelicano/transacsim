package com.transacsim.ui.dashboard;

import com.transacsim.config.AppConfig;
import com.transacsim.db.DatabaseManager;
import com.transacsim.model.ConnectionProfile;
import com.transacsim.network.ConnectionManager;
import com.transacsim.network.HostConnection;
import com.transacsim.ui.acquirer.AcquirerWindow;
import com.transacsim.ui.emitter.EmitterWindow;
import com.transacsim.ui.parser.ParserWindow;
import com.transacsim.ui.stress.StressTestWindow;
import com.transacsim.ui.UIConstants;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.List;

/**
 * Main Dashboard Window
 * - Top menu bar with connection management
 * - Connection status panel
 * - Active sessions panel
 * - Quick actions
 */
public class MainDashboard extends JFrame {

    private static final Logger log = LogManager.getLogger(MainDashboard.class);

    private JLabel statusLabel;
    private JLabel dbStatusLabel;
    private JPanel activeConnectionsPanel;
    private JScrollPane connectionsScrollPane;
    private final List<ConnectionStatusCard> connectionCards = new ArrayList<>();
    private StatusBar statusBar;

    public MainDashboard() {
        super("TransacSim v1.0.0 - Transaction Simulator");
        initUI();
        setupWindowBehavior();
        refreshConnectionStatus();
    }

    private void initUI() {
        setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        setSize(1280, 800);
        setMinimumSize(new Dimension(900, 600));
        setLocationRelativeTo(null);

        // Main layout
        setJMenuBar(buildMenuBar());
        setLayout(new BorderLayout());

        // Top header bar
        add(buildHeaderPanel(), BorderLayout.NORTH);

        // Center: active connections + quick actions
        JSplitPane centerSplit = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT);
        centerSplit.setLeftComponent(buildConnectionsPanel());
        centerSplit.setRightComponent(buildQuickActionsPanel());
        centerSplit.setDividerLocation(820);
        centerSplit.setResizeWeight(0.8);
        centerSplit.setBorder(null);
        add(centerSplit, BorderLayout.CENTER);

        // Status bar
        statusBar = new StatusBar();
        add(statusBar, BorderLayout.SOUTH);

        // Set icon
        try {
            setIconImage(UIConstants.loadAppIcon());
        } catch (Exception ignored) {}
    }

    private JMenuBar buildMenuBar() {
        JMenuBar menuBar = new JMenuBar();
        menuBar.setBorder(new EmptyBorder(2, 5, 2, 5));

        // === CONNECTION MENU ===
        JMenu connectionMenu = new JMenu("Connection");
        connectionMenu.setMnemonic('C');

        JMenuItem newEmitter = new JMenuItem("New Emitter Connection...");
        newEmitter.setAccelerator(KeyStroke.getKeyStroke("ctrl E"));
        newEmitter.addActionListener(e -> openNewConnectionDialog(ConnectionProfile.Mode.EMITTER));

        JMenuItem newAcquirer = new JMenuItem("New Acquirer Connection...");
        newAcquirer.setAccelerator(KeyStroke.getKeyStroke("ctrl A"));
        newAcquirer.addActionListener(e -> openNewConnectionDialog(ConnectionProfile.Mode.ACQUIRER));

        JMenuItem testConnection = new JMenuItem("Test Connection...");
        testConnection.setAccelerator(KeyStroke.getKeyStroke("ctrl T"));
        testConnection.addActionListener(e -> testActiveConnections());

        JMenuItem disconnectAll = new JMenuItem("Disconnect All");
        disconnectAll.addActionListener(e -> disconnectAll());

        JMenuItem dbSettings = new JMenuItem("Database Settings...");
        dbSettings.addActionListener(e -> openDatabaseSettings());

        connectionMenu.add(newEmitter);
        connectionMenu.add(newAcquirer);
        connectionMenu.addSeparator();
        connectionMenu.add(testConnection);
        connectionMenu.add(disconnectAll);
        connectionMenu.addSeparator();
        connectionMenu.add(dbSettings);

        // === MODULES MENU ===
        JMenu modulesMenu = new JMenu("Modules");
        modulesMenu.setMnemonic('M');

        JMenuItem emitterModule = new JMenuItem("Emitter Workspace");
        emitterModule.addActionListener(e -> openEmitterModule());

        JMenuItem acquirerModule = new JMenuItem("Acquirer Workspace");
        acquirerModule.addActionListener(e -> openAcquirerModule());

        JMenuItem parserModule = new JMenuItem("Message Parser");
        parserModule.setAccelerator(KeyStroke.getKeyStroke("ctrl P"));
        parserModule.addActionListener(e -> openParserModule());

        JMenuItem stressModule = new JMenuItem("Stress Test");
        stressModule.setAccelerator(KeyStroke.getKeyStroke("ctrl shift S"));
        stressModule.addActionListener(e -> openStressTestModule());

        JMenuItem validationModule = new JMenuItem("Validation Cases");
        validationModule.setAccelerator(KeyStroke.getKeyStroke("ctrl shift V"));
        validationModule.addActionListener(e -> openValidationModule());

        JMenuItem regressionModule = new JMenuItem("Regression Runner");
        regressionModule.setAccelerator(KeyStroke.getKeyStroke("ctrl shift R"));
        regressionModule.addActionListener(e -> openRegressionModule());

        JMenuItem mirrorModule = new JMenuItem("Mirror Acquirer (Server)");
        mirrorModule.setAccelerator(KeyStroke.getKeyStroke("ctrl shift M"));
        mirrorModule.addActionListener(e -> openMirrorModule());

        JMenuItem ptlfModule = new JMenuItem("PTLF Documentation");
        ptlfModule.setAccelerator(KeyStroke.getKeyStroke("ctrl shift F"));
        ptlfModule.addActionListener(e -> openPTLFModule());

        JMenuItem converterModule = new JMenuItem("JSON ↔ Stream Converter");
        converterModule.setAccelerator(KeyStroke.getKeyStroke("ctrl shift J"));
        converterModule.addActionListener(e -> openConverterModule());

        JMenuItem apiModule = new JMenuItem("REST API Server");
        apiModule.addActionListener(e -> openAPIModule());

        JMenuItem replayModule = new JMenuItem("Transaction Replay");
        replayModule.setAccelerator(KeyStroke.getKeyStroke("ctrl shift Y"));
        replayModule.addActionListener(e -> openReplayModule());

        JMenuItem metricsModule = new JMenuItem("Real-Time Metrics Dashboard");
        metricsModule.setAccelerator(KeyStroke.getKeyStroke("ctrl shift D"));
        metricsModule.addActionListener(e -> openMetricsModule());

        JMenuItem externalDbModule = new JMenuItem("External DB — HP NonStop SQL/MP");
        JMenuItem simulatorModule  = new JMenuItem("NonStop DB Simulator");
        simulatorModule.setAccelerator(javax.swing.KeyStroke.getKeyStroke(
            java.awt.event.KeyEvent.VK_S, java.awt.event.InputEvent.CTRL_DOWN_MASK
            | java.awt.event.InputEvent.SHIFT_DOWN_MASK));
        simulatorModule.addActionListener(e -> openSimulatorModule());
        externalDbModule.setAccelerator(KeyStroke.getKeyStroke("ctrl shift N"));
        externalDbModule.addActionListener(e -> openExternalDbModule());

        JMenuItem ndcModule = new JMenuItem("NDC ATM Simulator");
        ndcModule.setAccelerator(KeyStroke.getKeyStroke("ctrl shift K"));
        ndcModule.addActionListener(e -> openNDCModule());

        modulesMenu.add(emitterModule);
        modulesMenu.add(acquirerModule);
        modulesMenu.add(mirrorModule);
        modulesMenu.add(ndcModule);
        modulesMenu.addSeparator();
        modulesMenu.add(parserModule);
        modulesMenu.add(converterModule);
        modulesMenu.add(stressModule);
        modulesMenu.add(replayModule);
        modulesMenu.addSeparator();
        modulesMenu.add(validationModule);
        modulesMenu.add(regressionModule);
        modulesMenu.addSeparator();
        modulesMenu.add(metricsModule);
        modulesMenu.add(ptlfModule);
        modulesMenu.add(externalDbModule);
        modulesMenu.add(simulatorModule);
        modulesMenu.add(apiModule);

        // === TOOLS MENU ===
        JMenu toolsMenu = new JMenu("Tools");
        JMenuItem settings = new JMenuItem("Settings...");
        settings.addActionListener(e -> openSettings());

        JMenuItem logViewer = new JMenuItem("Log Viewer");
        logViewer.addActionListener(e -> openLogViewer());

        toolsMenu.add(settings);
        toolsMenu.add(logViewer);

        // === HELP MENU ===
        JMenu helpMenu = new JMenu("Help");
        JMenuItem about = new JMenuItem("About TransacSim");
        about.addActionListener(e -> showAbout());
        helpMenu.add(about);

        menuBar.add(connectionMenu);
        menuBar.add(modulesMenu);
        menuBar.add(toolsMenu);
        menuBar.add(Box.createHorizontalGlue());
        menuBar.add(helpMenu);

        return menuBar;
    }

    private JPanel buildHeaderPanel() {
        JPanel header = new JPanel(new BorderLayout());
        header.setBackground(UIConstants.COLOR_HEADER_BG);
        header.setBorder(new EmptyBorder(12, 20, 12, 20));

        // Left: logo + title
        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        left.setOpaque(false);

        JLabel logo = new JLabel("⚡");
        logo.setFont(new Font("Segoe UI Emoji", Font.PLAIN, 28));
        logo.setForeground(UIConstants.COLOR_ACCENT);

        JPanel titlePanel = new JPanel(new GridLayout(2, 1));
        titlePanel.setOpaque(false);
        JLabel title = new JLabel("TransacSim");
        title.setFont(UIConstants.FONT_TITLE);
        title.setForeground(UIConstants.COLOR_TEXT_PRIMARY);

        JLabel subtitle = new JLabel("Financial Transaction Simulator  |  ISO8583 · SPDH · HPDH · PSTM · STM");
        subtitle.setFont(UIConstants.FONT_SMALL);
        subtitle.setForeground(UIConstants.COLOR_TEXT_SECONDARY);

        titlePanel.add(title);
        titlePanel.add(subtitle);

        left.add(logo);
        left.add(titlePanel);

        // Right: status indicators
        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 15, 0));
        right.setOpaque(false);

        dbStatusLabel = createStatusBadge("DB: Connecting...", UIConstants.COLOR_WARNING);
        statusLabel = createStatusBadge("Ready", UIConstants.COLOR_SUCCESS);

        right.add(dbStatusLabel);
        right.add(statusLabel);

        header.add(left, BorderLayout.WEST);
        header.add(right, BorderLayout.EAST);

        return header;
    }

    private JLabel createStatusBadge(String text, Color color) {
        JLabel label = new JLabel(text);
        label.setFont(UIConstants.FONT_MONO_SMALL);
        label.setForeground(color);
        label.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createLineBorder(color, 1, true),
            new EmptyBorder(3, 8, 3, 8)
        ));
        return label;
    }

    private JPanel buildConnectionsPanel() {
        JPanel panel = new JPanel(new BorderLayout());
        panel.setBorder(new EmptyBorder(10, 10, 10, 5));

        // Title
        JLabel title = new JLabel("  Active Connections");
        title.setFont(UIConstants.FONT_SECTION);
        title.setForeground(UIConstants.COLOR_TEXT_PRIMARY);
        title.setBorder(new EmptyBorder(0, 0, 8, 0));

        // Connections container
        activeConnectionsPanel = new JPanel();
        activeConnectionsPanel.setLayout(new BoxLayout(activeConnectionsPanel, BoxLayout.Y_AXIS));
        activeConnectionsPanel.setBorder(new EmptyBorder(5, 0, 5, 0));

        // Empty state
        JLabel emptyLabel = new JLabel("No active connections. Use Connection menu to connect.");
        emptyLabel.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        emptyLabel.setFont(UIConstants.FONT_SMALL);
        emptyLabel.setAlignmentX(Component.CENTER_ALIGNMENT);
        emptyLabel.setBorder(new EmptyBorder(30, 20, 30, 20));
        activeConnectionsPanel.add(emptyLabel);

        connectionsScrollPane = new JScrollPane(activeConnectionsPanel);
        connectionsScrollPane.setBorder(BorderFactory.createLineBorder(UIConstants.COLOR_BORDER, 1));
        connectionsScrollPane.getVerticalScrollBar().setUnitIncrement(16);

        panel.add(title, BorderLayout.NORTH);
        panel.add(connectionsScrollPane, BorderLayout.CENTER);

        return panel;
    }

    private JPanel buildQuickActionsPanel() {
        JPanel panel = new JPanel(new BorderLayout());
        panel.setBorder(new EmptyBorder(10, 5, 10, 10));

        JLabel title = new JLabel("  Quick Actions");
        title.setFont(UIConstants.FONT_SECTION);
        title.setForeground(UIConstants.COLOR_TEXT_PRIMARY);
        title.setBorder(new EmptyBorder(0, 0, 8, 0));

        JPanel actions = new JPanel(new GridLayout(0, 1, 0, 8));
        actions.setBorder(new EmptyBorder(5, 5, 5, 5));

        actions.add(createActionButton("⚡  New Emitter", "Connect as transaction emitter", UIConstants.COLOR_EMITTER,
            e -> openNewConnectionDialog(ConnectionProfile.Mode.EMITTER)));

        actions.add(createActionButton("🏦  New Acquirer", "Connect as transaction acquirer", UIConstants.COLOR_ACQUIRER,
            e -> openNewConnectionDialog(ConnectionProfile.Mode.ACQUIRER)));

        actions.add(createActionButton("🔍  Message Parser", "Parse & inspect protocol messages", UIConstants.COLOR_ACCENT,
            e -> openParserModule()));

        actions.add(createActionButton("🚀  Stress Test", "High-volume TPS testing", UIConstants.COLOR_WARNING,
            e -> openStressTestModule()));

        actions.add(createActionButton("✓  Validation", "Create & run validation cases", UIConstants.COLOR_SUCCESS,
            e -> openValidationModule()));

        actions.add(createActionButton("🔁  Regression", "Run full regression suites", UIConstants.COLOR_INFO,
            e -> openRegressionModule()));

        actions.add(createActionButton("🪞  Mirror Acquirer", "Auto-respond server for testing", UIConstants.COLOR_ACQUIRER,
            e -> openMirrorModule()));

        actions.add(createActionButton("⇄  JSON↔Stream", "Convert between JSON and wire format", UIConstants.COLOR_TEXT_SECONDARY,
            e -> openConverterModule()));

        actions.add(createActionButton("📁  PTLF Docs", "Search & extract PTLF transactions", UIConstants.COLOR_WARNING,
            e -> openPTLFModule()));

        actions.add(createActionButton("🏧  NDC ATM", "Simulador de ATMs NCR Direct Connect", new Color(100, 200, 255),
            e -> openNDCModule()));

        actions.add(createActionButton("⏪  Replay", "Replay historical transactions", UIConstants.COLOR_EMITTER,
            e -> openReplayModule()));

        actions.add(createActionButton("📊  Metrics", "Real-time TPS & latency dashboard", UIConstants.COLOR_ACCENT,
            e -> openMetricsModule()));

        actions.add(createActionButton("🛢  NonStop DB", "HP NonStop SQL/MP query workbench", new Color(255, 140, 0),
            e -> openExternalDbModule()));
        actions.add(createActionButton("🧪  Simulator", "NonStop DB Simulator — practicá sync sin host real", new Color(100, 180, 255),
            e -> openSimulatorModule()));

        actions.add(createActionButton("⚙️  Settings", "Configure database & app settings", UIConstants.COLOR_TEXT_SECONDARY,
            e -> openSettings()));

        panel.add(title, BorderLayout.NORTH);
        panel.add(actions, BorderLayout.CENTER);

        return panel;
    }

    private JButton createActionButton(String text, String tooltip, Color accentColor, java.awt.event.ActionListener action) {
        JButton btn = new JButton(text);
        btn.setToolTipText(tooltip);
        btn.setFont(UIConstants.FONT_BUTTON);
        btn.setForeground(UIConstants.COLOR_TEXT_PRIMARY);
        btn.setBackground(UIConstants.COLOR_CARD_BG);
        btn.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(0, 3, 0, 0, accentColor),
            new EmptyBorder(12, 15, 12, 15)
        ));
        btn.setFocusPainted(false);
        btn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        btn.setHorizontalAlignment(SwingConstants.LEFT);
        btn.addActionListener(action);

        btn.addMouseListener(new java.awt.event.MouseAdapter() {
            public void mouseEntered(java.awt.event.MouseEvent e) {
                btn.setBackground(UIConstants.COLOR_HOVER);
            }
            public void mouseExited(java.awt.event.MouseEvent e) {
                btn.setBackground(UIConstants.COLOR_CARD_BG);
            }
        });

        return btn;
    }

    // ---- Actions ----

    private void openNewConnectionDialog(ConnectionProfile.Mode defaultMode) {
        ConnectionDialog dialog = new ConnectionDialog(this, defaultMode);
        dialog.setVisible(true);
        if (dialog.getResult() != null) {
            ConnectionProfile profile = dialog.getResult();
            SwingUtilities.invokeLater(() -> {
                statusBar.setMessage("Connecting to " + profile.getHost() + ":" + profile.getPort() + "...");
                HostConnection conn = ConnectionManager.getInstance().openConnection(profile);
                if (conn != null) {
                    addConnectionCard(conn);
                    statusBar.setMessage("Connected: " + profile.getName());

                    // Auto-open workspace
                    if (profile.getMode() == ConnectionProfile.Mode.EMITTER) {
                        new EmitterWindow(conn).setVisible(true);
                    } else {
                        new AcquirerWindow(conn).setVisible(true);
                    }
                } else {
                    statusBar.setMessage("Connection failed: " + profile.getHost() + ":" + profile.getPort());
                    JOptionPane.showMessageDialog(this,
                        "Could not connect to " + profile.getHost() + ":" + profile.getPort(),
                        "Connection Failed", JOptionPane.ERROR_MESSAGE);
                }
            });
        }
    }

    private void addConnectionCard(HostConnection conn) {
        ConnectionStatusCard card = new ConnectionStatusCard(conn, this::removeConnectionCard);
        connectionCards.add(card);
        refreshConnectionsPanel();
    }

    private void removeConnectionCard(ConnectionStatusCard card) {
        connectionCards.remove(card);
        refreshConnectionsPanel();
    }

    private void refreshConnectionsPanel() {
        activeConnectionsPanel.removeAll();
        if (connectionCards.isEmpty()) {
            JLabel emptyLabel = new JLabel("No active connections. Use Connection menu to connect.");
            emptyLabel.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
            emptyLabel.setFont(UIConstants.FONT_SMALL);
            emptyLabel.setAlignmentX(Component.CENTER_ALIGNMENT);
            emptyLabel.setBorder(new EmptyBorder(30, 20, 30, 20));
            activeConnectionsPanel.add(emptyLabel);
        } else {
            for (ConnectionStatusCard card : connectionCards) {
                activeConnectionsPanel.add(card);
                activeConnectionsPanel.add(Box.createRigidArea(new Dimension(0, 5)));
            }
        }
        activeConnectionsPanel.revalidate();
        activeConnectionsPanel.repaint();
    }

    private void testActiveConnections() {
        if (connectionCards.isEmpty()) {
            JOptionPane.showMessageDialog(this, "No active connections to test.", "Test Connection", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        for (ConnectionStatusCard card : connectionCards) {
            boolean ok = card.getConnection().testConnection();
            card.updateStatus(ok);
        }
        statusBar.setMessage("Connection test completed");
    }

    private void disconnectAll() {
        int confirm = JOptionPane.showConfirmDialog(this,
            "Disconnect all active connections?", "Disconnect All", JOptionPane.YES_NO_OPTION);
        if (confirm == JOptionPane.YES_OPTION) {
            ConnectionManager.getInstance().closeAll();
            connectionCards.clear();
            refreshConnectionsPanel();
            statusBar.setMessage("All connections closed");
        }
    }

    private void openEmitterModule() {
        // Find first emitter connection or prompt
        ConnectionManager.getInstance().getAllConnections().stream()
            .filter(c -> c.getProfile().getMode() == ConnectionProfile.Mode.EMITTER)
            .findFirst()
            .ifPresentOrElse(
                conn -> new EmitterWindow(conn).setVisible(true),
                () -> openNewConnectionDialog(ConnectionProfile.Mode.EMITTER)
            );
    }

    private void openAcquirerModule() {
        ConnectionManager.getInstance().getAllConnections().stream()
            .filter(c -> c.getProfile().getMode() == ConnectionProfile.Mode.ACQUIRER)
            .findFirst()
            .ifPresentOrElse(
                conn -> new AcquirerWindow(conn).setVisible(true),
                () -> openNewConnectionDialog(ConnectionProfile.Mode.ACQUIRER)
            );
    }

    private void openParserModule() {
        new ParserWindow(this).setVisible(true);
    }

    private void openStressTestModule() {
        new StressTestWindow(this).setVisible(true);
    }

    private void openValidationModule() {
        ConnectionManager.getInstance().getAllConnections().stream()
            .findFirst()
            .ifPresentOrElse(
                conn -> new com.transacsim.ui.validator.ValidationWindow(conn, this).setVisible(true),
                () -> {
                    JOptionPane.showMessageDialog(this,
                        "Open a connection first (Emitter or Acquirer) before using the Validation module.",
                        "No Connection", JOptionPane.INFORMATION_MESSAGE);
                    openNewConnectionDialog(com.transacsim.model.ConnectionProfile.Mode.EMITTER);
                }
            );
    }

    private void openRegressionModule() {
        ConnectionManager.getInstance().getAllConnections().stream()
            .findFirst()
            .ifPresentOrElse(
                conn -> new com.transacsim.ui.validator.RegressionWindow(conn, this).setVisible(true),
                () -> JOptionPane.showMessageDialog(this,
                    "Open a connection first before running the Regression module.",
                    "No Connection", JOptionPane.INFORMATION_MESSAGE)
            );
    }

    private void openMirrorModule() {
        new com.transacsim.ui.mirror.MirrorAcquirerWindow(this).setVisible(true);
    }

    private void openPTLFModule() {
        new com.transacsim.ui.ptlf.PTLFWindow(this).setVisible(true);
    }

    private void openConverterModule() {
        new com.transacsim.ui.converter.ConverterWindow(this).setVisible(true);
    }

    private void openAPIModule() {
        new com.transacsim.ui.api.APIServerWindow(this).setVisible(true);
    }

    private void openReplayModule() {
        ConnectionManager.getInstance().getAllConnections().stream()
            .findFirst()
            .ifPresentOrElse(
                conn -> new com.transacsim.ui.replay.ReplayWindow(conn, this).setVisible(true),
                () -> {
                    JOptionPane.showMessageDialog(this,
                        "Open a connection first before using the Replay module.",
                        "No Connection", JOptionPane.INFORMATION_MESSAGE);
                    openNewConnectionDialog(com.transacsim.model.ConnectionProfile.Mode.EMITTER);
                }
            );
    }

    private void openMetricsModule() {
        // Start collector if not running
        com.transacsim.metrics.MetricsCollector.getInstance().start();
        new com.transacsim.ui.metrics.MetricsDashboard(this).setVisible(true);
    }

    private void openNDCModule() {
        ConnectionManager.getInstance().getAllConnections().stream()
            .filter(c -> c.getProfile().getMode() == com.transacsim.model.ConnectionProfile.Mode.EMITTER)
            .findFirst()
            .ifPresentOrElse(
                conn -> new com.transacsim.ui.ndc.NDCWindow(conn, this).setVisible(true),
                () -> {
                    int opt = JOptionPane.showConfirmDialog(this,
                        "No active Emitter connection found.\nOpen a new connection for NDC?",
                        "NDC ATM Simulator", JOptionPane.YES_NO_OPTION);
                    if (opt == JOptionPane.YES_OPTION)
                        openNewConnectionDialog(com.transacsim.model.ConnectionProfile.Mode.EMITTER);
                }
            );
    }

    private void openExternalDbModule() {
        new com.transacsim.ui.external.ExternalDbWindow(this).setVisible(true);
    }

    private void openSimulatorModule() {
        new com.transacsim.ui.simulator.NonStopSimulatorWindow(this).setVisible(true);
    }

    private void openDatabaseSettings() {
        DatabaseSettingsDialog dialog = new DatabaseSettingsDialog(this);
        dialog.setVisible(true);
        if (dialog.isApplied()) {
            refreshConnectionStatus();
        }
    }

    private void openSettings() {
        SettingsDialog dialog = new SettingsDialog(this);
        dialog.setVisible(true);
    }

    private void openLogViewer() {
        LogViewerDialog dialog = new LogViewerDialog(this);
        dialog.setVisible(true);
    }

    private void showAbout() {
        JOptionPane.showMessageDialog(this,
            "<html><h2>TransacSim v1.0.0</h2>" +
            "<p>Professional Financial Transaction Simulator</p>" +
            "<p>Protocols: ISO8583 · SPDH · HPDH · PSTM · STM</p>" +
            "<p>Modes: Emitter · Acquirer</p><br>" +
            "<p>Built with Java 17 + Netty + FlatLaf</p></html>",
            "About TransacSim", JOptionPane.INFORMATION_MESSAGE);
    }

    private void refreshConnectionStatus() {
        boolean dbOk = DatabaseManager.getInstance().isConnected();
        SwingUtilities.invokeLater(() -> {
            if (dbOk) {
                dbStatusLabel.setText("DB: Connected");
                dbStatusLabel.setForeground(UIConstants.COLOR_SUCCESS);
            } else {
                dbStatusLabel.setText("DB: Disconnected");
                dbStatusLabel.setForeground(UIConstants.COLOR_DANGER);
            }
        });
    }

    private void setupWindowBehavior() {
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                int choice = JOptionPane.showConfirmDialog(
                    MainDashboard.this,
                    "Close TransacSim? All connections will be terminated.",
                    "Confirm Exit", JOptionPane.YES_NO_OPTION
                );
                if (choice == JOptionPane.YES_OPTION) {
                    ConnectionManager.getInstance().closeAll();
                    DatabaseManager.getInstance().disconnect();
                    dispose();
                    System.exit(0);
                }
            }
        });
    }
}
