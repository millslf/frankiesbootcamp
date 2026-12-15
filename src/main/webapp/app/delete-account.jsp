<%@ page language="java" contentType="text/html; charset=UTF-8" pageEncoding="UTF-8"%>
<%@ page import="java.util.List" %>
<%@ page import="com.frankies.bootcamp.util.HtmlText" %>
<%
    List<String> blockers = (List<String>) request.getAttribute("deleteAccountBlockers");
    String error = (String) request.getAttribute("deleteAccountError");
    boolean blocked = blockers != null && !blockers.isEmpty();
%>
<!DOCTYPE html>
<html>
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover">
    <%@ include file="/WEB-INF/jspf/head-common.jspf" %>
    <title>Delete my account - Frankie's Bootcamp</title>
</head>
<body>
    <%@ include file="/WEB-INF/jspf/header.jspf" %>
    <div class="page-wrap">
        <div class="page-card">
            <div class="page-body page-typography">
                <h1>Delete my account</h1>
                <p>This removes everything we store about you. It can't be undone.</p>

                <p class="section-title">What gets deleted</p>
                <ul>
                    <li>Your activities, weekly results and scores in every competition you joined</li>
                    <li>Competitions that only you were in</li>
                    <li>Your FrankiZen chat messages, profile text and sign-in record</li>
                    <li>Invitations you sent or received</li>
                    <li>Our access to your Strava account (we ask Strava to revoke it)</li>
                </ul>

                <p class="section-title">What stays</p>
                <ul>
                    <li>Other people's results. In finished competitions your name in the weekly winners becomes &ldquo;Former member&rdquo;. In live ones, results are recalculated without you each night.</li>
                    <li>Backups keep a copy for up to 30 days, then it ages out.</li>
                    <li>Your login with the sign-in provider (Auth0 / Google) isn't ours to delete. Signing in again later would start a fresh, empty account.</li>
                </ul>

                <% if (error != null && !error.isBlank()) { %>
                <div class="alert alert-danger"><%= HtmlText.escape(error) %></div>
                <% } %>

                <% if (blocked) { %>
                <div class="alert alert-warning">
                    You are the only admin of <strong><%= HtmlText.escape(String.join(", ", blockers)) %></strong>, and other people are still in it.
                    End the competition, or make someone else an admin, then come back here.
                    <div class="mt-2"><a class="btn btn-sm btn-outline-secondary" href="<%=ctx%>/app/competitions">Go to my competitions</a></div>
                </div>
                <% } else { %>
                <form method="post" action="<%=ctx%>/app/delete-account" class="mt-3" data-confirm="Delete your account for good?">
                    <label class="form-label" for="confirmation">Type <strong>DELETE</strong> to confirm</label>
                    <input class="form-control mb-3" style="max-width: 16rem;" id="confirmation" name="confirmation" autocomplete="off" required>
                    <button type="submit" class="btn btn-danger">Delete my account for good</button>
                    <a class="btn btn-outline-secondary ms-2" href="<%=ctx%>/app">Cancel</a>
                </form>
                <% } %>
            </div>
        </div>
    </div>
    <%@ include file="/WEB-INF/jspf/footer.jspf" %>
</body>
</html>
