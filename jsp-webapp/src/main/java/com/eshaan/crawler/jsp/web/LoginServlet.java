package com.eshaan.crawler.jsp.web;

import java.io.IOException;

import jakarta.servlet.ServletContext;
import jakarta.servlet.ServletException;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/** GET shows the sign-in form, POST checks it and starts a session. */
@WebServlet("/login")
public class LoginServlet extends HttpServlet {

    private static final String VIEW = "/WEB-INF/views/login.jsp";
    private static final String COOKIE = "lastUser";

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {
        if (request.getCookies() != null) {
            for (Cookie cookie : request.getCookies()) {
                if (cookie.getName().equals(COOKIE)) {
                    request.setAttribute("lastUser", cookie.getValue());
                }
            }
        }
        request.getRequestDispatcher(VIEW).forward(request, response);
    }

    @Override
    protected void doPost(HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {
        ServletContext application = getServletContext();
        String username = request.getParameter("username");
        String password = request.getParameter("password");

        boolean correct = application.getInitParameter("demoUser").equals(username)
                && application.getInitParameter("demoPassword").equals(password);
        if (!correct) {
            request.setAttribute("error", "Wrong username or password.");
            request.setAttribute("lastUser", username);
            request.getRequestDispatcher(VIEW).forward(request, response);
            return;
        }

        request.getSession(true);
        request.changeSessionId(); // a session id known before sign-in is useless afterwards
        request.getSession().setAttribute("user", username);

        Cookie cookie = new Cookie(COOKIE, username);
        cookie.setHttpOnly(true);
        cookie.setMaxAge(7 * 24 * 60 * 60);
        cookie.setPath(request.getContextPath() + "/");
        response.addCookie(cookie);

        response.sendRedirect(request.getContextPath() + "/dashboard");
    }
}
