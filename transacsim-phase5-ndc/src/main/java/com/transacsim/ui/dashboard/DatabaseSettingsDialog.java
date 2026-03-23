package com.transacsim.ui.dashboard;

import com.transacsim.config.AppConfig;
import com.transacsim.db.DatabaseManager;
import com.transacsim.ui.UIConstants;
import net.miginfocom.swing.MigLayout;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;

public class DatabaseSettingsDialog extends JDialog {

    private boolean applied = false;
    private JTextField hostField, dbNameField, userField;
    private JPasswordField passwordField;
    private JSpinner portSpinner, poolSpinner;
    private JLabel statusLabel;

    public DatabaseSettingsDialog(Frame parent) {
        super(parent, "Database Settings", true);
        initUI();
        loadCurrentSettings();
        pack();
        setLocationRelativeTo(parent);
    }

    private void initUI() {
        setMinimumSize(new Dimension(420, 380));
        JPanel main = new JPanel(new MigLayout("insets 20, fillx"));

        JLabel title = new JLabel("MySQL Connection Settings");
        title.setFont(UIConstants.FONT_SECTION);
        main.add(title, "wrap, gapbottom 15, span");

        main.add(label("Host:"));
        hostField = new JTextField();
        main.add(hostField, "growx, wrap");

        main.add(label("Port:"));
        portSpinner = new JSpinner(new SpinnerNumberModel(3306, 1, 65535, 1));
        main.add(portSpinner, "width 100, wrap");

        main.add(label("Database:"));
        dbNameField = new JTextField();
        main.add(dbNameField, "growx, wrap");

        main.add(label("User:"));
        userField = new JTextField();
        main.add(userField, "growx, wrap");

        main.add(label("Password:"));
        passwordField = new JPasswordField();
        main.add(passwordField, "growx, wrap");

        main.add(label("Pool Size:"));
        poolSpinner = new JSpinner(new SpinnerNumberModel(10, 1, 100, 1));
        main.add(poolSpinner, "width 80, wrap 20");

        statusLabel = new JLabel(" ");
        statusLabel.setFont(UIConstants.FONT_SMALL);
        main.add(statusLabel, "span, wrap 10");

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));

        JButton testBtn = new JButton("Test Connection");
        testBtn.addActionListener(e -> testConnection());

        JButton applyBtn = new JButton("Apply & Connect");
        applyBtn.setBackground(UIConstants.COLOR_ACCENT);
        applyBtn.addActionListener(e -> applySettings());

        JButton cancelBtn = new JButton("Cancel");
        cancelBtn.addActionListener(e -> dispose());

        buttons.add(cancelBtn);
        buttons.add(testBtn);
        buttons.add(applyBtn);
        main.add(buttons, "span, growx");

        setContentPane(main);
    }

    private void loadCurrentSettings() {
        AppConfig cfg = AppConfig.getInstance();
        hostField.setText(cfg.get("db.host", "localhost"));
        portSpinner.setValue(cfg.getInt("db.port", 3306));
        dbNameField.setText(cfg.get("db.name", "transacsim"));
        userField.setText(cfg.get("db.user", "root"));
        passwordField.setText(cfg.get("db.password", ""));
        poolSpinner.setValue(cfg.getInt("db.pool.size", 10));
    }

    private void testConnection() {
        statusLabel.setText("Testing...");
        statusLabel.setForeground(UIConstants.COLOR_WARNING);

        SwingWorker<Boolean, Void> worker = new SwingWorker<>() {
            protected Boolean doInBackground() {
                return DatabaseManager.getInstance().connect(
                    hostField.getText().trim(),
                    (Integer) portSpinner.getValue(),
                    dbNameField.getText().trim(),
                    userField.getText().trim(),
                    new String(passwordField.getPassword())
                );
            }
            protected void done() {
                try {
                    boolean ok = get();
                    statusLabel.setText(ok ? "✓ Connection successful" : "✗ Connection failed");
                    statusLabel.setForeground(ok ? UIConstants.COLOR_SUCCESS : UIConstants.COLOR_DANGER);
                } catch (Exception e) {
                    statusLabel.setText("✗ Error: " + e.getMessage());
                    statusLabel.setForeground(UIConstants.COLOR_DANGER);
                }
            }
        };
        worker.execute();
    }

    private void applySettings() {
        AppConfig cfg = AppConfig.getInstance();
        cfg.set("db.host", hostField.getText().trim());
        cfg.set("db.port", portSpinner.getValue().toString());
        cfg.set("db.name", dbNameField.getText().trim());
        cfg.set("db.user", userField.getText().trim());
        cfg.set("db.password", new String(passwordField.getPassword()));
        cfg.set("db.pool.size", poolSpinner.getValue().toString());
        cfg.save();
        applied = true;
        testConnection();
        dispose();
    }

    private JLabel label(String text) {
        JLabel lbl = new JLabel(text);
        lbl.setFont(UIConstants.FONT_SMALL);
        return lbl;
    }

    public boolean isApplied() { return applied; }
}
