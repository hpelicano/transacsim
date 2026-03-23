package com.transacsim.ui.converter;

import com.transacsim.model.ConnectionProfile;
import com.transacsim.ui.UIConstants;
import com.transacsim.util.JsonStreamConverter;
import org.fife.ui.rsyntaxtextarea.RSyntaxTextArea;
import org.fife.ui.rsyntaxtextarea.SyntaxConstants;
import org.fife.ui.rtextarea.RTextScrollPane;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;

/**
 * JSON ↔ Stream Converter Window.
 * Interactive tool to convert between JSON field maps and raw wire protocol streams.
 */
public class ConverterWindow extends JDialog {

    private final JsonStreamConverter converter = new JsonStreamConverter();

    private RSyntaxTextArea jsonArea;
    private RSyntaxTextArea streamArea;
    private JComboBox<String> protocolCombo;
    private JComboBox<ConnectionProfile.LengthFormat> lengthFormatCombo;
    private JLabel statusLabel;

    public ConverterWindow(Frame parent) {
        super(parent, "JSON ↔ Stream Converter", false);
        initUI();
        setSize(1050, 680);
        setMinimumSize(new Dimension(800, 500));
        setLocationRelativeTo(parent);
    }

    private void initUI() {
        setLayout(new BorderLayout());

        // Header
        JPanel header = new JPanel(new BorderLayout());
        header.setBackground(UIConstants.COLOR_HEADER_BG);
        header.setBorder(new EmptyBorder(10, 16, 10, 16));
        JLabel title = new JLabel("⇄  JSON ↔ Stream Converter");
        title.setFont(UIConstants.FONT_TITLE);
        title.setForeground(UIConstants.COLOR_ACCENT);
        header.add(title, BorderLayout.WEST);

        // Controls
        JPanel controls = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        controls.setOpaque(false);
        controls.add(new JLabel("Protocol:") {{ setFont(UIConstants.FONT_SMALL); setForeground(UIConstants.COLOR_TEXT_SECONDARY); }});
        protocolCombo = new JComboBox<>(new String[]{"ISO8583", "SPDH", "HPDH", "PSTM", "STM"});
        controls.add(protocolCombo);
        controls.add(new JLabel("Length:") {{ setFont(UIConstants.FONT_SMALL); setForeground(UIConstants.COLOR_TEXT_SECONDARY); }});
        lengthFormatCombo = new JComboBox<>(ConnectionProfile.LengthFormat.values());
        controls.add(lengthFormatCombo);
        header.add(controls, BorderLayout.EAST);
        add(header, BorderLayout.NORTH);

        // Main: JSON left | Stream right
        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT);
        split.setDividerLocation(480);
        split.setResizeWeight(0.5);
        split.setBorder(null);
        split.setLeftComponent(buildJsonPanel());
        split.setRightComponent(buildStreamPanel());
        add(split, BorderLayout.CENTER);

        // Status
        JPanel statusBar = new JPanel(new BorderLayout());
        statusBar.setBackground(UIConstants.COLOR_HEADER_BG);
        statusBar.setBorder(new EmptyBorder(4, 12, 4, 12));
        statusLabel = new JLabel("Paste JSON or stream and click the convert button");
        statusLabel.setFont(UIConstants.FONT_SMALL);
        statusLabel.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        statusBar.add(statusLabel, BorderLayout.WEST);
        add(statusBar, BorderLayout.SOUTH);

