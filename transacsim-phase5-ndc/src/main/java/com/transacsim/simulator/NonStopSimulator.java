package com.transacsim.simulator;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.sql.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;

/**
 * NonStop DB Simulator — H2-based embedded SQL server.
 *
 * Emulates the table structures and SQL dialects of:
 *   - HP NonStop SQL/MP  (catalog.schema.table naming)
 *   - HP NonStop SQL/MX  (fully qualified names, ANSI SQL)
 *
 * The simulator starts an H2 TCP server on a configurable port.
 * The External DB module connects to it via standard JDBC exactly
 * as it would connect to a real NonStop host — making it ideal
 * for practicing sync operations without risking production data.
 *
 * Predefined tables:
 *   TRANSACTIONS  — financial authorization records
 *   CARD_TABLE    — card master file (PAN, status, limits)
 *   TERMINAL_TABLE— terminal configuration
 *   AUDIT_LOG     — operation audit trail
 */
public class NonStopSimulator {

    private static final Logger log = LogManager.getLogger(NonStopSimulator.class);

    // ── H2 server state ───────────────────────────────────────
    private org.h2.tools.Server tcpServer;
    private Connection          dbConn;
    private volatile boolean    running = false;

    // ── Config ────────────────────────────────────────────────
    private int     port        = 9092;
    private boolean fileMode    = false;   // false = in-memory, true = file-based
    private String  dataPath    = "simulator/nonstop_sim";  // used only in file mode
    private String  dbName      = "NONSTOP";
    private String  schema      = "NEO";

    // ── Progress callback ─────────────────────────────────────
    private Consumer<String> onLog;

    public NonStopSimulator() {}

    // ── Configuration setters (fluent) ────────────────────────

    public NonStopSimulator port(int p)           { this.port = p;       return this; }
    public NonStopSimulator fileMode(boolean f)   { this.fileMode = f;   return this; }
    public NonStopSimulator dataPath(String p)    { this.dataPath = p;   return this; }
    public NonStopSimulator schema(String s)      { this.schema = s;     return this; }
    public NonStopSimulator onLog(Consumer<String> h) { this.onLog = h;  return this; }

    // ════════════════════════════════════════════════════════
    //  START / STOP
    // ════════════════════════════════════════════════════════

    /**
     * Start the H2 TCP server and initialize all predefined tables.
     * After this call the External DB module can connect via:
     *   jdbc:h2:tcp://localhost:<port>/<dbName>
     */
    public void start() throws Exception {
        if (running) throw new IllegalStateException("Simulator already running");

        // Build H2 database URL
        String dbUrl = fileMode
            ? "jdbc:h2:file:./" + dataPath + "/" + dbName + ";MODE=MySQL;NON_KEYWORDS=VALUE"
            : "jdbc:h2:mem:" + dbName + ";DB_CLOSE_DELAY=-1;MODE=MySQL;NON_KEYWORDS=VALUE";

        log("  Iniciando motor H2 (" + (fileMode ? "modo FILE" : "modo IN-MEMORY") + ")...");

        // Register H2 driver explicitly — required when running from a fat JAR
        // where ServiceLoader may not find it automatically
        try {
            Class.forName("org.h2.Driver");
            log("  Driver H2 registrado correctamente");
        } catch (ClassNotFoundException e) {
            throw new Exception(
                "No se encontró el driver H2.\n" +
                "Verificá que la dependencia h2 esté en el pom.xml y recompilá con: mvn clean package -DskipTests");
        }

        // Open internal connection to create tables
        dbConn = DriverManager.getConnection(dbUrl, "SA", "");
        log("  Motor H2 iniciado");

        // Create schema
        try (Statement st = dbConn.createStatement()) {
            st.execute("CREATE SCHEMA IF NOT EXISTS `" + schema + "`");
        }
        log("  Schema '" + schema + "' creado");

        // Create all predefined tables
        createTransactionsTable();
        createCardTable();
        createTerminalTable();
        createAuditLogTable();

        // Start H2 TCP server.
        // In-memory mode: H2 named in-memory DBs (mem:NONSTOP) are accessible
        // via TCP from the same JVM when -tcpAllowOthers is set.
        // Client connects with: jdbc:h2:tcp://localhost:<port>/NONSTOP
        // File mode: use -baseDir so the server knows where to find the DB file.
        if (fileMode) {
            new java.io.File(dataPath).mkdirs();
            tcpServer = org.h2.tools.Server.createTcpServer(
                "-tcp",
                "-tcpPort", String.valueOf(port),
                "-tcpAllowOthers",
                "-baseDir", "./" + dataPath,
                "-ifNotExists"
            );
        } else {
            tcpServer = org.h2.tools.Server.createTcpServer(
                "-tcp",
                "-tcpPort", String.valueOf(port),
                "-tcpAllowOthers",
                "-ifNotExists"
            );
        }
        tcpServer.start();

        running = true;
        log("✓ NonStop Simulator activo en puerto " + port);
        log("  JDBC URL: " + getJdbcUrl());
        log("  Schema:   " + schema);
        log("  Tablas:   TRANSACTIONS, CARD_TABLE, TERMINAL_TABLE, AUDIT_LOG");
    }

