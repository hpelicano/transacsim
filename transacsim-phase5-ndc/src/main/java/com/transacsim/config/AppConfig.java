package com.transacsim.config;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.*;
import java.util.Properties;

public class AppConfig {

    private static final Logger log = LogManager.getLogger(AppConfig.class);
    private static final String CONFIG_FILE = "transacsim.properties";
    private static AppConfig instance;
    private Properties props = new Properties();

    private AppConfig() {}

    public static AppConfig getInstance() {
        if (instance == null) instance = new AppConfig();
        return instance;
    }

    public void load() {
        File file = new File(CONFIG_FILE);
        if (file.exists()) {
            try (FileInputStream fis = new FileInputStream(file)) {
                props.load(fis);
                log.info("Configuration loaded from {}", CONFIG_FILE);
            } catch (IOException e) {
                log.warn("Could not load config, using defaults", e);
            }
        } else {
            setDefaults();
            save();
        }
    }

    private void setDefaults() {
        // Database
        props.setProperty("db.host", "localhost");
        props.setProperty("db.port", "3306");
        props.setProperty("db.name", "transacsim");
        props.setProperty("db.user", "root");
        props.setProperty("db.password", "");
        props.setProperty("db.pool.size", "10");

        // Network defaults
        props.setProperty("net.default.host", "localhost");
        props.setProperty("net.default.port.emitter", "6000");
        props.setProperty("net.default.port.acquirer", "7000");
        props.setProperty("net.timeout.connect", "5000");
        props.setProperty("net.timeout.read", "30000");
        props.setProperty("net.length.header.bytes", "4");
        props.setProperty("net.length.format", "ASCII"); // ASCII or BINARY

        // Stress test defaults
        props.setProperty("stress.default.tps", "100");
        props.setProperty("stress.max.tps", "5000");
        props.setProperty("stress.default.duration.sec", "60");

        // Logging
        props.setProperty("log.dir", "logs");
        props.setProperty("log.validation.file", "logs/validation_failures.log");

        // Export
        props.setProperty("export.dir", "exports");
        props.setProperty("ptlf.path", "");
        props.setProperty("fup.path", "");

        // UI
        props.setProperty("ui.theme", "dark");
        props.setProperty("ui.font.size", "13");
    }

    public void save() {
        try (FileOutputStream fos = new FileOutputStream(CONFIG_FILE)) {
            props.store(fos, "TransacSim Configuration");
        } catch (IOException e) {
            log.error("Could not save configuration", e);
        }
    }

    public String get(String key) {
        return props.getProperty(key, "");
    }

    public String get(String key, String defaultVal) {
        return props.getProperty(key, defaultVal);
    }

    public int getInt(String key, int defaultVal) {
        try { return Integer.parseInt(props.getProperty(key, String.valueOf(defaultVal))); }
        catch (NumberFormatException e) { return defaultVal; }
    }

    public boolean getBoolean(String key, boolean defaultVal) {
        String val = props.getProperty(key);
        return val != null ? Boolean.parseBoolean(val) : defaultVal;
    }

    public void set(String key, String value) {
        props.setProperty(key, value);
    }

    public Properties getAll() { return props; }
}
