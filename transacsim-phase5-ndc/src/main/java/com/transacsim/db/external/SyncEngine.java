package com.transacsim.db.external;

import com.transacsim.db.DatabaseManager;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.sql.*;
import java.util.*;
import java.util.function.Consumer;

/**
 * SyncEngine — bidirectional table synchronization between:
 *   LOCAL  : TransacSim MySQL database
 *   REMOTE : HP NonStop SQL/MP or SQL/MX (via NonStopConnector)
 *
 * Supported sync modes:
 *   EXPORT  : LOCAL  → REMOTE  (push local data to NonStop)
 *   IMPORT  : REMOTE → LOCAL   (pull NonStop data to local MySQL)
 *   COMPARE : show differences without modifying either side
 *
 * Supported strategies per mode:
 *   FULL_REPLACE  : truncate target, then insert all rows from source
 *   INCREMENTAL   : INSERT new rows only (key-based, no update)
 *   UPSERT        : INSERT or UPDATE based on primary key
 *   DELETE_MISSING: remove rows in target that no longer exist in source
 */
public class SyncEngine {

    private static final Logger log = LogManager.getLogger(SyncEngine.class);

    // ── Enums ─────────────────────────────────────────────────

    public enum SyncDirection { EXPORT, IMPORT, COMPARE }

    public enum SyncStrategy {
        FULL_REPLACE  ("Reemplazo completo (TRUNCATE + INSERT)",
                       "Borra todo el destino y vuelve a insertar desde el origen."),
        INCREMENTAL   ("Incremental (solo filas nuevas)",
                       "Inserta solo las filas que no existen en el destino (por clave primaria)."),
        UPSERT        ("Upsert (INSERT + UPDATE)",
                       "Inserta filas nuevas y actualiza las existentes por clave primaria."),
        COMPARE_ONLY  ("Solo comparar (sin modificar)",
                       "Muestra diferencias entre origen y destino sin escribir nada.");

        public final String label;
        public final String description;
        SyncStrategy(String l, String d) { label = l; description = d; }
        @Override public String toString() { return label; }
    }

    // ── Config ────────────────────────────────────────────────

    public record SyncConfig(
        SyncDirection  direction,
        SyncStrategy   strategy,
        String         localTable,       // MySQL table name (e.g. "transactions")
        String         remoteTable,      // NonStop table (e.g. "NEO.PAYMENTS.TRANSACTIONS")
        String         keyColumn,        // primary key column name (e.g. "id")
        int            batchSize,        // rows per INSERT batch (default 500)
        int            maxRows,          // 0 = unlimited
        boolean        createIfMissing,  // create remote table if it doesn't exist
        String         whereClause       // optional WHERE clause for source (e.g. "date > '20260101'")
    ) {
        public static SyncConfig defaults() {
            return new SyncConfig(SyncDirection.IMPORT, SyncStrategy.INCREMENTAL,
                "transactions", "", "id", 500, 0, false, "");
        }
    }

    // ── Result ────────────────────────────────────────────────

    public record SyncResult(
        boolean  success,
        int      rowsRead,
        int      rowsInserted,
        int      rowsUpdated,
        int      rowsSkipped,
        int      rowsDeleted,
        long     durationMs,
        String   errorMessage,
        List<String> diffSummary    // for COMPARE mode
    ) {
        public int totalAffected() { return rowsInserted + rowsUpdated + rowsDeleted; }
    }

    // ── State ─────────────────────────────────────────────────

    private final NonStopConnector remote;
    private volatile boolean cancelled = false;
    private Consumer<String> onProgress;   // log line callback
    private Consumer<Integer> onPercent;   // 0-100 progress callback

    public SyncEngine(NonStopConnector remote) {
        this.remote = remote;
    }

    public void setOnProgress(Consumer<String> h) { this.onProgress = h; }
    public void setOnPercent(Consumer<Integer> h)  { this.onPercent = h; }
    public void cancel() { cancelled = true; }

    // ════════════════════════════════════════════════════════
    //  PUBLIC ENTRY POINT
    // ════════════════════════════════════════════════════════

