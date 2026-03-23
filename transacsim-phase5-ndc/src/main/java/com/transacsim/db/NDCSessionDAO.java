package com.transacsim.db;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.transacsim.protocol.ndc.NDCSession.NDCTransactionResult;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.sql.*;
import java.time.LocalDateTime;
import java.util.*;

/**
 * DAO for NDC session results.
 * Creates its own table (ndc_sessions) on first use.
 */
public class NDCSessionDAO {

    private static final Logger log = LogManager.getLogger(NDCSessionDAO.class);
    private static final ObjectMapper mapper = new ObjectMapper();
    private static boolean schemaCreated = false;

    public NDCSessionDAO() {
        if (!schemaCreated) createSchema();
    }

    private void createSchema() {
        String ddl = """
            CREATE TABLE IF NOT EXISTS ndc_sessions (
                id                  BIGINT AUTO_INCREMENT PRIMARY KEY,
                terminal_id         VARCHAR(20),
                operation_code      VARCHAR(10),
                operation_name      VARCHAR(100),
                amount              VARCHAR(20),
                track2_data         VARCHAR(80),
                response_code       VARCHAR(10),
                response_description VARCHAR(100),
                auth_code           VARCHAR(20),
                approved            BOOLEAN,
                timed_out           BOOLEAN,
                response_time_ms    BIGINT,
                attempts            INT,
                raw_request         TEXT,
                raw_reply           TEXT,
                request_fields_json TEXT,
                reply_fields_json   TEXT,
                error_message       TEXT,
                executed_at         DATETIME DEFAULT CURRENT_TIMESTAMP,
                INDEX idx_terminal  (terminal_id),
                INDEX idx_approved  (approved),
                INDEX idx_opcode    (operation_code),
                INDEX idx_exec_at   (executed_at)
            )
            """;
        try (Connection conn = DatabaseManager.getInstance().getConnection();
             Statement stmt = conn.createStatement()) {
            stmt.execute(ddl);
            schemaCreated = true;
        } catch (Exception e) {
            log.warn("Could not create ndc_sessions table: {}", e.getMessage());
        }
    }

    /**
     * Save a transaction result to the database.
     */
    public long save(NDCTransactionResult result, String terminalId,
                     String operationCode, String operationName, String amount) {
        String sql = """
            INSERT INTO ndc_sessions
            (terminal_id, operation_code, operation_name, amount, track2_data,
             response_code, response_description, auth_code, approved, timed_out,
             response_time_ms, attempts, raw_request, raw_reply,
             request_fields_json, reply_fields_json, error_message)
            VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
            """;

        try (Connection conn = DatabaseManager.getInstance().getConnection();
             PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {

            ps.setString(1,  terminalId);
            ps.setString(2,  operationCode);
            ps.setString(3,  operationName);
            ps.setString(4,  amount);
            ps.setString(5,  result.request() != null ? result.request().getField("TRACK2_DATA") : "");
            ps.setString(6,  result.responseCode());
            ps.setString(7,  result.responseCodeDescription());
            ps.setString(8,  result.authCode());
            ps.setBoolean(9, result.approved());
            ps.setBoolean(10,result.timedOut());
            ps.setLong(11,   result.responseTimeMs());
            ps.setInt(12,    result.attempts());
            ps.setString(13, result.rawRequest());
            ps.setString(14, result.rawReply());
            ps.setString(15, result.request() != null
                ? mapper.writeValueAsString(result.request().getFields()) : null);
            ps.setString(16, result.reply() != null
                ? mapper.writeValueAsString(result.reply().getFields()) : null);
            ps.setString(17, result.errorMessage());
            ps.executeUpdate();

            ResultSet keys = ps.getGeneratedKeys();
            if (keys.next()) return keys.getLong(1);
        } catch (Exception e) {
            log.error("Could not save NDC session: {}", e.getMessage());
        }
        return -1;
    }

    /**
     * Load NDC sessions with optional filters.
     */
    public List<Map<String, Object>> findAll(String terminalId, String operationCode,
                                              int limit) throws Exception {
        StringBuilder sql = new StringBuilder(
            "SELECT id, terminal_id, operation_code, operation_name, amount, " +
            "response_code, response_description, auth_code, approved, timed_out, " +
            "response_time_ms, attempts, error_message, executed_at " +
            "FROM ndc_sessions WHERE 1=1");
        List<Object> params = new ArrayList<>();

        if (terminalId != null && !terminalId.isBlank()) {
            sql.append(" AND terminal_id = ?"); params.add(terminalId);
        }
        if (operationCode != null && !operationCode.isBlank()) {
            sql.append(" AND operation_code = ?"); params.add(operationCode);
        }
        sql.append(" ORDER BY executed_at DESC LIMIT ?");
        params.add(limit);

        List<Map<String, Object>> rows = new ArrayList<>();
        try (Connection conn = DatabaseManager.getInstance().getConnection();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            for (int i = 0; i < params.size(); i++) ps.setObject(i + 1, params.get(i));
            ResultSet rs = ps.executeQuery();
            ResultSetMetaData meta = rs.getMetaData();
            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                for (int i = 1; i <= meta.getColumnCount(); i++)
                    row.put(meta.getColumnLabel(i), rs.getObject(i));
                rows.add(row);
            }
        }
        return rows;
    }

    /**
     * Summary stats for the NDC dashboard.
     */
    public Map<String, Object> getSummaryStats(String terminalId) throws Exception {
        String sql = """
            SELECT
              COUNT(*) as total,
              SUM(CASE WHEN approved THEN 1 ELSE 0 END) as approved,
              SUM(CASE WHEN NOT approved AND NOT timed_out THEN 1 ELSE 0 END) as declined,
              SUM(CASE WHEN timed_out THEN 1 ELSE 0 END) as timeouts,
              AVG(response_time_ms) as avg_ms,
              MIN(response_time_ms) as min_ms,
              MAX(response_time_ms) as max_ms
            FROM ndc_sessions
            WHERE 1=1
            """ + (terminalId != null && !terminalId.isBlank() ? " AND terminal_id = ?" : "");

        try (Connection conn = DatabaseManager.getInstance().getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            if (terminalId != null && !terminalId.isBlank()) ps.setString(1, terminalId);
            ResultSet rs = ps.executeQuery();
            Map<String, Object> stats = new LinkedHashMap<>();
            if (rs.next()) {
                stats.put("total",    rs.getLong("total"));
                stats.put("approved", rs.getLong("approved"));
                stats.put("declined", rs.getLong("declined"));
                stats.put("timeouts", rs.getLong("timeouts"));
                stats.put("avg_ms",   rs.getDouble("avg_ms"));
                stats.put("min_ms",   rs.getLong("min_ms"));
                stats.put("max_ms",   rs.getLong("max_ms"));
            }
            return stats;
        }
    }

    /**
     * Get raw request/reply for a specific session ID.
     */
    public Optional<Map<String, Object>> findById(long id) throws Exception {
        String sql = "SELECT * FROM ndc_sessions WHERE id = ?";
        try (Connection conn = DatabaseManager.getInstance().getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, id);
            ResultSet rs = ps.executeQuery();
            if (rs.next()) {
                ResultSetMetaData meta = rs.getMetaData();
                Map<String, Object> row = new LinkedHashMap<>();
                for (int i = 1; i <= meta.getColumnCount(); i++)
                    row.put(meta.getColumnLabel(i), rs.getObject(i));
                return Optional.of(row);
            }
        }
        return Optional.empty();
    }
}
