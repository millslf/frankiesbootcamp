package com.frankies.bootcamp.model;

import java.util.List;

public class CompetitionInvitationPageView {
    private final long competitionId;
    private final String competitionName;
    private final List<BootcampAthlete> acceptedAthletes;
    private final List<CompetitionInvitationView> pendingInvitations;
    private final List<CompetitionInviteCandidateView> candidates;
    private final List<PastParticipantView> pastParticipants;
    private final List<PastParticipantView> hiddenPastParticipants;
    private final String searchQuery;
    private final String feedbackMessage;
    private final String errorMessage;

    public CompetitionInvitationPageView(long competitionId,
                                         String competitionName,
                                         List<BootcampAthlete> acceptedAthletes,
                                         List<CompetitionInvitationView> pendingInvitations,
                                         List<CompetitionInviteCandidateView> candidates,
                                         String searchQuery,
                                         String feedbackMessage,
                                         String errorMessage) {
        this(competitionId, competitionName, acceptedAthletes, pendingInvitations, candidates, List.of(), List.of(), searchQuery,
                feedbackMessage, errorMessage);
    }

    public CompetitionInvitationPageView(long competitionId,
                                         String competitionName,
                                         List<BootcampAthlete> acceptedAthletes,
                                         List<CompetitionInvitationView> pendingInvitations,
                                         List<CompetitionInviteCandidateView> candidates,
                                         List<PastParticipantView> pastParticipants,
                                         String searchQuery,
                                         String feedbackMessage,
                                         String errorMessage) {
        this(competitionId, competitionName, acceptedAthletes, pendingInvitations, candidates, pastParticipants, List.of(), searchQuery,
                feedbackMessage, errorMessage);
    }

    public CompetitionInvitationPageView(long competitionId,
                                         String competitionName,
                                         List<BootcampAthlete> acceptedAthletes,
                                         List<CompetitionInvitationView> pendingInvitations,
                                         List<CompetitionInviteCandidateView> candidates,
                                         List<PastParticipantView> pastParticipants,
                                         List<PastParticipantView> hiddenPastParticipants,
                                         String searchQuery,
                                         String feedbackMessage,
                                         String errorMessage) {
        this.competitionId = competitionId;
        this.competitionName = competitionName;
        this.acceptedAthletes = acceptedAthletes;
        this.pendingInvitations = pendingInvitations;
        this.candidates = candidates;
        this.pastParticipants = pastParticipants == null ? List.of() : pastParticipants;
        this.hiddenPastParticipants = hiddenPastParticipants == null ? List.of() : hiddenPastParticipants;
        this.searchQuery = searchQuery;
        this.feedbackMessage = feedbackMessage;
        this.errorMessage = errorMessage;
    }

    public long getCompetitionId() { return competitionId; }
    public String getCompetitionName() { return competitionName; }
    public List<BootcampAthlete> getAcceptedAthletes() { return acceptedAthletes; }
    public List<CompetitionInvitationView> getPendingInvitations() { return pendingInvitations; }
    public List<CompetitionInviteCandidateView> getCandidates() { return candidates; }
    public List<PastParticipantView> getPastParticipants() { return pastParticipants; }
    public List<PastParticipantView> getHiddenPastParticipants() { return hiddenPastParticipants; }
    public String getSearchQuery() { return searchQuery; }
    public String getFeedbackMessage() { return feedbackMessage; }
    public String getErrorMessage() { return errorMessage; }
}
