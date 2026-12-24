package com.frankies.bootcamp.service;

import com.frankies.bootcamp.model.BootcampAthlete;
import com.frankies.bootcamp.model.CompetitionInsights;
import com.frankies.bootcamp.model.PerformanceResponse;
import com.frankies.bootcamp.model.WeeklyPerformance;
import jakarta.inject.Inject;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@ApplicationScoped
public class CompetitionInsightsService {
    @Inject
    private DBService dbService;

    public CompetitionInsights buildInsights(List<PerformanceResponse> performances, String selectedAthleteId) {
        return buildInsights(performances, selectedAthleteId, false);
    }

    public CompetitionInsights buildInsights(List<PerformanceResponse> performances,
                                             String selectedAthleteId,
                                             boolean excludeLatestWeek) {
        List<PerformanceResponse> safePerformances = performances == null ? List.of() : performances;
        int latestWeek = latestWeek(safePerformances);
        int insightWeek = excludeLatestWeek && latestWeek > 1 ? latestWeek - 1 : latestWeek;
        Map<String, Integer> overallRanks = ranksByScore(scoreThroughWeekByAthlete(safePerformances, insightWeek));

        List<CompetitionInsights.AthleteProfileSummary> profiles = safePerformances.stream()
                .map(performance -> profile(performance, insightWeek, overallRanks.getOrDefault(athleteId(performance), 0)))
                .sorted(Comparator.comparingInt(CompetitionInsights.AthleteProfileSummary::overallRank))
                .toList();

        CompetitionInsights.AthleteProfileSummary selectedProfile = profiles.stream()
                .filter(profile -> Objects.equals(profile.athleteId(), selectedAthleteId))
                .findFirst()
                .orElse(profiles.isEmpty() ? null : profiles.get(0));

        List<CompetitionInsights.RankTrend> rankTrends = rankTrends(safePerformances, insightWeek);
        return new CompetitionInsights(
                weeklyLeaderboards(safePerformances, insightWeek),
                rankTrends,
                sportStandings(safePerformances, insightWeek),
                profiles,
                selectedProfile,
                awards(safePerformances, insightWeek, rankTrends)
        );
    }

    /** A week counts as "target reached" at 100% of the weekly goal. */
    static final double TARGET_REACHED = 1.0;
    /** A week counts as "smashed" from 110% of goal, which is where the scoring progression bonus starts. */
    static final double TARGET_SMASHED = 1.10;
    private static final int MULTI_SPORT_WEEK = 3;

    /** One athlete's value for an award: a number to rank by and the text to show for it. */
    private record Score(double value, String display) {
    }

    private List<CompetitionInsights.Award> awards(List<PerformanceResponse> performances,
                                                   int insightWeek,
                                                   List<CompetitionInsights.RankTrend> rankTrends) {
        if (performances.isEmpty() || insightWeek < 1) {
            return List.of();
        }
        Map<PerformanceResponse, Map<Integer, WeeklyPerformance>> weeksByAthlete = new LinkedHashMap<>();
        for (PerformanceResponse performance : performances) {
            weeksByAthlete.put(performance, weeklyPerformancesThrough(performance, insightWeek));
        }

        List<CompetitionInsights.Award> awards = new ArrayList<>();
        addCountAward(awards, "target-weeks", "bi-bullseye", "Target hitters",
                "Most weeks at 100% of the weekly goal or better.", "week", weeksByAthlete,
                weeks -> (int) weeks.values().stream().filter(week -> reachedTarget(week, TARGET_REACHED)).count());
        addCountAward(awards, "smash-weeks", "bi-lightning-charge-fill", "Target smashers",
                "Most weeks at 110% of the weekly goal or better.", "week", weeksByAthlete,
                weeks -> (int) weeks.values().stream().filter(week -> reachedTarget(week, TARGET_SMASHED)).count());
        addCountAward(awards, "target-streak", "bi-fire", "Hottest streak",
                "Longest run of back-to-back weeks at 100% of goal or better.", "week", weeksByAthlete,
                weeks -> longestStreak(weeks, insightWeek));
        addAveragePercentOfGoal(awards, weeksByAthlete);
        addBiggestSmash(awards, weeksByAthlete);
        addBiggestClimb(awards, performances, rankTrends);
        addCountAward(awards, "multi-sport", "bi-shuffle", "Jack of all trades",
                "Most weeks with " + MULTI_SPORT_WEEK + " or more different sports.", "week", weeksByAthlete,
                weeks -> (int) weeks.values().stream().filter(week -> week.getSports().size() >= MULTI_SPORT_WEEK).count());
        addCountAward(awards, "sport-variety", "bi-palette-fill", "Most adventurous",
                "Most different sports tried.", "sport", weeksByAthlete,
                weeks -> (int) weeks.values().stream().flatMap(week -> week.getSports().keySet().stream()).distinct().count());
        addCountAward(awards, "most-active-weeks", "bi-calendar-check-fill", "Most consistent",
                "Most weeks active (sick weeks count as active).", "week", weeksByAthlete,
                weeks -> (int) weeks.values().stream().filter(this::isActive).count());
        return awards;
    }

