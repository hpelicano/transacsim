package com.transacsim.db;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.sql.*;
import java.util.*;

/**
 * DAO for the batch_tags table.
 * A batch tag is a named group label (e.g. "stress_iso8583", "regresion_visa")
 * that can be assigned to transactions for grouping purposes.
 *
 * Schema is created automatically on first use.
 */
public class BatchTagDAO {

    private static final Logger log = LogManager.getLogger(BatchTagDAO.class);
    private static boolean schemaReady = false;

    public BatchTagDAO() {
        if (!schemaReady) ensureSchema();
    }

    // ── Schema ────────────────────────────────────────────────

    private void ensureSchema() {
        String ddl = """
            CREATE TABLE IF NOT EXISTS batch_tags (
                id          INT AUTO_INCREMENT PRIMARY KEY,
                name        VARCHAR(100) NOT NULL UNIQUE,
                description VARCHAR(255),
                color       VARCHAR(10)  DEFAULT '#607D8B',
                created_at  DATETIME     DEFAULT CURRENT_TIMESTAMP,
                INDEX idx_name (name)
            )
            """;
        try (Connection conn = DatabaseManager.getInstance().getConnection();
             Statement stmt = conn.createStatement()) {
            stmt.execute(ddl);
            schemaReady = true;

            // Migrate existing batch names from transactions table into batch_tags
            String migrate = """
                INSERT IGNORE INTO batch_tags (name)
                SELECT DISTINCT batch_name
                FROM transactions
                WHERE batch_name IS NOT NULL AND batch_name <> ''
                """;
            stmt.execute(migrate);
            log.info("batch_tags schema ready");
        } catch (Exception e) {
            log.warn("Could not create batch_tags table: {}", e.getMessage());
        }
    }

    // ── CRUD ──────────────────────────────────────────────────

    public List<BatchTag> findAll() throws Exception {
        List<BatchTag> list = new ArrayList<>();
        String sql = "SELECT * FROM batch_tags ORDER BY name";
        try (Connection conn = DatabaseManager.getInstance().getConnection();
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {
            while (rs.next()) list.add(fromRs(rs));
        }
        return list;
    }

    public List<String> findAllNames() throws Exception {
        List<String> names = new ArrayList<>();
        String sql = "SELECT name FROM batch_tags ORDER BY name";
        try (Connection conn = DatabaseManager.getInstance().getConnection();
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {
            while (rs.next()) names.add(rs.getString(1));
        }
        return names;
    }

    public BatchTag insert(String name, String description, String color) throws Exception {
        String sql = "INSERT INTO batch_tags (name, description, color) VALUES (?, ?, ?)";
        try (Connection conn = DatabaseManager.getInstance().getConnection();
             PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, name.trim());
            ps.setString(2, description != null ? description.trim() : null);
            ps.setString(3, color != null ? color : "#607D8B");
            ps.executeUpdate();
            ResultSet keys = ps.getGeneratedKeys();
            if (keys.next()) {
                return new BatchTag(keys.getInt(1), name.trim(), description, color);
            }
        }
        throw new Exception("Insert failed — no generated key");
    }

    public void update(int id, String name, String description, String color) throws Exception {
        String sql = "UPDATE batch_tags SET name=?, description=?, color=? WHERE id=?";
        try (Connection conn = DatabaseManager.getInstance().getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, name.trim());
            ps.setString(2, description != null ? description.trim() : null);
            ps.setString(3, color != null ? color : "#607D8B");
            ps.setInt(4, id);
            ps.executeUpdate();
        }
        // Also rename any transactions that had the old name
        // (caller is responsible for passing old name if needed)
    }

    public void renameBatch(String oldName, String newName) throws Exception {
        String sql = "UPDATE transactions SET batch_name=? WHERE batch_name=?";
        try (Connection conn = DatabaseManager.getInstance().getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, newName);
            ps.setString(2, oldName);
            ps.executeUpdate();
        }
    }

    public void delete(int id, String name) throws Exception {
        // Remove from batch_tags
        String sql = "DELETE FROM batch_tags WHERE id=?";
        try (Connection conn = DatabaseManager.getInstance().getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, id);
            ps.executeUpdate();
        }
        // Optionally nullify transactions that used this batch
        // (not deleting the transactions themselves — only the tag association)
        String clear = "UPDATE transactions SET batch_name=NULL WHERE batch_name=?";
        try (Connection conn = DatabaseManager.getInstance().getConnection();
             PreparedStatement ps = conn.prepareStatement(clear)) {
            ps.setString(1, name);
            ps.executeUpdate();
        }
    }

    public boolean exists(String name) throws Exception {
        String sql = "SELECT COUNT(*) FROM batch_tags WHERE name=?";
        try (Connection conn = DatabaseManager.getInstance().getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, name);
            ResultSet rs = ps.executeQuery();
            return rs.next() && rs.getInt(1) > 0;
        }
    }

    private BatchTag fromRs(ResultSet rs) throws SQLException {
        return new BatchTag(
            rs.getInt("id"),
            rs.getString("name"),
            rs.getString("description"),
            rs.getString("color")
        );
    }

    // ── Record ────────────────────────────────────────────────

    public record BatchTag(int id, String name, String description, String color) {
        @Override public String toString() { return name; }
    }
}
