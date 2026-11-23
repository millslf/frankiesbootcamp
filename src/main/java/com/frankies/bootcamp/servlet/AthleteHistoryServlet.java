package com.frankies.bootcamp.servlet;

import com.frankies.bootcamp.model.WeeklyPerformance;
import com.frankies.bootcamp.model.CompetitionSummaryView;
import com.frankies.bootcamp.service.ActivityProcessFacade;
import com.frankies.bootcamp.service.AuthSessionService;
import com.frankies.bootcamp.utils.DateTimeUtils;
import jakarta.inject.Inject;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.jboss.logging.Logger;
import org.wildfly.security.credential.store.CredentialStoreException;

import java.io.IOException;
import java.io.PrintWriter;
import java.security.NoSuchAlgorithmException;
import java.sql.SQLException;
import java.text.DecimalFormat;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.frankies.bootcamp.service.AiMessageService;

@WebServlet(name = "athleteHistory", value = "/app/AthleteHistory")
public class AthleteHistoryServlet extends BootcampServlet {
    private static final Logger log = Logger.getLogger(AthleteHistoryServlet.class);
    private static final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter.ofPattern("dd MMM yyyy");
    private static final long COMPLETED_COMPETITION_REBUILD_FREEZE_SECONDS = 14L * 24 * 60 * 60;

    @Inject
    private ActivityProcessFacade activityProcessFacade;
    @Inject
    private AuthSessionService authSessionService;
    @Inject
    private AiMessageService aiMessageService;

