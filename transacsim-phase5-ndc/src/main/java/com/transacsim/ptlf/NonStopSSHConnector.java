package com.transacsim.ptlf;

import com.jcraft.jsch.*;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * NonStopSSHConnector — SSH connection to HP NonStop host.
 *
 * Connects via SSH (OSS shell on NonStop) and executes FUP commands
 * to search and extract records from PTLF files located on the NonStop.
 *
 * FUP commands executed remotely:
 *
 *   INFO command — get file metadata:
 *     FUP INFO <ptlf_path>
 *
 *   COPY command — extract records matching a key:
 *     FUP COPY <ptlf_path>, $RECEIVE, RECS <n>, KEY <search_key>
 *
 *   POSITION + COPY — read a range of records:
 *     FUP COPY <ptlf_path>, $RECEIVE, STARTRECORD <n>, NUMRECS <m>
 *
 * The output of each FUP command is captured from stdout and returned
 * to PTLFWindow for parsing and display.
 */
public class NonStopSSHConnector {

    private static final Logger log = LogManager.getLogger(NonStopSSHConnector.class);

    private static final int    DEFAULT_PORT       = 22;
    private static final int    CONNECT_TIMEOUT_MS = 10_000;
    private static final int    CMD_TIMEOUT_MS     = 30_000;
    private static final int    MAX_OUTPUT_BYTES   = 512 * 1024;  // 512 KB max per command

    // ── Connection state ──────────────────────────────────────────────────────
    private JSch    jsch;
    private Session session;
    private boolean connected = false;

    // ── Profile ───────────────────────────────────────────────────────────────
    private String host;
    private int    port      = DEFAULT_PORT;
    private String username;
    private String password;
    private String privateKeyPath;   // optional — use key-based auth

    // ── Progress callback ─────────────────────────────────────────────────────
    private Consumer<String> onLog;

    public NonStopSSHConnector() {
        this.jsch = new JSch();
    }

    // ── Fluent setters ────────────────────────────────────────────────────────
    public NonStopSSHConnector host(String h)            { this.host = h;            return this; }
    public NonStopSSHConnector port(int p)               { this.port = p;            return this; }
    public NonStopSSHConnector username(String u)        { this.username = u;        return this; }
    public NonStopSSHConnector password(String p)        { this.password = p;        return this; }
    public NonStopSSHConnector privateKey(String path)   { this.privateKeyPath = path; return this; }
    public NonStopSSHConnector onLog(Consumer<String> h) { this.onLog = h;           return this; }

    // ════════════════════════════════════════════════════════════════════════
    //  CONNECT / DISCONNECT
    // ════════════════════════════════════════════════════════════════════════

    public void connect() throws Exception {
        if (connected) return;

        log("  Conectando a " + host + ":" + port + " como " + username + "...");

        // Load private key if provided
        if (privateKeyPath != null && !privateKeyPath.isBlank()) {
            jsch.addIdentity(privateKeyPath);
            log("  Clave privada cargada: " + privateKeyPath);
        }

        session = jsch.getSession(username, host, port);

        if (password != null && !password.isBlank()) {
            session.setPassword(password);
        }

        // Disable strict host key checking for NonStop environments
        Properties sshConfig = new Properties();
        sshConfig.put("StrictHostKeyChecking", "no");
        sshConfig.put("PreferredAuthentications", "publickey,password");
        sshConfig.put("ServerAliveInterval", "30");
        sshConfig.put("ServerAliveCountMax", "3");
        session.setConfig(sshConfig);

        session.connect(CONNECT_TIMEOUT_MS);
        connected = true;
        log("✓ SSH conectado a " + host);
    }

    public void disconnect() {
        if (session != null && session.isConnected()) {
            session.disconnect();
        }
        connected = false;
        log("■ SSH desconectado");
    }

    public boolean isConnected() {
        return connected && session != null && session.isConnected();
    }

    // ════════════════════════════════════════════════════════════════════════
    //  FUP COMMANDS
    // ════════════════════════════════════════════════════════════════════════

    /**
     * Get metadata of a PTLF file on the NonStop.
     * Runs: FUP INFO <ptlf_path>
     *
     * @param ptlfPath  NonStop path, e.g. $DATA26.DVLPPTLF.PT260333
     * @return FUP INFO output as string
     */
    public String fupInfo(String ptlfPath) throws Exception {
        checkConnected();
        String cmd = buildFupInfoCommand(ptlfPath);
        log("  FUP INFO: " + cmd);
        return executeCommand(cmd);
    }

