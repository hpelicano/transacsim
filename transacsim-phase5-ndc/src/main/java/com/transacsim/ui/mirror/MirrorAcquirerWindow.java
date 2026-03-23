package com.transacsim.ui.mirror;

import com.transacsim.model.ConnectionProfile;
import com.transacsim.model.Transaction;
import com.transacsim.network.MirrorAcquirer;
import com.transacsim.protocol.ParserRegistry;
import com.transacsim.ui.UIConstants;
import com.transacsim.ui.shared.MessageLogPanel;

import javax.swing.*;
import javax.swing.Timer;
import javax.swing.border.*;
import javax.swing.table.*;
import java.awt.*;
import java.util.*;
import java.util.List;

/**
 * Mirror Acquirer Window — con editor visual completo de Custom Rules.
 *
 * Modos disponibles:
 *   APPROVE_ALL     — Responde siempre con el Código Aprobación (configurable)
 *   DECLINE_ALL     — Responde siempre con el Código Rechazo (configurable)
 *   RANDOM_DECLINE  — Rechaza el X% configurado aleatoriamente
 *   ECHO            — Devuelve el mismo mensaje recibido sin modificar
 *   CUSTOM_RULES    — Tabla de reglas: Campo + Operador + Valor → RC de respuesta
 */
public class MirrorAcquirerWindow extends JFrame {

    private MirrorAcquirer mirror;

    // ── Server config ──────────────────────────────────────
    private JSpinner  portSpinner;
    private JComboBox<ConnectionProfile.Protocol>     protocolCombo;
    private JComboBox<ConnectionProfile.LengthFormat> lengthFormatCombo;

    // ── Response config ────────────────────────────────────
    private JComboBox<MirrorAcquirer.ResponseMode> modeCombo;
    private JSpinner   declineRateSpinner;
    private JSpinner   delaySpinner;
    private JTextField approveCodeField;
    private JTextField declineCodeField;

    // ── Custom Rules ───────────────────────────────────────
    private JPanel       customRulesPanel;
    private JTable       rulesTable;
    private RulesModel   rulesModel;
    private JTextField   defaultRcField;   // RC fallback cuando ninguna regla coincide

    // ── Controls ───────────────────────────────────────────
    private JButton startBtn, stopBtn;
    private JLabel  statusLabel, statsLabel;
    private MessageLogPanel messageLog;
    private Timer statsTimer;

    // ─────────────────────────────────────────────────────────

    public MirrorAcquirerWindow(Frame parent) {
        super("TransacSim — Mirror Acquirer");
        initUI();
        setSize(1150, 790);
        setMinimumSize(new Dimension(900, 600));
        setLocationRelativeTo(parent);
    }

    // ══════════════════════════════════════════════════════
    //  UI Build
    // ══════════════════════════════════════════════════════

    private void initUI() {
        setLayout(new BorderLayout());
        add(buildHeader(),  BorderLayout.NORTH);
        add(buildCenter(),  BorderLayout.CENTER);
        add(buildStatusBar(), BorderLayout.SOUTH);
    }

    private JPanel buildHeader() {
        JPanel p = new JPanel(new BorderLayout());
        p.setBackground(UIConstants.COLOR_HEADER_BG);
        p.setBorder(new EmptyBorder(10, 16, 10, 16));

        JPanel left = new JPanel(new GridLayout(2, 1));
        left.setOpaque(false);
        JLabel title = new JLabel("🪞  Mirror Acquirer");
        title.setFont(UIConstants.FONT_TITLE);
        title.setForeground(UIConstants.COLOR_ACQUIRER);
        JLabel sub = new JLabel(
            "Servidor auto-respondedor embebido — probá el Emisor sin host real");
        sub.setFont(UIConstants.FONT_SMALL);
        sub.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        left.add(title); left.add(sub);
        p.add(left, BorderLayout.WEST);

        statusLabel = new JLabel("  STOPPED  ");
        statusLabel.setFont(UIConstants.FONT_MONO_SMALL);
        statusLabel.setForeground(UIConstants.COLOR_DANGER);
        statusLabel.setBorder(BorderFactory.createLineBorder(UIConstants.COLOR_DANGER, 1));
        p.add(statusLabel, BorderLayout.EAST);
        return p;
    }

