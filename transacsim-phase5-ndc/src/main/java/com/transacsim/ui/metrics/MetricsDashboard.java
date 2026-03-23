package com.transacsim.ui.metrics;

import com.transacsim.metrics.MetricsCollector;
import com.transacsim.ui.UIConstants;
import org.jfree.chart.*;
import org.jfree.chart.axis.*;
import org.jfree.chart.plot.*;
import org.jfree.chart.renderer.xy.*;
import org.jfree.data.category.DefaultCategoryDataset;
import org.jfree.data.time.*;
import org.jfree.data.xy.*;

import javax.swing.*;
import javax.swing.border.*;
import javax.swing.table.*;
import java.awt.*;
import java.text.DecimalFormat;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.List;

/**
 * Real-Time Metrics Dashboard.
 * Live charts for TPS, latency, error rate and connection health.
 * Updates every second from MetricsCollector.
 */
public class MetricsDashboard extends JFrame {

    private static final DecimalFormat DF = new DecimalFormat("#,##0.#");
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");

    // Big number labels
    private JLabel lblTPS, lblAvg, lblP95, lblP99, lblSuccess, lblError, lblConnections, lblAllTime;

    // Charts
    private TimeSeries tpsSeries, successTpsSeries, errorTpsSeries;
    private TimeSeries avgLatencySeries, p95LatencySeries;
    private DefaultCategoryDataset errorRateDataset;

    // Connection table
    private JTable connTable;
    private ConnTableModel connModel;

    // Activity log
    private JTextArea activityLog;
    private int logLines = 0;

    private final MetricsCollector collector = MetricsCollector.getInstance();

    public MetricsDashboard(Frame parent) {
        super("TransacSim — Real-Time Metrics Dashboard");
        initUI();
        setSize(1400, 860);
        setMinimumSize(new Dimension(1000, 680));
        setLocationRelativeTo(parent);
        startCollector();
    }