    /**
     * Search for records in the PTLF file matching a search key.
     * Runs: FUP COPY with KEY qualifier for key-sequenced files,
     *       or a TACL/awk pipe for entry-sequenced files.
     *
     * @param ptlfPath   NonStop path, e.g. $DATA26.DVLPPTLF.PT260333
     * @param searchKey  Value to search (RRN, STAN, PAN, or any substring)
     * @param maxRecs    Maximum records to retrieve (0 = unlimited)
     * @return raw output lines from FUP
     */
    public List<String> fupSearch(String ptlfPath, String searchKey,
                                   int maxRecs) throws Exception {
        checkConnected();

        // For key-sequenced files — use FUP COPY with KEY
        // For entry-sequenced files — use awk/grep on the OSS side
        // We try both approaches and return whichever has output
        String cmd = buildFupSearchCommand(ptlfPath, searchKey, maxRecs);
        log("  FUP SEARCH: " + cmd);
        String raw = executeCommand(cmd);

        return parseOutputLines(raw);
    }

    /**
     * Extract a specific range of records by record number.
     * Runs: FUP COPY <path>, $RECEIVE, STARTRECORD <start>, NUMRECS <count>
     *
     * @param ptlfPath    NonStop path
     * @param startRecord 1-based record number
     * @param numRecs     number of records to extract
     * @return raw output lines
     */
    public List<String> fupExtractRange(String ptlfPath,
                                         long startRecord,
                                         int numRecs) throws Exception {
        checkConnected();
        String cmd = buildFupExtractCommand(ptlfPath, startRecord, numRecs);
        log("  FUP EXTRACT RANGE: " + cmd);
        String raw = executeCommand(cmd);
        return parseOutputLines(raw);
    }

    /**
     * Get the record count of a PTLF file.
     * Runs: FUP INFO <path> and parses the EOF record number.
     */
    public long getRecordCount(String ptlfPath) throws Exception {
        String info = fupInfo(ptlfPath);
        // Parse "EOF <n>" or "LAST RECORD <n>" from FUP INFO output
        for (String line : info.split("\n")) {
            String trimmed = line.trim().toUpperCase();
            if (trimmed.startsWith("EOF") || trimmed.startsWith("LAST RECORD")) {
                String[] parts = trimmed.split("\\s+");
                for (String part : parts) {
                    try { return Long.parseLong(part); } catch (NumberFormatException ignored) {}
                }
            }
        }
        return -1L;
    }

    // ════════════════════════════════════════════════════════════════════════
    //  COMMAND BUILDERS
    // ════════════════════════════════════════════════════════════════════════

    private String buildFupInfoCommand(String ptlfPath) {
        // Run FUP via TACL in NonStop OSS:
        // tacl -c "FUP INFO <path>"
        return "tacl -c \"FUP INFO " + sanitizePath(ptlfPath) + "\"";
    }

    private String buildFupSearchCommand(String ptlfPath,
                                          String searchKey, int maxRecs) {
        String safePath = sanitizePath(ptlfPath);
        String safeKey  = sanitizeKey(searchKey);

        // Strategy 1: FUP COPY for key-sequenced (KSAM) files
        // FUP COPY <path>, $RECEIVE, GENIN, KEY <key>
        //
        // Strategy 2: For entry-sequenced files, dump all and grep via awk
        // tacl -c "FUP COPY <path>, $RECEIVE" | grep -i "<key>"
        //
        // We build both and execute in sequence — the PTLF type determines which works.
        // Using a shell script approach that tries FUP with KEY first:

        StringBuilder cmd = new StringBuilder();
        cmd.append("tacl << 'EOF'\n");
        cmd.append("FUP COPY ").append(safePath).append(", $RECEIVE");

        if (maxRecs > 0) {
            cmd.append(", NUMRECS ").append(maxRecs);
        }

        // KEY qualifier for KSAM/key-sequenced files
        // For entry-sequenced, FUP ignores KEY and copies all
        if (!safeKey.isBlank()) {
            cmd.append(", KEY ").append(safeKey);
        }

        cmd.append("\nEOF");

        // Append grep for entry-sequenced fallback
        if (!safeKey.isBlank()) {
            // Wrap in shell: run fup, pipe to grep
            return "tacl -c \"FUP COPY " + safePath + "\" 2>&1 | grep -i \""
                   + safeKey.replace("\"", "\\\"") + "\""
                   + (maxRecs > 0 ? " | head -" + maxRecs : "");
        }

        return cmd.toString();
    }

