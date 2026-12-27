package com.frankies.bootcamp.service;

import com.frankies.bootcamp.model.CompetitionInviteCandidateView;
import com.frankies.bootcamp.model.CompetitionInvitationView;
import com.frankies.bootcamp.model.CompetitionSummaryView;
import com.frankies.bootcamp.model.BootcampAthlete;
import org.junit.jupiter.api.Test;

import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CompetitionInvitationServiceTest {

    @Test
    void bulkInviteDedupesWithinSubmittedListAndSendsEmail() throws Exception {
        FakeRepository repository = new FakeRepository();
        repository.competitions.put(7L, new CompetitionSummaryView(7L, "Winter Bootcamp", "Australia/Sydney", Instant.now().getEpochSecond(), null, "active"));
        RecordingEmailService emailService = new RecordingEmailService();
        CompetitionInvitationService service = new CompetitionInvitationService(repository, emailService);

        CompetitionInvitationService.InviteSubmissionResult result = service.inviteByEmails(7L, "usr-admin", "ALICE@example.com, alice@example.com;bob@example.com", "Keep it up!", null);

        assertEquals(2, result.createdInvites().size());
        assertEquals(2, repository.invites.size());
        assertEquals(2, emailService.sentSubjects.size());
        assertTrue(emailService.sentBodies.get(0).contains("Keep it up!"));
    }

    @Test
    void inviteExistingUserRejectsAlreadyActiveMembers() throws Exception {
        FakeRepository repository = new FakeRepository();
        repository.activeMembers.add("athlete-1");
        CompetitionInvitationService service = new CompetitionInvitationService(repository, new RecordingEmailService());

        assertThrows(IllegalArgumentException.class,
                () -> service.inviteExistingUser(7L, "usr-admin", "athlete-1", "athlete@example.com", null, null));
    }

    @Test
    void acceptInvitationCreatesMembershipAndMarksInviteAccepted() throws Exception {
        FakeRepository repository = new FakeRepository();
        repository.competitions.put(7L, new CompetitionSummaryView(7L, "Winter Bootcamp", "Australia/Sydney", Instant.now().getEpochSecond(), null, "active"));
        CompetitionInvitationView invitation = repository.createStoredInvitation(7L, "athlete@example.com", "usr-1");
        CompetitionInvitationService service = new CompetitionInvitationService(repository, new RecordingEmailService());
        com.frankies.bootcamp.model.BootcampAthlete athlete = new com.frankies.bootcamp.model.BootcampAthlete();
        athlete.setId("athlete-1");

        CompetitionInvitationService.InvitationDecisionResult result = service.acceptInvitation(invitation.getId(), athlete, 24.5, "usr-1");

        assertTrue(result.success());
        assertTrue(repository.activeMembers.contains("athlete-1"));
        assertEquals("accepted", repository.invites.get(invitation.getId()).getStatus());
    }

    @Test
    void resolveInvitationTokenExpiresStaleInvites() throws Exception {
        FakeRepository repository = new FakeRepository();
        CompetitionInvitationView invitation = repository.createStoredInvitation(7L, "athlete@example.com", "usr-1");
        repository.invites.put(invitation.getId(), new CompetitionInvitationView(
                invitation.getId(),
                invitation.getCompetitionId(),
                invitation.getCompetitionName(),
                invitation.getInvitedEmail(),
                invitation.getInvitedUserId(),
                invitation.getToken(),
                "pending",
                invitation.getInvitedByUserId(),
                invitation.getCreatedAt(),
                invitation.getUpdatedAt(),
                Instant.now().minusSeconds(60),
                invitation.getAcceptedAt(),
                invitation.getDeclinedAt()
        ));
        CompetitionInvitationService service = new CompetitionInvitationService(repository, new RecordingEmailService());

        CompetitionInvitationView resolved = service.resolveInvitationToken(invitation.getToken());

        assertNotNull(resolved);
        assertEquals("expired", resolved.getStatus());
    }

    @Test
    void removePendingInvitationDeletesIt() throws Exception {
        FakeRepository repository = new FakeRepository();
        CompetitionInvitationView invitation = repository.createStoredInvitation(7L, "athlete@example.com", "usr-1");
        CompetitionInvitationService service = new CompetitionInvitationService(repository, new RecordingEmailService());

        service.removePendingInvitation(invitation.getId());

        assertTrue(repository.invites.isEmpty());
    }

    @Test
    void bulkInviteStopsAtTheRemainingCompetitionSpaceAndExplainsWhy() throws Exception {
        FakeRepository repository = new FakeRepository();
        repository.competitions.put(7L, new CompetitionSummaryView(7L, "Winter Bootcamp", "Australia/Sydney", Instant.now().getEpochSecond(), null, "active"));
        FakeLimitsRepository limitsRepo = new FakeLimitsRepository();
        limitsRepo.activeMembers = 28;   // 30 allowed, so only 2 more can go out
        RecordingEmailService emailService = new RecordingEmailService();
        CompetitionInvitationService service = new CompetitionInvitationService(repository, emailService,
                new CompetitionLimitService(limitsRepo, CompetitionLimitService.Limits.defaults()));

        CompetitionInvitationService.InviteSubmissionResult result = service.inviteByEmails(7L, "usr-admin",
                "a@example.com, b@example.com, c@example.com, d@example.com", null, null);

        assertEquals(2, result.createdInvites().size());
        assertEquals(2, emailService.sentSubjects.size());
        assertEquals(2, limitsRepo.loggedInvites.size());
        assertEquals(2, result.errors().size());
        assertTrue(result.errors().get(0).contains("full"));
    }

    @Test
    void inviteEmailsGetTheMessageCleanedOfLinks() throws Exception {
        FakeRepository repository = new FakeRepository();
        repository.competitions.put(7L, new CompetitionSummaryView(7L, "Winter Bootcamp", "Australia/Sydney", Instant.now().getEpochSecond(), null, "active"));
        RecordingEmailService emailService = new RecordingEmailService();
        CompetitionInvitationService service = new CompetitionInvitationService(repository, emailService,
                new CompetitionLimitService(new FakeLimitsRepository(), CompetitionLimitService.Limits.defaults()));

        service.inviteByEmails(7L, "usr-admin", "a@example.com", "Join us! https://phish.example/login", null);

        assertTrue(emailService.sentBodies.get(0).contains("Join us!"));
        assertFalse(emailService.sentBodies.get(0).contains("phish.example"));
    }

    @Test
    void aSenderWhoHasUsedTheirDailyQuotaCannotInviteAtAllEvenInAFreshCompetition() throws Exception {
        FakeRepository repository = new FakeRepository();
        repository.competitions.put(8L, new CompetitionSummaryView(8L, "Fresh Comp", "Australia/Sydney", Instant.now().getEpochSecond(), null, "active"));
        FakeLimitsRepository limitsRepo = new FakeLimitsRepository();
        limitsRepo.invitesSentByUserToday = 30;   // sent from an earlier competition that has since been deleted
        limitsRepo.invitesSentByUserThisMonth = 30;
        CompetitionInvitationService service = new CompetitionInvitationService(repository, new RecordingEmailService(),
                new CompetitionLimitService(limitsRepo, CompetitionLimitService.Limits.defaults()));

        CompetitionInvitationService.InviteSubmissionResult result = service.inviteByEmails(8L, "usr-admin", "x@example.com", null, null);

        assertEquals(0, result.createdInvites().size());
        assertTrue(result.errors().get(0).contains("daily"));
        assertThrows(CompetitionLimitService.LimitExceededException.class,
                () -> service.inviteExistingUser(8L, "usr-admin", "athlete-9", "nine@example.com", null, null));
    }

    @Test
    void anInvitationCannotBeAcceptedIntoAFullCompetition() throws Exception {
        FakeRepository repository = new FakeRepository();
        repository.competitions.put(7L, new CompetitionSummaryView(7L, "Winter Bootcamp", "Australia/Sydney", Instant.now().getEpochSecond(), null, "active"));
        CompetitionInvitationView invitation = repository.createStoredInvitation(7L, "athlete@example.com", "usr-1");
        FakeLimitsRepository limitsRepo = new FakeLimitsRepository();
        limitsRepo.activeMembers = 30;
        CompetitionInvitationService service = new CompetitionInvitationService(repository, new RecordingEmailService(),
                new CompetitionLimitService(limitsRepo, CompetitionLimitService.Limits.defaults()));
        com.frankies.bootcamp.model.BootcampAthlete athlete = new com.frankies.bootcamp.model.BootcampAthlete();
        athlete.setId("athlete-1");

        CompetitionInvitationService.InvitationDecisionResult result = service.acceptInvitation(invitation.getId(), athlete, 20.0, "usr-1");

        assertFalse(result.success());
        assertTrue(result.message().contains("full"));
    }

    private static com.frankies.bootcamp.model.PastParticipantRow past(String userId, String athleteId, String name, String email,
                                                                        long competitionId, String competitionName, long start) {
        return new com.frankies.bootcamp.model.PastParticipantRow(userId, athleteId, name, null, null, email, null,
                "Perth", "WA", "Australia", competitionId, competitionName, start);
    }

    @Test
    void pastParticipantsAreDistinctSortedAndLeaveOutCurrentMembersAndPendingInvites() throws Exception {
        FakeRepository repository = new FakeRepository();
        repository.competitions.put(9L, new CompetitionSummaryView(9L, "New Comp", "Australia/Sydney", Instant.now().getEpochSecond(), null, "active"));
        BootcampAthlete member = new BootcampAthlete();
        member.setId("ath-member");
        repository.currentMembers.add(member);
        repository.createStoredInvitation(9L, "pending@example.com", "usr-admin");
        // newest competition first, as the database returns them
        repository.pastRows.add(past("u-zoe", "ath-zoe", "zoe Zed", "zoe@example.com", 3L, "Summer 2026", 300L));
        repository.pastRows.add(past("u-bob", "ath-bob", "Bob Brown", "bob@example.com", 3L, "Summer 2026", 300L));
        repository.pastRows.add(past("u-bob", "ath-bob", "Bob Brown", "bob@example.com", 2L, "Winter 2025", 200L));   // same person again
        repository.pastRows.add(past("u-amy", "ath-amy", "amy Adams", "amy@example.com", 2L, "Winter 2025", 200L));
        repository.pastRows.add(past("u-member", "ath-member", "Already In", "in@example.com", 3L, "Summer 2026", 300L));
        repository.pastRows.add(past("u-pend", "ath-pend", "Pending Pat", "pending@example.com", 3L, "Summer 2026", 300L));
        repository.pastRows.add(past("u-me", "ath-admin", "The Admin", "admin@example.com", 3L, "Summer 2026", 300L));
        CompetitionInvitationService service = new CompetitionInvitationService(repository, new RecordingEmailService());

        List<com.frankies.bootcamp.model.PastParticipantView> people = service.loadAdminPage(9L, null, "ath-admin").getPastParticipants();

        assertEquals(List.of("amy Adams", "Bob Brown", "zoe Zed"),
                people.stream().map(com.frankies.bootcamp.model.PastParticipantView::displayName).toList());   // A to Z, ignoring case, no repeats
        assertEquals("Summer 2026", people.get(1).lastCompetitionName());                                    // Bob: the latest shared competition
        assertEquals("Winter 2025", people.get(0).lastCompetitionName());
        assertEquals("Perth, WA, Australia", people.get(0).location());
    }

    @Test
    void aPastParticipantWhoseSavedNameIsAnEmailAddressIsNeverShownByThatAddress() throws Exception {
        FakeRepository repository = new FakeRepository();
        repository.pastRows.add(past("u-eli", "ath-eli", "eli@example.com", "eli@example.com", 3L, "Summer 2026", 300L));
        CompetitionInvitationService service = new CompetitionInvitationService(repository, new RecordingEmailService());

        List<com.frankies.bootcamp.model.PastParticipantView> people = service.loadAdminPage(9L, null, "ath-admin").getPastParticipants();

        assertEquals(1, people.size());
        assertEquals("Frankies Bootcamp athlete", people.get(0).displayName());
    }

    @Test
    void anAdminCanHideAndRestorePeopleOnTheirOwnPastParticipantsListOnly() throws Exception {
        FakeRepository repository = new FakeRepository();
        repository.pastRows.add(past("u-amy", "ath-amy", "Amy Adams", "amy@example.com", 2L, "Winter 2025", 200L));
        repository.pastRows.add(past("u-bob", "ath-bob", "Bob Brown", "bob@example.com", 2L, "Winter 2025", 200L));
        CompetitionInvitationService service = new CompetitionInvitationService(repository, new RecordingEmailService());

        service.hidePastParticipant("ath-admin", "u-amy");

        var mine = service.loadAdminPage(9L, null, "ath-admin");
        assertEquals(List.of("Bob Brown"), mine.getPastParticipants().stream().map(com.frankies.bootcamp.model.PastParticipantView::displayName).toList());
        assertEquals(List.of("Amy Adams"), mine.getHiddenPastParticipants().stream().map(com.frankies.bootcamp.model.PastParticipantView::displayName).toList());
        // another admin who shared the same competition still sees Amy: hiding is per person who hid her
        var someoneElse = service.loadAdminPage(9L, null, "ath-other-admin");
        assertEquals(2, someoneElse.getPastParticipants().size());
        assertTrue(someoneElse.getHiddenPastParticipants().isEmpty());

        service.restorePastParticipant("ath-admin", "u-amy");

        var restored = service.loadAdminPage(9L, null, "ath-admin");
        assertEquals(2, restored.getPastParticipants().size());
        assertTrue(restored.getHiddenPastParticipants().isEmpty());
        assertThrows(IllegalArgumentException.class, () -> service.hidePastParticipant("ath-admin", " "));
    }

    @Test
    void thePastParticipantsListIsEmptyWithoutAnAdminAthlete() throws Exception {
        FakeRepository repository = new FakeRepository();
        repository.pastRows.add(past("u-amy", "ath-amy", "Amy Adams", "amy@example.com", 2L, "Winter 2025", 200L));
        CompetitionInvitationService service = new CompetitionInvitationService(repository, new RecordingEmailService());

        assertTrue(service.loadAdminPage(9L, null).getPastParticipants().isEmpty());
    }

    @Test
    void invitingAKnownUserUsesTheAddressTheServerHoldsNotTheOneTheBrowserSent() throws Exception {
        FakeRepository repository = new FakeRepository();
        repository.competitions.put(7L, new CompetitionSummaryView(7L, "Winter Bootcamp", "Australia/Sydney", Instant.now().getEpochSecond(), null, "active"));
        repository.contacts.put("u-amy", new com.frankies.bootcamp.model.UserContact("Amy@Example.com", "ath-amy"));
        RecordingEmailService emailService = new RecordingEmailService();
        CompetitionInvitationService service = new CompetitionInvitationService(repository, emailService);

        CompetitionInvitationService.InviteRecord record = service.inviteExistingUser(7L, "usr-admin", "u-amy", "attacker@evil.example", null, null);

        assertEquals("amy@example.com", record.invitedEmail());
        assertEquals("u-amy", record.invitedUserId());
    }

    @Test
    void invitingAKnownUserWhoIsAlreadyAMemberIsRefusedEvenWhenOnlyTheirAthleteIdIsKnown() throws Exception {
        FakeRepository repository = new FakeRepository();
        repository.contacts.put("u-amy", new com.frankies.bootcamp.model.UserContact("amy@example.com", "ath-amy"));
        repository.activeMembers.add("ath-amy");
        CompetitionInvitationService service = new CompetitionInvitationService(repository, new RecordingEmailService());

        assertThrows(IllegalArgumentException.class, () -> service.inviteExistingUser(7L, "usr-admin", "u-amy", null, null, null));
    }

    private static final class RecordingEmailService extends CompetitionInvitationEmailService {
        private final List<String> sentSubjects = new ArrayList<>();
        private final List<String> sentBodies = new ArrayList<>();

        private RecordingEmailService() {
            super();
        }

        @Override
        public boolean sendInvitation(String to, String subject, String body) {
            sentSubjects.add(subject);
            sentBodies.add(body);
            return true;
        }
    }

    private static final class FakeRepository implements CompetitionInvitationService.InvitationRepository {
        private final Map<Long, CompetitionInvitationView> invites = new LinkedHashMap<>();
        private final Map<Long, CompetitionSummaryView> competitions = new HashMap<>();
        private final Map<String, Boolean> admins = new HashMap<>();
        private final List<String> activeMembers = new ArrayList<>();
        private final List<BootcampAthlete> currentMembers = new ArrayList<>();
        private final List<com.frankies.bootcamp.model.PastParticipantRow> pastRows = new ArrayList<>();
        private final Map<String, com.frankies.bootcamp.model.UserContact> contacts = new HashMap<>();
        private long nextId = 1L;

        private CompetitionInvitationView createStoredInvitation(long competitionId, String email, String invitedByUserId) {
            long id = nextId++;
            String token = "token-" + id;
            CompetitionInvitationView invitation = new CompetitionInvitationView(
                    id,
                    competitionId,
                    competitions.get(competitionId) == null ? "Competition" : competitions.get(competitionId).getName(),
                    email,
                    null,
                    token,
                    "pending",
                    invitedByUserId,
                    Instant.now(),
                    Instant.now(),
                    Instant.now().plusSeconds(3600),
                    null,
                    null
            );
            invites.put(id, invitation);
            return invitation;
        }

        @Override
        public boolean isCompetitionAdmin(long competitionId, String athleteId) {
            return admins.getOrDefault(competitionId + ":" + athleteId, Boolean.FALSE);
        }

        @Override
        public boolean athleteBelongsToCompetition(String athleteId, long competitionId) {
            return activeMembers.contains(athleteId);
        }

        @Override
        public boolean hasActiveInvitationForEmail(long competitionId, String normalizedEmail) {
            return invites.values().stream().anyMatch(inv -> inv.getCompetitionId() == competitionId
                    && normalizedEmail.equals(inv.getInvitedEmail())
                    && "pending".equals(inv.getStatus()));
        }

        @Override
        public boolean hasActiveInvitationForUser(long competitionId, String invitedUserId) {
            return invites.values().stream().anyMatch(inv -> inv.getCompetitionId() == competitionId
                    && invitedUserId != null
                    && invitedUserId.equals(inv.getInvitedUserId())
                    && "pending".equals(inv.getStatus()));
        }

        @Override
        public long createInvitation(long competitionId, String invitedEmail, String invitedUserId, String token, String invitedByUserId, Instant expiresAt) {
            long id = nextId++;
            CompetitionInvitationView invitation = new CompetitionInvitationView(
                    id,
                    competitionId,
                    competitions.get(competitionId) == null ? "Competition" : competitions.get(competitionId).getName(),
                    invitedEmail,
                    invitedUserId,
                    token,
                    "pending",
                    invitedByUserId,
                    Instant.now(),
                    Instant.now(),
                    expiresAt,
                    null,
                    null
            );
            invites.put(id, invitation);
            return id;
        }

        @Override
        public CompetitionInvitationView findInvitationByToken(String token) {
            return invites.values().stream().filter(inv -> token.equals(inv.getToken())).findFirst().orElse(null);
        }

        @Override
        public CompetitionInvitationView findInvitationById(long invitationId) {
            return invites.get(invitationId);
        }

        @Override
        public List<CompetitionInvitationView> listPendingInvitationsForUser(String userId, String email, String athleteId) {
            return invites.values().stream()
                    .filter(CompetitionInvitationView::isPending)
                    .filter(inv -> (userId != null && userId.equals(inv.getInvitedUserId()))
                            || (email != null && email.equals(inv.getInvitedEmail())))
                    .toList();
        }

        @Override
        public List<CompetitionInvitationView> listPendingInvitationsForCompetition(long competitionId) {
            return invites.values().stream()
                    .filter(inv -> inv.getCompetitionId() == competitionId)
                    .filter(CompetitionInvitationView::isPending)
                    .toList();
        }

        @Override
        public List<CompetitionInviteCandidateView> searchInviteCandidates(long competitionId, String query) {
            return List.of();
        }

        @Override
        public List<BootcampAthlete> listCompetitionAthletes(long competitionId) {
            return currentMembers;
        }

        @Override
        public List<com.frankies.bootcamp.model.PastParticipantRow> listPastParticipantRows(long competitionId, String athleteId) {
            return pastRows;
        }

        @Override
        public com.frankies.bootcamp.model.UserContact findUserContact(String userId) {
            return contacts.get(userId);
        }

        private final Map<String, java.util.Set<String>> hiddenByOwner = new HashMap<>();

        @Override
        public java.util.Set<String> listHiddenPastParticipantIds(String ownerAthleteId) {
            return hiddenByOwner.getOrDefault(ownerAthleteId, java.util.Set.of());
        }

        @Override
        public void hidePastParticipant(String ownerAthleteId, String hiddenUserId) {
            hiddenByOwner.computeIfAbsent(ownerAthleteId, key -> new java.util.HashSet<>()).add(hiddenUserId);
        }

        @Override
        public void restorePastParticipant(String ownerAthleteId, String hiddenUserId) {
            hiddenByOwner.getOrDefault(ownerAthleteId, new java.util.HashSet<>()).remove(hiddenUserId);
        }

        @Override
        public void acceptInvitation(long invitationId, String athleteId, double startingGoal) {
            CompetitionInvitationView invitation = invites.get(invitationId);
            invites.put(invitationId, new CompetitionInvitationView(
                    invitation.getId(),
                    invitation.getCompetitionId(),
                    invitation.getCompetitionName(),
                    invitation.getInvitedEmail(),
                    invitation.getInvitedUserId(),
                    invitation.getToken(),
                    "accepted",
                    invitation.getInvitedByUserId(),
                    invitation.getCreatedAt(),
                    invitation.getUpdatedAt(),
                    invitation.getExpiresAt(),
                    Instant.now(),
                    invitation.getDeclinedAt()
            ));
            activeMembers.add(athleteId);
        }

        @Override
        public void declineInvitation(long invitationId) {
            CompetitionInvitationView invitation = invites.get(invitationId);
            invites.put(invitationId, new CompetitionInvitationView(
                    invitation.getId(),
                    invitation.getCompetitionId(),
                    invitation.getCompetitionName(),
                    invitation.getInvitedEmail(),
                    invitation.getInvitedUserId(),
                    invitation.getToken(),
                    "declined",
                    invitation.getInvitedByUserId(),
                    invitation.getCreatedAt(),
                    invitation.getUpdatedAt(),
                    invitation.getExpiresAt(),
                    invitation.getAcceptedAt(),
                    Instant.now()
            ));
        }

        @Override
        public boolean deleteInvitation(long invitationId) {
            return invites.remove(invitationId) != null;
        }

        @Override
        public void expireInvitation(long invitationId) {
            CompetitionInvitationView invitation = invites.get(invitationId);
            invites.put(invitationId, new CompetitionInvitationView(
                    invitation.getId(),
                    invitation.getCompetitionId(),
                    invitation.getCompetitionName(),
                    invitation.getInvitedEmail(),
                    invitation.getInvitedUserId(),
                    invitation.getToken(),
                    "expired",
                    invitation.getInvitedByUserId(),
                    invitation.getCreatedAt(),
                    invitation.getUpdatedAt(),
                    invitation.getExpiresAt(),
                    invitation.getAcceptedAt(),
                    invitation.getDeclinedAt()
            ));
        }

        @Override
        public CompetitionInvitationView getInvitationForCompetitionAndToken(long competitionId, String token) {
            return findInvitationByToken(token);
        }

        @Override
        public CompetitionSummaryView findCompetition(long competitionId) {
            return competitions.get(competitionId);
        }
    }
}