    public void doGet(HttpServletRequest request, HttpServletResponse response) throws IOException {
        DecimalFormat df = new DecimalFormat("#.##");
        Map<Integer, WeeklyPerformance> history = new HashMap<>();
        response.setContentType("text/html");
        PrintWriter out = response.getWriter();
        com.frankies.bootcamp.model.BootcampAthlete loggedInAthlete = (com.frankies.bootcamp.model.BootcampAthlete) request.getAttribute("athlete");
        if (loggedInAthlete == null || loggedInAthlete.getId() == null || loggedInAthlete.getId().isBlank()) {
            response.sendError(HttpServletResponse.SC_BAD_REQUEST, "A linked athlete is required.");
            return;
        }
        String athleteName = loggedInAthlete.getFirstname();
        String authenticatedUserMail = (String) request.getAttribute("athleteEmail");
        Long selectedCompetitionId = resolveSelectedCompetitionId(request);
        log.infof("AthleteHistory selectedCompetitionId=%s athlete=%s", selectedCompetitionId, loggedInAthlete == null ? null : loggedInAthlete.getId());
        history = selectedCompetitionId != null
                ? activityProcessFacade.getAthleteHistoryForCompetition(selectedCompetitionId, loggedInAthlete.getId())
                : activityProcessFacade.getAthleteHistory(loggedInAthlete.getId());
        if (history == null) {
            history = new HashMap<>();
        }

        CompetitionSummaryView selectedCompetition = findSelectedCompetition(request, selectedCompetitionId);
        boolean selectedCompetitionIsCurrent = selectedCompetitionId == null || isCurrentCompetition(request, selectedCompetitionId);
        boolean hideMotivationalMessage = authSessionService.isHistoryMotivationalMessageHidden(request);
        log.infof("AthleteHistory selectedCompetition=%s historyWeeks=%d current=%s", selectedCompetition == null ? null : selectedCompetition.getName(), history.size(), selectedCompetitionIsCurrent);
        if (history.isEmpty() || selectedActiveCompetitionHistoryIsStale(history, selectedCompetition, selectedCompetitionIsCurrent)) {
            try {
                if (selectedCompetitionId == null) {
                    activityProcessFacade.prepareAthleteSummary(loggedInAthlete);
                    history = activityProcessFacade.getAthleteHistory(loggedInAthlete.getId());
                } else if (!isCompletedBeyondRebuildWindow(selectedCompetition)) {
                    activityProcessFacade.prepareAthleteSummaryForCompetition(loggedInAthlete, selectedCompetitionId);
                    history = activityProcessFacade.getAthleteHistoryForCompetition(selectedCompetitionId, loggedInAthlete.getId());
                }
                if (history == null) {
                    history = new HashMap<>();
                }
            } catch (SQLException | CredentialStoreException | NoSuchAlgorithmException e) {
                log.warn("Unable to prepare missing competition history for athlete " + loggedInAthlete.getId()
                        + " competition " + selectedCompetitionId, e);
            }
        }
        int numberOfWeeksSinceStart = activityProcessFacade.getNumberOfWeeksSinceStart();
        int latestHistoryWeek = history.keySet().stream().mapToInt(Integer::intValue).max().orElse(numberOfWeeksSinceStart);
        int displayWeekCount = selectedCompetitionId == null ? numberOfWeeksSinceStart : latestHistoryWeek;

        out.println("<div class='container'>");

        out.println("<h2 class='history-heading'>");
        out.println("<i class='bi bi-clock-history'></i> My Weekly Competition History");
        out.println("</h2>");
        out.println("<p class='history-subheading'><i class='bi bi-graph-up-arrow'></i> Track how you performed each week across all activities, see your progress, week by week!</p>");
        if (selectedCompetition != null) {
            out.println(buildCompetitionTimingSummary(selectedCompetition, displayWeekCount, selectedCompetitionIsCurrent));
        }

        if (history.isEmpty()) {
            out.println("<div class='alert alert-info'>No history is available for this competition yet.</div>");
            out.println("</div>");
            return;
        }

        List<Integer> weekNumbers = history.keySet().stream()
                .sorted()
                .toList();
        int mobileSelectedIndex = weekNumbers.indexOf(displayWeekCount);
        if (mobileSelectedIndex < 0) {
            mobileSelectedIndex = weekNumbers.size() - 1;
        }

        WeeklyPerformance latest = history.get(displayWeekCount);
        if (latest != null) {
            double distance = latest.getTotalDistance();
            double goal = latest.getWeekGoal();
            boolean hitGoal = latest.getTotalPercentOfGoal() >= 1.0;

            Integer leaderboardRank = null;
            try {
                Map<String, HashMap<String, Double>> sortedSummaries = selectedCompetitionId != null
                        ? activityProcessFacade.getSortedSummariesForCompetition(selectedCompetitionId)
                        : activityProcessFacade.getSortedSummaries(loggedInAthlete.getId());
                int rank = 1;
                Map<String, Double> scoreSummary = sortedSummaries.get(com.frankies.bootcamp.constant.BootcampConstants.currentYearlyScoreSummary);
                for (String athleteLabel : scoreSummary.keySet()) {
                    if (athleteLabel.equalsIgnoreCase(authenticatedUserMail) || athleteLabel.equalsIgnoreCase(athleteName)) {
                        leaderboardRank = rank;
                        break;
                    }
                    rank++;
                }
            } catch (RuntimeException e) {
                log.warn("Unable to calculate leaderboard rank for " + authenticatedUserMail, e);
            }

            Map<String, Double> sports = selectedCompetitionIsCurrent
                    ? latest.getSports()
                    : aggregateSports(history);
            if (sports == null) {
                sports = new LinkedHashMap<>();
            }
            String favouriteSports = com.frankies.bootcamp.sport.SportsUtils.getFavouriteSports(sports, 2);
            String suggestedSport = com.frankies.bootcamp.sport.SportsUtils.getSuggestedSport(sports.keySet());

            if (selectedCompetitionIsCurrent && !hideMotivationalMessage) {
                String aiMsg = aiMessageService.getMotivationalMessage(
                        athleteName, distance, goal, hitGoal, leaderboardRank, favouriteSports, suggestedSport
                );
                out.println("<div class='alert alert-info history-subheading d-flex justify-content-between align-items-start gap-3' style='margin-bottom:1em;' role='alert'>");
                out.println("<div>" + aiMsg + "</div>");
                out.println("<form method='post' action='" + request.getContextPath() + "/app/AthleteHistory' class='m-0'>");
                out.println("<input type='hidden' name='action' value='hideMotivationalMessage'>");
                out.println("<button type='submit' class='btn-close' aria-label='Dismiss ZenBot message'></button>");
                out.println("</form>");
                out.println("</div>");
            }
        }

        out.println("<div class='d-none d-md-block'>");
        out.println("<div class='table-responsive mt-4'>");
        out.println("<table class='table table-bordered table-striped align-middle'>");
        out.println("<thead class='table-dark'>");
        out.println("<tr>");
        out.println("<th><i class='bi bi-calendar'></i> Week</th>");
        out.println("<th><i class='bi bi-rulers'></i> Distance completed</th>");
        out.println("<th class='col-goal'><i class='bi bi-bullseye'></i> Goal</th>");
        out.println("<th><i class='bi bi-graph-up'></i> % of goal</th>");
        out.println("<th><i class='bi bi-signpost'></i> Distance left</th>");
        out.println("<th><i class='bi bi-star-fill'></i> Progression Points scored</th>");
        out.println("<th><i class='bi bi-star-fill'></i> Goal Points scored</th>");
        out.println("<th><i class='bi bi-star-fill'></i> Total Points scored</th>");
        out.println("<th class='col-activities'><i class='bi bi-activity'></i> Activities</th>");
        if (selectedCompetitionId != null && selectedCompetitionIsCurrent) {
            out.println("<th><i class='bi bi-heart-pulse-fill'></i> Sick week</th>");
        }
        out.println("</tr>");
        out.println("</thead>");
        out.println("<tbody>");
        for (int i = displayWeekCount; i >= 1; i--) {
            WeeklyPerformance weekHistory = history.get(i);
            if (weekHistory == null) {
                continue;
            }
            out.println("<tr>");
            String weekText = weekHistory.getWeek();
            if (weekHistory.isSick()) {
                weekText += " <i class='bi bi-heart-pulse-fill' title='Sick Note'></i>";
            }
            if (selectedCompetitionIsCurrent && i == displayWeekCount) {
                out.println("<td>" + weekText + "</br><i>(Week in progress)" + "</td>");
            } else {
                out.println("<td>" + weekText + "</td>");
            }
            out.println("<td>" + df.format(weekHistory.getTotalDistance()) + " km </td>");
            out.println("<td>" + df.format(weekHistory.getWeekGoal()) + "km</td>");
            out.println("<td>" + df.format(weekHistory.getTotalPercentOfGoal() * 100) + "%</td>");
            out.println("<td>" + df.format(weekHistory.getWeekGoal() - weekHistory.getTotalDistance() > 0 ? weekHistory.getWeekGoal() - weekHistory.getTotalDistance() : 0) + "km</td>");
            if (weekHistory.isSick()) {
                out.println("<td> <i class='bi bi-heart-pulse-fill' title='Sick Note'></i></td>");
                out.println("<td> <i class='bi bi-heart-pulse-fill' title='Sick Note'></i></td>");
            } else {
                out.println("<td>" + df.format(weekHistory.getWeekProgressionBonus()) + "</td>");
                out.println("<td>" + df.format(weekHistory.getWeekGoalAchievementScore()) + "</td>");
            }
            out.println("<td>" + df.format(weekHistory.getWeekScore()) + "</td>");
            out.println("<td>");
            for (String key : weekHistory.getSports().keySet()) {
                out.println(key + "(x" + weekHistory.getSportsCount().get(key) + ") " + df.format(weekHistory.getSports().get(key)) + "km");
                if (weekHistory.getSportsOriginalDistance().containsKey(key)) {
                    out.println(" (" + df.format(weekHistory.getSportsOriginalDistance().get(key)) + "km)</br>");
                } else if (weekHistory.getSportsOriginalDuration().containsKey(key)) {
                    out.println(" (" + DateTimeUtils.convertMinutesToTimeFormat(weekHistory.getSportsOriginalDuration().get(key) * 60) + ")</br>");
                }
            }
            out.println("</td>");
            if (selectedCompetitionId != null && selectedCompetitionIsCurrent) {
                out.println("<td>");
                out.println("<form method='post' action='" + request.getContextPath() + "/app/sick-week' class='sick-week-form' data-loading-submit='true' data-loading-message='Saving sick week...'>");
                out.println("<input type='hidden' name='week' value='" + i + "'>");
                out.println("<input type='hidden' name='sick' value='" + (!weekHistory.isSick()) + "'>");
                out.println("<button type='submit' class='btn btn-sm " + (weekHistory.isSick() ? "btn-outline-secondary" : "btn-outline-danger") + "'>");
                out.println(weekHistory.isSick() ? "Clear sick" : "Mark sick");
                out.println("</button>");
                out.println("</form>");
                out.println("</td>");
            }
            out.println("</tr>");
        }
        out.println("</tbody>");
        out.println("</table>");
        out.println("</div>");
        out.println("</div>");

        out.println("<div class='d-md-none mt-4 history-mobile-week-view'>");
        for (int cardIndex = 0; cardIndex < weekNumbers.size(); cardIndex++) {
            Integer weekNumber = weekNumbers.get(cardIndex);
            WeeklyPerformance weekHistory = history.get(weekNumber);
            if (weekHistory == null) {
                continue;
            }
            boolean selectedCard = cardIndex == mobileSelectedIndex;
            boolean selectedWeek = weekNumber == displayWeekCount;
            String statusText = weekHistory.isSick()
                    ? "Sick week"
                    : (selectedCompetitionIsCurrent && selectedWeek ? "Week in progress" : "Week complete");
            String statusClass = weekHistory.isSick()
                    ? "text-bg-danger"
                    : (selectedCompetitionIsCurrent && selectedWeek ? "text-bg-primary" : "text-bg-secondary");
            double percentComplete = weekHistory.getTotalPercentOfGoal() == null ? 0.0 : weekHistory.getTotalPercentOfGoal() * 100.0;
            double progressWidth = Math.max(0.0, Math.min(100.0, percentComplete));
            boolean overGoal = percentComplete > 100.0;
            String overGoalLabel = overGoal ? "+" + df.format(percentComplete - 100.0) + "% over" : null;
            out.println("<div class='card shadow-sm border-primary history-mobile-week-card" + (selectedCard ? "" : " d-none") + "' data-history-week-index='" + cardIndex + "'>");
            out.println("<div class='card-body p-3 p-sm-4'>");
            out.println("<div class='d-flex justify-content-between align-items-start gap-3 mb-3'>");
            out.println("<div class='flex-grow-1'>");
            out.println("<div class='text-primary text-uppercase fw-semibold small mb-1'>Selected week</div>");
            out.println("<h3 class='h4 mb-1'>" + weekHistory.getWeek() + "</h3>");
            out.println("<span class='badge rounded-pill " + statusClass + "'>" + statusText + "</span>");
            out.println("</div>");
            out.println("<div class='d-flex align-items-center gap-1 flex-shrink-0 history-mobile-nav-group' aria-label='Week navigation'>");
            out.println("<button type='button' class='btn btn-outline-primary btn-sm history-mobile-icon-btn' data-history-nav='first' aria-label='Go to oldest week'><i class='bi bi-chevron-double-left' aria-hidden='true'></i></button>");
            out.println("<button type='button' class='btn btn-outline-primary btn-sm history-mobile-icon-btn' data-history-nav='previous' aria-label='Go to previous week'><i class='bi bi-chevron-left' aria-hidden='true'></i></button>");
            out.println("<button type='button' class='btn btn-outline-primary btn-sm history-mobile-icon-btn' data-history-nav='next' aria-label='Go to next week'><i class='bi bi-chevron-right' aria-hidden='true'></i></button>");
            out.println("<button type='button' class='btn btn-outline-primary btn-sm history-mobile-icon-btn' data-history-nav='last' aria-label='Go to latest week'><i class='bi bi-chevron-double-right' aria-hidden='true'></i></button>");
            out.println("</div>");
            out.println("</div>");

            out.println("<div class='mb-3'>");
            out.println("<div class='d-flex justify-content-between align-items-center small fw-semibold text-muted mb-1'>");
            out.println("<span>Goal progress</span>");
            out.println("<span>" + df.format(percentComplete) + "%</span>");
            out.println("</div>");
            out.println("<div class='history-mobile-progress-shell'>");
            out.println("<div class='progress history-mobile-progress' role='progressbar' aria-valuenow='" + df.format(percentComplete) + "' aria-valuemin='0' aria-valuemax='100'>");
            out.println("<div class='progress-bar " + (overGoal ? "bg-success progress-bar-striped" : "bg-primary") + "' style='width:" + progressWidth + "%'></div>");
            out.println("</div>");
            if (overGoal) {
                out.println("<span class='badge rounded-pill bg-warning text-dark history-mobile-overgoal-badge'>" + overGoalLabel + "</span>");
            }
            out.println("</div>");
            out.println("<div class='small text-muted mt-1'>" + df.format(weekHistory.getTotalDistance()) + " km of " + df.format(weekHistory.getWeekGoal()) + " km</div>");
            out.println("</div>");

            out.println("<div class='list-group list-group-flush history-mobile-details mb-3'>");
            mobileMetric(out, "Distance completed", df.format(weekHistory.getTotalDistance()) + " km");
            mobileMetric(out, "Goal", df.format(weekHistory.getWeekGoal()) + " km");
            mobileMetric(out, "% of goal", df.format(percentComplete) + "%");
            mobileMetric(out, "Distance left", df.format(weekHistory.getWeekGoal() - weekHistory.getTotalDistance() > 0 ? weekHistory.getWeekGoal() - weekHistory.getTotalDistance() : 0) + " km");
            mobileMetric(out, "Progression points scored", weekHistory.isSick() ? "Sick note" : df.format(weekHistory.getWeekProgressionBonus()));
            mobileMetric(out, "Goal points scored", weekHistory.isSick() ? "Sick note" : df.format(weekHistory.getWeekGoalAchievementScore()));
            mobileMetric(out, "Total points scored", df.format(weekHistory.getWeekScore()));
            out.println("</div>");

            out.println("<div class='history-mobile-activities'>");
            out.println("<div class='fw-semibold text-primary mb-2'>Activities</div>");
            if (weekHistory.getSports().isEmpty()) {
                out.println("<div class='text-muted small'>No activities recorded.</div>");
            } else {
                out.println("<ul class='list-group list-group-flush mb-0'>");
                for (String key : weekHistory.getSports().keySet()) {
                    StringBuilder activity = new StringBuilder();
                    activity.append(key)
                            .append(" (x")
                            .append(weekHistory.getSportsCount().getOrDefault(key, 0))
                            .append(") ")
                            .append(df.format(weekHistory.getSports().get(key)))
                            .append(" km");
                    if (weekHistory.getSportsOriginalDistance().containsKey(key)) {
                        activity.append(" <span class='text-muted'>(")
                                .append(df.format(weekHistory.getSportsOriginalDistance().get(key)))
                                .append(" km)</span>");
                    } else if (weekHistory.getSportsOriginalDuration().containsKey(key)) {
                        activity.append(" <span class='text-muted'>(")
                                .append(DateTimeUtils.convertMinutesToTimeFormat(weekHistory.getSportsOriginalDuration().get(key) * 60))
                                .append(")</span>");
                    }
                    out.println("<li class='list-group-item px-0 py-2 history-mobile-activity-item'>" + activity + "</li>");
                }
                out.println("</ul>");
            }
            out.println("</div>");

            if (selectedCompetitionId != null && selectedCompetitionIsCurrent) {
                out.println("<form method='post' action='" + request.getContextPath() + "/app/sick-week' class='history-mobile-sick-form mt-3 m-0' data-loading-submit='true' data-loading-message='Saving sick week...'>");
                out.println("<input type='hidden' name='week' value='" + weekNumber + "'>");
                out.println("<input type='hidden' name='sick' value='" + (!weekHistory.isSick()) + "'>");
                out.println("<button type='submit' class='btn " + (weekHistory.isSick() ? "btn-outline-secondary" : "btn-outline-danger") + " w-100'>");
                out.println(weekHistory.isSick() ? "Clear sick" : "Mark sick");
                out.println("</button>");
                out.println("</form>");
            }
            out.println("</div>");
            out.println("</div>");
        }
        out.println("</div>");

        out.println("<script nonce=\"" + com.frankies.bootcamp.filter.CspFilter.currentNonce() + "\">");
        out.println("(function () {");
        out.println("const cards = Array.from(document.querySelectorAll('[data-history-week-index]'));");
        out.println("const navButtons = Array.from(document.querySelectorAll('[data-history-nav]'));");
        out.println("if (!cards.length || !navButtons.length) { return; }");
        out.println("let currentIndex = " + mobileSelectedIndex + ";");
        out.println("function showWeek(index) {");
        out.println("  currentIndex = Math.max(0, Math.min(cards.length - 1, index));");
        out.println("  cards.forEach(function (card, cardIndex) { card.classList.toggle('d-none', cardIndex !== currentIndex); });");
        out.println("  navButtons.forEach(function (button) {");
        out.println("    var action = button.getAttribute('data-history-nav');");
        out.println("    button.disabled = (currentIndex === 0 && (action === 'first' || action === 'previous')) || (currentIndex === cards.length - 1 && (action === 'next' || action === 'last'));");
        out.println("  });");
        out.println("}");
        out.println("navButtons.forEach(function (button) {");
        out.println("  button.addEventListener('click', function () {");
        out.println("    var action = button.getAttribute('data-history-nav');");
        out.println("    if (action === 'first') { showWeek(0); return; }");
        out.println("    if (action === 'previous') { showWeek(currentIndex - 1); return; }");
        out.println("    if (action === 'next') { showWeek(currentIndex + 1); return; }");
        out.println("    if (action === 'last') { showWeek(cards.length - 1); }");
        out.println("  });");
        out.println("});");
        out.println("showWeek(currentIndex);");
        out.println("})();");
        out.println("</script>");
        out.println("</div>");
    }

