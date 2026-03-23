package com.transacsim.ui.acquirer;

import com.transacsim.db.TransactionDAO;
import com.transacsim.model.ConnectionProfile;
import com.transacsim.model.Transaction;
import com.transacsim.network.HostConnection;
import com.transacsim.protocol.MessageParser;
import com.transacsim.protocol.ParserRegistry;
import com.transacsim.ui.UIConstants;
import com.transacsim.ui.shared.FieldEditorPanel;
import com.transacsim.ui.shared.MessageLogPanel;
import com.transacsim.ui.shared.TransactionListPanel;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.util.List;
import java.util.UUID;

/**
 * Acquirer Workspace Window.
 * Similar to EmitterWindow but branded as Acquirer with
 * specific acquirer behavior (receiving/responding to transactions).
 */
public class AcquirerWindow extends JFrame {

    private static final Logger log = LogManager.getLogger(AcquirerWindow.class);

    private final HostConnection connection;
    private final TransactionDAO dao = new TransactionDAO();
    private final MessageParser parser;

    private TransactionListPanel txListPanel;
    private FieldEditorPanel fieldEditorPanel;
    private MessageLogPanel messageLogPanel;
    private JLabel connectionStatusLabel;
    private Transaction currentTransaction;   // tracks the last selected tx (with original ID)

    public AcquirerWindow(HostConnection connection) {
        super("Acquirer — " + connection.getProfile().getName());
        this.connection = connection;
        this.parser = ParserRegistry.getParser(connection.getProfile().getProtocol().name());
        initUI();
        loadTransactions();
        setupConnectionListener();
        setupAutoReceive();
    }

    private void initUI() {
        setSize(1400, 860);
        setMinimumSize(new Dimension(1000, 600));
        setLocationRelativeTo(null);
        setLayout(new BorderLayout());

        add(buildToolbar(), BorderLayout.NORTH);

        JSplitPane mainSplit = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT);
        mainSplit.setDividerLocation(380);
        mainSplit.setResizeWeight(0.25);
        mainSplit.setBorder(null);

        txListPanel = new TransactionListPanel(connection.getProfile().getProtocol().name());
        txListPanel.setOnSelectionChanged(this::onTransactionSelected);
        txListPanel.setOnRenameRequested(tx -> renameTransaction(tx));
        txListPanel.setOnDeleteRequested(tx -> deleteTransaction(tx));
        mainSplit.setLeftComponent(txListPanel);

        JSplitPane rightSplit = new JSplitPane(JSplitPane.VERTICAL_SPLIT);
        rightSplit.setDividerLocation(440);
        rightSplit.setResizeWeight(0.55);
        rightSplit.setBorder(null);

        fieldEditorPanel = new FieldEditorPanel(parser);
        rightSplit.setTopComponent(fieldEditorPanel);

        messageLogPanel = new MessageLogPanel();
        rightSplit.setBottomComponent(messageLogPanel);

