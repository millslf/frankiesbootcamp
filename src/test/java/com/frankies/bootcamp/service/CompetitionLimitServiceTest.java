package com.frankies.bootcamp.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CompetitionLimitServiceTest {
    private final FakeLimitsRepository repo = new FakeLimitsRepository();
    private final CompetitionLimitService service = new CompetitionLimitService(repo, CompetitionLimitService.Limits.defaults());

    private static final long TWO_DAYS = 48 * 3600L;

    // ---- creating competitions

    @Test
    void youCanAdministerUpToThreeLiveCompetitions() {
        repo.liveAdministered = 2;
        assertDoesNotThrow(() -> service.checkCanCreateCompetition("athlete-1"));

        repo.liveAdministered = 3;
        CompetitionLimitService.LimitExceededException e = assertThrows(CompetitionLimitService.LimitExceededException.class,
                () -> service.checkCanCreateCompetition("athlete-1"));
        assertTrue(e.getMessage().contains("3 live competitions"));
    }

    @Test
    void deletedCompetitionsStillCountInTheThirtyDayCreationWindow() {
        // The create / invite / delete loop: the competitions are gone (nothing live) but the log remembers them.
        repo.liveAdministered = 0;
        repo.competitionCreationAges.add(100L);
        repo.competitionCreationAges.add(86_400L);
        assertDoesNotThrow(() -> service.checkCanCreateCompetition("athlete-1"));

        repo.competitionCreationAges.add(172_800L);
        CompetitionLimitService.LimitExceededException e = assertThrows(CompetitionLimitService.LimitExceededException.class,
                () -> service.checkCanCreateCompetition("athlete-1"));
        assertTrue(e.getMessage().contains("deleted ones still count"));
        assertTrue(e.getMessage().contains("can create another on"));
    }

    @Test
    void creatingRecordsToTheLog() throws Exception {
        service.recordCompetitionCreated("athlete-1", 42L);
        assertEquals(1, repo.loggedCompetitions.size());
        assertEquals(42L, repo.loggedCompetitions.get(0));
    }

    @Test
    void brandNewAccountsCannotCreateOrInviteYet() {
        repo.athleteAgeSeconds = 3_600L;
        assertThrows(CompetitionLimitService.LimitExceededException.class, () -> service.checkCanCreateCompetition("athlete-1"));
        repo.userAgeSeconds = 3_600L;
        assertThrows(CompetitionLimitService.LimitExceededException.class, () -> service.inviteCapacity(7L, "usr-1"));

        repo.athleteAgeSeconds = TWO_DAYS;
        repo.userAgeSeconds = TWO_DAYS;
        assertDoesNotThrow(() -> service.checkCanCreateCompetition("athlete-1"));
        assertDoesNotThrow(() -> service.inviteCapacity(7L, "usr-1"));
    }

    @Test
    void accountsWeCannotFindAreNotBlocked() {
        repo.athleteAgeSeconds = null;
        repo.userAgeSeconds = null;
        assertDoesNotThrow(() -> service.checkCanCreateCompetition("legacy-athlete"));
        assertDoesNotThrow(() -> service.inviteCapacity(7L, "legacy-user"));
    }

    // ---- competition size

    @Test
    void competitionSizeCountsMembersAndPendingInvitations() throws Exception {
        repo.activeMembers = 20;
        repo.pendingInvitations = 5;
        CompetitionLimitService.InviteCapacity capacity = service.inviteCapacity(7L, "usr-1");
        assertEquals(5, capacity.remaining());
        assertTrue(capacity.limitReason().contains("full"));

        repo.pendingInvitations = 10;
        assertEquals(0, service.inviteCapacity(7L, "usr-1").remaining());
    }

    @Test
    void joiningDirectlyIsBlockedWhenMembersPlusPendingReachTheLimit() {
        repo.activeMembers = 25;
        repo.pendingInvitations = 5;
        assertThrows(CompetitionLimitService.LimitExceededException.class, () -> service.checkCanJoin(7L));
        repo.pendingInvitations = 4;
        assertDoesNotThrow(() -> service.checkCanJoin(7L));
    }

    @Test
    void acceptingAnInvitationOnlyNeedsARealSeat() {
        // 29 members + 1 pending (the invitation being accepted) is fine: accepting turns the pending place into a member.
        repo.activeMembers = 29;
        repo.pendingInvitations = 1;
        assertDoesNotThrow(() -> service.checkCanAccept(7L));
        repo.activeMembers = 30;
        assertThrows(CompetitionLimitService.LimitExceededException.class, () -> service.checkCanAccept(7L));
    }

    // ---- invitation rates

    @Test
    void dailyLimitStopsInvitesEvenIfTheCompetitionWasDeletedAndRecreated() throws Exception {
        // A fresh competition (1 member, no pending invites) but the sender already used today's quota.
        repo.activeMembers = 1;
        repo.pendingInvitations = 0;
        repo.invitesSentByUserToday = 30;
        repo.invitesSentByUserThisMonth = 30;
        CompetitionLimitService.InviteCapacity capacity = service.inviteCapacity(99L, "usr-1");
        assertEquals(0, capacity.remaining());
        assertTrue(capacity.limitReason().contains("daily"));
    }

    @Test
    void monthlyLimitApplies() throws Exception {
        repo.activeMembers = 1;
        repo.invitesSentByUserToday = 5;
        repo.invitesSentByUserThisMonth = 88;
        CompetitionLimitService.InviteCapacity capacity = service.inviteCapacity(7L, "usr-1");
        assertEquals(2, capacity.remaining());
        assertTrue(capacity.limitReason().contains("monthly"));
    }

    @Test
    void appWideDailyCapProtectsTheMailAccount() throws Exception {
        repo.activeMembers = 1;
        repo.invitesAppWideToday = 149;
        CompetitionLimitService.InviteCapacity capacity = service.inviteCapacity(7L, "usr-1");
        assertEquals(1, capacity.remaining());
        assertTrue(capacity.limitReason().contains("app-wide"));
    }

    @Test
    void theTightestLimitWins() throws Exception {
        repo.activeMembers = 10;
        repo.invitesSentByUserToday = 27;   // 3 left today
        repo.invitesSentByUserThisMonth = 40;
        assertEquals(3, service.inviteCapacity(7L, "usr-1").remaining());
    }

    @Test
    void oneAddressCannotBeInvitedRepeatedlyByDifferentPeople() throws Exception {
        repo.invitesToEmail = 2;
        assertTrue(service.recipientAllowed("target@example.com"));
        repo.invitesToEmail = 3;
        assertFalse(service.recipientAllowed("target@example.com"));
    }

    @Test
    void sendingIsRecordedInTheLog() throws Exception {
        service.recordInviteSent("usr-1", 7L, "a@example.com");
        assertEquals(1, repo.loggedInvites.size());
    }

    @Test
    void limitsCanBeChangedThroughConfiguration() throws Exception {
        CompetitionLimitService relaxed = new CompetitionLimitService(repo,
                new CompetitionLimitService.Limits(10, 10, 50, 100, 400, 5, 500, 0, 500));
        repo.activeMembers = 40;
        repo.liveAdministered = 5;
        assertEquals(10, relaxed.inviteCapacity(7L, "usr-1").remaining());
        assertDoesNotThrow(() -> relaxed.checkCanCreateCompetition("athlete-1"));
    }

    @Test
    void disabledServiceAllowsEverything() throws Exception {
        CompetitionLimitService off = CompetitionLimitService.disabled();
        assertDoesNotThrow(() -> off.checkCanCreateCompetition("a"));
        assertDoesNotThrow(() -> off.checkCanJoin(1L));
        assertTrue(off.recipientAllowed("x@example.com"));
        assertEquals(Integer.MAX_VALUE, off.inviteCapacity(1L, "u").remaining());
    }

    // ---- invite message

    @Test
    void inviteMessageHasLinksRemovedAndLengthCapped() {
        assertEquals("Come and join us!", CompetitionLimitService.sanitizeInviteMessage(
                "Come and join us! https://evil.example/login www.also-bad.com/x", 280));
        assertEquals("Visit now", CompetitionLimitService.sanitizeInviteMessage("Visit bit.ly/abc now", 280));
        assertEquals(10, CompetitionLimitService.sanitizeInviteMessage("0123456789ABCDEFGHIJ", 10).length());
        assertNull(CompetitionLimitService.sanitizeInviteMessage("   ", 280));
        assertNull(CompetitionLimitService.sanitizeInviteMessage("https://only-a-link.example", 280));
        assertNull(CompetitionLimitService.sanitizeInviteMessage(null, 280));
        assertEquals("Line one\n\nLine two", CompetitionLimitService.sanitizeInviteMessage("Line one\n\n\n\n\nLine two", 280));
    }
}
