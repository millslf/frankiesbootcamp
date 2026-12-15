package com.frankies.bootcamp.servlet;

import com.frankies.bootcamp.model.AuthenticatedUser;
import com.frankies.bootcamp.model.BootcampAthlete;
import com.frankies.bootcamp.service.AccountDeletionService;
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

/** "Delete my account": a page that explains what goes, and a POST that does it after the person types DELETE. */
@WebServlet(name = "deleteAccount", value = "/app/delete-account")
public class DeleteAccountServlet extends HttpServlet {
    private static final Logger log = Logger.getLogger(DeleteAccountServlet.class);

    @Inject
    private AuthSessionService authSessionService;

    @Inject
    private AuthService authService;

    @Inject
    private AccountDeletionService accountDeletionService;

    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp) throws ServletException, IOException {
        try {
            BootcampAthlete athlete = requireLinkedAthlete(req);
            if (athlete == null) {
                resp.sendRedirect(req.getContextPath() + "/app");
                return;
            }
            show(req, resp, athlete, null);
        } catch (SQLException e) {
            log.error("Unable to load the delete account page", e);
            throw new ServletException("Unable to load the delete account page", e);
        }
    }

    @Override
    protected void doPost(HttpServletRequest req, HttpServletResponse resp) throws ServletException, IOException {
        try {
            BootcampAthlete athlete = requireLinkedAthlete(req);
            if (athlete == null) {
                resp.sendRedirect(req.getContextPath() + "/app");
                return;
            }
            AuthenticatedUser user = authSessionService.getAuthenticatedUser(req);
            try {
                AccountDeletionService.Result result = accountDeletionService.deleteAccount(user, athlete, req.getParameter("confirmation"));
                authSessionService.clear(req);
                if (req.getSession(false) != null) {
                    req.getSession(false).invalidate();
                }
                req.setAttribute("stravaAccessRevoked", result.stravaAccessRevoked());
                req.getRequestDispatcher("/account-deleted.jsp").forward(req, resp);
            } catch (IllegalArgumentException | IllegalStateException e) {
                show(req, resp, athlete, e.getMessage());
            }
        } catch (SQLException e) {
            log.error("Account deletion failed", e);
            throw new ServletException("Account deletion failed", e);
        }
    }

    private void show(HttpServletRequest req, HttpServletResponse resp, BootcampAthlete athlete, String error) throws ServletException, IOException, SQLException {
        List<String> blockers = accountDeletionService.blockers(athlete);
        req.setAttribute("deleteAccountBlockers", blockers);
        req.setAttribute("deleteAccountError", error);
        req.getRequestDispatcher("/app/delete-account.jsp").forward(req, resp);
    }

    /** The signed-in person's linked athlete, or null when they are not signed in or have not linked Strava. */
    private BootcampAthlete requireLinkedAthlete(HttpServletRequest req) throws SQLException {
        AuthenticatedUser authenticatedUser = authSessionService.getAuthenticatedUser(req);
        if (authenticatedUser == null) {
            return null;
        }
        BootcampAthlete athlete = authService.loadAthleteForUser(authenticatedUser);
        if (athlete == null || athlete.getId() == null || athlete.getId().isBlank() || athlete.getId().startsWith("local-")) {
            return null;
        }
        return athlete;
    }
}