        // Sample JSON
        jsonArea.setText("""
{
  "MTI": "0200",
  "DE2": "4111111111111111",
  "DE3": "000000",
  "DE4": "000000010000",
  "DE7": "1012125600",
  "DE11": "000001",
  "DE12": "125600",
  "DE13": "1012",
  "DE14": "2512",
  "DE18": "5411",
  "DE22": "051",
  "DE25": "00",
  "DE35": "4111111111111111=2512",
  "DE37": "123456789012",
  "DE41": "TERM0001",
  "DE42": "MERCHANT001    ",
  "DE49": "840"
}
""");
    }

    private JPanel buildJsonPanel() {
        JPanel panel = new JPanel(new BorderLayout());
        panel.setBackground(UIConstants.COLOR_PANEL_BG);

        JLabel label = new JLabel("  JSON Fields");
        label.setFont(UIConstants.FONT_SECTION);
        label.setForeground(UIConstants.COLOR_TEXT_PRIMARY);
        label.setOpaque(true);
        label.setBackground(UIConstants.COLOR_HEADER_BG);
        label.setBorder(new EmptyBorder(7, 8, 7, 8));
        panel.add(label, BorderLayout.NORTH);

        jsonArea = new RSyntaxTextArea();
        jsonArea.setSyntaxEditingStyle(SyntaxConstants.SYNTAX_STYLE_JSON);
        jsonArea.setFont(UIConstants.FONT_MONO);
        jsonArea.setBackground(new Color(25, 26, 28));
        jsonArea.setForeground(UIConstants.COLOR_TEXT_PRIMARY);
        jsonArea.setCurrentLineHighlightColor(new Color(35, 36, 40));
        jsonArea.setAntiAliasingEnabled(true);
        panel.add(new RTextScrollPane(jsonArea), BorderLayout.CENTER);

        JButton convertBtn = new JButton("JSON → Stream  ▶");
        convertBtn.setFont(UIConstants.FONT_BUTTON);
        convertBtn.setForeground(Color.WHITE);
        convertBtn.setBackground(UIConstants.COLOR_ACCENT);
        convertBtn.setFocusPainted(false);
        convertBtn.setBorder(new EmptyBorder(8, 16, 8, 16));
        convertBtn.addActionListener(e -> jsonToStream());

        JPanel bottom = new JPanel(new FlowLayout(FlowLayout.CENTER));
        bottom.setBackground(UIConstants.COLOR_HEADER_BG);
        bottom.add(convertBtn);

        JButton validateBtn = new JButton("✓ Validate");
        validateBtn.setFont(UIConstants.FONT_BUTTON);
        validateBtn.setForeground(UIConstants.COLOR_SUCCESS);
        validateBtn.addActionListener(e -> validateJson());
        bottom.add(validateBtn);

        JButton clearBtn = new JButton("Clear");
        clearBtn.setFont(UIConstants.FONT_BUTTON);
        clearBtn.addActionListener(e -> jsonArea.setText(""));
        bottom.add(clearBtn);

        panel.add(bottom, BorderLayout.SOUTH);
        return panel;
    }

    private JPanel buildStreamPanel() {
        JPanel panel = new JPanel(new BorderLayout());
        panel.setBackground(UIConstants.COLOR_PANEL_BG);

        JLabel label = new JLabel("  Raw Stream");
        label.setFont(UIConstants.FONT_SECTION);
        label.setForeground(UIConstants.COLOR_TEXT_PRIMARY);
        label.setOpaque(true);
        label.setBackground(UIConstants.COLOR_HEADER_BG);
        label.setBorder(new EmptyBorder(7, 8, 7, 8));
        panel.add(label, BorderLayout.NORTH);

        streamArea = new RSyntaxTextArea();
        streamArea.setSyntaxEditingStyle(SyntaxConstants.SYNTAX_STYLE_NONE);
        streamArea.setFont(UIConstants.FONT_MONO);
        streamArea.setBackground(new Color(25, 26, 28));
        streamArea.setForeground(UIConstants.COLOR_TEXT_PRIMARY);
        streamArea.setLineWrap(true);
        streamArea.setAntiAliasingEnabled(true);
        panel.add(new RTextScrollPane(streamArea), BorderLayout.CENTER);

        JButton convertBtn = new JButton("◀  Stream → JSON");
        convertBtn.setFont(UIConstants.FONT_BUTTON);
        convertBtn.setForeground(Color.WHITE);
        convertBtn.setBackground(UIConstants.COLOR_EMITTER);
        convertBtn.setFocusPainted(false);
        convertBtn.setBorder(new EmptyBorder(8, 16, 8, 16));
        convertBtn.addActionListener(e -> streamToJson());

        JPanel bottom = new JPanel(new FlowLayout(FlowLayout.CENTER));
        bottom.setBackground(UIConstants.COLOR_HEADER_BG);
        bottom.add(convertBtn);

        JButton copyBtn = new JButton("📋 Copy");
        copyBtn.setFont(UIConstants.FONT_BUTTON);
        copyBtn.addActionListener(e -> {
            streamArea.selectAll();
            streamArea.copy();
            streamArea.setCaretPosition(0);
            setStatus("Copied to clipboard", false);
        });
        bottom.add(copyBtn);

        JButton buildFramedBtn = new JButton("⊕ Build Framed");
        buildFramedBtn.setFont(UIConstants.FONT_BUTTON);
        buildFramedBtn.setForeground(UIConstants.COLOR_WARNING);
        buildFramedBtn.addActionListener(e -> buildFramed());
        bottom.add(buildFramedBtn);

        panel.add(bottom, BorderLayout.SOUTH);
        return panel;
    }

    // ---- Conversion Actions ----

    private void jsonToStream() {
        String json = jsonArea.getText().trim();
        if (json.isEmpty()) { setStatus("Enter JSON fields first", true); return; }
        String protocol = (String) protocolCombo.getSelectedItem();
        try {
            String stream = converter.jsonToStream(json, protocol);
            streamArea.setText(stream);
            setStatus("✓ Converted JSON → Stream | " + protocol + " | " + stream.length() + " chars", false);
        } catch (Exception e) {
            setStatus("✗ Conversion error: " + e.getMessage(), true);
        }
    }

    private void streamToJson() {
        String stream = streamArea.getText().trim();
        if (stream.isEmpty()) { setStatus("Enter raw stream first", true); return; }
        String protocol = (String) protocolCombo.getSelectedItem();
        try {
            String json = converter.streamToJson(stream, protocol);
            jsonArea.setText(converter.prettyPrintJson(json));
            setStatus("✓ Converted Stream → JSON | " + protocol + " | " + json.length() + " chars", false);
        } catch (Exception e) {
            setStatus("✗ Parse error: " + e.getMessage(), true);
        }
    }

    private void validateJson() {
        String json = jsonArea.getText().trim();
        String protocol = (String) protocolCombo.getSelectedItem();
        String error = converter.validateJsonPayload(json, protocol);
        if (error == null) {
            setStatus("✓ Valid " + protocol + " payload", false);
        } else {
            setStatus("✗ " + error, true);
        }
    }

    private void buildFramed() {
        String stream = streamArea.getText().trim();
        if (stream.isEmpty()) { setStatus("No stream to frame", true); return; }
        ConnectionProfile.LengthFormat fmt = (ConnectionProfile.LengthFormat) lengthFormatCombo.getSelectedItem();
        byte[] framed = converter.buildFramedPayload(stream, fmt);

        StringBuilder hex = new StringBuilder();
        for (byte b : framed) hex.append(String.format("%02X", b));
        streamArea.setText("HEX: " + hex + "\n\nSTRING: " + stream);
        setStatus("Framed payload: " + framed.length + " bytes [" + fmt + "]", false);
    }

    private void setStatus(String msg, boolean error) {
        statusLabel.setText(msg);
        statusLabel.setForeground(error ? UIConstants.COLOR_DANGER : UIConstants.COLOR_SUCCESS);
    }
}
