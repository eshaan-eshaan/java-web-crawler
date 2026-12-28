<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" session="false" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<%@ taglib prefix="fmt" uri="jakarta.tags.fmt" %>
<%@ taglib prefix="fn" uri="jakarta.tags.functions" %>
<!DOCTYPE html>
<html lang="en">
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1">
    <title>Page ${detail.id} | Java Web Crawler</title>
    <link rel="stylesheet" href="${pageContext.request.contextPath}/css/style.css">
</head>
<body>
<jsp:include page="header.jsp">
    <jsp:param name="active" value="dashboard" />
</jsp:include>
<main>
    <%-- Title, address and text come from websites on the internet, so every one of them is escaped. --%>
    <h1><c:out value="${empty detail.title ? '(no title)' : detail.title}" /></h1>
    <p class="url"><c:out value="${detail.url}" /></p>

    <table class="facts">
        <tr><th>Crawl</th>
            <td><a href="${pageContext.request.contextPath}/job?id=${detail.jobId}">#${detail.jobId}</a></td></tr>
        <tr><th>HTTP status</th><td>${detail.httpStatus}</td></tr>
        <tr><th>Depth</th><td>${detail.depth}</td></tr>
        <tr><th>Content type</th><td><c:out value="${detail.contentType}" default="-" /></td></tr>
        <tr><th>Fetched</th>
            <td><fmt:formatDate value="${detail.fetchedAt}" pattern="dd MMM yyyy, HH:mm:ss" /></td></tr>
        <tr><th>Links on the page</th><td>${detail.linkCount}</td></tr>
    </table>

    <h2>Extracted text</h2>
    <c:choose>
        <c:when test="${empty detail.text}">
            <p class="muted">No text was stored for this page.</p>
        </c:when>
        <c:otherwise>
            <p class="text"><c:out value="${detail.text}" /></p>
            <c:if test="${detail.textLength > fn:length(detail.text)}">
                <p class="muted">Showing the first ${fn:length(detail.text)} of ${detail.textLength} characters.</p>
            </c:if>
        </c:otherwise>
    </c:choose>
</main>
<%@ include file="footer.jspf" %>
</body>
</html>