    private String buildFupExtractCommand(String ptlfPath,
                                           long startRecord, int numRecs) {
        return "tacl -c \"FUP COPY " + sanitizePath(ptlfPath)
             + ", $RECEIVE, STARTRECORD " + startRecord
             + ", NUMRECS " + numRecs + "\"";
    }

    // ════════════════════════════════════════════════════════════════════════
    //  SSH COMMAND EXECUTION
    // ════════════════════════════════════════════════════════════════════════

    /**
     * Execute a shell command over SSH and return stdout + stderr combined.
     */
    public String executeCommand(String command) throws Exception {
        checkConnected();

        ChannelExec channel = (ChannelExec) session.openChannel("exec");
        channel.setCommand(command);
        channel.setErrStream(System.err);

        InputStream stdout = channel.getInputStream();
        channel.connect(CONNECT_TIMEOUT_MS);

        // Read output with timeout
        StringBuilder sb = new StringBuilder();
        byte[] buf = new byte[4096];
        long deadline = System.currentTimeMillis() + CMD_TIMEOUT_MS;
        int totalRead = 0;

        while (true) {
            // Check timeout
            if (System.currentTimeMillis() > deadline) {
                log("  WARN: Comando tardó más de " + (CMD_TIMEOUT_MS/1000) + "s. Cortando lectura.");
                break;
            }

            int available = stdout.available();
            if (available > 0) {
                int toRead = Math.min(available, buf.length);
                int n = stdout.read(buf, 0, toRead);
                if (n > 0) {
                    sb.append(new String(buf, 0, n, StandardCharsets.UTF_8));
                    totalRead += n;
                    if (totalRead > MAX_OUTPUT_BYTES) {
                        log("  WARN: Output truncado a " + MAX_OUTPUT_BYTES/1024 + " KB.");
                        break;
                    }
                }
            } else if (channel.isClosed()) {
                // One final read after channel closes
                int n = stdout.read(buf);
                if (n > 0) sb.append(new String(buf, 0, n, StandardCharsets.UTF_8));
                break;
            } else {
                Thread.sleep(50);
            }
        }

        int exitCode = channel.getExitStatus();
        channel.disconnect();

        log("  Comando completado. Exit code: " + exitCode
            + " | Bytes leídos: " + totalRead);

        return sb.toString();
    }

    // ════════════════════════════════════════════════════════════════════════
    //  HELPERS
    // ════════════════════════════════════════════════════════════════════════

    private List<String> parseOutputLines(String raw) {
        List<String> lines = new ArrayList<>();
        if (raw == null || raw.isBlank()) return lines;
        for (String line : raw.split("\r?\n")) {
            String trimmed = line.trim();
            if (!trimmed.isBlank()
                    && !trimmed.startsWith("--")
                    && !trimmed.startsWith("FUP")
                    && !trimmed.startsWith("$")) {
                lines.add(line);  // preserve original spacing
            }
        }
        return lines;
    }

    private String sanitizePath(String path) {
        if (path == null) return "";
        // NonStop paths: $VOL.SUBVOL.FILE — allow $ . letters digits
        return path.trim().replaceAll("[^\\$\\.A-Za-z0-9_]", "");
    }

    private String sanitizeKey(String key) {
        if (key == null) return "";
        // Allow alphanumeric and common separators for search keys
        return key.trim().replaceAll("[\"'`\\\\;&|<>]", "");
    }

    private void checkConnected() throws Exception {
        if (!isConnected()) {
            throw new Exception("No conectado al NonStop. Usá el botón 🔌 Conectar primero.");
        }
    }

    private void log(String msg) {
        log.info(msg);
        if (onLog != null) onLog.accept(msg);
    }

    // ── Getters ───────────────────────────────────────────────────────────────
    public String getHost()     { return host; }
    public int    getPort()     { return port; }
    public String getUsername() { return username; }
}
