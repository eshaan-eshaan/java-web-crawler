<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%-- Shown only to signed-in users, so this page keeps session access to print the name. --%>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<c:set var="base" value="${pageContext.request.contextPath}" />
<header class="top">
    <a class="brand" href="${base}/dashboard">Java Web Crawler</a>
    <nav>
        <a href="${base}/dashboard" class="${param.active == 'dashboard' ? 'on' : ''}">Dashboard</a>
        <a href="${base}/search" class="${param.active == 'search' ? 'on' : ''}">Search</a>
        <a href="${base}/info" class="${param.active == 'info' ? 'on' : ''}">JSP info</a>
    </nav>
    <form method="post" action="${base}/logout">
        <span>Signed in as <c:out value="${sessionScope.user}" /></span>
        <button type="submit">Sign out</button>
    </form>
</header>
