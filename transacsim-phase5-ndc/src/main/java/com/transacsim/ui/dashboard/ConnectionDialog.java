package com.transacsim.ui.dashboard;

import com.transacsim.model.ConnectionProfile;
import com.transacsim.ui.UIConstants;
import net.miginfocom.swing.MigLayout;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;

/**
 * Dialog for creating a new host connection.
 */
public class ConnectionDialog extends JDialog {

    private ConnectionProfile result;
    private final ConnectionProfile.Mode defaultMode;

    private JTextField nameField;
    private JTextField hostField;
    private JSpinner portSpinner;
    private JComboBox<ConnectionProfile.Mode> modeCombo;
    private JComboBox<ConnectionProfile.Protocol> protocolCombo;
    private JComboBox<ConnectionProfile.LengthFormat> lengthFormatCombo;
    private JSpinner connectTimeoutSpinner;
    private JSpinner readTimeoutSpinner;
    private JCheckBox autoReconnectCheck;
    private JTextArea descriptionArea;

    public ConnectionDialog(Frame parent, ConnectionProfile.Mode defaultMode) {
        super(parent, "New Connection", true);
        this.defaultMode = defaultMode;
        initUI();
        pack();
        setLocationRelativeTo(parent);
    }

    private void initUI() {
        setMinimumSize(new Dimension(480, 550));
        JPanel main = new JPanel(new MigLayout("insets 20, fillx", "[grow]", "[]10[]"));
        main.setBorder(new EmptyBorder(10, 10, 10, 10));

        // Title
        JLabel title = new JLabel("Configure Host Connection");
        title.setFont(UIConstants.FONT_SECTION);
        main.add(title, "wrap, gapbottom 10");

        // Form
        JPanel form = new JPanel(new MigLayout("insets 0, fillx", "[][grow]", "[]8[]"));

        // Name
        form.add(label("Name:"));
        nameField = new JTextField("Connection " + (System.currentTimeMillis() % 1000));
        form.add(nameField, "growx, wrap");

        // Host
        form.add(label("Host:"));
        hostField = new JTextField("localhost");
        form.add(hostField, "growx, wrap");

        // Port
        form.add(label("Port:"));
        portSpinner = new JSpinner(new SpinnerNumberModel(
            defaultMode == ConnectionProfile.Mode.EMITTER ? 6000 : 7000, 1, 65535, 1));
        form.add(portSpinner, "width 100, wrap");

        // Mode
        form.add(label("Mode:"));
        modeCombo = new JComboBox<>(ConnectionProfile.Mode.values());
        modeCombo.setSelectedItem(defaultMode);
        form.add(modeCombo, "growx, wrap");

        // Protocol
        form.add(label("Protocol:"));
        protocolCombo = new JComboBox<>(ConnectionProfile.Protocol.values());
        form.add(protocolCombo, "growx, wrap");

        // Length format
        form.add(label("Length Format:"));
        lengthFormatCombo = new JComboBox<>(ConnectionProfile.LengthFormat.values());
        lengthFormatCombo.setSelectedItem(ConnectionProfile.LengthFormat.ASCII_4);
        form.add(lengthFormatCombo, "growx, wrap");

        // Connect timeout
        form.add(label("Connect Timeout (ms):"));
        connectTimeoutSpinner = new JSpinner(new SpinnerNumberModel(5000, 100, 60000, 500));
        form.add(connectTimeoutSpinner, "width 100, wrap");

        // Read timeout
        form.add(label("Read Timeout (ms):"));
        readTimeoutSpinner = new JSpinner(new SpinnerNumberModel(30000, 1000, 300000, 1000));
        form.add(readTimeoutSpinner, "width 100, wrap");

        // Auto reconnect
        form.add(label("Auto Reconnect:"));
        autoReconnectCheck = new JCheckBox();
        form.add(autoReconnectCheck, "wrap");

        // Description
        form.add(label("Description:"), "aligny top");
        descriptionArea = new JTextArea(3, 20);
        descriptionArea.setLineWrap(true);
        form.add(new JScrollPane(descriptionArea), "growx, wrap");

        main.add(form, "growx, wrap 15");

        // Buttons
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));

        JButton cancelBtn = new JButton("Cancel");
        cancelBtn.addActionListener(e -> dispose());

        JButton connectBtn = new JButton("Connect");
        connectBtn.setBackground(UIConstants.COLOR_ACCENT);
        connectBtn.addActionListener(e -> onConnect());
        getRootPane().setDefaultButton(connectBtn);

        buttons.add(cancelBtn);
        buttons.add(connectBtn);
        main.add(buttons, "growx");

        setContentPane(main);
    }

    private JLabel label(String text) {
        JLabel lbl = new JLabel(text);
        lbl.setFont(UIConstants.FONT_SMALL);
        return lbl;
    }

    private void onConnect() {
        String host = hostField.getText().trim();
        if (host.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Host is required.", "Validation", JOptionPane.WARNING_MESSAGE);
            return;
        }

        result = new ConnectionProfile();
        result.setName(nameField.getText().trim());
        result.setHost(host);
        result.setPort((Integer) portSpinner.getValue());
        result.setMode((ConnectionProfile.Mode) modeCombo.getSelectedItem());
        result.setProtocol((ConnectionProfile.Protocol) protocolCombo.getSelectedItem());
        result.setLengthFormat((ConnectionProfile.LengthFormat) lengthFormatCombo.getSelectedItem());
        result.setConnectTimeoutMs((Integer) connectTimeoutSpinner.getValue());
        result.setReadTimeoutMs((Integer) readTimeoutSpinner.getValue());
        result.setAutoReconnect(autoReconnectCheck.isSelected());
        result.setDescription(descriptionArea.getText().trim());

        dispose();
    }

    public ConnectionProfile getResult() { return result; }
}
