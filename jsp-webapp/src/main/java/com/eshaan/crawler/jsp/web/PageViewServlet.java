package com.eshaan.crawler.jsp.web;

import java.io.IOException;
import java.sql.SQLException;

import com.eshaan.crawler.jsp.dao.PageDao;
import com.eshaan.crawler.jsp.model.PageDetail;

import jakarta.servlet.ServletException;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/** The stored details and text of one crawled page. */
@WebServlet("/page")
public class PageViewServlet extends HttpServlet {

    private PageDao pageDao;

    @Override
    public void init() {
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
            PageDetail detail = pageDao.findById(id);
            if (detail == null) {
                response.sendError(HttpServletResponse.SC_NOT_FOUND);
                return;
            }
            request.setAttribute("detail", detail);
        } catch (SQLException e) {
            throw new ServletException("Could not load the page", e);
        }
        request.getRequestDispatcher("/WEB-INF/views/page.jsp").forward(request, response);
    }
}
