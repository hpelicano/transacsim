package com.transacsim.validator;

import com.transacsim.config.AppConfig;
import com.transacsim.db.ValidationCaseDAO;
import com.transacsim.model.Transaction;
import com.transacsim.model.ValidationCase;
import com.transacsim.network.HostConnection;
import com.transacsim.protocol.MessageParser;
import com.transacsim.protocol.ParserRegistry;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.*;
import java.nio.file.*;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

/**
 * Core validation engine.
 * Runs a ValidationCase against a live host, compares response fields,
 * persists results, and logs failures to a dedicated file.
 */
public class ValidationEngine {

    private static final Logger log = LogManager.getLogger(ValidationEngine.class);
    private static final DateTimeFormatter DT_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final ValidationCaseDAO dao = new ValidationCaseDAO();
    private final HostConnection connection;
    private Consumer<ValidationCaseResult> onResultCallback;

    public ValidationEngine(HostConnection connection) {
        this.connection = connection;
    }

    public void setOnResultCallback(Consumer<ValidationCaseResult> callback) {
        this.onResultCallback = callback;
    }

    /**
     * Run a single validation case synchronously.
     */
    public ValidationCaseResult runCase(ValidationCase vc) {
        Transaction tx = vc.getTransaction();
        if (tx == null) {
            return buildErrorResult(vc, "Transaction not loaded", 0);
        }

        MessageParser parser = ParserRegistry.getParser(tx.getProtocol());
        String requestPayload = null;
        String responsePayload = null;
        long responseTimeMs = 0;

        try {
            requestPayload = parser.build(tx);

            // Wait if connection is temporarily down (reconnect in progress)
            if (!connection.isConnected()) {
                boolean recovered = connection.waitUntilConnected(60_000);
                if (!recovered) {
                    return persistAndReturn(vc, buildErrorResult(vc,
                        "NOT CONNECTED — connection did not recover", 0),
                        requestPayload, null, 0);
                }
            }

            long start = System.currentTimeMillis();
            responsePayload = connection.sendAndReceive(
                requestPayload,
                UUID.randomUUID().toString(),
                connection.getProfile().getReadTimeoutMs()
            );
            responseTimeMs = System.currentTimeMillis() - start;

        } catch (TimeoutException e) {
            return persistAndReturn(vc, buildErrorResult(vc, "TIMEOUT after " + connection.getProfile().getReadTimeoutMs() + "ms", 0),
                requestPayload, null, 0);
        } catch (Exception e) {
            return persistAndReturn(vc, buildErrorResult(vc, "Send error: " + e.getMessage(), 0),
                requestPayload, null, 0);
        }

        // Parse response
        Transaction responseTx;
        try {
            responseTx = parser.parse(responsePayload);
        } catch (Exception e) {
            return persistAndReturn(vc, buildErrorResult(vc, "Could not parse response: " + e.getMessage(), responseTimeMs),
                requestPayload, responsePayload, responseTimeMs);
        }

        // Compare expected vs actual
        List<ValidationCase.FieldMismatch> mismatches = new ArrayList<>();
        Map<String, String> responseFields = responseTx.getFields();

        for (Map.Entry<String, String> expected : vc.getExpectedFields().entrySet()) {
            String field = expected.getKey();
            String expectedValue = expected.getValue();
            String actualValue = responseFields.getOrDefault(field, "");

            if (!matches(expectedValue, actualValue)) {
                String fieldName = getFieldName(parser, field);
                mismatches.add(new ValidationCase.FieldMismatch(field, fieldName, expectedValue, actualValue));
            }
        }

        ValidationCase.Result result = mismatches.isEmpty()
            ? ValidationCase.Result.PASS
            : ValidationCase.Result.FAIL;

        vc.setLastMismatches(mismatches);
        vc.setLastResponseTimeMs(responseTimeMs);

        // Log failures
        if (!mismatches.isEmpty()) {
            logFailure(vc, mismatches, requestPayload, responsePayload);
        }

        ValidationCaseResult caseResult = new ValidationCaseResult(vc, result, mismatches, responseTimeMs,
            requestPayload, responsePayload, null);

        return persistAndReturn(vc, caseResult, requestPayload, responsePayload, responseTimeMs);
    }

