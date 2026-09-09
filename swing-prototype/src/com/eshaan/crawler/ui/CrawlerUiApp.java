package com.eshaan.crawler.ui;

import javax.swing.SwingUtilities;

/**
 * Entry point for the Swing prototype: a login screen and a crawl control panel.
 *
 * <p>This is a throwaway front-end preview for the project demo. The real, shipped
 * interface is the browser dashboard served by the Spring Boot app; nothing here
 * talks to that back end yet, so the crawl results shown are simulated.
 */
public final class CrawlerUiApp {

    private CrawlerUiApp() {
    }

    public static void main(String[] args) {
        Theme.applyGlobals();
        SwingUtilities.invokeLater(() -> new LoginFrame().setVisible(true));
    }
}
