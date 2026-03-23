package com.transacsim.validator;

import com.transacsim.model.ValidationCase;
import com.transacsim.network.HostConnection;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

/**
 * Regression Test Runner.
 * Runs an ordered list of ValidationCases sequentially or concurrently,
 * collects all results, and publishes a RegressionReport.
 */
public class RegressionRunner {

    private static final Logger log = LogManager.getLogger(RegressionRunner.class);

    private final HostConnection connection;
    private final ValidationEngine engine;

    private volatile boolean running = false;
    private Consumer<ValidationEngine.ValidationCaseResult> onCaseComplete;
    private Consumer<RegressionReport> onComplete;
    private Consumer<String> onProgress;

    public RegressionRunner(HostConnection connection) {
        this.connection = connection;
        this.engine = new ValidationEngine(connection);
    }

    public void setOnCaseComplete(Consumer<ValidationEngine.ValidationCaseResult> handler) {
        this.onCaseComplete = handler;
        this.engine.setOnResultCallback(handler);
    }

    public void setOnComplete(Consumer<RegressionReport> handler) {
        this.onComplete = handler;
    }

    public void setOnProgress(Consumer<String> handler) {
        this.onProgress = handler;
    }

    /**
     * Run all cases sequentially (ordered regression).
     */
    public void runSequential(List<ValidationCase> cases) {
        running = true;
        List<ValidationEngine.ValidationCaseResult> results = new ArrayList<>();
        LocalDateTime start = LocalDateTime.now();

        notify("Starting regression: " + cases.size() + " cases");

        for (int i = 0; i < cases.size(); i++) {
            if (!running) {
                notify("Regression aborted at case " + (i + 1));
                break;
            }
            ValidationCase vc = cases.get(i);
            notify(String.format("[%d/%d] Running: %s", i + 1, cases.size(), vc.getName()));

            ValidationEngine.ValidationCaseResult result = engine.runCase(vc);
            results.add(result);

            notify(String.format("  → %s | %dms | Mismatches: %d",
                result.result(), result.responseTimeMs(), result.mismatches().size()));
        }

        running = false;
        RegressionReport report = buildReport(results, start);
        notify(String.format("Regression complete: %d/%d passed (%.1f%%)",
            report.passCount(), results.size(), report.passRate()));

        if (onComplete != null) onComplete.accept(report);
    }

    /**
     * Run all cases in parallel (concurrent regression).
     */
    public void runConcurrent(List<ValidationCase> cases, int concurrency) {
        running = true;
        LocalDateTime start = LocalDateTime.now();
        notify("Starting concurrent regression: " + cases.size() + " cases @ concurrency=" + concurrency);

        ExecutorService pool = Executors.newFixedThreadPool(concurrency);
        List<Future<ValidationEngine.ValidationCaseResult>> futures = new ArrayList<>();
        List<ValidationEngine.ValidationCaseResult> results = Collections.synchronizedList(new ArrayList<>());

        for (ValidationCase vc : cases) {
            if (!running) break;
            futures.add(pool.submit(() -> {
                ValidationEngine.ValidationCaseResult r = engine.runCase(vc);
                results.add(r);
                notify("  ✓ " + vc.getName() + " → " + r.result());
                return r;
            }));
        }

        pool.shutdown();
        try { pool.awaitTermination(10, TimeUnit.MINUTES); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); }

        running = false;
        RegressionReport report = buildReport(results, start);
        notify(String.format("Concurrent regression complete: %d/%d passed (%.1f%%)",
            report.passCount(), results.size(), report.passRate()));

        if (onComplete != null) onComplete.accept(report);
    }

    public void abort() {
        running = false;
        log.warn("Regression aborted by user");
    }

    private RegressionReport buildReport(List<ValidationEngine.ValidationCaseResult> results, LocalDateTime start) {
        int pass = 0, fail = 0, error = 0;
        long totalMs = 0;
        long minMs = Long.MAX_VALUE, maxMs = 0;

        for (ValidationEngine.ValidationCaseResult r : results) {
            switch (r.result()) {
                case PASS -> pass++;
                case FAIL -> fail++;
                case ERROR -> error++;
            }
            totalMs += r.responseTimeMs();
            if (r.responseTimeMs() > 0) {
                minMs = Math.min(minMs, r.responseTimeMs());
                maxMs = Math.max(maxMs, r.responseTimeMs());
            }
        }

        double avgMs = results.isEmpty() ? 0 : (double) totalMs / results.size();
        return new RegressionReport(results, start, LocalDateTime.now(),
            pass, fail, error, avgMs, minMs == Long.MAX_VALUE ? 0 : minMs, maxMs);
    }

    private void notify(String msg) {
        log.info(msg);
        if (onProgress != null) onProgress.accept(msg);
    }

    public boolean isRunning() { return running; }

    // ---- Report ----

    public record RegressionReport(
        List<ValidationEngine.ValidationCaseResult> results,
        LocalDateTime startTime,
        LocalDateTime endTime,
        int passCount,
        int failCount,
        int errorCount,
        double avgResponseMs,
        long minResponseMs,
        long maxResponseMs
    ) {
        public int totalCount() { return results.size(); }
        public double passRate() { return totalCount() == 0 ? 0 : (passCount * 100.0 / totalCount()); }
        public long durationMs() {
            return java.time.Duration.between(startTime, endTime).toMillis();
        }
    }
}
