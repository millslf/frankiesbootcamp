package com.frankies.bootcamp.servlet;

import com.frankies.bootcamp.model.BootcampAthlete;
import com.frankies.bootcamp.model.AuthenticatedUser;
import com.frankies.bootcamp.model.CompetitionSummaryView;
import com.frankies.bootcamp.model.OnboardingState;
import com.frankies.bootcamp.model.OnboardingStatus;
import com.frankies.bootcamp.model.CompetitionInvitationView;
import com.frankies.bootcamp.service.AuthService;
import com.frankies.bootcamp.service.OnboardingStateService;
import com.frankies.bootcamp.service.StravaService;
import com.frankies.bootcamp.service.AuthSessionService;
import com.frankies.bootcamp.service.DBService;
import com.frankies.bootcamp.service.CompetitionAccessService;
import com.frankies.bootcamp.service.CompetitionInvitationService;
import jakarta.inject.Inject;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.*;
import org.jboss.logging.Logger;

import java.io.IOException;
import java.io.PrintWriter;
import java.sql.SQLException;
import java.util.HashSet;
import java.util.Set;

public class BootcampServlet extends HttpServlet {
    private static final String SITE_HIT_LOGGED_SESSION_KEY = "siteHitLogged";

    @Inject
    private AuthSessionService authSessionService;
    @Inject
    private DBService dbService;
    @Inject
    private AuthService authService;
    @Inject
    private OnboardingStateService onboardingStateService;
    @Inject
    private StravaService stravaService;
    @Inject
    private CompetitionInvitationService competitionInvitationService;
    @Inject
    private CompetitionAccessService competitionAccessService;

    private static final Logger log = Logger.getLogger(BootcampServlet.class);

