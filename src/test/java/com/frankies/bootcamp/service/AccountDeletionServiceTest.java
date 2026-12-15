package com.frankies.bootcamp.service;

import com.frankies.bootcamp.model.AuthenticatedUser;
import com.frankies.bootcamp.model.BootcampAthlete;
import org.junit.jupiter.api.Test;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AccountDeletionServiceTest {
    private final List<String> events = new ArrayList<>();
    private List<String> blockers = List.of();
    private boolean stravaAccepts = true;

    private AccountDeletionService service() {
        return new AccountDeletionService(new AccountDeletionService.Repository() {
            @Override
            public List<String> competitionsBlockingAccountDeletion(String athleteId) {
                return blockers;
            }

            @Override
            public void deleteAccountData(String athleteId, String userId, String email) {
                events.add("delete data " + athleteId + "/" + userId + "/" + email);
            }
        }, new AccountDeletionService.Strava() {
            @Override
            public String freshAccessToken(BootcampAthlete athlete) {
                events.add("fresh token");
                return "token-123";
            }

            @Override
            public boolean deauthorize(String accessToken) {
                events.add("deauthorize " + accessToken);
                return stravaAccepts;
            }
        });
    }

    private static BootcampAthlete athlete(String id) {
        BootcampAthlete athlete = new BootcampAthlete();
        athlete.setId(id);
        return athlete;
    }

    private static AuthenticatedUser user() {
        AuthenticatedUser user = new AuthenticatedUser();
        user.setUserId("user-1");
        user.setEmail("sam@example.com");
        return user;
    }

    @Test
    void deletesTheDataThenRevokesStravaAndFetchesTheTokenFirst() throws SQLException {
        AccountDeletionService.Result result = service().deleteAccount(user(), athlete("777"), "DELETE");

        assertTrue(result.stravaAccessRevoked());
        assertEquals(List.of("fresh token", "delete data 777/user-1/sam@example.com", "deauthorize token-123"), events,
                "the token is fetched while the person still exists, data goes before Strava is told");
    }

    @Test
    void theConfirmationWordIsNotCaseSensitiveAndIgnoresSpaces() throws SQLException {
        service().deleteAccount(user(), athlete("777"), "  delete ");
        assertTrue(events.stream().anyMatch(e -> e.startsWith("delete data")));
    }

    @Test
    void withoutTheConfirmationWordNothingIsDeleted() {
        for (String attempt : new String[]{null, "", "yes", "DELET", "delete my account"}) {
            assertThrows(IllegalArgumentException.class, () -> service().deleteAccount(user(), athlete("777"), attempt));
        }
        assertTrue(events.isEmpty(), "nothing was touched: " + events);
    }

    @Test
    void theOnlyAdminOfACompetitionWithOtherPeopleCannotDeleteYet() {
        blockers = List.of("Summer Sprint", "Office Cup");

        IllegalStateException refused = assertThrows(IllegalStateException.class, () -> service().deleteAccount(user(), athlete("777"), "DELETE"));

        assertTrue(refused.getMessage().contains("Summer Sprint") && refused.getMessage().contains("Office Cup"), refused.getMessage());
        assertTrue(events.isEmpty(), "nothing was touched: " + events);
    }

    @Test
    void ifStravaRefusesTheDataIsStillDeletedAndThePersonIsToldToRevokeItThemselves() throws SQLException {
        stravaAccepts = false;

        AccountDeletionService.Result result = service().deleteAccount(user(), athlete("777"), "DELETE");

        assertFalse(result.stravaAccessRevoked());
        assertTrue(events.stream().anyMatch(e -> e.startsWith("delete data")), "the data is gone regardless");
    }

    @Test
    void anAccountWithNoLinkedAthleteHasNothingToDelete() {
        for (String id : new String[]{null, "", "  ", "local-1"}) {
            assertThrows(IllegalStateException.class, () -> service().deleteAccount(user(), athlete(id), "DELETE"));
        }
        assertThrows(IllegalStateException.class, () -> service().deleteAccount(user(), null, "DELETE"));
        assertTrue(events.isEmpty());
    }

    @Test
    void blockersAreListedForThePage() throws SQLException {
        blockers = List.of("Summer Sprint");
        assertEquals(List.of("Summer Sprint"), service().blockers(athlete("777")));
    }
}
