package com.frankies.bootcamp.service;

import com.frankies.bootcamp.model.AuthenticatedUser;
import com.frankies.bootcamp.model.BootcampAthlete;
import com.frankies.bootcamp.model.CompetitionInviteCandidateView;
import com.frankies.bootcamp.model.CompetitionInvitationPageView;
import com.frankies.bootcamp.model.CompetitionInvitationStatus;
import com.frankies.bootcamp.model.CompetitionInvitationView;
import com.frankies.bootcamp.model.CompetitionSummaryView;
import com.frankies.bootcamp.util.EmailDisplayUtil;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.servlet.http.HttpServletRequest;

import java.sql.SQLException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

@ApplicationScoped
public class CompetitionInvitationService {
    static final int MIN_SEARCH_LETTERS = 3;
    private static final Pattern EMAIL_SPLIT = Pattern.compile("[,;\\n\\r\\t ]+");

    interface InvitationRepository {
        boolean isCompetitionAdmin(long competitionId, String athleteId) throws SQLException;
        boolean athleteBelongsToCompetition(String athleteId, long competitionId) throws SQLException;
        boolean hasActiveInvitationForEmail(long competitionId, String normalizedEmail) throws SQLException;
        boolean hasActiveInvitationForUser(long competitionId, String invitedUserId) throws SQLException;
        long createInvitation(long competitionId, String invitedEmail, String invitedUserId, String token, String invitedByUserId, Instant expiresAt) throws SQLException;
        CompetitionInvitationView findInvitationByToken(String token) throws SQLException;
        CompetitionInvitationView findInvitationById(long invitationId) throws SQLException;
        List<CompetitionInvitationView> listPendingInvitationsForUser(String userId, String email, String athleteId) throws SQLException;
        List<CompetitionInvitationView> listPendingInvitationsForCompetition(long competitionId) throws SQLException;
        List<BootcampAthlete> listCompetitionAthletes(long competitionId) throws SQLException;
        List<CompetitionInviteCandidateView> searchInviteCandidates(long competitionId, String query) throws SQLException;
        List<com.frankies.bootcamp.model.PastParticipantRow> listPastParticipantRows(long competitionId, String athleteId) throws SQLException;
        com.frankies.bootcamp.model.UserContact findUserContact(String userId) throws SQLException;
        java.util.Set<String> listHiddenPastParticipantIds(String ownerAthleteId) throws SQLException;
        void hidePastParticipant(String ownerAthleteId, String hiddenUserId) throws SQLException;
        void restorePastParticipant(String ownerAthleteId, String hiddenUserId) throws SQLException;
        void acceptInvitation(long invitationId, String athleteId, double startingGoal) throws SQLException;
        void declineInvitation(long invitationId) throws SQLException;
        boolean deleteInvitation(long invitationId) throws SQLException;
        void expireInvitation(long invitationId) throws SQLException;
        CompetitionInvitationView getInvitationForCompetitionAndToken(long competitionId, String token) throws SQLException;
        CompetitionSummaryView findCompetition(long competitionId) throws SQLException;
    }

    private final InvitationRepository repository;
    private final CompetitionInvitationEmailService emailService;
    private final CompetitionLimitService limits;