    @Override
    protected void doPost(HttpServletRequest request, HttpServletResponse response) throws IOException {
        String action = request.getParameter("action");
        if ("hideMotivationalMessage".equals(action)) {
            authSessionService.hideHistoryMotivationalMessage(request);
        }
        response.sendRedirect(request.getContextPath() + "/app/");
    }

    private static boolean isCurrentCompetition(HttpServletRequest request, Long selectedCompetitionId) {
        return findCompetitionInAttribute(request, "activeCompetitions", selectedCompetitionId) != null;
    }

    private Long resolveSelectedCompetitionId(HttpServletRequest request) {
        Object selectedCompetitionId = request.getAttribute("selectedCompetitionId");
        if (selectedCompetitionId instanceof Long competitionId) {
            return competitionId;
        }
        if (selectedCompetitionId instanceof String competitionIdText && !competitionIdText.isBlank()) {
            return Long.parseLong(competitionIdText);
        }
        Object sessionSelectedCompetitionId = request.getSession(false) == null ? null : request.getSession(false).getAttribute("selectedCompetitionId");
        if (sessionSelectedCompetitionId instanceof Long competitionId) {
            return competitionId;
        }
        if (sessionSelectedCompetitionId instanceof String competitionIdText && !competitionIdText.isBlank()) {
            return Long.parseLong(competitionIdText);
        }
        return null;
    }

