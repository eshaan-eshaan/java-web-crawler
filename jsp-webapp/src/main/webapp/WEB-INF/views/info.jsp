<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<%@ taglib prefix="fmt" uri="jakarta.tags.fmt" %>
<%-- A declaration: a field of the servlet that Tomcat generates from this page, shared by all requests. --%>
<%! private final java.util.concurrent.atomic.AtomicLong views = new java.util.concurrent.atomic.AtomicLong(); %>
<%-- A scriptlet: Java code that runs for every request. --%>
<% long viewNumber = views.incrementAndGet(); %>
<%-- A JSP standard action that creates a JavaBean. --%>
<jsp:useBean id="now" class="java.util.Date" />
<!DOCTYPE html>
<html lang="en">
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1">
    <title>JSP info | Java Web Crawler</title>
    <link rel="stylesheet" href="${pageContext.request.contextPath}/css/style.css">
</head>
<body>
<jsp:include page="header.jsp">
    <jsp:param name="active" value="info" />
</jsp:include>
<main>
    <h1>JSP implicit objects and scripting elements</h1>

    <table class="facts">
        <tr><th>Server (application object)</th><td><%= application.getServerInfo() %></td></tr>
        <tr><th>Servlet API version</th>
            <td><%= application.getMajorVersion() %>.<%= application.getMinorVersion() %></td></tr>
        <tr><th>Request method (request object)</th><td>${pageContext.request.method}</td></tr>
        <tr><th>Signed-in user (session scope)</th><td><c:out value="${sessionScope.user}" /></td></tr>
        <tr><th>Session timeout (session object)</th>
            <td><%= session.getMaxInactiveInterval() / 60 %> minutes</td></tr>
        <tr><th>Browser (request header)</th><td><c:out value="${header['User-Agent']}" /></td></tr>
        <tr><th>Server time (JavaBean)</th>
            <td><fmt:formatDate value="${now}" pattern="dd MMM yyyy, HH:mm:ss" /></td></tr>
        <tr><th>Times opened since start (declaration)</th><td><%= viewNumber %></td></tr>
    </table>
</main>
<%@ include file="footer.jspf" %>
</body>
</html>
