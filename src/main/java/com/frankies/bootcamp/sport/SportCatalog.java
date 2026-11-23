package com.frankies.bootcamp.sport;

import com.frankies.bootcamp.model.strava.StravaActivityResponse;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The Strava sports that are scored from a simple table: no class per sport, just a label, how it is measured and
 * how many points it earns.
 *
 * <p>The yardstick is the one the original sports already follow: <b>1 km of running is about 1 point</b>, which is
 * about one MET-hour (MET = metabolic equivalent: effort relative to sitting still, from the Compendium of Physical
 * Activities). So a sport measured by time earns <i>MET-ish points per hour</i> (2 hours of pickleball at 4 = 8
 * points) and a sport measured by distance earns <i>points per km</i> (a speed-dependent MET value divided by a
 * typical pace).
 *
 * <p>The original sports (Run, Walk, Ride, Workout...) keep their own classes and values; this catalogue only adds
 * sports that used to be ignored silently. Values are defaults chosen to be defensible, not exact: a competition
 * will be able to tune them later (FBC-38).
 */
public final class SportCatalog {
    public enum Kind {
        /** Points = kilometres x value. */
        PER_KM,
        /** Points = hours of moving time x value. */
        PER_HOUR
    }

    /**
     * @param label       what the app shows and stores (also what a competition's sport picker lists)
     * @param suggestible whether the AI may jokingly suggest it as "try this next week"
     * @param apiNames    the names Strava uses for it (its sport_type, or type); matched ignoring case, spaces and punctuation
     */
    public record Spec(String label, Kind kind, double value, boolean suggestible, List<String> apiNames) {
    }

    private static Spec per(String label, Kind kind, double value, String... apiNames) {
        return new Spec(label, kind, value, true, List.of(apiNames));
    }

    private static Spec notSuggested(String label, Kind kind, double value, String... apiNames) {
        return new Spec(label, kind, value, false, List.of(apiNames));
    }

    private static final List<Spec> SPECS = List.of(
            // racket sports: 2 hours of pickleball = 8 points
            per("Pickleball", Kind.PER_HOUR, 4.0, "Pickleball"),
            per("Tennis", Kind.PER_HOUR, 6.0, "Tennis"),
            per("Padel", Kind.PER_HOUR, 4.5, "Padel"),
            per("Badminton", Kind.PER_HOUR, 4.5, "Badminton"),
            per("Table tennis", Kind.PER_HOUR, 3.5, "TableTennis"),
            per("Squash", Kind.PER_HOUR, 6.5, "Squash"),
            per("Racquetball", Kind.PER_HOUR, 6.5, "Racquetball"),

            // strength and fitness
            per("HIIT", Kind.PER_HOUR, 8.0, "HighIntensityIntervalTraining", "HIIT"),
            per("Crossfit", Kind.PER_HOUR, 8.0, "Crossfit"),
            per("Hybrid racing", Kind.PER_HOUR, 8.0, "HybridRacing"),
            notSuggested("Physiotherapy", Kind.PER_HOUR, 2.5, "Physiotherapy"),
            per("Yoga", Kind.PER_HOUR, 2.5, "Yoga"),
            per("Pilates", Kind.PER_HOUR, 3.0, "Pilates"),
            per("Dance", Kind.PER_HOUR, 5.0, "Dance"),
            per("Stair stepper", Kind.PER_HOUR, 7.5, "StairStepper"),

            // team sports
            per("Basketball", Kind.PER_HOUR, 6.0, "Basketball"),
            per("Volleyball", Kind.PER_HOUR, 4.0, "Volleyball"),
            per("Cricket", Kind.PER_HOUR, 4.0, "Cricket"),

            // wheels, skates and climbing
            per("Skateboarding", Kind.PER_HOUR, 5.0, "Skateboard", "Skateboarding"),
            per("Inline skate", Kind.PER_HOUR, 7.5, "InlineSkate"),
            per("Roller ski", Kind.PER_HOUR, 8.0, "RollerSki"),
            per("Rock climbing", Kind.PER_HOUR, 6.0, "RockClimbing", "RockClimb"),

            // winter (alpine and snowboard time includes the lift, so the hourly value is lower)
            per("Ice skate", Kind.PER_HOUR, 6.0, "IceSkate"),
            per("Alpine ski", Kind.PER_HOUR, 4.5, "AlpineSki"),
            per("Snowboard", Kind.PER_HOUR, 4.5, "Snowboard"),
            per("Nordic ski", Kind.PER_HOUR, 8.0, "NordicSki", "SkateNordicSki", "ClassicNordicSki"),
            per("Backcountry ski", Kind.PER_HOUR, 7.0, "BackcountrySki"),
            per("Snowshoe", Kind.PER_HOUR, 6.0, "Snowshoe"),

            // water
            per("Windsurf", Kind.PER_HOUR, 5.0, "Windsurf"),
            per("Kitesurf", Kind.PER_HOUR, 5.5, "Kitesurf"),
            per("Sailing", Kind.PER_HOUR, 3.0, "Sail", "Sailing"),
            per("Canoe", Kind.PER_KM, 1.0, "Canoeing", "Canoe"),
            per("Rowing", Kind.PER_KM, 0.7, "Rowing"),

            // measured by distance
            per("Virtual run", Kind.PER_KM, 1.0, "VirtualRun"),
            notSuggested("Wheelchair", Kind.PER_KM, 0.7, "Wheelchair"),
            notSuggested("Handcycle", Kind.PER_KM, 0.5, "Handcycle"),
            per("Velomobile", Kind.PER_KM, 0.3, "Velomobile")
    );

