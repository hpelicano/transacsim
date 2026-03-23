package com.transacsim.db;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.transacsim.model.Transaction;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.sql.*;
import java.time.LocalDateTime;
import java.util.*;

public class TransactionDAO {

    private static final Logger log = LogManager.getLogger(TransactionDAO.class);
    private static final ObjectMapper mapper = new ObjectMapper();

    public List<Transaction> findAll(String batchName, String protocol) throws Exception {
        StringBuilder sql = new StringBuilder("SELECT * FROM transactions WHERE 1=1");
        List<Object> params = new ArrayList<>();

        if (batchName != null && !batchName.isBlank()) {
            sql.append(" AND batch_name = ?");
            params.add(batchName);
        }
        if (protocol != null && !protocol.isBlank()) {
            sql.append(" AND protocol = ?");
            params.add(protocol);
        }
        sql.append(" ORDER BY batch_order, created_at DESC");

        List<Transaction> list = new ArrayList<>();
        try (Connection conn = DatabaseManager.getInstance().getConnection();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            for (int i = 0; i < params.size(); i++) {
                ps.setObject(i + 1, params.get(i));
            }
            ResultSet rs = ps.executeQuery();
            while (rs.next()) list.add(fromResultSet(rs));
        }
        return list;
    }

    public Optional<Transaction> findById(long id) throws Exception {
        String sql = "SELECT * FROM transactions WHERE id = ?";
        try (Connection conn = DatabaseManager.getInstance().getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, id);
            ResultSet rs = ps.executeQuery();
            if (rs.next()) return Optional.of(fromResultSet(rs));
        }
        return Optional.empty();
    }

    public Transaction save(Transaction tx) throws Exception {
        if (tx.getId() != null) {
            return update(tx);
        } else {
            return insert(tx);
        }
    }

    private Transaction insert(Transaction tx) throws Exception {
        String sql = """
            INSERT INTO transactions (name, description, protocol, message_type, fields_json, raw_payload, batch_name, batch_order)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?)
            """;
        try (Connection conn = DatabaseManager.getInstance().getConnection();
             PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, tx.getName());
            ps.setString(2, tx.getDescription());
            ps.setString(3, tx.getProtocol().name());
            ps.setString(4, tx.getMessageType());
            ps.setString(5, mapper.writeValueAsString(tx.getFields()));
            ps.setString(6, tx.getRawPayload());
            ps.setString(7, tx.getBatchName());
            ps.setInt(8, tx.getBatchOrder());
            ps.executeUpdate();
            ResultSet keys = ps.getGeneratedKeys();
            if (keys.next()) tx.setId(keys.getLong(1));
        }
        log.info("Transaction saved: id={}, name={}", tx.getId(), tx.getName());
        return tx;
    }

    private Transaction update(Transaction tx) throws Exception {
        String sql = """
            UPDATE transactions SET name=?, description=?, protocol=?, message_type=?, fields_json=?,
            raw_payload=?, batch_name=?, batch_order=? WHERE id=?
            """;
        try (Connection conn = DatabaseManager.getInstance().getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, tx.getName());
            ps.setString(2, tx.getDescription());
            ps.setString(3, tx.getProtocol().name());
            ps.setString(4, tx.getMessageType());
            ps.setString(5, mapper.writeValueAsString(tx.getFields()));
            ps.setString(6, tx.getRawPayload());
            ps.setString(7, tx.getBatchName());
            ps.setInt(8, tx.getBatchOrder());
            ps.setLong(9, tx.getId());
            ps.executeUpdate();
        }
        return tx;
    }

    public void delete(long id) throws Exception {
        String sql = "DELETE FROM transactions WHERE id = ?";
        try (Connection conn = DatabaseManager.getInstance().getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, id);
            ps.executeUpdate();
        }
    }

    /**
     * Returns all batch names: union of batch_tags table + distinct batch_name in transactions.
     * This ensures tags created via BatchTagManagerDialog appear even before any tx is assigned.
     */
    public List<String> findAllBatchNames() throws Exception {
        List<String> names = new ArrayList<>();
        // UNION: tags from batch_tags table + orphan batch names still in transactions
        String sql = """
            SELECT name FROM batch_tags
            UNION
            SELECT DISTINCT batch_name FROM transactions
            WHERE batch_name IS NOT NULL
              AND batch_name NOT IN (SELECT name FROM batch_tags)
            ORDER BY name
            """;
        try (Connection conn = DatabaseManager.getInstance().getConnection();
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {
            while (rs.next()) names.add(rs.getString(1));
        }
        // Fallback: if batch_tags table doesn't exist yet, query transactions only
        if (names.isEmpty()) {
            String fallback = "SELECT DISTINCT batch_name FROM transactions WHERE batch_name IS NOT NULL ORDER BY batch_name";
            try (Connection conn = DatabaseManager.getInstance().getConnection();
                 Statement stmt = conn.createStatement();
                 ResultSet rs = stmt.executeQuery(fallback)) {
                while (rs.next()) names.add(rs.getString(1));
            } catch (Exception ignored) {}
        }
        return names;
    }

    public List<Transaction> executeCustomQuery(String sql) throws Exception {
        List<Transaction> list = new ArrayList<>();
        try (Connection conn = DatabaseManager.getInstance().getConnection();
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {
            ResultSetMetaData meta = rs.getMetaData();
            while (rs.next()) {
                // Try to map as transaction, otherwise wrap raw data
                try { list.add(fromResultSet(rs)); }
                catch (Exception e) { /* skip malformed */ }
            }
        }
        return list;
    }

    @SuppressWarnings("unchecked")
    private Transaction fromResultSet(ResultSet rs) throws Exception {
        Transaction tx = new Transaction();
        tx.setId(rs.getLong("id"));
        tx.setName(rs.getString("name"));
        tx.setDescription(rs.getString("description"));

        String protocol = rs.getString("protocol");
        try { tx.setProtocol(Transaction.Protocol.valueOf(protocol)); }
        catch (Exception e) { tx.setProtocol(Transaction.Protocol.ISO8583); }

        tx.setMessageType(rs.getString("message_type"));
        tx.setRawPayload(rs.getString("raw_payload"));
        tx.setBatchName(rs.getString("batch_name"));
        tx.setBatchOrder(rs.getInt("batch_order"));

        String fieldsJson = rs.getString("fields_json");
        if (fieldsJson != null && !fieldsJson.isBlank()) {
            Map<String, String> fields = mapper.readValue(fieldsJson, Map.class);
            tx.setFields(fields);
        }

        Timestamp created = rs.getTimestamp("created_at");
        if (created != null) tx.setCreatedAt(created.toLocalDateTime());

        tx.setSaved(true);
        return tx;
    }
}