    /**
     * Run multiple cases concurrently.
     */
    public List<ValidationCaseResult> runCases(List<ValidationCase> cases, int concurrency) throws InterruptedException {
        ExecutorService pool = Executors.newFixedThreadPool(Math.max(1, concurrency));
        List<Future<ValidationCaseResult>> futures = new ArrayList<>();

        for (ValidationCase vc : cases) {
            futures.add(pool.submit(() -> runCase(vc)));
        }

        pool.shutdown();
        pool.awaitTermination(5, TimeUnit.MINUTES);

        List<ValidationCaseResult> results = new ArrayList<>();
        for (Future<ValidationCaseResult> f : futures) {
            try { results.add(f.get()); }
            catch (ExecutionException e) { log.error("Case execution error", e); }
        }
        return results;
    }

    /**
     * Simple wildcard matching. Supports:
     * - Exact: "00"
     * - Wildcard: "*" (any value)
     * - Prefix: "00*"
     * - Contains: "*APPROVED*"
     */
    private boolean matches(String expected, String actual) {
        if ("*".equals(expected)) return true;
        if (expected.startsWith("*") && expected.endsWith("*")) {
            String contains = expected.substring(1, expected.length() - 1);
            return actual.contains(contains);
        }
        if (expected.endsWith("*")) {
            return actual.startsWith(expected.substring(0, expected.length() - 1));
        }
        if (expected.startsWith("*")) {
            return actual.endsWith(expected.substring(1));
        }
        return expected.equals(actual);
    }

    private String getFieldName(MessageParser parser, String fieldKey) {
        var desc = parser.getFieldDescriptors().get(fieldKey);
        return desc != null ? desc.name() : fieldKey;
    }

    private void logFailure(ValidationCase vc, List<ValidationCase.FieldMismatch> mismatches,
                            String request, String response) {
        String logFile = AppConfig.getInstance().get("log.validation.file", "logs/validation_failures.log");
        try {
            Files.createDirectories(Paths.get(logFile).getParent());
            try (PrintWriter writer = new PrintWriter(new FileWriter(logFile, true))) {
                writer.println("═".repeat(80));
                writer.println("VALIDATION FAILURE — " + LocalDateTime.now().format(DT_FMT));
                writer.println("Case: " + vc.getName() + " (ID: " + vc.getId() + ")");
                writer.println("Transaction: " + (vc.getTransaction() != null ? vc.getTransaction().getName() : "?"));
                writer.println();
                writer.println("FAILED FIELDS:");
                for (ValidationCase.FieldMismatch m : mismatches) {
                    writer.printf("  %-8s %-30s | Expected: %-20s | Actual: %s%n",
                        m.field(), m.fieldName(), m.expected(), m.actual());
                }
                writer.println();
                writer.println("REQUEST:  " + request);
                writer.println("RESPONSE: " + response);
                writer.println();
            }
        } catch (IOException e) {
            log.error("Could not write to validation failure log: {}", e.getMessage());
        }
    }

    private ValidationCaseResult persistAndReturn(ValidationCase vc, ValidationCaseResult result,
                                                   String request, String response, long responseTimeMs) {
        // Update case stats
        vc.setLastResult(result.result());
        vc.setLastRun(LocalDateTime.now());
        vc.setRunCount(vc.getRunCount() + 1);
        if (result.result() == ValidationCase.Result.PASS) vc.setPassCount(vc.getPassCount() + 1);
        else if (result.result() == ValidationCase.Result.FAIL) vc.setFailCount(vc.getFailCount() + 1);

        try {
            dao.save(vc);
            dao.saveRunResult(vc.getId(), result.result(), responseTimeMs,
                request, response, result.mismatches(), result.errorMessage());
        } catch (Exception e) {
            log.error("Could not persist validation result", e);
        }

        if (onResultCallback != null) onResultCallback.accept(result);
        return result;
    }

    private ValidationCaseResult buildErrorResult(ValidationCase vc, String error, long responseTimeMs) {
        vc.setLastErrorMessage(error);
        return new ValidationCaseResult(vc, ValidationCase.Result.ERROR, List.of(), responseTimeMs, null, null, error);
    }

    // ---- Result Record ----

    public record ValidationCaseResult(
        ValidationCase validationCase,
        ValidationCase.Result result,
        List<ValidationCase.FieldMismatch> mismatches,
        long responseTimeMs,
        String requestPayload,
        String responsePayload,
        String errorMessage
    ) {
        public boolean isPassed() { return result == ValidationCase.Result.PASS; }
        public boolean isFailed() { return result == ValidationCase.Result.FAIL; }
        public boolean isError()  { return result == ValidationCase.Result.ERROR; }
    }
}
