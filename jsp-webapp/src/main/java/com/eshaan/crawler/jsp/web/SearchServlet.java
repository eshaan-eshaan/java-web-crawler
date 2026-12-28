package com.eshaan.crawler.jsp.web;

import java.io.IOException;
import java.sql.SQLException;

import com.eshaan.crawler.jsp.dao.CrawlJobDao;
import com.eshaan.crawler.jsp.dao.PageDao;

import jakarta.servlet.ServletException;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/** Full-text search over the stored pages. The form uses GET, so a search can be bookmarked. */
@WebServlet("/search")
public class SearchServlet extends HttpServlet {

    private static final int LIMIT = 10;
    private static final int MAX_QUERY = 100;

    private CrawlJobDao crawlJobDao;
    private PageDao pageDao;

    @Override
    public void init() {
        crawlJobDao = (CrawlJobDao) getServletContext().getAttribute("crawlJobDao");
        pageDao = (PageDao) getServletContext().getAttribute("pageDao");
    }

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {
        String query = request.getParameter("q");
        query = query == null ? "" : query.strip();
        if (query.length() > MAX_QUERY) {
            query = query.substring(0, MAX_QUERY);
        }
        query = query.replace("\u0000", ""); // PostgreSQL text cannot hold a NUL character
        Long jobId = Params.positiveNumber(request.getParameter("job"));
        try {
            request.setAttribute("jobs", crawlJobDao.findAll());
            if (!query.isEmpty()) {
                request.setAttribute("total", pageDao.countMatches(query, jobId));
                request.setAttribute("hits", pageDao.search(query, jobId, LIMIT));
            }
        } catch (SQLException e) {
            throw new ServletException("Search failed", e);
        }
        request.setAttribute("query", query);
        request.setAttribute("selectedJob", jobId);
        request.getRequestDispatcher("/WEB-INF/views/search.jsp").forward(request, response);
    }
}
