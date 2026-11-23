package com.frankies.bootcamp.service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/** In-memory stand-in for the limits storage. The logs are append-only, like the real tables. */
class FakeLimitsRepository implements CompetitionLimitService.LimitsRepository {
    int liveAdministered;
    final List<Long> competitionCreationAges = new ArrayList<>();
    int activeMembers;
    int pendingInvitations;
    int invitesSentByUserToday;
    int invitesSentByUserThisMonth;
    int invitesToEmail;
    int invitesAppWideToday;
    Long userAgeSeconds;
    Long athleteAgeSeconds;

    final List<String> loggedInvites = new ArrayList<>();
    final List<Long> loggedCompetitions = new ArrayList<>();

    @Override
    public int countLiveAdministeredCompetitions(String athleteId, long nowEpochSeconds) {
        return liveAdministered;
    }

    @Override
    public List<Long> competitionCreationAgesSeconds(String athleteId, Duration window) {
        return competitionCreationAges;
    }

    @Override
    public void logCompetitionCreated(String athleteId, long competitionId) {
        loggedCompetitions.add(competitionId);
        competitionCreationAges.add(0L);
    }

    @Override
    public int countActiveMembers(long competitionId) {
        return activeMembers;
    }

    @Override
    public int countPendingInvitations(long competitionId) {
        return pendingInvitations;
    }

    @Override
    public int countInvitesSentBy(String userId, Duration window) {
        return window.toHours() <= 24 ? invitesSentByUserToday : invitesSentByUserThisMonth;
    }

    @Override
    public int countInvitesSentToEmail(String normalizedEmail, Duration window) {
        return invitesToEmail;
    }

    @Override
    public int countInvitesSent(Duration window) {
        return invitesAppWideToday;
    }

    @Override
    public void logInviteSent(String userId, long competitionId, String normalizedEmail) {
        loggedInvites.add(normalizedEmail);
        invitesSentByUserToday++;
        invitesSentByUserThisMonth++;
        invitesAppWideToday++;
        pendingInvitations++;
    }

    @Override
    public Long userAgeSeconds(String userId) {
        return userAgeSeconds;
    }

    @Override
    public Long athleteAccountAgeSeconds(String athleteId) {
        return athleteAgeSeconds;
    }
}
