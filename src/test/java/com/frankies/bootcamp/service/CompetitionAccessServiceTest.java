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
}
