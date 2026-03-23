package com.transacsim.metrics;

import com.transacsim.network.ConnectionManager;
import com.transacsim.network.HostConnection;

import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.Consumer;

/**
 * Real-Time Metrics Collector.
 * Aggregates TPS, latency, error rates and connection health
 * from all active connections every second.
 * Publishes MetricSnapshot to registered listeners.
 */
public class MetricsCollector {

    private static MetricsCollector instance;
    private ScheduledExecutorService scheduler;
    private volatile boolean running = false;

    // Per-second rolling window (last 60 seconds)
    private static final int WINDOW_SIZE = 300; // 5 minutes
    private final Deque<MetricSnapshot> history = new ArrayDeque<>();

    // Current second accumulators (reset every second)
    private final AtomicLong currentSent      = new AtomicLong();
    private final AtomicLong currentSuccess   = new AtomicLong();
    private final AtomicLong currentError     = new AtomicLong();
    private final AtomicLong currentTimeout   = new AtomicLong();
    private final AtomicLong currentTotalMs   = new AtomicLong();
    private final AtomicLong currentMinMs     = new AtomicLong(Long.MAX_VALUE);
    private final AtomicLong currentMaxMs     = new AtomicLong(0);
    private final List<Long>  currentTimes    = Collections.synchronizedList(new ArrayList<>());

    // All-time totals
    private final AtomicLong allTimeSent      = new AtomicLong();
    private final AtomicLong allTimeSuccess   = new AtomicLong();
    private final AtomicLong allTimeError     = new AtomicLong();

    private final List<Consumer<MetricSnapshot>> listeners = new CopyOnWriteArrayList<>();

    private MetricsCollector() {}

    public static MetricsCollector getInstance() {
        if (instance == null) instance = new MetricsCollector();
        return instance;
    }

    public void start() {
        if (running) return;
        running = true;
        scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "MetricsCollector");
            t.setDaemon(true);
            return t;
        });
        scheduler.scheduleAtFixedRate(this::collectAndPublish, 1, 1, TimeUnit.SECONDS);
    }

    public void stop() {
        running = false;
        if (scheduler != null) scheduler.shutdownNow();
    }

    // Called from network layer whenever a transaction completes
    public void recordTransaction(long responseTimeMs, boolean success, boolean timeout) {
        currentSent.incrementAndGet();
        allTimeSent.incrementAndGet();
        if (timeout) {
            currentTimeout.incrementAndGet();
            currentError.incrementAndGet();
            allTimeError.incrementAndGet();
        } else if (success) {
            currentSuccess.incrementAndGet();
            allTimeSuccess.incrementAndGet();
            currentTotalMs.addAndGet(responseTimeMs);
            currentTimes.add(responseTimeMs);
            currentMinMs.accumulateAndGet(responseTimeMs, Math::min);
            currentMaxMs.accumulateAndGet(responseTimeMs, Math::max);
        } else {
            currentError.incrementAndGet();
            allTimeError.incrementAndGet();
        }
    }

    private void collectAndPublish() {
        long sent     = currentSent.getAndSet(0);
        long success  = currentSuccess.getAndSet(0);
        long error    = currentError.getAndSet(0);
        long timeout  = currentTimeout.getAndSet(0);
        long totalMs  = currentTotalMs.getAndSet(0);
        long minMs    = currentMinMs.getAndSet(Long.MAX_VALUE);
        long maxMs    = currentMaxMs.getAndSet(0);

        List<Long> times = new ArrayList<>(currentTimes);
        currentTimes.clear();

        double avgMs = success > 0 ? (double) totalMs / success : 0;
        long p95 = percentile(times, 95);
        long p99 = percentile(times, 99);

        // Connection stats
        int activeConnections = ConnectionManager.getInstance().getActiveCount();
        List<ConnectionStat> connStats = new ArrayList<>();
        for (HostConnection conn : ConnectionManager.getInstance().getAllConnections()) {
            connStats.add(new ConnectionStat(
                conn.getProfile().getName(),
                conn.getProfile().getHost() + ":" + conn.getProfile().getPort(),
                conn.getProfile().getMode().name(),
                conn.getProfile().getProtocol().name(),
                conn.isConnected(),
                conn.getPendingRequests()
            ));
        }

        MetricSnapshot snapshot = new MetricSnapshot(
            LocalDateTime.now(),
            sent, success, error, timeout,
            avgMs, minMs == Long.MAX_VALUE ? 0 : minMs, maxMs,
            p95, p99,
            allTimeSent.get(), allTimeSuccess.get(), allTimeError.get(),
            activeConnections, connStats
        );

        synchronized (history) {
            history.addLast(snapshot);
            while (history.size() > WINDOW_SIZE) history.removeFirst();
        }

        for (Consumer<MetricSnapshot> listener : listeners) {
            try { listener.accept(snapshot); }
            catch (Exception ignored) {}
        }
    }

    private long percentile(List<Long> sorted, int pct) {
        if (sorted.isEmpty()) return 0;
        List<Long> s = new ArrayList<>(sorted);
        Collections.sort(s);
        int idx = (int) Math.ceil(pct / 100.0 * s.size()) - 1;
        return s.get(Math.max(0, Math.min(idx, s.size() - 1)));
    }

    public void addListener(Consumer<MetricSnapshot> listener) { listeners.add(listener); }
    public void removeListener(Consumer<MetricSnapshot> listener) { listeners.remove(listener); }

    public List<MetricSnapshot> getHistory() {
        synchronized (history) { return new ArrayList<>(history); }
    }

    public MetricSnapshot getLatest() {
        synchronized (history) { return history.isEmpty() ? null : history.getLast(); }
    }

    public boolean isRunning() { return running; }

    // ---- Data Records ----

    public record ConnectionStat(
        String name, String endpoint, String mode, String protocol,
        boolean connected, long pendingRequests
    ) {}

    public record MetricSnapshot(
        LocalDateTime timestamp,
        long tps, long successTps, long errorTps, long timeoutTps,
        double avgResponseMs, long minResponseMs, long maxResponseMs,
        long p95ResponseMs, long p99ResponseMs,
        long allTimeSent, long allTimeSuccess, long allTimeError,
        int activeConnections,
        List<ConnectionStat> connectionStats
    ) {
        public double successRate() {
            return tps == 0 ? 0 : successTps * 100.0 / tps;
        }
    }
}