    @Inject
    public CompetitionInvitationService(DBService dbService, CompetitionInvitationEmailService emailService, CompetitionLimitService limits) {
        this.repository = new InvitationRepository() {
            @Override
            public boolean isCompetitionAdmin(long competitionId, String athleteId) throws SQLException {
                return dbService.isCompetitionAdmin(competitionId, athleteId);
            }

            @Override
            public boolean athleteBelongsToCompetition(String athleteId, long competitionId) throws SQLException {
                return dbService.athleteBelongsToCompetition(athleteId, competitionId);
            }

            @Override
            public boolean hasActiveInvitationForEmail(long competitionId, String normalizedEmail) throws SQLException {
                return dbService.hasActiveCompetitionInvitationForEmail(competitionId, normalizedEmail);
            }

            @Override
            public boolean hasActiveInvitationForUser(long competitionId, String invitedUserId) throws SQLException {
                return dbService.hasActiveCompetitionInvitationForUser(competitionId, invitedUserId);
            }

            @Override
            public long createInvitation(long competitionId, String invitedEmail, String invitedUserId, String token, String invitedByUserId, Instant expiresAt) throws SQLException {
                return dbService.createCompetitionInvitation(competitionId, invitedEmail, invitedUserId, token, invitedByUserId, expiresAt);
            }

            @Override
            public CompetitionInvitationView findInvitationByToken(String token) throws SQLException {
                return dbService.findCompetitionInvitationByToken(token);
            }

            @Override
            public CompetitionInvitationView findInvitationById(long invitationId) throws SQLException {
                return dbService.findCompetitionInvitationById(invitationId);
            }

            @Override
            public List<CompetitionInvitationView> listPendingInvitationsForUser(String userId, String email, String athleteId) throws SQLException {
                return dbService.listPendingCompetitionInvitationsForUser(userId, email, athleteId);
            }

            @Override
            public java.util.Set<String> listHiddenPastParticipantIds(String ownerAthleteId) throws SQLException {
                return dbService.listHiddenPastParticipantIds(ownerAthleteId);
            }

            @Override
            public void hidePastParticipant(String ownerAthleteId, String hiddenUserId) throws SQLException {
                dbService.hidePastParticipant(ownerAthleteId, hiddenUserId);
            }

            @Override
            public void restorePastParticipant(String ownerAthleteId, String hiddenUserId) throws SQLException {
                dbService.restorePastParticipant(ownerAthleteId, hiddenUserId);
            }

            @Override
            public List<CompetitionInvitationView> listPendingInvitationsForCompetition(long competitionId) throws SQLException {
                return dbService.listPendingCompetitionInvitationsForCompetition(competitionId);
            }

            @Override
            public List<BootcampAthlete> listCompetitionAthletes(long competitionId) throws SQLException {
                return dbService.listCompetitionAthletes(competitionId);
            }

            @Override
            public List<CompetitionInviteCandidateView> searchInviteCandidates(long competitionId, String query) throws SQLException {
                return dbService.searchCompetitionInviteCandidates(competitionId, query);
            }

            @Override
            public List<com.frankies.bootcamp.model.PastParticipantRow> listPastParticipantRows(long competitionId, String athleteId) throws SQLException {
                return dbService.listPastParticipantRows(competitionId, athleteId);
            }

            @Override
            public com.frankies.bootcamp.model.UserContact findUserContact(String userId) throws SQLException {
                return dbService.findUserContact(userId);
            }

            @Override
            public void acceptInvitation(long invitationId, String athleteId, double startingGoal) throws SQLException {
                dbService.acceptCompetitionInvitation(invitationId, athleteId, startingGoal);
            }

            @Override
            public void declineInvitation(long invitationId) throws SQLException {
                dbService.declineCompetitionInvitation(invitationId);
            }

            @Override
            public boolean deleteInvitation(long invitationId) throws SQLException {
                return dbService.deleteCompetitionInvitation(invitationId);
            }

            @Override
            public void expireInvitation(long invitationId) throws SQLException {
                dbService.expireCompetitionInvitation(invitationId);
            }

            @Override
            public CompetitionInvitationView getInvitationForCompetitionAndToken(long competitionId, String token) throws SQLException {
                return dbService.findCompetitionInvitationByCompetitionAndToken(competitionId, token);
            }

            @Override
            public com.frankies.bootcamp.model.CompetitionSummaryView findCompetition(long competitionId) throws SQLException {
                return dbService.findCompetitionSummary(competitionId);
            }
        };
        this.emailService = emailService;
        this.limits = limits;
    }

    protected CompetitionInvitationService() {
        this.repository = null;
        this.emailService = null;
        this.limits = null;
    }

    CompetitionInvitationService(InvitationRepository repository, CompetitionInvitationEmailService emailService) {
        this(repository, emailService, CompetitionLimitService.disabled());
    }

    CompetitionInvitationService(InvitationRepository repository, CompetitionInvitationEmailService emailService, CompetitionLimitService limits) {
        this.repository = repository;
        this.emailService = emailService;
        this.limits = limits;
    }

    public boolean isAdmin(long competitionId, String athleteId) throws SQLException {
        return repository.isCompetitionAdmin(competitionId, athleteId);
    }

    public CompetitionInvitationPageView loadAdminPage(long competitionId, String query) throws SQLException {
        return loadAdminPage(competitionId, query, null);
    }