    private void addCountAward(List<CompetitionInsights.Award> awards,
                               String key,
                               String icon,
                               String title,
                               String description,
                               String unit,
                               Map<PerformanceResponse, Map<Integer, WeeklyPerformance>> weeksByAthlete,
                               java.util.function.ToIntFunction<Map<Integer, WeeklyPerformance>> counter) {
        Map<PerformanceResponse, Score> scores = new LinkedHashMap<>();
        for (Map.Entry<PerformanceResponse, Map<Integer, WeeklyPerformance>> entry : weeksByAthlete.entrySet()) {
            int count = counter.applyAsInt(entry.getValue());
            scores.put(entry.getKey(), new Score(count, count + " " + unit + (count == 1 ? "" : "s")));
        }
        addAward(awards, key, icon, title, description, unit, 0.0, scores);
    }

    /**
     * Average percent of the weekly goal over the weeks counted so far. Sick weeks and weeks with no goal are left out, so
     * being ill never drags it down. It rewards hitting and raising your own goal, whatever the goal is.
     */
    private void addAveragePercentOfGoal(List<CompetitionInsights.Award> awards,
                                         Map<PerformanceResponse, Map<Integer, WeeklyPerformance>> weeksByAthlete) {
        Map<PerformanceResponse, Score> scores = new LinkedHashMap<>();
        for (Map.Entry<PerformanceResponse, Map<Integer, WeeklyPerformance>> entry : weeksByAthlete.entrySet()) {
            double total = 0.0;
            int counted = 0;
            for (WeeklyPerformance week : entry.getValue().values()) {
                if (!week.isSick() && week.getWeekGoal() != null && week.getWeekGoal() > 0.0) {
                    total += value(week.getTotalPercentOfGoal());
                    counted++;
                }
            }
            double average = counted == 0 ? 0.0 : total / counted;
            scores.put(entry.getKey(), new Score(average, Math.round(average * 100) + "% of goal on average"));
        }
        addAward(awards, "average-percent", "bi-percent", "Goal getters",
                "Highest average percentage of the weekly goal (sick weeks left out).", "", 0.0, scores);
    }

    private void addBiggestSmash(List<CompetitionInsights.Award> awards,
                                 Map<PerformanceResponse, Map<Integer, WeeklyPerformance>> weeksByAthlete) {
        Map<PerformanceResponse, Score> scores = new LinkedHashMap<>();
        for (Map.Entry<PerformanceResponse, Map<Integer, WeeklyPerformance>> entry : weeksByAthlete.entrySet()) {
            double best = 0.0;
            int bestWeek = 0;
            for (Map.Entry<Integer, WeeklyPerformance> weekEntry : entry.getValue().entrySet()) {
                WeeklyPerformance week = weekEntry.getValue();
                double percent = week.isSick() ? 0.0 : value(week.getTotalPercentOfGoal());
                if (percent > best) {
                    best = percent;
                    bestWeek = weekEntry.getKey();
                }
            }
            scores.put(entry.getKey(), new Score(best, best > 0 ? Math.round(best * 100) + "% in week " + bestWeek : ""));
        }
        // Only an award once somebody has actually smashed a target.
        addAward(awards, "biggest-smash", "bi-rocket-takeoff-fill", "Biggest single-week smash",
                "Highest percentage of a weekly goal in one week.", "", TARGET_SMASHED, scores);
    }

