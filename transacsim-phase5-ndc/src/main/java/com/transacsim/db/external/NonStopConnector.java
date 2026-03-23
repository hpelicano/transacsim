package com.transacsim.db.external;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.sql.*;
import java.util.*;

/**
 * HP NonStop SQL/MP External Database Connector.
 *
 * Connects to an HP NonStop (Tandem) host database via:
 * 1. JDBC Type 4 driver (NonStop JDBC or Trafodion JDBC)
 * 2. ODBC bridge via IP/port (NonStop ODBC Gateway)
 * 3. Generic JDBC fallback (for SQL/MX compatibility)
 *
 * HP NonStop JDBC URL formats:
 *   jdbc:t4jdbc://<host>:<port>/;serverDataSource=<DSN>;schema=<SCHEMA>
 *   jdbc:hpt4jdbc://<host>:<port>/
 *   jdbc:trafodion://<host>:<port>/;catalog=<CAT>;schema=<SCHEMA>
 *
 * The connector supports custom SQL queries with parameterized execution,
 * result set streaming, and schema exploration for NonStop catalog structures.
 */
public class NonStopConnector {

    private static final Logger log = LogManager.getLogger(NonStopConnector.class);

    public enum DriverType {
        NONSTOP_T4JDBC    ("HP NonStop T4JDBC",       "com.tandem.t4jdbc.SQLMXDriver"),
        TRAFODION         ("Apache Trafodion",         "org.trafodion.jdbc.t4.T4Driver"),
        NONSTOP_ODBC_BRIDGE("NonStop ODBC Bridge",    "sun.jdbc.odbc.JdbcOdbcDriver"),
        GENERIC_JDBC      ("Generic JDBC",             ""),
        DIRECT_SOCKET     ("Direct TCP/IP (raw)",      ""); // for raw socket protocol

        public final String displayName;
        public final String driverClass;

        DriverType(String displayName, String driverClass) {
            this.displayName = displayName;
            this.driverClass = driverClass;
        }
    }

    private final ExternalDbProfile profile;
    private HikariDataSource dataSource;
    private boolean connected = false;

    public NonStopConnector(ExternalDbProfile profile) {
        this.profile = profile;
    }