    /**
     * The invite page for a competition admin. With {@code adminAthleteId} it also lists the admin's past participants:
     * people from competitions they were in themselves (never the whole site), who are not already in this competition and
     * have no pending invitation, one row per person, A to Z, each with the latest competition they shared.
     */
    public CompetitionInvitationPageView loadAdminPage(long competitionId, String query, String adminAthleteId) throws SQLException {
        CompetitionSummaryView competition = repository.findCompetition(competitionId);
        List<BootcampAthlete> accepted = repository.listCompetitionAthletes(competitionId);
        List<CompetitionInvitationView> pending = repository.listPendingInvitationsForCompetition(competitionId);
        // At least 3 letters, on the server too, so the search cannot be used to list everyone on the site.
        List<CompetitionInviteCandidateView> candidates = query == null || query.trim().length() < MIN_SEARCH_LETTERS
                ? List.of()
                : repository.searchInviteCandidates(competitionId, query.trim());
        List<com.frankies.bootcamp.model.PastParticipantView> past = new java.util.ArrayList<>();
        List<com.frankies.bootcamp.model.PastParticipantView> hiddenPast = new java.util.ArrayList<>();
        if (adminAthleteId != null && !adminAthleteId.isBlank()) {
            java.util.Set<String> hiddenIds = repository.listHiddenPastParticipantIds(adminAthleteId);
            for (com.frankies.bootcamp.model.PastParticipantView person : pastParticipants(competitionId, adminAthleteId, accepted, pending)) {
                (hiddenIds.contains(person.userId()) ? hiddenPast : past).add(person);
            }
        }
        return new CompetitionInvitationPageView(
                competitionId,
                competition == null ? "Competition" : competition.getName(),
                accepted,
                pending,
                candidates,
                past,
                hiddenPast,
                query,
                null,
                null
        );
    }

    /** Takes someone off the admin's own past participants list. It only affects that admin's list. */
    public void hidePastParticipant(String adminAthleteId, String userId) throws SQLException {
        if (adminAthleteId == null || adminAthleteId.isBlank() || userId == null || userId.isBlank()) {
            throw new IllegalArgumentException("Choose a person to hide.");
        }
        repository.hidePastParticipant(adminAthleteId, userId);
    }

    public void restorePastParticipant(String adminAthleteId, String userId) throws SQLException {
        if (adminAthleteId == null || adminAthleteId.isBlank() || userId == null || userId.isBlank()) {
            throw new IllegalArgumentException("Choose a person to restore.");
        }
        repository.restorePastParticipant(adminAthleteId, userId);
    }

    private List<com.frankies.bootcamp.model.PastParticipantView> pastParticipants(long competitionId,
                                                                                     String adminAthleteId,
                                                                                     List<BootcampAthlete> members,
                                                                                     List<CompetitionInvitationView> pending) throws SQLException {
        java.util.Set<String> memberAthleteIds = new java.util.HashSet<>();
        for (BootcampAthlete member : members) {
            if (member.getId() != null) {
                memberAthleteIds.add(member.getId());
            }
        }
        java.util.Set<String> pendingUserIds = new java.util.HashSet<>();
        java.util.Set<String> pendingEmails = new java.util.HashSet<>();
        for (CompetitionInvitationView invitation : pending) {
            if (invitation.getInvitedUserId() != null) {
                pendingUserIds.add(invitation.getInvitedUserId());
            }
            String email = normalizeEmail(invitation.getInvitedEmail());
            if (email != null) {
                pendingEmails.add(email);
            }
        }
        // Rows come newest competition first, so the first row seen for a person is the last competition they shared.
        java.util.Map<String, com.frankies.bootcamp.model.PastParticipantRow> latestByPerson = new java.util.LinkedHashMap<>();
        for (com.frankies.bootcamp.model.PastParticipantRow row : repository.listPastParticipantRows(competitionId, adminAthleteId)) {
            if (row.userId() == null || row.competitionId() == competitionId
                    || adminAthleteId.equals(row.athleteId()) || memberAthleteIds.contains(row.athleteId())
                    || pendingUserIds.contains(row.userId())
                    || (normalizeEmail(row.email()) != null && pendingEmails.contains(normalizeEmail(row.email())))) {
                continue;
            }
            com.frankies.bootcamp.model.PastParticipantRow kept = latestByPerson.get(row.userId());
            if (kept == null || row.competitionStart() > kept.competitionStart()
                    || (row.competitionStart() == kept.competitionStart() && row.competitionId() > kept.competitionId())) {
                latestByPerson.put(row.userId(), row);
            }
        }
        List<com.frankies.bootcamp.model.PastParticipantView> result = new java.util.ArrayList<>();
        for (com.frankies.bootcamp.model.PastParticipantRow row : latestByPerson.values()) {
            result.add(new com.frankies.bootcamp.model.PastParticipantView(
                    row.userId(), row.athleteId(), pastParticipantName(row), row.profileMedium(),
                    joinLocation(row.city(), row.state(), row.country()), row.competitionName()));
        }
        result.sort(java.util.Comparator
                .comparing(com.frankies.bootcamp.model.PastParticipantView::displayName, String.CASE_INSENSITIVE_ORDER)
                .thenComparing(com.frankies.bootcamp.model.PastParticipantView::userId));
        return result;
    }