    private void addBiggestClimb(List<CompetitionInsights.Award> awards,
                                 List<PerformanceResponse> performances,
                                 List<CompetitionInsights.RankTrend> rankTrends) {
        Map<String, Score> byAthleteId = new HashMap<>();
        for (CompetitionInsights.RankTrend trend : rankTrends) {
            List<CompetitionInsights.RankPosition> positions = trend.positions();
            int best = 0;
            int bestWeek = 0;
            for (int i = 1; i < positions.size(); i++) {
                int climb = positions.get(i - 1).rank() - positions.get(i).rank();
                if (climb > best) {
                    best = climb;
                    bestWeek = positions.get(i).weekNumber();
                }
            }
            byAthleteId.put(trend.athleteId(), new Score(best,
                    best > 0 ? "+" + best + (best == 1 ? " place" : " places") + " in week " + bestWeek : ""));
        }
        Map<PerformanceResponse, Score> scores = new LinkedHashMap<>();
        for (PerformanceResponse performance : performances) {
            scores.put(performance, byAthleteId.getOrDefault(athleteId(performance), new Score(0, "")));
        }
        addAward(awards, "biggest-climb", "bi-graph-up-arrow", "Comeback kid",
                "Biggest jump up the overall leaderboard in a single week.", "", 0.0, scores);
    }

    /**
     * Builds one award from every athlete's score: the winners (ties allowed) and the full ranking.
     * Nothing is added unless the best score is above {@code minimumToAward} and above zero.
     */
    private void addAward(List<CompetitionInsights.Award> awards,
                          String key,
                          String icon,
                          String title,
                          String description,
                          String unit,
                          double minimumToAward,
                          Map<PerformanceResponse, Score> scores) {
        double best = scores.values().stream().mapToDouble(Score::value).max().orElse(0.0);
        if (best <= 0.0 || best < minimumToAward) {
            return;
        }
        List<Map.Entry<PerformanceResponse, Score>> sorted = scores.entrySet().stream()
                .sorted(Comparator.<Map.Entry<PerformanceResponse, Score>>comparingDouble(e -> e.getValue().value()).reversed()
                        .thenComparing(e -> athleteName(e.getKey()), String.CASE_INSENSITIVE_ORDER))
                .toList();

        List<CompetitionInsights.AwardEntry> ranking = new ArrayList<>();
        List<CompetitionInsights.AwardWinner> winners = new ArrayList<>();
        String winningDisplay = "";
        Double previous = null;
        int previousRank = 0;
        for (int i = 0; i < sorted.size(); i++) {
            PerformanceResponse performance = sorted.get(i).getKey();
            Score score = sorted.get(i).getValue();
            int rank = previous != null && Double.compare(previous, score.value()) == 0 ? previousRank : i + 1;
            ranking.add(new CompetitionInsights.AwardEntry(rank, athleteId(performance), athleteName(performance),
                    score.value(), score.value() > 0 ? score.display() : "–"));
            if (Double.compare(score.value(), best) == 0) {
                winners.add(new CompetitionInsights.AwardWinner(athleteId(performance), athleteName(performance)));
                if (winningDisplay.isEmpty()) {
                    winningDisplay = score.display();
                }
            }
            previous = score.value();
            previousRank = rank;
        }
        awards.add(new CompetitionInsights.Award(key, icon, title, description, winningDisplay,
                sortedWinners(winners), unit, ranking));
    }

    private boolean reachedTarget(WeeklyPerformance week, double threshold) {
        return !week.isSick() && week.getWeekGoal() != null && week.getWeekGoal() > 0.0
                && value(week.getTotalPercentOfGoal()) >= threshold;
    }

    private boolean isActive(WeeklyPerformance week) {
        return value(week.getTotalDistance()) > 0.0 || value(week.getWeekScore()) > 0.0 || week.isSick();
    }

    private int longestStreak(Map<Integer, WeeklyPerformance> weeks, int insightWeek) {
        int longest = 0;
        int current = 0;
        for (int weekNumber = 1; weekNumber <= insightWeek; weekNumber++) {
            WeeklyPerformance week = weeks.get(weekNumber);
            if (week != null && reachedTarget(week, TARGET_REACHED)) {
                current++;
                longest = Math.max(longest, current);
            } else {
                current = 0;
            }
        }
        return longest;
    }

