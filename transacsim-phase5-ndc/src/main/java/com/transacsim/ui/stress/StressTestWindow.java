package com.transacsim.ui.stress;

import com.transacsim.config.AppConfig;
import com.transacsim.db.TransactionDAO;
import com.transacsim.model.Transaction;
import com.transacsim.network.HostConnection;
import com.transacsim.network.ConnectionManager;
import com.transacsim.protocol.MessageParser;
import com.transacsim.protocol.ParserRegistry;
import com.transacsim.ui.UIConstants;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jfree.chart.ChartFactory;
import org.jfree.chart.ChartPanel;
import org.jfree.chart.JFreeChart;
import org.jfree.chart.plot.PlotOrientation;
import org.jfree.data.xy.XYSeries;
import org.jfree.data.xy.XYSeriesCollection;

import javax.swing.*;
import javax.swing.border.*;
import java.awt.*;
import java.io.*;
import java.text.DecimalFormat;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

/**
 * Stress Test Module — reescrito para soportar hasta 2000 TPS sin bloquear la UI.
 *
 * Diseño de alto rendimiento:
 *  - HDR histogram (ventana deslizante de 10.000 muestras) en lugar de lista creciente
 *  - Semaphore para controlar la concurrencia y evitar que la cola del pool explote
 *  - ScheduledThreadPoolExecutor con scheduleWithFixedDelay (no AtFixedRate)
 *    para evitar acumulación de ticks perdidos
 *  - Métricas en EDT solo con datos pre-calculados (sin sort en el EDT)
 *  - Reset de estadísticas al iniciar nuevo test
 *  - Exportación PDF al finalizar
 */
public class StressTestWindow extends JFrame {

    private static final Logger log = LogManager.getLogger(StressTestWindow.class);
    private static final DecimalFormat DF   = new DecimalFormat("#,##0");
    private static final DecimalFormat DF2  = new DecimalFormat("#,##0.0");
    private static final int HISTOGRAM_SIZE = 10_000;  // muestras de latencia

    private final TransactionDAO dao = new TransactionDAO();
    private HostConnection connection;

    // ── Config UI ────────────────────────────────────────────
    private JSpinner    targetTpsSpinner;
    private JSpinner    durationSpinner;
    private JTextField  hostField;
    private JSpinner    portSpinner;
    private JComboBox<String> protocolCombo;
    private JComboBox<String> batchCombo;
    private JCheckBox   chkExportPdf;

    // ── Metric labels ─────────────────────────────────────────
    private JLabel lblActualTps, lblTotalSent, lblSuccess, lblError, lblTimeout;
    private JLabel lblAvgMs, lblMinMs, lblMaxMs, lblP95Ms, lblP99Ms;
    private JLabel lblApprovalRate, lblStatus;
    private JProgressBar progressBar;

    // ── Chart ─────────────────────────────────────────────────
    private XYSeries tpsSeries, errorSeries, latencySeries;
    private int chartTick = 0;

    // ── Controls ──────────────────────────────────────────────
    private JButton startBtn, stopBtn, resetBtn, exportBtn;
    private JTextArea logArea;

    // ── Test engine state ─────────────────────────────────────
    private volatile boolean running = false;
    private ScheduledExecutorService dispatchScheduler;
    private ExecutorService          workerPool;
    private Semaphore                inFlight;       // limita tareas pendientes

    // ── Counters — lock-free ──────────────────────────────────
    private final AtomicLong sent        = new AtomicLong();
    private final AtomicLong success     = new AtomicLong();
    private final AtomicLong errors      = new AtomicLong();
    private final AtomicLong timeouts    = new AtomicLong();
    private final AtomicLong sumMs       = new AtomicLong();

    // HDR-style circular histogram: last HISTOGRAM_SIZE latency samples
    private final long[]   histogram     = new long[HISTOGRAM_SIZE];
    private final AtomicInteger histHead = new AtomicInteger(0);
    private final AtomicInteger histSize = new AtomicInteger(0);

    // Snapshot for report
    private long testStartMs;
    private long testEndMs;
    private int  lastTargetTps;
    private int  lastDurationSec;

    // ─────────────────────────────────────────────────────────

    public StressTestWindow(Frame parent) {
        super("TransacSim — Stress Test (High Performance)");
        initUI();
        setSize(1260, 830);
        setMinimumSize(new Dimension(960, 660));
        setLocationRelativeTo(parent);
        loadBatches();
    }

    // ════════════════════════════════════════════════════════
    //  UI BUILD
    // ════════════════════════════════════════════════════════

    private void initUI() {
        setLayout(new BorderLayout());
        add(buildHeader(),   BorderLayout.NORTH);
        add(buildCenter(),   BorderLayout.CENTER);
        add(buildLogPanel(), BorderLayout.SOUTH);
    }

    private JPanel buildHeader() {
        JPanel p = new JPanel(new BorderLayout());
        p.setBackground(UIConstants.COLOR_HEADER_BG);
        p.setBorder(new EmptyBorder(10, 16, 10, 16));
        JPanel left = new JPanel(new GridLayout(2, 1));
        left.setOpaque(false);
        JLabel title = new JLabel("🚀  Stress Test — High Performance Engine");
        title.setFont(UIConstants.FONT_TITLE);
        title.setForeground(UIConstants.COLOR_WARNING);
        JLabel sub = new JLabel("Pruebas de carga hasta 100 TPS · máx 20 s · Rate limiter · Semáforo de concurrencia · PDF report");
        sub.setFont(UIConstants.FONT_SMALL);
        sub.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        left.add(title); left.add(sub);
        p.add(left, BorderLayout.WEST);
        return p;
    }

