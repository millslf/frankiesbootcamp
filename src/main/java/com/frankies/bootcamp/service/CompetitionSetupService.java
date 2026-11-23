package com.frankies.bootcamp.service;

import com.frankies.bootcamp.constant.BootcampConstants;
import com.frankies.bootcamp.model.BootcampAthlete;
import com.frankies.bootcamp.model.CompetitionSetupView;
import com.frankies.bootcamp.model.CompetitionSummaryView;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.wildfly.security.credential.store.CredentialStoreException;

import java.io.IOException;
import java.security.NoSuchAlgorithmException;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

@ApplicationScoped
public class CompetitionSetupService {
    private static final ZoneId DEFAULT_ZONE = ZoneId.of("Australia/Sydney");
    static final int MAX_COMPETITION_NAME_LENGTH = 80;

    interface CompetitionRepository {
        List<CompetitionSummaryView> listJoinableCompetitions(String athleteId) throws SQLException;

        long createCompetitionWithAdmin(String name, String timezone, long startTimestamp, Long endTimestamp, String athleteId, double startingGoal) throws SQLException;

        /** Same, narrowing which sports count (null = all sports). Implementations that do not store sports ignore it. */
        default long createCompetitionWithAdmin(String name, String timezone, long startTimestamp, Long endTimestamp, String athleteId, double startingGoal, String eligibleSports) throws SQLException {
            return createCompetitionWithAdmin(name, timezone, startTimestamp, endTimestamp, athleteId, startingGoal);
        }

        void joinCompetition(long competitionId, String athleteId, double startingGoal) throws SQLException;

        /** The competition if the athlete is an active admin of it and it has not ended; otherwise null. */
        default DBService.CompetitionEditDetails findCompetitionForAdmin(long competitionId, String athleteId) throws SQLException {
            return null;
        }

        default void updateCompetitionDetails(long competitionId, String adminAthleteId, String name, String timezone, long startTimestamp,
                                              Long endTimestamp, String eligibleSports, double adminStartingGoal) throws SQLException {
            throw new UnsupportedOperationException();
        }
    }

    private CompetitionRepository competitionRepository;
    private AthleteRefresh athleteRefresh;
    private AiMessageService aiMessageService;
    private CompetitionLimitService limits = CompetitionLimitService.disabled();

    @FunctionalInterface
    interface AthleteRefresh {
        void refresh(BootcampAthlete athlete) throws SQLException, CredentialStoreException, NoSuchAlgorithmException, IOException;
    }

    @Inject
    public CompetitionSetupService(DBService dbService, ActivityProcessFacade activityProcessFacade, CompetitionLimitService limits) {
        this.limits = limits;
        this.competitionRepository = new CompetitionRepository() {
            @Override
            public List<CompetitionSummaryView> listJoinableCompetitions(String athleteId) throws SQLException {
                return dbService.listJoinableCompetitions(athleteId);
            }

            @Override
            public long createCompetitionWithAdmin(String name, String timezone, long startTimestamp, Long endTimestamp, String athleteId, double startingGoal) throws SQLException {
                return dbService.createCompetitionWithAdmin(name, timezone, startTimestamp, endTimestamp, athleteId, startingGoal);
            }

            @Override
            public long createCompetitionWithAdmin(String name, String timezone, long startTimestamp, Long endTimestamp, String athleteId, double startingGoal, String eligibleSports) throws SQLException {
                return dbService.createCompetitionWithAdmin(name, timezone, startTimestamp, endTimestamp, athleteId, startingGoal, eligibleSports);
            }

            @Override
            public void joinCompetition(long competitionId, String athleteId, double startingGoal) throws SQLException {
                dbService.joinCompetition(competitionId, athleteId, startingGoal);
            }

            @Override
            public DBService.CompetitionEditDetails findCompetitionForAdmin(long competitionId, String athleteId) throws SQLException {
                return dbService.findCompetitionForAdmin(competitionId, athleteId);
            }

            @Override
            public void updateCompetitionDetails(long competitionId, String adminAthleteId, String name, String timezone, long startTimestamp,
                                                 Long endTimestamp, String eligibleSports, double adminStartingGoal) throws SQLException {
                dbService.updateCompetitionDetails(competitionId, adminAthleteId, name, timezone, startTimestamp, endTimestamp, eligibleSports, adminStartingGoal);
            }
        };
        this.athleteRefresh = activityProcessFacade::prepareAthleteSummary;
        this.aiMessageService = new AiMessageService();
    }

