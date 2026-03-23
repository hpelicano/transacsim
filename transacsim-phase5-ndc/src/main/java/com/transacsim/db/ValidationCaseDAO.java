package com.transacsim.db;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.transacsim.model.ValidationCase;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.sql.*;
import java.time.LocalDateTime;
import java.util.*;

public class ValidationCaseDAO {

    private static final Logger log = LogManager.getLogger(ValidationCaseDAO.class);
    private static final ObjectMapper mapper = new ObjectMapper();

    public List<ValidationCase> findAll() throws Exception {
        List<ValidationCase> list = new ArrayList<>();
        String sql = "SELECT * FROM validation_cases ORDER BY created_at DESC";
        try (Connection conn = DatabaseManager.getInstance().getConnection();
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {
            while (rs.next()) list.add(fromResultSet(rs));
        }
        return list;
    }

    public Optional<ValidationCase> findById(long id) throws Exception {
        String sql = "SELECT * FROM validation_cases WHERE id = ?";
        try (Connection conn = DatabaseManager.getInstance().getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, id);
            ResultSet rs = ps.executeQuery();
            if (rs.next()) return Optional.of(fromResultSet(rs));
        }
        return Optional.empty();
    }

    public ValidationCase save(ValidationCase vc) throws Exception {
        return vc.getId() != null ? update(vc) : insert(vc);
    }

    private ValidationCase insert(ValidationCase vc) throws Exception {
        String sql = """
            INSERT INTO validation_cases (name, description, transaction_id, expected_fields_json,
            last_result, last_run, run_count, pass_count, fail_count)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
            """;
        try (Connection conn = DatabaseManager.getInstance().getConnection();
             PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, vc.getName());
            ps.setString(2, vc.getDescription());
            ps.setObject(3, vc.getTransactionId());
            ps.setString(4, mapper.writeValueAsString(vc.getExpectedFields()));
            ps.setString(5, vc.getLastResult().name());
            ps.setObject(6, vc.getLastRun() != null ? Timestamp.valueOf(vc.getLastRun()) : null);
            ps.setInt(7, vc.getRunCount());
            ps.setInt(8, vc.getPassCount());
            ps.setInt(9, vc.getFailCount());
            ps.executeUpdate();
            ResultSet keys = ps.getGeneratedKeys();
            if (keys.next()) vc.setId(keys.getLong(1));
        }
        return vc;
    }

    private ValidationCase update(ValidationCase vc) throws Exception {
        String sql = """
            UPDATE validation_cases SET name=?, description=?, transaction_id=?, expected_fields_json=?,
            last_result=?, last_run=?, run_count=?, pass_count=?, fail_count=? WHERE id=?
            """;
        try (Connection conn = DatabaseManager.getInstance().getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, vc.getName());
            ps.setString(2, vc.getDescription());
            ps.setObject(3, vc.getTransactionId());
            ps.setString(4, mapper.writeValueAsString(vc.getExpectedFields()));
            ps.setString(5, vc.getLastResult().name());
            ps.setObject(6, vc.getLastRun() != null ? Timestamp.valueOf(vc.getLastRun()) : null);
            ps.setInt(7, vc.getRunCount());
            ps.setInt(8, vc.getPassCount());
            ps.setInt(9, vc.getFailCount());
            ps.setLong(10, vc.getId());
            ps.executeUpdate();
        }
        return vc;
    }

    public void delete(long id) throws Exception {
        String sql = "DELETE FROM validation_cases WHERE id = ?";
        try (Connection conn = DatabaseManager.getInstance().getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, id);
            ps.executeUpdate();
        }
    }

    /**
     * Save the result of a single validation run.
     */
    public void saveRunResult(long caseId, ValidationCase.Result result, long responseTimeMs,
                              String requestPayload, String responsePayload,
                              List<?> failedFields, String errorMessage) throws Exception {
        String sql = """
            INSERT INTO validation_runs (case_id, result, response_time_ms, request_payload,
            response_payload, failed_fields_json, error_message)
            VALUES (?, ?, ?, ?, ?, ?, ?)
            """;
        try (Connection conn = DatabaseManager.getInstance().getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, caseId);
            ps.setString(2, result.name());
            ps.setLong(3, responseTimeMs);
            ps.setString(4, requestPayload);
            ps.setString(5, responsePayload);
            ps.setString(6, failedFields != null ? mapper.writeValueAsString(failedFields) : null);
            ps.setString(7, errorMessage);
            ps.executeUpdate();
        }
    }

    /**
     * Load recent run history for a case.
     */
    public List<Map<String, Object>> findRunHistory(long caseId, int limit) throws Exception {
        String sql = "SELECT * FROM validation_runs WHERE case_id = ? ORDER BY run_at DESC LIMIT ?";
        List<Map<String, Object>> runs = new ArrayList<>();
        try (Connection conn = DatabaseManager.getInstance().getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, caseId);
            ps.setInt(2, limit);
            ResultSet rs = ps.executeQuery();
            ResultSetMetaData meta = rs.getMetaData();
            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                for (int i = 1; i <= meta.getColumnCount(); i++) {
                    row.put(meta.getColumnName(i), rs.getObject(i));
                }
                runs.add(row);
            }
        }
        return runs;
    }

    @SuppressWarnings("unchecked")
    private ValidationCase fromResultSet(ResultSet rs) throws Exception {
        ValidationCase vc = new ValidationCase();
        vc.setId(rs.getLong("id"));
        vc.setName(rs.getString("name"));
        vc.setDescription(rs.getString("description"));
        Object txId = rs.getObject("transaction_id");
        if (txId != null) vc.setTransactionId(((Number) txId).longValue());

        String json = rs.getString("expected_fields_json");
        if (json != null && !json.isBlank()) {
            vc.setExpectedFields(mapper.readValue(json, new TypeReference<Map<String, String>>() {}));
        }

        String result = rs.getString("last_result");
        if (result != null) {
            try { vc.setLastResult(ValidationCase.Result.valueOf(result)); }
            catch (Exception e) { vc.setLastResult(ValidationCase.Result.PENDING); }
        }

        Timestamp lastRun = rs.getTimestamp("last_run");
        if (lastRun != null) vc.setLastRun(lastRun.toLocalDateTime());

        vc.setRunCount(rs.getInt("run_count"));
        vc.setPassCount(rs.getInt("pass_count"));
        vc.setFailCount(rs.getInt("fail_count"));

        Timestamp created = rs.getTimestamp("created_at");
        if (created != null) vc.setCreatedAt(created.toLocalDateTime());

        return vc;
    }
}