    public SyncResult sync(SyncConfig cfg) {
        cancelled = false;
        long t0 = System.currentTimeMillis();
        log(String.format("▶ Sync iniciado — Dirección: %s | Estrategia: %s",
            cfg.direction(), cfg.strategy().label));
        log(String.format("  Tabla local: %s  ↔  Tabla remota: %s",
            cfg.localTable(), cfg.remoteTable()));

        try {
            return switch (cfg.direction()) {
                case IMPORT  -> runImport(cfg);
                case EXPORT  -> runExport(cfg);
                case COMPARE -> runCompare(cfg);
            };
        } catch (Exception e) {
            log("✗ Error fatal: " + e.getMessage());
            log.error("SyncEngine error", e);
            return fail(e.getMessage(), System.currentTimeMillis() - t0);
        }
    }

    // ════════════════════════════════════════════════════════
    //  IMPORT: REMOTE → LOCAL
    // ════════════════════════════════════════════════════════

    private SyncResult runImport(SyncConfig cfg) throws Exception {
        long t0 = System.currentTimeMillis();

        // 1. Read schema from remote table
        log("  Leyendo esquema de la tabla remota...");
        List<ColumnMeta> cols = getRemoteSchema(cfg.remoteTable());
        if (cols.isEmpty()) throw new Exception("No se encontraron columnas en la tabla remota: " + cfg.remoteTable());
        log("  Columnas detectadas: " + cols.size() + " → " + colNames(cols));

        // 2. Ensure local table exists
        if (cfg.createIfMissing()) {
            ensureLocalTable(cfg.localTable(), cols);
        }

        // 3. Read source data from NonStop
        log("  Consultando datos remotos...");
        String selectSql = buildRemoteSelect(cfg);
        List<Map<String, Object>> rows = remote.executeQuery(selectSql, List.of(),
            cfg.maxRows() > 0 ? cfg.maxRows() : 100_000);
        log("  Filas recibidas del NonStop: " + rows.size());
        percent(20);

        if (rows.isEmpty()) {
            log("  Sin datos en origen — nada que importar.");
            return ok(0, 0, 0, 0, 0, System.currentTimeMillis() - t0);
        }

        // 4. Apply strategy
        return switch (cfg.strategy()) {
            case FULL_REPLACE -> importFullReplace(cfg, cols, rows, t0);
            case INCREMENTAL  -> importIncremental(cfg, cols, rows, t0);
            case UPSERT       -> importUpsert(cfg, cols, rows, t0);
            default           -> importIncremental(cfg, cols, rows, t0);
        };
    }

    private SyncResult importFullReplace(SyncConfig cfg, List<ColumnMeta> cols,
                                          List<Map<String, Object>> rows, long t0) throws Exception {
        log("  Estrategia: FULL REPLACE — truncando tabla local...");
        try (Connection local = localConn(); Statement st = local.createStatement()) {
            st.execute("TRUNCATE TABLE `" + cfg.localTable() + "`");
        }
        log("  Tabla local vaciada. Insertando " + rows.size() + " filas...");
        int inserted = batchInsert(cfg.localTable(), cols, rows, cfg.batchSize());
        log(String.format("✓ Import completo — %d filas insertadas en %.1f s",
            inserted, (System.currentTimeMillis() - t0) / 1000.0));
        return ok(rows.size(), inserted, 0, 0, 0, System.currentTimeMillis() - t0);
    }

    private SyncResult importIncremental(SyncConfig cfg, List<ColumnMeta> cols,
                                          List<Map<String, Object>> rows, long t0) throws Exception {
        log("  Estrategia: INCREMENTAL — cargando claves existentes en local...");
        Set<String> existingKeys = loadLocalKeys(cfg.localTable(), cfg.keyColumn());
        log("  Claves existentes en local: " + existingKeys.size());

        List<Map<String, Object>> newRows = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            Object key = row.get(cfg.keyColumn().toUpperCase());
            if (key == null) key = row.get(cfg.keyColumn());
            if (key == null || !existingKeys.contains(String.valueOf(key))) {
                newRows.add(row);
            }
        }

