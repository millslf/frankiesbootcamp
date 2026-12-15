package com.frankies.bootcamp.testmode;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import jakarta.inject.Inject;
import jakarta.servlet.ServletException;
import jakarta.servlet.annotation.MultipartConfig;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.jboss.logging.Logger;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * A small fake of the parts of Strava the app uses, for test mode only (every request is a 404 otherwise).
 * Point the app at it with STRAVA_API_BASE=http://localhost:8080/test-strava/v3 and
 * STRAVA_AUTHORIZE_URL=http://localhost:8080/test-strava/authorize.
 *
 * <p>Pages and endpoints:
 * <ul>
 *   <li>GET  /authorize, /authorize/new : a stand-in for Strava's "Authorize" screen. Pick (or create) a fake athlete.</li>
 *   <li>POST /v3/oauth/token            : code exchange and token refresh (tokens really expire).</li>
 *   <li>GET  /v3/athlete, /v3/athlete/activities, /v3/activities/{id}, /v3/push_subscriptions</li>
 * </ul>
 * Deleted activities answer 404 and private ones answer 403, exactly what the webhook verification looks for.
 */
@WebServlet(name = "testStrava", urlPatterns = "/test-strava/*")
@MultipartConfig
public class TestStravaServlet extends HttpServlet {
    private static final Logger log = Logger.getLogger(TestStravaServlet.class);
    private static final Gson GSON = new Gson();

    @Inject
    private TestStravaStore store;

    @Override
    protected void service(HttpServletRequest req, HttpServletResponse resp) throws ServletException, IOException {
        if (!TestMode.enabled()) {
            resp.sendError(HttpServletResponse.SC_NOT_FOUND);
            return;
        }
        super.service(req, resp);
    }

    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        String path = req.getPathInfo() == null ? "" : req.getPathInfo();
        try {
            if (path.equals("/authorize")) {
                authorizePage(req, resp);
            } else if (path.equals("/authorize/new")) {
                authorizeNew(req, resp);
            } else if (path.equals("/v3/athlete")) {
                athlete(req, resp);
            } else if (path.equals("/v3/athlete/activities")) {
                activities(req, resp);
            } else if (path.startsWith("/v3/activities/")) {
                activityById(req, resp, path.substring("/v3/activities/".length()));
            } else if (path.equals("/v3/push_subscriptions")) {
                pushSubscriptions(resp);
            } else {
                resp.sendError(HttpServletResponse.SC_NOT_FOUND);
            }
        } catch (SQLException e) {
            log.error("Fake Strava failed on GET " + path, e);
            resp.sendError(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
        }
    }

