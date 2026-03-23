package com.transacsim.ui.ndc;

import com.transacsim.config.AppConfig;
import com.transacsim.db.NDCSessionDAO;
import com.transacsim.metrics.MetricsCollector;
import com.transacsim.network.HostConnection;
import com.transacsim.protocol.ndc.*;
import com.transacsim.reports.PDFReportExporter;
import com.transacsim.ui.UIConstants;
import com.transacsim.util.PINBlockUtil;

import javax.swing.*;
import javax.swing.border.*;
import javax.swing.table.*;
import java.awt.*;
import java.io.File;
import java.text.DecimalFormat;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * NDC ATM Simulator — Emitter Mode Window.
 *
 * Simulates an NCR ATM sending NDC Class 1 messages (Transaction Requests,
 * Sign-On/Off, Unsolicited Status) and receiving Class 4 replies.
 *
 * Layout:
 *   - Left panel:  ATM control panel (terminal config, transaction builder)
 *   - Center:      Field editor + PIN block builder
 *   - Right:       Live response log + session history table
 *   - Bottom:      Summary metrics bar
 */
public class NDCWindow extends JFrame {

    private static final DecimalFormat DF = new DecimalFormat("#,##0");
    private static final DateTimeFormatter DT_FMT = DateTimeFormatter.ofPattern("HH:mm:ss.SSS");

    private final HostConnection connection;
    private NDCSession session;
    private final NDCParser parser = new NDCParser();
    private final NDCSessionDAO dao = new NDCSessionDAO();

    // ── ATM Config panel ────────────────────────────────────────
    private JTextField  fTerminalId, fAmount, fTrack2, fTrack1, fPinBlock;
    private JComboBox<String> cbOperation, cbAccountType, cbMsgClass;
    private JCheckBox   chkAutoSeq, chkSendStatus, chkAutoSignOn;
    private JSpinner    spRetries, spTimeout;
    private JLabel      lblSignOnStatus, lblMsgSeq, lblTxnSeq;

    // ── PIN block builder ───────────────────────────────────────
    private JTextField fClearPin, fPAN, fZPK;
    private JLabel     lblPinBlockResult;

    // ── Field editor ────────────────────────────────────────────
    private JTable     fieldTable;
    private FieldModel fieldModel;

    // ── Log & History ───────────────────────────────────────────
    private JTextPane  logPane;
    private JTable     historyTable;
    private HistoryModel historyModel;

    // ── Metrics bar ─────────────────────────────────────────────
    private JLabel     lblTotal, lblApproved, lblDeclined, lblTimeout, lblAvgMs;
    private long       totalSent, totalApproved, totalDeclined, totalTimeout, totalMs;
    private JProgressBar progressBar;

    // ── Control ─────────────────────────────────────────────────
    private JButton    btnSignOn, btnSignOff, btnSend, btnStatus, btnExport;
    private AtomicBoolean busy = new AtomicBoolean(false);

    public NDCWindow(HostConnection connection, Frame parent) {
        super("NDC ATM Simulator — " + connection.getProfile().getName());
        this.connection = connection;
        initSession();
        initUI();
        setSize(1450, 880);
        setMinimumSize(new Dimension(1100, 680));
        setLocationRelativeTo(parent);
        MetricsCollector.getInstance().start();
    }

    // ── Session init ─────────────────────────────────────────────

    private void initSession() {
        session = new NDCSession(connection);
        session.setTerminalId("00000001");
        session.setOnRequestSent(msg -> SwingUtilities.invokeLater(() ->
            appendLog("▶ SENT  [" + msg.getField("MSG_TYPE") + "]",
                parser.buildFromFields(msg.getFields()), UIConstants.COLOR_EMITTER)));
        session.setOnReplyReceived(msg -> SwingUtilities.invokeLater(() ->
            appendLog("◀ RECV  [" + msg.getField("MSG_TYPE") + "]",
                formatReply(msg), UIConstants.COLOR_ACCENT)));
        session.setOnError(err -> SwingUtilities.invokeLater(() ->
            appendLog("✗ ERROR", err, UIConstants.COLOR_DANGER)));
        session.setOnStatusChange(status -> SwingUtilities.invokeLater(() ->
            lblSignOnStatus.setText(status)));
    }

    // ── UI build ──────────────────────────────────────────────────

