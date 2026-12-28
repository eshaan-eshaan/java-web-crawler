package com.eshaan.crawler.jsp.web;

import java.io.IOException;
import java.sql.SQLException;

import com.eshaan.crawler.jsp.dao.CrawlJobDao;

import jakarta.servlet.ServletException;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/** Controller for the dashboard: loads the data, then forwards to the JSP view. */
@WebServlet("/dashboard")
public class DashboardServlet extends HttpServlet {

    private CrawlJobDao crawlJobDao;

    @Override
    public void init() {
        crawlJobDao = (CrawlJobDao) getServletContext().getAttribute("crawlJobDao");
    }

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {
        try {
            request.setAttribute("totals", crawlJobDao.totals());
            request.setAttribute("jobs", crawlJobDao.findAll());
        } catch (SQLException e) {
            throw new ServletException("Could not load the dashboard", e);
        }
        request.getRequestDispatcher("/WEB-INF/views/dashboard.jsp").forward(request, response);
    }
}
