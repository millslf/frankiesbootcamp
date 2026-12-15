<%@ page language="java" contentType="text/html; charset=UTF-8" pageEncoding="UTF-8"%>
<%
    boolean revoked = Boolean.TRUE.equals(request.getAttribute("stravaAccessRevoked"));
%>
<!DOCTYPE html>
<html>
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover">
    <%@ include file="/WEB-INF/jspf/head-common.jspf" %>
    <title>Account deleted - Frankie's Bootcamp</title>
</head>
<body>
    <%@ include file="/WEB-INF/jspf/header.jspf" %>
    <div class="page-wrap">
        <div class="page-card">
            <div class="page-body page-typography">
                <h1>Your account has been deleted</h1>
                <p>Everything we stored about you is gone. Thanks for taking part, and you're always welcome back.</p>
                <% if (revoked) { %>
                <p>We also asked Strava to revoke our access to your account.</p>
                <% } else { %>
                <p><strong>One more step for you:</strong> we couldn't reach Strava to revoke our access. To be sure, open Strava &rarr; Settings &rarr; My Apps and remove Frankie's Bootcamp.</p>
                <% } %>
                <a class="btn btn-outline-secondary" href="<%=ctx%>/">Back to the home page</a>
            </div>
        </div>
    </div>
    <%@ include file="/WEB-INF/jspf/footer.jspf" %>
</body>
</html>