    /**
     * Connect to the HP NonStop host.
     */
    public boolean connect() throws Exception {
        log.info("Connecting: type={} url={}",
            profile.getDriverType(),
            profile.getCustomJdbcUrl() != null ? profile.getCustomJdbcUrl() : "(built)");

        String url = buildJdbcUrl();
        boolean isH2 = url.startsWith("jdbc:h2:");

        log.info("Final JDBC URL: {}", url);

        // ── H2 path (NonStop Simulator) ──────────────────────
        if (isH2) {
            try {
                Class.forName("org.h2.Driver");
                log.info("H2 driver loaded OK");
            } catch (ClassNotFoundException e) {
                throw new Exception("Driver H2 no encontrado. Verificá que h2 esté en pom.xml y recompilá.");
            }

            // For H2 use plain DriverManager — HikariCP adds unnecessary complexity
            // and conflicts with H2's TCP server authentication
            try {
                String user     = profile.getUsername() != null ? profile.getUsername() : "SA";
                String password = profile.getPassword() != null ? profile.getPassword() : "";

                // Build a simple single connection to test
                Connection testConn = DriverManager.getConnection(url, user, password);

                // If schema is specified, set it
                String schema = profile.getSchema();
                if (schema != null && !schema.isBlank()) {
                    try { testConn.setSchema(schema); }
                    catch (Exception ignored) {
                        try (Statement st = testConn.createStatement()) {
                            st.execute("SET SCHEMA " + schema);
                        } catch (Exception ignored2) {}
                    }
                }

                DatabaseMetaData meta = testConn.getMetaData();
                log.info("H2 connected — {} {} | Schema: {}", meta.getDatabaseProductName(),
                    meta.getDatabaseProductVersion(), schema);
                testConn.close();

                // Now build HikariCP pool with minimal config
                HikariConfig cfg = new HikariConfig();
                cfg.setDriverClassName("org.h2.Driver");
                cfg.setJdbcUrl(url);
                cfg.setUsername(user);
                cfg.setPassword(password);
                cfg.setMaximumPoolSize(Math.min(profile.getPoolSize(), 5));
                cfg.setMinimumIdle(1);
                cfg.setConnectionTimeout(profile.getConnectTimeoutMs());
                cfg.setIdleTimeout(300_000);
                cfg.setMaxLifetime(600_000);
                cfg.setPoolName("H2Sim-Pool");
                // Do NOT set connectionTestQuery — conflicts with driverClassName in H2
                if (schema != null && !schema.isBlank()) {
                    cfg.setConnectionInitSql("SET SCHEMA " + schema);
                }

                dataSource = new HikariDataSource(cfg);
                connected  = true;
                return true;

            } catch (Exception e) {
                connected = false;
                if (dataSource != null) { dataSource.close(); dataSource = null; }
                throw new Exception("H2 Simulator connection failed: " + e.getMessage()
                    + "\n\nVerificá que:\n"
                    + "  1. El simulador esté activo (pestaña 🧪 Simulator)\n"
                    + "  2. El puerto sea correcto (" + profile.getPort() + ")\n"
                    + "  3. El URL sea: jdbc:h2:tcp://localhost:" + profile.getPort() + "/NONSTOP", e);
            }
        }

        // ── NonStop / other JDBC path ─────────────────────────
        if (!profile.getDriverType().driverClass.isBlank()) {
            try {
                Class.forName(profile.getDriverType().driverClass);
                log.info("Driver loaded: {}", profile.getDriverType().driverClass);
            } catch (ClassNotFoundException e) {
                log.warn("Driver not found: {}", profile.getDriverType().driverClass);
            }
        }

        HikariConfig config = new HikariConfig();
        config.setJdbcUrl(url);
        if (!profile.getDriverType().driverClass.isBlank()) {
            try { config.setDriverClassName(profile.getDriverType().driverClass); }
            catch (Exception ignored) {}
        }
        config.setUsername(profile.getUsername());
        config.setPassword(profile.getPassword());
        config.setMaximumPoolSize(profile.getPoolSize());
        config.setMinimumIdle(1);
        config.setConnectionTimeout(profile.getConnectTimeoutMs());
        config.setIdleTimeout(300_000);
        config.setMaxLifetime(600_000);
        config.setPoolName("NonStopPool-" + profile.getName());

        String testQ = profile.getTestQuery();
        if (testQ != null && !testQ.isBlank()) config.setConnectionTestQuery(testQ);

        // NonStop-specific extra properties
        Properties props = new Properties();
        if (profile.getCatalog() != null && !profile.getCatalog().isBlank())
            props.setProperty("catalog", profile.getCatalog());
        if (profile.getServerDataSource() != null && !profile.getServerDataSource().isBlank())
            props.setProperty("serverDataSource", profile.getServerDataSource());
        if (profile.getSchema() != null && !profile.getSchema().isBlank()) {
            props.setProperty("schema", profile.getSchema());
            try { config.setSchema(profile.getSchema()); } catch (Exception ignored) {}
        }
        props.setProperty("sessionName", "TransacSim");
        props.setProperty("language", "English");
        config.setDataSourceProperties(props);

        try {
            dataSource = new HikariDataSource(config);
            try (Connection conn = dataSource.getConnection()) {
                DatabaseMetaData meta = conn.getMetaData();
                log.info("Connected — {} {} | Driver: {}",
                    meta.getDatabaseProductName(), meta.getDatabaseProductVersion(),
                    meta.getDriverName());
                connected = true;
                return true;
            }
        } catch (Exception e) {
            connected = false;
            if (dataSource != null) { dataSource.close(); dataSource = null; }
            throw new Exception("Connection failed: " + e.getMessage(), e);
        }
    }

    private String buildJdbcUrl() {
        String host = profile.getHost();
        int port = profile.getPort();
        String catalog = profile.getCatalog() != null ? profile.getCatalog() : "";
        String schema = profile.getSchema() != null ? profile.getSchema() : "";
        String dsn = profile.getServerDataSource() != null ? profile.getServerDataSource() : "";

        return switch (profile.getDriverType()) {
            case NONSTOP_T4JDBC ->
                String.format("jdbc:t4jdbc://%s:%d/;serverDataSource=%s;schema=%s", host, port, dsn, schema);
            case TRAFODION ->
                String.format("jdbc:trafodion://%s:%d/;catalog=%s;schema=%s", host, port, catalog, schema);
            case NONSTOP_ODBC_BRIDGE ->
                String.format("jdbc:odbc://DSN=%s;HOST=%s;PORT=%d", dsn, host, port);
            case GENERIC_JDBC ->
                profile.getCustomJdbcUrl() != null && !profile.getCustomJdbcUrl().isBlank()
                    ? profile.getCustomJdbcUrl()
                    : String.format("jdbc:generic://%s:%d/%s", host, port, catalog);
            default ->
                String.format("jdbc:t4jdbc://%s:%d/", host, port);
        };
    }

    /**
     * Execute a custom SQL query and return results as a list of maps.
     * Each map is a row: column_name -> value.
     */
    public List<Map<String, Object>> executeQuery(String sql) throws Exception {
        return executeQuery(sql, List.of(), 5000);
    }

