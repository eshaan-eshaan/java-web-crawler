<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" session="false" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<%@ taglib prefix="fn" uri="jakarta.tags.functions" %>
<!DOCTYPE html>
<html lang="en">
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1">
    <title>Search | Java Web Crawler</title>
    <link rel="stylesheet" href="${pageContext.request.contextPath}/css/style.css">
</head>
<body>
<jsp:include page="header.jsp">
    <jsp:param name="active" value="search" />
</jsp:include>
<main>
    <h1>Search crawled pages</h1>

    <form class="searchbar" method="get" action="${pageContext.request.contextPath}/search">
        <input name="q" value="${fn:escapeXml(query)}" maxlength="100" placeholder="Words from a title or page text"
               aria-label="Search words">
        <select name="job" aria-label="Crawl">
            <option value="">All crawls</option>
            <c:forEach var="job" items="${jobs}">
                <option value="${job.id}" ${job.id == selectedJob ? 'selected' : ''}>
                    Crawl #${job.id} (<c:out value="${job.site}" />)
                </option>
            </c:forEach>
        </select>
        <button type="submit">Search</button>
    </form>

    <c:if test="${not empty query}">
        <c:choose>
            <c:when test="${total == 0}">
                <p class="muted">No pages match <strong><c:out value="${query}" /></strong>.</p>
            </c:when>
            <c:otherwise>
                <p class="muted">${total} matching pages, showing ${fn:length(hits)}.</p>
                <c:forEach var="hit" items="${hits}">
                    <article class="hit">
                        <h2>
                            <a href="${pageContext.request.contextPath}/page?id=${hit.pageId}">
                                <c:out value="${empty hit.title ? hit.url : hit.title}" />
                            </a>
                        </h2>
                        <p class="url">Crawl #${hit.jobId}: <c:out value="${hit.url}" /></p>
                        <%-- Escape first, then turn the « » markers into highlight tags. --%>
                        <p>${fn:replace(fn:replace(fn:escapeXml(hit.snippet), '«', '<mark>'), '»', '</mark>')}</p>
                    </article>
                </c:forEach>
            </c:otherwise>
        </c:choose>
    </c:if>
</main>
<%@ include file="footer.jspf" %>
</body>
</html>
