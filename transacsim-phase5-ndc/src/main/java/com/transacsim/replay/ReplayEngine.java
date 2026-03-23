package com.transacsim.replay;

import com.transacsim.model.Transaction;
import com.transacsim.network.HostConnection;
import com.transacsim.protocol.MessageParser;
import com.transacsim.protocol.ParserRegistry;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.Consumer;

/**
 * Transaction Replay Engine.
 *
 * Replays historical transactions with configurable field substitution:
 * - Auto-increment STAN (DE11)
 * - Substitute current date/time (DE7, DE12, DE13)
 * - Keep all other fields exactly as original
 * - Configurable inter-transaction delay
 * - Support for sequential and concurrent replay
 * - Full result tracking and comparison vs original response
 */
public class ReplayEngine {

    private static final Logger log = LogManager.getLogger(ReplayEngine.class);

    private final HostConnection connection;
    private volatile boolean running = false;

    // Configuration
    private boolean substituteSTAN        = true;
    private boolean substituteDateTime    = true;
    private boolean substituteRRN         = false;
    private long    interTxDelayMs        = 0;
    private int     concurrency           = 1;
    private int     repeatCount           = 1;   // repeat each tx N times
    private boolean stopOnFirstError      = false;
    private boolean compareWithOriginal   = false;

    // Counters
    private final AtomicLong sent         = new AtomicLong();
    private final AtomicLong success      = new AtomicLong();
    private final AtomicLong failed       = new AtomicLong();
    private final AtomicLong totalMs      = new AtomicLong();
    private final AtomicInteger stanSeq   = new AtomicInteger(1);

    // Callbacks
    private Consumer<ReplayResult>  onResult;
    private Consumer<ReplayReport>  onComplete;
    private Consumer<String>        onProgress;

    public ReplayEngine(HostConnection connection) {
        this.connection = connection;
    }

    // ---- Public API ----

    /**
     * Replay a list of transactions sequentially.
     */
    public void replaySequential(List<Transaction> transactions) {
        running = true;
        resetCounters();
        long startMs = System.currentTimeMillis();
        List<ReplayResult> results = new ArrayList<>();

        notify("▶ Starting sequential replay: " + transactions.size() + " tx × " + repeatCount + " repeats");

        outer:
        for (int rep = 0; rep < repeatCount; rep++) {
            for (Transaction original : transactions) {
                if (!running) break outer;

                ReplayResult result = replayOne(original);
                results.add(result);
                notifyResult(result);

                if (stopOnFirstError && !result.success()) {
                    notify("✗ Stopped on first error at tx: " + original.getName());
                    break outer;
                }

                if (interTxDelayMs > 0) {
                    try { Thread.sleep(interTxDelayMs); }
                    catch (InterruptedException e) { Thread.currentThread().interrupt(); break outer; }
                }
            }
        }

        running = false;
        ReplayReport report = buildReport(results, startMs);
        notify(String.format("■ Replay complete — Sent: %d | Success: %d | Failed: %d | Avg: %.0fms",
            report.totalSent(), report.successCount(), report.failCount(), report.avgResponseMs()));
        if (onComplete != null) onComplete.accept(report);
    }

    /**
     * Replay concurrently with configurable thread count.
     */
    public void replayConcurrent(List<Transaction> transactions) {
        running = true;
        resetCounters();
        long startMs = System.currentTimeMillis();
        List<ReplayResult> results = Collections.synchronizedList(new ArrayList<>());

        notify("▶ Starting concurrent replay: " + transactions.size() + " tx × " + repeatCount
            + " repeats @ " + concurrency + " threads");

        ExecutorService pool = Executors.newFixedThreadPool(concurrency);
        List<Future<?>> futures = new ArrayList<>();

        for (int rep = 0; rep < repeatCount; rep++) {
            for (Transaction tx : transactions) {
                if (!running) break;
                futures.add(pool.submit(() -> {
                    ReplayResult r = replayOne(tx);
                    results.add(r);
                    notifyResult(r);
                }));
            }
        }

        pool.shutdown();
        try { pool.awaitTermination(30, TimeUnit.MINUTES); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); }

