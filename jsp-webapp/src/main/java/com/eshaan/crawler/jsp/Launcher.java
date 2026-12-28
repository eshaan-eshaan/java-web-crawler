package com.eshaan.crawler.jsp;

import java.awt.Desktop;
import java.net.URI;
import java.nio.file.Path;

import org.apache.catalina.LifecycleState;
import org.apache.catalina.connector.Connector;
import org.apache.catalina.startup.Tomcat;

/** Runs the web application inside an embedded Apache Tomcat, so no server has to be installed. */
public final class Launcher {

    public static void main(String[] args) throws Exception {
        int port = Integer.getInteger("port", 8095);

        Tomcat tomcat = new Tomcat();
        tomcat.setBaseDir(Path.of("target", "tomcat").toAbsolutePath().toString());

        Connector connector = new Connector();
        connector.setPort(port);
        connector.setProperty("address", "127.0.0.1"); // reachable from this computer only
        tomcat.getService().addConnector(connector);

        tomcat.addWebapp("/crawler", Path.of("target", "crawler-jsp").toAbsolutePath().toString());
        tomcat.start();

        if (connector.getState() == LifecycleState.FAILED) {
            System.err.println("Port " + port + " is busy. Close the other program and try again.");
            System.exit(1);
        }

        URI address = URI.create("http://localhost:" + port + "/crawler/");
        System.out.println("Ready: " + address);
        if (args.length > 0 && args[0].equals("open") && Desktop.isDesktopSupported()) {
            Desktop.getDesktop().browse(address);
        }
        tomcat.getServer().await();
    }
}