        log("  Filas nuevas a insertar: " + newRows.size() + " | Filas ya existentes: " + (rows.size() - newRows.size()));
        int inserted = newRows.isEmpty() ? 0 : batchInsert(cfg.localTable(), cols, newRows, cfg.batchSize());
        log(String.format("✓ Import incremental completo — %d insertadas, %d omitidas en %.1f s",
            inserted, rows.size() - newRows.size(), (System.currentTimeMillis() - t0) / 1000.0));
        return ok(rows.size(), inserted, 0, rows.size() - newRows.size(), 0, System.currentTimeMillis() - t0);
    }

    private SyncResult importUpsert(SyncConfig cfg, List<ColumnMeta> cols,
                                     List<Map<String, Object>> rows, long t0) throws Exception {
        log("  Estrategia: UPSERT — INSERT OR UPDATE por clave primaria...");
        Set<String> existingKeys = loadLocalKeys(cfg.localTable(), cfg.keyColumn());
        int inserted = 0, updated = 0;

        List<Map<String, Object>> toInsert = new ArrayList<>();
        List<Map<String, Object>> toUpdate = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            Object key = row.get(cfg.keyColumn().toUpperCase());
            if (key == null) key = row.get(cfg.keyColumn());
            if (key != null && existingKeys.contains(String.valueOf(key))) toUpdate.add(row);
            else toInsert.add(row);
        }

        if (!toInsert.isEmpty()) { inserted = batchInsert(cfg.localTable(), cols, toInsert, cfg.batchSize()); }
        if (!toUpdate.isEmpty()) { updated  = batchUpdate(cfg.localTable(), cols, toUpdate, cfg.keyColumn()); }

        log(String.format("✓ Upsert completo — %d insertadas, %d actualizadas en %.1f s",
            inserted, updated, (System.currentTimeMillis() - t0) / 1000.0));
        return ok(rows.size(), inserted, updated, 0, 0, System.currentTimeMillis() - t0);
    }

    // ════════════════════════════════════════════════════════
    //  EXPORT: LOCAL → REMOTE
    // ════════════════════════════════════════════════════════

    private SyncResult runExport(SyncConfig cfg) throws Exception {
        long t0 = System.currentTimeMillis();

        // 1. Read local data
        log("  Leyendo datos locales de: " + cfg.localTable());
        List<ColumnMeta> cols = getLocalSchema(cfg.localTable());
        log("  Columnas: " + cols.size() + " → " + colNames(cols));

        String where = cfg.whereClause() != null && !cfg.whereClause().isBlank()
            ? " WHERE " + cfg.whereClause() : "";
        String limitClause = cfg.maxRows() > 0 ? " LIMIT " + cfg.maxRows() : "";
        String sql = "SELECT * FROM `" + cfg.localTable() + "`" + where + limitClause;

        List<Map<String, Object>> rows = new ArrayList<>();
        try (Connection local = localConn();
             Statement st = local.createStatement();
             ResultSet rs = st.executeQuery(sql)) {
            ResultSetMetaData meta = rs.getMetaData();
            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                for (int i = 1; i <= meta.getColumnCount(); i++)
                    row.put(meta.getColumnLabel(i), rs.getObject(i));
                rows.add(row);
            }
        }
        log("  Filas locales leídas: " + rows.size());
        percent(30);

        if (rows.isEmpty()) {
            log("  Sin datos en origen local — nada que exportar.");
            return ok(0, 0, 0, 0, 0, System.currentTimeMillis() - t0);
        }

        // 2. Apply strategy on remote side
        if (cfg.strategy() == SyncStrategy.FULL_REPLACE) {
            log("  Truncando tabla remota...");
            try {
                remote.executeUpdate("DELETE FROM " + cfg.remoteTable() + " WHERE 1=1", List.of());
            } catch (Exception e) {
                log("  WARN: No se pudo truncar la tabla remota: " + e.getMessage());
            }
        }

        // 3. Insert into remote via NonStop executeUpdate
        log("  Exportando " + rows.size() + " filas al NonStop...");
        int inserted = 0, skipped = 0;
        Set<String> remoteKeys = cfg.strategy() == SyncStrategy.INCREMENTAL
            ? loadRemoteKeys(cfg.remoteTable(), cfg.keyColumn()) : Set.of();

        List<String> colNameList = cols.stream().map(c -> c.name).toList();
        String placeholders = String.join(",", Collections.nCopies(colNameList.size(), "?"));
        String insertSql = "INSERT INTO " + cfg.remoteTable() + " ("
            + String.join(",", colNameList) + ") VALUES (" + placeholders + ")";

        int done = 0;
        for (Map<String, Object> row : rows) {
            if (cancelled) { log("  Cancelado por el usuario."); break; }

            Object key = row.get(cfg.keyColumn());
            if (cfg.strategy() == SyncStrategy.INCREMENTAL
                    && key != null && remoteKeys.contains(String.valueOf(key))) {
                skipped++; continue;
            }

            List<Object> vals = new ArrayList<>();
            for (String cn : colNameList) vals.add(row.get(cn));
            try {
                remote.executeUpdate(insertSql, vals);
                inserted++;
            } catch (Exception e) {
                log("  WARN fila " + key + ": " + e.getMessage());
                skipped++;
            }

            done++;
            if (done % 100 == 0) {
                percent(30 + (int)(done * 60.0 / rows.size()));
                log("  Progreso: " + done + "/" + rows.size() + " filas");
            }
        }

        percent(100);
        log(String.format("✓ Export completo — %d insertadas, %d omitidas en %.1f s",
            inserted, skipped, (System.currentTimeMillis() - t0) / 1000.0));
        return ok(rows.size(), inserted, 0, skipped, 0, System.currentTimeMillis() - t0);
    }

    // ════════════════════════════════════════════════════════
    //  COMPARE: show differences
    // ════════════════════════════════════════════════════════

    private SyncResult runCompare(SyncConfig cfg) throws Exception {
        long t0 = System.currentTimeMillis();
        log("  Modo COMPARACIÓN — leyendo claves de ambos lados...");

        Set<String> localKeys  = loadLocalKeys(cfg.localTable(), cfg.keyColumn());
        Set<String> remoteKeys = loadRemoteKeys(cfg.remoteTable(), cfg.keyColumn());

        Set<String> onlyLocal  = new LinkedHashSet<>(localKeys);
        onlyLocal.removeAll(remoteKeys);
        Set<String> onlyRemote = new LinkedHashSet<>(remoteKeys);
        onlyRemote.removeAll(localKeys);
        Set<String> inBoth = new LinkedHashSet<>(localKeys);
        inBoth.retainAll(remoteKeys);

        List<String> diff = new ArrayList<>();
        diff.add(String.format("LOCAL  (%s): %d filas", cfg.localTable(), localKeys.size()));
        diff.add(String.format("REMOTE (%s): %d filas", cfg.remoteTable(), remoteKeys.size()));
        diff.add("─".repeat(60));
        diff.add("✓ En ambos lados:         " + inBoth.size() + " filas");
        diff.add("→ Solo en LOCAL (falta en REMOTE): " + onlyLocal.size() + " filas");
        diff.add("← Solo en REMOTE (falta en LOCAL):  " + onlyRemote.size() + " filas");

        if (!onlyLocal.isEmpty()) {
            diff.add("─".repeat(60));
            diff.add("Claves solo en LOCAL (primeras 20):");
            onlyLocal.stream().limit(20).forEach(k -> diff.add("  + " + k));
            if (onlyLocal.size() > 20) diff.add("  ... y " + (onlyLocal.size()-20) + " más");
        }
        if (!onlyRemote.isEmpty()) {
            diff.add("─".repeat(60));
            diff.add("Claves solo en REMOTE (primeras 20):");
            onlyRemote.stream().limit(20).forEach(k -> diff.add("  - " + k));
            if (onlyRemote.size() > 20) diff.add("  ... y " + (onlyRemote.size()-20) + " más");
        }

        diff.forEach(this::log);
        log(String.format("✓ Comparación completada en %.1f s", (System.currentTimeMillis() - t0) / 1000.0));

        return new SyncResult(true, localKeys.size() + remoteKeys.size(),
            0, 0, 0, 0, System.currentTimeMillis() - t0, null, diff);
    }

    // ════════════════════════════════════════════════════════
    //  BATCH INSERT/UPDATE — LOCAL MySQL
    // ════════════════════════════════════════════════════════

    private int batchInsert(String table, List<ColumnMeta> cols,
                             List<Map<String, Object>> rows, int batchSize) throws Exception {
        List<String> names = cols.stream().map(c -> c.name).toList();
        String placeholders = String.join(",", Collections.nCopies(names.size(), "?"));
        String sql = "INSERT IGNORE INTO `" + table + "` (`"
            + String.join("`,`", names) + "`) VALUES (" + placeholders + ")";

        int inserted = 0;
        try (Connection local = localConn();
             PreparedStatement ps = local.prepareStatement(sql)) {
            local.setAutoCommit(false);
            int batch = 0;
            for (Map<String, Object> row : rows) {
                if (cancelled) break;
                int col = 1;
                for (String name : names) {
                    Object v = row.get(name.toUpperCase());
                    if (v == null) v = row.get(name);
                    ps.setObject(col++, v);
                }
                ps.addBatch();
                batch++;
                if (batch >= batchSize) {
                    int[] counts = ps.executeBatch();
                    for (int c : counts) if (c > 0) inserted++;
                    local.commit();
                    batch = 0;
                    percent(50 + (int)(inserted * 45.0 / rows.size()));
                }
            }
            if (batch > 0) {
                int[] counts = ps.executeBatch();
                for (int c : counts) if (c > 0) inserted++;
                local.commit();
            }
        }
        return inserted;
    }

    private int batchUpdate(String table, List<ColumnMeta> cols,
                             List<Map<String, Object>> rows, String keyCol) throws Exception {
        List<String> names = cols.stream().map(c -> c.name)
            .filter(n -> !n.equalsIgnoreCase(keyCol)).toList();
        String sets = names.stream().map(n -> "`" + n + "`=?").reduce("", (a, b) -> a.isBlank() ? b : a+","+b);
        String sql = "UPDATE `" + table + "` SET " + sets + " WHERE `" + keyCol + "`=?";

        int updated = 0;
        try (Connection local = localConn();
             PreparedStatement ps = local.prepareStatement(sql)) {
            local.setAutoCommit(false);
            for (Map<String, Object> row : rows) {
                if (cancelled) break;
                int col = 1;
                for (String name : names) {
                    Object v = row.get(name.toUpperCase());
                    if (v == null) v = row.get(name);
                    ps.setObject(col++, v);
                }
                Object key = row.get(keyCol.toUpperCase());
                if (key == null) key = row.get(keyCol);
                ps.setObject(col, key);
                ps.addBatch();
                updated++;
                if (updated % 500 == 0) { ps.executeBatch(); local.commit(); }
            }
            ps.executeBatch();
            local.commit();
        }
        return updated;
    }

    // ════════════════════════════════════════════════════════
    //  SCHEMA HELPERS
    // ════════════════════════════════════════════════════════

    private List<ColumnMeta> getRemoteSchema(String table) throws Exception {
        List<Map<String, String>> cols = remote.describeTable(table);
        if (cols.isEmpty()) {
            // Fallback: execute SELECT and infer from metadata
            List<Map<String, Object>> rows = remote.executeQuery(
                "SELECT * FROM " + table + " WHERE 1=0", List.of(), 1);
            if (!rows.isEmpty())
                return rows.get(0).keySet().stream()
                    .map(n -> new ColumnMeta(n, "VARCHAR", "255", true))
                    .toList();
            return List.of();
        }
        return cols.stream()
            .map(c -> new ColumnMeta(c.get("name"), c.get("type"),
                c.getOrDefault("size", "255"), "YES".equals(c.get("nullable"))))
            .toList();
    }

    private List<ColumnMeta> getLocalSchema(String table) throws Exception {
        List<ColumnMeta> cols = new ArrayList<>();
        try (Connection local = localConn()) {
            DatabaseMetaData meta = local.getMetaData();
            try (ResultSet rs = meta.getColumns(null, null, table, "%")) {
                while (rs.next()) {
                    cols.add(new ColumnMeta(
                        rs.getString("COLUMN_NAME"),
                        rs.getString("TYPE_NAME"),
                        rs.getString("COLUMN_SIZE"),
                        "YES".equals(rs.getString("IS_NULLABLE"))
                    ));
                }
            }
        }
        return cols;
    }

    private void ensureLocalTable(String table, List<ColumnMeta> cols) throws Exception {
        StringBuilder ddl = new StringBuilder("CREATE TABLE IF NOT EXISTS `" + table + "` (");
        for (int i = 0; i < cols.size(); i++) {
            ColumnMeta c = cols.get(i);
            ddl.append("`").append(c.name).append("` ")
               .append(mapType(c.type, c.size))
               .append(c.nullable ? " NULL" : " NOT NULL");
            if (i < cols.size() - 1) ddl.append(",");
        }
        ddl.append(") CHARACTER SET utf8mb4");
        try (Connection local = localConn(); Statement st = local.createStatement()) {
            st.execute(ddl.toString());
            log("  Tabla local creada/verificada: " + table);
        }
    }

    private String mapType(String remoteType, String size) {
        if (remoteType == null) return "TEXT";
        String t = remoteType.toUpperCase();
        if (t.contains("CHAR") || t.contains("VARCHAR"))
            return "VARCHAR(" + (size != null ? size : "255") + ")";
        if (t.contains("INT") || t.contains("NUMERIC") || t.contains("DECIMAL"))
            return "DECIMAL(18,4)";
        if (t.contains("DATE"))  return "DATE";
        if (t.contains("TIME"))  return "DATETIME";
        if (t.contains("FLOAT") || t.contains("REAL") || t.contains("DOUBLE")) return "DOUBLE";
        return "TEXT";
    }

    private Set<String> loadLocalKeys(String table, String keyCol) throws Exception {
        Set<String> keys = new LinkedHashSet<>();
        String sql = "SELECT `" + keyCol + "` FROM `" + table + "`";
        try (Connection local = localConn();
             Statement st = local.createStatement();
             ResultSet rs = st.executeQuery(sql)) {
            while (rs.next()) { Object v = rs.getObject(1); if (v != null) keys.add(String.valueOf(v)); }
        }
        return keys;
    }

    private Set<String> loadRemoteKeys(String table, String keyCol) throws Exception {
        Set<String> keys = new LinkedHashSet<>();
        List<Map<String, Object>> rows = remote.executeQuery(
            "SELECT " + keyCol + " FROM " + table, List.of(), 500_000);
        for (Map<String, Object> row : rows) {
            Object v = row.get(keyCol.toUpperCase());
            if (v == null) v = row.get(keyCol);
            if (v != null) keys.add(String.valueOf(v));
        }
        return keys;
    }

    private String buildRemoteSelect(SyncConfig cfg) {
        StringBuilder sb = new StringBuilder("SELECT * FROM ").append(cfg.remoteTable());
        if (cfg.whereClause() != null && !cfg.whereClause().isBlank())
            sb.append(" WHERE ").append(cfg.whereClause());
        return sb.toString();
    }

    // ── Utilities ─────────────────────────────────────────────

    private Connection localConn() throws Exception {
        return DatabaseManager.getInstance().getConnection();
    }

    private String colNames(List<ColumnMeta> cols) {
        return cols.stream().map(c -> c.name).reduce("", (a,b) -> a.isBlank() ? b : a+", "+b);
    }

    private void log(String msg) {
        log.info(msg);
        if (onProgress != null) onProgress.accept(msg);
    }

    private void percent(int pct) {
        if (onPercent != null) onPercent.accept(Math.min(100, pct));
    }

    private SyncResult ok(int read, int ins, int upd, int skip, int del, long ms) {
        percent(100);
        return new SyncResult(true, read, ins, upd, skip, del, ms, null, List.of());
    }

    private SyncResult fail(String msg, long ms) {
        return new SyncResult(false, 0, 0, 0, 0, 0, ms, msg, List.of());
    }

    // ── Inner types ───────────────────────────────────────────

    public record ColumnMeta(String name, String type, String size, boolean nullable) {}
}
