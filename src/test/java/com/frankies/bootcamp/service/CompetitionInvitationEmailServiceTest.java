package com.frankies.bootcamp.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class CompetitionInvitationEmailServiceTest {

    @Test
    void aBareSenderAddressGetsTheProductNameSoItDoesNotShowAsJustInvitations() {
        assertEquals("Frankies Bootcamp <invitations@frankiesbootcamp.com>",
                CompetitionInvitationEmailService.withSenderName("invitations@frankiesbootcamp.com"));
    }

    @Test
    void aSenderThatAlreadyHasANameIsLeftAlone() {
        assertEquals("Frankie <invitations@frankiesbootcamp.com>",
                CompetitionInvitationEmailService.withSenderName("Frankie <invitations@frankiesbootcamp.com>"));
        assertNull(CompetitionInvitationEmailService.withSenderName(null));
    }
}