    private static String pastParticipantName(com.frankies.bootcamp.model.PastParticipantRow row) {
        // Some accounts have their email address saved as the display name; never show that to other people.
        if (row.displayName() != null && !row.displayName().isBlank() && !row.displayName().contains("@")) {
            return row.displayName().trim();
        }
        String full = ((row.firstname() == null ? "" : row.firstname()) + " " + (row.lastname() == null ? "" : row.lastname())).trim();
        return full.isEmpty() || full.contains("@") ? "Frankies Bootcamp athlete" : full;
    }

    private static String joinLocation(String city, String state, String country) {
        List<String> parts = new java.util.ArrayList<>();
        for (String part : new String[]{city, state, country}) {
            if (part != null && !part.isBlank()) {
                parts.add(part.trim());
            }
        }
        return String.join(", ", parts);
    }

    public List<CompetitionInvitationView> listPendingForUser(AuthenticatedUser user, BootcampAthlete athlete) throws SQLException {
        String userId = user == null ? null : user.getUserId();
        String email = user == null ? null : user.getEmail();
        String athleteId = athlete == null ? null : athlete.getId();
        return repository.listPendingInvitationsForUser(userId, email, athleteId);
    }

    public CompetitionInvitationView resolveInvitationToken(String token) throws SQLException {
        if (token == null || token.isBlank()) {
            return null;
        }
        CompetitionInvitationView invitation = repository.findInvitationByToken(token.trim());
        if (invitation == null) {
            return null;
        }
        if (!CompetitionInvitationStatus.PENDING.dbValue().equalsIgnoreCase(invitation.getStatus())) {
            return invitation;
        }
        if (invitation.getExpiresAt() != null && invitation.getExpiresAt().isBefore(Instant.now())) {
            repository.expireInvitation(invitation.getId());
            return repository.findInvitationById(invitation.getId());
        }
        return invitation;
    }

    public InviteSubmissionResult inviteByEmails(long competitionId, String invitedByUserId, String rawEmails, String customMessage, HttpServletRequest request) throws SQLException {
        Map<String, String> normalizedToOriginal = splitEmails(rawEmails);
        List<InviteRecord> created = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        String message = limits.sanitizeInviteMessage(customMessage);
        // How many more this sender can send into this competition right now (competition size, per-user and app-wide caps).
        CompetitionLimitService.InviteCapacity capacity = limits.inviteCapacity(competitionId, invitedByUserId);
        for (Map.Entry<String, String> entry : normalizedToOriginal.entrySet()) {
            String normalizedEmail = entry.getKey();
            if (!isValidEmail(normalizedEmail)) {
                errors.add(EmailDisplayUtil.maskEmail(entry.getValue()) + ": invalid email");
                continue;
            }
            if (repository.hasActiveInvitationForEmail(competitionId, normalizedEmail)) {
                errors.add(EmailDisplayUtil.maskEmail(entry.getValue()) + ": already invited");
                continue;
            }
            if (created.size() >= capacity.remaining()) {
                errors.add(EmailDisplayUtil.maskEmail(entry.getValue()) + ": not sent, " + capacity.limitReason());
                continue;
            }
            if (!limits.recipientAllowed(normalizedEmail)) {
                errors.add(EmailDisplayUtil.maskEmail(entry.getValue()) + ": not sent, this address has received too many invitations recently");
                continue;
            }
            long invitationId = createSingleInvitation(competitionId, normalizedEmail, null, invitedByUserId);
            limits.recordInviteSent(invitedByUserId, competitionId, normalizedEmail);
            created.add(new InviteRecord(invitationId, normalizedEmail, null));
            sendInvitationEmail(competitionId, invitationId, normalizedEmail, message, request);
        }
        return new InviteSubmissionResult(created, errors);
    }

