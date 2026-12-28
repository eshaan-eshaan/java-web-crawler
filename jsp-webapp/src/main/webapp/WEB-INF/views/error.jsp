<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" session="false" isErrorPage="true" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<c:set var="code" value="${requestScope['jakarta.servlet.error.status_code']}" />
<!DOCTYPE html>
<html lang="en">
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1">
    <title>Error ${code} | Java Web Crawler</title>
    <link rel="stylesheet" href="${pageContext.request.contextPath}/css/style.css">
</head>
<body class="centered">
<main class="box">
    <h1>${code == 404 ? 'Page not found' : code == 400 ? 'Bad request' : 'Something went wrong'}</h1>
    <p class="muted">
        Error ${code}.
        <c:choose>
            <c:when test="${code == 404}">There is nothing at this address.</c:when>
            <c:when test="${code == 400}">The address is missing a valid number.</c:when>
            <c:otherwise>Check that the database is running, then try again.</c:otherwise>
        </c:choose>
    </p>
    <p><a href="${pageContext.request.contextPath}/dashboard">Back to the dashboard</a></p>
</main>
</body>
</html>