    protected CompetitionSetupService() {
    }

    CompetitionSetupService(CompetitionRepository competitionRepository, AthleteRefresh athleteRefresh) {
        this.competitionRepository = competitionRepository;
        this.athleteRefresh = athleteRefresh;
    }

    public CompetitionSetupView loadView(BootcampAthlete athlete) throws SQLException {
        return new CompetitionSetupView(
                athlete.getId(),
                buildDisplayName(athlete),
                athlete.getGoal(),
                competitionRepository.listJoinableCompetitions(athlete.getId())
        );
    }

    public String generateCompetitionName() {
        return aiMessageService == null ? "Bright Sprint" : aiMessageService.generateCompetitionName();
    }

    public long createCompetitionAndJoin(BootcampAthlete athlete,
                                         String competitionName,
                                         String timezone,
                                         String startDate,
                                         String endDate,
                                         String startingGoal) throws SQLException, CredentialStoreException, NoSuchAlgorithmException, IOException {
        return createCompetitionAndJoin(athlete, competitionName, timezone, startDate, endDate, startingGoal, null);
    }

    /** @param eligibleSports the sports that count (names as scored, see EligibleSports); null, empty or all of them means all sports */
    public long createCompetitionAndJoin(BootcampAthlete athlete,
                                         String competitionName,
                                         String timezone,
                                         String startDate,
                                         String endDate,
                                         String startingGoal,
                                         java.util.List<String> eligibleSports) throws SQLException, CredentialStoreException, NoSuchAlgorithmException, IOException {
        String trimmedName = validatedName(competitionName);

        String resolvedTimezone = trimToNull(timezone);
        if (resolvedTimezone == null) {
            resolvedTimezone = DEFAULT_ZONE.getId();
        }

        long startTimestamp = parseStartDate(startDate, resolvedTimezone);
        Long endTimestamp = parseEndDate(endDate, resolvedTimezone, startTimestamp);
        String storedSports = com.frankies.bootcamp.sport.EligibleSports.toStored(eligibleSports);
        double goal = parseStartingGoal(startingGoal, athlete.getGoal());

        // Limits count permanent logs, so deleting a competition later never frees a slot inside the 30-day window.
        limits.checkCanCreateCompetition(athlete.getId());
        long competitionId = competitionRepository.createCompetitionWithAdmin(trimmedName, resolvedTimezone, startTimestamp, endTimestamp, athlete.getId(), goal, storedSports);
        limits.recordCompetitionCreated(athlete.getId(), competitionId);
        athleteRefresh.refresh(athlete);
        return competitionId;
    }

    public void joinCompetition(BootcampAthlete athlete,
                                String competitionId,
                                String startingGoal) throws SQLException, CredentialStoreException, NoSuchAlgorithmException, IOException {
        long parsedCompetitionId;
        try {
            parsedCompetitionId = Long.parseLong(competitionId);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Competition selection is required.");
        }

        double goal = parseStartingGoal(startingGoal, athlete.getGoal());
        limits.checkCanJoin(parsedCompetitionId);
        competitionRepository.joinCompetition(parsedCompetitionId, athlete.getId(), goal);
        athleteRefresh.refresh(athlete);
    }

    private String validatedName(String competitionName) {
        String trimmedName = trimToNull(competitionName);
        if (trimmedName == null) {
            throw new IllegalArgumentException("Competition name is required.");
        }
        if (trimmedName.length() > MAX_COMPETITION_NAME_LENGTH) {
            throw new IllegalArgumentException("Competition name is too long (at most " + MAX_COMPETITION_NAME_LENGTH + " characters).");
        }
        if (trimmedName.matches("(?s).*[<>\\p{Cntrl}].*")) {
            throw new IllegalArgumentException("Competition name cannot contain < or > or control characters.");
        }
        return trimmedName;
    }

