package com.transacsim.ui.dashboard;

import com.transacsim.config.AppConfig;
import com.transacsim.ui.UIConstants;
import net.miginfocom.swing.MigLayout;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;

public class SettingsDialog extends JDialog {

    public SettingsDialog(Frame parent) {
        super(parent, "Settings", true);
        initUI();
        pack();
        setLocationRelativeTo(parent);
    }

    private void initUI() {
        setMinimumSize(new Dimension(460, 400));
        JPanel main = new JPanel(new MigLayout("insets 20, fillx"));

        JLabel title = new JLabel("Application Settings");
        title.setFont(UIConstants.FONT_SECTION);
        main.add(title, "wrap, gapbottom 15, span");

        AppConfig cfg = AppConfig.getInstance();

        // Network defaults
        main.add(new JLabel("Default Host:"), "");
        JTextField defaultHost = new JTextField(cfg.get("net.default.host", "localhost"));
        main.add(defaultHost, "growx, wrap");

        main.add(new JLabel("Default Emitter Port:"), "");
        JTextField emitterPort = new JTextField(cfg.get("net.default.port.emitter", "6000"));
        main.add(emitterPort, "growx, wrap");

        main.add(new JLabel("Default Acquirer Port:"), "");
        JTextField acquirerPort = new JTextField(cfg.get("net.default.port.acquirer", "7000"));
        main.add(acquirerPort, "growx, wrap");

        main.add(new JLabel("Length Header Format:"), "");
        JComboBox<String> lengthFmt = new JComboBox<>(new String[]{"ASCII_4", "ASCII_2", "BINARY_2", "BINARY_4", "NONE"});
        lengthFmt.setSelectedItem(cfg.get("net.length.format", "ASCII_4"));
        main.add(lengthFmt, "growx, wrap");

        // Stress test
        main.add(new JLabel("Default TPS:"), "");
        JSpinner defaultTps = new JSpinner(new SpinnerNumberModel(cfg.getInt("stress.default.tps", 100), 1, 5000, 10));
        main.add(defaultTps, "wrap");

        main.add(new JLabel("Log Directory:"), "");
        JTextField logDir = new JTextField(cfg.get("log.dir", "logs"));
        main.add(logDir, "growx, wrap");

        main.add(new JLabel("Export Directory:"), "");
        JTextField exportDir = new JTextField(cfg.get("export.dir", "exports"));
        main.add(exportDir, "growx, wrap");

        main.add(new JLabel("PTLF File Path:"), "");
        JTextField ptlfPath = new JTextField(cfg.get("ptlf.path", ""));
        main.add(ptlfPath, "growx, wrap");

        // Buttons
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        JButton cancelBtn = new JButton("Cancel");
        cancelBtn.addActionListener(e -> dispose());

        JButton saveBtn = new JButton("Save");
        saveBtn.setBackground(UIConstants.COLOR_ACCENT);
        saveBtn.addActionListener(e -> {
            cfg.set("net.default.host", defaultHost.getText());
            cfg.set("net.default.port.emitter", emitterPort.getText());
            cfg.set("net.default.port.acquirer", acquirerPort.getText());
            cfg.set("net.length.format", (String) lengthFmt.getSelectedItem());
            cfg.set("stress.default.tps", defaultTps.getValue().toString());
            cfg.set("log.dir", logDir.getText());
            cfg.set("export.dir", exportDir.getText());
            cfg.set("ptlf.path", ptlfPath.getText());
            cfg.save();
            dispose();
        });

        buttons.add(cancelBtn);
        buttons.add(saveBtn);
        main.add(buttons, "span, growx");

        setContentPane(main);
    }
}
