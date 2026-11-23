package com.frankies.bootcamp.service;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.jboss.logging.Logger;

import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Limits that stop competitions and invitations being abused (invite spam, create/invite/delete loops).
 *
 * <p>Every limit counts against append-only logs ({@code competition_creation_log}, {@code invite_send_log}) that are
 * NOT removed when a competition is deleted, so deleting a competition never refunds anything. Each number can be
 * changed without a rebuild through a WildFly system property (see {@link Limits#fromSystemProperties()}).
 */
@ApplicationScoped
public class CompetitionLimitService {
    private static final Logger log = Logger.getLogger(CompetitionLimitService.class);
    private static final ZoneId DISPLAY_ZONE = ZoneId.of("Australia/Sydney");

    /** Thrown when a limit stops an action. It is an IllegalArgumentException so existing servlets show the message. */
    public static class LimitExceededException extends IllegalArgumentException {
        public LimitExceededException(String message) {
            super(message);
        }
    }

    public record Limits(
            int maxLiveCompetitions,
            int maxCreatedPer30Days,
            int maxMembers,
            int invitesPerUserPerDay,
            int invitesPerUserPer30Days,
            int invitesPerEmailPer14Days,
            int invitesAppWidePerDay,
            int minAccountAgeHours,
            int maxInviteMessageChars
    ) {
        public static Limits defaults() {
            return new Limits(3, 3, 30, 30, 90, 3, 150, 24, 280);
        }

        /** Overrides come from system properties such as BOOTCAMP_LIMIT_MAX_MEMBERS (see the field order above). */
        public static Limits fromSystemProperties() {
            Limits d = defaults();
            return new Limits(
                    intProperty("BOOTCAMP_LIMIT_LIVE_COMPETITIONS", d.maxLiveCompetitions()),
                    intProperty("BOOTCAMP_LIMIT_CREATED_PER_30_DAYS", d.maxCreatedPer30Days()),
                    intProperty("BOOTCAMP_LIMIT_MAX_MEMBERS", d.maxMembers()),
                    intProperty("BOOTCAMP_LIMIT_INVITES_PER_USER_PER_DAY", d.invitesPerUserPerDay()),
                    intProperty("BOOTCAMP_LIMIT_INVITES_PER_USER_PER_30_DAYS", d.invitesPerUserPer30Days()),
                    intProperty("BOOTCAMP_LIMIT_INVITES_PER_EMAIL_PER_14_DAYS", d.invitesPerEmailPer14Days()),
                    intProperty("BOOTCAMP_LIMIT_INVITES_APP_WIDE_PER_DAY", d.invitesAppWidePerDay()),
                    intProperty("BOOTCAMP_LIMIT_MIN_ACCOUNT_AGE_HOURS", d.minAccountAgeHours()),
                    intProperty("BOOTCAMP_LIMIT_INVITE_MESSAGE_CHARS", d.maxInviteMessageChars())
            );
        }

        private static int intProperty(String name, int fallback) {
            String value = System.getProperty(name);
            if (value == null || value.isBlank()) {
                return fallback;
            }
            try {
                return Integer.parseInt(value.trim());
            } catch (NumberFormatException e) {
                log.warn("Ignoring non-numeric system property " + name + "=" + value);
                return fallback;
            }
        }
    }

    /** What the limits need from storage. Ages and windows are measured by the database clock. */
    public interface LimitsRepository {
        int countLiveAdministeredCompetitions(String athleteId, long nowEpochSeconds) throws SQLException;

        /** How many seconds ago each competition this athlete created in the window was created. */
        List<Long> competitionCreationAgesSeconds(String athleteId, Duration window) throws SQLException;

        void logCompetitionCreated(String athleteId, long competitionId) throws SQLException;

        int countActiveMembers(long competitionId) throws SQLException;

        int countPendingInvitations(long competitionId) throws SQLException;

        int countInvitesSentBy(String userId, Duration window) throws SQLException;

        int countInvitesSentToEmail(String normalizedEmail, Duration window) throws SQLException;

        int countInvitesSent(Duration window) throws SQLException;

        void logInviteSent(String userId, long competitionId, String normalizedEmail) throws SQLException;

        /** Age of the login account in seconds, or null if there is no such account. */
        Long userAgeSeconds(String userId) throws SQLException;

        /** Age of the oldest login account linked to this athlete, or null if none. */
        Long athleteAccountAgeSeconds(String athleteId) throws SQLException;
    }

    /** How many more invitations a sender can send into a competition right now, and which limit is the binding one. */
    public record InviteCapacity(int remaining, String limitReason) {
    }

    private static final Pattern URL = Pattern.compile("(?i)\\b(?:https?://|www\\.)\\S+");
    private static final Pattern BARE_DOMAIN = Pattern.compile(
            "(?i)\\b[a-z0-9-]+(?:\\.[a-z0-9-]+)*\\.(?:com|net|org|io|co|me|ly|app|dev|xyz|info|biz|au|za|uk|link|click|top|site|online)\\b(?:/\\S*)?");

    private LimitsRepository repository;
    private Limits limits = Limits.defaults();
    private boolean enabled;

    @Inject
    public CompetitionLimitService(CompetitionLimitRepository repository) {
        this(repository, Limits.fromSystemProperties());
    }

    CompetitionLimitService(LimitsRepository repository, Limits limits) {
        this.repository = repository;
        this.limits = limits;
        this.enabled = repository != null;
    }

    /** Needed by CDI for the application-scoped proxy. */
    protected CompetitionLimitService() {
    }

    /** No limits at all. Used where a service is built by hand in tests. */
    public static CompetitionLimitService disabled() {
        return new CompetitionLimitService(null, Limits.defaults());
    }

    public Limits limits() {
        return limits;
    }

    // ---- creating competitions

    public void checkCanCreateCompetition(String athleteId) throws SQLException {
        if (!enabled) {
            return;
        }
        requireAccountOldEnough(repository.athleteAccountAgeSeconds(athleteId));

        int live = repository.countLiveAdministeredCompetitions(athleteId, Instant.now().getEpochSecond());
        if (live >= limits.maxLiveCompetitions()) {
            throw new LimitExceededException("You already run " + live + " live competitions, which is the limit ("
                    + limits.maxLiveCompetitions() + "). End or delete one before creating another.");
        }

        List<Long> ages = repository.competitionCreationAgesSeconds(athleteId, Duration.ofDays(30));
        if (ages.size() >= limits.maxCreatedPer30Days()) {
            // The slot reopens when the oldest competition in the window turns 30 days old. Deleting does not refund a slot.
            long oldest = ages.stream().mapToLong(Long::longValue).max().orElse(0);
            LocalDate reopens = Instant.now().plusSeconds(Math.max(0, Duration.ofDays(30).getSeconds() - oldest))
                    .atZone(DISPLAY_ZONE).toLocalDate();
            throw new LimitExceededException("You can create at most " + limits.maxCreatedPer30Days()
                    + " competitions every 30 days (deleted ones still count). You can create another on " + reopens + ".");
        }
    }

    public void recordCompetitionCreated(String athleteId, long competitionId) throws SQLException {
        if (enabled) {
            repository.logCompetitionCreated(athleteId, competitionId);
        }
    }

    // ---- membership size

    /** Joining directly takes a place that a pending invitation may be waiting for, so pending invites count. */
    public void checkCanJoin(long competitionId) throws SQLException {
        if (!enabled) {
            return;
        }
        int taken = repository.countActiveMembers(competitionId) + repository.countPendingInvitations(competitionId);
        if (taken >= limits.maxMembers()) {
            throw new LimitExceededException("This competition is full (" + limits.maxMembers() + " members including pending invitations).");
        }
    }

    /** Accepting an invitation turns a pending place into a member, so only real members are counted. */
    public void checkCanAccept(long competitionId) throws SQLException {
        if (!enabled) {
            return;
        }
        if (repository.countActiveMembers(competitionId) >= limits.maxMembers()) {
            throw new LimitExceededException("This competition is full (" + limits.maxMembers() + " members).");
        }
    }

    // ---- invitations

    public InviteCapacity inviteCapacity(long competitionId, String senderUserId) throws SQLException {
        if (!enabled) {
            return new InviteCapacity(Integer.MAX_VALUE, "");
        }
        requireAccountOldEnough(repository.userAgeSeconds(senderUserId));

        int sizeLeft = limits.maxMembers() - (repository.countActiveMembers(competitionId) + repository.countPendingInvitations(competitionId));
        int dayLeft = limits.invitesPerUserPerDay() - repository.countInvitesSentBy(senderUserId, Duration.ofHours(24));
        int monthLeft = limits.invitesPerUserPer30Days() - repository.countInvitesSentBy(senderUserId, Duration.ofDays(30));
        int appLeft = limits.invitesAppWidePerDay() - repository.countInvitesSent(Duration.ofHours(24));

        int raw = Math.min(Math.min(sizeLeft, dayLeft), Math.min(monthLeft, appLeft));
        int remaining = Math.max(0, raw);
        String reason;
        if (raw == sizeLeft) {
            reason = "this competition is full (" + limits.maxMembers() + " members including pending invitations)";
        } else if (raw == dayLeft) {
            reason = "daily invite limit reached (" + limits.invitesPerUserPerDay() + " per 24 hours)";
        } else if (raw == monthLeft) {
            reason = "monthly invite limit reached (" + limits.invitesPerUserPer30Days() + " per 30 days)";
        } else {
            reason = "the app-wide daily invite limit has been reached, please try again tomorrow";
        }
        if (remaining <= 0 && appLeft <= 0) {
            log.error("App-wide invite cap reached (" + limits.invitesAppWidePerDay() + " per 24 hours). Check for abuse.");
        }
        return new InviteCapacity(remaining, reason);
    }

    /** One address cannot be invited over and over by different people. */
    public boolean recipientAllowed(String normalizedEmail) throws SQLException {
        if (!enabled) {
            return true;
        }
        return repository.countInvitesSentToEmail(normalizedEmail, Duration.ofDays(14)) < limits.invitesPerEmailPer14Days();
    }

    public void recordInviteSent(String senderUserId, long competitionId, String normalizedEmail) throws SQLException {
        if (enabled) {
            repository.logInviteSent(senderUserId, competitionId, normalizedEmail);
        }
    }

    /** Trim, remove links (so an invite cannot carry phishing), collapse whitespace and cap the length. */
    public String sanitizeInviteMessage(String message) {
        return sanitizeInviteMessage(message, limits.maxInviteMessageChars());
    }

    static String sanitizeInviteMessage(String message, int maxChars) {
        if (message == null) {
            return null;
        }
        String cleaned = URL.matcher(message).replaceAll("");
        cleaned = BARE_DOMAIN.matcher(cleaned).replaceAll("");
        cleaned = cleaned.replaceAll("[\\p{Cntrl}&&[^\\n]]", " ").replaceAll("[ \\t]+", " ").replaceAll("\\n{3,}", "\n\n").trim();
        if (cleaned.length() > maxChars) {
            cleaned = cleaned.substring(0, maxChars).trim();
        }
        return cleaned.isBlank() ? null : cleaned;
    }

    private void requireAccountOldEnough(Long ageSeconds) {
        if (ageSeconds != null && ageSeconds < Duration.ofHours(limits.minAccountAgeHours()).getSeconds()) {
            throw new LimitExceededException("New accounts can create competitions and send invitations "
                    + limits.minAccountAgeHours() + " hours after signing up.");
        }
    }
}