    private static boolean isCompletedBeyondRebuildWindow(CompetitionSummaryView competition) {
        return competition != null
                && competition.getEndTimestamp() != null
                && competition.getEndTimestamp() < Instant.now().getEpochSecond() - COMPLETED_COMPETITION_REBUILD_FREEZE_SECONDS;
    }

    private static boolean selectedActiveCompetitionHistoryIsStale(Map<Integer, WeeklyPerformance> history,
                                                                   CompetitionSummaryView selectedCompetition,
                                                                   boolean selectedCompetitionIsCurrent) {
        if (!selectedCompetitionIsCurrent || selectedCompetition == null || history.isEmpty()) {
            return false;
        }
        int latestPersistedWeek = history.keySet().stream().mapToInt(Integer::intValue).max().orElse(0);
        return latestPersistedWeek < expectedWeekCount(selectedCompetition);
    }

    private static int expectedWeekCount(CompetitionSummaryView competition) {
        long effectiveEndMillis = competition.getEndTimestamp() == null
                ? System.currentTimeMillis()
                : Math.min(System.currentTimeMillis(), competition.getEndTimestamp() * 1000);
        int weeks = (int) Math.ceil((double) (effectiveEndMillis - (competition.getStartTimestamp() * 1000)) /
                (com.frankies.bootcamp.constant.BootcampConstants.WEEK_IN_SECONDS * 1000));
        return Math.max(1, weeks);
    }