    private void initUI() {
        setLayout(new BorderLayout());
        add(buildHeader(), BorderLayout.NORTH);

        // Main: top metrics + center charts + right connections
        JSplitPane mainSplit = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT);
        mainSplit.setDividerLocation(1050);
        mainSplit.setBorder(null);
        mainSplit.setLeftComponent(buildLeftPanel());
        mainSplit.setRightComponent(buildRightPanel());
        add(mainSplit, BorderLayout.CENTER);
    }

    private JPanel buildHeader() {
        JPanel p = new JPanel(new BorderLayout());
        p.setBackground(UIConstants.COLOR_HEADER_BG);
        p.setBorder(new EmptyBorder(10, 16, 10, 16));

        JPanel left = new JPanel(new GridLayout(2, 1));
        left.setOpaque(false);
        JLabel title = new JLabel("📊  Real-Time Metrics Dashboard");
        title.setFont(UIConstants.FONT_TITLE);
        title.setForeground(UIConstants.COLOR_ACCENT);
        JLabel sub = new JLabel("Live TPS · Latency · Error Rate · Connection Health — updates every second");
        sub.setFont(UIConstants.FONT_SMALL);
        sub.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        left.add(title);
        left.add(sub);
        p.add(left, BorderLayout.WEST);

        JButton clearBtn = new JButton("🗑 Clear History");
        clearBtn.setFont(UIConstants.FONT_BUTTON);
        clearBtn.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        clearBtn.addActionListener(e -> clearCharts());
        p.add(clearBtn, BorderLayout.EAST);
        return p;
    }

    private JPanel buildLeftPanel() {
        JPanel p = new JPanel(new BorderLayout(0, 6));
        p.setBackground(UIConstants.COLOR_PANEL_BG);
        p.setBorder(new EmptyBorder(8, 8, 8, 4));

        // Big metric cards
        p.add(buildBigMetrics(), BorderLayout.NORTH);

        // Charts
        JSplitPane chartSplit = new JSplitPane(JSplitPane.VERTICAL_SPLIT);
        chartSplit.setDividerLocation(290);
        chartSplit.setBorder(null);
        chartSplit.setTopComponent(buildTpsChart());
        chartSplit.setBottomComponent(buildLatencyChart());
        p.add(chartSplit, BorderLayout.CENTER);
        return p;
    }

    private JPanel buildBigMetrics() {
        JPanel p = new JPanel(new GridLayout(2, 4, 6, 6));
        p.setBackground(UIConstants.COLOR_PANEL_BG);
        p.setPreferredSize(new Dimension(0, 150));

        lblTPS         = bigCard(p, "TPS (current)",      "0",    UIConstants.COLOR_ACCENT);
        lblSuccess     = bigCard(p, "Success/s",          "0",    UIConstants.COLOR_SUCCESS);
        lblError       = bigCard(p, "Error/s",            "0",    UIConstants.COLOR_DANGER);
        lblConnections = bigCard(p, "Active Connections", "0",    UIConstants.COLOR_INFO);
        lblAvg         = bigCard(p, "Avg Latency (ms)",   "—",    UIConstants.COLOR_TEXT_PRIMARY);
        lblP95         = bigCard(p, "P95 (ms)",           "—",    UIConstants.COLOR_WARNING);
        lblP99         = bigCard(p, "P99 (ms)",           "—",    UIConstants.COLOR_DANGER);
        lblAllTime     = bigCard(p, "All-Time Sent",      "0",    UIConstants.COLOR_TEXT_SECONDARY);
        return p;
    }

    private JLabel bigCard(JPanel parent, String label, String initial, Color color) {
        JPanel card = new JPanel(new BorderLayout());
        card.setBackground(UIConstants.COLOR_CARD_BG);
        card.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createLineBorder(UIConstants.COLOR_BORDER),
            new EmptyBorder(8, 12, 8, 12)
        ));
        JLabel val = new JLabel(initial, SwingConstants.CENTER);
        val.setFont(new Font("JetBrains Mono", Font.BOLD, 22));
        val.setForeground(color);
        JLabel lbl = new JLabel(label, SwingConstants.CENTER);
        lbl.setFont(UIConstants.FONT_SMALL);
        lbl.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        card.add(val, BorderLayout.CENTER);
        card.add(lbl, BorderLayout.SOUTH);
        parent.add(card);
        return val;
    }

    private ChartPanel buildTpsChart() {
        tpsSeries       = new TimeSeries("Total TPS");
        successTpsSeries = new TimeSeries("Success TPS");
        errorTpsSeries  = new TimeSeries("Error TPS");

        TimeSeriesCollection dataset = new TimeSeriesCollection();
        dataset.addSeries(tpsSeries);
        dataset.addSeries(successTpsSeries);
        dataset.addSeries(errorTpsSeries);

        JFreeChart chart = ChartFactory.createTimeSeriesChart(
            "TPS — Transactions Per Second", "Time", "TPS",
            dataset, true, true, false
        );
        styleChart(chart);

        XYPlot plot = chart.getXYPlot();
        XYLineAndShapeRenderer r = new XYLineAndShapeRenderer(true, false);
        r.setSeriesPaint(0, new Color(82, 193, 255));
        r.setSeriesPaint(1, new Color(80, 210, 130));
        r.setSeriesPaint(2, new Color(255, 80, 80));
        r.setSeriesStroke(0, new BasicStroke(2.0f));
        r.setSeriesStroke(1, new BasicStroke(2.0f));
        r.setSeriesStroke(2, new BasicStroke(1.5f));
        plot.setRenderer(r);

        return new ChartPanel(chart);
    }

    private ChartPanel buildLatencyChart() {
        avgLatencySeries = new TimeSeries("Avg (ms)");
        p95LatencySeries = new TimeSeries("P95 (ms)");

        TimeSeriesCollection dataset = new TimeSeriesCollection();
        dataset.addSeries(avgLatencySeries);
        dataset.addSeries(p95LatencySeries);

        JFreeChart chart = ChartFactory.createTimeSeriesChart(
            "Response Latency", "Time", "ms",
            dataset, true, true, false
        );
        styleChart(chart);

        XYPlot plot = chart.getXYPlot();
        XYLineAndShapeRenderer r = new XYLineAndShapeRenderer(true, false);
        r.setSeriesPaint(0, new Color(82, 193, 255));
        r.setSeriesPaint(1, new Color(255, 193, 7));
        r.setSeriesStroke(0, new BasicStroke(2.0f));
        r.setSeriesStroke(1, new BasicStroke(1.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND,
            1.0f, new float[]{8, 4}, 0));
        plot.setRenderer(r);

        return new ChartPanel(chart);
    }

    private void styleChart(JFreeChart chart) {
        chart.setBackgroundPaint(UIConstants.COLOR_CARD_BG);
        chart.getLegend().setBackgroundPaint(UIConstants.COLOR_CARD_BG);
        chart.getLegend().setItemPaint(UIConstants.COLOR_TEXT_SECONDARY);

        XYPlot plot = chart.getXYPlot();
        plot.setBackgroundPaint(new Color(28, 29, 32));
        plot.setDomainGridlinePaint(UIConstants.COLOR_BORDER);
        plot.setRangeGridlinePaint(UIConstants.COLOR_BORDER);
        plot.getDomainAxis().setTickLabelPaint(UIConstants.COLOR_TEXT_SECONDARY);
        plot.getRangeAxis().setTickLabelPaint(UIConstants.COLOR_TEXT_SECONDARY);
        plot.getDomainAxis().setLabelPaint(UIConstants.COLOR_TEXT_SECONDARY);
        plot.getRangeAxis().setLabelPaint(UIConstants.COLOR_TEXT_SECONDARY);
        chart.getTitle().setPaint(UIConstants.COLOR_TEXT_PRIMARY);
        chart.getTitle().setFont(UIConstants.FONT_SMALL);

        if (plot.getDomainAxis() instanceof DateAxis da) {
            da.setDateFormatOverride(new java.text.SimpleDateFormat("HH:mm:ss"));
        }
    }

    private JPanel buildRightPanel() {
        JPanel p = new JPanel(new BorderLayout(0, 6));
        p.setBackground(UIConstants.COLOR_PANEL_BG);
        p.setBorder(new EmptyBorder(8, 4, 8, 8));

        // Connection health table
        p.add(buildConnectionsPanel(), BorderLayout.CENTER);

        // Activity log
        p.add(buildActivityLog(), BorderLayout.SOUTH);
        return p;
    }

    private JPanel buildConnectionsPanel() {
        JPanel p = new JPanel(new BorderLayout());
        p.setBackground(UIConstants.COLOR_PANEL_BG);

        JLabel title = new JLabel("  Active Connections");
        title.setFont(UIConstants.FONT_SECTION);
        title.setForeground(UIConstants.COLOR_TEXT_PRIMARY);
        title.setOpaque(true);
        title.setBackground(UIConstants.COLOR_HEADER_BG);
        title.setBorder(new EmptyBorder(6, 8, 6, 8));
        p.add(title, BorderLayout.NORTH);

        connModel = new ConnTableModel();
        connTable = new JTable(connModel);
        connTable.setFont(UIConstants.FONT_SMALL);
        connTable.setRowHeight(28);
        connTable.setShowGrid(false);
        connTable.setBackground(UIConstants.COLOR_PANEL_BG);
        connTable.setForeground(UIConstants.COLOR_TEXT_PRIMARY);
        connTable.getTableHeader().setBackground(UIConstants.COLOR_TABLE_HEADER);
        connTable.getTableHeader().setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        connTable.getTableHeader().setFont(UIConstants.FONT_SMALL);
        connTable.setSelectionBackground(UIConstants.COLOR_TABLE_SELECTED);
        connTable.getColumnModel().getColumn(0).setMaxWidth(20);
        connTable.getColumnModel().getColumn(0).setCellRenderer(new DotRenderer());
        connTable.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean f, int r, int c) {
                Component comp = super.getTableCellRendererComponent(t, v, sel, f, r, c);
                if (!sel) comp.setBackground(r % 2 == 0 ? UIConstants.COLOR_PANEL_BG : UIConstants.COLOR_TABLE_ROW_ALT);
                setBorder(new EmptyBorder(0, 6, 0, 6));
                return comp;
            }
        });

        JScrollPane scroll = new JScrollPane(connTable);
        scroll.setBorder(null);
        p.add(scroll, BorderLayout.CENTER);
        return p;
    }

    private JPanel buildActivityLog() {
        JPanel p = new JPanel(new BorderLayout());
        p.setPreferredSize(new Dimension(0, 200));
        p.setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, UIConstants.COLOR_BORDER));

        JLabel title = new JLabel("  Activity Feed");
        title.setFont(UIConstants.FONT_SMALL);
        title.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        title.setOpaque(true);
        title.setBackground(UIConstants.COLOR_HEADER_BG);
        title.setBorder(new EmptyBorder(5, 8, 5, 8));
        p.add(title, BorderLayout.NORTH);

        activityLog = new JTextArea();
        activityLog.setFont(UIConstants.FONT_MONO_SMALL);
        activityLog.setEditable(false);
        activityLog.setBackground(new Color(20, 21, 23));
        activityLog.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        activityLog.setBorder(new EmptyBorder(4, 8, 4, 8));

        JScrollPane scroll = new JScrollPane(activityLog);
        scroll.setBorder(null);
        p.add(scroll, BorderLayout.CENTER);
        return p;
    }

    // ---- Collector & Update ----

    private void startCollector() {
        if (!collector.isRunning()) collector.start();

        collector.addListener(snapshot -> SwingUtilities.invokeLater(() -> updateUI(snapshot)));

        // Load historical data
        List<MetricsCollector.MetricSnapshot> history = collector.getHistory();
        for (MetricsCollector.MetricSnapshot snap : history) addToCharts(snap);
    }

    private void updateUI(MetricsCollector.MetricSnapshot snap) {
        // Big numbers
        lblTPS.setText(DF.format(snap.tps()));
        lblSuccess.setText(DF.format(snap.successTps()));
        lblError.setText(DF.format(snap.errorTps()));
        lblConnections.setText(String.valueOf(snap.activeConnections()));
        lblAvg.setText(snap.avgResponseMs() > 0 ? DF.format(snap.avgResponseMs()) : "—");
        lblP95.setText(snap.p95ResponseMs() > 0 ? DF.format(snap.p95ResponseMs()) : "—");
        lblP99.setText(snap.p99ResponseMs() > 0 ? DF.format(snap.p99ResponseMs()) : "—");
        lblAllTime.setText(DF.format(snap.allTimeSent()));

        // Color TPS label dynamically
        lblTPS.setForeground(snap.tps() > 0 ? UIConstants.COLOR_ACCENT : UIConstants.COLOR_TEXT_MUTED);
        lblError.setForeground(snap.errorTps() > 0 ? UIConstants.COLOR_DANGER : UIConstants.COLOR_SUCCESS);

        // Charts
        addToCharts(snap);

        // Connections table
        connModel.update(snap.connectionStats());

        // Activity log (only when there's traffic)
        if (snap.tps() > 0) {
            String entry = String.format("%s | TPS: %3d | OK: %3d | ERR: %d | Avg: %.0fms",
                snap.timestamp().format(TIME_FMT),
                snap.tps(), snap.successTps(), snap.errorTps(), snap.avgResponseMs());
            appendActivity(entry);
        }
    }

    private void addToCharts(MetricsCollector.MetricSnapshot snap) {
        Second second = new Second(new Date());
        tpsSeries.addOrUpdate(second, snap.tps());
        successTpsSeries.addOrUpdate(second, snap.successTps());
        errorTpsSeries.addOrUpdate(second, snap.errorTps());
        if (snap.avgResponseMs() > 0) {
            avgLatencySeries.addOrUpdate(second, snap.avgResponseMs());
            if (snap.p95ResponseMs() > 0)
                p95LatencySeries.addOrUpdate(second, snap.p95ResponseMs());
        }

        // Keep max 300 data points
        if (tpsSeries.getItemCount() > 300) tpsSeries.delete(0, 0);
        if (successTpsSeries.getItemCount() > 300) successTpsSeries.delete(0, 0);
        if (errorTpsSeries.getItemCount() > 300) errorTpsSeries.delete(0, 0);
        if (avgLatencySeries.getItemCount() > 300) avgLatencySeries.delete(0, 0);
        if (p95LatencySeries.getItemCount() > 300) p95LatencySeries.delete(0, 0);
    }

    private void clearCharts() {
        tpsSeries.clear();
        successTpsSeries.clear();
        errorTpsSeries.clear();
        avgLatencySeries.clear();
        p95LatencySeries.clear();
        activityLog.setText("");
        logLines = 0;
    }

    private void appendActivity(String msg) {
        activityLog.append(msg + "\n");
        logLines++;
        if (logLines > 500) {
            // Trim to last 400 lines
            String text = activityLog.getText();
            int idx = 0;
            for (int i = 0; i < 100; i++) idx = text.indexOf('\n', idx) + 1;
            activityLog.setText(text.substring(idx));
            logLines = 400;
        }
        activityLog.setCaretPosition(activityLog.getDocument().getLength());
    }

    // ---- Table Models ----

    static class ConnTableModel extends AbstractTableModel {
        private final String[] cols = {"", "Name", "Endpoint", "Mode", "Proto", "Pending"};
        private List<MetricsCollector.ConnectionStat> stats = new ArrayList<>();

        void update(List<MetricsCollector.ConnectionStat> newStats) {
            stats = newStats;
            fireTableDataChanged();
        }

        @Override public int getRowCount() { return stats.size(); }
        @Override public int getColumnCount() { return cols.length; }
        @Override public String getColumnName(int c) { return cols[c]; }
        @Override public Object getValueAt(int r, int c) {
            var s = stats.get(r);
            return switch (c) {
                case 0 -> s.connected();
                case 1 -> s.name();
                case 2 -> s.endpoint();
                case 3 -> s.mode();
                case 4 -> s.protocol();
                case 5 -> s.pendingRequests();
                default -> "";
            };
        }
    }

    static class DotRenderer extends DefaultTableCellRenderer {
        @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean f, int r, int c) {
            JLabel lbl = new JLabel("●", SwingConstants.CENTER);
            lbl.setFont(new Font("Segoe UI", Font.PLAIN, 12));
            lbl.setForeground(Boolean.TRUE.equals(v) ? UIConstants.COLOR_SUCCESS : UIConstants.COLOR_DANGER);
            return lbl;
        }
    }
}
