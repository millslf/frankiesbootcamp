package com.frankies.bootcamp.sport;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class EligibleSportsTest {

    @Test
    void theMasterListHoldsEverySportTheScoringProduces() {
        List<String> all = EligibleSports.all();
        assertTrue(all.contains("Run"));
        assertTrue(all.contains("Walk"));
        assertTrue(all.contains("Road ride"));
        assertTrue(all.size() >= 15, "expected the full list, got " + all);
        assertEquals(all, all.stream().sorted().toList(), "sorted, so the form and the stored value are stable");
    }

    @Test
    void tickingNothingOrEverythingMeansAllSports() {
        assertNull(EligibleSports.toStored(null));
        assertNull(EligibleSports.toStored(List.of()));
        assertNull(EligibleSports.toStored(List.of("", "  ")));
        assertNull(EligibleSports.toStored(EligibleSports.all()));
    }

    @Test
    void aSubsetIsStoredInAStableOrderWithoutDuplicates() {
        assertEquals("Run|Walk", EligibleSports.toStored(List.of("Walk", "Run", "Walk")));
        assertEquals("Road ride", EligibleSports.toStored(List.of(" Road ride ")));
    }

    @Test
    void unknownSportsAreRejected() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> EligibleSports.toStored(List.of("Run", "Quidditch")));
        assertTrue(e.getMessage().contains("Quidditch"));
    }

    @Test
    void storedValuesRoundTripAndDecideWhatCounts() {
        assertNull(EligibleSports.parse(null));
        assertNull(EligibleSports.parse(""));
        Set<String> parsed = EligibleSports.parse("Run|Road ride");
        assertEquals(Set.of("Run", "Road ride"), parsed);

        assertTrue(EligibleSports.allows(null, "Anything"), "no restriction means everything counts");
        assertTrue(EligibleSports.allows(parsed, "Run"));
        assertFalse(EligibleSports.allows(parsed, "Walk"));
        assertFalse(EligibleSports.allows(parsed, null));
    }

    @Test
    void labelsReadNaturally() {
        assertEquals("All sports", EligibleSports.label(null));
        assertEquals("Run", EligibleSports.label("Run"));
        assertEquals("Run and Walk", EligibleSports.label("Run|Walk"));
        assertEquals("Run, Swim and Walk", EligibleSports.label("Run|Swim|Walk"));
    }

    @Test
    void everySportInTheListSurvivesAStoreAndParse() {
        for (String sport : EligibleSports.all()) {
            String other = "Run".equals(sport) ? "Walk" : "Run";
            Set<String> parsed = EligibleSports.parse(EligibleSports.toStored(List.of(sport, other)));
            assertTrue(parsed.contains(sport), sport + " was lost");
        }
    }
}