    public void stop() {
        if (!running) return;
        running = false;
        try { if (tcpServer != null) tcpServer.stop(); } catch (Exception ignored) {}
        try { if (dbConn != null && !dbConn.isClosed()) dbConn.close(); } catch (Exception ignored) {}
        log("■ NonStop Simulator detenido");
    }

    // ════════════════════════════════════════════════════════
    //  TABLE CREATION
    // ════════════════════════════════════════════════════════

    private void createTransactionsTable() throws Exception {
        String ddl = "CREATE TABLE IF NOT EXISTS `" + schema + "`.`TRANSACTIONS` ("
            + " TX_ID           BIGINT         NOT NULL AUTO_INCREMENT PRIMARY KEY,"
            + " TX_DATE         VARCHAR(8)     NOT NULL,"
            + " TX_TIME         VARCHAR(6)     NOT NULL,"
            + " PAN             VARCHAR(19)    NOT NULL,"
            + " AMOUNT          DECIMAL(15,2)  NOT NULL DEFAULT 0,"
            + " CURRENCY        VARCHAR(3)     NOT NULL DEFAULT '840',"
            + " STAN            VARCHAR(6)     NOT NULL,"
            + " AUTH_CODE       VARCHAR(6)     NULL,"
            + " RESPONSE_CODE   VARCHAR(3)     NOT NULL DEFAULT '000',"
            + " TERMINAL_ID     VARCHAR(8)     NULL,"
            + " MERCHANT_ID     VARCHAR(15)    NULL,"
            + " CARD_TYPE       VARCHAR(10)    NULL,"
            + " ENTRY_MODE      VARCHAR(3)     NULL,"
            + " PROCESSING_CODE VARCHAR(6)     NOT NULL DEFAULT '000000',"
            + " ACQUIRER_ID     VARCHAR(6)     NULL,"
            + " REVERSAL_FLAG   VARCHAR(1)     DEFAULT 'N',"
            + " CREATED_AT      TIMESTAMP      DEFAULT CURRENT_TIMESTAMP"
            + ")";
        try (Statement st = dbConn.createStatement()) { st.execute(ddl); }
        log("  ✓ Tabla " + schema + ".TRANSACTIONS creada");
    }

