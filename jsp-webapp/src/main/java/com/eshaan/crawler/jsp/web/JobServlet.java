package com.eshaan.crawler.jsp.web;

import java.io.IOException;
import java.sql.SQLException;

import com.eshaan.crawler.jsp.dao.CrawlJobDao;
import com.eshaan.crawler.jsp.dao.PageDao;
import com.eshaan.crawler.jsp.model.CrawlJob;

import jakarta.servlet.ServletException;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/** One crawl and its pages, 15 per screen. */
@WebServlet("/job")
public class JobServlet extends HttpServlet {

    private static final int PAGE_SIZE = 15;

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
        Long id = Params.positiveNumber(request.getParameter("id"));
        if (id == null) {
            response.sendError(HttpServletResponse.SC_BAD_REQUEST);
            return;
        }
        try {
            CrawlJob job = crawlJobDao.findById(id);
            if (job == null) {
                response.sendError(HttpServletResponse.SC_NOT_FOUND);
                return;
            }
            int screens = Math.max(1, (job.getPageCount() + PAGE_SIZE - 1) / PAGE_SIZE);
            Long asked = Params.positiveNumber(request.getParameter("p"));
            int screen = asked == null ? 1 : (int) Math.min(asked, screens);

            request.setAttribute("job", job);
            request.setAttribute("pages", pageDao.findByJob(id, (screen - 1) * PAGE_SIZE, PAGE_SIZE));
            request.setAttribute("screen", screen);
            request.setAttribute("screens", screens);
        } catch (SQLException e) {
            throw new ServletException("Could not load the crawl", e);
        }
        request.getRequestDispatcher("/WEB-INF/views/job.jsp").forward(request, response);
    }
}