    public InviteRecord inviteExistingUser(long competitionId, String invitedByUserId, String invitedUserId, String invitedEmail, String customMessage, HttpServletRequest request) throws SQLException {
        // For a known user the server looks the address up itself: the browser does not have to send (or even see) it, and a
        // posted address can never be attached to somebody else's user id.
        com.frankies.bootcamp.model.UserContact contact = invitedUserId == null ? null : repository.findUserContact(invitedUserId);
        String normalizedEmail = normalizeEmail(contact != null && contact.email() != null ? contact.email() : invitedEmail);
        if (normalizedEmail == null) {
            throw new IllegalArgumentException("Selected athlete must have an email address.");
        }
        if (invitedUserId != null && repository.athleteBelongsToCompetition(invitedUserId, competitionId)) {
            throw new IllegalArgumentException("Selected athlete is already active in this competition.");
        }
        if (contact != null && contact.athleteId() != null && repository.athleteBelongsToCompetition(contact.athleteId(), competitionId)) {
            throw new IllegalArgumentException("Selected athlete is already active in this competition.");
        }
        if (repository.hasActiveInvitationForEmail(competitionId, normalizedEmail) || (invitedUserId != null && repository.hasActiveInvitationForUser(competitionId, invitedUserId))) {
            throw new IllegalArgumentException("Selected athlete already has a pending invite.");
        }
        CompetitionLimitService.InviteCapacity capacity = limits.inviteCapacity(competitionId, invitedByUserId);
        if (capacity.remaining() < 1) {
            throw new CompetitionLimitService.LimitExceededException("Invitation not sent: " + capacity.limitReason() + ".");
        }
        if (!limits.recipientAllowed(normalizedEmail)) {
            throw new CompetitionLimitService.LimitExceededException("Invitation not sent: this address has received too many invitations recently.");
        }
        long invitationId = createSingleInvitation(competitionId, normalizedEmail, invitedUserId, invitedByUserId);
        limits.recordInviteSent(invitedByUserId, competitionId, normalizedEmail);
        sendInvitationEmail(competitionId, invitationId, normalizedEmail, limits.sanitizeInviteMessage(customMessage), request);
        return new InviteRecord(invitationId, normalizedEmail, invitedUserId);
    }

    public InvitationDecisionResult acceptInvitation(long invitationId, BootcampAthlete athlete, double startingGoal, String userId) throws SQLException {
        CompetitionInvitationView invitation = repository.findInvitationById(invitationId);
        if (invitation == null) {
            return InvitationDecisionResult.error("Invitation not found.");
        }
        if (!CompetitionInvitationStatus.PENDING.dbValue().equalsIgnoreCase(invitation.getStatus())) {
            return InvitationDecisionResult.error("Invitation is already " + invitation.getStatus() + ".");
        }
        if (invitation.getExpiresAt() != null && invitation.getExpiresAt().isBefore(Instant.now())) {
            repository.expireInvitation(invitationId);
            return InvitationDecisionResult.error("Invitation has expired.");
        }
        if (athlete == null || athlete.getId() == null || athlete.getId().isBlank()) {
            return InvitationDecisionResult.error("Strava link required.");
        }
        try {
            limits.checkCanAccept(invitation.getCompetitionId());
        } catch (CompetitionLimitService.LimitExceededException e) {
            return InvitationDecisionResult.error(e.getMessage());
        }
        repository.acceptInvitation(invitationId, athlete.getId(), startingGoal);
        return InvitationDecisionResult.success("Invitation accepted.");
    }

    public InvitationDecisionResult declineInvitation(long invitationId) throws SQLException {
        CompetitionInvitationView invitation = repository.findInvitationById(invitationId);
        if (invitation == null) {
            return InvitationDecisionResult.error("Invitation not found.");
        }
        if (CompetitionInvitationStatus.PENDING.dbValue().equalsIgnoreCase(invitation.getStatus())) {
            repository.declineInvitation(invitationId);
        }
        return InvitationDecisionResult.success("Invitation declined.");
    }

    public void removePendingInvitation(long invitationId) throws SQLException {
        if (!repository.deleteInvitation(invitationId)) {
            throw new IllegalArgumentException("Invitation not found or already processed.");
        }
    }