    private JSplitPane buildCenter() {
        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT);
        split.setDividerLocation(430);
        split.setBorder(null);
        split.setLeftComponent(buildLeftScroll());
        split.setRightComponent(buildLogPanel());
        return split;
    }

    // ── Left scroll panel ──────────────────────────────────

    private JScrollPane buildLeftScroll() {
        JPanel p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        p.setBackground(UIConstants.COLOR_PANEL_BG);
        p.setBorder(new EmptyBorder(10, 10, 10, 8));

        p.add(buildServerSection());
        p.add(gap(8));
        p.add(buildResponseSection());
        p.add(gap(8));
        p.add(buildModeDescSection());
        p.add(gap(8));

        // Custom rules — oculto hasta que se seleccione CUSTOM_RULES
        customRulesPanel = buildCustomRulesSection();
        customRulesPanel.setVisible(false);
        p.add(customRulesPanel);
        p.add(gap(8));

        p.add(buildActionButtons());
        p.add(Box.createVerticalGlue());

        JScrollPane scroll = new JScrollPane(p);
        scroll.setBorder(BorderFactory.createMatteBorder(0,0,0,1, UIConstants.COLOR_BORDER));
        scroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        return scroll;
    }

    private JPanel buildServerSection() {
        JPanel sec = section("⚙  Configuración del Servidor");
        portSpinner       = new JSpinner(new SpinnerNumberModel(7000, 1, 65535, 1));
        portSpinner.setPreferredSize(new Dimension(90, 24));
        protocolCombo     = new JComboBox<>(ConnectionProfile.Protocol.values());
        lengthFormatCombo = new JComboBox<>(ConnectionProfile.LengthFormat.values());
        lengthFormatCombo.setSelectedItem(ConnectionProfile.LengthFormat.ASCII_4);
        addRow(sec, "Puerto (Listen):", portSpinner);
        addRow(sec, "Protocolo:",        protocolCombo);
        addRow(sec, "Formato Longitud:", lengthFormatCombo);
        return sec;
    }

    private JPanel buildResponseSection() {
        JPanel sec = section("📤  Modo de Respuesta");

        modeCombo = new JComboBox<>(MirrorAcquirer.ResponseMode.values());
        modeCombo.setRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(
                    JList<?> l, Object v, int i, boolean s, boolean f) {
                super.getListCellRendererComponent(l, v, i, s, f);
                if (v instanceof MirrorAcquirer.ResponseMode m) setText(modeLabel(m));
                return this;
            }
        });
        modeCombo.addActionListener(e -> onModeChanged());

        declineRateSpinner = new JSpinner(new SpinnerNumberModel(20, 0, 100, 5));
        declineRateSpinner.setPreferredSize(new Dimension(70, 24));
        declineRateSpinner.setEnabled(false);
        delaySpinner       = new JSpinner(new SpinnerNumberModel(0, 0, 30000, 100));
        delaySpinner.setPreferredSize(new Dimension(90, 24));
        approveCodeField   = new JTextField("00");
        approveCodeField.setPreferredSize(new Dimension(60, 24));
        declineCodeField   = new JTextField("51");
        declineCodeField.setPreferredSize(new Dimension(60, 24));

        addRow(sec, "Response Mode:",        modeCombo);
        addRow(sec, "Decline Rate (%):",     declineRateSpinner);
        addRow(sec, "Delay simulado (ms):",  delaySpinner);
        addRow(sec, "Código Aprobación:",    approveCodeField);
        addRow(sec, "Código Rechazo:",       declineCodeField);
        return sec;
    }

    private JPanel buildModeDescSection() {
        JPanel sec = section("ℹ  Descripción de los modos");

        String[][] descs = {
            {"APPROVE_ALL",    "Responde SIEMPRE con el Código Aprobación (default 00). Ideal para probar el flujo happy-path completo."},
            {"DECLINE_ALL",    "Responde SIEMPRE con el Código Rechazo (default 51). Útil para probar el manejo de rechazos en el Emisor."},
            {"RANDOM_DECLINE", "Aprueba o rechaza aleatoriamente según el % configurado. Simula comportamiento real de un host con tasa de aprobación variable."},
            {"ECHO",           "Devuelve el mensaje recibido exactamente igual. Útil para verificar el framing y el parser del protocolo."},
            {"CUSTOM_RULES",   "Evalúa la tabla de reglas campo por campo. La PRIMERA regla que coincida determina el RC. Si ninguna coincide, usa el RC por defecto."},
        };

        for (String[] d : descs) {
            JPanel row = new JPanel(new BorderLayout(6, 0));
            row.setOpaque(false);
            row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 36));
            row.setBorder(new EmptyBorder(2, 0, 2, 0));
            JLabel key = new JLabel(d[0]);
            key.setFont(new Font("JetBrains Mono", Font.BOLD, 11));
            key.setForeground(UIConstants.COLOR_ACCENT);
            key.setPreferredSize(new Dimension(128, 0));
            JLabel val = new JLabel("<html><font size='2' color='#888888'>" + d[1] + "</font></html>");
            row.add(key, BorderLayout.WEST);
            row.add(val, BorderLayout.CENTER);
            sec.add(row);
        }
        return sec;
    }

    // ── Custom Rules section ───────────────────────────────

    private JPanel buildCustomRulesSection() {
        JPanel sec = section("📋  Reglas Personalizadas — CUSTOM_RULES");
        sec.setMaximumSize(new Dimension(Integer.MAX_VALUE, Integer.MAX_VALUE));

        // How it works
        JLabel howto = new JLabel(
            "<html><font color='#888888' size='2'>" +
            "Las reglas se evalúan <b>de arriba a abajo</b>. La primera que coincida gana.<br>" +
            "Si ninguna coincide se usa el <b>RC por defecto</b>. " +
            "Usá ▲▼ para cambiar el orden de prioridad.</font></html>");
        howto.setMaximumSize(new Dimension(Integer.MAX_VALUE, 44));
        howto.setBorder(new EmptyBorder(0, 0, 8, 0));
        sec.add(howto);

        // Default RC row
        JPanel defRow = new JPanel(new BorderLayout(8, 0));
        defRow.setOpaque(false);
        defRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 28));
        defRow.setBorder(new EmptyBorder(0, 0, 6, 0));
        JLabel defLbl = new JLabel("RC por defecto (sin match):");
        defLbl.setFont(UIConstants.FONT_SMALL);
        defLbl.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        defLbl.setPreferredSize(new Dimension(175, 0));
        defaultRcField = new JTextField("51");
        defaultRcField.setPreferredSize(new Dimension(60, 24));
        defaultRcField.setFont(UIConstants.FONT_MONO_SMALL);
        defaultRcField.setToolTipText("RC cuando ninguna regla de la tabla coincide");
        defRow.add(defLbl, BorderLayout.WEST);
        defRow.add(defaultRcField, BorderLayout.CENTER);
        sec.add(defRow);

        // Rules table
        rulesModel = new RulesModel();
        rulesTable  = new JTable(rulesModel);
        rulesTable.setFont(UIConstants.FONT_MONO_SMALL);
        rulesTable.setRowHeight(28);
        rulesTable.setShowGrid(false);
        rulesTable.setBackground(UIConstants.COLOR_PANEL_BG);
        rulesTable.setForeground(UIConstants.COLOR_TEXT_PRIMARY);
        rulesTable.setSelectionBackground(UIConstants.COLOR_TABLE_SELECTED);
        rulesTable.getTableHeader().setBackground(UIConstants.COLOR_TABLE_HEADER);
        rulesTable.getTableHeader().setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        rulesTable.getTableHeader().setFont(UIConstants.FONT_SMALL);

        // Column widths
        int[] widths = {90, 90, 90, 65, 80, 110};
        for (int i = 0; i < widths.length; i++)
            rulesTable.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);

        // Operator combo editor
        rulesTable.getColumnModel().getColumn(1).setCellEditor(
            new DefaultCellEditor(new JComboBox<>(
                new String[]{"=", "!=", "CONTAINS", "STARTS_WITH", "ENDS_WITH", "ANY"})));

        // Action combo editor
        rulesTable.getColumnModel().getColumn(4).setCellEditor(
            new DefaultCellEditor(new JComboBox<>(
                new String[]{"APPROVE", "DECLINE", "CUSTOM_RC"})));

        // Row coloring by action
        rulesTable.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(
                    JTable t, Object v, boolean sel, boolean f, int r, int c) {
                Component comp = super.getTableCellRendererComponent(t, v, sel, f, r, c);
                if (!sel) {
                    String action = String.valueOf(rulesModel.getValueAt(r, 4));
                    comp.setBackground(
                        "APPROVE".equals(action)   ? new Color(28, 48, 32) :
                        "DECLINE".equals(action)   ? new Color(60, 22, 22) :
                        "CUSTOM_RC".equals(action) ? new Color(30, 35, 60) :
                        UIConstants.COLOR_PANEL_BG);
                }
                setBorder(new EmptyBorder(0, 6, 0, 6));
                return comp;
            }
        });

        JScrollPane tableScroll = new JScrollPane(rulesTable,
            JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,
            JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED);  // scroll horizontal habilitado
        tableScroll.setBorder(BorderFactory.createLineBorder(UIConstants.COLOR_BORDER));
        tableScroll.setPreferredSize(new Dimension(0, 220));
        tableScroll.setMaximumSize(new Dimension(Integer.MAX_VALUE, 220));
        // Auto-resize OFF para que las columnas mantengan su ancho y aparezca el scrollbar
        rulesTable.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        sec.add(tableScroll);
        sec.add(gap(6));

        // Rule buttons
        JPanel btnRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        btnRow.setOpaque(false);
        btnRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 30));

        JButton addBtn    = ruleBtn("+ Agregar",      UIConstants.COLOR_SUCCESS);
        JButton delBtn    = ruleBtn("− Eliminar",     UIConstants.COLOR_DANGER);
        JButton upBtn     = ruleBtn("▲ Subir",        UIConstants.COLOR_ACCENT);
        JButton downBtn   = ruleBtn("▼ Bajar",        UIConstants.COLOR_ACCENT);
        JButton clearBtn  = ruleBtn("✕ Limpiar todo", UIConstants.COLOR_WARNING);
        JButton presetBtn = ruleBtn("★ Cargar ejemplos", new Color(140, 100, 200));

        addBtn.addActionListener(e  -> rulesModel.addEmptyRule());
        delBtn.addActionListener(e  -> { int r = rulesTable.getSelectedRow(); if (r >= 0) rulesModel.removeRule(r); });
        upBtn.addActionListener(e   -> { int r = rulesTable.getSelectedRow(); if (r > 0) { rulesModel.moveUp(r); rulesTable.setRowSelectionInterval(r-1, r-1); }});
        downBtn.addActionListener(e -> { int r = rulesTable.getSelectedRow(); if (r >= 0 && r < rulesModel.getRowCount()-1) { rulesModel.moveDown(r); rulesTable.setRowSelectionInterval(r+1, r+1); }});
        clearBtn.addActionListener(e  -> { if (JOptionPane.showConfirmDialog(this, "¿Eliminar todas las reglas?", "Confirmar", JOptionPane.YES_NO_OPTION) == 0) rulesModel.clearAll(); });
        presetBtn.addActionListener(e -> loadPresets());

        for (JButton b : new JButton[]{addBtn, delBtn, upBtn, downBtn, clearBtn, presetBtn})
            btnRow.add(b);
        sec.add(btnRow);
        sec.add(gap(6));

        // Column legend
        JLabel legend = new JLabel(
            "<html><font color='#666' size='2'>" +
            "<b>Campo</b>: nombre del campo del mensaje (ej: DE2, DE4, MTI, OPERATION_CODE, AMOUNT_BUFFER)<br>" +
            "<b>Operador</b>: =  !=  CONTAINS  STARTS_WITH  ENDS_WITH  ANY<br>" +
            "<b>Acción</b>: APPROVE (usa Cód.Aprobación) · DECLINE (usa Cód.Rechazo) · CUSTOM_RC (usa el RC de la columna)</font></html>");
        legend.setMaximumSize(new Dimension(Integer.MAX_VALUE, 52));
        legend.setBorder(new EmptyBorder(4, 0, 0, 0));
        sec.add(legend);

        return sec;
    }

    private void loadPresets() {
        rulesModel.clearAll();
        // ISO 8583
        rulesModel.add("MTI",            "=",           "0800", "00", "APPROVE",   "Aprobar Sign-On / Echo (0800)");
        rulesModel.add("DE2",            "STARTS_WITH", "4111", "00", "APPROVE",   "Aprobar VISA test 4111...");
        rulesModel.add("DE2",            "STARTS_WITH", "5500", "00", "APPROVE",   "Aprobar MC test 5500...");
        rulesModel.add("DE4",            "=",     "000000099999","51","DECLINE",   "Rechazar monto especial 99999");
        rulesModel.add("DE14",           "=",           "0101", "54", "CUSTOM_RC", "Tarjeta vencida → RC 54");
        // NDC
        rulesModel.add("OPERATION_CODE", "=",           "070",  "000","APPROVE",   "NDC: Aprobar Sign-On");
        rulesModel.add("OPERATION_CODE", "=",           "001",  "000","APPROVE",   "NDC: Aprobar retiro");
        rulesModel.add("OPERATION_CODE", "=",           "005",  "000","APPROVE",   "NDC: Aprobar consulta saldo");
        rulesModel.add("OPERATION_CODE", "=",           "018",  "007","CUSTOM_RC", "NDC: Rechazar cambio PIN → RC 007");
        // Catch-all
        rulesModel.add("MTI",            "ANY",         "",     "00", "APPROVE",   "Aprobar cualquier otro mensaje");
        messageLog.addInfo("★ Reglas de ejemplo cargadas — " + rulesModel.getRowCount() + " reglas");
    }

    private JPanel buildActionButtons() {
        JPanel p = new JPanel(new GridLayout(1, 2, 8, 0));
        p.setOpaque(false);
        p.setMaximumSize(new Dimension(Integer.MAX_VALUE, 42));

        startBtn = new JButton("▶  START SERVER");
        startBtn.setFont(UIConstants.FONT_BUTTON);
        startBtn.setBackground(UIConstants.COLOR_SUCCESS);
        startBtn.setForeground(Color.WHITE);
        startBtn.setFocusPainted(false);
        startBtn.addActionListener(e -> startMirror());

        stopBtn = new JButton("■  STOP");
        stopBtn.setFont(UIConstants.FONT_BUTTON);
        stopBtn.setBackground(UIConstants.COLOR_DANGER);
        stopBtn.setForeground(Color.WHITE);
        stopBtn.setFocusPainted(false);
        stopBtn.setEnabled(false);
        stopBtn.addActionListener(e -> stopMirror());

        p.add(startBtn);
        p.add(stopBtn);
        return p;
    }

    private JPanel buildLogPanel() {
        messageLog = new MessageLogPanel();
        return messageLog;
    }

    private JPanel buildStatusBar() {
        JPanel p = new JPanel(new BorderLayout());
        p.setBackground(UIConstants.COLOR_HEADER_BG);
        p.setBorder(new EmptyBorder(4, 12, 4, 12));
        p.setPreferredSize(new Dimension(0, 26));
        statsLabel = new JLabel("Listo");
        statsLabel.setFont(UIConstants.FONT_SMALL);
        statsLabel.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        p.add(statsLabel, BorderLayout.WEST);
        return p;
    }

    // ══════════════════════════════════════════════════════
    //  Mirror start / stop
    // ══════════════════════════════════════════════════════

    private void startMirror() {
        if (rulesTable != null && rulesTable.isEditing())
            rulesTable.getCellEditor().stopCellEditing();

        int port  = (Integer) portSpinner.getValue();
        var proto = (ConnectionProfile.Protocol)     protocolCombo.getSelectedItem();
        var fmt   = (ConnectionProfile.LengthFormat) lengthFormatCombo.getSelectedItem();
        var mode  = (MirrorAcquirer.ResponseMode)    modeCombo.getSelectedItem();

        mirror = new MirrorAcquirer(port, proto, fmt)
            .setResponseMode(mode)
            .setDeclineRate((Integer) declineRateSpinner.getValue())
            .setSimulatedDelayMs(((Number) delaySpinner.getValue()).longValue())
            .setCustomApproveCode(approveCodeField.getText().trim())
            .setCustomDeclineCode(declineCodeField.getText().trim());

        // Wire custom rules evaluator if selected
        if (mode == MirrorAcquirer.ResponseMode.CUSTOM_RULES) {
            List<RulesModel.Rule> snapshot = rulesModel.snapshot();
            String fallbackRc = defaultRcField.getText().trim();

            if (snapshot.isEmpty()) {
                int opt = JOptionPane.showConfirmDialog(this,
                    "No hay reglas definidas.\n" +
                    "¿Querés cargar las reglas de ejemplo antes de iniciar?",
                    "Custom Rules vacío", JOptionPane.YES_NO_CANCEL_OPTION);
                if (opt == JOptionPane.YES_OPTION) { loadPresets(); snapshot = rulesModel.snapshot(); }
                else if (opt == JOptionPane.CANCEL_OPTION) return;
            }

            final List<RulesModel.Rule> rules = snapshot;
            mirror.setCustomResponseBuilder((tx, raw) ->
                evaluateRules(tx, raw, rules, fallbackRc,
                    proto, approveCodeField.getText().trim(), declineCodeField.getText().trim()));

            messageLog.addInfo("Custom Rules: " + rules.size()
                + " reglas activas | RC fallback = " + fallbackRc);
        }

        mirror.setOnMessageReceived(msg ->
            SwingUtilities.invokeLater(() -> messageLog.addReceived(msg, "Mirror")));
        mirror.setOnEvent(evt ->
            SwingUtilities.invokeLater(() -> messageLog.addInfo("→ " + evt)));

        try {
            mirror.start();
            startBtn.setEnabled(false);
            stopBtn.setEnabled(true);
            lockServerFields(false);
            updateStatus(true);
            messageLog.addInfo("✓ Mirror Acquirer iniciado — puerto "
                + port + " [" + proto + " / " + modeLabel(mode) + "]");
            startStatsTimer();
        } catch (Exception ex) {
            messageLog.addError("No se pudo iniciar: " + ex.getMessage());
        }
    }

    private void stopMirror() {
        if (mirror != null) mirror.stop();
        startBtn.setEnabled(true);
        stopBtn.setEnabled(false);
        lockServerFields(true);
        updateStatus(false);
        if (statsTimer != null) statsTimer.stop();
        messageLog.addInfo("■ Mirror Acquirer detenido");
        statsLabel.setText("Detenido");
    }

    // ══════════════════════════════════════════════════════
    //  Custom Rules evaluator
    // ══════════════════════════════════════════════════════

    /**
     * Evaluates rules top-to-bottom. First match wins.
     * Returns the fully built response string.
     */
    private String evaluateRules(Transaction tx, String rawMessage,
                                  List<RulesModel.Rule> rules, String fallbackRc,
                                  ConnectionProfile.Protocol proto,
                                  String approveCode, String declineCode) {
        for (RulesModel.Rule rule : rules) {
            if (rule.field().isBlank()) continue;

            String fieldValue = tx.getFields().getOrDefault(rule.field(), "");

            boolean matches = switch (rule.operator()) {
                case "="           -> fieldValue.equals(rule.value());
                case "!="          -> !fieldValue.equals(rule.value());
                case "CONTAINS"    -> fieldValue.contains(rule.value());
                case "STARTS_WITH" -> fieldValue.startsWith(rule.value());
                case "ENDS_WITH"   -> fieldValue.endsWith(rule.value());
                case "ANY"         -> true;
                default            -> false;
            };

            if (matches) {
                String rc = switch (rule.action()) {
                    case "APPROVE"   -> approveCode;
                    case "DECLINE"   -> declineCode;
                    case "CUSTOM_RC" -> rule.responseCode();
                    default          -> fallbackRc;
                };
                SwingUtilities.invokeLater(() ->
                    messageLog.addInfo("  ✓ Match: [" + rule.field()
                        + " " + rule.operator() + " '" + rule.value()
                        + "'] → " + rule.action() + " RC=" + rc
                        + "  (" + rule.description() + ")"));
                return buildResponseWithRC(tx, rawMessage, rc, proto);
            }
        }

        // No match — use fallback
        SwingUtilities.invokeLater(() ->
            messageLog.addInfo("  ○ Sin match → RC fallback=" + fallbackRc));
        return buildResponseWithRC(tx, rawMessage, fallbackRc, proto);
    }

    private String buildResponseWithRC(Transaction tx, String rawMessage,
                                        String rc, ConnectionProfile.Protocol proto) {
        try {
            var parser = ParserRegistry.getParser(proto.name());
            Map<String, String> fields = new LinkedHashMap<>(tx.getFields());

            if (proto == ConnectionProfile.Protocol.ISO8583) {
                String mti = tx.getField("MTI");
                if (mti.length() == 4)
                    fields.put("MTI", mti.substring(0, 2) + "1" + mti.charAt(3));
                fields.put("DE39", rc);
                if ("00".equals(rc) || rc.endsWith("00"))
                    fields.put("DE38", String.format("%06d", (int)(Math.random() * 1_000_000)));
            } else {
                // NDC Class 4
                fields.put("MSG_CLASS",     "4");
                fields.put("MSG_SUBCLASS",  "1");
                fields.put("RESPONSE_CODE", rc.length() == 2 ? "0" + rc : rc);
                fields.put("NEXT_STATE",    "000".equals(rc) || "00".equals(rc) ? "960" : "370");
            }

            Transaction resp = new Transaction();
            resp.setProtocol(tx.getProtocol());
            resp.setFields(fields);
            return parser.build(resp);
        } catch (Exception e) {
            log.warn("Mirror: fallback echo — could not build custom response: {}", e.getMessage());
            return rawMessage;
        }
    }

    private static final org.apache.logging.log4j.Logger log =
        org.apache.logging.log4j.LogManager.getLogger(MirrorAcquirerWindow.class);

    // ══════════════════════════════════════════════════════
    //  Mode change handler
    // ══════════════════════════════════════════════════════

    private void onModeChanged() {
        var mode = (MirrorAcquirer.ResponseMode) modeCombo.getSelectedItem();
        declineRateSpinner.setEnabled(mode == MirrorAcquirer.ResponseMode.RANDOM_DECLINE);
        if (customRulesPanel != null) {
            customRulesPanel.setVisible(mode == MirrorAcquirer.ResponseMode.CUSTOM_RULES);
            revalidate(); repaint();
        }
    }

    private String modeLabel(MirrorAcquirer.ResponseMode m) {
        return switch (m) {
            case APPROVE_ALL    -> "APPROVE_ALL — Aprueba siempre";
            case DECLINE_ALL    -> "DECLINE_ALL — Rechaza siempre";
            case RANDOM_DECLINE -> "RANDOM_DECLINE — Rechaza % aleatorio";
            case ECHO           -> "ECHO — Devuelve mensaje igual";
            case CUSTOM_RULES   -> "CUSTOM_RULES — Reglas personalizadas";
        };
    }

    // ══════════════════════════════════════════════════════
    //  Timers / status
    // ══════════════════════════════════════════════════════

    private void startStatsTimer() {
        statsTimer = new Timer(1000, e -> {
            if (mirror != null && mirror.isRunning())
                statsLabel.setText(String.format(
                    "Puerto: %d  |  Clientes: %d  |  Recibidos: %d  |  Respondidos: %d",
                    mirror.getListenPort(), mirror.getActiveClients(),
                    mirror.getTotalReceived(), mirror.getTotalResponded()));
        });
        statsTimer.start();
    }

    private void updateStatus(boolean running) {
        Color c = running ? UIConstants.COLOR_SUCCESS : UIConstants.COLOR_DANGER;
        statusLabel.setText(running ? "  RUNNING  " : "  STOPPED  ");
        statusLabel.setForeground(c);
        statusLabel.setBorder(BorderFactory.createLineBorder(c, 1));
    }

    private void lockServerFields(boolean enabled) {
        portSpinner.setEnabled(enabled);
        protocolCombo.setEnabled(enabled);
        lengthFormatCombo.setEnabled(enabled);
        modeCombo.setEnabled(enabled);
    }

    // ══════════════════════════════════════════════════════
    //  UI helpers
    // ══════════════════════════════════════════════════════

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

    private void addRow(JPanel p, String lbl, JComponent field) {
        JPanel row = new JPanel(new BorderLayout(8, 0));
        row.setOpaque(false);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 28));
        row.setBorder(new EmptyBorder(3, 0, 3, 0));
        JLabel l = new JLabel(lbl);
        l.setFont(UIConstants.FONT_SMALL);
        l.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        l.setPreferredSize(new Dimension(165, 0));
        row.add(l, BorderLayout.WEST);
        row.add(field, BorderLayout.CENTER);
        p.add(row);
    }

    private JButton ruleBtn(String text, Color color) {
        JButton b = new JButton(text);
        b.setFont(UIConstants.FONT_SMALL);
        b.setForeground(color);
        b.setFocusPainted(false);
        b.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createLineBorder(UIConstants.COLOR_BORDER),
            new EmptyBorder(3, 8, 3, 8)));
        return b;
    }

    private static Component gap(int h) {
        return Box.createRigidArea(new Dimension(0, h));
    }

    // ══════════════════════════════════════════════════════
    //  Rules Table Model
    // ══════════════════════════════════════════════════════

    static class RulesModel extends AbstractTableModel {

        record Rule(String field, String operator, String value,
                    String responseCode, String action, String description) {}

        private static final String[] COLS =
            {"Campo", "Operador", "Valor", "RC Respuesta", "Acción", "Descripción"};

        private final List<String[]> rows = new ArrayList<>();

        void addEmptyRule() {
            rows.add(new String[]{"DE39", "=", "", "00", "APPROVE", "Nueva regla"});
            fireTableRowsInserted(rows.size()-1, rows.size()-1);
        }

        void add(String field, String op, String val,
                 String rc, String action, String desc) {
            rows.add(new String[]{field, op, val, rc, action, desc});
            fireTableRowsInserted(rows.size()-1, rows.size()-1);
        }

        void removeRule(int r) {
            rows.remove(r);
            fireTableRowsDeleted(r, r);
        }

        void clearAll() {
            int n = rows.size();
            rows.clear();
            if (n > 0) fireTableRowsDeleted(0, n-1);
        }

        void moveUp(int r) {
            String[] tmp = rows.get(r-1);
            rows.set(r-1, rows.get(r));
            rows.set(r, tmp);
            fireTableRowsUpdated(r-1, r);
        }

        void moveDown(int r) {
            String[] tmp = rows.get(r+1);
            rows.set(r+1, rows.get(r));
            rows.set(r, tmp);
            fireTableRowsUpdated(r, r+1);
        }

        List<Rule> snapshot() {
            List<Rule> out = new ArrayList<>(rows.size());
            for (String[] r : rows)
                out.add(new Rule(r[0], r[1], r[2], r[3], r[4], r[5]));
            return out;
        }

        @Override public int getRowCount()    { return rows.size(); }
        @Override public int getColumnCount() { return COLS.length; }
        @Override public String getColumnName(int c) { return COLS[c]; }
        @Override public boolean isCellEditable(int r, int c) { return true; }

        @Override public Object getValueAt(int r, int c) {
            return (r < rows.size() && c < 6) ? rows.get(r)[c] : "";
        }

        @Override public void setValueAt(Object v, int r, int c) {
            if (r < rows.size() && c < 6) {
                rows.get(r)[c] = v != null ? v.toString() : "";
                fireTableCellUpdated(r, c);
            }
        }
    }
}
