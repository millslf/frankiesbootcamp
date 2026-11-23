<%@ page language="java" contentType="text/html; charset=UTF-8" pageEncoding="UTF-8"%>
<!DOCTYPE html>
<html>
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover">
    <%@ include file="/WEB-INF/jspf/head-common.jspf" %>
    <title>Friendship Fitness Challenge Terms</title>

</head>
<body>
    <%@ include file="/WEB-INF/jspf/header.jspf" %>
    <%@ include file="/WEB-INF/jspf/terms-content.jspf" %>
    <%@ include file="/WEB-INF/jspf/footer.jspf" %>
    <!-- Load Bootstrap bundle ONCE per page, at the bottom -->
    <script nonce="<%= com.frankies.bootcamp.filter.CspFilter.nonce(request) %>" src="https://cdn.jsdelivr.net/npm/bootstrap@5.3.2/dist/js/bootstrap.bundle.min.js"></script>
</body>
</html>
