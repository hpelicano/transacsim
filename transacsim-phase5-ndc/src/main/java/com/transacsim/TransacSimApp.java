package com.transacsim;

import com.formdev.flatlaf.intellijthemes.FlatOneDarkIJTheme;
import com.transacsim.config.AppConfig;
import com.transacsim.db.DatabaseManager;
import com.transacsim.ui.dashboard.MainDashboard;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import javax.swing.*;
import java.awt.*;

/**
 * TransacSim - Professional Transaction Simulator
 * Supports ISO8583, SPDH, HPDH, PSTM, STM protocols
 * Modes: Emitter & Acquirer
 */
public class TransacSimApp {

    private static final Logger log = LogManager.getLogger(TransacSimApp.class);

    public static void main(String[] args) {
        log.info("Starting TransacSim v1.0.0");

        // Set FlatLaf One Dark theme
        try {
            FlatOneDarkIJTheme.setup();
            UIManager.put("defaultFont", new Font("JetBrains Mono", Font.PLAIN, 13));
        } catch (Exception e) {
            log.warn("Could not set theme, using system default", e);
        }

        // System properties for better rendering
        System.setProperty("awt.useSystemAAFontSettings", "on");
        System.setProperty("swing.aatext", "true");

        SwingUtilities.invokeLater(() -> {
            try {
                // Initialize configuration
                AppConfig.getInstance().load();

                // Initialize database
                DatabaseManager.getInstance().initialize();

                // Launch main dashboard
                MainDashboard dashboard = new MainDashboard();
                dashboard.setVisible(true);

                log.info("TransacSim started successfully");
            } catch (Exception e) {
                log.error("Fatal error starting TransacSim", e);
                JOptionPane.showMessageDialog(null,
                    "Error starting TransacSim:\n" + e.getMessage(),
                    "Startup Error", JOptionPane.ERROR_MESSAGE);
                System.exit(1);
            }
        });
    }
}