    @Override
    protected void service(HttpServletRequest req, HttpServletResponse resp)
            throws ServletException, IOException {

        HttpSession session = req.getSession(true);
        AuthenticatedUser authenticatedUser = authSessionService.getAuthenticatedUser(req);
        BootcampAthlete athlete = null;

        if (authenticatedUser == null || authenticatedUser.getEmail() == null || authenticatedUser.getEmail().isBlank()) {
            unauthorized(resp, "Login required");
            return;
        }

        try {
            athlete = authService.loadAthleteForUser(authenticatedUser);
            req.setAttribute("competitionSetupAllowed", competitionAccessService.canAccessCompetitionSetup(authenticatedUser));
            session.setAttribute("competitionSetupAllowed", competitionAccessService.canAccessCompetitionSetup(authenticatedUser));
            if (session.getAttribute(SITE_HIT_LOGGED_SESSION_KEY) == null) {
                log.info("Site hit by " + authenticatedUser.getEmail());
                session.setAttribute(SITE_HIT_LOGGED_SESSION_KEY, Boolean.TRUE);
            }
            syncSelectedCompetition(req, athlete);
            log.infof("Bootcamp selectedCompetition after sync: request=%s session=%s athlete=%s user=%s", req.getAttribute("selectedCompetitionId"), authSessionService.getSelectedCompetitionId(req), athlete == null ? null : athlete.getId(), authenticatedUser.getUserId());
            OnboardingStatus onboardingStatus = onboardingStateService.resolve(authenticatedUser, athlete);
            applyOnboardingAttributes(req, session, authenticatedUser, athlete, onboardingStatus);
            log.infof("Bootcamp selectedCompetition after onboarding: request=%s session=%s onboardingState=%s", req.getAttribute("selectedCompetitionId"), authSessionService.getSelectedCompetitionId(req), onboardingStatus.getState());
            applyInvitationAttributes(req, authenticatedUser, athlete);

            if (isCompetitionManagementPath(req.getContextPath(), req.getRequestURI())) {
                if (athlete != null) {
                    log.debug("Competition management page bypassed onboarding gate for athlete: " + authenticatedUser.getEmail());
                }
                req.setAttribute("athlete", athlete);
                req.setAttribute("athleteName", session.getAttribute("athleteName"));
                req.setAttribute("athleteEmail", session.getAttribute("athleteEmail"));
                super.service(req, resp);
                return;
            }

            if (onboardingStatus.getState() == OnboardingState.STRAVA_PENDING) {
                log.debug("Strava link required: " + authenticatedUser.getEmail());
                forwardToStravaOnboarding(req, resp, authenticatedUser, onboardingStatus);
                return;
            }

            // People with an invitation but no competition yet must be able to open and answer it, otherwise the
            // "View invitations" button just shows the onboarding page again. (Strava must still be linked: that gate is above.)
            if (isInvitationPath(req.getContextPath(), req.getRequestURI())) {
                req.setAttribute("athlete", athlete);
                req.setAttribute("athleteName", session.getAttribute("athleteName"));
                req.setAttribute("athleteEmail", session.getAttribute("athleteEmail"));
                super.service(req, resp);
                return;
            }

            if (onboardingStatus.getState() == OnboardingState.COMPETITION_PENDING) {
                log.debug("Competition onboarding required: " + authenticatedUser.getEmail());
                req.getRequestDispatcher("/app/competition-onboarding.jsp").forward(req, resp);
                return;
            }

            if (onboardingStatus.getState() == OnboardingState.COMPETITION_STARTS_SOON) {
                log.debug("Competition starts soon for athlete: " + authenticatedUser.getEmail());
                Long selectedCompetitionId = authSessionService.getSelectedCompetitionId(req);
                req.setAttribute("selectedCompetitionId", selectedCompetitionId);
                if (selectedCompetitionId != null) {
                    // Without these the History, Summary and Insights tabs answer "A linked athlete is required" for someone
                    // whose only competitions are past or upcoming.
                    req.setAttribute("athlete", athlete);
                    req.setAttribute("athleteName", session.getAttribute("athleteName"));
                    req.setAttribute("athleteEmail", session.getAttribute("athleteEmail"));
                    super.service(req, resp);
                    return;
                }
                req.getRequestDispatcher("/app/competition-starts-soon.jsp").forward(req, resp);
                return;
            }

            if ((onboardingStatus.getState() == OnboardingState.COMPETITION_SELECTION_REQUIRED
                    || onboardingStatus.getState() == OnboardingState.COMPETITION_HISTORY_ONLY)
                    && authSessionService.getSelectedCompetitionId(req) == null) {
                log.debug("Competition selection page required for athlete: " + authenticatedUser.getEmail());
                resp.sendRedirect(req.getContextPath() + "/app/competitions");
                return;
            }

            String pendingInviteToken = authSessionService.getPendingInvitationToken(req);
            if (pendingInviteToken != null && !isInvitationPath(req)) {
                CompetitionInvitationView invitation = competitionInvitationService.resolveInvitationToken(pendingInviteToken);
                if (invitation != null && invitation.isPending()) {
                    req.setAttribute("pendingInvitation", invitation);
                    req.getRequestDispatcher("/app/invitations").forward(req, resp);
                    return;
                }
                authSessionService.clearPendingInvitationToken(req);
            }

            if (athlete != null) {
                log.debug("Athlete authorised: " + buildDisplayName(athlete, authenticatedUser.getEmail()));
            }
        } catch (SQLException e) {
            log.error("Error resolving onboarding state", e);
            resp.sendError(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
            return;
        }

        // Expose on the request for convenience
        req.setAttribute("athlete", athlete);
        req.setAttribute("athleteName", session.getAttribute("athleteName"));
        req.setAttribute("athleteEmail", session.getAttribute("athleteEmail"));

        super.service(req, resp);
    }

    private static String buildDisplayName(BootcampAthlete a, String fallbackEmail) {
        String first = safe(a.getFirstname());
        String last  = safe(a.getLastname());
        String name  = (first + " " + last).trim();
        if (name.isEmpty()) {
            int at = (fallbackEmail == null) ? -1 : fallbackEmail.indexOf('@');
            name = (at > 0) ? fallbackEmail.substring(0, at)
                    : (fallbackEmail != null ? fallbackEmail : "Athlete");
        }
        return name;
    }

    private static String safe(String s) { return s == null ? "" : s; }

    private static void unauthorized(HttpServletResponse resp, String message) throws IOException {
        resp.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        resp.setContentType("text/html; charset=UTF-8");
        try (PrintWriter out = resp.getWriter()) {
            out.println("<!doctype html><html><body>");
            out.println("<h1>401 " + message + "</h1>");
            out.println("<p><a href=\"/\">Back to home</a></p>");
            out.println("</body></html>");
        }
    }

    private void forwardToStravaOnboarding(HttpServletRequest req,
                                           HttpServletResponse resp,
                                           AuthenticatedUser authenticatedUser,
                                           OnboardingStatus onboardingStatus) throws ServletException, IOException {
        String clientId = stravaService.getClientId();
        String callback = stravaService.buildCallbackUrl(req);

        req.setAttribute("stravaClientId", clientId);
        req.setAttribute("stravaCallback", callback);
        req.setAttribute("stravaOnboardingUser", authenticatedUser);
        req.setAttribute("onboardingStatus", onboardingStatus);
        req.getRequestDispatcher("/app/strava-onboarding.jsp").forward(req, resp);
    }

    private void applyOnboardingAttributes(HttpServletRequest req,
                                           HttpSession session,
                                           AuthenticatedUser authenticatedUser,
                                           BootcampAthlete athlete,
                                           OnboardingStatus onboardingStatus) throws SQLException {
        req.setAttribute("onboardingStatus", onboardingStatus);
        req.setAttribute("onboardingState", onboardingStatus.getState());

        session.setAttribute("athlete", athlete);
        session.setAttribute("athleteEmail", authenticatedUser.getEmail());
        session.setAttribute("athleteName", authenticatedUser.getDisplayName());
        Long storedCompetitionId = authSessionService.getSelectedCompetitionId(req);
        Long lastViewedCompetitionId = authSessionService.getLastViewedCompetitionId(req);
        Long selectedCompetitionId = defaultSelectedCompetitionId(storedCompetitionId, lastViewedCompetitionId, onboardingStatus);
        if (storedCompetitionId == null && selectedCompetitionId != null) {
            authSessionService.setSelectedCompetitionId(req, selectedCompetitionId);
        }
        req.setAttribute("activeCompetitions", onboardingStatus.getActiveCompetitions());
        req.setAttribute("pastCompetitions", onboardingStatus.getPastCompetitions());
        req.setAttribute("activeCompetitionAdminIds", loadAdminCompetitionIds(athlete, onboardingStatus));
        req.setAttribute("selectedCompetitionId", authSessionService.getSelectedCompetitionId(req));
        log.infof("Bootcamp applyOnboardingAttributes set selectedCompetitionId=%s stored=%s lastViewed=%s activeCount=%d pastCount=%d",
                req.getAttribute("selectedCompetitionId"),
                storedCompetitionId,
                lastViewedCompetitionId,
                onboardingStatus.getActiveCompetitions().size(),
                onboardingStatus.getPastCompetitions().size());
        session.setAttribute("activeCompetitions", onboardingStatus.getActiveCompetitions());
        session.setAttribute("pastCompetitions", onboardingStatus.getPastCompetitions());
        session.setAttribute("activeCompetitionAdminIds", loadAdminCompetitionIds(athlete, onboardingStatus));
        session.setAttribute("selectedCompetitionId", authSessionService.getSelectedCompetitionId(req));
    }

    private Set<Long> loadAdminCompetitionIds(BootcampAthlete athlete, OnboardingStatus onboardingStatus) throws SQLException {
        Set<Long> adminCompetitionIds = new HashSet<>();
        if (athlete == null || athlete.getId() == null || athlete.getId().isBlank() || onboardingStatus == null) {
            return adminCompetitionIds;
        }
        for (CompetitionSummaryView competition : onboardingStatus.getActiveCompetitions()) {
            if (competitionInvitationService.isAdmin(competition.getId(), athlete.getId())) {
                adminCompetitionIds.add(competition.getId());
            }
        }
        return adminCompetitionIds;
    }

    private void applyInvitationAttributes(HttpServletRequest req, AuthenticatedUser authenticatedUser, BootcampAthlete athlete) {
        try {
            req.setAttribute("pendingCompetitionInvitations", competitionInvitationService.listPendingForUser(authenticatedUser, athlete));
            Long selectedCompetitionId = authSessionService.getSelectedCompetitionId(req);
            if (selectedCompetitionId != null && athlete != null && athlete.getId() != null && !athlete.getId().isBlank()) {
                req.setAttribute("selectedCompetitionAdmin", competitionInvitationService.isAdmin(selectedCompetitionId, athlete.getId()));
            } else {
                req.setAttribute("selectedCompetitionAdmin", Boolean.FALSE);
            }
        } catch (SQLException e) {
            log.error("Unable to load competition invitation attributes", e);
            throw new RuntimeException("Unable to load competition invitations", e);
        }
    }

    private boolean isInvitationPath(HttpServletRequest req) {
        return isInvitationPath(req.getContextPath(), req.getRequestURI());
    }

    static boolean isInvitationPath(String contextPath, String requestUri) {
        String path = requestUri.substring(contextPath.length());
        return "/app/invitations".equals(path) || "/app/invitations/respond".equals(path) || "/app/competition-invitations".equals(path);
    }

    static Long defaultSelectedCompetitionId(Long storedCompetitionId,
                                             Long lastViewedCompetitionId,
                                             OnboardingStatus onboardingStatus) {
        if (storedCompetitionId != null || onboardingStatus == null) {
            return storedCompetitionId;
        }
        if (lastViewedCompetitionId != null) {
            CompetitionSummaryView lastViewedCompetition = findCompetitionById(onboardingStatus, lastViewedCompetitionId);
            if (lastViewedCompetition != null) {
                return lastViewedCompetition.getId();
            }
        }
        if (onboardingStatus.getActiveCompetitions().size() == 1) {
            return onboardingStatus.getActiveCompetitions().get(0).getId();
        }
        return null;
    }

    private static CompetitionSummaryView findCompetitionById(OnboardingStatus onboardingStatus, Long competitionId) {
        if (onboardingStatus == null || competitionId == null) {
            return null;
        }
        for (CompetitionSummaryView competition : onboardingStatus.getActiveCompetitions()) {
            if (competition.getId() == competitionId) {
                return competition;
            }
        }
        for (CompetitionSummaryView competition : onboardingStatus.getPastCompetitions()) {
            if (competition.getId() == competitionId) {
                return competition;
            }
        }
        return null;
    }

    static boolean isCompetitionManagementPath(String contextPath, String requestUri) {
        String path = requestUri.substring(contextPath.length());
        return "/app/competitions".equals(path);
    }

    private void syncSelectedCompetition(HttpServletRequest req, BootcampAthlete athlete) {
        Long selectedCompetitionId = authSessionService.getSelectedCompetitionId(req);
        if (selectedCompetitionId == null || athlete == null || athlete.getId() == null || athlete.getId().isBlank()) {
            return;
        }
        try {
            req.setAttribute("selectedCompetitionId", selectedCompetitionId);
            boolean belongs = dbService.athleteBelongsToCompetition(athlete.getId(), selectedCompetitionId);
            log.infof("Bootcamp syncSelectedCompetition athlete=%s selectedCompetitionId=%s belongs=%s", athlete.getId(), selectedCompetitionId, belongs);
        } catch (SQLException e) {
            log.errorf(e, "Unable to validate selected competition athleteId=%s competitionId=%s", athlete.getId(), selectedCompetitionId);
            throw new RuntimeException("Unable to validate selected competition", e);
        }
    }

}
