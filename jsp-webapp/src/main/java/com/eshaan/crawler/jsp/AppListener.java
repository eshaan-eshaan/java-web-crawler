package com.eshaan.crawler.jsp;

import com.eshaan.crawler.jsp.dao.CrawlJobDao;
import com.eshaan.crawler.jsp.dao.Database;
import com.eshaan.crawler.jsp.dao.PageDao;

import jakarta.servlet.ServletContext;
import jakarta.servlet.ServletContextEvent;
import jakarta.servlet.ServletContextListener;
import jakarta.servlet.annotation.WebListener;

/** Runs once when the application starts and puts the shared DAOs in application scope. */
@WebListener
public class AppListener implements ServletContextListener {

    @Override
    public void contextInitialized(ServletContextEvent event) {
        ServletContext application = event.getServletContext();
        Database database = new Database(
                application.getInitParameter("jdbcUrl"),
                application.getInitParameter("jdbcUser"),
                application.getInitParameter("jdbcPassword"));
        application.setAttribute("crawlJobDao", new CrawlJobDao(database));
        application.setAttribute("pageDao", new PageDao(database));
    }
}