    private void createCardTable() throws Exception {
        String ddl = "CREATE TABLE IF NOT EXISTS `" + schema + "`.`CARD_TABLE` ("
            + " CARD_ID         BIGINT         NOT NULL AUTO_INCREMENT PRIMARY KEY,"
            + " PAN             VARCHAR(19)    NOT NULL UNIQUE,"
            + " CARD_STATUS     VARCHAR(2)     NOT NULL DEFAULT 'A',"
            + " EXPIRY_DATE     VARCHAR(4)     NOT NULL,"
            + " CREDIT_LIMIT    DECIMAL(15,2)  NOT NULL DEFAULT 0,"
            + " AVAILABLE_LIMIT DECIMAL(15,2)  NOT NULL DEFAULT 0,"
            + " DAILY_LIMIT     DECIMAL(15,2)  NOT NULL DEFAULT 5000,"
            + " PIN_TRIES       INTEGER        NOT NULL DEFAULT 0,"
            + " CARD_TYPE       VARCHAR(10)    NOT NULL DEFAULT 'DEBIT',"
            + " ISSUER_ID       VARCHAR(6)     NULL,"
            + " CUSTOMER_ID     BIGINT         NULL,"
            + " CREATED_AT      TIMESTAMP      DEFAULT CURRENT_TIMESTAMP"
            + ")";
        try (Statement st = dbConn.createStatement()) { st.execute(ddl); }
        log("  ✓ Tabla " + schema + ".CARD_TABLE creada");
    }

    private void createTerminalTable() throws Exception {
        String ddl = "CREATE TABLE IF NOT EXISTS `" + schema + "`.`TERMINAL_TABLE` ("
            + " TERMINAL_ID     VARCHAR(8)     NOT NULL PRIMARY KEY,"
            + " TERMINAL_TYPE   VARCHAR(10)    NOT NULL DEFAULT 'POS',"
            + " TERMINAL_STATUS VARCHAR(2)     NOT NULL DEFAULT 'A',"
            + " MERCHANT_ID     VARCHAR(15)    NULL,"
            + " MERCHANT_NAME   VARCHAR(40)    NULL,"
            + " CITY            VARCHAR(25)    NULL,"
            + " COUNTRY_CODE    VARCHAR(3)     NOT NULL DEFAULT 'ARG',"
            + " IP_ADDRESS      VARCHAR(15)    NULL,"
            + " ACQUIRER_ID     VARCHAR(6)     NULL,"
            + " INSTALLED_DATE  VARCHAR(8)     NULL,"
            + " LAST_TX_DATE    VARCHAR(8)     NULL,"
            + " LAST_TX_TIME    VARCHAR(6)     NULL,"
            + " CREATED_AT      TIMESTAMP      DEFAULT CURRENT_TIMESTAMP"
            + ")";
        try (Statement st = dbConn.createStatement()) { st.execute(ddl); }
        log("  ✓ Tabla " + schema + ".TERMINAL_TABLE creada");
    }

    private void createAuditLogTable() throws Exception {
        String ddl = "CREATE TABLE IF NOT EXISTS `" + schema + "`.`AUDIT_LOG` ("
            + " LOG_ID          BIGINT         NOT NULL AUTO_INCREMENT PRIMARY KEY,"
            + " LOG_TIMESTAMP   TIMESTAMP      DEFAULT CURRENT_TIMESTAMP,"
            + " OPERATION       VARCHAR(20)    NOT NULL,"
            + " TABLE_NAME      VARCHAR(40)    NULL,"
            + " RECORD_KEY      VARCHAR(50)    NULL,"
            + " USER_ID         VARCHAR(20)    DEFAULT 'SIMULATOR',"
            + " RESULT          VARCHAR(10)    NOT NULL DEFAULT 'SUCCESS',"
            + " DETAILS         VARCHAR(255)   NULL,"
            + " SESSION_ID      VARCHAR(36)    NULL"
            + ")";
        try (Statement st = dbConn.createStatement()) { st.execute(ddl); }
        log("  ✓ Tabla " + schema + ".AUDIT_LOG creada");
    }

    // ════════════════════════════════════════════════════════
    //  DATA GENERATION
    // ════════════════════════════════════════════════════════

    /**
     * Generate realistic test data for a specific table.
     * Returns the number of rows inserted.
     */
    public int generateData(String tableName, int rowCount,
                             DataScenario scenario) throws Exception {
        checkRunning();
        log(String.format("  Generando %d filas en %s.%s (escenario: %s)...",
            rowCount, schema, tableName, scenario));

        return switch (tableName.toUpperCase()) {
            case "TRANSACTIONS"   -> generateTransactions(rowCount, scenario);
            case "CARD_TABLE"     -> generateCards(rowCount, scenario);
            case "TERMINAL_TABLE" -> generateTerminals(rowCount, scenario);
            case "AUDIT_LOG"      -> generateAuditLogs(rowCount, scenario);
            default -> throw new IllegalArgumentException("Tabla desconocida: " + tableName);
        };
    }

