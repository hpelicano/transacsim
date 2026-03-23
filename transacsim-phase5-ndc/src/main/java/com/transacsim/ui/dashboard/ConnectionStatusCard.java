package com.transacsim.ui.dashboard;

import com.transacsim.model.ConnectionProfile;
import com.transacsim.network.HostConnection;
import com.transacsim.ui.UIConstants;
import com.transacsim.ui.acquirer.AcquirerWindow;
import com.transacsim.ui.emitter.EmitterWindow;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.util.function.Consumer;

/**
 * Visual card showing the status of a single HostConnection in the dashboard.
 */
public class ConnectionStatusCard extends JPanel {

    private final HostConnection connection;
    private final Consumer<ConnectionStatusCard> onRemove;
    private JLabel statusDot;
    private JLabel statusText;
    private Timer refreshTimer;

    public ConnectionStatusCard(HostConnection connection, Consumer<ConnectionStatusCard> onRemove) {
        this.connection = connection;
        this.onRemove = onRemove;
        initUI();
        startRefreshTimer();
    }

    private void initUI() {
        setLayout(new BorderLayout(10, 0));
        setBackground(UIConstants.COLOR_CARD_BG);
        setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createLineBorder(UIConstants.COLOR_BORDER, 1),
            new EmptyBorder(10, 14, 10, 14)
        ));
        setMaximumSize(new Dimension(Integer.MAX_VALUE, UIConstants.CARD_HEIGHT));
        setPreferredSize(new Dimension(0, UIConstants.CARD_HEIGHT));

        ConnectionProfile p = connection.getProfile();
        Color modeColor = p.getMode() == ConnectionProfile.Mode.EMITTER
            ? UIConstants.COLOR_EMITTER : UIConstants.COLOR_ACQUIRER;

        // Left: mode indicator stripe
        JPanel stripe = new JPanel();
        stripe.setBackground(modeColor);
        stripe.setPreferredSize(new Dimension(4, 0));
        add(stripe, BorderLayout.WEST);

        // Center: info
        JPanel info = new JPanel(new GridLayout(2, 1, 0, 2));
        info.setOpaque(false);

        JPanel topRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        topRow.setOpaque(false);

        statusDot = new JLabel("●");
        statusDot.setFont(new Font("Segoe UI", Font.PLAIN, 10));
        statusDot.setForeground(UIConstants.COLOR_SUCCESS);

        JLabel nameLabel = new JLabel(p.getName());
        nameLabel.setFont(UIConstants.FONT_SECTION);
        nameLabel.setForeground(UIConstants.COLOR_TEXT_PRIMARY);

        JLabel modeLabel = new JLabel("[" + p.getMode() + "]");
        modeLabel.setFont(UIConstants.FONT_SMALL);
        modeLabel.setForeground(modeColor);

        JLabel protoLabel = new JLabel(p.getProtocol().name());
        protoLabel.setFont(UIConstants.FONT_MONO_SMALL);
        protoLabel.setForeground(UIConstants.COLOR_ACCENT);

        topRow.add(statusDot);
        topRow.add(nameLabel);
        topRow.add(modeLabel);
        topRow.add(protoLabel);

        JPanel bottomRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        bottomRow.setOpaque(false);

        JLabel hostLabel = new JLabel(p.getHost() + ":" + p.getPort());
        hostLabel.setFont(UIConstants.FONT_MONO_SMALL);
        hostLabel.setForeground(UIConstants.COLOR_TEXT_SECONDARY);

        statusText = new JLabel("Connected");
        statusText.setFont(UIConstants.FONT_SMALL);
        statusText.setForeground(UIConstants.COLOR_SUCCESS);

        bottomRow.add(hostLabel);
        bottomRow.add(new JLabel("|"));
        bottomRow.add(statusText);

        info.add(topRow);
        info.add(bottomRow);
        add(info, BorderLayout.CENTER);

        // Right: action buttons
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 5, 0));
        buttons.setOpaque(false);

        JButton openBtn = new JButton("Open");
        openBtn.setFont(UIConstants.FONT_SMALL);
        openBtn.setBackground(UIConstants.COLOR_ACCENT);
        openBtn.setForeground(Color.WHITE);
        openBtn.setBorder(new EmptyBorder(4, 10, 4, 10));
        openBtn.setFocusPainted(false);
        openBtn.addActionListener(e -> openWorkspace());

        JButton disconnectBtn = new JButton("×");
        disconnectBtn.setFont(UIConstants.FONT_SMALL);
        disconnectBtn.setForeground(UIConstants.COLOR_DANGER);
        disconnectBtn.setBorder(new EmptyBorder(4, 8, 4, 8));
        disconnectBtn.setFocusPainted(false);
        disconnectBtn.setContentAreaFilled(false);
        disconnectBtn.addActionListener(e -> disconnect());

        buttons.add(openBtn);
        buttons.add(disconnectBtn);
        add(buttons, BorderLayout.EAST);
    }

    private void openWorkspace() {
        ConnectionProfile.Mode mode = connection.getProfile().getMode();
        if (mode == ConnectionProfile.Mode.EMITTER) {
            new EmitterWindow(connection).setVisible(true);
        } else {
            new AcquirerWindow(connection).setVisible(true);
        }
    }

    private void disconnect() {
        int confirm = JOptionPane.showConfirmDialog(this,
            "Disconnect from " + connection.getProfile().getName() + "?",
            "Disconnect", JOptionPane.YES_NO_OPTION);
        if (confirm == JOptionPane.YES_OPTION) {
            if (refreshTimer != null) refreshTimer.stop();
            connection.disconnect();
            onRemove.accept(this);
        }
    }

    public void updateStatus(boolean ok) {
        SwingUtilities.invokeLater(() -> {
            if (ok) {
                statusDot.setForeground(UIConstants.COLOR_SUCCESS);
                statusText.setText("Connected");
                statusText.setForeground(UIConstants.COLOR_SUCCESS);
            } else if (connection.isReconnecting()) {
                statusDot.setForeground(UIConstants.COLOR_WARNING);
                statusText.setText("Reconnecting...");
                statusText.setForeground(UIConstants.COLOR_WARNING);
            } else {
                statusDot.setForeground(UIConstants.COLOR_DANGER);
                statusText.setText("Disconnected");
                statusText.setForeground(UIConstants.COLOR_DANGER);
            }
        });
    }

    private void startRefreshTimer() {
        refreshTimer = new Timer(2000, e -> updateStatus(connection.isConnected()));
        refreshTimer.start();
    }

    public HostConnection getConnection() { return connection; }
}
