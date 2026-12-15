package com.frankies.bootcamp.service;

import com.frankies.bootcamp.model.AuthenticatedUser;
import com.frankies.bootcamp.model.BootcampAthlete;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.jboss.logging.Logger;

import java.sql.SQLException;
import java.util.List;

/**
 * "Delete my account": removes everything stored about the signed-in person, then revokes our access to their Strava.
 * The order matters: the stored data is what the privacy policy promises to remove, so it goes first and must succeed;
 * revoking Strava access is best effort afterwards (the person can always do it themselves in Strava settings).
 */
@ApplicationScoped
public class AccountDeletionService {
    private static final Logger log = Logger.getLogger(AccountDeletionService.class);

    /** What the person must type to confirm. */
    public static final String CONFIRMATION_WORD = "DELETE";

    interface Repository {
        List<String> competitionsBlockingAccountDeletion(String athleteId) throws SQLException;

        void deleteAccountData(String athleteId, String userId, String email) throws SQLException;
    }

    interface Strava {
        /** A token that works right now, or null if one cannot be had. */
        String freshAccessToken(BootcampAthlete athlete);

        boolean deauthorize(String accessToken);
    }

    /** What happened, so the page can say the right thing. */
    public record Result(boolean stravaAccessRevoked) {
    }

    private Repository repository;
    private Strava strava;

    @Inject
    public AccountDeletionService(DBService dbService, StravaService stravaService) {
        this.repository = new Repository() {
            @Override
            public List<String> competitionsBlockingAccountDeletion(String athleteId) throws SQLException {
                return dbService.competitionsBlockingAccountDeletion(athleteId);
            }

            @Override
            public void deleteAccountData(String athleteId, String userId, String email) throws SQLException {
                dbService.deleteAccountData(athleteId, userId, email);
            }
        };
        this.strava = new Strava() {
            @Override
            public String freshAccessToken(BootcampAthlete athlete) {
                try {
                    BootcampAthlete refreshed = stravaService.refreshToken(athlete);
                    return refreshed == null ? null : refreshed.getAccessToken();
                } catch (Exception e) {
                    log.warn("Could not get a fresh Strava token before deleting an account: " + e.getMessage());
                    return athlete.getAccessToken();
                }
            }

            @Override
            public boolean deauthorize(String accessToken) {
                return stravaService.deauthorize(accessToken);
            }
        };
    }

    protected AccountDeletionService() {
    }

    AccountDeletionService(Repository repository, Strava strava) {
        this.repository = repository;
        this.strava = strava;
    }

    /** Competitions that stop this account being deleted yet (empty when it can go). */
    public List<String> blockers(BootcampAthlete athlete) throws SQLException {
        requireAthlete(athlete);
        return repository.competitionsBlockingAccountDeletion(athlete.getId());
    }

    /**
     * @throws IllegalArgumentException the confirmation word was not typed
     * @throws IllegalStateException    the person still runs a competition others are in (the message names them)
     */
    public Result deleteAccount(AuthenticatedUser user, BootcampAthlete athlete, String confirmation) throws SQLException {
        requireAthlete(athlete);
        if (confirmation == null || !CONFIRMATION_WORD.equalsIgnoreCase(confirmation.trim())) {
            throw new IllegalArgumentException("Type " + CONFIRMATION_WORD + " to confirm.");
        }
        List<String> blockers = repository.competitionsBlockingAccountDeletion(athlete.getId());
        if (!blockers.isEmpty()) {
            throw new IllegalStateException("You are the only admin of: " + String.join(", ", blockers)
                    + ". End the competition or make someone else an admin first.");
        }

        // Get a working token while the person still exists in our database; the data goes next, then Strava is told.
        String accessToken = strava.freshAccessToken(athlete);
        repository.deleteAccountData(athlete.getId(), user == null ? null : user.getUserId(), user == null ? null : user.getEmail());
        log.info("Account deleted for athlete " + athlete.getId());

        boolean revoked = strava.deauthorize(accessToken);
        if (!revoked) {
            log.warn("Strava access was not revoked for deleted athlete " + athlete.getId() + "; the person was told to remove it in Strava settings.");
        }
        return new Result(revoked);
    }

    private static void requireAthlete(BootcampAthlete athlete) {
        if (athlete == null || athlete.getId() == null || athlete.getId().isBlank() || athlete.getId().startsWith("local-")) {
            throw new IllegalStateException("There is no linked account to delete.");
        }
    }
}
