package com.transacsim.ui.shared;

import com.transacsim.ui.UIConstants;
import org.fife.ui.rsyntaxtextarea.RSyntaxTextArea;
import org.fife.ui.rsyntaxtextarea.SyntaxConstants;
import org.fife.ui.rsyntaxtextarea.Theme;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.text.*;
import java.awt.*;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

/**
 * Panel that displays a scrolling log of sent/received messages.
 * Color-coded by direction and includes timestamps.
 */
public class MessageLogPanel extends JPanel {

    private JTextPane logPane;
    private StyledDocument doc;
    private JLabel countLabel;
    private int msgCount = 0;

    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss.SSS");

    // Styles
    private Style styleTimestamp;
    private Style styleSent;
    private Style styleReceived;
    private Style styleInfo;
    private Style styleError;
    private Style styleLabel;

    public MessageLogPanel() {
        initUI();
    }

    private void initUI() {
        setLayout(new BorderLayout());
        setBackground(UIConstants.COLOR_PANEL_BG);

        // Header
        JPanel header = new JPanel(new BorderLayout());
        header.setBackground(UIConstants.COLOR_HEADER_BG);
        header.setBorder(new EmptyBorder(6, 12, 6, 12));

        JLabel title = new JLabel("Message Log");
        title.setFont(UIConstants.FONT_SECTION);
        title.setForeground(UIConstants.COLOR_TEXT_PRIMARY);

        JPanel headerRight = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        headerRight.setOpaque(false);

        countLabel = new JLabel("0 messages");
        countLabel.setFont(UIConstants.FONT_SMALL);
        countLabel.setForeground(UIConstants.COLOR_TEXT_MUTED);

        JButton clearBtn = new JButton("Clear");
        clearBtn.setFont(UIConstants.FONT_SMALL);
        clearBtn.setForeground(UIConstants.COLOR_TEXT_SECONDARY);
        clearBtn.setBorder(new EmptyBorder(2, 8, 2, 8));
        clearBtn.setFocusPainted(false);
        clearBtn.setContentAreaFilled(false);
        clearBtn.addActionListener(e -> clearLog());

        headerRight.add(countLabel);
        headerRight.add(clearBtn);

        header.add(title, BorderLayout.WEST);
        header.add(headerRight, BorderLayout.EAST);
        add(header, BorderLayout.NORTH);

        // Log area
        logPane = new JTextPane();
        logPane.setEditable(false);
        logPane.setBackground(new Color(25, 26, 28));
        logPane.setForeground(UIConstants.COLOR_TEXT_PRIMARY);
        logPane.setFont(UIConstants.FONT_MONO_SMALL);
        logPane.setBorder(new EmptyBorder(8, 8, 8, 8));
        doc = logPane.getStyledDocument();

        // Define styles
        styleTimestamp = logPane.addStyle("timestamp", null);
        StyleConstants.setForeground(styleTimestamp, UIConstants.COLOR_TEXT_MUTED);
        StyleConstants.setFontFamily(styleTimestamp, "JetBrains Mono");
        StyleConstants.setFontSize(styleTimestamp, 10);

        styleSent = logPane.addStyle("sent", null);
        StyleConstants.setForeground(styleSent, UIConstants.COLOR_EMITTER);
        StyleConstants.setFontFamily(styleSent, "JetBrains Mono");
        StyleConstants.setFontSize(styleSent, 11);

        styleReceived = logPane.addStyle("received", null);
        StyleConstants.setForeground(styleReceived, UIConstants.COLOR_ACCENT);
        StyleConstants.setFontFamily(styleReceived, "JetBrains Mono");
        StyleConstants.setFontSize(styleReceived, 11);

        styleInfo = logPane.addStyle("info", null);
        StyleConstants.setForeground(styleInfo, UIConstants.COLOR_TEXT_SECONDARY);
        StyleConstants.setFontFamily(styleInfo, "Segoe UI");
        StyleConstants.setFontSize(styleInfo, 11);

        styleError = logPane.addStyle("error", null);
        StyleConstants.setForeground(styleError, UIConstants.COLOR_DANGER);
        StyleConstants.setFontFamily(styleError, "Segoe UI");
        StyleConstants.setFontSize(styleError, 11);

        styleLabel = logPane.addStyle("label", null);
        StyleConstants.setBold(styleLabel, true);
        StyleConstants.setFontFamily(styleLabel, "Segoe UI");
        StyleConstants.setFontSize(styleLabel, 11);

        JScrollPane scroll = new JScrollPane(logPane);
        scroll.setBorder(null);
        scroll.getVerticalScrollBar().setUnitIncrement(20);
        add(scroll, BorderLayout.CENTER);

        // Legend
        JPanel legend = new JPanel(new FlowLayout(FlowLayout.LEFT, 15, 3));
        legend.setBackground(UIConstants.COLOR_HEADER_BG);
        legend.setBorder(new EmptyBorder(2, 8, 2, 8));
        legend.add(legendItem("▶ SENT", UIConstants.COLOR_EMITTER));
        legend.add(legendItem("◀ RECV", UIConstants.COLOR_ACCENT));
        legend.add(legendItem("ℹ INFO", UIConstants.COLOR_TEXT_SECONDARY));
        legend.add(legendItem("✗ ERROR", UIConstants.COLOR_DANGER));
        add(legend, BorderLayout.SOUTH);
    }

    private JLabel legendItem(String text, Color color) {
        JLabel lbl = new JLabel(text);
        lbl.setFont(UIConstants.FONT_SMALL);
        lbl.setForeground(color);
        return lbl;
    }

    public void addSent(String message, String msgType) {
        appendEntry("▶ SENT [" + msgType + "]", message, styleSent);
    }

    public void addReceived(String message, String info) {
        appendEntry("◀ RECV [" + info + "]", message, styleReceived);
    }

    public void addInfo(String message) {
        appendEntry("ℹ", message, styleInfo);
    }

    public void addError(String message) {
        appendEntry("✗ ERROR", message, styleError);
    }

    private void appendEntry(String label, String message, Style style) {
        SwingUtilities.invokeLater(() -> {
            try {
                String time = LocalTime.now().format(TIME_FMT);
                String separator = "─".repeat(60) + "\n";

                doc.insertString(doc.getLength(), separator, styleTimestamp);
                doc.insertString(doc.getLength(), time + "  ", styleTimestamp);

                Style labelStyle = logPane.addStyle("lbl_" + System.nanoTime(), style);
                StyleConstants.setBold(labelStyle, true);
                doc.insertString(doc.getLength(), label + "\n", labelStyle);
                doc.insertString(doc.getLength(), message + "\n\n", style);

                msgCount++;
                countLabel.setText(msgCount + " messages");

                // Auto-scroll to bottom
                logPane.setCaretPosition(doc.getLength());

            } catch (BadLocationException e) {
                e.printStackTrace();
            }
        });
    }

    public void clearLog() {
        try {
            doc.remove(0, doc.getLength());
            msgCount = 0;
            countLabel.setText("0 messages");
        } catch (BadLocationException e) {
            e.printStackTrace();
        }
    }
}