    @Override
    protected void doPost(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        String path = req.getPathInfo() == null ? "" : req.getPathInfo();
        try {
            if (path.equals("/v3/oauth/token")) {
                token(req, resp);
            } else if (path.equals("/v3/oauth/deauthorize")) {
                // Real Strava revokes the access token; the fake just says yes (the app's database is what the tests check).
                resp.setContentType("application/json;charset=UTF-8");
                resp.getWriter().write("{\"access_token\":\"" + (req.getParameter("access_token") == null ? "" : "revoked") + "\"}");
            } else {
                resp.sendError(HttpServletResponse.SC_NOT_FOUND);
            }
        } catch (SQLException e) {
            log.error("Fake Strava failed on POST " + path, e);
            resp.sendError(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
        }
    }

    // ---- the "Authorize" screen

    private void authorizePage(HttpServletRequest req, HttpServletResponse resp) throws IOException, SQLException {
        String redirectUri = req.getParameter("redirect_uri");
        String state = req.getParameter("state");
        if (!validRedirect(redirectUri)) {
            resp.sendError(HttpServletResponse.SC_BAD_REQUEST, "redirect_uri is required");
            return;
        }
        List<TestStravaStore.FakeAthlete> athletes = store.listAthletes();
        resp.setContentType("text/html;charset=UTF-8");
        StringBuilder html = new StringBuilder(pageStart("Authorize Frankies Bootcamp"));
        html.append("<p>This is the <b>fake Strava</b> for testing. Choose which fake athlete you want to link to your login.</p>");
        if (athletes.isEmpty()) {
            html.append("<p>No fake athletes yet. Create one below.</p>");
        }
        html.append("<ul>");
        for (TestStravaStore.FakeAthlete athlete : athletes) {
            html.append("<li><a href='").append(esc(callbackUrl(redirectUri, state, athlete.id()))).append("'>")
                    .append("Authorize as ").append(esc(athlete.displayName())).append("</a> <small>(Strava id ").append(athlete.id()).append(")</small></li>");
        }
        html.append("</ul><hr><h3>Create a new fake athlete</h3>")
                .append("<form method='get' action='authorize/new'>")
                .append("<input type='hidden' name='redirect_uri' value='").append(esc(redirectUri)).append("'>")
                .append("<input type='hidden' name='state' value='").append(esc(state == null ? "" : state)).append("'>")
                .append("<p><label>First name <input name='first' value='Test' required></label> ")
                .append("<label>Last name <input name='last' value='Athlete ").append(athletes.size() + 1).append("' required></label> ")
                .append("<label>Sex <select name='sex'><option>M</option><option>F</option></select></label></p>")
                .append("<p>They get ").append(TestStravaStore.DEFAULT_HISTORY_WEEKS).append(" weeks of generated training history.</p>")
                .append("<button type='submit'>Create and authorize</button></form>");
        html.append(pageEnd());
        resp.getWriter().write(html.toString());
    }

    private void authorizeNew(HttpServletRequest req, HttpServletResponse resp) throws IOException, SQLException {
        String redirectUri = req.getParameter("redirect_uri");
        if (!validRedirect(redirectUri)) {
            resp.sendError(HttpServletResponse.SC_BAD_REQUEST, "redirect_uri is required");
            return;
        }
        String first = clean(req.getParameter("first"), "Test");
        String last = clean(req.getParameter("last"), "Athlete");
        String sex = "F".equalsIgnoreCase(req.getParameter("sex")) ? "F" : "M";
        TestStravaStore.FakeAthlete athlete = store.createAthleteWithHistory(first, last, sex, TestStravaStore.DEFAULT_HISTORY_WEEKS);
        resp.sendRedirect(callbackUrl(redirectUri, req.getParameter("state"), athlete.id()));
    }

    private static String callbackUrl(String redirectUri, String state, long athleteId) {
        return redirectUri + (redirectUri.contains("?") ? "&" : "?")
                + "state=" + URLEncoder.encode(state == null ? "" : state, StandardCharsets.UTF_8)
                + "&code=" + TestStravaTokens.authCode(athleteId)
                + "&scope=read,activity:read";
    }

    private static boolean validRedirect(String uri) {
        return uri != null && (uri.startsWith("http://") || uri.startsWith("https://"));
    }

    // ---- API

    private void token(HttpServletRequest req, HttpServletResponse resp) throws IOException, SQLException {
        String grantType = param(req, "grant_type");
        Long athleteId;
        boolean firstLink = "authorization_code".equals(grantType);
        if (firstLink) {
            athleteId = TestStravaTokens.athleteFromAuthCode(param(req, "code"));
        } else if ("refresh_token".equals(grantType)) {
            athleteId = TestStravaTokens.athleteFromRefreshToken(param(req, "refresh_token"));
        } else {
            json(resp, 400, error("unsupported grant_type"));
            return;
        }
        TestStravaStore.FakeAthlete athlete = athleteId == null ? null : store.findAthlete(athleteId);
        if (athlete == null) {
            json(resp, 400, error("Bad Request: invalid code or refresh token"));
            return;
        }
        long ttl = Long.getLong("TEST_STRAVA_TOKEN_TTL_SECONDS", 21_600L);
        long expiresAt = Instant.now().getEpochSecond() + ttl;
        JsonObject out = new JsonObject();
        out.addProperty("token_type", "Bearer");
        out.addProperty("expires_at", expiresAt);
        out.addProperty("expires_in", ttl);
        out.addProperty("refresh_token", TestStravaTokens.refreshToken(athlete.id()));
        out.addProperty("access_token", TestStravaTokens.accessToken(athlete.id(), expiresAt));
        if (firstLink) {
            out.add("athlete", athleteJson(athlete));
        }
        json(resp, 200, out);
    }

    private void athlete(HttpServletRequest req, HttpServletResponse resp) throws IOException, SQLException {
        Long athleteId = authorize(req, resp);
        if (athleteId == null) {
            return;
        }
        TestStravaStore.FakeAthlete athlete = store.findAthlete(athleteId);
        if (athlete == null) {
            json(resp, 404, error("Record Not Found"));
            return;
        }
        json(resp, 200, athleteJson(athlete));
    }

    private void activities(HttpServletRequest req, HttpServletResponse resp) throws IOException, SQLException {
        Long athleteId = authorize(req, resp);
        if (athleteId == null) {
            return;
        }
        long after = longParam(req, "after", 0L);
        String beforeRaw = req.getParameter("before");
        Long before = beforeRaw == null || beforeRaw.isBlank() ? null : Long.valueOf(beforeRaw);
        int perPage = (int) Math.max(1, Math.min(200, longParam(req, "per_page", 30L)));
        int page = (int) Math.max(1, longParam(req, "page", 1L));
        JsonArray array = new JsonArray();
        for (TestStravaStore.FakeActivity activity : store.listActivities(athleteId, after, before, perPage, page)) {
            array.add(activityJson(activity));
        }
        json(resp, 200, array);
    }

    private void activityById(HttpServletRequest req, HttpServletResponse resp, String rawId) throws IOException, SQLException {
        Long athleteId = authorize(req, resp);
        if (athleteId == null) {
            return;
        }
        long id;
        try {
            id = Long.parseLong(rawId);
        } catch (NumberFormatException e) {
            json(resp, 404, error("Record Not Found"));
            return;
        }
        TestStravaStore.FakeActivity activity = store.findActivity(id);
        if (activity == null || activity.deleted() || activity.athleteId() != athleteId) {
            json(resp, 404, error("Record Not Found"));          // gone, or not yours
        } else if (activity.isPrivate()) {
            json(resp, 403, error("Authorization Error"));       // private needs activity:read_all, which the app does not have
        } else {
            json(resp, 200, activityJson(activity));
        }
    }

    private void pushSubscriptions(HttpServletResponse resp) throws IOException {
        JsonArray array = new JsonArray();
        JsonObject subscription = new JsonObject();
        subscription.addProperty("id", 1);
        subscription.addProperty("resource_state", 2);
        subscription.addProperty("callback_url", "http://localhost/api/strava/webhook");
        array.add(subscription);
        json(resp, 200, array);
    }

    /** Returns the athlete id behind a valid, unexpired bearer token, or writes a 401 and returns null. */
    private Long authorize(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        TestStravaTokens.AccessToken token = TestStravaTokens.parseAccessToken(TestStravaTokens.bearer(req.getHeader("Authorization")));
        if (token == null || token.expiresAt() <= Instant.now().getEpochSecond()) {
            JsonObject body = error("Authorization Error");
            body.addProperty("hint", "missing, malformed or expired fake access token");
            json(resp, 401, body);
            return null;
        }
        return token.athleteId();
    }

    // ---- JSON shapes (the same field names the real Strava uses)

    static JsonObject athleteJson(TestStravaStore.FakeAthlete a) {
        JsonObject o = new JsonObject();
        o.addProperty("id", a.id());
        o.addProperty("resource_state", 2);
        o.addProperty("firstname", a.firstname());
        o.addProperty("lastname", a.lastname());
        o.addProperty("sex", a.sex());
        o.addProperty("city", a.city());
        o.addProperty("state", a.state());
        o.addProperty("country", a.country());
        o.addProperty("profile_medium", "");
        o.addProperty("profile", "");
        o.addProperty("premium", false);
        o.addProperty("summit", false);
        return o;
    }

    static JsonObject activityJson(TestStravaStore.FakeActivity a) {
        ZonedDateTime local = Instant.ofEpochSecond(a.startEpoch()).atZone(TestActivityGenerator.ZONE);
        JsonObject o = new JsonObject();
        o.addProperty("id", a.id());
        o.addProperty("resource_state", 2);
        o.addProperty("name", a.name());
        o.addProperty("type", a.type());
        o.addProperty("sport_type", a.sportType());
        o.addProperty("distance", a.distanceMeters());
        o.addProperty("moving_time", a.movingSeconds());
        o.addProperty("elapsed_time", a.elapsedSeconds());
        o.addProperty("start_date", Instant.ofEpochSecond(a.startEpoch()).toString());
        o.addProperty("start_date_local", local.toLocalDateTime().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME) + "Z");
        o.addProperty("timezone", "(GMT+10:00) Australia/Sydney");
        o.addProperty("utc_offset", (double) local.getOffset().getTotalSeconds());
        o.addProperty("visibility", "everyone");
        o.addProperty("manual", false);
        o.addProperty("trainer", false);
        o.addProperty("commute", false);
        o.addProperty("flagged", false);
        o.addProperty("average_speed", a.movingSeconds() == 0 ? 0.0 : a.distanceMeters() / a.movingSeconds());
        JsonObject athlete = new JsonObject();
        athlete.addProperty("id", a.athleteId());
        athlete.addProperty("resource_state", 1);
        o.add("athlete", athlete);
        return o;
    }