    private int generateTransactions(int count, DataScenario scenario) throws Exception {
        String sql = "INSERT INTO `" + schema + "`.`TRANSACTIONS` " +
            "(TX_DATE, TX_TIME, PAN, AMOUNT, CURRENCY, STAN, AUTH_CODE, " +
            "RESPONSE_CODE, TERMINAL_ID, MERCHANT_ID, CARD_TYPE, ENTRY_MODE, " +
            "PROCESSING_CODE, REVERSAL_FLAG) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?)";

        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        int inserted = 0;

        try (PreparedStatement ps = dbConn.prepareStatement(sql)) {
            dbConn.setAutoCommit(false);
            for (int i = 0; i < count; i++) {
                LocalDateTime dt = LocalDateTime.now()
                    .minusDays(rnd.nextInt(0, 90))
                    .minusSeconds(rnd.nextInt(0, 86400));

                String rc = responseCode(scenario, rnd);
                String authCode = "00".equals(rc) || "000".equals(rc)
                    ? String.format("%06d", rnd.nextInt(1, 999999)) : null;

                ps.setString(1, dt.format(DateTimeFormatter.ofPattern("yyyyMMdd")));
                ps.setString(2, dt.format(DateTimeFormatter.ofPattern("HHmmss")));
                ps.setString(3, randomPan(rnd));
                ps.setDouble(4, rnd.nextDouble(100, 500_000) / 100.0);
                ps.setString(5, rnd.nextBoolean() ? "840" : "032");
                ps.setString(6, String.format("%06d", rnd.nextInt(1, 999999)));
                ps.setString(7, authCode);
                ps.setString(8, rc);
                ps.setString(9, String.format("TERM%04d", rnd.nextInt(1, 9999)));
                ps.setString(10, String.format("MERCH%010d", rnd.nextLong(1, 9_999_999_999L)));
                ps.setString(11, rnd.nextBoolean() ? "VISA" : "MASTERCARD");
                ps.setString(12, switch(rnd.nextInt(3)) {
                    case 0 -> "051"; case 1 -> "021"; default -> "071";
                });
                ps.setString(13, rnd.nextBoolean() ? "000000" : "200000");
                ps.setString(14, scenario == DataScenario.REVERSALS ? "Y" : "N");
                ps.addBatch();

                if ((i + 1) % 500 == 0) {
                    ps.executeBatch();
                    dbConn.commit();
                    inserted += 500;
                    log("  Progreso: " + inserted + "/" + count + " filas");
                }
            }
            ps.executeBatch();
            dbConn.commit();
            dbConn.setAutoCommit(true);
            inserted = count;
        }
        auditInsert("TRANSACTIONS", count);
        log("  ✓ " + inserted + " transacciones generadas");
        return inserted;
    }

