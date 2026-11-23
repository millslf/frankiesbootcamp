package com.frankies.bootcamp.servlet;

import com.frankies.bootcamp.constant.BootcampConstants;
import com.frankies.bootcamp.model.BootcampAthlete;
import com.frankies.bootcamp.model.PerformanceResponse;
import com.frankies.bootcamp.service.ActivityProcessFacade;
import com.frankies.bootcamp.utils.WildflyUtils;
import jakarta.inject.Inject;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.io.PrintWriter;
import java.text.DecimalFormat;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@WebServlet(name = "leaderBoard", value = "/app/LeaderBoard")
public class LeaderboardServlet extends BootcampServlet {
    @Inject
    private ActivityProcessFacade activityProcessFacade;
    public void doGet(HttpServletRequest request, HttpServletResponse response) throws IOException {
        DecimalFormat df = new DecimalFormat("#.##");
        response.setContentType("text/html");
        PrintWriter out = response.getWriter();

        com.frankies.bootcamp.model.BootcampAthlete loggedInAthlete = (com.frankies.bootcamp.model.BootcampAthlete) request.getAttribute("athlete");
        Long selectedCompetitionId = (Long) request.getAttribute("selectedCompetitionId");
        Map<String, HashMap<String, Double>> sortedSummaries = selectedCompetitionId != null
                ? activityProcessFacade.getSortedSummariesForCompetition(selectedCompetitionId)
                : activityProcessFacade.getSortedSummaries(loggedInAthlete == null ? null : loggedInAthlete.getId());
        Map<String, String> athleteIdsByName = athleteIdsByName(selectedCompetitionId);
        Map<String, Double> yearlyScoreSummary = sortedSummaries.get(BootcampConstants.currentYearlyScoreSummary);
        Map<String, Double> weeklyProgressSummary = sortedSummaries.get(BootcampConstants.currentWeekPercentageOfGoalSummary);

        out.println("<div class='container'>");
        out.println("<h2 class='history-heading'>");
        out.println("<i class='bi bi-trophy-fill'></i> Frankie's Bootcamp Leaderboard");
        out.println("</h2>");
        out.println("<p class='history-subheading'>");
        out.println("🔥 Tracking top performers and weekly goal crushers across the challenge.");
        out.println("</p>");
        int rank;

// Accordion Buttons
        out.println("<button id='btnScore' class='accordion-button btn btn-primary active'>");
        out.println("<span><i class='bi bi-trophy me-2'></i> Total Challenge Score</span>");
        out.println("<i class='bi bi-caret-down-fill accordion-arrow'></i>");
        out.println("</button>");

        out.println("<button id='btnProgress' class='accordion-button btn btn-secondary'>");
        out.println("<span><i class='bi bi-speedometer2 me-2'></i> This Week’s Goal Progress</span>");
        out.println("<i class='bi bi-caret-down-fill accordion-arrow'></i>");
        out.println("</button>");

// Accordion Contents

// Total Challenge Score Table
        out.println("<div id='scoreContent' class='accordion-content active'>");
        out.println("<p class='history-subheading'>");
        out.println("🏅 Cumulative scores for athletes conquering the full challenge.");
        out.println("</p>");
        if (yearlyScoreSummary == null || yearlyScoreSummary.isEmpty()) {
            out.println("<div class='alert alert-info'>No leaderboard scores are available yet.</div>");
            out.println("</div>");
        } else {
        out.println("<table>");
        out.println("<thead><tr>");
        out.println("<th><i class='bi bi-person-fill'></i> Athlete</th>");
        out.println("<th><i class='bi bi-star-fill'></i> Score</th>");
        out.println("</tr></thead>");
        out.println("<tbody>");
        rank = 1;
        for (Map.Entry<String, Double> entry : yearlyScoreSummary.entrySet()) {
            out.println("<tr><td>" + athleteProfileLink(entry.getKey(), athleteIdsByName));
            if (rank == 1) {
                out.println(" <i class='bi bi-trophy trophy gold' title='Gold Trophy'></i>");
            } else if (rank == 2) {
                out.println(" <i class='bi bi-trophy trophy silver' title='Silver Trophy'></i>");
            } else if (rank == 3) {
                out.println(" <i class='bi bi-trophy trophy bronze' title='Bronze Trophy'></i>");
            }
            out.println("</td>");
            out.println("<td>" + df.format(entry.getValue()) + "</td></tr>");
            rank++;
        }
        out.println("</tbody></table>");
        out.println("</div>");
        }

// This Week Percentage Of Goal Table
        out.println("<div id='progressContent' class='accordion-content'>");
        out.println("<p class='history-subheading'>");
        out.println("📈 Who’s pushing hardest this week and smashing their personal targets.");
        out.println("</p>");
        if (weeklyProgressSummary == null || weeklyProgressSummary.isEmpty()) {
            out.println("<div class='alert alert-info'>No weekly progress leaderboard is available yet.</div>");
            out.println("</div>");
        } else {
        out.println("<table>");
        out.println("<thead><tr>");
        out.println("<th><i class='bi bi-person-fill'></i> Athlete</th>");
        out.println("<th><i class='bi bi-percent'></i> Progress</th>");
        out.println("</tr></thead>");
        out.println("<tbody>");
        rank = 1;
        for (Map.Entry<String, Double> entry : weeklyProgressSummary.entrySet()) {
            out.println("<tr><td>" + athleteProfileLink(entry.getKey(), athleteIdsByName));
            if (rank == 1) {
                out.println(" <i class='bi bi-trophy trophy gold' title='Gold Trophy'></i>");
            } else if (rank == 2) {
                out.println(" <i class='bi bi-trophy trophy silver' title='Silver Trophy'></i>");
            } else if (rank == 3) {
                out.println(" <i class='bi bi-trophy trophy bronze' title='Bronze Trophy'></i>");
            }
            out.println("</td>");
            out.println("<td>" + df.format(entry.getValue()) + "%</td></tr>");
            rank++;
        }
        out.println("</tbody></table>");
        out.println("</div>");
        }

        out.println("<script nonce=\"" + com.frankies.bootcamp.filter.CspFilter.currentNonce() + "\">");
        out.println("const buttons = document.querySelectorAll('.accordion-button');");
        out.println("const contents = {");
        out.println("  btnScore: document.getElementById('scoreContent'),");
        out.println("  btnProgress: document.getElementById('progressContent')");
        out.println("};");

        out.println("buttons.forEach(button => {");
        out.println("  button.addEventListener('click', function () {");
        out.println("    const isActive = this.classList.contains('active');");

        out.println("    // Reset all");
        out.println("    buttons.forEach(b => b.classList.remove('active', 'btn-primary'));");
        out.println("    buttons.forEach(b => b.classList.add('btn-secondary'));");
        out.println("    Object.values(contents).forEach(c => c.classList.remove('active'));");

        out.println("    if (!isActive) {");
        out.println("      this.classList.add('active', 'btn-primary');");
        out.println("      this.classList.remove('btn-secondary');");
        out.println("      const contentId = this.id === 'btnScore' ? 'scoreContent' : 'progressContent';");
        out.println("      contents[this.id].classList.add('active');");
        out.println("    }");
        out.println("  });");
        out.println("});");
        out.println("</script>");

        out.println("</div>");
    }

