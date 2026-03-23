package com.transacsim.ui.api;

import com.transacsim.api.RestAPIServer;
import com.transacsim.ui.UIConstants;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;

/**
 * REST API Server management window.
 */
public class APIServerWindow extends JDialog {

    private RestAPIServer server;
    private JSpinner portSpinner;
    private JButton startBtn, stopBtn;
    private JLabel statusLabel;
    private JTextArea endpointsArea;

    public APIServerWindow(Frame parent) {
        super(parent, "REST API Server", false);
        initUI();
        setSize(580, 560);
        setLocationRelativeTo(parent);
    }

    private void initUI() {
        setLayout(new BorderLayout());

        JPanel header = new JPanel(new BorderLayout());
        header.setBackground(UIConstants.COLOR_HEADER_BG);
        header.setBorder(new EmptyBorder(10, 14, 10, 14));
        JLabel title = new JLabel("🌐  REST API Server");
        title.setFont(UIConstants.FONT_TITLE);
        title.setForeground(UIConstants.COLOR_ACCENT);
        header.add(title, BorderLayout.WEST);
        add(header, BorderLayout.NORTH);

        JPanel content = new JPanel();
        content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
        content.setBorder(new EmptyBorder(16, 16, 16, 16));
        content.setBackground(UIConstants.COLOR_PANEL_BG);

        // Port config
        JPanel portRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        portRow.setOpaque(false);
        portRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 36));
        JLabel portLabel = new JLabel("Listen Port:");
        portLabel.setFont(UIConstants.FONT_SMALL);
        portLabel.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        portSpinner = new JSpinner(new SpinnerNumberModel(8080, 1024, 65535, 1));
        portSpinner.setPreferredSize(new Dimension(80, 28));
        portRow.add(portLabel);
        portRow.add(portSpinner);
        content.add(portRow);
        content.add(Box.createRigidArea(new Dimension(0, 10)));

        // Buttons
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        buttons.setOpaque(false);
        buttons.setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));

        startBtn = new JButton("▶  Start API Server");
        startBtn.setFont(UIConstants.FONT_BUTTON);
        startBtn.setBackground(UIConstants.COLOR_SUCCESS);
        startBtn.setForeground(Color.WHITE);
        startBtn.setFocusPainted(false);
        startBtn.addActionListener(e -> startServer());

        stopBtn = new JButton("■  Stop");
        stopBtn.setFont(UIConstants.FONT_BUTTON);
        stopBtn.setBackground(UIConstants.COLOR_DANGER);
        stopBtn.setForeground(Color.WHITE);
        stopBtn.setEnabled(false);
        stopBtn.setFocusPainted(false);
        stopBtn.addActionListener(e -> stopServer());

        statusLabel = new JLabel("  STOPPED  ");
        statusLabel.setFont(UIConstants.FONT_MONO_SMALL);
        statusLabel.setForeground(UIConstants.COLOR_DANGER);
        statusLabel.setBorder(BorderFactory.createLineBorder(UIConstants.COLOR_DANGER, 1));

        buttons.add(startBtn);
        buttons.add(stopBtn);
        buttons.add(statusLabel);
        content.add(buttons);
        content.add(Box.createRigidArea(new Dimension(0, 16)));

        // Endpoints documentation
        JLabel epLabel = new JLabel("Available Endpoints:");
        epLabel.setFont(UIConstants.FONT_SECTION);
        epLabel.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        epLabel.setMaximumSize(new Dimension(Integer.MAX_VALUE, 24));
        content.add(epLabel);
        content.add(Box.createRigidArea(new Dimension(0, 6)));

        endpointsArea = new JTextArea("""
GET  /api/status                   Server status & active connections
GET  /api/connections              List all active host connections
GET  /api/transactions             List all transaction templates
GET  /api/transactions/{id}        Get transaction by ID

POST /api/send                     Send a transaction to host
     Body: { "connectionId": "...", "transactionId": 1 }
     Body: { "payload": "0200...", "protocol": "ISO8583" }
     Body: { "fields": {"MTI":"0200", "DE2":"4111..."}, "protocol": "ISO8583" }

POST /api/parse                    Parse raw message to fields
     Body: { "message": "0200...", "protocol": "ISO8583" }

POST /api/convert/json-to-stream   Convert JSON fields to raw stream
     Body: { "fields": {...}, "protocol": "ISO8583" }

POST /api/convert/stream-to-json   Convert raw stream to JSON
     Body: { "stream": "0200...", "protocol": "ISO8583" }

Example (curl):
  curl -X POST http://localhost:8080/api/parse \\
    -H "Content-Type: application/json" \\
    -d '{"message":"02007238...","protocol":"ISO8583"}'
""");
        endpointsArea.setFont(UIConstants.FONT_MONO_SMALL);
        endpointsArea.setEditable(false);
        endpointsArea.setBackground(new Color(22, 23, 25));
        endpointsArea.setForeground(UIConstants.COLOR_TEXT_PRIMARY);
        endpointsArea.setBorder(new EmptyBorder(8, 8, 8, 8));

        JScrollPane scroll = new JScrollPane(endpointsArea);
        scroll.setBorder(BorderFactory.createLineBorder(UIConstants.COLOR_BORDER));
        content.add(scroll);

        add(new JScrollPane(content), BorderLayout.CENTER);
    }

    private void startServer() {
        int port = (Integer) portSpinner.getValue();
        server = new RestAPIServer(port);
        try {
            server.start();
            startBtn.setEnabled(false);
            stopBtn.setEnabled(true);
            portSpinner.setEnabled(false);
            statusLabel.setText("  RUNNING :" + port + "  ");
            statusLabel.setForeground(UIConstants.COLOR_SUCCESS);
            statusLabel.setBorder(BorderFactory.createLineBorder(UIConstants.COLOR_SUCCESS, 1));
        } catch (Exception e) {
            JOptionPane.showMessageDialog(this, "Could not start server: " + e.getMessage(),
                "Error", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void stopServer() {
        if (server != null) server.stop();
        startBtn.setEnabled(true);
        stopBtn.setEnabled(false);
        portSpinner.setEnabled(true);
        statusLabel.setText("  STOPPED  ");
        statusLabel.setForeground(UIConstants.COLOR_DANGER);
        statusLabel.setBorder(BorderFactory.createLineBorder(UIConstants.COLOR_DANGER, 1));
    }

    @Override
    public void dispose() {
        if (server != null && server.isRunning()) server.stop();
        super.dispose();
    }
}
