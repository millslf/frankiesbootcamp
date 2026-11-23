package com.frankies.bootcamp.sport;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Every scored sport with its category and how many kilometres it adds to your weekly distance goal, for the scoring page. The numbers are read from the scoring
 * code itself (the original sports' constants and the {@link SportCatalog}), so the page cannot drift from the rules.
 * A test fails if a sport the scoring knows has no category here.
 */
public final class SportRates {
    public enum Category {
        FOOT("Foot sports", "🏃"),
        CYCLING("Cycling", "🚴"),
        WATER("Water sports", "🏊"),
        WINTER("Winter sports", "⛷️"),
        TEAM("Team sports", "⚽"),
        RACKET("Racket sports", "🎾"),
        STRENGTH("Strength and fitness", "💪"),
        OTHER("Other sports", "🎯");

        private final String title;
        private final String icon;

        Category(String title, String icon) {
            this.title = title;
            this.icon = icon;
        }

        public String title() {
            return title;
        }

        public String icon() {
            return icon;
        }
    }

    /**
     * @param label the name the scoring stores for the sport (see BaseSport#getSportType)
     * @param name  what the page shows
     * @param perKm true when the sport is measured by distance (km counted per km), false when by moving time (km counted per hour)
     */
    public record Rate(Category category, String label, String name, boolean perKm, double value, String note) {
        public String measuredBy() {
            return perKm ? "per km" : "per hour";
        }

        public String valueText() {
            String text = value == Math.rint(value) ? String.valueOf((long) value) : String.valueOf(value);
            return text;
        }

        /** "1 km counts as" or "1 hour counts as": the unit the sport is measured in. */
        public String countsAsLabel() {
            return perKm ? "1 km counts as" : "1 hour counts as";
        }

        /** A concrete example: "10 km counts as 7.5 km" or "2 hours count as 8 km". */
        public String example() {
            double amount = perKm ? 10 : 2;
            double km = amount * value;
            String kmText = km == Math.rint(km) ? String.valueOf((long) km) : String.format(Locale.ROOT, "%.1f", km);
            return perKm ? ((long) amount + " km counts as " + kmText + " km") : ((long) amount + " hours count as " + kmText + " km");
        }
    }

    private static Rate distance(Category c, String label, String name, double perKm, String note) {
        return new Rate(c, label, name, true, perKm, note);
    }

    private static Rate hourly(Category c, String label, String name, double perHour, String note) {
        return new Rate(c, label, name, false, perHour, note);
    }

    /** The sports that have their own class; their values come straight from those classes. */
    private static List<Rate> original() {
        return List.of(
                distance(Category.FOOT, "Run", "Run", Run.CALCULATED_DISTANCE_MULTIPLIER, "The yardstick: 1 km of running is 1 point"),
                distance(Category.FOOT, "Trail run", "Trail run", TrailRun.CALCULATED_DISTANCE_MULTIPLIER, ""),
                distance(Category.FOOT, "Walk", "Walk", Walk.CALCULATED_DISTANCE_MULTIPLIER, ""),
                distance(Category.FOOT, "Hike", "Hike", Hike.CALCULATED_DISTANCE_MULTIPLIER, ""),

                distance(Category.CYCLING, "Road ride", "Road ride", RoadBike.CALCULATED_DISTANCE_MULTIPLIER, ""),
                distance(Category.CYCLING, "Gravel ride", "Gravel ride", GravelRide.CALCULATED_DISTANCE_MULTIPLIER, ""),
                distance(Category.CYCLING, "MTB ride", "Mountain bike ride", MTB.CALCULATED_DISTANCE_MULTIPLIER, ""),
                distance(Category.CYCLING, "VirtualRide", "Virtual ride", VirtualRide.CALCULATED_DISTANCE_MULTIPLIER, ""),
                distance(Category.CYCLING, "EBike ride", "E-bike ride", EBikeRideRoad.CALCULATED_DISTANCE_MULTIPLIER, ""),
                distance(Category.CYCLING, "EBike MTB ride", "E-mountain bike ride", EMountainBikeRide.CALCULATED_DISTANCE_MULTIPLIER, ""),

                distance(Category.WATER, "Swim", "Swim", Swim.CALCULATED_DISTANCE_MULTIPLIER, ""),
                hourly(Category.WATER, "Surf", "Surf", Surf.DISTANCE_PER_HOUR, ""),
                hourly(Category.WATER, "StandUpPaddling", "Stand up paddling", StandUpPaddling.DISTANCE_PER_HOUR, ""),
                distance(Category.WATER, "Kayak", "Kayak", Kayak.CALCULATED_DISTANCE_MULTIPLIER, ""),
                distance(Category.WATER, "Virtual Row", "Virtual row", VirtualRow.CALCULATED_DISTANCE_MULTIPLIER, ""),

                distance(Category.TEAM, "Soccer/Hockey", "Soccer / hockey", Soccer.CALCULATED_DISTANCE_MULTIPLIER, ""),

                hourly(Category.STRENGTH, "Workout", "Workout", Workout.DISTANCE_PER_HOUR, "Also where many people log pickleball and gym classes"),
                hourly(Category.STRENGTH, "Weight training", "Weight training", WeightTraining.DISTANCE_PER_HOUR, ""),
                hourly(Category.STRENGTH, "Elliptical", "Elliptical", Elliptical.DISTANCE_PER_HOUR, ""),

                distance(Category.OTHER, "Golf", "Golf", Golf.CALCULATED_DISTANCE_MULTIPLIER, "")
        );
    }

    /** Where each catalogue sport sits on the page. */
    private static final Map<String, Category> CATALOG_CATEGORY = new HashMap<>();

    static {
        for (String s : new String[]{"Virtual run", "Wheelchair"}) CATALOG_CATEGORY.put(s, Category.FOOT);
        for (String s : new String[]{"Handcycle", "Velomobile"}) CATALOG_CATEGORY.put(s, Category.CYCLING);
        for (String s : new String[]{"Windsurf", "Kitesurf", "Sailing", "Canoe", "Rowing"}) CATALOG_CATEGORY.put(s, Category.WATER);
        for (String s : new String[]{"Ice skate", "Alpine ski", "Snowboard", "Nordic ski", "Backcountry ski", "Snowshoe"}) CATALOG_CATEGORY.put(s, Category.WINTER);
        for (String s : new String[]{"Basketball", "Volleyball", "Cricket"}) CATALOG_CATEGORY.put(s, Category.TEAM);
        for (String s : new String[]{"Pickleball", "Tennis", "Padel", "Badminton", "Table tennis", "Squash", "Racquetball"}) CATALOG_CATEGORY.put(s, Category.RACKET);
        for (String s : new String[]{"HIIT", "Crossfit", "Hybrid racing", "Physiotherapy", "Yoga", "Pilates", "Dance", "Stair stepper"}) CATALOG_CATEGORY.put(s, Category.STRENGTH);
        for (String s : new String[]{"Skateboarding", "Inline skate", "Roller ski", "Rock climbing"}) CATALOG_CATEGORY.put(s, Category.OTHER);
    }

    private SportRates() {
    }

    /** All rates, original sports first, then the catalogue. */
    public static List<Rate> all() {
        List<Rate> rates = new ArrayList<>(original());
        for (SportCatalog.Spec spec : SportCatalog.all()) {
            Category category = CATALOG_CATEGORY.get(spec.label());
            if (category == null) {
                throw new IllegalStateException("The sport '" + spec.label() + "' has no category on the scoring page. Add it to SportRates.");
            }
            String note = "";
            if (spec.label().equals("Alpine ski") || spec.label().equals("Snowboard")) {
                note = "Includes the time on the lift";
            }
            rates.add(new Rate(category, spec.label(), spec.label(), spec.kind() == SportCatalog.Kind.PER_KM, spec.value(), note));
        }
        return rates;
    }

    /** Grouped for display: categories in a fixed order, sports alphabetical within each. */
    public static Map<Category, List<Rate>> byCategory() {
        Map<Category, List<Rate>> grouped = new EnumMap<>(Category.class);
        for (Category c : Category.values()) {
            grouped.put(c, new ArrayList<>());
        }
        for (Rate rate : all()) {
            grouped.get(rate.category()).add(rate);
        }
        Map<Category, List<Rate>> ordered = new LinkedHashMap<>();
        for (Map.Entry<Category, List<Rate>> e : grouped.entrySet()) {
            List<Rate> list = e.getValue();
            list.sort((a, b) -> a.name().compareToIgnoreCase(b.name()));
            ordered.put(e.getKey(), list);
        }
        return ordered;
    }

    /** The labels covered, for the coverage test. */
    static Set<String> labels() {
        Set<String> labels = new java.util.LinkedHashSet<>();
        for (Rate rate : all()) {
            labels.add(rate.label());
        }
        return labels;
    }
}