    private static double totalDistance(Map<Integer, WeeklyPerformance> history) {
        return history.values().stream().mapToDouble(week -> week.getTotalDistance() == null ? 0.0 : week.getTotalDistance()).sum();
    }

    private static double totalScore(Map<Integer, WeeklyPerformance> history) {
        return history.values().stream().mapToDouble(week -> week.getWeekScore() == null ? 0.0 : week.getWeekScore()).sum();
    }

    private static Map<String, Double> aggregateSports(Map<Integer, WeeklyPerformance> history) {
        Map<String, Double> sports = new LinkedHashMap<>();
        for (WeeklyPerformance week : history.values()) {
            if (week.getSports() == null) {
                continue;
            }
            for (Map.Entry<String, Double> sport : week.getSports().entrySet()) {
                sports.merge(sport.getKey(), sport.getValue(), Double::sum);
            }
        }
        return sports;
    }

    private static CompetitionSummaryView findSelectedCompetition(HttpServletRequest request, Long selectedCompetitionId) {
        if (selectedCompetitionId == null) {
            Object activeCompetitionsAttr = request.getAttribute("activeCompetitions");
            if (activeCompetitionsAttr instanceof List<?> activeCompetitions && activeCompetitions.size() == 1
                    && activeCompetitions.get(0) instanceof CompetitionSummaryView competition) {
                return competition;
            }
            return null;
        }

        CompetitionSummaryView active = findCompetitionInAttribute(request, "activeCompetitions", selectedCompetitionId);
        return active != null ? active : findCompetitionInAttribute(request, "pastCompetitions", selectedCompetitionId);
    }

