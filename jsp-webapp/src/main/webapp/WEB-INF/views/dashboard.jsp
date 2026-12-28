<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" session="false" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<%@ taglib prefix="fmt" uri="jakarta.tags.fmt" %>
<%@ taglib prefix="fn" uri="jakarta.tags.functions" %>
<!DOCTYPE html>
<html lang="en">
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1">
    <title>Dashboard | Java Web Crawler</title>
    <link rel="stylesheet" href="${pageContext.request.contextPath}/css/style.css">
</head>
<body>
<jsp:include page="header.jsp">
    <jsp:param name="active" value="dashboard" />
</jsp:include>
<main>
    <h1>Dashboard</h1>

    <div class="cards">
        <div class="card"><strong>${totals.jobs}</strong><span>Crawls</span></div>
        <div class="card"><strong>${totals.pages}</strong><span>Pages stored</span></div>
        <div class="card"><strong>${totals.links}</strong><span>Links found</span></div>
    </div>

    <c:choose>
        <c:when test="${empty jobs}">
            <p class="muted">No crawls yet. Start one from the main crawler application.</p>
        </c:when>
        <c:otherwise>
            <table>
                <thead>
                <tr>
                    <th>Crawl</th><th>Started</th><th>Site</th><th>Status</th><th class="num">Depth</th>
                    <th class="num">Page limit</th><th class="num">Pages</th><th class="num">Errors</th>
                    <th class="num">Blocked by robots.txt</th>
                </tr>
                </thead>
                <tbody>
                <c:forEach var="job" items="${jobs}">
                    <tr>
                        <td><a href="${pageContext.request.contextPath}/job?id=${job.id}">#${job.id}</a></td>
                        <td><fmt:formatDate value="${job.createdAt}" pattern="dd MMM yyyy, HH:mm" /></td>
                        <td><c:out value="${job.site}" /></td>
                        <td><span class="status ${fn:toLowerCase(job.status)}">${fn:escapeXml(job.status)}</span></td>
                        <td class="num">${job.maxDepth}</td>
                        <td class="num">${job.maxPages}</td>
                        <td class="num">${job.pageCount}</td>
                        <td class="num">${job.errorCount}</td>
                        <td class="num">${job.robotsSkipped}</td>
                    </tr>
                </c:forEach>
                </tbody>
            </table>
        </c:otherwise>
    </c:choose>
</main>
<%@ include file="footer.jspf" %>
</body>
</html>
