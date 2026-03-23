package com.transacsim.ui;

import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;

/**
 * Centralized UI constants for consistent visual design across the application.
 * Dark theme inspired by professional tools (JetBrains, neapay, etc.)
 */
public class UIConstants {

    // === COLORS ===
    public static final Color COLOR_HEADER_BG      = new Color(30, 31, 34);
    public static final Color COLOR_PANEL_BG        = new Color(40, 42, 46);
    public static final Color COLOR_CARD_BG         = new Color(48, 50, 56);
    public static final Color COLOR_HOVER           = new Color(58, 60, 68);
    public static final Color COLOR_BORDER          = new Color(60, 63, 70);

    public static final Color COLOR_ACCENT          = new Color(82, 193, 255);   // Electric blue
    public static final Color COLOR_EMITTER         = new Color(97, 218, 120);   // Green
    public static final Color COLOR_ACQUIRER        = new Color(255, 165, 50);   // Orange
    public static final Color COLOR_WARNING         = new Color(255, 193, 7);    // Yellow
    public static final Color COLOR_DANGER          = new Color(255, 80, 80);    // Red
    public static final Color COLOR_SUCCESS         = new Color(80, 210, 130);   // Green
    public static final Color COLOR_INFO            = new Color(100, 175, 255);  // Light blue

    public static final Color COLOR_TEXT_PRIMARY    = new Color(220, 223, 228);
    public static final Color COLOR_TEXT_SECONDARY  = new Color(130, 135, 145);
    public static final Color COLOR_TEXT_MUTED      = new Color(90, 95, 105);

    public static final Color COLOR_SENT_MSG        = new Color(40, 80, 60);     // Dark green bg
    public static final Color COLOR_RECV_MSG        = new Color(30, 50, 80);     // Dark blue bg

    public static final Color COLOR_TABLE_HEADER    = new Color(35, 36, 40);
    public static final Color COLOR_TABLE_ROW_ALT   = new Color(44, 46, 52);
    public static final Color COLOR_TABLE_SELECTED  = new Color(50, 90, 140);

    // === FONTS ===
    public static final Font FONT_TITLE        = new Font("Segoe UI", Font.BOLD, 18);
    public static final Font FONT_SECTION      = new Font("Segoe UI", Font.BOLD, 13);
    public static final Font FONT_BODY         = new Font("Segoe UI", Font.PLAIN, 13);
    public static final Font FONT_SMALL        = new Font("Segoe UI", Font.PLAIN, 11);
    public static final Font FONT_BUTTON       = new Font("Segoe UI", Font.PLAIN, 12);
    public static final Font FONT_MONO         = new Font("JetBrains Mono", Font.PLAIN, 12);
    public static final Font FONT_MONO_SMALL   = new Font("JetBrains Mono", Font.PLAIN, 11);
    public static final Font FONT_MONO_LARGE   = new Font("JetBrains Mono", Font.PLAIN, 14);

    // === STATUS ICONS (text-based) ===
    public static final String ICON_SUCCESS    = "✓";
    public static final String ICON_FAIL       = "✗";
    public static final String ICON_PENDING    = "○";
    public static final String ICON_RUNNING    = "◉";
    public static final String ICON_CONNECTED  = "●";
    public static final String ICON_DISCONNECTED = "○";

    // === DIMENSIONS ===
    public static final int TOOLBAR_HEIGHT     = 40;
    public static final int STATUS_BAR_HEIGHT  = 24;
    public static final int CARD_HEIGHT        = 70;

    /**
     * Create a simple colored dot icon
     */
    public static Image createDotIcon(Color color, int size) {
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g2 = img.createGraphics();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setColor(color);
        g2.fillOval(0, 0, size, size);
        g2.dispose();
        return img;
    }

    /**
     * Load application icon (generates one if resource not found)
     */
    public static Image loadAppIcon() {
        return createDotIcon(COLOR_ACCENT, 32);
    }

    /**
     * Create a styled separator
     */
    public static JSeparator createSeparator() {
        javax.swing.JSeparator sep = new javax.swing.JSeparator();
        sep.setForeground(COLOR_BORDER);
        return sep;
    }

    /**
     * Create a styled panel with card background
     */
    public static javax.swing.JPanel createCard() {
        javax.swing.JPanel card = new javax.swing.JPanel();
        card.setBackground(COLOR_CARD_BG);
        card.setBorder(BorderFactory.createLineBorder(COLOR_BORDER, 1));
        return card;
    }

    private UIConstants() {}
}
