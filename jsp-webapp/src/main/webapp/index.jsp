<%@ page session="false" %>
<%-- Entry point: a scriptlet that uses the implicit objects request and response. --%>
<% response.sendRedirect(request.getContextPath() + "/dashboard"); %>