    private Map<String, String> athleteIdsByName(Long selectedCompetitionId) {
        Map<String, String> athleteIdsByName = new HashMap<>();
        if (selectedCompetitionId == null) {
            return athleteIdsByName;
        }
        List<PerformanceResponse> performances = activityProcessFacade.getPerformanceListForCompetition(selectedCompetitionId);
        for (PerformanceResponse performance : performances) {
            BootcampAthlete athlete = performance.getAthlete();
            if (athlete == null || athlete.getId() == null) {
                continue;
            }
            String firstName = safe(athlete.getFirstname());
            String fullName = (firstName + " " + safe(athlete.getLastname())).trim();
            if (!firstName.isBlank()) {
                athleteIdsByName.putIfAbsent(firstName, athlete.getId());
            }
            if (!fullName.isBlank()) {
                athleteIdsByName.putIfAbsent(fullName, athlete.getId());
            }
        }
        return athleteIdsByName;
    }

    private String athleteProfileLink(String athleteName, Map<String, String> athleteIdsByName) {
        String athleteId = athleteIdsByName.get(athleteName);
        if (athleteId == null || athleteId.isBlank()) {
            return WildflyUtils.escape(athleteName);
        }
        return "<a href='#' class='link-primary' data-athlete-profile-id='" + escapeAttribute(athleteId)
                + "' data-athlete-profile-name='" + escapeAttribute(athleteName) + "'>" + WildflyUtils.escape(athleteName) + "</a>";
    }

    private String safe(String value) {
        return value == null ? "" : value;
    }

    private String escapeAttribute(String value) {
        return WildflyUtils.escape(value == null ? "" : value).replace("'", "&#39;");
    }
}
