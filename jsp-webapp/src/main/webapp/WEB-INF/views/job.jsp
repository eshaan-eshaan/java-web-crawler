<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" session="false" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<%@ taglib prefix="fmt" uri="jakarta.tags.fmt" %>
<%@ taglib prefix="fn" uri="jakarta.tags.functions" %>
<!DOCTYPE html>
<html lang="en">
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1">
    <title>Crawl #${job.id} | Java Web Crawler</title>
    <link rel="stylesheet" href="${pageContext.request.contextPath}/css/style.css">
</head>
<body>
<jsp:include page="header.jsp">
    <jsp:param name="active" value="dashboard" />
</jsp:include>
<main>
    <h1>Crawl #${job.id}: <c:out value="${job.site}" /></h1>
    <p class="muted">
        Started <fmt:formatDate value="${job.createdAt}" pattern="dd MMM yyyy, HH:mm" />,
        status <span class="status ${fn:toLowerCase(job.status)}">${fn:escapeXml(job.status)}</span>,
        scope <c:out value="${job.domainScope}" />
    </p>

    <div class="cards">
        <div class="card"><strong>${job.pageCount}</strong><span>Pages stored</span></div>
        <div class="card"><strong>${job.errorCount}</strong><span>Errors</span></div>
        <div class="card"><strong>${job.robotsSkipped}</strong><span>Blocked by robots.txt</span></div>
        <div class="card"><strong>${job.circuitSkipped}</strong><span>Skipped, circuit open</span></div>
        <div class="card"><strong>${job.retryCount}</strong><span>Retries</span></div>
        <div class="card"><strong>${job.sitemapUrls}</strong><span>From sitemaps</span></div>
    </div>

    <table>
        <thead>
        <tr><th class="num">Depth</th><th class="num">HTTP</th><th>Title</th><th>Address</th></tr>
        </thead>
        <tbody>
        <c:forEach var="item" items="${pages}">
            <tr>
                <td class="num">${item.depth}</td>
                <td class="num ${item.httpStatus >= 400 or item.httpStatus == 0 ? 'bad' : ''}">${item.httpStatus}</td>
                <td>
                    <a href="${pageContext.request.contextPath}/page?id=${item.id}">
                        <c:out value="${empty item.title ? '(no title)' : item.title}" />
                    </a>
                </td>
                <td class="url"><c:out value="${item.url}" /></td>
            </tr>
        </c:forEach>
        </tbody>
    </table>

    <nav class="pager">
        <c:if test="${screen > 1}">
            <a href="${pageContext.request.contextPath}/job?id=${job.id}&amp;p=${screen - 1}">Previous</a>
        </c:if>
        <span>Screen ${screen} of ${screens}</span>
        <c:if test="${screen < screens}">
            <a href="${pageContext.request.contextPath}/job?id=${job.id}&amp;p=${screen + 1}">Next</a>
        </c:if>
    </nav>
</main>
<%@ include file="footer.jspf" %>
</body>
</html>