    private List<CompetitionInsights.AwardWinner> sortedWinners(List<CompetitionInsights.AwardWinner> winners) {
        return winners.stream()
                .distinct()
                .sorted(Comparator.comparing(CompetitionInsights.AwardWinner::athleteName, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    private List<CompetitionInsights.WeeklyLeaderboard> weeklyLeaderboards(List<PerformanceResponse> performances,
                                                                           int latestWeek) {
        List<CompetitionInsights.WeeklyLeaderboard> leaderboards = new ArrayList<>();
        for (int weekNumber = 1; weekNumber <= latestWeek; weekNumber++) {
            int currentWeek = weekNumber;
            List<CompetitionInsights.RankedAthleteMetric> entries = rankedMetrics(
                    performances.stream()
                            .map(performance -> metric(performance, weekScore(performance, currentWeek)))
                            .toList(),
                    true
            );
            leaderboards.add(new CompetitionInsights.WeeklyLeaderboard(weekNumber, entries));
        }
        return leaderboards;
    }

    private List<CompetitionInsights.RankTrend> rankTrends(List<PerformanceResponse> performances, int latestWeek) {
        Map<String, List<CompetitionInsights.RankPosition>> positionsByAthlete = new LinkedHashMap<>();
        for (PerformanceResponse performance : performances) {
            positionsByAthlete.put(athleteId(performance), new ArrayList<>());
        }

        for (int weekNumber = 1; weekNumber <= latestWeek; weekNumber++) {
            Map<String, Integer> weeklyRanks = ranksByScore(scoreThroughWeekByAthlete(performances, weekNumber));
            for (PerformanceResponse performance : performances) {
                String athleteId = athleteId(performance);
                positionsByAthlete.get(athleteId).add(new CompetitionInsights.RankPosition(
                        weekNumber,
                        weeklyRanks.getOrDefault(athleteId, performances.size())
                ));
            }
        }

        return performances.stream()
                .map(performance -> new CompetitionInsights.RankTrend(
                        athleteId(performance),
                        athleteName(performance),
                        positionsByAthlete.getOrDefault(athleteId(performance), List.of())
                ))
                .sorted(Comparator.comparingInt(trend -> trend.positions().isEmpty()
                        ? Integer.MAX_VALUE
                        : trend.positions().get(trend.positions().size() - 1).rank()))
                .toList();
    }

    private List<CompetitionInsights.SportStanding> sportStandings(List<PerformanceResponse> performances,
                                                                   int latestInsightWeek) {
        Map<String, Map<PerformanceResponse, Double>> totalsBySport = new HashMap<>();
        for (PerformanceResponse performance : performances) {
            for (Map.Entry<String, Double> sportTotal : sportTotals(weeklyPerformancesThrough(performance, latestInsightWeek)).entrySet()) {
                totalsBySport.computeIfAbsent(sportTotal.getKey(), key -> new LinkedHashMap<>())
                        .put(performance, sportTotal.getValue());
            }
        }

        return totalsBySport.entrySet().stream()
                .sorted(Comparator.<Map.Entry<String, Map<PerformanceResponse, Double>>>comparingDouble(
                        entry -> entry.getValue().values().stream().mapToDouble(Double::doubleValue).sum()
                ).reversed().thenComparing(Map.Entry::getKey))
                .map(entry -> new CompetitionInsights.SportStanding(
                        entry.getKey(),
                        rankedMetrics(entry.getValue().entrySet().stream()
                                .map(total -> metric(total.getKey(), total.getValue()))
                                .toList(), false)
                ))
                .toList();
    }

    private CompetitionInsights.AthleteProfileSummary profile(PerformanceResponse performance,
                                                              int latestInsightWeek,
                                                              int overallRank) {
        Map<Integer, WeeklyPerformance> allWeeks = weeklyPerformances(performance);
        Map<Integer, WeeklyPerformance> weeks = weeklyPerformancesThrough(performance, latestInsightWeek);
        Map<String, Double> sports = sportTotals(weeks);
        int currentWeek = latestWeek(allWeeks);
        WeeklyPerformance currentWeekPerformance = currentWeek == 0 ? null : allWeeks.get(currentWeek);

        int activeWeeks = (int) weeks.values().stream()
                .filter(week -> week.getTotalDistance() > 0.0 || week.getWeekScore() > 0.0 || week.isSick())
                .count();
        int sickWeeks = (int) weeks.values().stream().filter(WeeklyPerformance::isSick).count();
        int goalCrushWeeks = (int) weeks.values().stream()
                .filter(week -> week.getTotalPercentOfGoal() >= 1.0)
                .count();
        Map.Entry<Integer, WeeklyPerformance> bestWeek = weeks.entrySet().stream()
                .max(Comparator.comparingDouble(entry -> entry.getValue().getWeekScore()))
                .orElse(null);
        String strongestSport = sports.entrySet().stream()
                .max(Map.Entry.comparingByValue())
                .map(Map.Entry::getKey)
                .orElse("None yet");
        double totalScoreToDate = allWeeks.values().stream().mapToDouble(WeeklyPerformance::getWeekScore).sum();

        return new CompetitionInsights.AthleteProfileSummary(
                athleteId(performance),
                athleteName(performance),
                profileMedium(performance),
                overallRank,
                "",
                totalScoreToDate,
                currentWeekPerformance == null ? 0.0 : currentWeekPerformance.getTotalPercentOfGoal(),
                activeWeeks,
                sickWeeks,
                goalCrushWeeks,
                bestWeek == null ? 0 : bestWeek.getKey(),
                bestWeek == null ? 0.0 : bestWeek.getValue().getWeekScore(),
                strongestSport,
                milestones(weeks, activeWeeks, goalCrushWeeks, bestWeek)
        );
    }

    private List<String> milestones(Map<Integer, WeeklyPerformance> weeks,
                                    int activeWeeks,
                                    int goalCrushWeeks,
                                    Map.Entry<Integer, WeeklyPerformance> bestWeek) {
        List<String> milestones = new ArrayList<>();
        if (bestWeek != null) {
            milestones.add("Best week: Week " + bestWeek.getKey());
        }
        if (goalCrushWeeks > 0) {
            milestones.add("Goal crusher weeks: " + goalCrushWeeks);
        }
        if (activeWeeks > 0 && activeWeeks == weeks.size()) {
            milestones.add("Active every completed week");
        }
        weeks.entrySet().stream()
                .filter(entry -> entry.getValue().getSports().size() >= 3)
                .findFirst()
                .ifPresent(entry -> milestones.add("Multi-sport week in Week " + entry.getKey()));
        return milestones;
    }

    private Map<String, Double> scoreThroughWeekByAthlete(List<PerformanceResponse> performances, int weekNumber) {
        Map<String, Double> scores = new HashMap<>();
        for (PerformanceResponse performance : performances) {
            double total = weeklyPerformances(performance).entrySet().stream()
                    .filter(entry -> entry.getKey() <= weekNumber)
                    .mapToDouble(entry -> entry.getValue().getWeekScore())
                    .sum();
            scores.put(athleteId(performance), total);
        }
        return scores;
    }

    private Map<String, Integer> ranksByScore(Map<String, Double> scores) {
        Map<String, Integer> ranks = new HashMap<>();
        List<Map.Entry<String, Double>> sorted = scores.entrySet().stream()
                .sorted(Map.Entry.<String, Double>comparingByValue().reversed()
                        .thenComparing(Map.Entry::getKey))
                .toList();
        Double previousScore = null;
        int previousRank = 0;
        for (int i = 0; i < sorted.size(); i++) {
            Map.Entry<String, Double> entry = sorted.get(i);
            int rank = previousScore != null && Double.compare(previousScore, entry.getValue()) == 0
                    ? previousRank
                    : i + 1;
            ranks.put(entry.getKey(), rank);
            previousScore = entry.getValue();
            previousRank = rank;
        }
        return ranks;
    }

    private List<CompetitionInsights.RankedAthleteMetric> rankedMetrics(List<CompetitionInsights.RankedAthleteMetric> metrics,
                                                                        boolean exposeSortValue) {
        List<CompetitionInsights.RankedAthleteMetric> sorted = metrics.stream()
                .sorted(Comparator.comparingDouble(CompetitionInsights.RankedAthleteMetric::sortValue).reversed()
                        .thenComparing(CompetitionInsights.RankedAthleteMetric::athleteName))
                .toList();
        List<CompetitionInsights.RankedAthleteMetric> ranked = new ArrayList<>();
        Double previousValue = null;
        int previousRank = 0;
        for (int i = 0; i < sorted.size(); i++) {
            CompetitionInsights.RankedAthleteMetric metric = sorted.get(i);
            int rank = previousValue != null && Double.compare(previousValue, metric.sortValue()) == 0
                    ? previousRank
                    : i + 1;
            ranked.add(new CompetitionInsights.RankedAthleteMetric(
                    rank,
                    metric.athleteId(),
                    metric.athleteName(),
                    exposeSortValue ? metric.sortValue() : 0.0,
                    exposeSortValue ? metric.displayValue() : ""
            ));
            previousValue = metric.sortValue();
            previousRank = rank;
        }
        return ranked;
    }

    private CompetitionInsights.RankedAthleteMetric metric(PerformanceResponse performance, double value) {
        return new CompetitionInsights.RankedAthleteMetric(0, athleteId(performance), athleteName(performance), value, "");
    }

    private int latestWeek(List<PerformanceResponse> performances) {
        return performances.stream()
                .flatMap(performance -> weeklyPerformances(performance).keySet().stream())
                .mapToInt(Integer::intValue)
                .max()
                .orElse(0);
    }

    private int latestWeek(Map<Integer, WeeklyPerformance> weeks) {
        return weeks.keySet().stream()
                .mapToInt(Integer::intValue)
                .max()
                .orElse(0);
    }

    private double weekScore(PerformanceResponse performance, int weekNumber) {
        WeeklyPerformance week = weeklyPerformances(performance).get(weekNumber);
        return week == null ? 0.0 : value(week.getWeekScore());
    }

    private Map<Integer, WeeklyPerformance> weeklyPerformances(PerformanceResponse performance) {
        return performance.getWeeklyPerformances() == null ? Map.of() : performance.getWeeklyPerformances();
    }

    private Map<Integer, WeeklyPerformance> weeklyPerformancesThrough(PerformanceResponse performance, int latestInsightWeek) {
        Map<Integer, WeeklyPerformance> weeks = new LinkedHashMap<>();
        weeklyPerformances(performance).entrySet().stream()
                .filter(entry -> entry.getKey() <= latestInsightWeek)
                .sorted(Map.Entry.comparingByKey())
                .forEach(entry -> weeks.put(entry.getKey(), entry.getValue()));
        return weeks;
    }

    private Map<String, Double> sportTotals(Map<Integer, WeeklyPerformance> weeks) {
        Map<String, Double> totals = new HashMap<>();
        for (WeeklyPerformance week : weeks.values()) {
            for (Map.Entry<String, Double> entry : week.getSports().entrySet()) {
                totals.merge(entry.getKey(), value(entry.getValue()), Double::sum);
            }
        }
        return totals;
    }

    private String athleteId(PerformanceResponse performance) {
        BootcampAthlete athlete = performance.getAthlete();
        return athlete == null || athlete.getId() == null ? "" : athlete.getId();
    }

    private String athleteName(PerformanceResponse performance) {
        BootcampAthlete athlete = performance.getAthlete();
        if (athlete == null) {
            return "Athlete";
        }
        String name = ((athlete.getFirstname() == null ? "" : athlete.getFirstname()) + " "
                + (athlete.getLastname() == null ? "" : athlete.getLastname())).trim();
        return name.isBlank() ? "Athlete" : name;
    }

    private String profileMedium(PerformanceResponse performance) {
        BootcampAthlete athlete = performance.getAthlete();
        String storedProfileMedium = storedProfileMedium(athlete);
        if (storedProfileMedium != null) {
            return storedProfileMedium;
        }
        if (athlete != null && athlete.getProfileMedium() != null && !athlete.getProfileMedium().isBlank()) {
            return athlete.getProfileMedium();
        }
        return null;
    }

    private String storedProfileMedium(BootcampAthlete athlete) {
        if (athlete == null || athlete.getId() == null || athlete.getId().isBlank() || dbService == null) {
            return null;
        }
        try {
            BootcampAthlete storedAthlete = dbService.findAthleteByStravaID(athlete.getId());
            if (storedAthlete != null && storedAthlete.getProfileMedium() != null && !storedAthlete.getProfileMedium().isBlank()) {
                return storedAthlete.getProfileMedium();
            }
        } catch (Exception ignored) {
            // fall through to no avatar
        }
        return null;
    }

    private double value(Double value) {
        return value == null ? 0.0 : value;
    }
}