    private java.time.Clock clock = java.time.Clock.systemUTC();

    void setClock(java.time.Clock clock) {
        this.clock = clock;
    }

    /** The competition to edit, if the athlete is an active admin of it; otherwise an IllegalStateException. */
    public DBService.CompetitionEditDetails loadForEdit(BootcampAthlete athlete, long competitionId) throws SQLException {
        DBService.CompetitionEditDetails details = competitionRepository.findCompetitionForAdmin(competitionId, athlete.getId());
        if (details == null) {
            throw new IllegalStateException("Only an admin can edit a competition that is still running.");
        }
        return details;
    }

    public boolean hasStarted(DBService.CompetitionEditDetails details) {
        return clock.instant().getEpochSecond() >= details.startTimestamp();
    }

    /**
     * Until the start date an admin can change everything (name, timezone, dates, sports, their own weekly goal): nobody has any
     * scores yet. From the start date only the name can change, because dates and sports would change everyone's scores.
     */
    public void updateCompetition(BootcampAthlete athlete,
                                  long competitionId,
                                  String competitionName,
                                  String timezone,
                                  String startDate,
                                  String endDate,
                                  String startingGoal,
                                  java.util.List<String> eligibleSports) throws SQLException, CredentialStoreException, NoSuchAlgorithmException, IOException {
        DBService.CompetitionEditDetails details = loadForEdit(athlete, competitionId);
        String name = validatedName(competitionName);
        if (hasStarted(details)) {
            competitionRepository.updateCompetitionDetails(competitionId, athlete.getId(), name, details.timezone(), details.startTimestamp(),
                    details.endTimestamp(), details.eligibleSports(), details.adminStartingGoal());
            return;
        }
        String resolvedTimezone = trimToNull(timezone);
        if (resolvedTimezone == null) {
            resolvedTimezone = details.timezone();
        }
        long newStart = parseStartDate(startDate, resolvedTimezone);
        Long newEnd = parseEndDate(endDate, resolvedTimezone, newStart);
        String storedSports = com.frankies.bootcamp.sport.EligibleSports.toStored(eligibleSports);
        double goal = parseStartingGoal(startingGoal, details.adminStartingGoal());
        competitionRepository.updateCompetitionDetails(competitionId, athlete.getId(), name, resolvedTimezone, newStart, newEnd, storedSports, goal);
        if (clock.instant().getEpochSecond() >= newStart) {
            athleteRefresh.refresh(athlete);     // the new start date is already here, so scores now exist to rebuild
        }
    }

    private long parseStartDate(String startDate, String timezone) {
        String trimmed = trimToNull(startDate);
        if (trimmed == null) {
            return BootcampConstants.START_TIMESTAMP;
        }
        LocalDate localDate = LocalDate.parse(trimmed);
        return localDate.atStartOfDay(ZoneId.of(timezone)).toEpochSecond();
    }

    private Long parseEndDate(String endDate, String timezone, long startTimestamp) {
        String trimmed = trimToNull(endDate);
        if (trimmed == null) {
            return null;
        }

        long endTimestamp = LocalDate.parse(trimmed).atStartOfDay(ZoneId.of(timezone)).toEpochSecond();
        if (endTimestamp < startTimestamp) {
            throw new IllegalArgumentException("End date must be on or after the start date.");
        }
        return endTimestamp;
    }

    private double parseStartingGoal(String startingGoal, Double fallbackGoal) {
        String trimmed = trimToNull(startingGoal);
        if (trimmed == null) {
            return fallbackGoal == null ? 0.0 : fallbackGoal;
        }

        double value = Double.parseDouble(trimmed);
        if (value < 0.0) {
            throw new IllegalArgumentException("Starting goal must be zero or greater.");
        }
        return value;
    }

    private String buildDisplayName(BootcampAthlete athlete) {
        String first = athlete.getFirstname() == null ? "" : athlete.getFirstname().trim();
        String last = athlete.getLastname() == null ? "" : athlete.getLastname().trim();
        String combined = (first + " " + last).trim();
        if (!combined.isEmpty()) {
            return combined;
        }
        return athlete.getEmail() == null ? "Athlete" : athlete.getEmail();
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
