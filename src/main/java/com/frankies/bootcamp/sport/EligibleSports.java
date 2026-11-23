package com.frankies.bootcamp.sport;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * Which sports count in a competition. The default is every sport ("All Sports Equal"); a competition can narrow it.
 *
 * <p>Sport names are exactly what {@link BaseSport#getSportType()} returns (for example "Run", "Road ride"), the
 * same list {@link SportsUtils#getAllSportTypes()} builds from the scoring rules. A competition stores the chosen
 * names separated by {@code |}; {@code null} (or blank) means all sports.
 */
public final class EligibleSports {
    private static final String SEPARATOR = "|";

    private EligibleSports() {
    }

    /** Every sport the scoring knows, in alphabetical order. */
    public static List<String> all() {
        return new ArrayList<>(new TreeSet<>(SportsUtils.getAllSportTypes()));
    }

    /**
     * Turns the sports ticked on the form into the value to store.
     *
     * @return {@code null} when everything (or nothing) is ticked, meaning all sports count; otherwise the chosen
     * names in a fixed order joined with {@code |}
     * @throws IllegalArgumentException when a name is not a sport the app scores
     */
    public static String toStored(Collection<String> chosen) {
        return toStored(chosen, all());
    }

    static String toStored(Collection<String> chosen, List<String> everySport) {
        if (chosen == null || chosen.isEmpty()) {
            return null;
        }
        Set<String> picked = new LinkedHashSet<>();
        for (String name : chosen) {
            String trimmed = name == null ? "" : name.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            if (!everySport.contains(trimmed)) {
                throw new IllegalArgumentException("Unknown sport: " + trimmed);
            }
            picked.add(trimmed);
        }
        if (picked.isEmpty() || picked.containsAll(everySport)) {
            return null;
        }
        List<String> ordered = new ArrayList<>();
        for (String sport : everySport) {
            if (picked.contains(sport)) {
                ordered.add(sport);
            }
        }
        return String.join(SEPARATOR, ordered);
    }

    /** The stored value as a set, or {@code null} when all sports count. */
    public static Set<String> parse(String stored) {
        if (stored == null || stored.isBlank()) {
            return null;
        }
        Set<String> sports = new LinkedHashSet<>();
        for (String part : stored.split("\\" + SEPARATOR)) {
            if (!part.isBlank()) {
                sports.add(part.trim());
            }
        }
        return sports.isEmpty() ? null : sports;
    }

    /** {@code eligible == null} means every sport counts. */
    public static boolean allows(Set<String> eligible, String sportType) {
        return eligible == null || (sportType != null && eligible.contains(sportType));
    }

    /** Human readable: "All sports" or "Run, Walk and Road ride". */
    public static String label(String stored) {
        Set<String> sports = parse(stored);
        if (sports == null) {
            return "All sports";
        }
        List<String> names = new ArrayList<>(sports);
        if (names.size() == 1) {
            return names.get(0);
        }
        return String.join(", ", names.subList(0, names.size() - 1)) + " and " + names.get(names.size() - 1);
    }
}