    private static CompetitionSummaryView findCompetitionInAttribute(HttpServletRequest request, String attributeName, Long competitionId) {
        Object competitionsAttr = request.getAttribute(attributeName);
        if (!(competitionsAttr instanceof List<?> competitions)) {
            return null;
        }
        for (Object item : competitions) {
            if (item instanceof CompetitionSummaryView competition && competition.getId() == competitionId) {
                return competition;
            }
        }
        return null;
    }

    private static String buildCompetitionTimingSummary(CompetitionSummaryView competition, int displayWeekCount, boolean current) {
        ZoneId zone = ZoneId.of(competition.getTimezone());
        LocalDate startDate = Instant.ofEpochSecond(competition.getStartTimestamp()).atZone(zone).toLocalDate();
        LocalDate endDate = competition.getEndTimestamp() == null ? null : Instant.ofEpochSecond(competition.getEndTimestamp()).atZone(zone).toLocalDate();
        LocalDate today = LocalDate.now(zone);
        long daysRemaining = endDate == null ? -1 : Math.max(0, ChronoUnit.DAYS.between(today, endDate));
        long weeksRemaining = endDate == null ? -1 : (long) Math.ceil(daysRemaining / 7.0);

        StringBuilder html = new StringBuilder();
        html.append("<details class='competition-timing-summary'>")
                .append("<summary>")
                .append("<span><strong>").append(com.frankies.bootcamp.util.HtmlText.escape(competition.getName())).append("</strong></span>")
                .append("<span>Runs ").append(startDate.format(DATE_FORMATTER));
        if (endDate != null) {
            html.append(" to ").append(endDate.format(DATE_FORMATTER));
        } else {
            html.append(" with no end date");
        }
        html.append("</span>")
                .append("</summary>")
                .append("<div>Week ").append(displayWeekCount);
        if (current) {
            html.append(" is in progress");
        } else {
            html.append(" is the final recorded week");
        }
        html.append(". Weeks start every ").append(startDate.getDayOfWeek()).append(", matching the competition start day.</div>");
        if (endDate != null) {
            html.append("<div>").append(daysRemaining).append(" day").append(daysRemaining == 1 ? "" : "s")
                    .append(" left, about ").append(weeksRemaining).append(" week").append(weeksRemaining == 1 ? "" : "s").append(" remaining.</div>");
        }
        html.append("</details>");
        return html.toString();
    }

    private static void mobileMetric(PrintWriter out, String label, String value) {
        out.println("<div class='list-group-item px-0 py-2 history-mobile-metric'>");
        out.println("<div class='d-flex justify-content-between align-items-start gap-3'>");
        out.println("<div class='text-muted small text-uppercase fw-semibold history-mobile-label'>" + label + "</div>");
        out.println("<div class='fw-semibold text-end history-mobile-value'>" + value + "</div>");
        out.println("</div>");
        out.println("</div>");
    }

    private static String prettyWeekLabel(String weekLabel) {
        if (weekLabel == null) {
            return "";
        }
        return weekLabel.replaceAll("([A-Za-z]+)(\\d+)", "$1 $2");
    }
}
