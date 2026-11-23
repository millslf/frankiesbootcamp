package com.frankies.bootcamp.sport;

import com.frankies.bootcamp.model.strava.StravaActivityResponse;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class SportCatalogTest {

    private static StravaActivityResponse activity(String type, String sportType, double km, int movingSeconds) {
        StravaActivityResponse a = new StravaActivityResponse();
        a.setType(type);
        a.setSport_type(sportType);
        a.setDistance(km * 1000);
        a.setMoving_time(movingSeconds);
        return a;
    }

    @Test
    void twoHoursOfPickleballIsEightPoints() {
        BaseSport sport = SportFactory.getSport(activity("Pickleball", "Pickleball", 3.0, 2 * 3600));
        assertNotNull(sport);
        assertEquals("Pickleball", sport.getSportType());
        assertEquals(8.0, sport.getCalculatedDistance(), 0.0001);
        assertInstanceOf(DurationSport.class, sport);
    }

    @Test
    void theAgreedRacquetValues() {
        String[][] cases = {{"Pickleball", "4.0"}, {"Tennis", "6.0"}, {"Padel", "4.5"}, {"Badminton", "4.5"},
                {"TableTennis", "3.5"}, {"Squash", "6.5"}, {"Racquetball", "6.5"}};
        for (String[] c : cases) {
            BaseSport sport = SportFactory.getSport(activity(c[0], c[0], 0, 3600));
            assertNotNull(sport, c[0]);
            assertEquals(Double.parseDouble(c[1]), sport.getCalculatedDistance(), 0.0001, c[0]);
        }
    }

    @Test
    void distanceSportsScorePerKilometre() {
        BaseSport wheelchair = SportFactory.getSport(activity("Wheelchair", "Wheelchair", 5.0, 3000));
        assertEquals(3.5, wheelchair.getCalculatedDistance(), 0.0001);
        assertInstanceOf(DistanceSport.class, wheelchair);

        BaseSport virtualRun = SportFactory.getSport(activity("Run", "VirtualRun", 10.0, 3000));
        assertNotNull(virtualRun, "treadmill and Zwift runs used to be ignored");
        assertEquals(10.0, virtualRun.getCalculatedDistance(), 0.0001);
    }

    @Test
    void matchingIgnoresCaseSpacesAndPunctuation() {
        assertNotNull(SportFactory.getSport(activity("pickleball", "pickleball", 0, 3600)));
        assertNotNull(SportFactory.getSport(activity("Table Tennis", "Table_Tennis", 0, 3600)));
        assertNotNull(SportFactory.getSport(activity("HighIntensityIntervalTraining", "HighIntensityIntervalTraining", 0, 3600)));
    }

    @Test
    void sportsTheAppAlreadyScoredAreUntouched() {
        assertEquals(10.0, SportFactory.getSport(activity("Run", "Run", 10.0, 3600)).getCalculatedDistance(), 0.0001);
        assertEquals(5.0, SportFactory.getSport(activity("Workout", "Workout", 0, 3600)).getCalculatedDistance(), 0.0001);
        assertEquals(3.75, SportFactory.getSport(activity("Walk", "Walk", 5.0, 3600)).getCalculatedDistance(), 0.0001);
        assertEquals("Surf", SportFactory.getSport(activity("Surfing", "Surfing", 0, 3600)).getSportType());
    }

    @Test
    void aRecordingMissingItsMeasureIsNotScoredInsteadOfCrashing() {
        StravaActivityResponse noTime = new StravaActivityResponse();
        noTime.setType("Badminton");
        noTime.setSport_type("Badminton");
        assertNull(SportFactory.getSport(noTime), "a duration sport with no moving time");

        StravaActivityResponse noDistance = new StravaActivityResponse();
        noDistance.setType("Wheelchair");
        noDistance.setSport_type("Wheelchair");
        assertNull(SportFactory.getSport(noDistance), "a distance sport with no distance");
    }

    @Test
    void aSportNobodyKnowsIsStillNull() {
        assertNull(SportFactory.getSport(activity("Quidditch", "Quidditch", 1, 3600)));
        assertNull(SportCatalog.find(null, null));
    }

    @Test
    void theCatalogueIsInternallyConsistent() {
        Set<String> labels = new HashSet<>();
        for (SportCatalog.Spec spec : SportCatalog.all()) {
            assertTrue(labels.add(spec.label()), "duplicate label " + spec.label());
            assertTrue(spec.value() > 0, spec.label());
            assertFalse(spec.apiNames().isEmpty(), spec.label());
        }
        // a Strava name used for two sports would have failed class loading; and the new labels must not clash with the old sports
        List<String> originalLabels = List.of("Run", "Trail run", "Swim", "Walk", "Hike", "Golf", "Surf", "StandUpPaddling",
                "Weight training", "Elliptical", "Workout", "Virtual Row", "Kayak", "Soccer/Hockey", "MTB ride", "Gravel ride",
                "Road ride", "VirtualRide", "EBike MTB ride", "EBike ride");
        for (String original : originalLabels) {
            assertFalse(labels.contains(original), "the catalogue must not redefine " + original);
        }
        assertTrue(SportCatalog.allApiNames().size() >= labels.size());
    }

    @Test
    void newSportsAppearInTheMasterListSoACompetitionCanPickThem() {
        List<String> all = EligibleSports.all();
        for (String label : List.of("Pickleball", "Tennis", "Padel", "Yoga", "Alpine ski", "Wheelchair", "Virtual run")) {
            assertTrue(all.contains(label), label + " missing from " + all);
        }
        assertTrue(all.contains("Run") && all.contains("Road ride"), "the original sports are still there");
    }

    @Test
    void sensitiveSportsAreNeverSuggestedAsAJokeTryThisNextWeek() {
        assertFalse(SportCatalog.isSuggestible("Wheelchair"));
        assertFalse(SportCatalog.isSuggestible("Handcycle"));
        assertFalse(SportCatalog.isSuggestible("Physiotherapy"));
        assertTrue(SportCatalog.isSuggestible("Pickleball"));
        assertTrue(SportCatalog.isSuggestible("Run"));

        // tried everything except the three sensitive ones: nothing may be suggested
        Set<String> tried = new HashSet<>(SportsUtils.getAllSportTypes());
        tried.removeAll(Set.of("Wheelchair", "Handcycle", "Physiotherapy"));
        assertEquals("", SportsUtils.getSuggestedSport(tried));
    }
}