    private int generateCards(int count, DataScenario scenario) throws Exception {
        String sql = "INSERT INTO `" + schema + "`.`CARD_TABLE` " +
            "(PAN, CARD_STATUS, EXPIRY_DATE, CREDIT_LIMIT, AVAILABLE_LIMIT, " +
            "DAILY_LIMIT, PIN_TRIES, CARD_TYPE, ISSUER_ID) VALUES (?,?,?,?,?,?,?,?,?)";

        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        int inserted = 0;
        Set<String> usedPans = new HashSet<>();

        try (PreparedStatement ps = dbConn.prepareStatement(sql)) {
            dbConn.setAutoCommit(false);
            for (int i = 0; i < count; i++) {
                String pan;
                do { pan = randomPan(rnd); } while (usedPans.contains(pan));
                usedPans.add(pan);

                String status = switch (scenario) {
                    case DECLINED   -> rnd.nextInt(3) == 0 ? "B" : "A"; // B=blocked
                    case MIXED      -> switch (rnd.nextInt(5)) {
                        case 0 -> "B"; case 1 -> "E"; default -> "A"; // E=expired
                    };
                    default -> "A";
                };
                double limit = rnd.nextInt(5, 50) * 1000.0;
                int exp = LocalDate.now().plusMonths(rnd.nextInt(1, 60))
                    .format(DateTimeFormatter.ofPattern("MMyy")).hashCode();

                ps.setString(1, pan);
                ps.setString(2, status);
                ps.setString(3, String.format("%04d", (rnd.nextInt(24) + LocalDate.now().getYear() % 100) * 100
                    + rnd.nextInt(1, 13)));
                ps.setDouble(4, limit);
                ps.setDouble(5, scenario == DataScenario.INSUFFICIENT_FUNDS ? 0 : limit * rnd.nextDouble(0.1, 1.0));
                ps.setDouble(6, 5000.0);
                ps.setInt(7, scenario == DataScenario.PIN_ERRORS ? rnd.nextInt(0, 4) : 0);
                ps.setString(8, rnd.nextBoolean() ? "CREDIT" : "DEBIT");
                ps.setString(9, String.format("%06d", rnd.nextInt(100000, 999999)));
                ps.addBatch();
                if ((i + 1) % 500 == 0) { ps.executeBatch(); dbConn.commit(); inserted += 500; }
            }
            ps.executeBatch();
            dbConn.commit();
            dbConn.setAutoCommit(true);
            inserted = count;
        }
        auditInsert("CARD_TABLE", count);
        log("  ✓ " + inserted + " tarjetas generadas");
        return inserted;
    }

    private int generateTerminals(int count, DataScenario scenario) throws Exception {
        String sql = "INSERT IGNORE INTO `" + schema + "`.`TERMINAL_TABLE` " +
            "(TERMINAL_ID, TERMINAL_TYPE, TERMINAL_STATUS, MERCHANT_ID, MERCHANT_NAME, " +
            "CITY, COUNTRY_CODE, IP_ADDRESS, ACQUIRER_ID, INSTALLED_DATE) VALUES (?,?,?,?,?,?,?,?,?,?)";

        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        String[] cities = {"BUENOS AIRES","CORDOBA","ROSARIO","MENDOZA","TUCUMAN",
                           "MAR DEL PLATA","SALTA","SANTA FE","SAN JUAN","NEUQUEN"};
        String[] types  = {"POS","ATM","KIOSK","ONLINE"};

        try (PreparedStatement ps = dbConn.prepareStatement(sql)) {
            dbConn.setAutoCommit(false);
            for (int i = 0; i < count; i++) {
                ps.setString(1, String.format("T%07d", rnd.nextInt(1, 9_999_999)));
                ps.setString(2, types[rnd.nextInt(types.length)]);
                ps.setString(3, scenario == DataScenario.DECLINED && rnd.nextInt(5) == 0 ? "I" : "A");
                ps.setString(4, String.format("M%014d", rnd.nextLong(1, 99_999_999_999_999L)));
                ps.setString(5, "COMERCIO " + cities[rnd.nextInt(cities.length)]);
                ps.setString(6, cities[rnd.nextInt(cities.length)]);
                ps.setString(7, "ARG");
                ps.setString(8, String.format("192.168.%d.%d", rnd.nextInt(1,255), rnd.nextInt(1,255)));
                ps.setString(9, String.format("%06d", rnd.nextInt(100000, 999999)));
                ps.setString(10, LocalDate.now().minusDays(rnd.nextInt(0, 365 * 3))
                    .format(DateTimeFormatter.ofPattern("yyyyMMdd")));
                ps.addBatch();
                if ((i + 1) % 500 == 0) { ps.executeBatch(); dbConn.commit(); }
            }
            ps.executeBatch();
            dbConn.commit();
            dbConn.setAutoCommit(true);
        }
        auditInsert("TERMINAL_TABLE", count);
        log("  ✓ " + count + " terminales generadas");
        return count;
    }

