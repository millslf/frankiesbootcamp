package com.frankies.bootcamp.testmode;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Makes believable fake training history for a fake athlete. Deterministic for a given athlete id and "now", so a
 * test run is repeatable. Every athlete gets their own volume level and favourite sports, which spreads the
 * leaderboard out and produces goal-crushing, goal-missing and quiet weeks.
 */
public final class TestActivityGenerator {
    public static final ZoneId ZONE = ZoneId.of("Australia/Sydney");

    private TestActivityGenerator() {
    }

    /** One generated activity. Distances are in metres and times in seconds, like Strava. */
    public record Spec(String type, String sportType, String name, double distanceMeters, int movingSeconds, long startEpoch) {
    }

    private record Kind(String type, String sportType, String label, double minKm, double maxKm, double kmPerHour, int fixedMinutes) {
        boolean durationBased() {
            return fixedMinutes > 0;
        }
    }

    private static final List<Kind> KINDS = List.of(
            new Kind("Run", "Run", "Run", 3.5, 14.0, 10.0, 0),
            new Kind("Ride", "Ride", "Ride", 15.0, 70.0, 25.0, 0),
            new Kind("Walk", "Walk", "Walk", 2.0, 8.0, 5.0, 0),
            new Kind("Swim", "Swim", "Swim", 0.6, 2.5, 2.4, 0),
            new Kind("Hike", "Hike", "Hike", 5.0, 15.0, 4.0, 0),
            new Kind("WeightTraining", "WeightTraining", "Gym session", 0, 0, 0, 50),
            new Kind("Workout", "Workout", "Bootcamp workout", 0, 0, 0, 40)
    );

    /**
     * @param weeks how many weeks back to fill, counting the current (partial) week as the first
     */
    public static List<Spec> generate(long athleteId, Instant now, int weeks) {
        Random random = new Random(athleteId * 31 + 7);
        double volume = 0.5 + random.nextDouble() * 1.4;                 // 0.5x to 1.9x of a typical athlete
        List<Kind> favourites = new ArrayList<>();
        while (favourites.size() < 2 + random.nextInt(2)) {
            Kind kind = KINDS.get(random.nextInt(KINDS.size()));
            if (!favourites.contains(kind)) {
                favourites.add(kind);
            }
        }

        ZonedDateTime nowLocal = now.atZone(ZONE);
        ZonedDateTime thisWeekStart = nowLocal.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toLocalDate().atStartOfDay(ZONE);

        List<Spec> specs = new ArrayList<>();
        for (int w = 0; w < weeks; w++) {
            ZonedDateTime weekStart = thisWeekStart.minusWeeks(w);
            if (w > 0 && random.nextInt(10) == 0) {
                continue;                                                    // an occasional rest week
            }
            int sessions = Math.max(1, (int) Math.round((2 + random.nextInt(3)) * (0.6 + volume / 2)));
            for (int s = 0; s < sessions; s++) {
                Kind kind = random.nextInt(4) == 0 ? KINDS.get(random.nextInt(KINDS.size())) : favourites.get(random.nextInt(favourites.size()));
                int day = random.nextInt(7);
                int startMinuteOfDay = 5 * 60 + random.nextInt(13 * 60);
                long start = weekStart.plusDays(day).plusMinutes(startMinuteOfDay).toEpochSecond();
                if (start >= now.getEpochSecond()) {
                    continue;                                                // never in the future
                }
                specs.add(make(kind, random, volume, start));
            }
        }
        specs.sort((a, b) -> Long.compare(a.startEpoch(), b.startEpoch()));
        return specs;
    }

    private static Spec make(Kind kind, Random random, double volume, long start) {
        if (kind.durationBased()) {
            int minutes = (int) Math.round(kind.fixedMinutes() * (0.8 + random.nextDouble() * 0.6) * Math.min(1.5, 0.7 + volume / 3));
            return new Spec(kind.type(), kind.sportType(), kind.label(), 0.0, minutes * 60, start);
        }
        double km = (kind.minKm() + random.nextDouble() * (kind.maxKm() - kind.minKm())) * Math.min(1.6, 0.6 + volume / 2.2);
        km = Math.round(km * 100) / 100.0;
        int seconds = (int) Math.round(km / kind.kmPerHour() * 3600);
        return new Spec(kind.type(), kind.sportType(), kind.label(), km * 1000.0, seconds, start);
    }
}