    private void initUI() {
        setLayout(new BorderLayout());
        add(buildHeader(), BorderLayout.NORTH);

        JSplitPane main = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT);
        main.setDividerLocation(340);
        main.setBorder(null);
        main.setLeftComponent(buildLeftPanel());
        main.setRightComponent(buildCenterRight());
        add(main, BorderLayout.CENTER);
        add(buildMetricsBar(), BorderLayout.SOUTH);
    }

    private JPanel buildHeader() {
        JPanel p = new JPanel(new BorderLayout());
        p.setBackground(UIConstants.COLOR_HEADER_BG);
        p.setBorder(new EmptyBorder(10, 16, 10, 16));

        JPanel left = new JPanel(new GridLayout(2, 1));
        left.setOpaque(false);
        JLabel title = new JLabel("🏧  NDC ATM Simulator");
        title.setFont(UIConstants.FONT_TITLE);
        title.setForeground(new Color(100, 200, 255));
        JLabel sub = new JLabel("NCR Direct Connect  ·  Emitter Mode  ·  Classes 1, 5, 6  |  Host Replies Classes 4");
        sub.setFont(UIConstants.FONT_SMALL);
        sub.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        left.add(title); left.add(sub);
        p.add(left, BorderLayout.WEST);

        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        right.setOpaque(false);
        lblSignOnStatus = new JLabel("  NOT SIGNED ON  ");
        lblSignOnStatus.setFont(UIConstants.FONT_MONO_SMALL);
        lblSignOnStatus.setForeground(UIConstants.COLOR_DANGER);
        lblSignOnStatus.setBorder(BorderFactory.createLineBorder(UIConstants.COLOR_DANGER, 1));
        right.add(lblSignOnStatus);
        p.add(right, BorderLayout.EAST);
        return p;
    }

    // ── Left: ATM Control Panel ──────────────────────────────────

    private JScrollPane buildLeftPanel() {
        JPanel p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        p.setBackground(UIConstants.COLOR_PANEL_BG);
        p.setBorder(new EmptyBorder(10, 10, 10, 8));

        // Terminal config
        JPanel termSection = section("Terminal Configuration");
        addRow(termSection, "Terminal ID:", fTerminalId = txt("00000001"));
        addRow(termSection, "Retries:", spRetries = new JSpinner(new SpinnerNumberModel(2, 0, 5, 1)));
        addRow(termSection, "Timeout (ms):", spTimeout = new JSpinner(new SpinnerNumberModel(30000, 1000, 120000, 1000)));
        chkAutoSeq    = chk("Auto-increment sequences", true);
        chkSendStatus = chk("Send Solicited Status (Class 6) after txn", true);
        chkAutoSignOn = chk("Auto Sign-On before first transaction", true);
        termSection.add(chkAutoSeq);
        termSection.add(chkSendStatus);
        termSection.add(chkAutoSignOn);
        lblMsgSeq = new JLabel("Msg Seq: 001"); lblMsgSeq.setFont(UIConstants.FONT_MONO_SMALL); lblMsgSeq.setForeground(UIConstants.COLOR_TEXT_MUTED);
        lblTxnSeq = new JLabel("Txn Seq: 000001"); lblTxnSeq.setFont(UIConstants.FONT_MONO_SMALL); lblTxnSeq.setForeground(UIConstants.COLOR_TEXT_MUTED);
        termSection.add(lblMsgSeq);
        termSection.add(lblTxnSeq);
        p.add(termSection);
        p.add(Box.createRigidArea(new Dimension(0, 8)));

        // Transaction builder
        JPanel txSection = section("Transaction");
        String[] ops = {
            "001 — Cash Withdrawal", "004 — Account Transfer",
            "005 — Balance Inquiry", "009 — Deposit",
            "013 — Mini Statement",  "014 — Fast Cash",
            "018 — PIN Change",      "021 — Payment",
            "022 — Reversal",        "040 — Administrative",
            "070 — Sign-On (Network Mgmt)"
        };
        cbOperation = new JComboBox<>(ops);
        addRow(txSection, "Operation:", cbOperation);

        String[] accTypes = {"00 — Default", "01 — Savings", "02 — Checking", "03 — Credit"};
        cbAccountType = new JComboBox<>(accTypes);
        addRow(txSection, "Account Type:", cbAccountType);

        addRow(txSection, "Amount (cents):", fAmount = txt("000000010000"));
        addRow(txSection, "Track 2 Data:", fTrack2 = txt("4111111111111111=2512"));
        addRow(txSection, "Track 1 Data:", fTrack1 = txt(""));
        addRow(txSection, "PIN Block (HEX):", fPinBlock = txt(""));
        p.add(txSection);
        p.add(Box.createRigidArea(new Dimension(0, 8)));

        // PIN Block builder
        JPanel pinSection = section("PIN Block Builder");
        addRow(pinSection, "Clear PIN:", fClearPin = txt("1234"));
        addRow(pinSection, "PAN (for XOR):", fPAN = txt("4111111111111111"));
        addRow(pinSection, "ZPK (HEX):", fZPK = txt(""));
        JButton buildPinBtn = btn("⚙  Build PIN Block", UIConstants.COLOR_ACCENT);
        buildPinBtn.addActionListener(e -> buildPINBlock());
        pinSection.add(buildPinBtn);
        lblPinBlockResult = new JLabel("—");
        lblPinBlockResult.setFont(UIConstants.FONT_MONO_SMALL);
        lblPinBlockResult.setForeground(UIConstants.COLOR_SUCCESS);
        pinSection.add(lblPinBlockResult);
        p.add(pinSection);
        p.add(Box.createRigidArea(new Dimension(0, 8)));

        // Action buttons
        JPanel btnSection = section("Actions");
        btnSignOn  = actionBtn("🔌  Sign-On (070)",    UIConstants.COLOR_SUCCESS);
        btnSignOff = actionBtn("🔌  Sign-Off",          UIConstants.COLOR_DANGER);
        btnSend    = actionBtn("▶   Send Transaction",  UIConstants.COLOR_EMITTER);
        btnStatus  = actionBtn("📡  Send Status (Cls 5)", UIConstants.COLOR_WARNING);
        btnExport  = actionBtn("📄  Export PDF Report",  UIConstants.COLOR_ACCENT);

        btnSignOn.addActionListener(e  -> doSignOn());
        btnSignOff.addActionListener(e -> doSignOff());
        btnSend.addActionListener(e    -> doSendTransaction());
        btnStatus.addActionListener(e  -> doSendStatus());
        btnExport.addActionListener(e  -> doExportPDF());

        btnSection.add(btnSignOn);
        btnSection.add(btnSignOff);
        btnSection.add(btnSend);
        btnSection.add(btnStatus);
        btnSection.add(btnExport);
        p.add(btnSection);
        p.add(Box.createVerticalGlue());

        JScrollPane scroll = new JScrollPane(p);
        scroll.setBorder(BorderFactory.createMatteBorder(0, 0, 0, 1, UIConstants.COLOR_BORDER));
        scroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        return scroll;
    }

    // ── Center + Right ───────────────────────────────────────────

    private JPanel buildCenterRight() {
        JPanel p = new JPanel(new BorderLayout());

        JSplitPane centerRight = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT);
        centerRight.setDividerLocation(520);
        centerRight.setBorder(null);
        centerRight.setLeftComponent(buildFieldEditorPanel());
        centerRight.setRightComponent(buildLogHistoryPanel());
        p.add(centerRight, BorderLayout.CENTER);
        return p;
    }

    private JPanel buildFieldEditorPanel() {
        JPanel p = new JPanel(new BorderLayout());
        p.setBackground(UIConstants.COLOR_PANEL_BG);

        JLabel title = new JLabel("  Message Fields — Edit before sending");
        title.setFont(UIConstants.FONT_SECTION);
        title.setForeground(UIConstants.COLOR_TEXT_PRIMARY);
        title.setOpaque(true);
        title.setBackground(UIConstants.COLOR_HEADER_BG);
        title.setBorder(new EmptyBorder(7, 8, 7, 8));

        JPanel headerBar = new JPanel(new BorderLayout());
        headerBar.setBackground(UIConstants.COLOR_HEADER_BG);
        headerBar.add(title, BorderLayout.WEST);

        String[] classes = {"Class 1 — Transaction Request", "Class 4 — Reply (preview)",
                            "Class 5 — Unsolicited Status",  "Class 6 — Solicited Status"};
        cbMsgClass = new JComboBox<>(classes);
        cbMsgClass.setFont(UIConstants.FONT_SMALL);
        cbMsgClass.addActionListener(e -> loadFieldsForClass());
        headerBar.add(cbMsgClass, BorderLayout.EAST);
        p.add(headerBar, BorderLayout.NORTH);

        // Field table
        fieldModel = new FieldModel();
        fieldTable = new JTable(fieldModel);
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
        fieldTable.getColumnModel().getColumn(0).setPreferredWidth(140);
        fieldTable.getColumnModel().getColumn(1).setPreferredWidth(170);
        fieldTable.getColumnModel().getColumn(2).setPreferredWidth(60);
        fieldTable.getColumnModel().getColumn(3).setPreferredWidth(150);
        fieldTable.getColumnModel().getColumn(4).setMaxWidth(50);

        // Row coloring + mandatory indicator
        fieldTable.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean f, int r, int c) {
                Component comp = super.getTableCellRendererComponent(t, v, sel, f, r, c);
                if (!sel) {
                    boolean mandatory = (Boolean) fieldModel.getValueAt(r, 4);
                    comp.setBackground(mandatory
                        ? new Color(30, 40, 55)
                        : (r % 2 == 0 ? UIConstants.COLOR_PANEL_BG : UIConstants.COLOR_TABLE_ROW_ALT));
                    comp.setForeground(c == 0 ? UIConstants.COLOR_ACCENT : UIConstants.COLOR_TEXT_PRIMARY);
                }
                setBorder(new EmptyBorder(0, 6, 0, 6));
                return comp;
            }
        });
        // Value column editable
        fieldTable.getColumnModel().getColumn(3).setCellEditor(
            new DefaultCellEditor(new JTextField()) {{ setClickCountToStart(1); }});

        JScrollPane scroll = new JScrollPane(fieldTable);
        scroll.setBorder(null);
        p.add(scroll, BorderLayout.CENTER);

        // Hint
        JLabel hint = new JLabel("  Mandatory fields highlighted blue  ·  Double-click Value to edit");
        hint.setFont(UIConstants.FONT_SMALL);
        hint.setForeground(UIConstants.COLOR_TEXT_MUTED);
        hint.setBorder(new EmptyBorder(4, 0, 4, 0));
        p.add(hint, BorderLayout.SOUTH);

        // Load initial fields
        loadFieldsForClass();
        return p;
    }

    private JSplitPane buildLogHistoryPanel() {
        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT);
        split.setDividerLocation(380);
        split.setBorder(null);
        split.setTopComponent(buildLogPanel());
        split.setBottomComponent(buildHistoryPanel());
        return split;
    }

    private JPanel buildLogPanel() {
        JPanel p = new JPanel(new BorderLayout());
        p.setBackground(UIConstants.COLOR_PANEL_BG);

        JPanel header = new JPanel(new BorderLayout());
        header.setBackground(UIConstants.COLOR_HEADER_BG);
        header.setBorder(new EmptyBorder(5, 8, 5, 8));
        JLabel title = new JLabel("Message Log");
        title.setFont(UIConstants.FONT_SECTION);
        title.setForeground(UIConstants.COLOR_TEXT_PRIMARY);
        JButton clearBtn = new JButton("Clear");
        clearBtn.setFont(UIConstants.FONT_SMALL);
        clearBtn.addActionListener(e -> { try { logPane.getStyledDocument().remove(0, logPane.getDocument().getLength()); } catch (Exception ex) {} });
        header.add(title, BorderLayout.WEST);
        header.add(clearBtn, BorderLayout.EAST);
        p.add(header, BorderLayout.NORTH);

        logPane = new JTextPane();
        logPane.setEditable(false);
        logPane.setBackground(new Color(18, 19, 22));
        logPane.setFont(UIConstants.FONT_MONO_SMALL);
        JScrollPane scroll = new JScrollPane(logPane);
        scroll.setBorder(null);
        p.add(scroll, BorderLayout.CENTER);

        // Legend
        JPanel legend = new JPanel(new FlowLayout(FlowLayout.LEFT, 12, 3));
        legend.setBackground(UIConstants.COLOR_HEADER_BG);
        for (Object[] item : new Object[][]{
            {"▶ SENT",  UIConstants.COLOR_EMITTER},
            {"◀ RECV",  UIConstants.COLOR_ACCENT},
            {"ℹ INFO",  UIConstants.COLOR_TEXT_SECONDARY},
            {"✗ ERROR", UIConstants.COLOR_DANGER}
        }) {
            JLabel l = new JLabel((String)item[0]);
            l.setFont(UIConstants.FONT_SMALL);
            l.setForeground((Color)item[1]);
            legend.add(l);
        }
        p.add(legend, BorderLayout.SOUTH);
        return p;
    }

    private JPanel buildHistoryPanel() {
        JPanel p = new JPanel(new BorderLayout());
        p.setBackground(UIConstants.COLOR_PANEL_BG);

        JLabel title = new JLabel("  Session History");
        title.setFont(UIConstants.FONT_SECTION);
        title.setForeground(UIConstants.COLOR_TEXT_PRIMARY);
        title.setOpaque(true);
        title.setBackground(UIConstants.COLOR_HEADER_BG);
        title.setBorder(new EmptyBorder(6, 8, 6, 8));
        p.add(title, BorderLayout.NORTH);

        historyModel = new HistoryModel();
        historyTable = new JTable(historyModel);
        historyTable.setFont(UIConstants.FONT_MONO_SMALL);
        historyTable.setRowHeight(26);
        historyTable.setShowGrid(false);
        historyTable.setBackground(UIConstants.COLOR_PANEL_BG);
        historyTable.setForeground(UIConstants.COLOR_TEXT_PRIMARY);
        historyTable.getTableHeader().setBackground(UIConstants.COLOR_TABLE_HEADER);
        historyTable.getTableHeader().setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        historyTable.setSelectionBackground(UIConstants.COLOR_TABLE_SELECTED);
        historyTable.getColumnModel().getColumn(0).setMaxWidth(40);
        historyTable.getColumnModel().getColumn(0).setCellRenderer(new StatusDotRenderer());
        historyTable.getColumnModel().getColumn(2).setMaxWidth(75);
        historyTable.getColumnModel().getColumn(3).setMaxWidth(75);
        historyTable.getColumnModel().getColumn(4).setMaxWidth(75);
        historyTable.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean f, int r, int c) {
                Component comp = super.getTableCellRendererComponent(t, v, sel, f, r, c);
                if (!sel) comp.setBackground(r % 2 == 0 ? UIConstants.COLOR_PANEL_BG : UIConstants.COLOR_TABLE_ROW_ALT);
                setBorder(new EmptyBorder(0, 6, 0, 6));
                return comp;
            }
        });
        // Double-click to show raw messages
        historyTable.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override public void mouseClicked(java.awt.event.MouseEvent e) {
                if (e.getClickCount() == 2) showRawDetail();
            }
        });

        JScrollPane scroll = new JScrollPane(historyTable);
        scroll.setBorder(null);
        p.add(scroll, BorderLayout.CENTER);

        JLabel hint = new JLabel("  Double-click a row to view raw request/reply");
        hint.setFont(UIConstants.FONT_SMALL);
        hint.setForeground(UIConstants.COLOR_TEXT_MUTED);
        hint.setBorder(new EmptyBorder(4, 0, 4, 0));
        p.add(hint, BorderLayout.SOUTH);
        return p;
    }

    private JPanel buildMetricsBar() {
        JPanel p = new JPanel(new BorderLayout());
        p.setBackground(UIConstants.COLOR_HEADER_BG);
        p.setBorder(new EmptyBorder(5, 12, 5, 12));

        JPanel metrics = new JPanel(new FlowLayout(FlowLayout.LEFT, 18, 0));
        metrics.setOpaque(false);
        lblTotal    = metric(metrics, "Total Sent:",    "0", UIConstants.COLOR_ACCENT);
        lblApproved = metric(metrics, "Approved:",      "0", UIConstants.COLOR_SUCCESS);
        lblDeclined = metric(metrics, "Declined:",      "0", UIConstants.COLOR_DANGER);
        lblTimeout  = metric(metrics, "Timeouts:",      "0", UIConstants.COLOR_WARNING);
        lblAvgMs    = metric(metrics, "Avg Response:",  "—", UIConstants.COLOR_TEXT_SECONDARY);
        p.add(metrics, BorderLayout.WEST);

        progressBar = new JProgressBar();
        progressBar.setStringPainted(true);
        progressBar.setPreferredSize(new Dimension(180, 14));
        p.add(progressBar, BorderLayout.EAST);
        return p;
    }

    // ── Actions ──────────────────────────────────────────────────

    private void doSignOn() {
        applySessionConfig();
        runAsync("Sign-On", () -> {
            NDCSession.NDCTransactionResult result = session.signOn();
            onResult(result, "070", "Sign-On");
        });
    }

    private void doSignOff() {
        runAsync("Sign-Off", () -> {
            NDCSession.NDCTransactionResult result = session.signOff();
            onResult(result, "071", "Sign-Off");
        });
    }

    private void doSendTransaction() {
        if (!connection.isConnected()) {
            JOptionPane.showMessageDialog(this, "Connection is not active.", "Not Connected", JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (chkAutoSignOn.isSelected() && !session.isSignedOn()) {
            appendLog("ℹ INFO", "Auto Sign-On before transaction...", UIConstants.COLOR_TEXT_SECONDARY);
            doSignOn();
        }

        applySessionConfig();
        Map<String, String> overrides = buildFieldOverrides();

        runAsync("Send Transaction", () -> {
            String opCode   = overrides.getOrDefault("OPERATION_CODE", "001");
            String opName   = NDCParser.decodeOperationCode(opCode);
            NDCSession.NDCTransactionResult result = session.sendTransaction(overrides);
            onResult(result, opCode, opName);
        });
    }

    private void doSendStatus() {
        String statusDesc = (String) JOptionPane.showInputDialog(this,
            "Status Descriptor:\n  0=Ready  3=Supervisor  8=Out of Service  A=Cash Out  B=Paper Out",
            "Send Unsolicited Status", JOptionPane.PLAIN_MESSAGE, null, null, "8");
        if (statusDesc == null) return;

        applySessionConfig();
        runAsync("Unsolicited Status", () -> {
            NDCSession.NDCTransactionResult result = session.sendUnsolicitedStatus(statusDesc.trim(), "");
            onResult(result, "STATUS-" + statusDesc, "Unsolicited Status");
        });
    }

    private void doExportPDF() {
        List<HistoryModel.HistoryRow> rows = historyModel.getRows();
        if (rows.isEmpty()) {
            JOptionPane.showMessageDialog(this, "No session history to export.");
            return;
        }
        JFileChooser fc = new JFileChooser(AppConfig.getInstance().get("export.dir", "exports"));
        fc.setSelectedFile(new File("ndc_report_" +
            LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")) + ".pdf"));
        if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;

        SwingWorker<Void, Void> w = new SwingWorker<>() {
            protected Void doInBackground() throws Exception {
                exportToPDF(rows, fc.getSelectedFile().getAbsolutePath());
                return null;
            }
            protected void done() {
                try { get(); appendLog("ℹ INFO", "✓ PDF exported: " + fc.getSelectedFile().getName(), UIConstants.COLOR_SUCCESS); }
                catch (Exception e) { appendLog("✗ ERROR", "PDF error: " + e.getMessage(), UIConstants.COLOR_DANGER); }
            }
        };
        w.execute();
    }

    private void buildPINBlock() {
        try {
            String pin = fClearPin.getText().trim();
            String pan = fPAN.getText().trim();
            String zpk = fZPK.getText().trim();

            String pinBlock;
            if (!zpk.isEmpty()) {
                pinBlock = PINBlockUtil.buildAndEncryptPINBlock(pin, pan, zpk);
                lblPinBlockResult.setText("Encrypted: " + pinBlock);
            } else {
                pinBlock = PINBlockUtil.buildPINBlock(pin, pan);
                lblPinBlockResult.setText("Clear (no ZPK): " + pinBlock);
            }
            fPinBlock.setText(pinBlock);
            // Update field editor
            fieldModel.setFieldValue("PIN_BUFFER", pinBlock);
        } catch (Exception e) {
            lblPinBlockResult.setText("Error: " + e.getMessage());
            lblPinBlockResult.setForeground(UIConstants.COLOR_DANGER);
        }
    }

    // ── Result handling ───────────────────────────────────────────

    private void onResult(NDCSession.NDCTransactionResult result, String opCode, String opName) {
        totalSent++;
        if (result.timedOut()) totalTimeout++;
        else if (result.approved()) { totalApproved++; totalMs += result.responseTimeMs(); }
        else totalDeclined++;

        // Update history table
        historyModel.addRow(new HistoryModel.HistoryRow(
            result.approved(), opCode, opName,
            result.responseCode() != null ? result.responseCode() : "—",
            NDCParser.decodeResponseCode(result.responseCode()),
            result.authCode() != null ? result.authCode() : "",
            result.responseTimeMs(),
            result.timedOut(),
            result.rawRequest(), result.rawReply(),
            LocalDateTime.now().format(DT_FMT)
        ));

        // Save to DB
        try {
            dao.save(result, session.getTerminalId(), opCode, opName,
                buildFieldOverrides().getOrDefault("AMOUNT_BUFFER", "0"));
        } catch (Exception e) {
            // Non-critical
        }

        // Update metrics
        updateMetrics();

        // Update sequence labels
        lblMsgSeq.setText("Msg Seq: " + String.format("%03d", session.getMessageSequence()));
        lblTxnSeq.setText("Txn Seq: " + String.format("%06d", session.getTransactionSequence()));

        // Scroll history to new row
        if (historyTable.getRowCount() > 0)
            historyTable.scrollRectToVisible(historyTable.getCellRect(historyTable.getRowCount()-1, 0, true));
    }

    private void updateMetrics() {
        SwingUtilities.invokeLater(() -> {
            lblTotal.setText(DF.format(totalSent));
            lblApproved.setText(DF.format(totalApproved));
            lblDeclined.setText(DF.format(totalDeclined));
            lblTimeout.setText(DF.format(totalTimeout));
            long approvedCount = totalApproved;
            lblAvgMs.setText(approvedCount > 0 ? DF.format(totalMs / approvedCount) + " ms" : "—");
        });
    }

    // ── Field editor support ──────────────────────────────────────

    private void loadFieldsForClass() {
        int sel = cbMsgClass.getSelectedIndex();
        List<NDCMessage.FieldDef> defs = switch (sel) {
            case 1  -> NDCMessage.getTransactionReplyFields();
            case 2  -> NDCMessage.getUnsolicitedStatusFields();
            case 3  -> NDCMessage.getUnsolicitedStatusFields(); // reuse for class 6
            default -> NDCMessage.getTransactionRequestFields();
        };
        fieldModel.setFields(defs);
    }

    private Map<String, String> buildFieldOverrides() {
        if (fieldTable.isEditing()) fieldTable.getCellEditor().stopCellEditing();
        Map<String, String> overrides = new LinkedHashMap<>();
        for (FieldModel.FieldRow row : fieldModel.getRows()) {
            if (!row.value.isBlank()) overrides.put(row.key, row.value);
        }
        // Sync controls → fields
        overrides.put("TERMINAL_ID",      fTerminalId.getText().trim());
        overrides.put("AMOUNT_BUFFER",    fAmount.getText().trim());
        overrides.put("TRACK2_DATA",      fTrack2.getText().trim());
        overrides.put("TRACK1_DATA",      fTrack1.getText().trim());
        overrides.put("PIN_BUFFER",       fPinBlock.getText().trim());
        // Operation code from combo
        String opEntry = (String) cbOperation.getSelectedItem();
        if (opEntry != null) overrides.put("OPERATION_CODE", opEntry.substring(0, 3));
        // Account type
        String accEntry = (String) cbAccountType.getSelectedItem();
        if (accEntry != null) overrides.put("ACCOUNT_TYPE_FROM", accEntry.substring(0, 2));
        return overrides;
    }

    private void applySessionConfig() {
        session.setTerminalId(fTerminalId.getText().trim());
        session.setMaxRetries((Integer) spRetries.getValue());
        session.setResponseTimeoutMs(((Integer) spTimeout.getValue()).longValue());
        session.setSendSolicitedStatus(chkSendStatus.isSelected());
    }

    // ── Raw detail dialog ─────────────────────────────────────────

    private void showRawDetail() {
        int row = historyTable.getSelectedRow();
        if (row < 0) return;
        HistoryModel.HistoryRow hr = historyModel.getRow(row);

        JDialog dlg = new JDialog(this, "NDC Message Detail — " + hr.opName, true);
        dlg.setSize(800, 560);
        dlg.setLocationRelativeTo(this);
        dlg.setLayout(new BorderLayout());

        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT);
        split.setDividerLocation(260);

        JTextArea reqArea = new JTextArea(parser.format(hr.rawRequest != null ? hr.rawRequest : ""));
        reqArea.setFont(UIConstants.FONT_MONO_SMALL);
        reqArea.setEditable(false);
        reqArea.setBackground(new Color(22, 23, 25));
        reqArea.setForeground(UIConstants.COLOR_TEXT_PRIMARY);

        JTextArea respArea = new JTextArea(parser.format(hr.rawReply != null ? hr.rawReply : "(No response)"));
        respArea.setFont(UIConstants.FONT_MONO_SMALL);
        respArea.setEditable(false);
        respArea.setBackground(new Color(22, 23, 25));
        respArea.setForeground(UIConstants.COLOR_TEXT_PRIMARY);

        split.setTopComponent(wrap("REQUEST (Class 1 — ATM→Host)", reqArea));
        split.setBottomComponent(wrap("REPLY (Class 4 — Host→ATM)", respArea));
        dlg.add(split, BorderLayout.CENTER);

        JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        JButton close = new JButton("Close");
        close.addActionListener(e -> dlg.dispose());
        footer.add(close);
        dlg.add(footer, BorderLayout.SOUTH);
        dlg.setVisible(true);
    }

    private JPanel wrap(String title, JTextArea area) {
        JPanel p = new JPanel(new BorderLayout());
        JLabel lbl = new JLabel("  " + title);
        lbl.setFont(UIConstants.FONT_SMALL);
        lbl.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        lbl.setOpaque(true);
        lbl.setBackground(UIConstants.COLOR_HEADER_BG);
        lbl.setBorder(new EmptyBorder(4, 0, 4, 0));
        p.add(lbl, BorderLayout.NORTH);
        p.add(new JScrollPane(area), BorderLayout.CENTER);
        return p;
    }

    // ── Log panel ────────────────────────────────────────────────

    private void appendLog(String label, String message, Color color) {
        SwingUtilities.invokeLater(() -> {
            try {
                javax.swing.text.StyledDocument doc = logPane.getStyledDocument();
                String time = LocalDateTime.now().format(DT_FMT);
                String separator = "─".repeat(56) + "\n";

                javax.swing.text.Style sepStyle = logPane.addStyle("sep", null);
                javax.swing.text.StyleConstants.setForeground(sepStyle, UIConstants.COLOR_TEXT_MUTED);
                javax.swing.text.StyleConstants.setFontFamily(sepStyle, "JetBrains Mono");
                javax.swing.text.StyleConstants.setFontSize(sepStyle, 10);

                javax.swing.text.Style mainStyle = logPane.addStyle("main_" + System.nanoTime(), null);
                javax.swing.text.StyleConstants.setForeground(mainStyle, color);
                javax.swing.text.StyleConstants.setFontFamily(mainStyle, "JetBrains Mono");
                javax.swing.text.StyleConstants.setFontSize(mainStyle, 11);

                doc.insertString(doc.getLength(), separator, sepStyle);
                doc.insertString(doc.getLength(), time + "  " + label + "\n", mainStyle);
                doc.insertString(doc.getLength(), message + "\n\n", mainStyle);
                logPane.setCaretPosition(doc.getLength());
            } catch (Exception ignored) {}
        });
    }

    // ── PDF Export ────────────────────────────────────────────────

    private void exportToPDF(List<HistoryModel.HistoryRow> rows, String path) throws Exception {
        try (var writer = new com.itextpdf.kernel.pdf.PdfWriter(path);
             var pdf = new com.itextpdf.kernel.pdf.PdfDocument(writer);
             var doc = new com.itextpdf.layout.Document(pdf, com.itextpdf.kernel.geom.PageSize.A4)) {
            doc.setMargins(40, 40, 40, 40);
            var bold = com.itextpdf.kernel.font.PdfFontFactory.createFont(
                com.itextpdf.io.font.constants.StandardFonts.HELVETICA_BOLD);
            var reg = com.itextpdf.kernel.font.PdfFontFactory.createFont(
                com.itextpdf.io.font.constants.StandardFonts.HELVETICA);
            var mono = com.itextpdf.kernel.font.PdfFontFactory.createFont(
                com.itextpdf.io.font.constants.StandardFonts.COURIER);

            // Title
            doc.add(new com.itextpdf.layout.element.Paragraph("NDC ATM Simulator — Session Report")
                .setFont(bold).setFontSize(18).setFontColor(new com.itextpdf.kernel.colors.DeviceRgb(27, 42, 74)));
            doc.add(new com.itextpdf.layout.element.Paragraph(
                "Terminal: " + session.getTerminalId() + "  |  Host: " +
                connection.getProfile().getHost() + ":" + connection.getProfile().getPort() +
                "  |  Generated: " + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")))
                .setFont(reg).setFontSize(10).setFontColor(new com.itextpdf.kernel.colors.DeviceRgb(108, 117, 125)).setMarginBottom(8));

            // Summary
            long approved = rows.stream().filter(r -> r.approved).count();
            long declined = rows.stream().filter(r -> !r.approved && !r.timeout).count();
            long timeouts = rows.stream().filter(r -> r.timeout).count();
            double avgMs = rows.stream().mapToLong(r -> r.responseMs).average().orElse(0);
            doc.add(new com.itextpdf.layout.element.Paragraph(String.format(
                "Total: %d  |  Approved: %d  |  Declined: %d  |  Timeouts: %d  |  Avg: %.0f ms",
                rows.size(), approved, declined, timeouts, avgMs))
                .setFont(bold).setFontSize(12).setMarginBottom(16));

            // Results table
            var tbl = new com.itextpdf.layout.element.Table(
                new float[]{25f, 60f, 130f, 60f, 100f, 70f, 70f}).useAllAvailableWidth();
            for (String h : new String[]{"#","Op","Transaction Type","RC","Description","Auth Code","Time(ms)"}) {
                tbl.addHeaderCell(new com.itextpdf.layout.element.Cell()
                    .add(new com.itextpdf.layout.element.Paragraph(h).setFont(bold).setFontSize(8))
                    .setBackgroundColor(new com.itextpdf.kernel.colors.DeviceRgb(27, 42, 74))
                    .setFontColor(com.itextpdf.kernel.colors.ColorConstants.WHITE));
            }
            for (int i = 0; i < rows.size(); i++) {
                var r = rows.get(i);
                var bg = r.approved
                    ? new com.itextpdf.kernel.colors.DeviceRgb(200, 240, 210)
                    : new com.itextpdf.kernel.colors.DeviceRgb(255, 215, 215);
                for (String val : new String[]{
                    String.valueOf(i+1), r.opCode, r.opName, r.responseCode,
                    r.responseDesc, r.authCode, String.valueOf(r.responseMs)
                }) {
                    tbl.addCell(new com.itextpdf.layout.element.Cell()
                        .add(new com.itextpdf.layout.element.Paragraph(val).setFont(mono).setFontSize(8))
                        .setBackgroundColor(bg));
                }
            }
            doc.add(tbl);
        }
    }

    // ── Async runner ──────────────────────────────────────────────

    private void runAsync(String name, RunnableEx task) {
        if (!busy.compareAndSet(false, true)) return;
        btnSend.setEnabled(false);
        btnSignOn.setEnabled(false);
        progressBar.setIndeterminate(true);
        progressBar.setString(name + "...");

        SwingWorker<Void, Void> w = new SwingWorker<>() {
            protected Void doInBackground() throws Exception { task.run(); return null; }
            protected void done() {
                busy.set(false);
                btnSend.setEnabled(true);
                btnSignOn.setEnabled(true);
                progressBar.setIndeterminate(false);
                progressBar.setString("");
                try { get(); }
                catch (Exception e) { appendLog("✗ ERROR", e.getMessage(), UIConstants.COLOR_DANGER); }
            }
        };
        w.execute();
    }

    @FunctionalInterface interface RunnableEx { void run() throws Exception; }

    // ── Formatting ────────────────────────────────────────────────

    private String formatReply(NDCMessage msg) {
        StringBuilder sb = new StringBuilder();
        String rc = msg.getField("RESPONSE_CODE");
        if (!rc.isBlank())
            sb.append("Response: ").append(rc).append(" (")
              .append(NDCParser.decodeResponseCode(rc)).append(")\n");
        String screen = msg.getField("SCREEN_NUMBER");
        if (!screen.isBlank()) sb.append("Screen: ").append(screen).append("\n");
        String auth = msg.getField("AUTH_CODE");
        if (!auth.isBlank()) sb.append("Auth Code: ").append(auth).append("\n");
        String nextState = msg.getField("NEXT_STATE");
        if (!nextState.isBlank()) sb.append("Next ATM State: ").append(nextState).append("\n");
        String dispAmt = msg.getField("DISPENSED_AMOUNT");
        if (!dispAmt.isBlank() && !dispAmt.equals("0"))
            sb.append("Dispense Amount: ").append(dispAmt).append("\n");
        return sb.toString();
    }

    // ── UI helpers ────────────────────────────────────────────────

    private JPanel section(String title) {
        JPanel p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        p.setOpaque(false);
        p.setMaximumSize(new Dimension(Integer.MAX_VALUE, Integer.MAX_VALUE));
        TitledBorder b = BorderFactory.createTitledBorder(
            BorderFactory.createLineBorder(UIConstants.COLOR_BORDER), title);
        b.setTitleColor(UIConstants.COLOR_TEXT_SECONDARY);
        b.setTitleFont(UIConstants.FONT_SMALL);
        p.setBorder(BorderFactory.createCompoundBorder(b, new EmptyBorder(4, 6, 6, 6)));
        return p;
    }

    private void addRow(JPanel p, String label, JComponent field) {
        JPanel row = new JPanel(new BorderLayout(8, 0));
        row.setOpaque(false);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 30));
        row.setBorder(new EmptyBorder(2, 0, 2, 0));
        JLabel lbl = new JLabel(label);
        lbl.setFont(UIConstants.FONT_SMALL);
        lbl.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        lbl.setPreferredSize(new Dimension(110, 0));
        row.add(lbl, BorderLayout.WEST);
        row.add(field, BorderLayout.CENTER);
        p.add(row);
    }

    private JTextField txt(String placeholder) {
        JTextField f = new JTextField();
        f.setText(placeholder);
        f.setFont(UIConstants.FONT_MONO_SMALL);
        return f;
    }

    private JCheckBox chk(String text, boolean selected) {
        JCheckBox cb = new JCheckBox(text, selected);
        cb.setFont(UIConstants.FONT_SMALL);
        cb.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        cb.setOpaque(false);
        cb.setMaximumSize(new Dimension(Integer.MAX_VALUE, 24));
        return cb;
    }

    private JButton btn(String text, Color color) {
        JButton b = new JButton(text);
        b.setFont(UIConstants.FONT_BUTTON);
        b.setForeground(color);
        b.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createLineBorder(UIConstants.COLOR_BORDER),
            new EmptyBorder(4, 10, 4, 10)));
        b.setFocusPainted(false);
        return b;
    }

    private JButton actionBtn(String text, Color color) {
        JButton b = new JButton(text);
        b.setFont(UIConstants.FONT_BUTTON);
        b.setForeground(color);
        b.setMaximumSize(new Dimension(Integer.MAX_VALUE, 36));
        b.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createLineBorder(color, 1),
            new EmptyBorder(6, 10, 6, 10)));
        b.setFocusPainted(false);
        b.setHorizontalAlignment(SwingConstants.LEFT);
        return b;
    }

    private JLabel metric(JPanel parent, String label, String initial, Color color) {
        JLabel lbl = new JLabel(initial);
        lbl.setFont(new Font("JetBrains Mono", Font.BOLD, 14));
        lbl.setForeground(color);
        JLabel lblText = new JLabel(label + " ");
        lblText.setFont(UIConstants.FONT_SMALL);
        lblText.setForeground(UIConstants.COLOR_TEXT_MUTED);
        parent.add(lblText);
        parent.add(lbl);
        return lbl;
    }

    // ══════════════════════════════════════════════════════════════
    //  Table Models
    // ══════════════════════════════════════════════════════════════

    // ── Field editor model ────────────────────────────────────────
    static class FieldModel extends AbstractTableModel {
        private final String[] cols = {"Key", "Name", "Format", "Value", "M"};
        private List<FieldRow> rows = new ArrayList<>();

        static class FieldRow {
            String key, name, format, value;
            boolean mandatory;
            String hint;
            FieldRow(NDCMessage.FieldDef fd) {
                key = fd.key(); name = fd.name(); format = fd.format();
                value = fd.defaultValue(); mandatory = fd.mandatory(); hint = fd.hint();
            }
        }

        void setFields(List<NDCMessage.FieldDef> defs) {
            rows = new ArrayList<>();
            for (NDCMessage.FieldDef fd : defs) rows.add(new FieldRow(fd));
            fireTableDataChanged();
        }

        void setFieldValue(String key, String value) {
            for (FieldRow r : rows) if (r.key.equals(key)) { r.value = value; break; }
            fireTableDataChanged();
        }

        List<FieldRow> getRows() { return rows; }

        @Override public int getRowCount() { return rows.size(); }
        @Override public int getColumnCount() { return cols.length; }
        @Override public String getColumnName(int c) { return cols[c]; }
        @Override public Class<?> getColumnClass(int c) { return c == 4 ? Boolean.class : String.class; }
        @Override public boolean isCellEditable(int r, int c) { return c == 3; }
        @Override public Object getValueAt(int r, int c) {
            FieldRow row = rows.get(r);
            return switch(c) { case 0->row.key; case 1->row.name; case 2->row.format;
                               case 3->row.value; case 4->row.mandatory; default->""; };
        }
        @Override public void setValueAt(Object val, int r, int c) {
            if (c == 3) { rows.get(r).value = val != null ? val.toString() : ""; fireTableCellUpdated(r, c); }
        }
    }

    // ── History model ──────────────────────────────────────────────
    static class HistoryModel extends AbstractTableModel {
        private final String[] cols = {"", "Op", "Transaction Type", "RC", "Description", "Auth", "ms", "Time"};
        private final List<HistoryRow> rows = new ArrayList<>();

        record HistoryRow(boolean approved, String opCode, String opName,
                          String responseCode, String responseDesc, String authCode,
                          long responseMs, boolean timeout,
                          String rawRequest, String rawReply, String time) {}

        void addRow(HistoryRow row) { rows.add(row); fireTableRowsInserted(rows.size()-1, rows.size()-1); }
        HistoryRow getRow(int idx) { return rows.get(idx); }
        List<HistoryRow> getRows() { return new ArrayList<>(rows); }

        @Override public int getRowCount() { return rows.size(); }
        @Override public int getColumnCount() { return cols.length; }
        @Override public String getColumnName(int c) { return cols[c]; }
        @Override public Object getValueAt(int r, int c) {
            HistoryRow row = rows.get(r);
            return switch(c) {
                case 0 -> row.approved;
                case 1 -> row.opCode;
                case 2 -> row.opName;
                case 3 -> row.responseCode != null ? row.responseCode : "—";
                case 4 -> row.responseDesc != null ? row.responseDesc : "—";
                case 5 -> row.authCode;
                case 6 -> row.timeout ? "TIMEOUT" : String.valueOf(row.responseMs);
                case 7 -> row.time;
                default -> "";
            };
        }
    }

    // ── Status dot renderer ────────────────────────────────────────
    static class StatusDotRenderer extends DefaultTableCellRenderer {
        @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean f, int r, int c) {
            JLabel lbl = new JLabel("●", SwingConstants.CENTER);
            lbl.setFont(new Font("Segoe UI", Font.PLAIN, 12));
            lbl.setForeground(Boolean.TRUE.equals(v) ? UIConstants.COLOR_SUCCESS : UIConstants.COLOR_DANGER);
            return lbl;
        }
    }
}