        mainSplit.setRightComponent(rightSplit);
        add(mainSplit, BorderLayout.CENTER);
        add(buildStatusBar(), BorderLayout.SOUTH);
    }

    private JToolBar buildToolbar() {
        JToolBar toolbar = new JToolBar();
        toolbar.setFloatable(false);
        toolbar.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(0, 0, 1, 0, UIConstants.COLOR_BORDER),
            new EmptyBorder(5, 10, 5, 10)
        ));
        toolbar.setBackground(UIConstants.COLOR_HEADER_BG);

        // Acquirer badge
        JLabel badge = new JLabel("  ACQUIRER  ");
        badge.setFont(UIConstants.FONT_MONO_SMALL);
        badge.setForeground(UIConstants.COLOR_ACQUIRER);
        badge.setBorder(BorderFactory.createLineBorder(UIConstants.COLOR_ACQUIRER, 1));
        toolbar.add(badge);
        toolbar.addSeparator();

        JButton sendBtn = createToolbarButton("▶  Send", UIConstants.COLOR_ACQUIRER, "Send transaction to host");
        sendBtn.addActionListener(e -> sendTransaction());
        toolbar.add(sendBtn);

        toolbar.addSeparator();

        JButton saveBtn = createToolbarButton("💾  Save as New", UIConstants.COLOR_ACCENT, "Save as new record");
        saveBtn.addActionListener(e -> saveAsNew());
        toolbar.add(saveBtn);

        JButton loadBatchBtn = createToolbarButton("📂  Cargar Batch", UIConstants.COLOR_INFO, "Cargar un batch de la base de datos");
        loadBatchBtn.addActionListener(e -> loadBatch());
        toolbar.add(loadBatchBtn);

        JButton deleteBtn = createToolbarButton("🗑  Eliminar", UIConstants.COLOR_DANGER, "Eliminar la transacción seleccionada");
        deleteBtn.addActionListener(e -> deleteSelectedTransaction());
        toolbar.add(deleteBtn);

        JButton pdfBtn = createToolbarButton("📄  PDF", UIConstants.COLOR_ACCENT, "Exportar esta transacción a PDF");
        pdfBtn.addActionListener(e -> exportCurrentTxToPDF());
        toolbar.add(pdfBtn);

        toolbar.add(Box.createHorizontalGlue());

        connectionStatusLabel = new JLabel("● " + connection.getProfile().getHost() + ":" + connection.getProfile().getPort());
        connectionStatusLabel.setFont(UIConstants.FONT_MONO_SMALL);
        connectionStatusLabel.setForeground(UIConstants.COLOR_SUCCESS);
        toolbar.add(connectionStatusLabel);

        return toolbar;
    }

    private JButton createToolbarButton(String text, Color color, String tooltip) {
        JButton btn = new JButton(text);
        btn.setFont(UIConstants.FONT_BUTTON);
        btn.setForeground(color);
        btn.setBorder(new EmptyBorder(5, 12, 5, 12));
        btn.setFocusPainted(false);
        btn.setContentAreaFilled(false);
        btn.setToolTipText(tooltip);
        btn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        btn.addMouseListener(new java.awt.event.MouseAdapter() {
            public void mouseEntered(java.awt.event.MouseEvent e) { btn.setContentAreaFilled(true); }
            public void mouseExited(java.awt.event.MouseEvent e) { btn.setContentAreaFilled(false); }
        });
        return btn;
    }

    private JPanel buildStatusBar() {
        JPanel bar = new JPanel(new BorderLayout());
        bar.setBackground(UIConstants.COLOR_HEADER_BG);
        bar.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(1, 0, 0, 0, UIConstants.COLOR_BORDER),
            new EmptyBorder(3, 12, 3, 12)
        ));
        bar.setPreferredSize(new Dimension(0, 24));
        JLabel modeLabel = new JLabel("Mode: ACQUIRER  |  Protocol: " + connection.getProfile().getProtocol()
            + "  |  Auto-receive: ACTIVE");
        modeLabel.setFont(UIConstants.FONT_SMALL);
        modeLabel.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        bar.add(modeLabel, BorderLayout.WEST);
        return bar;
    }

    // ---- Actions ----

    private void onTransactionSelected(Transaction tx) {
        currentTransaction = tx;              // keep original with ID intact
        fieldEditorPanel.loadTransaction(tx.copy());
        messageLogPanel.addInfo("Loaded: " + tx.getName() + " [" + tx.getMessageType() + "]");
    }

    private void sendTransaction() {
        if (!connection.isConnected()) {
            JOptionPane.showMessageDialog(this, "Not connected.", "Error", JOptionPane.WARNING_MESSAGE);
            return;
        }
        Transaction tx = fieldEditorPanel.getCurrentTransaction();
        if (tx == null) return;

        SwingWorker<String, Void> worker = new SwingWorker<>() {
            String payload;
            long startMs;
            protected String doInBackground() throws Exception {
                payload = parser.build(tx);
                startMs = System.currentTimeMillis();
                return connection.sendAndReceive(payload, UUID.randomUUID().toString(),
                    connection.getProfile().getReadTimeoutMs());
            }
            protected void done() {
                long elapsed = System.currentTimeMillis() - startMs;
                try {
                    String response = get();
                    messageLogPanel.addSent(payload, tx.getMessageType());
                    messageLogPanel.addReceived(response, elapsed + "ms");
                } catch (Exception e) {
                    messageLogPanel.addError("Error: " + e.getMessage());
                }
            }
        };
        worker.execute();
    }

    private void saveAsNew() {
        Transaction tx = fieldEditorPanel.getCurrentTransaction();
        if (tx == null) return;
        com.transacsim.ui.shared.SaveAsNewDialog dlg =
            new com.transacsim.ui.shared.SaveAsNewDialog(this, tx);
        if (dlg.showAndWait()) {
            Transaction saved = dlg.getSavedTransaction();
            messageLogPanel.addInfo("✓ Guardada: " + saved.getName()
                + (saved.getBatchName() != null ? "  [" + saved.getBatchName() + "]" : ""));
            loadTransactions();
        }
    }

    private void renameTransaction(Transaction tx) {
        JPanel p = new JPanel(new java.awt.GridLayout(4, 1, 0, 6));
        p.setBorder(new javax.swing.border.EmptyBorder(8, 0, 8, 0));
        JTextField nameField = new JTextField(tx.getName());
        java.util.List<String> batches = new java.util.ArrayList<>();
        batches.add("— Sin grupo —");
        try { batches.addAll(new com.transacsim.db.BatchTagDAO().findAllNames()); }
        catch (Exception ignored) {}
        JComboBox<String> batchCombo = new JComboBox<>(batches.toArray(new String[0]));
        if (tx.getBatchName() != null)
            for (int i = 0; i < batchCombo.getItemCount(); i++)
                if (tx.getBatchName().equals(batchCombo.getItemAt(i))) { batchCombo.setSelectedIndex(i); break; }
        p.add(new JLabel("Nombre:")); p.add(nameField);
        p.add(new JLabel("Grupo (batch):")); p.add(batchCombo);
        int res = JOptionPane.showConfirmDialog(this, p,
            "Editar transacción #" + tx.getId(), JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (res != JOptionPane.OK_OPTION) return;
        String newName = nameField.getText().trim();
        String newBatch = (String) batchCombo.getSelectedItem();
        if ("— Sin grupo —".equals(newBatch)) newBatch = null;
        if (newName.isBlank()) return;
        tx.setName(newName); tx.setBatchName(newBatch);
        final Transaction updated = tx;
        new SwingWorker<Void,Void>() {
            protected Void doInBackground() throws Exception { dao.save(updated); return null; }
            protected void done() {
                try { get(); messageLogPanel.addInfo("✓ Actualizada: " + newName); loadTransactions(); }
                catch (Exception e) { messageLogPanel.addError("Error: " + e.getMessage()); }
            }
        }.execute();
    }

    private void deleteSelectedTransaction() {
        // Use currentTransaction (set by onTransactionSelected with original ID)
        // fieldEditorPanel.getCurrentTransaction() may return a copy with ID=null
        if (currentTransaction == null || currentTransaction.getId() == null) {
            JOptionPane.showMessageDialog(this,
                "Seleccioná una transacción de la lista primero.",
                "Sin selección", JOptionPane.WARNING_MESSAGE);
            return;
        }
        deleteTransaction(currentTransaction);
    }

    private void exportCurrentTxToPDF() {
        // Use currentTransaction to preserve the original ID and raw/response payloads
        Transaction tx = currentTransaction != null ? currentTransaction
                       : fieldEditorPanel.getCurrentTransaction();
        if (tx == null) {
            JOptionPane.showMessageDialog(this,
                "Seleccioná una transacción primero.",
                "Sin selección", JOptionPane.WARNING_MESSAGE);
            return;
        }
        String dir = com.transacsim.config.AppConfig.getInstance().get("export.dir", "exports");
        new java.io.File(dir).mkdirs();
        String ts = java.time.LocalDateTime.now()
            .format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"));
        String path = dir + "/tx_" + ts + ".pdf";
        new SwingWorker<Void, Void>() {
            protected Void doInBackground() throws Exception {
                writeTxPDF(tx, path);
                return null;
            }
            protected void done() {
                try { get(); messageLogPanel.addInfo("✓ PDF exportado: " + path); }
                catch (Exception ex) { messageLogPanel.addError("Error PDF: " + ex.getMessage()); }
            }
        }.execute();
    }

    private void writeTxPDF(Transaction tx, String path) throws Exception {
        try (var writer = new com.itextpdf.kernel.pdf.PdfWriter(path);
             var pdf   = new com.itextpdf.kernel.pdf.PdfDocument(writer);
             var doc   = new com.itextpdf.layout.Document(pdf, com.itextpdf.kernel.geom.PageSize.A4)) {

            doc.setMargins(36, 36, 36, 36);
            var bold = com.itextpdf.kernel.font.PdfFontFactory.createFont(com.itextpdf.io.font.constants.StandardFonts.HELVETICA_BOLD);
            var reg  = com.itextpdf.kernel.font.PdfFontFactory.createFont(com.itextpdf.io.font.constants.StandardFonts.HELVETICA);
            var mono = com.itextpdf.kernel.font.PdfFontFactory.createFont(com.itextpdf.io.font.constants.StandardFonts.COURIER);
            var navy  = new com.itextpdf.kernel.colors.DeviceRgb(22,27,40);
            var accent= new com.itextpdf.kernel.colors.DeviceRgb(82,193,255);
            var gray  = new com.itextpdf.kernel.colors.DeviceRgb(100,108,120);
            var bgAlt = new com.itextpdf.kernel.colors.DeviceRgb(243,245,249);
            var white = com.itextpdf.kernel.colors.ColorConstants.WHITE;
            var bdr   = new com.itextpdf.layout.borders.SolidBorder(new com.itextpdf.kernel.colors.DeviceRgb(210,215,225), 0.5f);

            var hdr = new com.itextpdf.layout.element.Table(new float[]{5f,495f}).useAllAvailableWidth();
            hdr.addCell(new com.itextpdf.layout.element.Cell().setHeight(56).setBackgroundColor(accent).setBorder(com.itextpdf.layout.borders.Border.NO_BORDER));
            hdr.addCell(new com.itextpdf.layout.element.Cell().setBackgroundColor(navy).setBorder(com.itextpdf.layout.borders.Border.NO_BORDER)
                .add(new com.itextpdf.layout.element.Paragraph("TRANSACTION REPORT").setFont(bold).setFontSize(16).setFontColor(white).setMarginLeft(14).setMarginTop(10))
                .add(new com.itextpdf.layout.element.Paragraph("TransacSim  |  " + java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))).setFont(reg).setFontSize(8).setFontColor(gray).setMarginLeft(14)));
            doc.add(hdr);
            doc.add(new com.itextpdf.layout.element.Paragraph(" ").setFontSize(4));

            var info = new com.itextpdf.layout.element.Table(new float[]{140f,360f}).useAllAvailableWidth().setMarginBottom(14);
            String[][] rows = {
                {"ID", tx.getId()!=null?tx.getId().toString():"—"},
                {"Nombre", tx.getName()!=null?tx.getName():"—"},
                {"Protocolo", tx.getProtocol()!=null?tx.getProtocol().name():"—"},
                {"Tipo Mensaje", tx.getMessageType()!=null?tx.getMessageType():"—"},
                {"Batch / Grupo", tx.getBatchName()!=null?tx.getBatchName():"—"},
                {"Host", connection.getProfile().getHost()+":"+connection.getProfile().getPort()},
            };
            for (int i=0;i<rows.length;i++) {
                var bg = i%2==0?bgAlt:white;
                info.addCell(new com.itextpdf.layout.element.Cell().setBackgroundColor(bg).setBorder(bdr).setPadding(6).add(new com.itextpdf.layout.element.Paragraph(rows[i][0]).setFont(bold).setFontSize(9).setMargin(0)));
                info.addCell(new com.itextpdf.layout.element.Cell().setBackgroundColor(bg).setBorder(bdr).setPadding(6).add(new com.itextpdf.layout.element.Paragraph(rows[i][1]).setFont(reg).setFontSize(9).setMargin(0)));
            }
            doc.add(info);

            if (tx.getFields()!=null && !tx.getFields().isEmpty()) {
                doc.add(new com.itextpdf.layout.element.Paragraph("Campos de la transacción").setFont(bold).setFontSize(12).setFontColor(navy).setMarginBottom(6));
                var ft = new com.itextpdf.layout.element.Table(new float[]{100f,400f}).useAllAvailableWidth().setMarginBottom(14);
                ft.addHeaderCell(new com.itextpdf.layout.element.Cell().setBackgroundColor(navy).setBorder(bdr).setPadding(6).add(new com.itextpdf.layout.element.Paragraph("Campo").setFont(bold).setFontSize(8).setFontColor(white).setMargin(0)));
                ft.addHeaderCell(new com.itextpdf.layout.element.Cell().setBackgroundColor(navy).setBorder(bdr).setPadding(6).add(new com.itextpdf.layout.element.Paragraph("Valor").setFont(bold).setFontSize(8).setFontColor(white).setMargin(0)));
                int i=0;
                for (var e2: tx.getFields().entrySet()) {
                    var bg=i++%2==0?bgAlt:white;
                    ft.addCell(new com.itextpdf.layout.element.Cell().setBackgroundColor(bg).setBorder(bdr).setPadding(5).add(new com.itextpdf.layout.element.Paragraph(e2.getKey()).setFont(mono).setFontSize(8).setFontColor(new com.itextpdf.kernel.colors.DeviceRgb(30,130,200)).setMargin(0)));
                    ft.addCell(new com.itextpdf.layout.element.Cell().setBackgroundColor(bg).setBorder(bdr).setPadding(5).add(new com.itextpdf.layout.element.Paragraph(e2.getValue()!=null?e2.getValue():"").setFont(mono).setFontSize(8).setMargin(0)));
                }
                doc.add(ft);
            }
            if (tx.getRawPayload()!=null && !tx.getRawPayload().isBlank()) {
                doc.add(new com.itextpdf.layout.element.Paragraph("▶  Mensaje Enviado (Request)").setFont(bold).setFontSize(11).setFontColor(new com.itextpdf.kernel.colors.DeviceRgb(20,80,160)).setMarginBottom(4));
                doc.add(new com.itextpdf.layout.element.Div().setBackgroundColor(new com.itextpdf.kernel.colors.DeviceRgb(22,26,38)).setBorder(new com.itextpdf.layout.borders.SolidBorder(new com.itextpdf.kernel.colors.DeviceRgb(30,100,200),1f)).setPadding(10).setMarginBottom(10)
                    .add(new com.itextpdf.layout.element.Paragraph(formatPayloadForPdf(tx.getRawPayload())).setFont(mono).setFontSize(8).setFontColor(new com.itextpdf.kernel.colors.DeviceRgb(180,200,220)).setMargin(0)));
            }
            if (tx.getResponsePayload()!=null && !tx.getResponsePayload().isBlank()) {
                doc.add(new com.itextpdf.layout.element.Paragraph("◀  Mensaje Recibido (Response)").setFont(bold).setFontSize(11).setFontColor(new com.itextpdf.kernel.colors.DeviceRgb(20,140,70)).setMarginBottom(4));
                doc.add(new com.itextpdf.layout.element.Div().setBackgroundColor(new com.itextpdf.kernel.colors.DeviceRgb(16,28,22)).setBorder(new com.itextpdf.layout.borders.SolidBorder(new com.itextpdf.kernel.colors.DeviceRgb(30,160,80),1f)).setPadding(10).setMarginBottom(10)
                    .add(new com.itextpdf.layout.element.Paragraph(formatPayloadForPdf(tx.getResponsePayload())).setFont(mono).setFontSize(8).setFontColor(new com.itextpdf.kernel.colors.DeviceRgb(160,220,180)).setMargin(0)));
            }
            int pages=pdf.getNumberOfPages();
            for (int p2=1;p2<=pages;p2++) {
                try { new com.itextpdf.kernel.pdf.canvas.PdfCanvas(pdf.getPage(p2)).beginText().setFontAndSize(reg,7).moveText(36,20).showText("TransacSim v1.0.0  |  Transaction Report  |  Página "+p2+" de "+pages).endText().release(); }
                catch (Exception ignored) {}
            }
        }
    }

    private String formatPayloadForPdf(String raw) {
        if (raw==null) return "";
        String v = raw.replace("","[FS]").replace("","[GS]").replace("","[RS]").replace("","[US]").replace("","[STX]").replace("","[ETX]");
        StringBuilder sb=new StringBuilder();
        for (int i=0;i<v.length();i+=90) { sb.append(v,i,Math.min(i+90,v.length())); if (i+90<v.length()) sb.append(" "); }
        return sb.toString();
    }

    private void deleteTransaction(Transaction tx) {
        if (tx.getId() == null) return;
        int confirm = JOptionPane.showConfirmDialog(this,
            "<html>¿Eliminar <b>" + tx.getName() + "</b>?<br>"
            + "<font color='red'>Esta acción no se puede deshacer.</font></html>",
            "Confirmar eliminación", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
        if (confirm != JOptionPane.YES_OPTION) return;
        new SwingWorker<Void,Void>() {
            protected Void doInBackground() throws Exception { dao.delete(tx.getId()); return null; }
            protected void done() {
                try { get(); messageLogPanel.addInfo("✓ Eliminada: " + tx.getName()); loadTransactions(); }
                catch (Exception e) { messageLogPanel.addError("Error: " + e.getMessage()); }
            }
        }.execute();
    }

    private void loadBatch() {
        try {
            List<String> batches = new com.transacsim.db.BatchTagDAO().findAllNames();
            if (batches.isEmpty()) batches = dao.findAllBatchNames();
            if (batches.isEmpty()) {
                JOptionPane.showMessageDialog(this,
                    "<html>No se encontraron grupos.<br>Creá uno desde <b>💾 Guardar como nueva</b> → Gestionar grupos.</html>",
                    "Sin grupos", JOptionPane.INFORMATION_MESSAGE);
                return;
            }
            String selected = (String) JOptionPane.showInputDialog(this,
                "Seleccionar grupo:", "Cargar Batch",
                JOptionPane.PLAIN_MESSAGE, null, batches.toArray(), batches.get(0));
            if (selected != null) txListPanel.loadBatch(selected);
        } catch (Exception e) {
            messageLogPanel.addError("Error cargando batches: " + e.getMessage());
        }
    }

    private void loadTransactions() {
        SwingWorker<List<Transaction>, Void> w = new SwingWorker<>() {
            protected List<Transaction> doInBackground() throws Exception {
                return dao.findAll(null, connection.getProfile().getProtocol().name());
            }
            protected void done() {
                try { txListPanel.loadTransactions(get()); }
                catch (Exception e) { log.warn("Load error: {}", e.getMessage()); }
            }
        };
        w.execute();
    }

    /**
     * In Acquirer mode, listen for incoming messages and log them automatically.
     */
    private void setupAutoReceive() {
        connection.setOnMessageReceived(msg -> SwingUtilities.invokeLater(() -> {
            messageLogPanel.addReceived(msg, "auto");
            try {
                Transaction parsed = parser.parse(msg);
                messageLogPanel.addInfo("Parsed: " + parsed.getMessageType()
                    + " | Fields: " + parsed.getFields().size());
            } catch (Exception e) {
                messageLogPanel.addInfo("(raw message, could not parse)");
            }
        }));
    }

    private void setupConnectionListener() {
        connection.setOnConnectionEvent(event -> SwingUtilities.invokeLater(() -> {
            boolean ok = event.startsWith("CONNECTED");
            connectionStatusLabel.setText((ok ? "● " : "○ ") +
                connection.getProfile().getHost() + ":" + connection.getProfile().getPort());
            connectionStatusLabel.setForeground(ok ? UIConstants.COLOR_SUCCESS : UIConstants.COLOR_DANGER);
        }));
    }
}
