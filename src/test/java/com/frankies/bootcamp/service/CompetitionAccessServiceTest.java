package com.frankies.bootcamp.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CompetitionAccessServiceTest {

    @Test
    void unsetPropertyKeepsTheBuiltInList() {
        assertTrue(CompetitionAccessService.isAllowed("MillsLF@gmail.com", null));
        assertTrue(CompetitionAccessService.isAllowed("conlik@gmail.com", ""));
        assertFalse(CompetitionAccessService.isAllowed("stranger@example.com", null));
    }

    @Test
    void aConfiguredListReplacesTheBuiltInList() {
        String configured = " friend@example.com , Other@Example.com ";
        assertTrue(CompetitionAccessService.isAllowed("friend@example.com", configured));
        assertTrue(CompetitionAccessService.isAllowed("other@example.com", configured));
        assertFalse(CompetitionAccessService.isAllowed("millslf@gmail.com", configured));
    }

    @Test
    void starOpensItToEveryoneSignedIn() {
        assertTrue(CompetitionAccessService.isAllowed("anyone@example.com", "*"));
        assertFalse(CompetitionAccessService.isAllowed("", "*"));
        assertFalse(CompetitionAccessService.isAllowed(null, "*"));
    }
    @Test
    void theOwnerIsTheGlobalAdminUnlessConfiguredOtherwise() {
        assertTrue(CompetitionAccessService.isGlobalAdmin("MillsLF@gmail.com", null));
        assertTrue(CompetitionAccessService.isGlobalAdmin("millslf@gmail.com", ""));
        assertFalse(CompetitionAccessService.isGlobalAdmin("conlik@gmail.com", null),
                "being allowed to create competitions does not make you a global admin");
        assertFalse(CompetitionAccessService.isGlobalAdmin(null, null));
        assertFalse(CompetitionAccessService.isGlobalAdmin("", null));
    }

    @Test
    void globalAdminsCanBeConfiguredAndAStarNeverOpensItUp() {
        String configured = " boss@example.com , Other@Example.com ";
        assertTrue(CompetitionAccessService.isGlobalAdmin("boss@example.com", configured));
        assertTrue(CompetitionAccessService.isGlobalAdmin("other@example.com", configured));
        assertFalse(CompetitionAccessService.isGlobalAdmin("millslf@gmail.com", configured), "a configured list replaces the default");
        assertFalse(CompetitionAccessService.isGlobalAdmin("anyone@example.com", "*"), "unlike the creators setting, * means nobody here");
    }

    @Test
    void openingCompetitionCreationToEveryoneDoesNotMakeAnyoneAnAdmin() {
        assertTrue(CompetitionAccessService.isAllowed("stranger@example.com", "*"));
        assertFalse(CompetitionAccessService.isGlobalAdmin("stranger@example.com", null));
    }
}