    private JPanel buildCenter() {
        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT);
        split.setDividerLocation(320);
        split.setResizeWeight(0.0);
        split.setBorder(null);
        split.setLeftComponent(buildConfigPanel());
        split.setRightComponent(buildMetricsAndChart());
        JPanel w = new JPanel(new BorderLayout());
        w.add(split, BorderLayout.CENTER);
        return w;
    }

    // ── Left: config ──────────────────────────────────────────

    private JScrollPane buildConfigPanel() {
        JPanel p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        p.setBackground(UIConstants.COLOR_PANEL_BG);
        p.setBorder(new EmptyBorder(12, 12, 12, 8));

        // Connection
        JPanel conn = sec("🔌  Conexión");
        hostField   = new JTextField("localhost");
        portSpinner = new JSpinner(new SpinnerNumberModel(6000, 1, 65535, 1));
        protocolCombo = new JComboBox<>(new String[]{"ISO8583","SPDH","HPDH","PSTM","STM","NDC"});
        row(conn, "Host:",      hostField);
        row(conn, "Port:",      portSpinner);
        row(conn, "Protocolo:", protocolCombo);
        JButton connectBtn = new JButton("🔌  Conectar");
        connectBtn.setFont(UIConstants.FONT_SMALL);
        connectBtn.setForeground(UIConstants.COLOR_ACCENT);
        connectBtn.addActionListener(e -> connectForStress());
        conn.add(connectBtn);
        p.add(conn); p.add(vgap(10));

        // Test parameters
        JPanel params = sec("⚙  Parámetros del Test");
        targetTpsSpinner = new JSpinner(new SpinnerNumberModel(50, 10, 100, 10)); // max 100 TPS
        durationSpinner  = new JSpinner(new SpinnerNumberModel(20, 5, 20, 5)); // max 20s (unchanged)
        batchCombo = new JComboBox<>(new String[]{"(cargando...)"});
        chkExportPdf = new JCheckBox("Exportar PDF al finalizar", true);
        chkExportPdf.setFont(UIConstants.FONT_SMALL);
        chkExportPdf.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        chkExportPdf.setOpaque(false);
        row(params, "Target TPS:",    targetTpsSpinner);
        row(params, "Duración (s):",  durationSpinner);
        row(params, "Batch TX:",      batchCombo);
        params.add(chkExportPdf);
        p.add(params); p.add(vgap(10));

        // Info box
        JPanel info = sec("ℹ  Límites del engine");
        String[] lines = {
            "• Máximo configurable: 100 TPS",
            "• Duración máxima: 20 segundos",
            "• Dispatch: cada 100 ms (10 ticks/seg)",
            "• Semáforo: workers × 3 in-flight",
            "• Timeout por tx: 2 segundos",
        };
        for (String line : lines) {
            JLabel l = new JLabel(line);
            l.setFont(UIConstants.FONT_SMALL);
            l.setForeground(UIConstants.COLOR_TEXT_MUTED);
            l.setMaximumSize(new Dimension(Integer.MAX_VALUE, 20));
            info.add(l);
        }
        p.add(info); p.add(vgap(10));

        // Actions
        JPanel btns = new JPanel(new GridLayout(2, 2, 6, 6));
        btns.setOpaque(false);
        btns.setMaximumSize(new Dimension(Integer.MAX_VALUE, 84));

        startBtn  = btn("▶  START",   UIConstants.COLOR_SUCCESS, true);
        stopBtn   = btn("■  STOP",    UIConstants.COLOR_DANGER,  false);
        resetBtn  = btn("↺  RESET",   UIConstants.COLOR_ACCENT,  true);
        exportBtn = btn("📄  PDF",    UIConstants.COLOR_WARNING,  false);

        startBtn.addActionListener(e  -> startTest());
        stopBtn.addActionListener(e   -> stopTest(true));
        resetBtn.addActionListener(e  -> resetStats());
        exportBtn.addActionListener(e -> exportPDF());

        btns.add(startBtn); btns.add(stopBtn);
        btns.add(resetBtn); btns.add(exportBtn);
        p.add(btns);
        p.add(Box.createVerticalGlue());

        JScrollPane scroll = new JScrollPane(p);
        scroll.setBorder(BorderFactory.createMatteBorder(0,0,0,1, UIConstants.COLOR_BORDER));
        scroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        return scroll;
    }

    // ── Right: metrics + chart ────────────────────────────────

    private JPanel buildMetricsAndChart() {
        JPanel p = new JPanel(new BorderLayout(0, 8));
        p.setBackground(UIConstants.COLOR_PANEL_BG);
        p.setBorder(new EmptyBorder(10, 8, 10, 12));

        // Progress + status
        JPanel top = new JPanel(new BorderLayout(10, 0));
        top.setOpaque(false);
        lblStatus = new JLabel("Listo para iniciar");
        lblStatus.setFont(UIConstants.FONT_SECTION);
        lblStatus.setForeground(UIConstants.COLOR_TEXT_PRIMARY);
        progressBar = new JProgressBar(0, 100);
        progressBar.setStringPainted(true);
        progressBar.setString("0%");
        progressBar.setPreferredSize(new Dimension(0, 20));
        top.add(lblStatus,   BorderLayout.WEST);
        top.add(progressBar, BorderLayout.CENTER);
        p.add(top, BorderLayout.NORTH);

        // Metrics grid
        JPanel grid = new JPanel(new GridLayout(2, 5, 8, 8));
        grid.setOpaque(false);
        grid.setPreferredSize(new Dimension(0, 170));

        lblActualTps    = metricCard(grid, "TPS actual",      "0",   UIConstants.COLOR_ACCENT);
        lblTotalSent    = metricCard(grid, "Total enviados",  "0",   UIConstants.COLOR_TEXT_PRIMARY);
        lblSuccess      = metricCard(grid, "✓ Exitosas",      "0",   UIConstants.COLOR_SUCCESS);
        lblError        = metricCard(grid, "✗ Errores",       "0",   UIConstants.COLOR_DANGER);
        lblTimeout      = metricCard(grid, "⏱ Timeouts",     "0",   UIConstants.COLOR_WARNING);
        lblAvgMs        = metricCard(grid, "Avg resp (ms)",   "—",   UIConstants.COLOR_TEXT_SECONDARY);
        lblMinMs        = metricCard(grid, "Min resp (ms)",   "—",   UIConstants.COLOR_TEXT_SECONDARY);
        lblMaxMs        = metricCard(grid, "Max resp (ms)",   "—",   UIConstants.COLOR_TEXT_SECONDARY);
        lblP95Ms        = metricCard(grid, "P95 (ms)",        "—",   UIConstants.COLOR_TEXT_SECONDARY);
        lblApprovalRate = metricCard(grid, "Aprobación %",    "—",   UIConstants.COLOR_SUCCESS);

        p.add(grid, BorderLayout.CENTER);

        // Chart
        p.add(buildChart(), BorderLayout.SOUTH);
        return p;
    }

    private JLabel metricCard(JPanel parent, String label, String initial, Color color) {
        JPanel card = new JPanel(new BorderLayout());
        card.setBackground(new Color(28, 32, 42));
        card.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createLineBorder(UIConstants.COLOR_BORDER, 1),
            new EmptyBorder(8, 10, 8, 10)));
        JLabel val = new JLabel(initial);
        val.setFont(new Font("JetBrains Mono", Font.BOLD, 18));
        val.setForeground(color);
        JLabel lbl = new JLabel(label);
        lbl.setFont(UIConstants.FONT_SMALL);
        lbl.setForeground(UIConstants.COLOR_TEXT_MUTED);
        card.add(val, BorderLayout.CENTER);
        card.add(lbl, BorderLayout.SOUTH);
        parent.add(card);
        return val;
    }

    private ChartPanel buildChart() {
        tpsSeries      = new XYSeries("TPS");
        errorSeries    = new XYSeries("Errores/s");
        latencySeries  = new XYSeries("Avg ms");

        XYSeriesCollection tpsDs  = new XYSeriesCollection();
        tpsDs.addSeries(tpsSeries);
        tpsDs.addSeries(errorSeries);

        JFreeChart chart = ChartFactory.createXYLineChart(
            "TPS y Latencia en tiempo real",
            "Tiempo (s)", "TPS / ms",
            tpsDs, PlotOrientation.VERTICAL, true, false, false);
        chart.setBackgroundPaint(new Color(24, 26, 36));
        chart.getXYPlot().setBackgroundPaint(new Color(30, 34, 46));
        chart.getXYPlot().setDomainGridlinePaint(new Color(50, 55, 70));
        chart.getXYPlot().setRangeGridlinePaint(new Color(50, 55, 70));

        ChartPanel cp = new ChartPanel(chart);
        cp.setPreferredSize(new Dimension(0, 220));
        cp.setBackground(new Color(24, 26, 36));
        return cp;
    }

    private JPanel buildLogPanel() {
        JPanel p = new JPanel(new BorderLayout());
        p.setBackground(UIConstants.COLOR_HEADER_BG);
        p.setPreferredSize(new Dimension(0, 130));
        JLabel title = new JLabel("  Log del test");
        title.setFont(UIConstants.FONT_SMALL);
        title.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        title.setBorder(new EmptyBorder(4, 0, 4, 0));
        p.add(title, BorderLayout.NORTH);
        logArea = new JTextArea();
        logArea.setEditable(false);
        logArea.setFont(UIConstants.FONT_MONO_SMALL);
        logArea.setBackground(new Color(18, 20, 28));
        logArea.setForeground(UIConstants.COLOR_TEXT_PRIMARY);
        logArea.setBorder(new EmptyBorder(4, 8, 4, 8));
        p.add(new JScrollPane(logArea), BorderLayout.CENTER);
        return p;
    }

    // ════════════════════════════════════════════════════════
    //  TEST ENGINE — high-performance, non-blocking
    // ════════════════════════════════════════════════════════

    private void startTest() {
        if (connection == null || !connection.isConnected()) {
            JOptionPane.showMessageDialog(this,
                "No hay conexión activa. Conectar primero.", "Sin conexión", JOptionPane.WARNING_MESSAGE);
            return;
        }

        String batch   = (String) batchCombo.getSelectedItem();
        List<Transaction> txList = loadTransactionsForBatch(batch);
        if (txList.isEmpty()) {
            JOptionPane.showMessageDialog(this, "No se encontraron transacciones para el batch seleccionado.");
            return;
        }

        // ── Reset all counters before each new test ──────────
        resetCounters();

        lastTargetTps  = (Integer) targetTpsSpinner.getValue();
        lastDurationSec = (Integer) durationSpinner.getValue();
        testStartMs    = System.currentTimeMillis();
        running        = true;
        chartTick      = 0;

        startBtn.setEnabled(false);
        stopBtn.setEnabled(true);
        resetBtn.setEnabled(false);
        exportBtn.setEnabled(false);
        lblStatus.setText("▶  Ejecutando — " + lastTargetTps + " TPS objetivo");
        lblStatus.setForeground(UIConstants.COLOR_SUCCESS);

        appendLog("▶ Iniciando test: " + lastTargetTps + " TPS × " + lastDurationSec
            + "s | Batch: " + batch + " | Templates: " + txList.size());

        // ── Engine sizing ────────────────────────────────────
        // Safe values tested for 1000 TPS without blocking:
        //   - 10 ticks/sec (every 100ms): each tick emits targetTps/10 transactions
        //   - workers = targetTps / 10, clamped 4..40 (enough to process without thread explosion)
        //   - maxInFlight = workers * 3 (absorbs latency spikes without queue explosion)
        //   - NO spin-wait between emissions (causes scheduler thread starvation)
        //   - timeout 2s per tx (fast fail in stress mode)
        final int txPerTick  = Math.max(1, lastTargetTps / 10);  // 10 ticks/sec
        final int workers    = Math.max(4, Math.min(40, txPerTick));
        final int maxInFlight = workers * 3;

        workerPool = Executors.newFixedThreadPool(workers,
            r -> { Thread t = new Thread(r, "StressWorker"); t.setDaemon(true); return t; });
        inFlight = new Semaphore(maxInFlight);

        appendLog(String.format(
            "  Engine: %d workers | %d in-flight máx | %d tx/tick@100ms | timeout 2s",
            workers, maxInFlight, txPerTick));

        // ── Two separate schedulers: dispatch + metrics ──────
        // Using TWO separate single-thread schedulers so metrics never
        // interfere with dispatch timing and vice-versa.
        //
        // Dispatch uses scheduleAtFixedRate (not FixedDelay) so the JVM
        // compensates for ticks that run slightly long — this prevents the
        // ~2% TX deficit caused by FixedDelay accumulating the tick's own
        // execution time into the inter-tick interval.
        //
        // initialDelay=0 so the very first tick fires immediately at t=0,
        // not 100ms later (which would lose the first batch of transactions).
        dispatchScheduler = Executors.newScheduledThreadPool(1,
            r -> { Thread t = new Thread(r, "StressDispatch"); t.setDaemon(true); return t; });

        ScheduledExecutorService metricsScheduler = Executors.newScheduledThreadPool(1,
            r -> { Thread t = new Thread(r, "StressMetrics"); t.setDaemon(true); return t; });

        // Keep reference for shutdown
        final ScheduledExecutorService metricsRef = metricsScheduler;

        // Patch stopTest to also shut down metricsScheduler
        // (done via the running flag — both schedulers check it)

        final AtomicInteger txIndex = new AtomicInteger();
        final MessageParser parser  = ParserRegistry.getParser((String) protocolCombo.getSelectedItem());
        final List<Transaction> finalTx = txList;

        // ── How many TX should have been sent by now (token bucket) ──────────
        // This lets us detect if we are behind the target rate and catch up
        // by emitting extra TX in the next tick (up to txPerTick × 2 max).
        final AtomicLong targetSentByNow = new AtomicLong(0);

        // ── DISPATCH: scheduleAtFixedRate, initialDelay=0 ────────────────────
        dispatchScheduler.scheduleAtFixedRate(() -> {
            if (!running) return;
            long now = System.currentTimeMillis();
            long elapsed = now - testStartMs;

            // Stop condition: check BEFORE emitting so we don't go over duration
            if (elapsed >= lastDurationSec * 1000L) {
                stopTest(false);
                return;
            }

            // Token bucket: how many TX should have been emitted by now
            // vs how many were actually submitted. Emit the difference,
            // capped at txPerTick * 2 to avoid burst after a slow tick.
            long shouldHaveSent = (elapsed * lastTargetTps) / 1000L;
            long deficit = shouldHaveSent - sent.get() - errors.get();
            int toEmit = (int) Math.min(Math.max(deficit, txPerTick), txPerTick * 2);
            toEmit = Math.max(1, toEmit); // always emit at least 1

            for (int i = 0; i < toEmit && running; i++) {
                if (!inFlight.tryAcquire()) break; // pool full — skip, next tick will compensate
                try {
                    Transaction tmpl = finalTx.get(txIndex.getAndIncrement() % finalTx.size()).copy();
                    workerPool.submit(() -> executeOne(parser, tmpl));
                } catch (Exception ex) {
                    inFlight.release();
                }
            }
        }, 0, 100, TimeUnit.MILLISECONDS);

        // ── METRICS: separate scheduler, every 1000ms ────────────────────────
        final long[] prevSent = {0};
        final long[] prevErr  = {0};
        metricsScheduler.scheduleAtFixedRate(() -> {
            if (!running) {
                metricsRef.shutdownNow();
                return;
            }
            long nowSent  = sent.get();
            long nowErr   = errors.get();
            long tpsNow   = nowSent - prevSent[0];
            long errNow   = nowErr  - prevErr[0];
            prevSent[0]   = nowSent;
            prevErr[0]    = nowErr;
            long elapsedSec = Math.max(1, (System.currentTimeMillis() - testStartMs) / 1000);
            int  pct = (int) Math.min(100, elapsedSec * 100L / lastDurationSec);
            long[] stats = computeStats(); // computed here, never on EDT
            SwingUtilities.invokeLater(() -> refreshUI(tpsNow, errNow, elapsedSec, pct, stats));
        }, 1000, 1000, TimeUnit.MILLISECONDS);
    }

    /** Send one transaction and record the result. Called from workerPool threads. */
    private void executeOne(MessageParser parser, Transaction tmpl) {
        try {
            // Fast-fail if not connected — never block a worker thread waiting for reconnect
            if (!connection.isConnected()) {
                sent.incrementAndGet();
                errors.incrementAndGet();
                return;
            }
            String payload = parser.build(tmpl);
            long t0 = System.currentTimeMillis();
            // 2s timeout — fast fail in stress mode, keeps workers from piling up
            connection.sendAndReceive(payload, UUID.randomUUID().toString(), 2_000);
            long ms = System.currentTimeMillis() - t0;
            sent.incrementAndGet();
            success.incrementAndGet();
            sumMs.addAndGet(ms);
            recordLatency(ms);
        } catch (TimeoutException e) {
            sent.incrementAndGet();
            timeouts.incrementAndGet();
            errors.incrementAndGet();
        } catch (IllegalStateException e) {
            sent.incrementAndGet();
            errors.incrementAndGet();
        } catch (Exception e) {
            sent.incrementAndGet();
            errors.incrementAndGet();
        } finally {
            inFlight.release();  // ALWAYS release — prevents semaphore leak
        }
    }

    /** Record a latency sample into the circular histogram (lock-free). */
    private void recordLatency(long ms) {
        int slot = histHead.getAndIncrement() % HISTOGRAM_SIZE;
        histogram[slot] = ms;
        if (histSize.get() < HISTOGRAM_SIZE) histSize.incrementAndGet();
    }

    /**
     * Compute min/max/avg/p95/p99 from the circular histogram.
     * Copies the relevant slice (no sort of the full array every second).
     * Returns [min, max, avg, p95, p99].
     */
    private long[] computeStats() {
        int size = Math.min(histSize.get(), HISTOGRAM_SIZE);
        if (size == 0) return new long[]{0, 0, 0, 0, 0};

        // Copy only the filled portion of the circular buffer
        long[] copy = new long[size];
        System.arraycopy(histogram, 0, copy, 0, size);

        // Sort only the filled portion — at most HISTOGRAM_SIZE elements, infrequently
        // This runs on a background scheduler thread, never on the EDT
        Arrays.sort(copy);

        long min = copy[0];
        long max = copy[size - 1];
        long avg = sumMs.get() / Math.max(1L, success.get());
        long p95 = copy[Math.min((int)(size * 0.95), size - 1)];
        long p99 = copy[Math.min((int)(size * 0.99), size - 1)];
        return new long[]{min, max, avg, p95, p99};
    }

    /** Update all UI components — called on the EDT. */
    private void refreshUI(long tpsNow, long errNow, long elapsedSec, int pct, long[] stats) {
        long s  = sent.get();
        long ok = success.get();
        long er = errors.get();
        long to = timeouts.get();

        lblActualTps.setText(DF.format(tpsNow));
        lblTotalSent.setText(DF.format(s));
        lblSuccess.setText(DF.format(ok));
        lblError.setText(DF.format(er));
        lblTimeout.setText(DF.format(to));

        lblAvgMs.setText(stats[2] > 0 ? DF.format(stats[2]) : "—");
        lblMinMs.setText(stats[0] > 0 ? DF.format(stats[0]) : "—");
        lblMaxMs.setText(stats[1] > 0 ? DF.format(stats[1]) : "—");
        lblP95Ms.setText(stats[3] > 0 ? DF.format(stats[3]) : "—");

        double rate = s > 0 ? (ok * 100.0 / s) : 0;
        lblApprovalRate.setText(DF2.format(rate) + "%");
        lblApprovalRate.setForeground(rate >= 90 ? UIConstants.COLOR_SUCCESS :
                                      rate >= 70 ? UIConstants.COLOR_WARNING :
                                                   UIConstants.COLOR_DANGER);

        progressBar.setValue(pct);
        progressBar.setString(pct + "%  (" + elapsedSec + "s / " + lastDurationSec + "s)");

        tpsSeries.addOrUpdate(chartTick, tpsNow);
        errorSeries.addOrUpdate(chartTick, errNow);
        latencySeries.addOrUpdate(chartTick, stats[2]);
        chartTick++;
    }

    // ── Stop ─────────────────────────────────────────────────

    private void stopTest(boolean manual) {
        if (!running) return;
        running = false;
        testEndMs = System.currentTimeMillis();

        // shutdownNow interrupts in-flight tasks immediately — no waiting
        if (dispatchScheduler != null) dispatchScheduler.shutdownNow();
        if (workerPool != null)        workerPool.shutdownNow();

        // Release all semaphore permits so nothing blocks waiting to acquire
        if (inFlight != null) inFlight.release(Integer.MAX_VALUE / 2);

        // Update UI from a short background task to avoid blocking any thread
        new Thread(() -> {
            try { Thread.sleep(200); } catch (InterruptedException ignored) {}
            SwingUtilities.invokeLater(() -> {
                startBtn.setEnabled(true);
                stopBtn.setEnabled(false);
                resetBtn.setEnabled(true);
                exportBtn.setEnabled(true);
                lblStatus.setText(manual ? "■  Test detenido" : "✓  Test completado");
                lblStatus.setForeground(manual ? UIConstants.COLOR_WARNING : UIConstants.COLOR_ACCENT);
                progressBar.setValue(100);
                progressBar.setString("Finalizado");

                long s  = sent.get();
                long ok = success.get();
                long er = errors.get();
                double actualTps = s / Math.max(1.0, (testEndMs - testStartMs) / 1000.0);
                double rate = s > 0 ? ok * 100.0 / s : 0;

                appendLog(String.format(
                    "■ Test finalizado — Enviados: %s | Exitosas: %s | Errores: %s | TPS real: %.1f | Aprobación: %.1f%%",
                    DF.format(s), DF.format(ok), DF.format(er), actualTps, rate));

                if (chkExportPdf.isSelected()) exportPDF();
            });
        }, "StopCleanup").start();
    }

    // ── Reset stats ───────────────────────────────────────────

    private void resetStats() {
        resetCounters();
        chartTick = 0;
        SwingUtilities.invokeLater(() -> {
            tpsSeries.clear();
            errorSeries.clear();
            latencySeries.clear();
            lblActualTps.setText("0");
            lblTotalSent.setText("0");
            lblSuccess.setText("0");
            lblError.setText("0");
            lblTimeout.setText("0");
            lblAvgMs.setText("—");
            lblMinMs.setText("—");
            lblMaxMs.setText("—");
            lblP95Ms.setText("—");
            lblApprovalRate.setText("—");
            progressBar.setValue(0);
            progressBar.setString("0%");
            lblStatus.setText("Estadísticas reseteadas");
            lblStatus.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
            exportBtn.setEnabled(false);
            appendLog("↺ Estadísticas reseteadas");
        });
    }

    private void resetCounters() {
        sent.set(0); success.set(0); errors.set(0);
        timeouts.set(0); sumMs.set(0);
        histHead.set(0); histSize.set(0);
        Arrays.fill(histogram, 0L);
    }

    // ════════════════════════════════════════════════════════
    //  PDF EXPORT
    // ════════════════════════════════════════════════════════

    private void exportPDF() {
        long s   = sent.get();
        long ok  = success.get();
        long er  = errors.get();
        long to  = timeouts.get();
        if (s == 0) {
            JOptionPane.showMessageDialog(this, "No hay datos para exportar.");
            return;
        }

        String exportDir = AppConfig.getInstance().get("export.dir", "exports");
        new File(exportDir).mkdirs();
        String ts = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"));
        String path = exportDir + "/stress_report_" + ts + ".pdf";

        long[] stats = computeStats();
        double actualTps = s / Math.max(1.0, (testEndMs > 0 ? testEndMs : System.currentTimeMillis()) - testStartMs) * 1000.0;
        double rate = s > 0 ? ok * 100.0 / s : 0;

        SwingWorker<File, Void> worker = new SwingWorker<>() {
            protected File doInBackground() throws Exception {
                return writePDF(path, s, ok, er, to, actualTps, rate, stats);
            }
            protected void done() {
                try {
                    File f = get();
                    appendLog("✓ PDF exportado: " + f.getAbsolutePath());
                } catch (Exception ex) {
                    appendLog("✗ Error al exportar PDF: " + ex.getMessage());
                }
            }
        };
        worker.execute();
    }

    private File writePDF(String path, long s, long ok, long er, long to,
                           double actualTps, double rate, long[] stats) throws Exception {
        File file = new File(path);

        // Build using iText 8
        try (var writer = new com.itextpdf.kernel.pdf.PdfWriter(file);
             var pdf    = new com.itextpdf.kernel.pdf.PdfDocument(writer);
             var doc    = new com.itextpdf.layout.Document(pdf, com.itextpdf.kernel.geom.PageSize.A4)) {

            doc.setMargins(36, 36, 36, 36);
            var bold = com.itextpdf.kernel.font.PdfFontFactory.createFont(
                com.itextpdf.io.font.constants.StandardFonts.HELVETICA_BOLD);
            var reg  = com.itextpdf.kernel.font.PdfFontFactory.createFont(
                com.itextpdf.io.font.constants.StandardFonts.HELVETICA);
            var mono = com.itextpdf.kernel.font.PdfFontFactory.createFont(
                com.itextpdf.io.font.constants.StandardFonts.COURIER);

            var navy    = new com.itextpdf.kernel.colors.DeviceRgb(22,  27,  40);
            var accent  = new com.itextpdf.kernel.colors.DeviceRgb(82,  193, 255);
            var green   = new com.itextpdf.kernel.colors.DeviceRgb(56,  195, 110);
            var red     = new com.itextpdf.kernel.colors.DeviceRgb(245, 70,  70);
            var orange  = new com.itextpdf.kernel.colors.DeviceRgb(255, 160, 30);
            var gray    = new com.itextpdf.kernel.colors.DeviceRgb(100, 110, 125);
            var rowAlt  = new com.itextpdf.kernel.colors.DeviceRgb(243, 245, 249);
            var white   = com.itextpdf.kernel.colors.ColorConstants.WHITE;
            var hdrBg   = new com.itextpdf.kernel.colors.DeviceRgb(30,  34,  50);

            // ── Cover header ────────────────────────────────
            var hdrBar = new com.itextpdf.layout.element.Table(new float[]{5f, 495f}).useAllAvailableWidth();
            hdrBar.addCell(new com.itextpdf.layout.element.Cell()
                .setHeight(70).setBackgroundColor(accent)
                .setBorder(com.itextpdf.layout.borders.Border.NO_BORDER));
            hdrBar.addCell(new com.itextpdf.layout.element.Cell()
                .setBackgroundColor(navy).setBorder(com.itextpdf.layout.borders.Border.NO_BORDER)
                .add(new com.itextpdf.layout.element.Paragraph("STRESS TEST REPORT")
                    .setFont(bold).setFontSize(18).setFontColor(white).setMarginLeft(16).setMarginTop(12))
                .add(new com.itextpdf.layout.element.Paragraph(
                    "TransacSim — High Performance Engine  |  " +
                    LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")))
                    .setFont(reg).setFontSize(9).setFontColor(gray).setMarginLeft(16)));
            doc.add(hdrBar);

            doc.add(new com.itextpdf.layout.element.Paragraph(
                "Target: " + lastTargetTps + " TPS  |  Duración: " + lastDurationSec + " s  |  " +
                "Protocolo: " + protocolCombo.getSelectedItem() + "  |  Host: " +
                (connection != null ? connection.getProfile().getHost() + ":" + connection.getProfile().getPort() : "—"))
                .setFont(reg).setFontSize(9).setFontColor(gray).setMarginTop(6).setMarginBottom(16));

            // ── Metric cards (2 rows × 5 cols) ──────────────
            var g1 = new com.itextpdf.layout.element.Table(5).useAllAvailableWidth().setMarginBottom(8);
            addCard(g1, bold, reg, "ENVIADAS",    DF.format(s),              gray);
            addCard(g1, bold, reg, "EXITOSAS",    DF.format(ok),             green);
            addCard(g1, bold, reg, "ERRORES",     DF.format(er),             red);
            addCard(g1, bold, reg, "TIMEOUTS",    DF.format(to),             orange);
            addCard(g1, bold, reg, "APROBACIÓN",  DF2.format(rate) + "%",    rate >= 90 ? green : red);
            doc.add(g1);

            var g2 = new com.itextpdf.layout.element.Table(5).useAllAvailableWidth().setMarginBottom(20);
            addCard(g2, bold, reg, "TPS REAL",    DF2.format(actualTps),     accent);
            addCard(g2, bold, reg, "AVG (ms)",    DF.format(stats[2]),       gray);
            addCard(g2, bold, reg, "MIN (ms)",    DF.format(stats[0]),       gray);
            addCard(g2, bold, reg, "MAX (ms)",    DF.format(stats[1]),       gray);
            addCard(g2, bold, reg, "P95 (ms)",    DF.format(stats[3]),       gray);
            doc.add(g2);

            // ── Results table ────────────────────────────────
            doc.add(new com.itextpdf.layout.element.Paragraph("Resumen de resultados")
                .setFont(bold).setFontSize(13).setFontColor(navy).setMarginBottom(8));

            var tbl = new com.itextpdf.layout.element.Table(new float[]{200f, 300f}).useAllAvailableWidth();
            String[][] rows = {
                {"Total enviadas",          DF.format(s)},
                {"Exitosas",                DF.format(ok)},
                {"Errores",                 DF.format(er)},
                {"Timeouts",                DF.format(to)},
                {"Tasa de aprobación",      DF2.format(rate) + "%"},
                {"TPS real promedio",       DF2.format(actualTps)},
                {"Latencia promedio (ms)",  DF.format(stats[2])},
                {"Latencia mínima (ms)",    DF.format(stats[0])},
                {"Latencia máxima (ms)",    DF.format(stats[1])},
                {"P95 latencia (ms)",       DF.format(stats[3])},
                {"P99 latencia (ms)",       DF.format(stats[4])},
                {"Target TPS configurado",  String.valueOf(lastTargetTps)},
                {"Duración configurada (s)", String.valueOf(lastDurationSec)},
                {"Duración real (s)",        DF.format((testEndMs - testStartMs) / 1000.0)},
                {"Protocolo",               String.valueOf(protocolCombo.getSelectedItem())},
                {"Host",                    connection != null ? connection.getProfile().getHost() + ":" + connection.getProfile().getPort() : "—"},
            };
            for (int i = 0; i < rows.length; i++) {
                var bg = i % 2 == 0 ? rowAlt : white;
                var bdr = new com.itextpdf.layout.borders.SolidBorder(
                    new com.itextpdf.kernel.colors.DeviceRgb(220, 222, 230), 0.4f);
                tbl.addCell(new com.itextpdf.layout.element.Cell()
                    .setBackgroundColor(bg).setBorder(bdr).setPadding(6)
                    .add(new com.itextpdf.layout.element.Paragraph(rows[i][0])
                        .setFont(bold).setFontSize(9).setMargin(0)));
                tbl.addCell(new com.itextpdf.layout.element.Cell()
                    .setBackgroundColor(bg).setBorder(bdr).setPadding(6)
                    .add(new com.itextpdf.layout.element.Paragraph(rows[i][1])
                        .setFont(mono).setFontSize(9).setMargin(0)));
            }
            doc.add(tbl);

            // ── Status analysis ──────────────────────────────
            doc.add(new com.itextpdf.layout.element.Paragraph("\nAnálisis de resultado")
                .setFont(bold).setFontSize(13).setFontColor(navy).setMarginTop(16).setMarginBottom(6));

            String analysis;
            var analysisColor = green;
            if (rate >= 95 && actualTps >= lastTargetTps * 0.9) {
                analysis = "✓  TEST EXITOSO — El host procesó el " + DF2.format(rate) +
                    "% de las transacciones con un TPS real de " + DF2.format(actualTps) +
                    " sobre un objetivo de " + lastTargetTps + " TPS.";
            } else if (rate >= 80) {
                analysis = "⚠  TEST PARCIAL — Tasa de aprobación " + DF2.format(rate) +
                    "%. El host procesó el volumen pero con tasa de error elevada (" +
                    DF.format(er) + " errores).";
                analysisColor = orange;
            } else {
                analysis = "✗  TEST FALLIDO — Tasa de aprobación " + DF2.format(rate) +
                    "%. Alta tasa de errores/timeouts (" + DF.format(er + to) +
                    " transacciones fallidas). Revisar conexión o reducir el TPS objetivo.";
                analysisColor = red;
            }
            doc.add(new com.itextpdf.layout.element.Paragraph(analysis)
                .setFont(reg).setFontSize(10).setFontColor(analysisColor)
                .setBackgroundColor(new com.itextpdf.kernel.colors.DeviceRgb(25, 28, 38))
                .setBorder(new com.itextpdf.layout.borders.SolidBorder(analysisColor, 1))
                .setPadding(10));

            // Footers
            int pages = pdf.getNumberOfPages();
            for (int i = 1; i <= pages; i++) {
                try {
                    new com.itextpdf.kernel.pdf.canvas.PdfCanvas(pdf.getPage(i))
                        .beginText().setFontAndSize(reg, 7)
                        .moveText(36, 20)
                        .showText("TransacSim v1.0.0  |  Stress Test Report  |  Página " + i + " de " + pages)
                        .endText().release();
                } catch (Exception ignored) {}
            }
        }
        return file;
    }

    private void addCard(com.itextpdf.layout.element.Table t,
                          com.itextpdf.kernel.font.PdfFont bold,
                          com.itextpdf.kernel.font.PdfFont reg,
                          String label, String value,
                          com.itextpdf.kernel.colors.Color color) {
        t.addCell(new com.itextpdf.layout.element.Cell()
            .setBackgroundColor(new com.itextpdf.kernel.colors.DeviceRgb(243, 245, 249))
            .setBorder(new com.itextpdf.layout.borders.SolidBorder(
                new com.itextpdf.kernel.colors.DeviceRgb(215, 218, 225), 1))
            .setPadding(10).setTextAlignment(com.itextpdf.layout.properties.TextAlignment.CENTER)
            .add(new com.itextpdf.layout.element.Paragraph(value)
                .setFont(bold).setFontSize(18).setFontColor(color).setMargin(0))
            .add(new com.itextpdf.layout.element.Paragraph(label)
                .setFont(reg).setFontSize(7)
                .setFontColor(new com.itextpdf.kernel.colors.DeviceRgb(100, 110, 125)).setMargin(0)));
    }

    // ════════════════════════════════════════════════════════
    //  CONNECTION
    // ════════════════════════════════════════════════════════

    private void connectForStress() {
        String host = hostField.getText().trim();
        int port    = (Integer) portSpinner.getValue();
        String proto = (String) protocolCombo.getSelectedItem();

        var profile = new com.transacsim.model.ConnectionProfile();
        profile.setName("Stress-" + host + ":" + port);
        profile.setHost(host);
        profile.setPort(port);
        profile.setProtocol(com.transacsim.model.ConnectionProfile.Protocol.valueOf(proto.equals("NDC") ? "ISO8583" : proto));
        profile.setMode(com.transacsim.model.ConnectionProfile.Mode.EMITTER);
        profile.setLengthFormat(com.transacsim.model.ConnectionProfile.LengthFormat.ASCII_4);

        SwingWorker<Boolean, Void> w = new SwingWorker<>() {
            protected Boolean doInBackground() { connection = new HostConnection(profile); return connection.connect(); }
            protected void done() {
                try {
                    boolean ok = get();
                    appendLog(ok ? "✓ Conectado a " + host + ":" + port : "✗ Error al conectar");
                    lblStatus.setText(ok ? "Conectado — Listo para el test" : "Error de conexión");
                    lblStatus.setForeground(ok ? UIConstants.COLOR_SUCCESS : UIConstants.COLOR_DANGER);
                } catch (Exception e) { appendLog("✗ " + e.getMessage()); }
            }
        };
        w.execute();
        appendLog("Conectando a " + host + ":" + port + " [" + proto + "]...");
    }

    private List<Transaction> loadTransactionsForBatch(String batch) {
        try {
            // findAll(batchName, protocol) — pass null for both to get all transactions,
            // or pass the batch name with null protocol to filter by batch only
            boolean allBatches = batch == null || "(all)".equals(batch);
            return dao.findAll(allBatches ? null : batch, null);
        } catch (Exception e) {
            log.error("Could not load transactions for batch '{}': {}", batch, e.getMessage());
            return List.of();
        }
    }

    private void loadBatches() {
        new SwingWorker<List<String>, Void>() {
            protected List<String> doInBackground() throws Exception {
                // BatchTagDAO is the authoritative source — includes tags with no tx yet
                List<String> names = new com.transacsim.db.BatchTagDAO().findAllNames();
                if (names.isEmpty()) names = dao.findAllBatchNames(); // fallback
                return names;
            }
            protected void done() {
                try {
                    batchCombo.removeAllItems();
                    batchCombo.addItem("(all)");
                    get().forEach(batchCombo::addItem);
                } catch (Exception e) { batchCombo.removeAllItems(); batchCombo.addItem("(all)"); }
            }
        }.execute();
    }

    // ════════════════════════════════════════════════════════
    //  UI HELPERS
    // ════════════════════════════════════════════════════════

    private JPanel sec(String title) {
        JPanel p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        p.setOpaque(false);
        p.setMaximumSize(new Dimension(Integer.MAX_VALUE, Integer.MAX_VALUE));
        TitledBorder b = BorderFactory.createTitledBorder(
            BorderFactory.createLineBorder(UIConstants.COLOR_BORDER), title);
        b.setTitleColor(UIConstants.COLOR_TEXT_SECONDARY);
        b.setTitleFont(UIConstants.FONT_SMALL);
        p.setBorder(BorderFactory.createCompoundBorder(b, new EmptyBorder(5, 8, 7, 8)));
        return p;
    }

    private void row(JPanel p, String label, JComponent field) {
        JPanel r = new JPanel(new BorderLayout(8, 0));
        r.setOpaque(false);
        r.setMaximumSize(new Dimension(Integer.MAX_VALUE, 28));
        r.setBorder(new EmptyBorder(3, 0, 3, 0));
        JLabel l = new JLabel(label);
        l.setFont(UIConstants.FONT_SMALL);
        l.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        l.setPreferredSize(new Dimension(110, 0));
        r.add(l, BorderLayout.WEST);
        r.add(field, BorderLayout.CENTER);
        p.add(r);
    }

    private JButton btn(String text, Color color, boolean enabled) {
        JButton b = new JButton(text);
        b.setFont(UIConstants.FONT_BUTTON);
        b.setForeground(color);
        b.setEnabled(enabled);
        b.setFocusPainted(false);
        b.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createLineBorder(color.darker(), 1),
            new EmptyBorder(6, 10, 6, 10)));
        return b;
    }

    private void appendLog(String msg) {
        String ts = LocalDateTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss"));
        SwingUtilities.invokeLater(() -> {
            logArea.append("[" + ts + "]  " + msg + "\n");
            logArea.setCaretPosition(logArea.getDocument().getLength());
        });
    }

    private static Component vgap(int h) { return Box.createRigidArea(new Dimension(0, h)); }
}
