package com.transacsim.ptlf;

import com.transacsim.config.AppConfig;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.*;
import java.nio.file.*;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * FUP (File Utility Program) Wrapper.
 * Executes the FUP utility to extract and save transaction data from PTLF.
 * Also supports a "soft FUP" mode (pure Java) when the external utility is unavailable.
 */
public class FUPWrapper {

    private static final Logger log = LogManager.getLogger(FUPWrapper.class);
    private static final DateTimeFormatter TS_FMT = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss");

    private final String fupPath;
    private final String outputDir;

    public FUPWrapper() {
        this.fupPath  = AppConfig.getInstance().get("fup.path", "");
        this.outputDir = AppConfig.getInstance().get("export.dir", "exports");
    }

    /**
     * Save a PTLF record using the external FUP utility.
     * Falls back to soft FUP if FUP binary is not configured.
     *
     * @param record The PTLF record to save
     * @param outputFileName Desired output file name (without path)
     * @return Path to the saved file
     */
    public Path saveRecord(PTLFReader.PTLFRecord record, String outputFileName) throws Exception {
        if (fupPath != null && !fupPath.isBlank()) {
            return runExternalFUP(record, outputFileName);
        } else {
            log.warn("FUP binary not configured, using soft FUP (Java file writer)");
            return softFUP(record, outputFileName);
        }
    }

    /**
     * Save multiple records.
     */
    public List<Path> saveRecords(List<PTLFReader.PTLFRecord> records, String baseName) throws Exception {
        List<Path> saved = new ArrayList<>();
        for (int i = 0; i < records.size(); i++) {
            String fname = baseName + "_" + (i + 1) + ".txt";
            saved.add(saveRecord(records.get(i), fname));
        }
        return saved;
    }

    /**
     * Run the external FUP binary with the record data.
     * Typical FUP invocation: fup EXTRACT filename txid outputfile
     */
    private Path runExternalFUP(PTLFReader.PTLFRecord record, String outputFileName) throws Exception {
        Path outFile = Paths.get(outputDir, outputFileName);
        Files.createDirectories(outFile.getParent());

        // Write a temp input file with the transaction ID
        Path tempInput = Files.createTempFile("fup_input_", ".txt");
        Files.writeString(tempInput, record.transactionId());

        String[] cmd = {
            fupPath,
            "EXTRACT",
            AppConfig.getInstance().get("ptlf.path", ""),
            record.transactionId(),
            outFile.toAbsolutePath().toString()
        };

        log.info("Executing FUP: {}", String.join(" ", cmd));

        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.redirectErrorStream(true);
        pb.directory(new File(System.getProperty("user.dir")));
        Process process = pb.start();

        // Capture output
        StringBuilder fupOutput = new StringBuilder();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
            String line;
            while ((line = br.readLine()) != null) {
                fupOutput.append(line).append("\n");
                log.debug("FUP: {}", line);
            }
        }

        int exitCode = process.waitFor();
        Files.deleteIfExists(tempInput);

        if (exitCode != 0) {
            throw new Exception("FUP exited with code " + exitCode + "\nOutput: " + fupOutput);
        }

        log.info("FUP completed: {}", outFile);
        return outFile;
    }

    /**
     * Soft FUP: pure Java fallback.
     * Writes a formatted transaction file without the external FUP binary.
     */
    public Path softFUP(PTLFReader.PTLFRecord record, String outputFileName) throws Exception {
        Path outFile = Paths.get(outputDir, outputFileName);
        Files.createDirectories(outFile.getParent());

        try (PrintWriter writer = new PrintWriter(new FileWriter(outFile.toFile()))) {
            writer.println("═".repeat(70));
            writer.println("TRANSACTION RECORD — Extracted by TransacSim FUP");
            writer.println("Generated: " + LocalDateTime.now().format(TS_FMT));
            writer.println("═".repeat(70));
            writer.println();
            writer.println("TRANSACTION ID : " + record.transactionId());
            writer.println("SOURCE LINE    : " + record.lineNumber());
            writer.println();
            writer.println("─".repeat(70));
            writer.println("RAW RECORD:");
            writer.println(record.rawLine());
            writer.println();
            writer.println("─".repeat(70));
            writer.println("PARSED FIELDS:");
            writer.println();
            writer.printf("%-15s %s%n", "FIELD", "VALUE");
            writer.println("─".repeat(50));
            for (Map.Entry<String, String> e : record.fields().entrySet()) {
                writer.printf("%-15s %s%n", e.getKey(), e.getValue());
            }
            writer.println();
            writer.println("═".repeat(70));
        }

        log.info("Soft FUP saved: {}", outFile);
        return outFile;
    }

    /**
     * Generate a default output filename for a transaction.
     */
    public String buildOutputFileName(String transactionId) {
        return "TX_" + transactionId + "_" + LocalDateTime.now().format(TS_FMT) + ".txt";
    }
}
