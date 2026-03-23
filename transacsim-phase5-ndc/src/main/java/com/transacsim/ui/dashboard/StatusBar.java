package com.transacsim.ui.dashboard;

import com.transacsim.network.ConnectionManager;
import com.transacsim.ui.UIConstants;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

public class StatusBar extends JPanel {

    private JLabel messageLabel;
    private JLabel timeLabel;
    private JLabel connectionsLabel;
    private Timer clockTimer;

    public StatusBar() {
        initUI();
        startClock();
    }

    private void initUI() {
        setLayout(new BorderLayout());
        setBackground(UIConstants.COLOR_HEADER_BG);
        setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(1, 0, 0, 0, UIConstants.COLOR_BORDER),
            new EmptyBorder(3, 12, 3, 12)
        ));
        setPreferredSize(new Dimension(0, UIConstants.STATUS_BAR_HEIGHT));

        messageLabel = new JLabel("Ready");
        messageLabel.setFont(UIConstants.FONT_SMALL);
        messageLabel.setForeground(UIConstants.COLOR_TEXT_SECONDARY);

        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 15, 0));
        right.setOpaque(false);

        connectionsLabel = new JLabel("Connections: 0");
        connectionsLabel.setFont(UIConstants.FONT_MONO_SMALL);
        connectionsLabel.setForeground(UIConstants.COLOR_TEXT_MUTED);

        timeLabel = new JLabel();
        timeLabel.setFont(UIConstants.FONT_MONO_SMALL);
        timeLabel.setForeground(UIConstants.COLOR_TEXT_MUTED);

        right.add(connectionsLabel);
        right.add(new JLabel("|"));
        right.add(timeLabel);

        add(messageLabel, BorderLayout.WEST);
        add(right, BorderLayout.EAST);
    }

    public void setMessage(String message) {
        SwingUtilities.invokeLater(() -> messageLabel.setText(message));
    }

    private void startClock() {
        DateTimeFormatter fmt = DateTimeFormatter.ofPattern("HH:mm:ss");
        clockTimer = new Timer(1000, e -> {
            timeLabel.setText(LocalTime.now().format(fmt));
            connectionsLabel.setText("Connections: " + ConnectionManager.getInstance().getActiveCount());
        });
        clockTimer.start();
        timeLabel.setText(LocalTime.now().format(fmt));
    }
}
