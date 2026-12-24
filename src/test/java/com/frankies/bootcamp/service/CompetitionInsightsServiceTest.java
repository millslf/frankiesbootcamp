package com.frankies.bootcamp.service;

import com.frankies.bootcamp.model.BootcampAthlete;
import com.frankies.bootcamp.model.CompetitionInsights;
import com.frankies.bootcamp.model.PerformanceResponse;
import com.frankies.bootcamp.model.WeeklyPerformance;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CompetitionInsightsServiceTest {

    private final CompetitionInsightsService service = new CompetitionInsightsService();

    @Test
    void derivesInsightsFromExistingPerformanceData() {
        CompetitionInsights insights = service.buildInsights(List.of(
                performance("athlete-1", "Alex", 30.0, 3.2, List.of(
                        week(1, 10.0, 1.0, false, sport("Run", 10.0)),
                        week(2, 12.0, 1.2, false, sport("Ride", 12.0)),
                        week(3, 8.0, 1.6, false, sport("Run", 8.0), sport("Walk", 2.0), sport("Ride", 3.0))
                )),
                performance("athlete-2", "Blake", 24.0, 2.7, List.of(
                        week(1, 15.0, 1.5, false, sport("Ride", 15.0)),
                        week(2, 4.0, 0.4, true, sport("Walk", 4.0)),
                        week(3, 9.0, 0.9, false, sport("Ride", 9.0))
                ))
        ), "athlete-1", true);

        assertEquals(2, insights.weeklyLeaderboards().size());
        assertEquals("Blake", insights.weeklyLeaderboards().get(0).entries().get(0).athleteName());
        assertEquals("Alex", insights.weeklyLeaderboards().get(1).entries().get(0).athleteName());

        CompetitionInsights.RankTrend alexTrend = insights.rankTrends().stream()
                .filter(trend -> trend.athleteName().equals("Alex"))
                .findFirst()
                .orElseThrow();
        assertEquals(List.of(2, 1), alexTrend.positions().stream()
                .map(CompetitionInsights.RankPosition::rank)
                .toList());
        assertEquals("Ride", insights.sportStandings().get(0).sportType());
        assertEquals("Blake", insights.sportStandings().get(0).entries().get(0).athleteName());
        assertEquals(0.0, insights.sportStandings().get(0).entries().get(0).sortValue());
        assertEquals("", insights.sportStandings().get(0).entries().get(0).displayValue());

        CompetitionInsights.AthleteProfileSummary profile = insights.selectedAthleteProfile();
        assertEquals("Alex", profile.athleteName());
        assertEquals(1, profile.overallRank());
        assertEquals("", profile.totalDistanceDisplay());
        assertEquals(3.8, profile.totalScore(), 0.0001);
        assertEquals(0.8, profile.currentWeekPercentOfGoal(), 0.0001);
        assertEquals(2, profile.goalCrushWeeks());
        assertEquals(2, profile.activeWeeks());
        assertEquals("Ride", profile.strongestSport());
        assertTrue(profile.milestones().contains("Active every completed week"));

        CompetitionInsights otherAthleteInsights = service.buildInsights(List.of(
                performance("athlete-1", "Alex", 30.0, 3.2, List.of(
                        week(1, 10.0, 1.0, false, sport("Run", 10.0))
                )),
                performance("athlete-2", "Blake", 24.0, 2.7, List.of(
                        week(1, 15.0, 1.5, false, sport("Ride", 15.0))
                ))
        ), "athlete-2", false);
        assertEquals("Blake", otherAthleteInsights.selectedAthleteProfile().athleteName());
    }

    @Test
    void rankTrendShowsSharedRankWhenLeaderboardPointsAreTied() {
        CompetitionInsights insights = service.buildInsights(List.of(
                performance("athlete-donovan", "Donovan", 19.0, 1.25, List.of(
                        week(1, 19.0, 1.25, false, sport("Run", 19.0))
                )),
                performance("athlete-candice", "Candice", 17.0, 1.25, List.of(
                        week(1, 17.0, 1.25, false, sport("Run", 17.0))
                ))
        ), "athlete-candice", false);

        CompetitionInsights.RankTrend candice = insights.rankTrends().stream()
                .filter(trend -> trend.athleteName().equals("Candice"))
                .findFirst()
                .orElseThrow();

        CompetitionInsights.RankTrend donovan = insights.rankTrends().stream()
                .filter(trend -> trend.athleteName().equals("Donovan"))
                .findFirst()
                .orElseThrow();

        assertEquals(1, candice.positions().get(0).rank());
        assertEquals(1, donovan.positions().get(0).rank());
    }

    @Test
    void awardsCountTargetWeeksSmashesStreaksAndIgnoreSickWeeks() {
        // week() sets goal 10, so percent of goal = distance / 10
        CompetitionInsights insights = service.buildInsights(List.of(
                performance("a1", "Alex", 0, 0, List.of(
                        week(1, 10.0, 1.0, false, sport("Run", 10.0)),
                        week(2, 12.0, 1.2, false, sport("Run", 12.0)),
                        week(3, 9.0, 0.9, false, sport("Run", 9.0)),
                        week(4, 10.5, 1.0, false, sport("Run", 10.5)))),
                performance("a2", "Blake", 0, 0, List.of(
                        week(1, 15.0, 1.5, false, sport("Ride", 15.0)),
                        week(2, 4.0, 0.4, true, sport("Walk", 4.0)),
                        week(3, 11.0, 1.1, false, sport("Ride", 11.0), sport("Run", 1.0), sport("Walk", 1.0)),
                        week(4, 20.0, 2.0, false, sport("Ride", 20.0))))
        ), "a1", false);

        CompetitionInsights.Award targetWeeks = award(insights, "target-weeks");
        assertEquals(2, targetWeeks.winners().size()); // Alex weeks 1,2,4 and Blake weeks 1,3,4: tied on 3
        assertEquals("3 weeks", targetWeeks.valueDisplay());

        CompetitionInsights.Award smash = award(insights, "smash-weeks");
        assertEquals(1, smash.winners().size());
        assertEquals("Blake", smash.winners().get(0).athleteName());
        assertEquals("3 weeks", smash.valueDisplay());

        CompetitionInsights.Award streak = award(insights, "target-streak");
        assertEquals(2, streak.winners().size()); // Alex W1,W2 = 2; Blake's sick week 2 breaks his run, W3,W4 = 2
        assertEquals("2 weeks", streak.valueDisplay());

        // Alex: 100, 120, 90, 105 = 104% average. Blake: sick week 2 left out, 150, 110, 200 = 153%.
        CompetitionInsights.Award average = award(insights, "average-percent");
        assertEquals(1, average.winners().size());
        assertEquals("Blake", average.winners().get(0).athleteName());
        assertEquals("153% of goal on average", average.valueDisplay());
        assertEquals("104% of goal on average", average.ranking().get(1).displayValue());

        CompetitionInsights.Award biggest = award(insights, "biggest-smash");
        assertEquals("Blake", biggest.winners().get(0).athleteName());
        assertEquals("200% in week 4", biggest.valueDisplay());

        assertEquals("Blake", award(insights, "multi-sport").winners().get(0).athleteName());
        assertTrue(insights.awards().stream().noneMatch(a -> a.valueDisplay().contains("km")));
    }

    @Test
    void awardsIncludeEveryAthleteInTheFullRankingWithSharedRanksAndZeros() {
        CompetitionInsights insights = service.buildInsights(List.of(
                performance("a1", "Alex", 0, 0, List.of(
                        week(1, 12.0, 1.2, false, sport("Run", 12.0)),
                        week(2, 12.0, 1.2, false, sport("Run", 12.0)),
                        week(3, 12.0, 1.2, false, sport("Run", 12.0)))),
                performance("a2", "Blake", 0, 0, List.of(
                        week(1, 12.0, 1.2, false, sport("Ride", 12.0)),
                        week(2, 5.0, 0.5, false, sport("Ride", 5.0)),
                        week(3, 12.0, 1.2, false, sport("Ride", 12.0)))),
                performance("a3", "Casey", 0, 0, List.of(
                        week(1, 3.0, 0.3, false, sport("Walk", 3.0)),
                        week(2, 3.0, 0.3, false, sport("Walk", 3.0)),
                        week(3, 3.0, 0.3, false, sport("Walk", 3.0))))
        ), "a3", false);

        CompetitionInsights.Award smashers = award(insights, "smash-weeks");
        assertEquals("smash-weeks", smashers.key());
        assertEquals("week", smashers.unit());
        assertEquals(3, smashers.ranking().size());
        assertEquals("Alex", smashers.ranking().get(0).athleteName());
        assertEquals(1, smashers.ranking().get(0).rank());
        assertEquals("3 weeks", smashers.ranking().get(0).displayValue());
        assertEquals("Blake", smashers.ranking().get(1).athleteName());
        assertEquals(2, smashers.ranking().get(1).rank());
        assertEquals("2 weeks", smashers.ranking().get(1).displayValue());
        // Casey never smashed a week but still appears, last, with a dash
        assertEquals("Casey", smashers.ranking().get(2).athleteName());
        assertEquals(3, smashers.ranking().get(2).rank());
        assertEquals("–", smashers.ranking().get(2).displayValue());
        assertEquals(3.0 - 0.0, smashers.ranking().get(0).sortValue() - smashers.ranking().get(2).sortValue(), 0.0001);

        // longest streak: Alex has 3 in a row; Blake is broken by week 2
        CompetitionInsights.Award streak = award(insights, "target-streak");
        assertEquals(1, streak.ranking().get(0).rank());
        assertTrue(streak.ranking().stream().allMatch(entry -> !entry.displayValue().contains("km")));

        CompetitionInsights.Award biggest = award(insights, "biggest-smash");
        assertEquals("", biggest.unit()); // no "weeks behind" gap for percentage awards
        assertEquals(3, biggest.ranking().size());
    }

    @Test
    void awardsAreEmptyWithoutCompletedWeeks() {
        assertTrue(service.buildInsights(List.of(), null, false).awards().isEmpty());
    }

    private static CompetitionInsights.Award award(CompetitionInsights insights, String key) {
        return insights.awards().stream().filter(a -> a.key().equals(key)).findFirst().orElseThrow();
    }

    private static PerformanceResponse performance(String athleteId,
                                                   String firstName,
                                                   double distanceToDate,
                                                   double scoreToDate,
                                                   List<WeeklyPerformance> weeks) {
        BootcampAthlete athlete = new BootcampAthlete();
        athlete.setId(athleteId);
        athlete.setFirstname(firstName);

        PerformanceResponse performance = new PerformanceResponse();
        performance.setAthlete(athlete);
        performance.setDistanceToDate(distanceToDate);
        performance.setScoreToDate(scoreToDate);
        for (int i = 0; i < weeks.size(); i++) {
            performance.addWeeklyPerformance(weeks.get(i), i + 1);
        }
        return performance;
    }

    private static WeeklyPerformance week(int weekNumber,
                                          double totalDistance,
                                          double weekScore,
                                          boolean sick,
                                          SportTotal... sports) {
        WeeklyPerformance week = new WeeklyPerformance("Week" + weekNumber, 0L, 10.0, -1.0);
        week.setPersistedValues(totalDistance, totalDistance / 10.0, weekScore, 0.0, weekScore, weekScore, sick);
        for (SportTotal sport : sports) {
            week.setPersistedSportTotals(sport.sportType(), 1, sport.distance(), null, null);
        }
        return week;
    }

    private static SportTotal sport(String sportType, double distance) {
        return new SportTotal(sportType, distance);
    }

    private record SportTotal(String sportType, double distance) {
    }
}