    private int generateAuditLogs(int count, DataScenario scenario) throws Exception {
        String sql = "INSERT INTO `" + schema + "`.`AUDIT_LOG` " +
            "(OPERATION, TABLE_NAME, RECORD_KEY, USER_ID, RESULT, DETAILS) VALUES (?,?,?,?,?,?)";

        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        String[] ops    = {"SELECT","INSERT","UPDATE","DELETE","CONNECT","SYNC","EXPORT"};
        String[] tables = {"TRANSACTIONS","CARD_TABLE","TERMINAL_TABLE"};
        String[] users  = {"TRANSACSIM","SYNC_USER","ADMIN","BATCH_JOB"};

        try (PreparedStatement ps = dbConn.prepareStatement(sql)) {
            dbConn.setAutoCommit(false);
            for (int i = 0; i < count; i++) {
                String result = scenario == DataScenario.MIXED && rnd.nextInt(5) == 0 ? "FAILED" : "SUCCESS";
                ps.setString(1, ops[rnd.nextInt(ops.length)]);
                ps.setString(2, tables[rnd.nextInt(tables.length)]);
                ps.setString(3, String.valueOf(rnd.nextLong(1, 999_999)));
                ps.setString(4, users[rnd.nextInt(users.length)]);
                ps.setString(5, result);
                ps.setString(6, "FAILED".equals(result) ? "Error: simulated failure" : "OK");
                ps.addBatch();
                if ((i + 1) % 500 == 0) { ps.executeBatch(); dbConn.commit(); }
            }
            ps.executeBatch();
            dbConn.commit();
            dbConn.setAutoCommit(true);
        }
        log("  ✓ " + count + " registros de auditoría generados");
        return count;
    }

    // ════════════════════════════════════════════════════════
    //  SQL CONSOLE
    // ════════════════════════════════════════════════════════

