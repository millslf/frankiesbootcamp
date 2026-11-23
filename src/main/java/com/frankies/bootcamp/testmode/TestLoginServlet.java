package com.frankies.bootcamp.testmode;

import com.frankies.bootcamp.model.AuthenticatedUser;
import com.frankies.bootcamp.model.BootcampAthlete;
import com.frankies.bootcamp.service.AuthService;
import com.frankies.bootcamp.service.AuthSessionService;
import jakarta.inject.Inject;
import jakarta.servlet.ServletException;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.jboss.logging.Logger;

import java.io.IOException;
import java.sql.SQLException;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Test mode only: log in as a ready-made test user (or any name and email you type) without Auth0.
 *
 * <p>It goes through the same code as the real login ({@code loginOrProvisionExternal}, then the normal session
 * setup), so the rest of the app behaves exactly as it would for an Auth0 user. Every request is a 404 unless test mode
 * is on, and test mode refuses to start against a production-looking database (see {@link TestModeGuard}).
 * Use /login?auth0=1 to test the real Auth0 login instead.
 */
@WebServlet(name = "testLogin", urlPatterns = TestMode.TEST_LOGIN_PATH)
public class TestLoginServlet extends HttpServlet {
    private static final Logger log = Logger.getLogger(TestLoginServlet.class);
    private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

    private record TestUser(String name, String email, String role) {
    }

    private static final List<TestUser> USERS = List.of(
            new TestUser("Alice Admin", "alice@test.local", "usually creates the competition"),
            new TestUser("Bob Builder", "bob@test.local", "usually gets invited"),
            new TestUser("Carol Coach", "carol@test.local", "a second invitee"),
            new TestUser("Dave Newcomer", "dave@test.local", "a brand-new account: cannot create competitions or invite for 24 hours")
    );

    @Inject
    private AuthService authService;

    @Inject
    private AuthSessionService authSessionService;

    @Inject
    private TestStravaStore testStore;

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
        resp.setContentType("text/html;charset=UTF-8");
        StringBuilder html = new StringBuilder();
        html.append("<!doctype html><html><head><meta charset='utf-8'><meta name='viewport' content='width=device-width, initial-scale=1'>")
                .append("<title>Test login</title><style>body{font-family:sans-serif;max-width:640px;margin:2rem auto;padding:0 1rem}")
                .append(".banner{background:#ffc107;padding:.5rem 1rem;border-radius:.5rem;font-weight:600}")
                .append("form{margin:.5rem 0}button{padding:.5rem 1rem;font-size:1rem;cursor:pointer}small{color:#555}</style></head><body>")
                .append("<div class='banner'>TEST MODE: log in without Auth0</div><h2>Choose a test user</h2>")
                .append("<p>Each one is a normal user as far as the app is concerned. After logging in, link Strava (it uses the fake Strava) ")
                .append("and create or join a competition. Use a private window per user to be logged in as two people at once.</p>");
        for (TestUser user : USERS) {
            html.append("<form method='post' action='test-login'>")
                    .append("<input type='hidden' name='email' value='").append(esc(user.email())).append("'>")
                    .append("<input type='hidden' name='name' value='").append(esc(user.name())).append("'>")
                    .append(user.email().startsWith("dave@") ? "<input type='hidden' name='fresh' value='1'>" : "")
                    .append("<button type='submit'>Log in as ").append(esc(user.name())).append("</button> ")
                    .append("<small>").append(esc(user.email())).append(" &middot; ").append(esc(user.role())).append("</small></form>");
        }
        html.append("<hr><h3>Or any name and email</h3>")
                .append("<p><small>Use your own address (for example you+bob@gmail.com) to receive the real invitation emails: ")
                .append("emails only go to addresses on the test allowlist.</small></p>")
                .append("<form method='post' action='test-login'>")
                .append("<p><label>Name <input name='name' value='My Test User' required></label> ")
                .append("<label>Email <input name='email' type='email' required></label></p>")
                .append("<button type='submit'>Log in</button></form>")
                .append("<hr><p><a href='login?auth0=1'>Log in with the real Auth0 instead</a></p>")
                .append("</body></html>");
        resp.getWriter().write(html.toString());
    }

    @Override
    protected void doPost(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        String email = req.getParameter("email") == null ? "" : req.getParameter("email").trim().toLowerCase(Locale.ROOT);
        String name = req.getParameter("name") == null ? "" : req.getParameter("name").trim();
        if (!EMAIL.matcher(email).matches() || email.length() > 120) {
            resp.sendError(HttpServletResponse.SC_BAD_REQUEST, "A valid email is required.");
            return;
        }
        if (name.isBlank()) {
            name = email;
        }
        if (name.length() > 60) {
            name = name.substring(0, 60);
        }
        try {
            req.getSession(true);
            AuthenticatedUser user = authService.loginOrProvisionExternal("test", "test|" + email, email, name);
            if (!"1".equals(req.getParameter("fresh"))) {
                testStore.ageUserAccount(user.getUserId(), 2);
            }
            BootcampAthlete athlete = authService.loadAthleteForUser(user);
            req.changeSessionId();
            authSessionService.storeAuthenticatedUser(req, user, athlete);
            log.infof("Test login as %s", email);
            resp.sendRedirect(req.getContextPath() + "/app/");
        } catch (SQLException | IllegalArgumentException e) {
            log.error("Test login failed", e);
            resp.sendError(HttpServletResponse.SC_INTERNAL_SERVER_ERROR, "Test login failed, see the server log.");
        }
    }

    private static String esc(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;");
    }
}
