package com.frankies.bootcamp.testmode;

import jakarta.annotation.PostConstruct;
import jakarta.enterprise.context.ApplicationScoped;

import javax.naming.InitialContext;
import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Storage for the fake Strava: fake athletes and their fake activities. The tables only exist in test mode
 * (they are created on first use, and only when {@link TestMode#enabled()}).
 */
@ApplicationScoped
public class TestStravaStore {
    public static final long FIRST_FAKE_ATHLETE_ID = 9_000_001L;
    public static final int DEFAULT_HISTORY_WEEKS = 12;

    public record FakeAthlete(long id, String firstname, String lastname, String sex, String city, String state, String country) {
        public String displayName() {
            return firstname + " " + lastname;
        }
    }

    public record FakeActivity(long id, long athleteId, String name, String type, String sportType,
                               double distanceMeters, int movingSeconds, int elapsedSeconds, long startEpoch,
                               boolean isPrivate, boolean deleted) {
    }

    private DataSource ds;

    @PostConstruct
    void init() {
        if (!TestMode.enabled()) {
            return;
        }
        try {
            ds = (DataSource) new InitialContext().lookup("java:jboss/strava");
            ensureTables();
        } catch (Exception e) {
            throw new IllegalStateException("Unable to prepare the fake Strava tables", e);
        }
    }

    private void ensureTables() throws SQLException {
        try (Connection connection = ds.getConnection(); Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE IF NOT EXISTS test_strava_athlete (" +
                    "id BIGINT NOT NULL PRIMARY KEY, " +
                    "firstname VARCHAR(100) NOT NULL, " +
                    "lastname VARCHAR(100) NOT NULL, " +
                    "sex CHAR(1) NOT NULL DEFAULT 'M', " +
                    "city VARCHAR(100) NULL, state VARCHAR(100) NULL, country VARCHAR(100) NULL" +
                    ")");
            statement.execute("CREATE TABLE IF NOT EXISTS test_strava_activity (" +
                    "id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, " +
                    "athlete_id BIGINT NOT NULL, " +
                    "name VARCHAR(255) NOT NULL, " +
                    "type VARCHAR(50) NOT NULL, " +
                    "sport_type VARCHAR(50) NOT NULL, " +
                    "distance_m DOUBLE NOT NULL, " +
                    "moving_time_s INT NOT NULL, " +
                    "elapsed_time_s INT NOT NULL, " +
                    "start_epoch BIGINT NOT NULL, " +
                    "is_private BOOLEAN NOT NULL DEFAULT FALSE, " +
                    "deleted BOOLEAN NOT NULL DEFAULT FALSE, " +
                    "INDEX idx_test_strava_activity_athlete (athlete_id, start_epoch)" +
                    ") AUTO_INCREMENT = 7000000000");
        }
    }

    // ---- athletes

    public List<FakeAthlete> listAthletes() throws SQLException {
        List<FakeAthlete> athletes = new ArrayList<>();
        try (Connection c = ds.getConnection();
             PreparedStatement s = c.prepareStatement("SELECT id, firstname, lastname, sex, city, state, country FROM test_strava_athlete ORDER BY id");
             ResultSet rs = s.executeQuery()) {
            while (rs.next()) {
                athletes.add(readAthlete(rs));
            }
        }
        return athletes;
    }

    public FakeAthlete findAthlete(long id) throws SQLException {
        try (Connection c = ds.getConnection();
             PreparedStatement s = c.prepareStatement("SELECT id, firstname, lastname, sex, city, state, country FROM test_strava_athlete WHERE id = ?")) {
            s.setLong(1, id);
            try (ResultSet rs = s.executeQuery()) {
                return rs.next() ? readAthlete(rs) : null;
            }
        }
    }

    /** Creates a fake athlete (next free id) and gives them {@code weeks} weeks of generated history. */
    public FakeAthlete createAthleteWithHistory(String firstname, String lastname, String sex, int weeks) throws SQLException {
        long id = nextAthleteId();
        try (Connection c = ds.getConnection();
             PreparedStatement s = c.prepareStatement("INSERT INTO test_strava_athlete (id, firstname, lastname, sex, city, state, country) VALUES (?, ?, ?, ?, 'Sydney', 'NSW', 'Australia')")) {
            s.setLong(1, id);
            s.setString(2, firstname);
            s.setString(3, lastname);
            s.setString(4, sex);
            s.executeUpdate();
        }
        for (TestActivityGenerator.Spec spec : TestActivityGenerator.generate(id, Instant.now(), weeks)) {
            insertActivity(id, spec);
        }
        return findAthlete(id);
    }

    private long nextAthleteId() throws SQLException {
        try (Connection c = ds.getConnection();
             PreparedStatement s = c.prepareStatement("SELECT COALESCE(MAX(id), ?) + 1 FROM test_strava_athlete")) {
            s.setLong(1, FIRST_FAKE_ATHLETE_ID - 1);
            try (ResultSet rs = s.executeQuery()) {
                return rs.next() ? rs.getLong(1) : FIRST_FAKE_ATHLETE_ID;
            }
        }
    }

    /** Test logins are made to look at least this old, so the 24 hour new-account rule does not get in the way. */
    public void ageUserAccount(String userId, int days) throws SQLException {
        try (Connection c = ds.getConnection();
             PreparedStatement s = c.prepareStatement("UPDATE app_users SET created_at = NOW() - INTERVAL ? DAY WHERE id = ? AND created_at > NOW() - INTERVAL ? DAY")) {
            s.setInt(1, days);
            s.setString(2, userId);
            s.setInt(3, days);
            s.executeUpdate();
        }
    }

    // ---- activities

    public long insertActivity(long athleteId, TestActivityGenerator.Spec spec) throws SQLException {
        try (Connection c = ds.getConnection();
             PreparedStatement s = c.prepareStatement(
                     "INSERT INTO test_strava_activity (athlete_id, name, type, sport_type, distance_m, moving_time_s, elapsed_time_s, start_epoch) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                     Statement.RETURN_GENERATED_KEYS)) {
            s.setLong(1, athleteId);
            s.setString(2, spec.name());
            s.setString(3, spec.type());
            s.setString(4, spec.sportType());
            s.setDouble(5, spec.distanceMeters());
            s.setInt(6, spec.movingSeconds());
            s.setInt(7, spec.movingSeconds() + 120);
            s.setLong(8, spec.startEpoch());
            s.executeUpdate();
            try (ResultSet keys = s.getGeneratedKeys()) {
                return keys.next() ? keys.getLong(1) : -1;
            }
        }
    }

    /** What the real "list athlete activities" call returns: visible (non-private, non-deleted) activities in the window. */
    public List<FakeActivity> listActivities(long athleteId, long after, Long before, int perPage, int page) throws SQLException {
        List<FakeActivity> activities = new ArrayList<>();
        String sql = "SELECT id, athlete_id, name, type, sport_type, distance_m, moving_time_s, elapsed_time_s, start_epoch, is_private, deleted " +
                "FROM test_strava_activity WHERE athlete_id = ? AND deleted = FALSE AND is_private = FALSE AND start_epoch > ? " +
                (before == null ? "" : "AND start_epoch < ? ") + "ORDER BY start_epoch ASC LIMIT ? OFFSET ?";
        try (Connection c = ds.getConnection(); PreparedStatement s = c.prepareStatement(sql)) {
            int i = 1;
            s.setLong(i++, athleteId);
            s.setLong(i++, after);
            if (before != null) {
                s.setLong(i++, before);
            }
            s.setInt(i++, perPage);
            s.setInt(i, Math.max(0, (page - 1) * perPage));
            try (ResultSet rs = s.executeQuery()) {
                while (rs.next()) {
                    activities.add(readActivity(rs));
                }
            }
        }
        return activities;
    }

    public FakeActivity findActivity(long id) throws SQLException {
        try (Connection c = ds.getConnection();
             PreparedStatement s = c.prepareStatement("SELECT id, athlete_id, name, type, sport_type, distance_m, moving_time_s, elapsed_time_s, start_epoch, is_private, deleted FROM test_strava_activity WHERE id = ?")) {
            s.setLong(1, id);
            try (ResultSet rs = s.executeQuery()) {
                return rs.next() ? readActivity(rs) : null;
            }
        }
    }

    private static FakeAthlete readAthlete(ResultSet rs) throws SQLException {
        return new FakeAthlete(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5), rs.getString(6), rs.getString(7));
    }

    private static FakeActivity readActivity(ResultSet rs) throws SQLException {
        return new FakeActivity(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getString(4), rs.getString(5),
                rs.getDouble(6), rs.getInt(7), rs.getInt(8), rs.getLong(9), rs.getBoolean(10), rs.getBoolean(11));
    }
}