    public List<Map<String, Object>> executeQuery(String sql) throws Exception {
        checkRunning();
        List<Map<String, Object>> rows = new ArrayList<>();
        try (Statement st = dbConn.createStatement();
             ResultSet rs = st.executeQuery(sql)) {
            ResultSetMetaData meta = rs.getMetaData();
            int cols = meta.getColumnCount();
            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                for (int i = 1; i <= cols; i++)
                    row.put(meta.getColumnLabel(i), rs.getObject(i));
                rows.add(row);
            }
        }
        auditOp("SELECT", sql.length() > 60 ? sql.substring(0, 60) + "..." : sql, "SUCCESS");
        return rows;
    }

    public int executeUpdate(String sql) throws Exception {
        checkRunning();
        int affected;
        try (Statement st = dbConn.createStatement()) {
            affected = st.executeUpdate(sql);
        }
        auditOp("UPDATE", sql.length() > 60 ? sql.substring(0, 60) + "..." : sql, "SUCCESS");
        return affected;
    }

    /** Get row counts for all tables. */
    public Map<String, Long> getTableStats() throws Exception {
        checkRunning();
        Map<String, Long> stats = new LinkedHashMap<>();
        for (String table : List.of("TRANSACTIONS", "CARD_TABLE", "TERMINAL_TABLE", "AUDIT_LOG")) {
            try (Statement st = dbConn.createStatement();
                 ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM " + schema + "." + table)) {
                stats.put(table, rs.next() ? rs.getLong(1) : 0L);
            } catch (Exception e) {
                stats.put(table, -1L);
            }
        }
        return stats;
    }

    /** Truncate a specific table. */
    public void truncateTable(String tableName) throws Exception {
        checkRunning();
        try (Statement st = dbConn.createStatement()) {
            st.execute("TRUNCATE TABLE `" + schema + "`.`" + tableName.toUpperCase() + "`");
        }
        auditOp("DELETE", tableName, "SUCCESS");
        log("  ✓ Tabla " + schema + "." + tableName + " vaciada");
    }

    // ════════════════════════════════════════════════════════
    //  HELPERS
    // ════════════════════════════════════════════════════════

    private String randomPan(ThreadLocalRandom rnd) {
        // Luhn-like PAN: prefix 4111 (Visa test) or 5500 (MC test)
        String prefix = rnd.nextBoolean() ? "4111" : "5500";
        StringBuilder pan = new StringBuilder(prefix);
        for (int i = 0; i < 12; i++) pan.append(rnd.nextInt(0, 10));
        return pan.toString();
    }

    private String responseCode(DataScenario scenario, ThreadLocalRandom rnd) {
        return switch (scenario) {
            case APPROVED           -> "000";
            case DECLINED           -> List.of("051","055","057","062","091").get(rnd.nextInt(5));
            case MIXED              -> rnd.nextInt(10) < 8 ? "000"
                : List.of("051","055","057","091").get(rnd.nextInt(4));
            case INSUFFICIENT_FUNDS -> rnd.nextInt(5) == 0 ? "000" : "051";
            case PIN_ERRORS         -> rnd.nextInt(3) == 0 ? "000" : "055";
            case REVERSALS          -> "400";
            case TIMEOUTS           -> "091";
        };
    }

    private void auditInsert(String table, int count) {
        try { auditOp("INSERT", table + " (" + count + " rows)", "SUCCESS"); }
        catch (Exception ignored) {}
    }

    private void auditOp(String op, String detail, String result) throws Exception {
        if (dbConn == null || dbConn.isClosed()) return;
        try (PreparedStatement ps = dbConn.prepareStatement(
            "INSERT INTO `" + schema + "`.`AUDIT_LOG` (OPERATION, TABLE_NAME, RESULT, DETAILS) VALUES (?,?,?,?)")) {
            ps.setString(1, op);
            ps.setString(2, "SIMULATOR");
            ps.setString(3, result);
            ps.setString(4, detail);
            ps.executeUpdate();
        } catch (Exception ignored) {} // don't cascade audit failures
    }

    private void checkRunning() throws Exception {
        if (!running || dbConn == null) throw new Exception("Simulator not running. Start it first.");
    }

    private void log(String msg) {
        log.info(msg);
        if (onLog != null) onLog.accept(msg);
    }

    // ── Public getters ─────────────────────────────────────────

    public boolean isRunning()  { return running; }
    public int     getPort()    { return port; }
    public String  getSchema()  { return schema; }

    public String getJdbcUrl() {
        // In-memory mode: client must use "mem:NONSTOP" path to reach the named in-memory DB
        // File mode: client uses just the DB name, TCP server uses -baseDir to resolve it
        if (fileMode) {
            return "jdbc:h2:tcp://localhost:" + port + "/" + dbName;
        } else {
            return "jdbc:h2:tcp://localhost:" + port + "/mem:" + dbName;
        }
    }

    public String getConnectionInfo() {
        return String.format(
            "Host: localhost  |  Port: %d  |  Driver: org.h2.Driver\n" +
            "URL:  %s\n" +
            "User: SA  |  Password: (vacío)\n" +
            "Schema: %s  |  Dialect: H2 (compatible SQL/MX)",
            port, getJdbcUrl(), schema);
    }

    // ════════════════════════════════════════════════════════
    //  DATA SCENARIO ENUM
    // ════════════════════════════════════════════════════════

    public enum DataScenario {
        APPROVED           ("100% aprobadas",         "Todas las transacciones con RC=000 (aprobado)"),
        DECLINED           ("100% rechazadas",         "Todas con RC de rechazo (051, 055, 057...)"),
        MIXED              ("Mixto (80% aprobadas)",   "80% aprobadas, 20% rechazadas con distintos RC"),
        INSUFFICIENT_FUNDS ("Fondos insuficientes",    "Mayoría RC=051 (insufficient funds)"),
        PIN_ERRORS         ("Errores de PIN",          "Mayoría RC=055 (wrong PIN)"),
        REVERSALS          ("Reversas",                "Transacciones con flag de reversa activo"),
        TIMEOUTS           ("Timeouts",                "Transacciones con RC=091 (issuer inoperative)");

        public final String label;
        public final String description;
        DataScenario(String l, String d) { label = l; description = d; }
        @Override public String toString() { return label; }
    }
}
