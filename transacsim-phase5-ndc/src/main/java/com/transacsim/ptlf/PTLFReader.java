package com.transacsim.ptlf;

import com.transacsim.config.AppConfig;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;

/**
 * PTLF (Payment Transaction Log File) Reader.
 * Searches for transactions by ID in PTLF files and extracts their data.
 * PTLF format: fixed-width or delimited records, one per line.
 */
public class PTLFReader {

    private static final Logger log = LogManager.getLogger(PTLFReader.class);

    // Configurable PTLF record layout
    // Default: pipe-delimited with transaction ID in field 0
    private String delimiter = "|";
    private int transactionIdField = 0;
    private String ptlfPath;

    public PTLFReader() {
        this.ptlfPath = AppConfig.getInstance().get("ptlf.path", "");
    }

    public PTLFReader(String ptlfPath) {
        this.ptlfPath = ptlfPath;
    }

    /**
     * Search for a transaction by ID in the PTLF file.
     * Returns all matching records.
     */
    public List<PTLFRecord> findByTransactionId(String transactionId) throws IOException {
        if (ptlfPath == null || ptlfPath.isBlank()) {
            throw new IOException("PTLF path not configured. Set 'ptlf.path' in Settings.");
        }

        Path path = Paths.get(ptlfPath);
        if (!Files.exists(path)) {
            throw new IOException("PTLF file not found: " + ptlfPath);
        }

        List<PTLFRecord> results = new ArrayList<>();
        long lineNumber = 0;

        try (BufferedReader reader = new BufferedReader(new FileReader(path.toFile()))) {
            String line;
            while ((line = reader.readLine()) != null) {
                lineNumber++;
                if (line.isBlank() || line.startsWith("#")) continue;

                PTLFRecord record = parseLine(line, lineNumber);
                if (record != null && matchesId(record, transactionId)) {
                    results.add(record);
                }
            }
        }

        log.info("PTLF search for '{}': found {} records in {} lines", transactionId, results.size(), lineNumber);
        return results;
    }

    /**
     * Search by partial ID, RRN, STAN, or date range.
     */
    public List<PTLFRecord> search(String query, int maxResults) throws IOException {
        if (ptlfPath == null || ptlfPath.isBlank()) {
            throw new IOException("PTLF path not configured.");
        }

        Path path = Paths.get(ptlfPath);
        if (!Files.exists(path)) throw new IOException("PTLF file not found: " + ptlfPath);

        List<PTLFRecord> results = new ArrayList<>();
        String queryLower = query.toLowerCase();

        try (BufferedReader reader = new BufferedReader(new FileReader(path.toFile()))) {
            String line;
            long lineNum = 0;
            while ((line = reader.readLine()) != null && results.size() < maxResults) {
                lineNum++;
                if (line.isBlank() || line.startsWith("#")) continue;
                if (line.toLowerCase().contains(queryLower)) {
                    PTLFRecord record = parseLine(line, lineNum);
                    if (record != null) results.add(record);
                }
            }
        }

        return results;
    }

    /**
     * Extract a range of records by line numbers.
     */
    public List<PTLFRecord> extractRange(long fromLine, long toLine) throws IOException {
        Path path = Paths.get(ptlfPath);
        if (!Files.exists(path)) throw new IOException("PTLF file not found: " + ptlfPath);

        List<PTLFRecord> results = new ArrayList<>();
        long lineNum = 0;

        try (BufferedReader reader = new BufferedReader(new FileReader(path.toFile()))) {
            String line;
            while ((line = reader.readLine()) != null) {
                lineNum++;
                if (lineNum < fromLine) continue;
                if (lineNum > toLine) break;
                if (!line.isBlank() && !line.startsWith("#")) {
                    PTLFRecord record = parseLine(line, lineNum);
                    if (record != null) results.add(record);
                }
            }
        }
        return results;
    }

    private PTLFRecord parseLine(String line, long lineNumber) {
        try {
            String[] fields;
            if (delimiter.equals("FIXED")) {
                // Fixed-width: try common layouts
                fields = parseFixedWidth(line);
            } else {
                fields = line.split(Pattern.quote(delimiter), -1);
            }

            Map<String, String> fieldMap = new LinkedHashMap<>();
            String txId = fields.length > transactionIdField ? fields[transactionIdField].trim() : "";

            // Map fields with generic keys
            for (int i = 0; i < fields.length; i++) {
                fieldMap.put("F" + i, fields[i].trim());
            }

            // Try to identify known fields by position/content
            identifyKnownFields(fieldMap, fields);

            return new PTLFRecord(txId, line, fieldMap, lineNumber);
        } catch (Exception e) {
            log.trace("Could not parse PTLF line {}: {}", lineNumber, e.getMessage());
            return new PTLFRecord("", line, Map.of("RAW", line), lineNumber);
        }
    }

    private String[] parseFixedWidth(String line) {
        // Common PTLF fixed-width layout: adapt as needed
        // TxID(8) | Date(8) | Time(6) | Amount(12) | PAN(19) | RC(2) | ...
        List<String> fields = new ArrayList<>();
        int[] widths = {8, 8, 6, 12, 19, 2, 6, 12, 15, 40};
        int pos = 0;
        for (int w : widths) {
            if (pos + w <= line.length()) {
                fields.add(line.substring(pos, pos + w).trim());
                pos += w;
            }
        }
        if (pos < line.length()) fields.add(line.substring(pos).trim());
        return fields.toArray(new String[0]);
    }

    private void identifyKnownFields(Map<String, String> fieldMap, String[] fields) {
        // Heuristic identification of common fields
        for (int i = 0; i < fields.length; i++) {
            String val = fields[i].trim();
            String key = "F" + i;

            // Date: 8 digits YYYYMMDD or MMDDYYYY
            if (val.matches("\\d{8}") && i < 5) fieldMap.put("DATE", val);
            // Time: 6 digits HHMMSS
            if (val.matches("\\d{6}") && i < 5) fieldMap.put("TIME", val);
            // Amount: 12 digits
            if (val.matches("\\d{10,12}")) fieldMap.put("AMOUNT", val);
            // PAN: 13-19 digits
            if (val.matches("\\d{13,19}")) fieldMap.put("PAN", maskPAN(val));
            // Response code: 2 chars
            if (val.matches("[0-9A-Z]{2}") && i > 3) fieldMap.put("RESP_CODE", val);
            // Auth code: 6 alphanum
            if (val.matches("[A-Z0-9]{6}") && i > 3) fieldMap.put("AUTH_CODE", val);
        }
    }

    private boolean matchesId(PTLFRecord record, String transactionId) {
        return record.transactionId().equals(transactionId)
            || record.rawLine().contains(transactionId)
            || record.fields().values().stream().anyMatch(v -> v.equals(transactionId));
    }

    private String maskPAN(String pan) {
        if (pan.length() < 8) return pan;
        return pan.substring(0, 6) + "*".repeat(pan.length() - 10) + pan.substring(pan.length() - 4);
    }

    public void setPtlfPath(String path) { this.ptlfPath = path; }
    public void setDelimiter(String delimiter) { this.delimiter = delimiter; }
    public void setTransactionIdField(int field) { this.transactionIdField = field; }
    public String getPtlfPath() { return ptlfPath; }

    // ---- Record ----

    public record PTLFRecord(
        String transactionId,
        String rawLine,
        Map<String, String> fields,
        long lineNumber
    ) {}
}
