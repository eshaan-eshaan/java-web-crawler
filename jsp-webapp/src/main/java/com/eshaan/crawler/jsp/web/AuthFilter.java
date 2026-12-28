package com.eshaan.crawler.jsp.web;

import java.io.IOException;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.annotation.WebFilter;
import jakarta.servlet.http.HttpFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

/** Runs before every request: blocks visitors who have not signed in and adds security headers. */
@WebFilter("/*")
public class AuthFilter extends HttpFilter {

    @Override
    protected void doFilter(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        request.setCharacterEncoding("UTF-8");
        response.setHeader("X-Content-Type-Options", "nosniff");
        response.setHeader("Content-Security-Policy",
                "default-src 'self'; script-src 'none'; form-action 'self'; frame-ancestors 'none'");

        // getServletPath() is already decoded and normalised, so "/css/../dashboard" cannot slip through.
        String path = request.getServletPath();
        boolean open = path.equals("/login") || path.startsWith("/css/");

        HttpSession session = request.getSession(false);
        boolean signedIn = session != null && session.getAttribute("user") != null;

        if (!open && !signedIn) {
            response.sendRedirect(request.getContextPath() + "/login");
            return;
        }
        if (!open) {
            response.setHeader("Cache-Control", "no-store"); // no cached copy after sign-out
        }
        chain.doFilter(request, response);
    }
}