    public long createInvitationAndNotify(long competitionId,
                                          String invitedByUserId,
                                          String invitedEmail,
                                          String invitedUserId,
                                          String baseUrl,
                                          String competitionName) throws SQLException {
        long invitationId = createSingleInvitation(competitionId, normalizeEmail(invitedEmail), invitedUserId, invitedByUserId);
        CompetitionInvitationView invitation = repository.findInvitationById(invitationId);
        if (invitation != null && invitation.getInvitedEmail() != null) {
            String inviteUrl = buildInvitationUrl(baseUrl, invitation.getToken());
            emailService.sendInvitation(invitation.getInvitedEmail(), "You're invited to join " + competitionName + " on Frankies Bootcamp", buildBody(competitionName, inviteUrl, null));
        }
        return invitationId;
    }

    private void sendInvitationEmail(long competitionId, long invitationId, String invitedEmail, String customMessage, HttpServletRequest request) throws SQLException {
        CompetitionInvitationView invitation = repository.findInvitationById(invitationId);
        CompetitionSummaryView competition = repository.findCompetition(competitionId);
        if (invitation == null || competition == null || invitedEmail == null) {
            return;
        }
        String inviteUrl = buildInvitationUrl(baseUrl(request), invitation.getToken());
        emailService.sendInvitation(invitedEmail, "You're invited to join " + competition.getName() + " on Frankies Bootcamp", buildBody(competition.getName(), inviteUrl, customMessage));
    }

    public String buildInvitationUrl(String baseUrl, String token) {
        String root = baseUrl == null ? "" : baseUrl.replaceAll("/+$", "");
        return root + "/invite?token=" + token;
    }

    private String baseUrl(HttpServletRequest request) {
        if (request == null) {
            return "";
        }
        StringBuilder builder = new StringBuilder();
        builder.append(request.getScheme()).append("://").append(request.getServerName());
        int port = request.getServerPort();
        if (!("http".equalsIgnoreCase(request.getScheme()) && port == 80) && !("https".equalsIgnoreCase(request.getScheme()) && port == 443)) {
            builder.append(":").append(port);
        }
        builder.append(request.getContextPath());
        return builder.toString();
    }

    private long createSingleInvitation(long competitionId, String invitedEmail, String invitedUserId, String invitedByUserId) throws SQLException {
        String token = randomToken();
        Instant expiresAt = Instant.now().plus(14, ChronoUnit.DAYS);
        return repository.createInvitation(competitionId, invitedEmail, invitedUserId, token, invitedByUserId, expiresAt);
    }

    private Map<String, String> splitEmails(String rawEmails) {
        Map<String, String> emails = new LinkedHashMap<>();
        if (rawEmails == null) {
            return emails;
        }
        for (String part : EMAIL_SPLIT.split(rawEmails.trim())) {
            String trimmed = part == null ? null : part.trim();
            if (trimmed == null || trimmed.isBlank()) {
                continue;
            }
            String normalized = normalizeEmail(trimmed);
            if (normalized != null) {
                emails.putIfAbsent(normalized, trimmed);
            }
        }
        return emails;
    }

    private String normalizeEmail(String email) {
        return email == null ? null : email.trim().toLowerCase(Locale.ROOT);
    }

    private boolean isValidEmail(String email) {
        return email != null && email.contains("@") && email.indexOf('@') > 0 && email.indexOf('@') < email.length() - 1;
    }

    private String randomToken() {
        return UUID.randomUUID().toString().replace("-", "") + UUID.randomUUID().toString().replace("-", "");
    }

    private String buildBody(String competitionName, String inviteUrl, String customMessage) {
        StringBuilder body = new StringBuilder();
        body.append("Hi,\n\nYou have been invited to join ").append(competitionName)
                .append(" on Frankies Bootcamp, a friendly exercise competition built on Strava. You can accept or decline.");
        if (customMessage != null && !customMessage.isBlank()) {
            body.append("\n\n").append(customMessage.trim());
        }
        body.append("\n\nTo see the invitation: ").append(inviteUrl);
        body.append("\n\nIf you were not expecting this, you can simply ignore this email.\n\nFrankies Bootcamp");
        return body.toString();
    }

    public record InviteRecord(long invitationId, String invitedEmail, String invitedUserId) {}

    public record InviteSubmissionResult(List<InviteRecord> createdInvites, List<String> errors) {}

    public record InvitationDecisionResult(boolean success, String message) {
        public static InvitationDecisionResult success(String message) { return new InvitationDecisionResult(true, message); }
        public static InvitationDecisionResult error(String message) { return new InvitationDecisionResult(false, message); }
    }
}
