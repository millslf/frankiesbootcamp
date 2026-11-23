package com.frankies.bootcamp.service;

import com.frankies.bootcamp.constant.BootcampConstants;
import com.frankies.bootcamp.model.BootcampAthlete;
import com.frankies.bootcamp.model.CompetitionSetupView;
import com.frankies.bootcamp.model.CompetitionSummaryView;
import org.junit.jupiter.api.Test;

import java.sql.SQLException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CompetitionSetupServiceTest {

    private final RecordingAthleteRefresh athleteRefresh = new RecordingAthleteRefresh();

    @Test
    void loadViewReturnsSuggestedGoalAndJoinableCompetitions() throws Exception {
        FakeCompetitionDbService dbService = new FakeCompetitionDbService();
        dbService.joinableCompetitions.add(new CompetitionSummaryView(2L, "Autumn Challenge", "Australia/Sydney", BootcampConstants.START_TIMESTAMP, null, "active"));

        CompetitionSetupService service = new CompetitionSetupService(dbService, athleteRefresh);
        CompetitionSetupView view = service.loadView(athlete("athlete-1", 22.5));

        assertEquals("athlete-1", view.getAthleteId());
        assertEquals("athlete-1", dbService.listJoinableCompetitionsAthleteId);
        assertEquals(22.5, view.getSuggestedStartingGoal(), 0.0001);
        assertEquals(1, view.getActiveCompetitions().size());
    }

    @Test
    void createCompetitionAndJoinDelegatesValidatedValues() throws Exception {
        FakeCompetitionDbService dbService = new FakeCompetitionDbService();
        CompetitionSetupService service = new CompetitionSetupService(dbService, athleteRefresh);

        BootcampAthlete athlete = athlete("athlete-1", 18.0);

        long competitionId = service.createCompetitionAndJoin(athlete, "Winter Bootcamp", "Australia/Sydney", "2026-07-01", "2026-09-30", "25");

        assertEquals("Winter Bootcamp", dbService.createdCompetitionName);
        assertEquals("Australia/Sydney", dbService.createdCompetitionTimezone);
        assertEquals("athlete-1", dbService.createdCompetitionAthleteId);
        assertEquals(25.0, dbService.createdCompetitionGoal, 0.0001);
        assertEquals(9L, competitionId);
        assertEquals(LocalDate.parse("2026-09-30").atStartOfDay(ZoneId.of("Australia/Sydney")).toEpochSecond(), dbService.createdCompetitionEndTimestamp);
        assertEquals(athlete, athleteRefresh.lastAthlete);
        assertEquals(1, athleteRefresh.refreshCalls);
        long expectedStart = LocalDate.parse("2026-07-01").atStartOfDay(ZoneId.of("Australia/Sydney")).toEpochSecond();
        assertEquals(expectedStart, dbService.createdCompetitionStartTimestamp);
    }

    @Test
    void joinCompetitionUsesFallbackGoalWhenBlank() throws Exception {
        FakeCompetitionDbService dbService = new FakeCompetitionDbService();
        CompetitionSetupService service = new CompetitionSetupService(dbService, athleteRefresh);

        BootcampAthlete athlete = athlete("athlete-1", 19.0);

        service.joinCompetition(athlete, "3", " ");

        assertEquals(3L, dbService.joinCompetitionId);
        assertEquals("athlete-1", dbService.joinAthleteId);
        assertEquals(19.0, dbService.joinGoal, 0.0001);
        assertEquals(athlete, athleteRefresh.lastAthlete);
        assertEquals(1, athleteRefresh.refreshCalls);
    }

    @Test
    void createCompetitionRejectsBlankName() throws Exception {
        CompetitionSetupService service = new CompetitionSetupService(new FakeCompetitionDbService(), athleteRefresh);

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> service.createCompetitionAndJoin(athlete("athlete-1", 20.0), "   ", "Australia/Sydney", "2026-07-01", null, "20"));

        assertTrue(error.getMessage().contains("Competition name"));
    }

    @Test
    void createCompetitionRejectsEndDateBeforeStartDate() {
        CompetitionSetupService service = new CompetitionSetupService(new FakeCompetitionDbService(), athleteRefresh);

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> service.createCompetitionAndJoin(athlete("athlete-1", 20.0), "Spring", "Australia/Sydney", "2026-07-10", "2026-07-01", "20"));

        assertTrue(error.getMessage().contains("End date"));
    }

    @Test
    void createCompetitionAndJoinDoesNotTouchRepositoryTwice() throws Exception {
        FakeCompetitionDbService dbService = new FakeCompetitionDbService();
        CompetitionSetupService service = new CompetitionSetupService(dbService, athleteRefresh);

        service.createCompetitionAndJoin(athlete("athlete-1", 18.0), "Winter Bootcamp", "Australia/Sydney", "2026-07-01", null, "25");

        assertEquals(1, athleteRefresh.refreshCalls);
        assertEquals(1, dbService.createCompetitionWithAdminCount);
    }

    @Test
    void aCompetitionCanNarrowWhichSportsCount() throws Exception {
        FakeCompetitionDbService dbService = new FakeCompetitionDbService();
        CompetitionSetupService service = new CompetitionSetupService(dbService, athleteRefresh);

        service.createCompetitionAndJoin(athlete("athlete-1", 18.0), "Run club", "Australia/Sydney", "2026-07-01", null, "25", java.util.List.of("Walk", "Run"));
        assertEquals("Run|Walk", dbService.createdEligibleSports);

        service.createCompetitionAndJoin(athlete("athlete-1", 18.0), "Everything", "Australia/Sydney", "2026-07-01", null, "25", java.util.List.of());
        assertNull(dbService.createdEligibleSports, "nothing ticked means all sports");

        service.createCompetitionAndJoin(athlete("athlete-1", 18.0), "Old way", "Australia/Sydney", "2026-07-01", null, "25");
        assertNull(dbService.createdEligibleSports);
    }

    @Test
    void anUnknownSportIsRejectedBeforeAnythingIsCreated() {
        FakeCompetitionDbService dbService = new FakeCompetitionDbService();
        CompetitionSetupService service = new CompetitionSetupService(dbService, athleteRefresh);

        assertThrows(IllegalArgumentException.class, () -> service.createCompetitionAndJoin(
                athlete("athlete-1", 18.0), "Bad", "Australia/Sydney", "2026-07-01", null, "25", java.util.List.of("Quidditch")));
        assertEquals(0, dbService.createCompetitionWithAdminCount);
    }

    @Test
    void competitionNamesCannotCarryMarkupOrBeHuge() {
        FakeCompetitionDbService dbService = new FakeCompetitionDbService();
        CompetitionSetupService service = new CompetitionSetupService(dbService, athleteRefresh);

        for (String bad : new String[]{"<script>alert(1)</script>", "Nice <b>name</b>", "a>b", "line\nbreak", "tab\there"}) {
            assertThrows(IllegalArgumentException.class, () -> service.createCompetitionAndJoin(
                    athlete("athlete-1", 18.0), bad, "Australia/Sydney", "2026-07-01", null, "25"), bad);
        }
        String tooLong = "x".repeat(CompetitionSetupService.MAX_COMPETITION_NAME_LENGTH + 1);
        assertThrows(IllegalArgumentException.class, () -> service.createCompetitionAndJoin(
                athlete("athlete-1", 18.0), tooLong, "Australia/Sydney", "2026-07-01", null, "25"));
        assertEquals(0, dbService.createCompetitionWithAdminCount, "nothing is created for a refused name");
    }

    @Test
    void ordinaryNamesWithApostrophesAmpersandsAndAccentsAreFine() throws Exception {
        FakeCompetitionDbService dbService = new FakeCompetitionDbService();
        CompetitionSetupService service = new CompetitionSetupService(dbService, athleteRefresh);

        service.createCompetitionAndJoin(athlete("athlete-1", 18.0), "Fran's Bootcamp & Friends 2026 (Wêreld)", "Australia/Sydney", "2026-07-01", null, "25");
        service.createCompetitionAndJoin(athlete("athlete-1", 18.0), "x".repeat(CompetitionSetupService.MAX_COMPETITION_NAME_LENGTH), "Australia/Sydney", "2026-07-01", null, "25");

        assertEquals(2, dbService.createCompetitionWithAdminCount);
    }

    private static final long JULY_FIRST = java.time.LocalDate.parse("2026-07-01").atStartOfDay(java.time.ZoneId.of("Australia/Sydney")).toEpochSecond();

    private static CompetitionSetupService editingService(FakeCompetitionDbService db, java.util.concurrent.atomic.AtomicInteger refreshes, String today) {
        CompetitionSetupService service = new CompetitionSetupService(db, a -> refreshes.incrementAndGet());
        service.setClock(java.time.Clock.fixed(java.time.LocalDate.parse(today).atStartOfDay(java.time.ZoneId.of("Australia/Sydney")).toInstant(), java.time.ZoneId.of("UTC")));
        db.editable = new DBService.CompetitionEditDetails(9L, "Old name", "Australia/Sydney", JULY_FIRST, null, null, 20.0);
        return service;
    }

    @Test
    void beforeTheStartAnAdminCanChangeEverything() throws Exception {
        FakeCompetitionDbService db = new FakeCompetitionDbService();
        java.util.concurrent.atomic.AtomicInteger refreshes = new java.util.concurrent.atomic.AtomicInteger();
        CompetitionSetupService service = editingService(db, refreshes, "2026-06-01");

        service.updateCompetition(athlete("athlete-1", 18.0), 9L, "  New name ", "Australia/Perth", "2026-08-03", "2026-12-14", "30",
                java.util.List.of("Run", "Walk"));

        assertEquals(1, db.updates.size());
        Object[] u = db.updates.get(0);
        assertEquals("New name", u[1]);
        assertEquals("Australia/Perth", u[2]);
        assertEquals(java.time.LocalDate.parse("2026-08-03").atStartOfDay(java.time.ZoneId.of("Australia/Perth")).toEpochSecond(), u[3]);
        assertEquals(java.time.LocalDate.parse("2026-12-14").atStartOfDay(java.time.ZoneId.of("Australia/Perth")).toEpochSecond(), u[4]);
        assertEquals("Run|Walk", u[5]);
        assertEquals(30.0, (Double) u[6], 0.0001);
        assertEquals(0, refreshes.get(), "nothing has started, so there is nothing to rebuild");
    }

    @Test
    void afterTheStartOnlyTheNameCanChange() throws Exception {
        FakeCompetitionDbService db = new FakeCompetitionDbService();
        java.util.concurrent.atomic.AtomicInteger refreshes = new java.util.concurrent.atomic.AtomicInteger();
        CompetitionSetupService service = editingService(db, refreshes, "2026-07-02");

        service.updateCompetition(athlete("athlete-1", 18.0), 9L, "Renamed", "Australia/Perth", "2026-01-01", "2026-12-14", "99", java.util.List.of("Run"));

        Object[] u = db.updates.get(0);
        assertEquals("Renamed", u[1]);
        assertEquals("Australia/Sydney", u[2], "timezone is kept");
        assertEquals(JULY_FIRST, u[3], "start date is kept");
        assertNull(u[4], "end date is kept");
        assertNull(u[5], "sports are kept");
        assertEquals(20.0, (Double) u[6], 0.0001, "goal is kept");
        assertEquals(0, refreshes.get());
    }

    @Test
    void movingTheStartIntoThePastRebuildsTheScores() throws Exception {
        FakeCompetitionDbService db = new FakeCompetitionDbService();
        java.util.concurrent.atomic.AtomicInteger refreshes = new java.util.concurrent.atomic.AtomicInteger();
        CompetitionSetupService service = editingService(db, refreshes, "2026-06-01");

        service.updateCompetition(athlete("athlete-1", 18.0), 9L, "Old name", "Australia/Sydney", "2026-05-01", null, "20", null);

        assertEquals(1, refreshes.get());
    }

    @Test
    void onlyAnAdminOfARunningCompetitionCanEditIt() {
        FakeCompetitionDbService db = new FakeCompetitionDbService();
        CompetitionSetupService service = editingService(db, new java.util.concurrent.atomic.AtomicInteger(), "2026-06-01");
        db.editable = null;
        assertThrows(IllegalStateException.class, () -> service.updateCompetition(athlete("athlete-2", 18.0), 9L, "Name", null, "2026-08-01", null, "20", null));
        assertTrue(db.updates.isEmpty());
    }

    @Test
    void editingStillRefusesMarkupInTheName() {
        FakeCompetitionDbService db = new FakeCompetitionDbService();
        CompetitionSetupService service = editingService(db, new java.util.concurrent.atomic.AtomicInteger(), "2026-07-02");
        assertThrows(IllegalArgumentException.class, () -> service.updateCompetition(athlete("athlete-1", 18.0), 9L, "<script>x</script>", null, null, null, null, null));
        assertTrue(db.updates.isEmpty());
    }

    private static BootcampAthlete athlete(String athleteId, Double goal) {
        BootcampAthlete athlete = new BootcampAthlete();
        athlete.setId(athleteId);
        athlete.setFirstname("Casey");
        athlete.setLastname("Runner");
        athlete.setEmail("casey@example.com");
        athlete.setGoal(goal);
        return athlete;
    }

    private static final class FakeCompetitionDbService implements CompetitionSetupService.CompetitionRepository {
        private final List<CompetitionSummaryView> joinableCompetitions = new ArrayList<>();
        private String listJoinableCompetitionsAthleteId;
        private String createdCompetitionName;
        private String createdCompetitionTimezone;
        private long createdCompetitionStartTimestamp;
        private Long createdCompetitionEndTimestamp;
        private String createdCompetitionAthleteId;
        private double createdCompetitionGoal;
        private long joinCompetitionId;
        private String joinAthleteId;
        private double joinGoal;
        private int createCompetitionWithAdminCount;

        @Override
        public List<CompetitionSummaryView> listJoinableCompetitions(String athleteId) {
            this.listJoinableCompetitionsAthleteId = athleteId;
            return joinableCompetitions;
        }

        private String createdEligibleSports = "(not called)";

        @Override
        public long createCompetitionWithAdmin(String name, String timezone, long startTimestamp, Long endTimestamp, String athleteId, double startingGoal, String eligibleSports) {
            long id = createCompetitionWithAdmin(name, timezone, startTimestamp, endTimestamp, athleteId, startingGoal);
            this.createdEligibleSports = eligibleSports;
            return id;
        }

        @Override
        public long createCompetitionWithAdmin(String name, String timezone, long startTimestamp, Long endTimestamp, String athleteId, double startingGoal) {
            this.createCompetitionWithAdminCount++;
            this.createdCompetitionName = name;
            this.createdCompetitionTimezone = timezone;
            this.createdCompetitionStartTimestamp = startTimestamp;
            this.createdCompetitionEndTimestamp = endTimestamp;
            this.createdCompetitionAthleteId = athleteId;
            this.createdCompetitionGoal = startingGoal;
            return 9L;
        }

        private DBService.CompetitionEditDetails editable;
        private final List<Object[]> updates = new ArrayList<>();

        @Override
        public DBService.CompetitionEditDetails findCompetitionForAdmin(long competitionId, String athleteId) {
            return editable;
        }

        @Override
        public void updateCompetitionDetails(long competitionId, String adminAthleteId, String name, String timezone, long startTimestamp,
                                             Long endTimestamp, String eligibleSports, double adminStartingGoal) {
            updates.add(new Object[]{competitionId, name, timezone, startTimestamp, endTimestamp, eligibleSports, adminStartingGoal});
        }

        @Override
        public void joinCompetition(long competitionId, String athleteId, double startingGoal) {
            this.joinCompetitionId = competitionId;
            this.joinAthleteId = athleteId;
            this.joinGoal = startingGoal;
        }
    }

    private static final class RecordingAthleteRefresh implements CompetitionSetupService.AthleteRefresh {
        private BootcampAthlete lastAthlete;
        private int refreshCalls;

        @Override
        public void refresh(BootcampAthlete athlete) {
            this.lastAthlete = athlete;
            this.refreshCalls++;
        }
    }
}