    private static JsonObject error(String message) {
        JsonObject o = new JsonObject();
        o.addProperty("message", message);
        return o;
    }

    private static void json(HttpServletResponse resp, int status, Object body) throws IOException {
        resp.setStatus(status);
        resp.setContentType("application/json;charset=UTF-8");
        resp.getWriter().write(GSON.toJson(body));
    }

    // ---- small helpers

    /** Reads a form field whether the app sent it url-encoded or as multipart (OkHttp's MultipartBody). */
    private static String param(HttpServletRequest req, String name) throws IOException {
        String value = req.getParameter(name);
        if (value != null) {
            return value;
        }
        try {
            var part = req.getPart(name);
            if (part != null) {
                return new String(part.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            }
        } catch (ServletException | IllegalStateException e) {
            // not a multipart request
        }
        return null;
    }

    private static long longParam(HttpServletRequest req, String name, long fallback) {
        try {
            String raw = req.getParameter(name);
            return raw == null || raw.isBlank() ? fallback : Long.parseLong(raw.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static String clean(String value, String fallback) {
        if (value == null || value.isBlank()) {
            return fallback;
        }
        String trimmed = value.trim();
        return trimmed.length() > 60 ? trimmed.substring(0, 60) : trimmed;
    }

    private static String esc(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;");
    }

    private static String pageStart(String title) {
        return "<!doctype html><html><head><meta charset='utf-8'><meta name='viewport' content='width=device-width, initial-scale=1'>"
                + "<title>" + esc(title) + "</title><style>body{font-family:sans-serif;max-width:640px;margin:2rem auto;padding:0 1rem}"
                + ".banner{background:#ffc107;padding:.5rem 1rem;border-radius:.5rem;font-weight:600}li{margin:.4rem 0}</style></head><body>"
                + "<div class='banner'>TEST MODE: this is a fake Strava, not strava.com</div><h2>" + esc(title) + "</h2>";
    }

    private static String pageEnd() {
        return "</body></html>";
    }
}
