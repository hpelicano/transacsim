package com.transacsim.ui.ptlf;

import com.transacsim.config.AppConfig;
import com.transacsim.ptlf.NonStopSSHConnector;
import com.transacsim.ptlf.PTLFReader;
import com.transacsim.ui.UIConstants;
import org.fife.ui.rsyntaxtextarea.RSyntaxTextArea;
import org.fife.ui.rsyntaxtextarea.SyntaxConstants;
import org.fife.ui.rtextarea.RTextScrollPane;

import javax.swing.*;
import javax.swing.border.*;
import javax.swing.table.*;
import java.awt.*;
import java.io.File;
import java.util.*;
import java.util.List;

/**
 * PTLF Documentation Module v2 — SSH to HP NonStop.
 * Connects via SSH, executes FUP remotely, captures output.
 */
public class PTLFWindow extends JFrame {

    private NonStopSSHConnector sshConnector;
    private final PTLFReader    localReader = new PTLFReader();

    // Connection panel
    private JTextField   fHost, fPort, fUser, fPrivateKey;
    private JPasswordField fPass;
    private JLabel       lblConnStatus;
    private JButton      btnConnect, btnDisconnect, btnTestConn;

    // PTLF config
    private JTextField   fPtlfPath;
    private JTextField   fSearchKey;
    private JComboBox<String> cbSearchType;
    private JSpinner     spMaxRecs;
    private JComboBox<String> cbDelimiter;

    // Results
    private RSyntaxTextArea rawOutputArea;
    private JTable           resultsTable;
    private PTLFTableModel   tableModel;
    private JTextArea        logArea;
    private JLabel           lblStatus;
    private List<PTLFReader.PTLFRecord> currentRecords = new ArrayList<>();

    public PTLFWindow(Frame parent) {
        super("TransacSim — PTLF Documentation (HP NonStop)");
        initUI();
        setSize(1350, 860);
        setMinimumSize(new Dimension(1000, 640));
        setLocationRelativeTo(parent);
        loadSavedConfig();
    }

    private void initUI() {
        setLayout(new BorderLayout());
        add(buildHeader(),    BorderLayout.NORTH);
        add(buildMainSplit(), BorderLayout.CENTER);
        add(buildStatusBar(), BorderLayout.SOUTH);
    }

    private JPanel buildHeader() {
        JPanel p = new JPanel(new BorderLayout());
        p.setBackground(UIConstants.COLOR_HEADER_BG);
        p.setBorder(new EmptyBorder(10, 16, 10, 16));
        JPanel left = new JPanel(new GridLayout(2, 1));
        left.setOpaque(false);
        JLabel title = new JLabel("\uD83D\uDCC1  PTLF Documentation Module — HP NonStop");
        title.setFont(UIConstants.FONT_TITLE);
        title.setForeground(UIConstants.COLOR_ACQUIRER);
        JLabel sub = new JLabel("Conexión SSH → FUP remoto → Búsqueda en archivo PTLF → Exportar PDF");
        sub.setFont(UIConstants.FONT_SMALL);
        sub.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        left.add(title); left.add(sub);
        p.add(left, BorderLayout.WEST);
        lblConnStatus = new JLabel("  DISCONNECTED  ");
        lblConnStatus.setFont(UIConstants.FONT_MONO_SMALL);
        lblConnStatus.setForeground(UIConstants.COLOR_DANGER);
        lblConnStatus.setBorder(BorderFactory.createLineBorder(UIConstants.COLOR_DANGER, 1));
        p.add(lblConnStatus, BorderLayout.EAST);
        return p;
    }

