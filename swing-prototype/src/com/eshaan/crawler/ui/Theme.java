package com.eshaan.crawler.ui;

import java.awt.Color;
import java.awt.Cursor;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.RenderingHints;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.UIManager;
import javax.swing.border.CompoundBorder;
import javax.swing.border.EmptyBorder;
import javax.swing.border.LineBorder;

/**
 * Shared colours, fonts and small widget factories so the login screen and the
 * dashboard read as one product rather than two default Swing windows.
 */
final class Theme {

    private Theme() {
    }

    static final Color ACCENT = new Color(0x24, 0x57, 0xD6);
    static final Color ACCENT_HOVER = new Color(0x1C, 0x46, 0xAD);
    static final Color BG = new Color(0xF4, 0xF6, 0xF9);
    static final Color SURFACE = Color.WHITE;
    static final Color INK = new Color(0x1B, 0x23, 0x31);
    static final Color INK_MUTED = new Color(0x5B, 0x65, 0x72);
    static final Color BORDER = new Color(0xD9, 0xDE, 0xE6);
    static final Color DANGER = new Color(0xBF, 0x3A, 0x30);
    static final Color OK = new Color(0x1C, 0x85, 0x4A);
    static final Color ON_ACCENT_SOFT = new Color(0xFF, 0xFF, 0xFF, 0xD2);

    static final String FAMILY = pickFamily();

    static Font font(int style, float size) {
        return new Font(FAMILY, style, Math.round(size));
    }

    static Font plain(float size) {
        return font(Font.PLAIN, size);
    }

    static Font bold(float size) {
        return font(Font.BOLD, size);
    }

    private static String pickFamily() {
        String[] prefs = {"Segoe UI", "SF Pro Text", "Helvetica Neue", "Inter", "Roboto", "DejaVu Sans"};
        Set<String> have = new HashSet<>(Arrays.asList(
                GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames()));
        for (String p : prefs) {
            if (have.contains(p)) {
                return p;
            }
        }
        return Font.SANS_SERIF;
    }

    static void applyGlobals() {
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (Exception ignored) {
            // fall back to whatever L&F is default
        }
        UIManager.put("Panel.background", BG);
        UIManager.put("OptionPane.background", BG);
        UIManager.put("OptionPane.messageFont", plain(13f));
        UIManager.put("ToolTip.font", plain(12f));
    }

    static JLabel label(String text, Font font, Color color) {
        JLabel l = new JLabel(text);
        l.setFont(font);
        l.setForeground(color);
        return l;
    }

    static void styleField(JComponent field) {
        field.setFont(plain(13.5f));
        field.setBackground(SURFACE);
        field.setBorder(new CompoundBorder(
                new LineBorder(BORDER, 1, true),
                new EmptyBorder(9, 11, 9, 11)));
    }

    static JButton linkButton(String text) {
        JButton b = new JButton(text);
        b.setFont(plain(12.5f));
        b.setForeground(ACCENT);
        b.setBorder(new EmptyBorder(4, 8, 4, 8));
        b.setContentAreaFilled(false);
        b.setBorderPainted(false);
        b.setFocusPainted(false);
        b.setOpaque(false);
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        return b;
    }

    /** Flat, rounded, filled button that keeps its look under any Look and Feel. */
    @SuppressWarnings("serial")
    static final class FlatButton extends JButton {

        FlatButton(String text) {
            super(text);
            setOpaque(false);
            setContentAreaFilled(false);
            setBorderPainted(false);
            setFocusPainted(false);
            setRolloverEnabled(true);
            setForeground(Color.WHITE);
            setFont(bold(13.5f));
            setBorder(new EmptyBorder(11, 20, 11, 20));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            Color base;
            if (!isEnabled()) {
                base = new Color(0xAE, 0xB6, 0xC2);
            } else if (getModel().isPressed() || getModel().isRollover()) {
                base = ACCENT_HOVER;
            } else {
                base = ACCENT;
            }
            g2.setColor(base);
            g2.fillRoundRect(0, 0, getWidth(), getHeight(), 12, 12);
            g2.dispose();
            super.paintComponent(g);
        }
    }
}