    private static final Map<String, Spec> BY_API_NAME = new HashMap<>();

    static {
        for (Spec spec : SPECS) {
            for (String apiName : spec.apiNames()) {
                String key = key(apiName);
                if (BY_API_NAME.put(key, spec) != null) {
                    throw new IllegalStateException("Strava name used twice in the sport catalogue: " + apiName);
                }
            }
        }
    }

    private SportCatalog() {
    }

    public static List<Spec> all() {
        return SPECS;
    }

    /** The labels of every sport in the catalogue. */
    public static Set<String> labels() {
        Set<String> labels = new LinkedHashSet<>();
        for (Spec spec : SPECS) {
            labels.add(spec.label());
        }
        return labels;
    }

    public static boolean isSuggestible(String label) {
        for (Spec spec : SPECS) {
            if (spec.label().equals(label)) {
                return spec.suggestible();
            }
        }
        return true;
    }

    /** Looks the activity up by Strava's sport_type first, then its type. Returns null when the sport is not in the catalogue. */
    public static Spec find(String type, String sportType) {
        Spec spec = sportType == null ? null : BY_API_NAME.get(key(sportType));
        if (spec == null && type != null) {
            spec = BY_API_NAME.get(key(type));
        }
        return spec;
    }

    /** The scored sport for an activity, or null if the catalogue does not know it. */
    public static BaseSport create(StravaActivityResponse activity) {
        if (activity == null) {
            return null;
        }
        Spec spec = find(activity.getType(), activity.getSport_type());
        if (spec == null) {
            return null;
        }
        // A recording without the number the sport is measured by cannot be scored (and must not crash the rebuild).
        if (spec.kind() == Kind.PER_KM ? activity.getDistance() == null : activity.getMoving_time() == null) {
            return null;
        }
        return spec.kind() == Kind.PER_KM ? new CatalogDistanceSport(activity, spec) : new CatalogDurationSport(activity, spec);
    }

    private static String key(String name) {
        return name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    private static final class CatalogDistanceSport extends DistanceSport {
        CatalogDistanceSport(StravaActivityResponse activity, Spec spec) {
            calculateDistance(activity, spec.value());
            setSportType(spec.label());
        }
    }

    private static final class CatalogDurationSport extends DurationSport {
        CatalogDurationSport(StravaActivityResponse activity, Spec spec) {
            calculateDistance(activity, spec.value());
            setSportType(spec.label());
        }
    }

    /** Test helper: the Strava names of every catalogue sport. */
    static List<String> allApiNames() {
        List<String> names = new ArrayList<>();
        for (Spec spec : SPECS) {
            names.addAll(spec.apiNames());
        }
        return names;
    }
}
