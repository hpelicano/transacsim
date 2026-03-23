package com.transacsim.db;

import com.transacsim.config.AppConfig;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.sql.*;

public class DatabaseManager {

    private static final Logger log = LogManager.getLogger(DatabaseManager.class);
    private static DatabaseManager instance;
    private HikariDataSource dataSource;
    private boolean connected = false;

    private DatabaseManager() {}

    public static DatabaseManager getInstance() {
        if (instance == null) instance = new DatabaseManager();
        return instance;
    }

    public void initialize() {
        AppConfig cfg = AppConfig.getInstance();
        connect(
            cfg.get("db.host", "localhost"),
            cfg.getInt("db.port", 3306),
            cfg.get("db.name", "transacsim"),
            cfg.get("db.user", "root"),
            cfg.get("db.password", "")
        );
    }

    public boolean connect(String host, int port, String dbName, String user, String password) {
        try {
            if (dataSource != null && !dataSource.isClosed()) {
                dataSource.close();
            }

            HikariConfig config = new HikariConfig();
            config.setJdbcUrl(String.format("jdbc:mysql://%s:%d/%s?createDatabaseIfNotExist=true&useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC", host, port, dbName));
            config.setUsername(user);
            config.setPassword(password);
            config.setMaximumPoolSize(AppConfig.getInstance().getInt("db.pool.size", 10));
            config.setMinimumIdle(2);
            config.setConnectionTimeout(5000);
            config.setIdleTimeout(300000);
            config.setMaxLifetime(600000);
            config.setPoolName("TransacSimPool");
            config.addDataSourceProperty("cachePrepStmts", "true");
            config.addDataSourceProperty("prepStmtCacheSize", "250");
            config.addDataSourceProperty("prepStmtCacheSqlLimit", "2048");

            dataSource = new HikariDataSource(config);

            // Test connection
            try (Connection conn = dataSource.getConnection()) {
                log.info("Database connected: {}:{}/{}", host, port, dbName);
                connected = true;
                createSchema();
                return true;
            }
        } catch (Exception e) {
            log.error("Database connection failed: {}", e.getMessage());
            connected = false;
            return false;
        }
    }

    private void createSchema() throws SQLException {
        String[] ddl = {
            // Transactions table
            """
            CREATE TABLE IF NOT EXISTS transactions (
                id BIGINT AUTO_INCREMENT PRIMARY KEY,
                name VARCHAR(200),
                description TEXT,
                protocol VARCHAR(20) NOT NULL,
                message_type VARCHAR(10),
                fields_json TEXT,
                raw_payload TEXT,
                batch_name VARCHAR(100),
                batch_order INT DEFAULT 0,
                created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
                updated_at DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
                INDEX idx_protocol (protocol),
                INDEX idx_batch (batch_name),
                INDEX idx_message_type (message_type)
            )
            """,
            // Validation cases table
            """
            CREATE TABLE IF NOT EXISTS validation_cases (
                id BIGINT AUTO_INCREMENT PRIMARY KEY,
                name VARCHAR(200) NOT NULL,
                description TEXT,
                transaction_id BIGINT,
                expected_fields_json TEXT,
                last_result VARCHAR(20),
                last_run DATETIME,
                run_count INT DEFAULT 0,
                pass_count INT DEFAULT 0,
                fail_count INT DEFAULT 0,
                created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
                FOREIGN KEY (transaction_id) REFERENCES transactions(id) ON DELETE SET NULL,
                INDEX idx_result (last_result)
            )
            """,
            // Validation runs table
            """
            CREATE TABLE IF NOT EXISTS validation_runs (
                id BIGINT AUTO_INCREMENT PRIMARY KEY,
                case_id BIGINT NOT NULL,
                run_at DATETIME DEFAULT CURRENT_TIMESTAMP,
                result VARCHAR(20),
                response_time_ms BIGINT,
                request_payload TEXT,
                response_payload TEXT,
                failed_fields_json TEXT,
                error_message TEXT,
                FOREIGN KEY (case_id) REFERENCES validation_cases(id) ON DELETE CASCADE
            )
            """,
            // Connection profiles table
            """
            CREATE TABLE IF NOT EXISTS connection_profiles (
                id VARCHAR(36) PRIMARY KEY,
                name VARCHAR(100) NOT NULL,
                host VARCHAR(200) NOT NULL,
                port INT NOT NULL,
                mode VARCHAR(20) NOT NULL,
                protocol VARCHAR(20) NOT NULL,
                length_format VARCHAR(20) DEFAULT 'ASCII_4',
                connect_timeout_ms INT DEFAULT 5000,
                read_timeout_ms INT DEFAULT 30000,
                auto_reconnect BOOLEAN DEFAULT FALSE,
                description TEXT,
                created_at DATETIME DEFAULT CURRENT_TIMESTAMP
            )
            """,
            // Stress test results
            """
            CREATE TABLE IF NOT EXISTS stress_test_results (
                id BIGINT AUTO_INCREMENT PRIMARY KEY,
                test_name VARCHAR(200),
                start_time DATETIME,
                end_time DATETIME,
                target_tps INT,
                actual_tps DOUBLE,
                total_sent BIGINT,
                total_success BIGINT,
                total_error BIGINT,
                total_timeout BIGINT,
                avg_response_ms DOUBLE,
                min_response_ms BIGINT,
                max_response_ms BIGINT,
                p95_response_ms BIGINT,
                p99_response_ms BIGINT,
                connection_profile_id VARCHAR(36)
            )
            """
        };

        try (Connection conn = dataSource.getConnection()) {
            for (String sql : ddl) {
                try (Statement stmt = conn.createStatement()) {
                    stmt.execute(sql);
                }
            }
            log.info("Database schema created/verified");
        }
    }

    public Connection getConnection() throws SQLException {
        if (!connected || dataSource == null) {
            throw new SQLException("Database not connected");
        }
        return dataSource.getConnection();
    }

    public boolean isConnected() {
        if (!connected || dataSource == null) return false;
        try (Connection conn = dataSource.getConnection()) {
            return conn.isValid(2);
        } catch (SQLException e) {
            return false;
        }
    }

    public void disconnect() {
        if (dataSource != null && !dataSource.isClosed()) {
            dataSource.close();
            connected = false;
            log.info("Database disconnected");
        }
    }
}
