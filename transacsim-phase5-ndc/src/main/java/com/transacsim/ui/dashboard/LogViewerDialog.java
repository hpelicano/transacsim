package com.transacsim.ui.dashboard;

import com.transacsim.config.AppConfig;
import com.transacsim.ui.UIConstants;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.io.*;
import java.nio.file.*;

public class LogViewerDialog extends JDialog {

    private JTextArea logArea;

    public LogViewerDialog(Frame parent) {
        super(parent, "Log Viewer", false);
        initUI();
        setSize(900, 600);
        setLocationRelativeTo(parent);
        loadLogs();
    }

    private void initUI() {
        setLayout(new BorderLayout());

        JPanel header = new JPanel(new BorderLayout());
        header.setBackground(UIConstants.COLOR_HEADER_BG);
        header.setBorder(new EmptyBorder(8, 14, 8, 14));
        JLabel title = new JLabel("Application Logs");
        title.setFont(UIConstants.FONT_SECTION);
        title.setForeground(UIConstants.COLOR_TEXT_PRIMARY);
        header.add(title, BorderLayout.WEST);

        JButton refreshBtn = new JButton("↺ Refresh");
        refreshBtn.addActionListener(e -> loadLogs());
        header.add(refreshBtn, BorderLayout.EAST);
        add(header, BorderLayout.NORTH);

        logArea = new JTextArea();
        logArea.setFont(UIConstants.FONT_MONO_SMALL);
        logArea.setEditable(false);
        logArea.setBackground(new Color(20, 21, 23));
        logArea.setForeground(UIConstants.COLOR_TEXT_PRIMARY);

        JScrollPane scroll = new JScrollPane(logArea);
        scroll.setBorder(null);
        add(scroll, BorderLayout.CENTER);
    }

    private void loadLogs() {
        String logDir = AppConfig.getInstance().get("log.dir", "logs");
        Path logFile = Paths.get(logDir, "transacsim.log");
        if (Files.exists(logFile)) {
            try {
                String content = Files.readString(logFile);
                // Show last 500 lines
                String[] lines = content.split("\n");
                int start = Math.max(0, lines.length - 500);
                StringBuilder sb = new StringBuilder();
                for (int i = start; i < lines.length; i++) sb.append(lines[i]).append("\n");
                logArea.setText(sb.toString());
                logArea.setCaretPosition(logArea.getDocument().getLength());
            } catch (IOException e) {
                logArea.setText("Error reading log file: " + e.getMessage());
            }
        } else {
            logArea.setText("No log file found at: " + logFile.toAbsolutePath() + "\n\nLogs will appear here once the application generates them.");
        }
    }
}