    public List<Map<String, Object>> executeQuery(String sql, List<Object> params, int maxRows) throws Exception {
        checkConnected();
        List<Map<String, Object>> results = new ArrayList<>();

        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {

            ps.setMaxRows(maxRows);
            ps.setQueryTimeout(profile.getQueryTimeoutSec());

            for (int i = 0; i < params.size(); i++) {
                ps.setObject(i + 1, params.get(i));
            }

            log.debug("NonStop SQL: {}", sql.substring(0, Math.min(200, sql.length())));

            try (ResultSet rs = ps.executeQuery()) {
                ResultSetMetaData meta = rs.getMetaData();
                int colCount = meta.getColumnCount();

                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    for (int i = 1; i <= colCount; i++) {
                        row.put(meta.getColumnLabel(i), rs.getObject(i));
                    }
                    results.add(row);
                }
            }
        }

        log.info("NonStop query returned {} rows", results.size());
        return results;
    }

    /**
     * Execute a SQL query that returns a single scalar value.
     */
    public Object executeScalar(String sql) throws Exception {
        List<Map<String, Object>> results = executeQuery(sql, List.of(), 1);
        if (results.isEmpty()) return null;
        return results.get(0).values().iterator().next();
    }

    /**
     * Execute DML (INSERT/UPDATE/DELETE) and return affected rows.
     */
    public int executeUpdate(String sql, List<Object> params) throws Exception {
        checkConnected();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            for (int i = 0; i < params.size(); i++) ps.setObject(i + 1, params.get(i));
            return ps.executeUpdate();
        }
    }

    /**
     * List tables/views in the current catalog/schema.
     */
    public List<String> listTables() throws Exception {
        checkConnected();
        List<String> tables = new ArrayList<>();
        try (Connection conn = dataSource.getConnection()) {
            DatabaseMetaData meta = conn.getMetaData();
            String schema = profile.getSchema();
            String catalog = profile.getCatalog();
            try (ResultSet rs = meta.getTables(catalog, schema, "%",
                new String[]{"TABLE", "VIEW", "ALIAS"})) {
                while (rs.next()) {
                    tables.add(rs.getString("TABLE_NAME"));
                }
            }
        }
        return tables;
    }

    /**
     * Describe a table: column name, type, nullable.
     */
    public List<Map<String, String>> describeTable(String tableName) throws Exception {
        checkConnected();
        List<Map<String, String>> columns = new ArrayList<>();
        try (Connection conn = dataSource.getConnection()) {
            DatabaseMetaData meta = conn.getMetaData();
            try (ResultSet rs = meta.getColumns(profile.getCatalog(), profile.getSchema(), tableName, "%")) {
                while (rs.next()) {
                    Map<String, String> col = new LinkedHashMap<>();
                    col.put("name",     rs.getString("COLUMN_NAME"));
                    col.put("type",     rs.getString("TYPE_NAME"));
                    col.put("size",     rs.getString("COLUMN_SIZE"));
                    col.put("nullable", "YES".equals(rs.getString("IS_NULLABLE")) ? "YES" : "NO");
                    col.put("default",  rs.getString("COLUMN_DEF"));
                    columns.add(col);
                }
            }
        }
        return columns;
    }

    /**
     * Test connectivity with the configured test query.
     */
    public boolean testConnection() {
        if (!connected || dataSource == null) return false;
        try (Connection conn = dataSource.getConnection()) {
            conn.isValid(5);
            return true;
        } catch (Exception e) {
            log.warn("NonStop connection test failed: {}", e.getMessage());
            return false;
        }
    }

    /**
     * Get the column names of a result set for a SQL query (without fetching data).
     */
    public List<String> getColumnNames(String sql) throws Exception {
        checkConnected();
        String limitedSql = sql.trim().endsWith(";") ? sql.trim().substring(0, sql.trim().length() - 1) : sql.trim();
        // Add LIMIT/FIRST clause to avoid fetching all rows
        limitedSql += " FOR READ ONLY";

        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(limitedSql)) {
            ps.setMaxRows(0);
            ResultSetMetaData meta = ps.getMetaData();
            List<String> cols = new ArrayList<>();
            for (int i = 1; i <= meta.getColumnCount(); i++) cols.add(meta.getColumnLabel(i));
            return cols;
        } catch (Exception e) {
            // Fallback: execute and get meta from first row
            List<Map<String, Object>> rows = executeQuery(sql, List.of(), 1);
            return rows.isEmpty() ? List.of() : new ArrayList<>(rows.get(0).keySet());
        }
    }

    public void disconnect() {
        if (dataSource != null && !dataSource.isClosed()) {
            dataSource.close();
            connected = false;
            log.info("NonStop disconnected: {}", profile.getName());
        }
    }

    public boolean isConnected() {
        if (!connected || dataSource == null) return false;
        try (Connection c = dataSource.getConnection()) { return c.isValid(2); }
        catch (Exception e) { return false; }
    }

    private void checkConnected() throws Exception {
        if (!connected || dataSource == null)
            throw new Exception("Not connected to NonStop. Connect first.");
    }

    public ExternalDbProfile getProfile() { return profile; }
}