    private JSplitPane buildMainSplit() {
        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT);
        split.setDividerLocation(340);
        split.setResizeWeight(0.25);
        split.setBorder(null);
        split.setLeftComponent(buildLeftPanel());
        split.setRightComponent(buildRightPanel());
        return split;
    }

    private JPanel buildLeftPanel() {
        JPanel p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        p.setBackground(UIConstants.COLOR_PANEL_BG);
        p.setBorder(new EmptyBorder(10, 10, 10, 8));

        // SSH Connection section
        p.add(sectionLabel("\uD83D\uDD0C  Conexión SSH al NonStop"));
        p.add(vgap(6));
        fHost = mono(""); fHost.putClientProperty("JTextField.placeholderText","192.168.1.100");
        fPort = mono("22");
        fUser = mono(""); fUser.putClientProperty("JTextField.placeholderText","usuario");
        fPass = new JPasswordField(); fPass.setFont(UIConstants.FONT_MONO_SMALL);
        fPass.setMaximumSize(new Dimension(Integer.MAX_VALUE, 28));
        fPrivateKey = mono(""); fPrivateKey.putClientProperty("JTextField.placeholderText","~/.ssh/id_rsa (opcional)");
        p.add(formRow("Host:",           fHost));
        p.add(formRow("Puerto:",         fPort));
        p.add(formRow("Usuario:",        fUser));
        p.add(formRow("Contraseña:",     fPass));
        p.add(formRow("Clave privada:",  fPrivateKey));
        p.add(vgap(6));

        JPanel sshBtns = new JPanel(new GridLayout(1, 3, 4, 0));
        sshBtns.setOpaque(false);
        sshBtns.setMaximumSize(new Dimension(Integer.MAX_VALUE, 32));
        btnConnect    = sshBtn("\uD83D\uDD0C Conectar",    UIConstants.COLOR_SUCCESS);
        btnDisconnect = sshBtn("\u2715 Desconectar",        UIConstants.COLOR_DANGER);
        btnTestConn   = sshBtn("\u2713 Test",               UIConstants.COLOR_ACCENT);
        btnDisconnect.setEnabled(false); btnTestConn.setEnabled(false);
        btnConnect.addActionListener(e    -> connectSSH());
        btnDisconnect.addActionListener(e -> disconnectSSH());
        btnTestConn.addActionListener(e   -> testConnection());
        sshBtns.add(btnConnect); sshBtns.add(btnDisconnect); sshBtns.add(btnTestConn);
        p.add(sshBtns);
        p.add(vgap(16));

        // PTLF remote path section
        p.add(sectionLabel("\uD83D\uDDC2  Archivo PTLF en el NonStop"));
        p.add(vgap(4));
        fPtlfPath = new JTextField();
        fPtlfPath.setFont(new Font("JetBrains Mono", Font.PLAIN, 13));
        fPtlfPath.putClientProperty("JTextField.placeholderText","$DATA26.DVLPPTLF.PT260333");
        fPtlfPath.setMaximumSize(new Dimension(Integer.MAX_VALUE, 30));
        p.add(fPtlfPath);
        p.add(vgap(4));
        JButton infoBtn = actionBtn("\u2139  FUP INFO (ver metadata)", UIConstants.COLOR_INFO);
        infoBtn.addActionListener(e -> runFupInfo());
        p.add(infoBtn);
        p.add(vgap(14));

        // Search section
        p.add(sectionLabel("\uD83D\uDD0D  Búsqueda en el archivo"));
        p.add(vgap(4));
        cbSearchType = new JComboBox<>(new String[]{
            "Cualquier campo", "RRN (Reference Number)", "STAN (Trace Number)",
            "PAN (número de tarjeta)", "Terminal ID", "Auth Code", "Response Code"});
        cbSearchType.setFont(UIConstants.FONT_SMALL);
        cbSearchType.setMaximumSize(new Dimension(Integer.MAX_VALUE, 28));
        p.add(cbSearchType);
        p.add(vgap(4));

        fSearchKey = mono("");
        fSearchKey.putClientProperty("JTextField.placeholderText","Valor a buscar (RRN, STAN, PAN...)");
        fSearchKey.setMaximumSize(new Dimension(Integer.MAX_VALUE, 30));
        fSearchKey.addActionListener(e -> runSearch());
        p.add(fSearchKey);
        p.add(vgap(4));

        JPanel maxRow = new JPanel(new BorderLayout(6, 0));
        maxRow.setOpaque(false);
        maxRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 28));
        JLabel maxLbl = new JLabel("Máx. registros:");
        maxLbl.setFont(UIConstants.FONT_SMALL);
        maxLbl.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        spMaxRecs = new JSpinner(new SpinnerNumberModel(100, 1, 10000, 100));
        spMaxRecs.setFont(UIConstants.FONT_SMALL);
        maxRow.add(maxLbl, BorderLayout.WEST);
        maxRow.add(spMaxRecs, BorderLayout.EAST);
        p.add(maxRow);
        p.add(vgap(6));

        JButton searchBtn = actionBtn("\uD83D\uDD0D  Ejecutar búsqueda en NonStop", UIConstants.COLOR_ACCENT);
        searchBtn.addActionListener(e -> runSearch());
        p.add(searchBtn);
        p.add(vgap(14));

        p.add(sectionLabel("Delimitador (parseo local)"));
        p.add(vgap(4));
        cbDelimiter = new JComboBox<>(new String[]{"|", ",", ";", "\t", "FIXED"});
        cbDelimiter.setFont(UIConstants.FONT_SMALL);
        cbDelimiter.setMaximumSize(new Dimension(Integer.MAX_VALUE, 28));
        cbDelimiter.addActionListener(e ->
            localReader.setDelimiter((String) Objects.requireNonNull(cbDelimiter.getSelectedItem())));
        p.add(cbDelimiter);
        p.add(vgap(14));

        p.add(sectionLabel("Exportar"));
        p.add(vgap(4));
        JButton pdfBtn = actionBtn("\uD83D\uDCC4  Exportar a PDF", UIConstants.COLOR_DANGER);
        pdfBtn.addActionListener(e -> exportToPDF());
        p.add(pdfBtn);
        p.add(Box.createVerticalGlue());
        return p;
    }

    private JPanel buildRightPanel() {
        JPanel p = new JPanel(new BorderLayout());
        p.setBackground(UIConstants.COLOR_PANEL_BG);
        JSplitPane vertical = new JSplitPane(JSplitPane.VERTICAL_SPLIT);
        vertical.setBorder(null);
        vertical.setDividerLocation(300);
        vertical.setResizeWeight(0.45);
        vertical.setTopComponent(buildRawOutputPanel());
        vertical.setBottomComponent(buildResultsAndLogPanel());
        p.add(vertical, BorderLayout.CENTER);
        return p;
    }

    private JPanel buildRawOutputPanel() {
        JPanel p = new JPanel(new BorderLayout());
        p.setBackground(UIConstants.COLOR_PANEL_BG);
        JPanel hdr = new JPanel(new BorderLayout());
        hdr.setBackground(UIConstants.COLOR_HEADER_BG);
        hdr.setBorder(new EmptyBorder(4, 10, 4, 10));
        JLabel lbl = new JLabel("\uD83D\uDCCB  Salida FUP — output del NonStop");
        lbl.setFont(UIConstants.FONT_SMALL);
        lbl.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        btns.setOpaque(false);
        JButton parseBtn = new JButton("\u2699 Parsear output");
        parseBtn.setFont(UIConstants.FONT_SMALL);
        parseBtn.setForeground(UIConstants.COLOR_ACCENT);
        parseBtn.setBorder(new EmptyBorder(2, 8, 2, 8));
        parseBtn.addActionListener(e -> parseRawOutput());
        JButton clearBtn = new JButton("Clear");
        clearBtn.setFont(UIConstants.FONT_SMALL);
        clearBtn.setForeground(UIConstants.COLOR_TEXT_MUTED);
        clearBtn.setBorder(new EmptyBorder(2, 6, 2, 6));
        clearBtn.addActionListener(e -> { rawOutputArea.setText(""); tableModel.setRecords(List.of()); currentRecords.clear(); });
        btns.add(parseBtn); btns.add(clearBtn);
        hdr.add(lbl, BorderLayout.WEST);
        hdr.add(btns, BorderLayout.EAST);
        p.add(hdr, BorderLayout.NORTH);
        rawOutputArea = new RSyntaxTextArea(10, 80);
        rawOutputArea.setSyntaxEditingStyle(SyntaxConstants.SYNTAX_STYLE_NONE);
        rawOutputArea.setFont(new Font("JetBrains Mono", Font.PLAIN, 12));
        rawOutputArea.setBackground(new Color(18, 20, 28));
        rawOutputArea.setForeground(new Color(190, 200, 215));
        rawOutputArea.setCurrentLineHighlightColor(new Color(28, 32, 44));
        rawOutputArea.setEditable(false);
        rawOutputArea.setAntiAliasingEnabled(true);
        rawOutputArea.setText("-- Output del FUP aparecer\u00e1 aqu\u00ed.\n-- Conect\u00e1te al NonStop y ejecut\u00e1 una b\u00fasqueda.\n");
        p.add(new RTextScrollPane(rawOutputArea), BorderLayout.CENTER);
        return p;
    }

    private JPanel buildResultsAndLogPanel() {
        JPanel p = new JPanel(new BorderLayout());
        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT);
        split.setBorder(null);
        split.setDividerLocation(200);
        split.setResizeWeight(0.65);

        JPanel tablePanel = new JPanel(new BorderLayout());
        tablePanel.setBackground(UIConstants.COLOR_PANEL_BG);
        JLabel tlbl = new JLabel("  \uD83D\uDCCA  Registros parseados");
        tlbl.setFont(UIConstants.FONT_SMALL);
        tlbl.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        tlbl.setOpaque(true);
        tlbl.setBackground(UIConstants.COLOR_HEADER_BG);
        tlbl.setBorder(new EmptyBorder(4, 10, 4, 10));
        tablePanel.add(tlbl, BorderLayout.NORTH);
        tableModel   = new PTLFTableModel();
        resultsTable = new JTable(tableModel);
        resultsTable.setFont(UIConstants.FONT_MONO_SMALL);
        resultsTable.setRowHeight(26);
        resultsTable.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        resultsTable.setShowGrid(false);
        resultsTable.setBackground(UIConstants.COLOR_PANEL_BG);
        resultsTable.setForeground(UIConstants.COLOR_TEXT_PRIMARY);
        resultsTable.setSelectionBackground(UIConstants.COLOR_TABLE_SELECTED);
        resultsTable.getTableHeader().setBackground(UIConstants.COLOR_TABLE_HEADER);
        resultsTable.getTableHeader().setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        resultsTable.getTableHeader().setFont(UIConstants.FONT_SMALL);
        tablePanel.add(new JScrollPane(resultsTable,
            JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,
            JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED), BorderLayout.CENTER);
        split.setTopComponent(tablePanel);

        JPanel logPanel = new JPanel(new BorderLayout());
        logPanel.setBackground(UIConstants.COLOR_PANEL_BG);
        JLabel llbl = new JLabel("  \uD83D\uDCCB  Log de operaciones");
        llbl.setFont(UIConstants.FONT_SMALL);
        llbl.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        llbl.setOpaque(true);
        llbl.setBackground(UIConstants.COLOR_HEADER_BG);
        llbl.setBorder(new EmptyBorder(4, 10, 4, 10));
        logPanel.add(llbl, BorderLayout.NORTH);
        logArea = new JTextArea();
        logArea.setEditable(false);
        logArea.setFont(UIConstants.FONT_MONO_SMALL);
        logArea.setBackground(new Color(16, 18, 26));
        logArea.setForeground(new Color(160, 175, 195));
        logArea.setBorder(new EmptyBorder(4, 8, 4, 8));
        logPanel.add(new JScrollPane(logArea), BorderLayout.CENTER);
        split.setBottomComponent(logPanel);
        p.add(split, BorderLayout.CENTER);
        return p;
    }

    private JPanel buildStatusBar() {
        JPanel p = new JPanel(new BorderLayout());
        p.setBackground(UIConstants.COLOR_HEADER_BG);
        p.setBorder(new EmptyBorder(4, 12, 4, 12));
        p.setPreferredSize(new Dimension(0, 26));
        lblStatus = new JLabel("Configur\u00e1 la conexi\u00f3n SSH y el path del archivo PTLF");
        lblStatus.setFont(UIConstants.FONT_SMALL);
        lblStatus.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        p.add(lblStatus, BorderLayout.WEST);
        return p;
    }

    // ── SSH Actions ───────────────────────────────────────────────────────────
    private void connectSSH() {
        String host = fHost.getText().trim();
        String user = fUser.getText().trim();
        if (host.isBlank() || user.isBlank()) {
            JOptionPane.showMessageDialog(this, "Ingresar Host y Usuario.", "Datos incompletos", JOptionPane.WARNING_MESSAGE);
            return;
        }
        int port; try { port = Integer.parseInt(fPort.getText().trim()); } catch (NumberFormatException ex) { port = 22; }
        String pass    = new String(fPass.getPassword());
        String keyPath = fPrivateKey.getText().trim();
        btnConnect.setEnabled(false);
        setConnStatus("Conectando...", null);
        logLine("\u25ba Conectando a " + host + ":" + port + " como " + user + "...");
        final int fp = port;
        new SwingWorker<Void, Void>() {
            protected Void doInBackground() throws Exception {
                sshConnector = new NonStopSSHConnector()
                    .host(host).port(fp).username(user).password(pass)
                    .onLog(msg -> SwingUtilities.invokeLater(() -> logLine(msg)));
                if (!keyPath.isBlank()) sshConnector.privateKey(keyPath);
                sshConnector.connect();
                return null;
            }
            protected void done() {
                try {
                    get();
                    setConnStatus("CONNECTED", true);
                    btnConnect.setEnabled(false);
                    btnDisconnect.setEnabled(true);
                    btnTestConn.setEnabled(true);
                    logLine("\u2713 Conectado al NonStop: " + host);
                    setStatus("Conectado a " + host, false);
                    saveConfig();
                } catch (Exception ex) {
                    btnConnect.setEnabled(true);
                    setConnStatus("DISCONNECTED", false);
                    logLine("\u2717 Error SSH: " + ex.getMessage());
                    setStatus("Error al conectar: " + ex.getMessage(), true);
                    JOptionPane.showMessageDialog(PTLFWindow.this, "Error SSH:\n" + ex.getMessage(), "Error de conexi\u00f3n", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    private void disconnectSSH() {
        if (sshConnector != null) sshConnector.disconnect();
        sshConnector = null;
        btnConnect.setEnabled(true);
        btnDisconnect.setEnabled(false);
        btnTestConn.setEnabled(false);
        setConnStatus("DISCONNECTED", false);
        logLine("\u25a0 Desconectado del NonStop");
        setStatus("Desconectado", false);
    }

    private void testConnection() {
        if (sshConnector == null || !sshConnector.isConnected()) { logLine("\u2717 Sin conexi\u00f3n activa."); return; }
        new SwingWorker<String, Void>() {
            protected String doInBackground() throws Exception { return sshConnector.executeCommand("echo OK_NONSTOP && hostname"); }
            protected void done() {
                try { String out = get().trim(); logLine("\u2713 Test OK: " + out); setStatus("\u2713 Conexi\u00f3n activa: " + out, false); }
                catch (Exception ex) { logLine("\u2717 Test fall\u00f3: " + ex.getMessage()); setStatus("\u2717 Test fall\u00f3", true); }
            }
        }.execute();
    }

    // ── FUP Actions ───────────────────────────────────────────────────────────
    private void runFupInfo() {
        String path = fPtlfPath.getText().trim();
        if (path.isBlank()) { JOptionPane.showMessageDialog(this, "Ingresar el path del PTLF.\nEj: $DATA26.DVLPPTLF.PT260333", "Path requerido", JOptionPane.WARNING_MESSAGE); return; }
        if (!checkConnected()) return;
        logLine("\u25ba FUP INFO " + path);
        setStatus("Ejecutando FUP INFO...", false);
        new SwingWorker<String, Void>() {
            protected String doInBackground() throws Exception { return sshConnector.fupInfo(path); }
            protected void done() {
                try { String out = get(); appendRawOutput("=== FUP INFO " + path + " ===\n" + out + "\n"); logLine("\u2713 FUP INFO completado."); setStatus("FUP INFO OK", false); }
                catch (Exception ex) { logLine("\u2717 Error: " + ex.getMessage()); setStatus("\u2717 Error: " + ex.getMessage(), true); }
            }
        }.execute();
    }

    private void runSearch() {
        String path      = fPtlfPath.getText().trim();
        String searchKey = fSearchKey.getText().trim();
        int    maxRecs   = (Integer) spMaxRecs.getValue();
        if (path.isBlank()) { JOptionPane.showMessageDialog(this, "Ingresar el path del PTLF.\nEj: $DATA26.DVLPPTLF.PT260333", "Path requerido", JOptionPane.WARNING_MESSAGE); return; }
        if (searchKey.isBlank()) { JOptionPane.showMessageDialog(this, "Ingresar un valor de b\u00fasqueda.", "B\u00fasqueda requerida", JOptionPane.WARNING_MESSAGE); return; }
        if (!checkConnected()) return;
        logLine("\u25ba Buscando en " + path + " | clave: \"" + searchKey + "\" | max: " + maxRecs);
        setStatus("Ejecutando FUP en NonStop...", false);
        rawOutputArea.setText("");
        tableModel.setRecords(List.of());
        currentRecords.clear();
        new SwingWorker<List<String>, Void>() {
            protected List<String> doInBackground() throws Exception { return sshConnector.fupSearch(path, searchKey, maxRecs); }
            protected void done() {
                try {
                    List<String> lines = get();
                    if (lines.isEmpty()) { logLine("  Sin resultados para \"" + searchKey + "\""); setStatus("Sin resultados", false); appendRawOutput("-- Sin resultados para: " + searchKey + "\n"); return; }
                    StringBuilder raw = new StringBuilder("=== FUP SEARCH: " + searchKey + " en " + path + " ===\n");
                    lines.forEach(l -> raw.append(l).append("\n"));
                    appendRawOutput(raw.toString());
                    String delim = (String) cbDelimiter.getSelectedItem();
                    localReader.setDelimiter(delim != null ? delim : "|");
                    List<PTLFReader.PTLFRecord> records = parseLinesToRecords(lines);
                    currentRecords = records;
                    tableModel.setRecords(records);
                    autoSizeColumns();
                    logLine("\u2713 " + records.size() + " registro(s) encontrado(s)");
                    setStatus("\u2713 " + records.size() + " registros — " + searchKey, false);
                    saveConfig();
                } catch (Exception ex) { logLine("\u2717 Error: " + ex.getMessage()); setStatus("\u2717 Error: " + ex.getMessage(), true); }
            }
        }.execute();
    }

    private void parseRawOutput() {
        String raw = rawOutputArea.getText().trim();
        if (raw.isBlank()) { logLine("Sin output para parsear."); return; }
        List<String> lines = new ArrayList<>();
        for (String line : raw.split("\r?\n"))
            if (!line.isBlank() && !line.startsWith("--") && !line.startsWith("===")) lines.add(line);
        String delim = (String) cbDelimiter.getSelectedItem();
        localReader.setDelimiter(delim != null ? delim : "|");
        List<PTLFReader.PTLFRecord> records = parseLinesToRecords(lines);
        currentRecords = records;
        tableModel.setRecords(records);
        autoSizeColumns();
        logLine("\u2699 Parseadas " + records.size() + " l\u00edneas.");
        setStatus("Parseados " + records.size() + " registros", false);
    }

    private List<PTLFReader.PTLFRecord> parseLinesToRecords(List<String> lines) {
        String delim = (String) cbDelimiter.getSelectedItem();
        if (delim == null) delim = "|";
        List<PTLFReader.PTLFRecord> records = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            if (line.isBlank()) continue;
            String[] fields = "FIXED".equals(delim) ? new String[]{line} : line.split(java.util.regex.Pattern.quote(delim), -1);
            Map<String, String> fieldMap = new LinkedHashMap<>();
            for (int j = 0; j < fields.length; j++) fieldMap.put("F" + j, fields[j].trim());
            records.add(new PTLFReader.PTLFRecord(fields.length > 0 ? fields[0].trim() : "", line, fieldMap, i + 1));
        }
        return records;
    }

    private void exportToPDF() {
        if (currentRecords.isEmpty()) { setStatus("Sin registros para exportar.", true); return; }
        JFileChooser fc = new JFileChooser(AppConfig.getInstance().get("export.dir", "exports"));
        fc.setSelectedFile(new File("ptlf_report.pdf"));
        if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
        String outPath = fc.getSelectedFile().getAbsolutePath();
        new SwingWorker<Void, Void>() {
            protected Void doInBackground() throws Exception { writePTLFPdf(outPath); return null; }
            protected void done() {
                try { get(); logLine("\u2713 PDF exportado: " + outPath); setStatus("\u2713 PDF: " + outPath, false); }
                catch (Exception ex) { logLine("\u2717 PDF error: " + ex.getMessage()); setStatus("\u2717 Error PDF", true); }
            }
        }.execute();
    }

    private void writePTLFPdf(String outPath) throws Exception {
        try (var writer = new com.itextpdf.kernel.pdf.PdfWriter(outPath);
             var pdf   = new com.itextpdf.kernel.pdf.PdfDocument(writer);
             var doc   = new com.itextpdf.layout.Document(pdf, com.itextpdf.kernel.geom.PageSize.A4)) {
            doc.setMargins(36,36,36,36);
            var bold = com.itextpdf.kernel.font.PdfFontFactory.createFont(com.itextpdf.io.font.constants.StandardFonts.HELVETICA_BOLD);
            var reg  = com.itextpdf.kernel.font.PdfFontFactory.createFont(com.itextpdf.io.font.constants.StandardFonts.HELVETICA);
            var mono = com.itextpdf.kernel.font.PdfFontFactory.createFont(com.itextpdf.io.font.constants.StandardFonts.COURIER);
            var navy = new com.itextpdf.kernel.colors.DeviceRgb(22,27,40);
            var gray = new com.itextpdf.kernel.colors.DeviceRgb(100,108,120);
            doc.add(new com.itextpdf.layout.element.Paragraph("PTLF Transaction Report — HP NonStop").setFont(bold).setFontSize(16).setFontColor(navy));
            doc.add(new com.itextpdf.layout.element.Paragraph("Archivo: " + fPtlfPath.getText() + "  |  Búsqueda: " + fSearchKey.getText() + "  |  Registros: " + currentRecords.size()).setFont(reg).setFontSize(8).setFontColor(gray).setMarginBottom(12));
            for (int i = 0; i < currentRecords.size(); i++) {
                var rec = currentRecords.get(i);
                doc.add(new com.itextpdf.layout.element.Paragraph("Registro " + (i+1) + "  |  TX: " + rec.transactionId()).setFont(bold).setFontSize(10).setFontColor(new com.itextpdf.kernel.colors.DeviceRgb(82,193,255)).setMarginTop(10));
                doc.add(new com.itextpdf.layout.element.Div().setBackgroundColor(new com.itextpdf.kernel.colors.DeviceRgb(22,26,38)).setPadding(6).setMarginBottom(6).add(new com.itextpdf.layout.element.Paragraph(rec.rawLine()).setFont(mono).setFontSize(8).setFontColor(new com.itextpdf.kernel.colors.DeviceRgb(190,200,215)).setMargin(0)));
                var tbl = new com.itextpdf.layout.element.Table(new float[]{100f,400f}).useAllAvailableWidth();
                for (var e : rec.fields().entrySet()) {
                    tbl.addCell(new com.itextpdf.layout.element.Cell().setPadding(4).add(new com.itextpdf.layout.element.Paragraph(e.getKey()).setFont(bold).setFontSize(8)));
                    tbl.addCell(new com.itextpdf.layout.element.Cell().setPadding(4).add(new com.itextpdf.layout.element.Paragraph(e.getValue()).setFont(mono).setFontSize(8)));
                }
                doc.add(tbl);
            }
        }
    }

    // ── Helpers ───────────────────────────────────────────────────────────────
    private boolean checkConnected() {
        if (sshConnector == null || !sshConnector.isConnected()) {
            JOptionPane.showMessageDialog(this, "Conectate al NonStop primero (botón Conectar).", "Sin conexión SSH", JOptionPane.WARNING_MESSAGE);
            return false;
        }
        return true;
    }
    private void setConnStatus(String text, Boolean connected) {
        SwingUtilities.invokeLater(() -> {
            Color c = connected == null ? UIConstants.COLOR_WARNING : (connected ? UIConstants.COLOR_SUCCESS : UIConstants.COLOR_DANGER);
            lblConnStatus.setText("  " + (connected == null ? "CONNECTING..." : (connected ? "CONNECTED" : "DISCONNECTED")) + "  ");
            lblConnStatus.setForeground(c);
            lblConnStatus.setBorder(BorderFactory.createLineBorder(c));
        });
    }
    private void setStatus(String msg, boolean error) {
        SwingUtilities.invokeLater(() -> { lblStatus.setText(msg); lblStatus.setForeground(error ? UIConstants.COLOR_DANGER : UIConstants.COLOR_TEXT_SECONDARY); });
    }
    private void logLine(String msg) {
        SwingUtilities.invokeLater(() -> { logArea.append(msg + "\n"); logArea.setCaretPosition(logArea.getDocument().getLength()); });
    }
    private void appendRawOutput(String text) {
        SwingUtilities.invokeLater(() -> { rawOutputArea.append(text); rawOutputArea.setCaretPosition(rawOutputArea.getDocument().getLength()); });
    }
    private void autoSizeColumns() {
        for (int c = 0; c < resultsTable.getColumnCount(); c++) {
            int w = 60;
            for (int r = 0; r < Math.min(currentRecords.size(), 20); r++) { Object v = tableModel.getValueAt(r, c); if (v != null) w = Math.max(w, Math.min(220, v.toString().length() * 8 + 16)); }
            resultsTable.getColumnModel().getColumn(c).setPreferredWidth(w);
        }
    }
    private void saveConfig() {
        AppConfig cfg = AppConfig.getInstance();
        cfg.set("ptlf.ssh.host", fHost.getText().trim());
        cfg.set("ptlf.ssh.port", fPort.getText().trim());
        cfg.set("ptlf.ssh.user", fUser.getText().trim());
        cfg.set("ptlf.remote.path", fPtlfPath.getText().trim());
        cfg.save();
    }
    private void loadSavedConfig() {
        AppConfig cfg = AppConfig.getInstance();
        fHost.setText(cfg.get("ptlf.ssh.host", ""));
        fPort.setText(cfg.get("ptlf.ssh.port", "22"));
        fUser.setText(cfg.get("ptlf.ssh.user", ""));
        fPtlfPath.setText(cfg.get("ptlf.remote.path", ""));
    }
    private JTextField mono(String text) { JTextField f = new JTextField(text); f.setFont(UIConstants.FONT_MONO_SMALL); f.setMaximumSize(new Dimension(Integer.MAX_VALUE, 28)); return f; }
    private JPanel formRow(String label, JComponent field) {
        JPanel r = new JPanel(new BorderLayout(6, 0)); r.setOpaque(false);
        r.setMaximumSize(new Dimension(Integer.MAX_VALUE, 30)); r.setBorder(new EmptyBorder(2, 0, 2, 0));
        JLabel l = new JLabel(label); l.setFont(UIConstants.FONT_SMALL); l.setForeground(UIConstants.COLOR_TEXT_SECONDARY); l.setPreferredSize(new Dimension(90, 0));
        r.add(l, BorderLayout.WEST); r.add(field, BorderLayout.CENTER); return r;
    }
    private JLabel sectionLabel(String text) { JLabel l = new JLabel(text); l.setFont(UIConstants.FONT_SECTION); l.setForeground(UIConstants.COLOR_TEXT_SECONDARY); l.setMaximumSize(new Dimension(Integer.MAX_VALUE, 20)); return l; }
    private JButton sshBtn(String text, Color color) { JButton b = new JButton(text); b.setFont(UIConstants.FONT_SMALL); b.setForeground(color); b.setFocusPainted(false); b.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(UIConstants.COLOR_BORDER), new EmptyBorder(3, 6, 3, 6))); return b; }
    private JButton actionBtn(String text, Color color) { JButton b = new JButton(text); b.setFont(UIConstants.FONT_BUTTON); b.setForeground(color); b.setMaximumSize(new Dimension(Integer.MAX_VALUE, 34)); b.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(UIConstants.COLOR_BORDER, 1), new EmptyBorder(5, 10, 5, 10))); b.setFocusPainted(false); b.setHorizontalAlignment(SwingConstants.LEFT); return b; }
    private Component vgap(int h) { return Box.createRigidArea(new Dimension(0, h)); }

    // ── Table Model ───────────────────────────────────────────────────────────
    static class PTLFTableModel extends AbstractTableModel {
        private List<PTLFReader.PTLFRecord> records = new ArrayList<>();
        private List<String> columns = new ArrayList<>();
        void setRecords(List<PTLFReader.PTLFRecord> r) {
            records = r; columns.clear(); columns.add("#");
            if (!r.isEmpty()) columns.addAll(r.get(0).fields().keySet());
            fireTableStructureChanged();
        }
        @Override public int getRowCount()  { return records.size(); }
        @Override public int getColumnCount() { return columns.size(); }
        @Override public String getColumnName(int c) { return c < columns.size() ? columns.get(c) : ""; }
        @Override public boolean isCellEditable(int r, int c) { return false; }
        @Override public Object getValueAt(int r, int c) {
            if (r >= records.size()) return "";
            var rec = records.get(r);
            if (c == 0) return rec.lineNumber();
            String col = c < columns.size() ? columns.get(c) : "";
            return rec.fields().getOrDefault(col, "");
        }
    }
}