        running = false;
        ReplayReport report = buildReport(results, startMs);
        notify(String.format("■ Concurrent replay complete — %d/%d success (%.1f%%)",
            report.successCount(), report.totalSent(), report.successRate()));
        if (onComplete != null) onComplete.accept(report);
    }

    public void abort() {
        running = false;
        log.warn("Replay aborted");
    }

    // ---- Core replay logic ----

    private ReplayResult replayOne(Transaction original) {
        MessageParser parser = ParserRegistry.getParser(original.getProtocol());
        Transaction modified = applySubstitutions(original.copy());

        String requestPayload = null;
        String responsePayload = null;
        long responseTimeMs = 0;
        boolean success = false;
        String errorMessage = null;
        Map<String, String> responseDiffs = new LinkedHashMap<>();

        try {
            requestPayload = parser.build(modified);

            // ── Wait if the connection is temporarily down (auto-reconnect in progress)
            // Give it up to 90 seconds — covers the full backoff window of the reconnect engine
            if (!connection.isConnected()) {
                log.info("Replay: connection not active, waiting up to 90s for reconnect...");
                boolean recovered = connection.waitUntilConnected(90_000);
                if (!recovered) {
                    sent.incrementAndGet();
                    failed.incrementAndGet();
                    errorMessage = "NOT CONNECTED — connection did not recover in time";
                    log.warn("Replay: giving up on '{}' — connection still down after 90s", original.getName());
                    return new ReplayResult(
                        original, modified, false, 0,
                        requestPayload, null, errorMessage, responseDiffs,
                        LocalDateTime.now()
                    );
                }
                log.info("Replay: connection recovered, resuming '{}'", original.getName());
            }

            long start = System.currentTimeMillis();
            responsePayload = connection.sendAndReceive(
                requestPayload, UUID.randomUUID().toString(),
                connection.getProfile().getReadTimeoutMs()
            );
            responseTimeMs = System.currentTimeMillis() - start;

            sent.incrementAndGet();
            totalMs.addAndGet(responseTimeMs);

            // Parse response
            Transaction responseTx = parser.parse(responsePayload);
            String rc = responseTx.getField("DE39");
            if (rc.isEmpty()) rc = responseTx.getField("RESP_CODE");
            success = "00".equals(rc) || rc.isEmpty();

            if (success) this.success.incrementAndGet();
            else this.failed.incrementAndGet();

            // Compare with original response if requested
            if (compareWithOriginal && original.getResponseFields() != null) {
                for (Map.Entry<String, String> e : original.getResponseFields().entrySet()) {
                    String field = e.getKey();
                    String origValue = e.getValue();
                    String newValue = responseTx.getFields().getOrDefault(field, "");
                    if (!origValue.equals(newValue)) {
                        responseDiffs.put(field, origValue + " → " + newValue);
                    }
                }
            }

        } catch (TimeoutException e) {
            sent.incrementAndGet();
            failed.incrementAndGet();
            errorMessage = "TIMEOUT";
            log.warn("Replay timeout: {}", original.getName());
        } catch (IllegalStateException e) {
            // sendAndReceive() threw "Not connected" — race condition after waitUntilConnected
            // This is transient: mark as error but don't abort the whole replay
            sent.incrementAndGet();
            failed.incrementAndGet();
            errorMessage = "NOT CONNECTED (transient): " + e.getMessage();
            log.warn("Replay: transient 'not connected' for '{}': {}", original.getName(), e.getMessage());
        } catch (Exception e) {
            sent.incrementAndGet();
            failed.incrementAndGet();
            errorMessage = e.getMessage();
            log.error("Replay error: {}", e.getMessage());
        }

        return new ReplayResult(
            original, modified, success, responseTimeMs,
            requestPayload, responsePayload, errorMessage, responseDiffs,
            LocalDateTime.now()
        );
    }

    private Transaction applySubstitutions(Transaction tx) {
        Map<String, String> fields = tx.getFields();

        // STAN substitution (DE11 for ISO8583)
        if (substituteSTAN) {
            String newStan = String.format("%06d", stanSeq.getAndIncrement() % 1000000);
            if (fields.containsKey("DE11")) fields.put("DE11", newStan);
            if (fields.containsKey("STAN"))  fields.put("STAN", newStan);
        }

        // Date/Time substitution
        if (substituteDateTime) {
            LocalDateTime now = LocalDateTime.now();
            // DE7: MMDDhhmmss (10 chars)
            if (fields.containsKey("DE7"))
                fields.put("DE7", now.format(DateTimeFormatter.ofPattern("MMddHHmmss")));
            // DE12: hhmmss (6 chars)
            if (fields.containsKey("DE12"))
                fields.put("DE12", now.format(DateTimeFormatter.ofPattern("HHmmss")));
            // DE13: MMDD (4 chars)
            if (fields.containsKey("DE13"))
                fields.put("DE13", now.format(DateTimeFormatter.ofPattern("MMdd")));
            // SPDH DATE_TIME
            if (fields.containsKey("DATE_TIME"))
                fields.put("DATE_TIME", now.format(DateTimeFormatter.ofPattern("yyMMddHHmmss")));
        }

        // RRN substitution (DE37)
        if (substituteRRN) {
            if (fields.containsKey("DE37")) {
                fields.put("DE37", String.format("%012d", System.currentTimeMillis() % 1_000_000_000_000L));
            }
        }

        tx.setFields(fields);
        return tx;
    }

    private ReplayReport buildReport(List<ReplayResult> results, long startMs) {
        long totalSent = sent.get();
        long successes = success.get();
        long failures = failed.get();
        long elapsed = System.currentTimeMillis() - startMs;
        double avgMs = totalSent > 0 ? (double) totalMs.get() / totalSent : 0;
        double tps = elapsed > 0 ? (totalSent * 1000.0 / elapsed) : 0;

        // Percentile response times
        List<Long> times = results.stream()
            .filter(r -> r.responseTimeMs() > 0)
            .map(ReplayResult::responseTimeMs)
            .sorted().toList();
        long p95 = times.isEmpty() ? 0 : times.get((int)(times.size() * 0.95));
        long p99 = times.isEmpty() ? 0 : times.get((int)(times.size() * 0.99));
        long minMs = times.isEmpty() ? 0 : times.get(0);
        long maxMs = times.isEmpty() ? 0 : times.get(times.size() - 1);

        return new ReplayReport(results, totalSent, successes, failures,
            avgMs, minMs, maxMs, p95, p99, tps, elapsed);
    }

    private void resetCounters() {
        sent.set(0); success.set(0); failed.set(0); totalMs.set(0);
        stanSeq.set(1);
    }

    private void notify(String msg) {
        log.info(msg);
        if (onProgress != null) onProgress.accept(msg);
    }

    private void notifyResult(ReplayResult result) {
        if (onResult != null) onResult.accept(result);
    }

    // ---- Configuration setters (fluent) ----

    public ReplayEngine setSubstituteSTAN(boolean v)      { substituteSTAN = v;      return this; }
    public ReplayEngine setSubstituteDateTime(boolean v)  { substituteDateTime = v;  return this; }
    public ReplayEngine setSubstituteRRN(boolean v)       { substituteRRN = v;       return this; }
    public ReplayEngine setInterTxDelayMs(long ms)        { interTxDelayMs = ms;     return this; }
    public ReplayEngine setConcurrency(int c)             { concurrency = c;         return this; }
    public ReplayEngine setRepeatCount(int r)             { repeatCount = r;         return this; }
    public ReplayEngine setStopOnFirstError(boolean v)    { stopOnFirstError = v;    return this; }
    public ReplayEngine setCompareWithOriginal(boolean v) { compareWithOriginal = v; return this; }
    public ReplayEngine setOnResult(Consumer<ReplayResult> h)  { onResult = h;   return this; }
    public ReplayEngine setOnComplete(Consumer<ReplayReport> h){ onComplete = h;  return this; }
    public ReplayEngine setOnProgress(Consumer<String> h)      { onProgress = h; return this; }

    public boolean isRunning() { return running; }

    // ---- Result Records ----

    public record ReplayResult(
        Transaction original,
        Transaction modified,
        boolean success,
        long responseTimeMs,
        String requestPayload,
        String responsePayload,
        String errorMessage,
        Map<String, String> responseDiffs,
        LocalDateTime executedAt
    ) {}

    public record ReplayReport(
        List<ReplayResult> results,
        long totalSent,
        long successCount,
        long failCount,
        double avgResponseMs,
        long minResponseMs,
        long maxResponseMs,
        long p95ResponseMs,
        long p99ResponseMs,
        double actualTps,
        long durationMs
    ) {
        public double successRate() {
            return totalSent == 0 ? 0 : successCount * 100.0 / totalSent;
        }
    }
}
