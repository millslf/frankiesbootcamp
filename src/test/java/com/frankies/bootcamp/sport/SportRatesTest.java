package com.frankies.bootcamp.sport;

import com.frankies.bootcamp.model.strava.StravaActivityResponse;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class SportRatesTest {

    /** Strava (type, sport_type) pairs for the sports that have their own class. */
    private static final String[][] ORIGINAL_PAIRS = {
            {"Run", "Run"}, {"Run", "TrailRun"}, {"Swim", "Swim"}, {"Walk", "Walk"}, {"Hike", "Hike"}, {"Golf", "Golf"},
            {"Surfing", "Surfing"}, {"StandUpPaddling", "StandUpPaddling"}, {"WeightTraining", "WeightTraining"},
            {"Elliptical", "Elliptical"}, {"Workout", "Workout"}, {"Rowing", "VirtualRow"}, {"Kayaking", "Kayaking"},
            {"Soccer", "Soccer"}, {"Ride", "MountainBikeRide"}, {"Ride", "GravelRide"}, {"Ride", "Ride"},
            {"VirtualRide", "VirtualRide"}, {"EBikeRide", "EMountainBikeRide"}, {"EBikeRide", "EBikeRide"}
    };

    private static StravaActivityResponse oneKmOneHour(String type, String sportType) {
        StravaActivityResponse a = new StravaActivityResponse();
        a.setType(type);
        a.setSport_type(sportType);
        a.setDistance(1000.0);
        a.setMoving_time(3600);
        return a;
    }

    private static List<String[]> everyPair() {
        List<String[]> pairs = new ArrayList<>(List.of(ORIGINAL_PAIRS));
        for (String name : SportCatalog.allApiNames()) {
            pairs.add(new String[]{name, name});
        }
        return pairs;
    }

    @Test
    void everySportTheScoringKnowsIsOnThePageExactlyOnce() {
        Set<String> onPage = new HashSet<>();
        for (SportRates.Rate rate : SportRates.all()) {
            assertTrue(onPage.add(rate.label()), "listed twice: " + rate.label());
        }
        assertEquals(SportsUtils.getAllSportTypes(), onPage, "the page and the scoring must list the same sports");
    }

    @Test
    void everyValueOnThePageIsWhatTheScoringReallyAwards() {
        Map<String, SportRates.Rate> byLabel = new java.util.HashMap<>();
        SportRates.all().forEach(rate -> byLabel.put(rate.label(), rate));

        int checked = 0;
        for (String[] pair : everyPair()) {
            BaseSport sport = SportFactory.getSport(oneKmOneHour(pair[0], pair[1]));
            assertNotNull(sport, pair[0] + "/" + pair[1]);
            SportRates.Rate rate = byLabel.get(sport.getSportType());
            assertNotNull(rate, "no row on the page for " + sport.getSportType());
            // 1 km or 1 hour, so the points awarded equal the rate
            assertEquals(rate.value(), sport.getCalculatedDistance(), 0.0001, sport.getSportType());
            assertEquals(rate.perKm(), sport instanceof DistanceSport, sport.getSportType() + " measured by");
            checked++;
        }
        assertTrue(checked >= 55, "checked only " + checked);
    }

    @Test
    void swimAndGolfAreOnTheirNewValues() {
        assertEquals(3.5, SportFactory.getSport(oneKmOneHour("Swim", "Swim")).getCalculatedDistance(), 0.0001);
        assertEquals(0.8, SportFactory.getSport(oneKmOneHour("Golf", "Golf")).getCalculatedDistance(), 0.0001);
        // a golf km sits between a walk km (0.75) and a hike km (0.85)
        assertTrue(SportFactory.getSport(oneKmOneHour("Golf", "Golf")).getCalculatedDistance() > SportFactory.getSport(oneKmOneHour("Walk", "Walk")).getCalculatedDistance());
        assertTrue(SportFactory.getSport(oneKmOneHour("Golf", "Golf")).getCalculatedDistance() < SportFactory.getSport(oneKmOneHour("Hike", "Hike")).getCalculatedDistance());
    }

    @Test
    void categoriesAreGroupedAndSorted() {
        Map<SportRates.Category, List<SportRates.Rate>> grouped = SportRates.byCategory();
        assertEquals(SportRates.Category.values().length, grouped.size());
        for (List<SportRates.Rate> rates : grouped.values()) {
            assertFalse(rates.isEmpty(), "an empty category would show an empty heading");
            List<String> names = rates.stream().map(SportRates.Rate::name).toList();
            assertEquals(names.stream().sorted(String.CASE_INSENSITIVE_ORDER).toList(), names);
        }
        assertTrue(grouped.get(SportRates.Category.RACKET).stream().anyMatch(r -> r.name().equals("Pickleball")));
        assertTrue(grouped.get(SportRates.Category.FOOT).stream().anyMatch(r -> r.name().equals("Run")));
    }

    @Test
    void examplesReadNaturally() {
        SportRates.Rate pickleball = SportRates.all().stream().filter(r -> r.label().equals("Pickleball")).findFirst().orElseThrow();
        assertEquals("4", pickleball.valueText());
        assertEquals("2 hours count as 8 km", pickleball.example());
        SportRates.Rate road = SportRates.all().stream().filter(r -> r.label().equals("Road ride")).findFirst().orElseThrow();
        assertEquals("0.33", road.valueText());
        assertEquals("10 km counts as 3.3 km", road.example());
    }
}
