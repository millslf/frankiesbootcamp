package com.frankies.bootcamp.service;

import com.frankies.bootcamp.model.BootcampAthlete;
import com.frankies.bootcamp.model.AuthenticatedUser;
import com.frankies.bootcamp.model.AthleteProfileBlurb;
import com.frankies.bootcamp.model.EmailAccess;
import com.frankies.bootcamp.model.CompetitionInviteCandidateView;
import com.frankies.bootcamp.model.CompetitionInvitationStatus;
import com.frankies.bootcamp.model.CompetitionInvitationView;
import com.frankies.bootcamp.model.PerformanceResponse;
import com.frankies.bootcamp.model.WeeklyPerformance;
import com.frankies.bootcamp.model.CompetitionSummaryView;
import jakarta.enterprise.context.ApplicationScoped;

import javax.naming.InitialContext;
import javax.naming.NamingException;
import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@ApplicationScoped
public class DBService {
    DataSource ds;
    {
        try {
            ds = (DataSource) new InitialContext().lookup("java:jboss/strava");
            ensureZenBotMessagesTable();
            ensureAthleteAuditLogTable();
            ensureAuthTables();
            ensureCompetitionPersistenceTables();
            ensureAthleteProfileBlurbTable();
        } catch (NamingException e) {
            throw new RuntimeException("Failed to initialize DataSource", e);
        } catch (SQLException e) {
            throw new RuntimeException("Failed to initialize ZenBot message storage", e);
        }
    }

    private void ensureCompetitionPersistenceTables() throws SQLException {
        try (
                Connection connection = ds.getConnection();
                Statement statement = connection.createStatement()
        ) {
            statement.execute(
                    "CREATE TABLE IF NOT EXISTS competitions (" +
                            "id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, " +
                            "name VARCHAR(255) NOT NULL, " +
                            "timezone VARCHAR(64) NOT NULL DEFAULT 'Australia/Sydney', " +
                            "start_timestamp BIGINT NOT NULL, " +
                            "end_timestamp BIGINT NULL, " +
                            "status VARCHAR(32) NOT NULL DEFAULT 'active', " +
                            "created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP" +
                            ")"
            );

            ensureCompetitionEligibleSportsColumn(connection, statement);
            ensureDefaultCompetition(connection);

            statement.execute(
                    "CREATE TABLE IF NOT EXISTS competition_athlete (" +
                            "id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, " +
                            "competition_id BIGINT NOT NULL, " +
                            "athlete_id VARCHAR(50) NOT NULL, " +
                            "role VARCHAR(32) NOT NULL DEFAULT 'member', " +
                            "starting_goal DOUBLE NOT NULL, " +
                            "joined_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP, " +
                            "status VARCHAR(32) NOT NULL DEFAULT 'active', " +
                            "UNIQUE KEY uq_competition_athlete (competition_id, athlete_id), " +
                            "INDEX idx_competition_athlete_athlete_id (athlete_id), " +
                            "CONSTRAINT fk_competition_athlete_comp FOREIGN KEY (competition_id) REFERENCES competitions(id), " +
                            "CONSTRAINT fk_competition_athlete_athlete FOREIGN KEY (athlete_id) REFERENCES athletes(id)" +
                            ")"
            );

            statement.execute(
                    "CREATE TABLE IF NOT EXISTS competition_activity_detail (" +
                            "id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, " +
                            "competition_athlete_id BIGINT NOT NULL, " +
                            "week_number INT NOT NULL, " +
                            "strava_activity_id BIGINT NOT NULL, " +
                            "sport_type VARCHAR(100) NOT NULL, " +
                            "original_distance DOUBLE NULL, " +
                            "original_duration DOUBLE NULL, " +
                            "calculated_distance DOUBLE NOT NULL, " +
                            "UNIQUE KEY uq_comp_activity_detail (competition_athlete_id, strava_activity_id), " +
                            "INDEX idx_comp_activity_detail_week (competition_athlete_id, week_number), " +
                            "CONSTRAINT fk_comp_activity_detail_comp_athlete FOREIGN KEY (competition_athlete_id) REFERENCES competition_athlete(id) ON DELETE CASCADE" +
                            ")"
            );

            statement.execute(
                    "CREATE TABLE IF NOT EXISTS competition_weekly_stats (" +
                            "id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, " +
                            "competition_athlete_id BIGINT NOT NULL, " +
                            "week_number INT NOT NULL, " +
                            "week_start_date DATE NOT NULL, " +
                            "week_end_date DATE NOT NULL, " +
                            "week_goal DOUBLE NOT NULL, " +
                            "total_distance DOUBLE NOT NULL, " +
                            "total_percent_of_goal DOUBLE NOT NULL, " +
                            "distance_left DOUBLE NOT NULL, " +
                            "week_goal_achievement_score DOUBLE NOT NULL, " +
                            "week_progression_bonus DOUBLE NOT NULL, " +
                            "week_score DOUBLE NOT NULL, " +
                            "average_weekly_score DOUBLE NOT NULL, " +
                            "is_sick BOOLEAN NOT NULL DEFAULT FALSE, " +
                            "activities_summary_text TEXT NULL, " +
                            "UNIQUE KEY uq_comp_weekly_stats (competition_athlete_id, week_number), " +
                            "CONSTRAINT fk_comp_weekly_stats_comp_athlete FOREIGN KEY (competition_athlete_id) REFERENCES competition_athlete(id) ON DELETE CASCADE" +
                            ")"
            );

            statement.execute(
                    "CREATE TABLE IF NOT EXISTS competition_weekly_sport_stats (" +
                            "id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, " +
                            "competition_weekly_stats_id BIGINT NOT NULL, " +
                            "sport_type VARCHAR(100) NOT NULL, " +
                            "activity_count INT NOT NULL, " +
                            "calculated_distance_total DOUBLE NOT NULL, " +
                            "original_distance_total DOUBLE NULL, " +
                            "original_duration_total DOUBLE NULL, " +
                            "UNIQUE KEY uq_comp_weekly_sport (competition_weekly_stats_id, sport_type), " +
                            "CONSTRAINT fk_comp_weekly_sport_stats_week FOREIGN KEY (competition_weekly_stats_id) REFERENCES competition_weekly_stats(id) ON DELETE CASCADE" +
                            ")"
            );

            statement.execute(
                    "CREATE TABLE IF NOT EXISTS competition_athlete_sick_week (" +
                            "competition_athlete_id BIGINT NOT NULL, " +
                            "week_number INT NOT NULL, " +
                            "marked_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP, " +
                            "marked_by_user_id VARCHAR(50) NULL, " +
                            "note TEXT NULL, " +
                            "PRIMARY KEY (competition_athlete_id, week_number), " +
                            "CONSTRAINT fk_comp_athlete_sick_week_athlete FOREIGN KEY (competition_athlete_id) REFERENCES competition_athlete(id) ON DELETE CASCADE" +
                            ")"
            );

            statement.execute(
                    "CREATE TABLE IF NOT EXISTS competition_summary (" +
                            "id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, " +
                            "competition_athlete_id BIGINT NOT NULL, " +
                            "distance_to_date DOUBLE NOT NULL, " +
                            "score_to_date DOUBLE NOT NULL, " +
                            "current_week INT NOT NULL, " +
                            "current_week_goal DOUBLE NOT NULL, " +
                            "last_completed_week INT NOT NULL, " +
                            "original_weekly_goal DOUBLE NOT NULL, " +
                            "latest_week_score DOUBLE NOT NULL, " +
                            "latest_week_percent_of_goal DOUBLE NOT NULL, " +
                            "last_recalculated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP, " +
                            "UNIQUE KEY uq_comp_summary (competition_athlete_id), " +
                            "CONSTRAINT fk_comp_summary_comp_athlete FOREIGN KEY (competition_athlete_id) REFERENCES competition_athlete(id) ON DELETE CASCADE" +
                            ")"
            );

            statement.execute(
                    "CREATE TABLE IF NOT EXISTS competition_summary_sport_stats (" +
                            "id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, " +
                            "competition_summary_id BIGINT NOT NULL, " +
                            "sport_type VARCHAR(100) NOT NULL, " +
                            "activity_count INT NOT NULL, " +
                            "calculated_distance_total DOUBLE NOT NULL, " +
                            "original_distance_total DOUBLE NULL, " +
                            "original_duration_total DOUBLE NULL, " +
                            "UNIQUE KEY uq_comp_summary_sport (competition_summary_id, sport_type), " +
                            "CONSTRAINT fk_comp_summary_sport_summary FOREIGN KEY (competition_summary_id) REFERENCES competition_summary(id) ON DELETE CASCADE" +
                            ")"
            );

            statement.execute(
                    "CREATE TABLE IF NOT EXISTS competition_honour_roll (" +
                            "id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, " +
                            "competition_id BIGINT NOT NULL, " +
                            "week_number INT NOT NULL, " +
                            "distance_winner_name VARCHAR(255) NOT NULL, " +
                            "distance_winner_value DOUBLE NOT NULL, " +
                            "percent_winner_name VARCHAR(255) NOT NULL, " +
                            "percent_winner_value DOUBLE NOT NULL, " +
                            "UNIQUE KEY uq_comp_honour_roll (competition_id, week_number), " +
                            "CONSTRAINT fk_comp_honour_roll_comp FOREIGN KEY (competition_id) REFERENCES competitions(id) ON DELETE CASCADE" +
                            ")"
            );

            statement.execute(
                    "CREATE TABLE IF NOT EXISTS competition_invitation (" +
                            "id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, " +
                            "competition_id BIGINT NOT NULL, " +
                            "invited_email VARCHAR(255) NOT NULL, " +
                            "invited_email_normalized VARCHAR(255) NOT NULL, " +
                            "invited_user_id VARCHAR(50) NULL, " +
                            "token VARCHAR(128) NOT NULL, " +
                            "status VARCHAR(32) NOT NULL DEFAULT 'pending', " +
                            "invited_by_user_id VARCHAR(50) NOT NULL, " +
                            "created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP, " +
                            "updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP, " +
                            "expires_at TIMESTAMP NOT NULL, " +
                            "accepted_at TIMESTAMP NULL, " +
                            "declined_at TIMESTAMP NULL, " +
                            "UNIQUE KEY uq_comp_invite_token (token), " +
                            "UNIQUE KEY uq_comp_invite_email_status (competition_id, invited_email_normalized, status), " +
                            "UNIQUE KEY uq_comp_invite_user_status (competition_id, invited_user_id, status), " +
                            "INDEX idx_comp_invite_user (invited_user_id), " +
                            "INDEX idx_comp_invite_competition (competition_id), " +
                            "CONSTRAINT fk_comp_invite_comp FOREIGN KEY (competition_id) REFERENCES competitions(id) ON DELETE CASCADE, " +
                            "CONSTRAINT fk_comp_invite_by_user FOREIGN KEY (invited_by_user_id) REFERENCES app_users(id)" +
                            ")"
            );
        }
    }

    private void ensureDefaultCompetition(Connection connection) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO competitions (id, name, timezone, start_timestamp, end_timestamp, status) " +
                        "SELECT 1, 'Frankies Bootcamp', 'Australia/Sydney', ?, NULL, 'active' " +
                        "WHERE NOT EXISTS (SELECT 1 FROM competitions WHERE id = 1)"
        )) {
            statement.setLong(1, com.frankies.bootcamp.constant.BootcampConstants.START_TIMESTAMP);
            statement.executeUpdate();
        }
    }

    private void ensureZenBotMessagesTable() throws SQLException {
        try (
                Connection connection = ds.getConnection();
                Statement statement = connection.createStatement()
        ) {
            statement.execute(
                    "CREATE TABLE IF NOT EXISTS zenbot_messages (" +
                            "id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, " +
                            "athlete_id VARCHAR(50) NOT NULL, " +
                            "athlete_email VARCHAR(255) NULL, " +
                            "athlete_name VARCHAR(255) NULL, " +
                            "conversation_turn INT NOT NULL, " +
                            "prompt TEXT NOT NULL, " +
                            "reply TEXT NOT NULL, " +
                            "created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP, " +
                            "INDEX idx_zenbot_messages_athlete_id (athlete_id), " +
                            "CONSTRAINT fk_zenbot_messages_athlete FOREIGN KEY (athlete_id) REFERENCES athletes(id)" +
                            ")"
            );
        }
    }

    private void ensureAthleteProfileBlurbTable() throws SQLException {
        try (
                Connection connection = ds.getConnection();
                Statement statement = connection.createStatement()
        ) {
            statement.execute(
                    "CREATE TABLE IF NOT EXISTS athlete_profile_blurb (" +
                            "athlete_id VARCHAR(50) NOT NULL PRIMARY KEY, " +
                            "summary_text TEXT NOT NULL, " +
                            "verified BOOLEAN NOT NULL DEFAULT TRUE, " +
                            "updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP, " +
                            "verified_at TIMESTAMP NULL, " +
                            "CONSTRAINT fk_athlete_profile_blurb_athlete FOREIGN KEY (athlete_id) REFERENCES athletes(id)" +
                            ")"
            );
        }
    }

    private void ensureAthleteAuditLogTable() throws SQLException {
        try (
                Connection connection = ds.getConnection();
                Statement statement = connection.createStatement()
        ) {
            statement.execute(
                    "CREATE TABLE IF NOT EXISTS athlete_audit_log (" +
                            "id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, " +
                            "athlete_id VARCHAR(50) NOT NULL, " +
                            "event_type VARCHAR(50) NOT NULL, " +
                            "event_detail VARCHAR(255) NULL, " +
                            "created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP, " +
                            "INDEX idx_athlete_audit_log_athlete_id (athlete_id), " +
                            "INDEX idx_athlete_audit_log_event_type (event_type), " +
                            "CONSTRAINT fk_athlete_audit_log_athlete FOREIGN KEY (athlete_id) REFERENCES athletes(id)" +
                            ")"
            );
        }
    }

    private void ensureAuthTables() throws SQLException {
        try (
                Connection connection = ds.getConnection();
                Statement statement = connection.createStatement()
        ) {
            ensureAthleteUserIdColumn(connection, statement);
            ensureAthleteSexColumn(connection, statement);
            ensureAthleteProfileColumns(connection, statement);
            ensureNullableAppUserAthleteLink(connection, statement);

            statement.execute(
                    "CREATE TABLE IF NOT EXISTS app_users (" +
                            "id VARCHAR(50) NOT NULL PRIMARY KEY, " +
                            "athlete_id VARCHAR(50) NULL, " +
                            "email VARCHAR(255) NOT NULL UNIQUE, " +
                            "display_name VARCHAR(255) NOT NULL, " +
                            "handle VARCHAR(100) NOT NULL, " +
                            "created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP, " +
                            "INDEX idx_app_users_athlete_id (athlete_id), " +
                            "CONSTRAINT fk_app_users_athlete FOREIGN KEY (athlete_id) REFERENCES athletes(id)" +
                            ")"
            );

            statement.execute(
                    "CREATE TABLE IF NOT EXISTS auth_identities (" +
                            "id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, " +
                            "user_id VARCHAR(50) NOT NULL, " +
                            "provider VARCHAR(50) NOT NULL, " +
                            "provider_subject VARCHAR(255) NOT NULL, " +
                            "provider_email VARCHAR(255) NULL, " +
                            "password_hash VARCHAR(255) NULL, " +
                            "created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP, " +
                            "UNIQUE KEY uq_auth_identity_provider (provider, provider_subject), " +
                            "INDEX idx_auth_identity_user_id (user_id), " +
                            "CONSTRAINT fk_auth_identity_user FOREIGN KEY (user_id) REFERENCES app_users(id)" +
                            ")"
            );

            // People an admin has hidden from their own "past participants" list (it changes nothing for the hidden person).
            statement.execute(
                    "CREATE TABLE IF NOT EXISTS past_participant_hidden (" +
                            "owner_athlete_id VARCHAR(50) NOT NULL, " +
                            "hidden_user_id VARCHAR(50) NOT NULL, " +
                            "created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP, " +
                            "PRIMARY KEY (owner_athlete_id, hidden_user_id)" +
                            ")"
            );
        }
    }

    public java.util.Set<String> listHiddenPastParticipantIds(String ownerAthleteId) throws SQLException {
        java.util.Set<String> hidden = new java.util.HashSet<>();
        try (Connection connection = ds.getConnection();
             PreparedStatement statement = connection.prepareStatement("SELECT hidden_user_id FROM past_participant_hidden WHERE owner_athlete_id = ?")) {
            statement.setString(1, ownerAthleteId);
            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    hidden.add(resultSet.getString(1));
                }
            }
        }
        return hidden;
    }

    public void hidePastParticipant(String ownerAthleteId, String hiddenUserId) throws SQLException {
        try (Connection connection = ds.getConnection();
             PreparedStatement statement = connection.prepareStatement("INSERT IGNORE INTO past_participant_hidden (owner_athlete_id, hidden_user_id) VALUES (?, ?)")) {
            statement.setString(1, ownerAthleteId);
            statement.setString(2, hiddenUserId);
            statement.executeUpdate();
        }
    }

    public void restorePastParticipant(String ownerAthleteId, String hiddenUserId) throws SQLException {
        try (Connection connection = ds.getConnection();
             PreparedStatement statement = connection.prepareStatement("DELETE FROM past_participant_hidden WHERE owner_athlete_id = ? AND hidden_user_id = ?")) {
            statement.setString(1, ownerAthleteId);
            statement.setString(2, hiddenUserId);
            statement.executeUpdate();
        }
    }

    private void ensureNullableAppUserAthleteLink(Connection connection, Statement statement) throws SQLException {
        if (tableExists(connection, "app_users") && isColumnNotNull(connection, "app_users", "athlete_id")) {
            statement.execute("ALTER TABLE app_users MODIFY COLUMN athlete_id VARCHAR(50) NULL");
        }
    }

    private void ensureAthleteUserIdColumn(Connection connection, Statement statement) throws SQLException {
        if (!columnExists(connection, "athletes", "user_id")) {
            statement.execute("ALTER TABLE athletes ADD COLUMN user_id VARCHAR(50) NULL");
        }

        if (!indexExists(connection, "athletes", "idx_athletes_user_id")) {
            statement.execute("CREATE INDEX idx_athletes_user_id ON athletes(user_id)");
        }
    }

    private void ensureCompetitionEligibleSportsColumn(Connection connection, Statement statement) throws SQLException {
        if (!columnExists(connection, "competitions", "eligible_sports")) {
            statement.execute("ALTER TABLE competitions ADD COLUMN eligible_sports VARCHAR(1000) NULL");
        }
    }

    private void ensureAthleteSexColumn(Connection connection, Statement statement) throws SQLException {
        if (!columnExists(connection, "athletes", "sex")) {
            statement.execute("ALTER TABLE athletes ADD COLUMN sex VARCHAR(10) NULL");
        }
    }

    private void ensureAthleteProfileColumns(Connection connection, Statement statement) throws SQLException {
        if (!columnExists(connection, "athletes", "city")) {
            statement.execute("ALTER TABLE athletes ADD COLUMN city VARCHAR(100) NULL");
        }

        if (!columnExists(connection, "athletes", "state")) {
            statement.execute("ALTER TABLE athletes ADD COLUMN state VARCHAR(100) NULL");
        }

        if (!columnExists(connection, "athletes", "country")) {
            statement.execute("ALTER TABLE athletes ADD COLUMN country VARCHAR(100) NULL");
        }

        if (!columnExists(connection, "athletes", "profile_medium")) {
            statement.execute("ALTER TABLE athletes ADD COLUMN profile_medium VARCHAR(255) NULL");
        }
    }

    private boolean columnExists(Connection connection, String tableName, String columnName) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT 1 FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = ? AND column_name = ?"
        )) {
            statement.setString(1, tableName);
            statement.setString(2, columnName);
            try (ResultSet resultSet = statement.executeQuery()) {
                return resultSet.next();
            }
        }
    }

    private boolean tableExists(Connection connection, String tableName) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT 1 FROM information_schema.tables WHERE table_schema = DATABASE() AND table_name = ?"
        )) {
            statement.setString(1, tableName);
            try (ResultSet resultSet = statement.executeQuery()) {
                return resultSet.next();
            }
        }
    }

    private boolean isColumnNotNull(Connection connection, String tableName, String columnName) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT is_nullable FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = ? AND column_name = ?"
        )) {
            statement.setString(1, tableName);
            statement.setString(2, columnName);
            try (ResultSet resultSet = statement.executeQuery()) {
                return resultSet.next() && "NO".equalsIgnoreCase(resultSet.getString("is_nullable"));
            }
        }
    }

    private boolean indexExists(Connection connection, String tableName, String indexName) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT 1 FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = ? AND index_name = ?"
        )) {
            statement.setString(1, tableName);
            statement.setString(2, indexName);
            try (ResultSet resultSet = statement.executeQuery()) {
                return resultSet.next();
            }
        }
    }

    public List<BootcampAthlete> findAllAthletes() throws SQLException {
        List<BootcampAthlete> user = new ArrayList<>();

        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement("SELECT * FROM athletes")
        ) {
            setAthlete(user, statement);
        }
        return user;
    }

    public BootcampAthlete findAthleteByEmail(String email) throws SQLException {
        List<BootcampAthlete> user = new ArrayList<>();

        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement("SELECT * FROM athletes where email = ?")
        ) {
            statement.setString(1, email);
            setAthlete(user, statement);
        }
        if(user.isEmpty()){
            return null;
        }
        return user.getFirst();
    }

    public BootcampAthlete findAthleteByUserId(String userId) throws SQLException {
        List<BootcampAthlete> user = new ArrayList<>();

        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement("SELECT * FROM athletes where user_id = ? LIMIT 1")
        ) {
            statement.setString(1, userId);
            setAthlete(user, statement);
        }
        if(user.isEmpty()){
            return null;
        }
        return user.getFirst();
    }

    public BootcampAthlete findAthleteByStravaID(String stravaId) throws SQLException {
        List<BootcampAthlete> user = new ArrayList<>();

        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement("SELECT * FROM athletes where id = ?")
        ) {
            statement.setString(1, stravaId);
            setAthlete(user, statement);
        }
        if(user.isEmpty()){
            return null;
        }
        return user.getFirst();
    }

    private void setAthlete(List<BootcampAthlete> user, PreparedStatement statement) throws SQLException {
        try (ResultSet resultSet = statement.executeQuery()) {
            while (resultSet.next()) {
                BootcampAthlete athlete = new BootcampAthlete();
                athlete.setId(resultSet.getString("id"));
                athlete.setUserId(resultSet.getString("user_id"));
                athlete.setAccessToken(resultSet.getString("access_token"));
                athlete.setRefreshToken(resultSet.getString("refresh_token"));
                athlete.setExpiresAt(resultSet.getLong("expires_at"));
                athlete.setTokenType(resultSet.getString("token_type"));
                athlete.setExpiresIn(resultSet.getInt("expires_in"));
                athlete.setLastname(resultSet.getString("lastname"));
                athlete.setFirstname(resultSet.getString("firstname"));
                athlete.setEmail(resultSet.getString("email"));
                athlete.setSex(resultSet.getString("sex"));
                athlete.setCity(resultSet.getString("city"));
                athlete.setState(resultSet.getString("state"));
                athlete.setCountry(resultSet.getString("country"));
                athlete.setProfileMedium(resultSet.getString("profile_medium"));
                athlete.setGoal(resultSet.getDouble("start_goal"));
                athlete.setSickWeeks(resultSet.getString("sick_week"));
                user.add(athlete);
            }
        }
    }

    public void saveAthlete(BootcampAthlete athlete) throws SQLException {

        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement("insert into athletes " +
                        "(access_token, refresh_token, expires_at, token_type, expires_in, lastname, firstname, id, user_id, email, sex, city, state, country, profile_medium, start_goal)" +
                        "values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) " +
                        "ON DUPLICATE KEY UPDATE " +
                        "access_token=?, refresh_token=?, expires_at=?, token_type=?, expires_in=?, lastname=?, firstname=?, user_id=COALESCE(VALUES(user_id), user_id), email=COALESCE(VALUES(email), email), sex=COALESCE(VALUES(sex), sex), city=COALESCE(VALUES(city), city), state=COALESCE(VALUES(state), state), country=COALESCE(VALUES(country), country), profile_medium=COALESCE(VALUES(profile_medium), profile_medium), start_goal=COALESCE(VALUES(start_goal), start_goal)")
        ) {
            statement.setString(1, athlete.getAccessToken());
            statement.setString(2, athlete.getRefreshToken());
            statement.setLong(3, athlete.getExpiresAt());
            statement.setString(4, athlete.getTokenType());
            statement.setInt(5, athlete.getExpiresIn());
            statement.setString(6, athlete.getLastname());
            statement.setString(7, athlete.getFirstname());
            statement.setString(8, athlete.getId());
            statement.setString(9, athlete.getUserId());
            statement.setString(10, athlete.getEmail());
            statement.setString(11, normaliseSex(athlete.getSex()));
            statement.setString(12, athlete.getCity());
            statement.setString(13, athlete.getState());
            statement.setString(14, athlete.getCountry());
            statement.setString(15, athlete.getProfileMedium());
            if (athlete.getGoal() == null) {
                statement.setNull(16, java.sql.Types.DOUBLE);
            } else {
                statement.setDouble(16, athlete.getGoal());
            }
            statement.setString(17, athlete.getAccessToken());
            statement.setString(18, athlete.getRefreshToken());
            statement.setLong(19, athlete.getExpiresAt());
            statement.setString(20, athlete.getTokenType());
            statement.setInt(21, athlete.getExpiresIn());
            statement.setString(22, athlete.getLastname());
            statement.setString(23, athlete.getFirstname());

            statement.execute();
        }
    }

    private String normaliseSex(String sex) {
        if (sex == null || sex.isBlank()) {
            return null;
        }
        String value = sex.trim().toUpperCase();
        return ("M".equals(value) || "F".equals(value)) ? value : null;
    }

    public void linkAthleteToUser(String athleteId, String userId) throws SQLException {
        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "UPDATE athletes SET user_id = ? WHERE id = ? AND (user_id IS NULL OR user_id = '')"
                )
        ) {
            statement.setString(1, userId);
            statement.setString(2, athleteId);
            statement.executeUpdate();
        }
    }

    public void updateAuthUserAthleteId(String userId, String athleteId) throws SQLException {
        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "UPDATE app_users SET athlete_id = ? WHERE id = ?"
                )
        ) {
            statement.setString(1, athleteId);
            statement.setString(2, userId);
            statement.executeUpdate();
        }
    }

    public String generateAthleteId() {
        return "local-" + UUID.randomUUID().toString().replace("-", "").substring(0, 24);
    }

    public String createAuthUser(String athleteId, String email, String handle, String displayName) throws SQLException {
        String userId = "usr-" + UUID.randomUUID().toString().replace("-", "").substring(0, 24);
        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "INSERT INTO app_users (id, athlete_id, email, display_name, handle) VALUES (?, ?, ?, ?, ?)"
                )
        ) {
            statement.setString(1, userId);
            if (athleteId == null || athleteId.isBlank()) {
                statement.setNull(2, java.sql.Types.VARCHAR);
            } else {
                statement.setString(2, athleteId);
            }
            statement.setString(3, email);
            statement.setString(4, displayName);
            statement.setString(5, handle);
            statement.execute();
        }
        return userId;
    }

    public void linkIdentity(String userId, String provider, String providerSubject, String providerEmail, String passwordHash) throws SQLException {
        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "INSERT INTO auth_identities (user_id, provider, provider_subject, provider_email, password_hash) VALUES (?, ?, ?, ?, ?)"
                )
        ) {
            statement.setString(1, userId);
            statement.setString(2, provider);
            statement.setString(3, providerSubject);
            statement.setString(4, providerEmail);
            statement.setString(5, passwordHash);
            statement.execute();
        }
    }

    public AuthenticatedUser findAuthUserByEmail(String email) throws SQLException {
        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "SELECT u.id, u.athlete_id, u.email, u.display_name, u.handle, i.provider, i.provider_subject " +
                                "FROM app_users u LEFT JOIN auth_identities i ON i.user_id = u.id WHERE LOWER(u.email) = LOWER(?) ORDER BY i.id ASC LIMIT 1"
                )
        ) {
            statement.setString(1, email);
            try (ResultSet resultSet = statement.executeQuery()) {
                if (resultSet.next()) {
                    AuthenticatedUser user = new AuthenticatedUser();
                    user.setUserId(resultSet.getString("id"));
                    user.setAthleteId(resultSet.getString("athlete_id"));
                    user.setEmail(resultSet.getString("email"));
                    user.setDisplayName(resultSet.getString("display_name"));
                    user.setHandle(resultSet.getString("handle"));
                    user.setProvider(resultSet.getString("provider"));
                    user.setProviderSubject(resultSet.getString("provider_subject"));
                    return user;
                }
            }
        }
        return null;
    }

    public AuthenticatedUser findAuthUserByProvider(String provider, String providerSubject) throws SQLException {
        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "SELECT u.id, u.athlete_id, u.email, u.display_name, u.handle, i.provider, i.provider_subject " +
                                "FROM auth_identities i JOIN app_users u ON u.id = i.user_id WHERE i.provider = ? AND i.provider_subject = ? LIMIT 1"
                )
        ) {
            statement.setString(1, provider);
            statement.setString(2, providerSubject);
            try (ResultSet resultSet = statement.executeQuery()) {
                if (resultSet.next()) {
                    AuthenticatedUser user = new AuthenticatedUser();
                    user.setUserId(resultSet.getString("id"));
                    user.setAthleteId(resultSet.getString("athlete_id"));
                    user.setEmail(resultSet.getString("email"));
                    user.setDisplayName(resultSet.getString("display_name"));
                    user.setHandle(resultSet.getString("handle"));
                    user.setProvider(resultSet.getString("provider"));
                    user.setProviderSubject(resultSet.getString("provider_subject"));
                    return user;
                }
            }
        }
        return null;
    }

    public EmailAccess getEmailAccess() throws SQLException {
        EmailAccess email = new EmailAccess();
        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement("SELECT * FROM emailaccess")
        ) {
            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    email.setAccess_token(resultSet.getString("access_token"));
                    email.setClient_ID(resultSet.getString("client_ID"));
                    email.setClient_secret(resultSet.getString("client_secret"));
                    email.setLast_refresh(resultSet.getLong("last_refresh"));
                    email.setRefresh_token(resultSet.getString("refresh_token"));
                }
            }
        }

        return email;
    }

    public void updateEmail(EmailAccess email) throws SQLException {

        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement("insert into emailaccess " +
                        "(client_ID, client_secret, access_token, refresh_token, last_refresh)" +
                        "values (?, ?, ?, ?, ?) " +
                        "ON DUPLICATE KEY UPDATE " +
                        "client_ID=?, client_secret=?, access_token=?, refresh_token=?, last_refresh=?")
        ) {
            statement.setString(1, email.getClient_ID());
            statement.setString(2, email.getClient_secret());
            statement.setString(3, email.getAccess_token());
            statement.setString(4, email.getRefresh_token());
            statement.setLong(5, email.getLast_refresh());
            statement.setString(6, email.getClient_ID());
            statement.setString(7, email.getClient_secret());
            statement.setString(8, email.getAccess_token());
            statement.setString(9, email.getRefresh_token());
            statement.setLong(10, email.getLast_refresh());

            statement.execute();
        }
    }

    public void saveZenBotMessage(String athleteId, String athleteEmail, String athleteName,
                                  int conversationTurn, String prompt, String reply) throws SQLException {
        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "INSERT INTO zenbot_messages " +
                                "(athlete_id, athlete_email, athlete_name, conversation_turn, prompt, reply) " +
                                "VALUES (?, ?, ?, ?, ?, ?)"
                )
        ) {
            statement.setString(1, athleteId);
            statement.setString(2, athleteEmail);
            statement.setString(3, athleteName);
            statement.setInt(4, conversationTurn);
            statement.setString(5, prompt == null ? "" : prompt);
            statement.setString(6, reply == null ? "" : reply);
            statement.execute();
        }
    }

    public AthleteProfileBlurb getVerifiedAthleteProfileBlurb(String athleteId) throws SQLException {
        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "SELECT athlete_id, summary_text, verified FROM athlete_profile_blurb WHERE athlete_id = ? AND verified = TRUE"
                )
        ) {
            statement.setString(1, athleteId);
            try (ResultSet resultSet = statement.executeQuery()) {
                if (!resultSet.next()) {
                    return null;
                }
                return new AthleteProfileBlurb(
                        resultSet.getString("athlete_id"),
                        resultSet.getString("summary_text"),
                        resultSet.getBoolean("verified")
                );
            }
        }
    }

    public void saveVerifiedAthleteProfileBlurb(String athleteId, String summaryText) throws SQLException {
        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "INSERT INTO athlete_profile_blurb (athlete_id, summary_text, verified, verified_at) " +
                                "VALUES (?, ?, TRUE, CURRENT_TIMESTAMP) " +
                                "ON DUPLICATE KEY UPDATE summary_text = ?, verified = TRUE, verified_at = CURRENT_TIMESTAMP"
                )
        ) {
            statement.setString(1, athleteId);
            statement.setString(2, summaryText);
            statement.setString(3, summaryText);
            statement.execute();
        }
    }

    public void deleteAthleteProfileBlurb(String athleteId) throws SQLException {
        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "DELETE FROM athlete_profile_blurb WHERE athlete_id = ?"
                )
        ) {
            statement.setString(1, athleteId);
            statement.executeUpdate();
        }
    }

    public void saveAthleteAuditEvent(String athleteId, String eventType, String eventDetail) throws SQLException {
        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "INSERT INTO athlete_audit_log (athlete_id, event_type, event_detail) VALUES (?, ?, ?)"
                )
        ) {
            statement.setString(1, athleteId);
            statement.setString(2, eventType);
            statement.setString(3, eventDetail);
            statement.execute();
        }
    }

    public List<CompetitionSummaryView> listActiveCompetitions() throws SQLException {
        List<CompetitionSummaryView> competitions = new ArrayList<>();
        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "SELECT id, name, timezone, start_timestamp, end_timestamp, status FROM competitions WHERE status = 'active' ORDER BY start_timestamp ASC, id ASC"
                );
                ResultSet resultSet = statement.executeQuery()
        ) {
            while (resultSet.next()) {
                competitions.add(new CompetitionSummaryView(
                        resultSet.getLong("id"),
                        resultSet.getString("name"),
                        resultSet.getString("timezone"),
                        resultSet.getLong("start_timestamp"),
                        getNullableLong(resultSet, "end_timestamp"),
                        resultSet.getString("status")
                ));
            }
        }
        return competitions;
    }

    public List<CompetitionSummaryView> listJoinableCompetitions(String athleteId) throws SQLException {
        List<CompetitionSummaryView> competitions = new ArrayList<>();
        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "SELECT c.id, c.name, c.timezone, c.start_timestamp, c.end_timestamp, c.status " +
                                "FROM competitions c " +
                                "WHERE c.status = 'active' " +
                                        "AND (c.end_timestamp IS NULL OR c.end_timestamp >= ?) " +
                                        "AND NOT EXISTS (" +
                                        "  SELECT 1 FROM competition_athlete ca " +
                                        "  WHERE ca.competition_id = c.id AND ca.athlete_id = ? AND ca.status = 'active'" +
                                        ") " +
                                        "ORDER BY c.start_timestamp ASC, c.id ASC"
                )
        ) {
            statement.setLong(1, Instant.now().getEpochSecond());
            statement.setString(2, athleteId);
            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    competitions.add(new CompetitionSummaryView(
                            resultSet.getLong("id"),
                            resultSet.getString("name"),
                            resultSet.getString("timezone"),
                            resultSet.getLong("start_timestamp"),
                            getNullableLong(resultSet, "end_timestamp"),
                            resultSet.getString("status")
                    ));
                }
            }
        }
        return competitions;
    }

    public List<Long> listActiveCompetitionIds() throws SQLException {
        List<Long> competitionIds = new ArrayList<>();
        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "SELECT id FROM competitions WHERE status = 'active' ORDER BY start_timestamp ASC, id ASC"
                );
                ResultSet resultSet = statement.executeQuery()
        ) {
            while (resultSet.next()) {
                competitionIds.add(resultSet.getLong("id"));
            }
        }
        return competitionIds;
    }

    public List<Long> listCurrentCompetitionAthleteIds(String athleteId) throws SQLException {
        List<Long> competitionAthleteIds = new ArrayList<>();
        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "SELECT ca.id " +
                                "FROM competition_athlete ca " +
                                "JOIN competitions c ON c.id = ca.competition_id " +
                                "WHERE ca.athlete_id = ? AND ca.status = 'active' AND c.status = 'active' " +
                                "AND c.start_timestamp <= ? " +
                                "AND (c.end_timestamp IS NULL OR c.end_timestamp >= ?) " +
                                "ORDER BY c.start_timestamp ASC, ca.id ASC"
                )
        ) {
            long now = Instant.now().getEpochSecond();
            statement.setString(1, athleteId);
            statement.setLong(2, now);
            statement.setLong(3, now);
            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    competitionAthleteIds.add(resultSet.getLong("id"));
                }
            }
        }
        return competitionAthleteIds;
    }

    public List<BootcampAthlete> listCompetitionAthletes(long competitionId) throws SQLException {
        List<BootcampAthlete> athletes = new ArrayList<>();
        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "SELECT a.* FROM competition_athlete ca " +
                                "JOIN athletes a ON a.id = ca.athlete_id " +
                                "WHERE ca.competition_id = ? AND ca.status = 'active' " +
                                "ORDER BY a.firstname ASC, a.lastname ASC"
                )
        ) {
            statement.setLong(1, competitionId);
            setAthlete(athletes, statement);
        }
        return athletes;
    }

    public boolean competitionHasIncompletePersistentState(long competitionId) throws SQLException {
        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "SELECT 1 " +
                                "FROM competition_athlete ca " +
                                "WHERE ca.competition_id = ? AND ca.status = 'active' " +
                                        "AND (" +
                                        "  NOT EXISTS (SELECT 1 FROM competition_summary cs WHERE cs.competition_athlete_id = ca.id) " +
                                        "  OR NOT EXISTS (SELECT 1 FROM competition_weekly_stats cws WHERE cws.competition_athlete_id = ca.id)" +
                                        ") " +
                                "LIMIT 1"
                )
        ) {
            statement.setLong(1, competitionId);
            try (ResultSet resultSet = statement.executeQuery()) {
                return resultSet.next();
            }
        }
    }

    public long createCompetitionWithAdmin(String name,
                                           String timezone,
                                           long startTimestamp,
                                           Long endTimestamp,
                                           String athleteId,
                                           double startingGoal) throws SQLException {
        return createCompetitionWithAdmin(name, timezone, startTimestamp, endTimestamp, athleteId, startingGoal, null);
    }

    /** @param eligibleSports the stored sport list (see EligibleSports), or null for all sports */
    public long createCompetitionWithAdmin(String name,
                                           String timezone,
                                           long startTimestamp,
                                           Long endTimestamp,
                                           String athleteId,
                                           double startingGoal,
                                           String eligibleSports) throws SQLException {
        try (Connection connection = ds.getConnection()) {
            connection.setAutoCommit(false);
            try {
                long competitionId;
                try (PreparedStatement insertCompetition = connection.prepareStatement(
                        "INSERT INTO competitions (name, timezone, start_timestamp, end_timestamp, status, eligible_sports) VALUES (?, ?, ?, ?, 'active', ?)",
                        Statement.RETURN_GENERATED_KEYS
                )) {
                    insertCompetition.setString(1, name);
                    insertCompetition.setString(2, timezone);
                    insertCompetition.setLong(3, startTimestamp);
                    if (endTimestamp == null) {
                        insertCompetition.setNull(4, java.sql.Types.BIGINT);
                    } else {
                        insertCompetition.setLong(4, endTimestamp);
                    }
                    if (eligibleSports == null || eligibleSports.isBlank()) {
                        insertCompetition.setNull(5, java.sql.Types.VARCHAR);
                    } else {
                        insertCompetition.setString(5, eligibleSports);
                    }
                    insertCompetition.executeUpdate();
                    try (ResultSet generatedKeys = insertCompetition.getGeneratedKeys()) {
                        if (!generatedKeys.next()) {
                            throw new SQLException("Unable to create competition.");
                        }
                        competitionId = generatedKeys.getLong(1);
                    }
                }

                try (PreparedStatement insertMembership = connection.prepareStatement(
                        "INSERT INTO competition_athlete (competition_id, athlete_id, role, starting_goal, status) VALUES (?, ?, 'admin', ?, 'active')"
                )) {
                    insertMembership.setLong(1, competitionId);
                    insertMembership.setString(2, athleteId);
                    insertMembership.setDouble(3, startingGoal);
                    insertMembership.executeUpdate();
                }

                connection.commit();
                return competitionId;
            } catch (SQLException e) {
                connection.rollback();
                throw e;
            } finally {
                connection.setAutoCommit(true);
            }
        }
    }

    /** What an admin sees when editing a competition (their own starting goal is the one the form calls the default distance). */
    public record CompetitionEditDetails(long id, String name, String timezone, long startTimestamp, Long endTimestamp,
                                         String eligibleSports, double adminStartingGoal) {
    }

    /** The competition, only if the athlete is an active admin of it and it has not ended; otherwise null. */
    public CompetitionEditDetails findCompetitionForAdmin(long competitionId, String athleteId) throws SQLException {
        try (Connection connection = ds.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT c.id, c.name, c.timezone, c.start_timestamp, c.end_timestamp, c.eligible_sports, ca.starting_goal " +
                             "FROM competitions c JOIN competition_athlete ca ON ca.competition_id = c.id " +
                             "WHERE c.id = ? AND ca.athlete_id = ? AND ca.role = 'admin' AND ca.status = 'active' AND c.status = 'active'")) {
            statement.setLong(1, competitionId);
            statement.setString(2, athleteId);
            try (ResultSet rs = statement.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                long end = rs.getLong("end_timestamp");
                Long endTimestamp = rs.wasNull() ? null : end;
                return new CompetitionEditDetails(rs.getLong("id"), rs.getString("name"), rs.getString("timezone"),
                        rs.getLong("start_timestamp"), endTimestamp, rs.getString("eligible_sports"), rs.getDouble("starting_goal"));
            }
        }
    }

    /** Saves an edit; the admin's own starting goal moves with it. The caller has already checked the athlete is an admin. */
    public void updateCompetitionDetails(long competitionId, String adminAthleteId, String name, String timezone, long startTimestamp,
                                         Long endTimestamp, String eligibleSports, double adminStartingGoal) throws SQLException {
        try (Connection connection = ds.getConnection()) {
            connection.setAutoCommit(false);
            try {
                try (PreparedStatement update = connection.prepareStatement(
                        "UPDATE competitions SET name = ?, timezone = ?, start_timestamp = ?, end_timestamp = ?, eligible_sports = ? WHERE id = ?")) {
                    update.setString(1, name);
                    update.setString(2, timezone);
                    update.setLong(3, startTimestamp);
                    if (endTimestamp == null) {
                        update.setNull(4, java.sql.Types.BIGINT);
                    } else {
                        update.setLong(4, endTimestamp);
                    }
                    if (eligibleSports == null || eligibleSports.isBlank()) {
                        update.setNull(5, java.sql.Types.VARCHAR);
                    } else {
                        update.setString(5, eligibleSports);
                    }
                    update.setLong(6, competitionId);
                    update.executeUpdate();
                }
                try (PreparedStatement goal = connection.prepareStatement(
                        "UPDATE competition_athlete SET starting_goal = ? WHERE competition_id = ? AND athlete_id = ?")) {
                    goal.setDouble(1, adminStartingGoal);
                    goal.setLong(2, competitionId);
                    goal.setString(3, adminAthleteId);
                    goal.executeUpdate();
                }
                connection.commit();
            } catch (SQLException e) {
                connection.rollback();
                throw e;
            } finally {
                connection.setAutoCommit(true);
            }
        }
    }

    /**
     * Names of live competitions this athlete is the ONLY admin of while other people are still in them. Such a competition
     * would be left without anyone running it, so the account cannot be deleted until it is ended or handed to another admin.
     */
    public List<String> competitionsBlockingAccountDeletion(String athleteId) throws SQLException {
        List<String> names = new ArrayList<>();
        try (Connection connection = ds.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT c.name FROM competition_athlete me JOIN competitions c ON c.id = me.competition_id " +
                             "WHERE me.athlete_id = ? AND me.role = 'admin' AND me.status = 'active' AND c.status = 'active' " +
                             "AND EXISTS (SELECT 1 FROM competition_athlete o WHERE o.competition_id = me.competition_id AND o.athlete_id <> me.athlete_id AND o.status = 'active') " +
                             "AND NOT EXISTS (SELECT 1 FROM competition_athlete a2 WHERE a2.competition_id = me.competition_id AND a2.athlete_id <> me.athlete_id AND a2.role = 'admin' AND a2.status = 'active') " +
                             "ORDER BY c.name")) {
            statement.setString(1, athleteId);
            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    names.add(resultSet.getString("name"));
                }
            }
        }
        return names;
    }

    /** What shows instead of a deleted person's name in a finished competition's weekly winners. */
    public static final String FORMER_MEMBER_NAME = "Former member";

    /**
     * Deletes everything stored about one person, in one transaction (all or nothing): their activities and scores in every
     * competition, chat messages, profile text, audit log, invitations sent to or by them, sign-in identity and the athlete record.
     * Competitions only they were in are deleted too (never the default competition 1). Their name in stored weekly winners
     * becomes {@link #FORMER_MEMBER_NAME}; for live competitions the winners are rebuilt from the remaining people each night.
     */
    public void deleteAccountData(String athleteId, String userId, String email) throws SQLException {
        try (Connection connection = ds.getConnection()) {
            connection.setAutoCommit(false);
            try {
                String fullName = null;
                String athleteEmail = null;
                try (PreparedStatement select = connection.prepareStatement("SELECT firstname, lastname, email FROM athletes WHERE id = ?")) {
                    select.setString(1, athleteId);
                    try (ResultSet resultSet = select.executeQuery()) {
                        if (resultSet.next()) {
                            fullName = (String.valueOf(resultSet.getString("firstname")) + " " + String.valueOf(resultSet.getString("lastname")));
                            athleteEmail = resultSet.getString("email");
                        }
                    }
                }
                List<String> emails = new ArrayList<>();
                for (String candidate : new String[]{email, athleteEmail}) {
                    if (candidate != null && !candidate.isBlank() && !emails.contains(candidate.trim().toLowerCase())) {
                        emails.add(candidate.trim().toLowerCase());
                    }
                }

                // 1. Their name in stored weekly winners (competitions they were in).
                if (fullName != null) {
                    for (String column : new String[]{"distance_winner_name", "percent_winner_name"}) {
                        try (PreparedStatement update = connection.prepareStatement(
                                "UPDATE competition_honour_roll SET " + column + " = ? WHERE " + column + " = ? " +
                                        "AND competition_id IN (SELECT competition_id FROM competition_athlete WHERE athlete_id = ?)")) {
                            update.setString(1, FORMER_MEMBER_NAME);
                            update.setString(2, fullName);
                            update.setString(3, athleteId);
                            update.executeUpdate();
                        }
                    }
                }

                // 2. Competitions nobody else was ever in (except the default one) go away with them.
                List<Long> onlyTheirs = new ArrayList<>();
                try (PreparedStatement select = connection.prepareStatement(
                        "SELECT me.competition_id FROM competition_athlete me WHERE me.athlete_id = ? AND me.competition_id <> 1 " +
                                "AND NOT EXISTS (SELECT 1 FROM competition_athlete o WHERE o.competition_id = me.competition_id AND o.athlete_id <> me.athlete_id)")) {
                    select.setString(1, athleteId);
                    try (ResultSet resultSet = select.executeQuery()) {
                        while (resultSet.next()) {
                            onlyTheirs.add(resultSet.getLong(1));
                        }
                    }
                }

                // 3. Their rows in every competition (activities, weekly and summary stats and sick weeks follow by cascade).
                executeDelete(connection, "DELETE FROM competition_athlete WHERE athlete_id = ?", athleteId);
                for (Long competitionId : onlyTheirs) {
                    try (PreparedStatement delete = connection.prepareStatement("DELETE FROM competitions WHERE id = ?")) {
                        delete.setLong(1, competitionId);
                        delete.executeUpdate();
                    }
                }

                // 4. Everything else keyed by them.
                executeDelete(connection, "DELETE FROM zenbot_messages WHERE athlete_id = ?", athleteId);
                executeDelete(connection, "DELETE FROM athlete_profile_blurb WHERE athlete_id = ?", athleteId);
                executeDelete(connection, "DELETE FROM athlete_audit_log WHERE athlete_id = ?", athleteId);
                executeDelete(connection, "DELETE FROM competition_creation_log WHERE athlete_id = ?", athleteId);
                executeDelete(connection, "DELETE FROM past_participant_hidden WHERE owner_athlete_id = ? OR hidden_user_id = ?", athleteId, userId == null ? "" : userId);

                // 5. Invitations sent by them or to them, and the log of invitation emails.
                if (userId != null && !userId.isBlank()) {
                    executeDelete(connection, "DELETE FROM competition_invitation WHERE invited_by_user_id = ? OR invited_user_id = ?", userId, userId);
                    executeDelete(connection, "DELETE FROM invite_send_log WHERE sender_user_id = ?", userId);
                }
                for (String address : emails) {
                    executeDelete(connection, "DELETE FROM competition_invitation WHERE invited_email_normalized = ?", address);
                    executeDelete(connection, "DELETE FROM invite_send_log WHERE LOWER(recipient_email) = ?", address);
                }

                // 6. Sign-in identity, user, and finally the athlete record.
                executeDelete(connection, "DELETE ai FROM auth_identities ai JOIN app_users u ON u.id = ai.user_id WHERE u.athlete_id = ? OR u.id = ?",
                        athleteId, userId == null ? "" : userId);
                executeDelete(connection, "DELETE FROM app_users WHERE athlete_id = ? OR id = ?", athleteId, userId == null ? "" : userId);
                executeDelete(connection, "DELETE FROM athletes WHERE id = ?", athleteId);

                connection.commit();
            } catch (SQLException | RuntimeException e) {
                connection.rollback();
                throw e;
            } finally {
                connection.setAutoCommit(true);
            }
        }
    }

    private static void executeDelete(Connection connection, String sql, String... parameters) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            for (int i = 0; i < parameters.length; i++) {
                statement.setString(i + 1, parameters[i]);
            }
            statement.executeUpdate();
        }
    }

    public void joinCompetition(long competitionId, String athleteId, double startingGoal) throws SQLException {
        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "INSERT INTO competition_athlete (competition_id, athlete_id, role, starting_goal, status) VALUES (?, ?, 'member', ?, 'active') " +
                                "ON DUPLICATE KEY UPDATE status = 'active', starting_goal = VALUES(starting_goal)"
                )
        ) {
            statement.setLong(1, competitionId);
            statement.setString(2, athleteId);
            statement.setDouble(3, startingGoal);
            statement.executeUpdate();
        }
    }

    public void leaveCompetition(long competitionId, String athleteId) throws SQLException {
        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "UPDATE competition_athlete SET status = 'left' WHERE competition_id = ? AND athlete_id = ? AND status = 'active'"
                )
        ) {
            statement.setLong(1, competitionId);
            statement.setString(2, athleteId);
            statement.executeUpdate();
        }
    }

    public void endCompetition(long competitionId, String athleteId) throws SQLException {
        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "UPDATE competitions c " +
                                "JOIN competition_athlete ca ON ca.competition_id = c.id " +
                                "SET c.status = 'ended' " +
                                "WHERE c.id = ? AND ca.athlete_id = ? AND ca.role = 'admin' AND ca.status = 'active'"
                )
        ) {
            statement.setLong(1, competitionId);
            statement.setString(2, athleteId);
            statement.executeUpdate();
        }
    }

    public void deleteCompetition(long competitionId, String athleteId) throws SQLException {
        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "UPDATE competitions c " +
                                "JOIN competition_athlete ca ON ca.competition_id = c.id " +
                                "SET c.status = 'deleted' " +
                                "WHERE c.id = ? AND ca.athlete_id = ? AND ca.role = 'admin' AND ca.status = 'active'"
                )
        ) {
            statement.setLong(1, competitionId);
            statement.setString(2, athleteId);
            statement.executeUpdate();
        }
    }

    public long ensureCompetitionAthlete(String athleteId, Double startingGoal) throws SQLException {
        try (
                Connection connection = ds.getConnection();
                PreparedStatement insert = connection.prepareStatement(
                        "INSERT INTO competition_athlete (competition_id, athlete_id, role, starting_goal, status) " +
                                "VALUES (1, ?, ?, ?, 'active') " +
                                "ON DUPLICATE KEY UPDATE starting_goal = VALUES(starting_goal)",
                        Statement.RETURN_GENERATED_KEYS
                )
        ) {
            insert.setString(1, athleteId);
            insert.setString(2, isFirstCompetitionAthlete(connection) ? "admin" : "member");
            insert.setDouble(3, startingGoal == null ? 0.0 : startingGoal);
            insert.executeUpdate();
        }

        try (
                Connection connection = ds.getConnection();
                PreparedStatement select = connection.prepareStatement(
                        "SELECT id FROM competition_athlete WHERE competition_id = 1 AND athlete_id = ?"
                )
        ) {
            select.setString(1, athleteId);
            try (ResultSet resultSet = select.executeQuery()) {
                if (resultSet.next()) {
                    return resultSet.getLong("id");
                }
            }
        }
        throw new SQLException("Unable to find competition_athlete for athlete " + athleteId);
    }

    public Long findActiveCompetitionAthleteId(String athleteId) throws SQLException {
        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "SELECT ca.id " +
                                "FROM competition_athlete ca " +
                                "JOIN competitions c ON c.id = ca.competition_id " +
                                "WHERE ca.athlete_id = ? AND ca.status = 'active' AND c.status = 'active' " +
                                "AND c.start_timestamp <= ? " +
                                "AND (c.end_timestamp IS NULL OR c.end_timestamp >= ?) " +
                                "ORDER BY c.start_timestamp DESC, ca.id DESC LIMIT 1"
                )
        ) {
            long now = Instant.now().getEpochSecond();
            statement.setString(1, athleteId);
            statement.setLong(2, now);
            statement.setLong(3, now);
            try (ResultSet resultSet = statement.executeQuery()) {
                if (resultSet.next()) {
                    return resultSet.getLong("id");
                }
            }
        }
        return null;
    }

    public Long findActiveCompetitionId(String athleteId) throws SQLException {
        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "SELECT ca.competition_id " +
                                "FROM competition_athlete ca " +
                                "JOIN competitions c ON c.id = ca.competition_id " +
                                "WHERE ca.athlete_id = ? AND ca.status = 'active' AND c.status = 'active' " +
                                "AND c.start_timestamp <= ? " +
                                "AND (c.end_timestamp IS NULL OR c.end_timestamp >= ?) " +
                                "ORDER BY c.start_timestamp DESC, ca.id DESC LIMIT 1"
                )
        ) {
            long now = Instant.now().getEpochSecond();
            statement.setString(1, athleteId);
            statement.setLong(2, now);
            statement.setLong(3, now);
            try (ResultSet resultSet = statement.executeQuery()) {
                if (resultSet.next()) {
                    return resultSet.getLong("competition_id");
                }
            }
        }
        return null;
    }

    private boolean isFirstCompetitionAthlete(Connection connection) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("SELECT COUNT(*) FROM competition_athlete WHERE competition_id = 1")) {
            try (ResultSet resultSet = statement.executeQuery()) {
                return resultSet.next() && resultSet.getInt(1) == 0;
            }
        }
    }

    public boolean hasActiveCompetitionMembership(String athleteId) throws SQLException {
        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "SELECT 1 FROM competition_athlete ca " +
                                "JOIN competitions c ON c.id = ca.competition_id " +
                                "WHERE ca.athlete_id = ? AND ca.status = 'active' AND c.status = 'active' " +
                                "AND c.start_timestamp <= ? " +
                                "AND (c.end_timestamp IS NULL OR c.end_timestamp >= ?) LIMIT 1"
                )
        ) {
            long now = Instant.now().getEpochSecond();
            statement.setString(1, athleteId);
            statement.setLong(2, now);
            statement.setLong(3, now);
            try (ResultSet resultSet = statement.executeQuery()) {
                return resultSet.next();
            }
        }
    }

    public List<CompetitionSummaryView> listCurrentActiveCompetitions(String athleteId) throws SQLException {
        List<CompetitionSummaryView> competitions = new ArrayList<>();
        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "SELECT c.id, c.name, c.timezone, c.start_timestamp, c.end_timestamp, c.status " +
                                "FROM competition_athlete ca " +
                                "JOIN competitions c ON c.id = ca.competition_id " +
                                "WHERE ca.athlete_id = ? AND ca.status = 'active' AND c.status = 'active' " +
                                "AND c.start_timestamp <= ? AND (c.end_timestamp IS NULL OR c.end_timestamp >= ?) " +
                                "ORDER BY c.start_timestamp DESC, ca.id DESC"
                )
        ) {
            long now = Instant.now().getEpochSecond();
            statement.setString(1, athleteId);
            statement.setLong(2, now);
            statement.setLong(3, now);
            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    competitions.add(new CompetitionSummaryView(
                            resultSet.getLong("id"),
                            resultSet.getString("name"),
                            resultSet.getString("timezone"),
                            resultSet.getLong("start_timestamp"),
                            getNullableLong(resultSet, "end_timestamp"),
                            resultSet.getString("status")
                    ));
                }
            }
        }
        return competitions;
    }

    public List<CompetitionSummaryView> listAvailableCompetitions(String athleteId) throws SQLException {
        List<CompetitionSummaryView> competitions = new ArrayList<>();
        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "SELECT DISTINCT c.id, c.name, c.timezone, c.start_timestamp, c.end_timestamp, c.status " +
                                "FROM competitions c " +
                                "LEFT JOIN competition_athlete ca ON ca.competition_id = c.id AND ca.athlete_id = ? " +
                                "WHERE c.status = 'active' AND (" +
                                "(ca.athlete_id IS NOT NULL AND ca.status = 'left') OR " +
                                "EXISTS (" +
                                "SELECT 1 FROM competition_invitation ci " +
                                "WHERE ci.competition_id = c.id AND ci.status = 'pending' AND (" +
                                "(ci.invited_user_id = ? AND ci.invited_user_id IS NOT NULL) OR " +
                                "(ci.invited_email_normalized = LOWER((SELECT u.email FROM app_users u WHERE u.id = ?)) AND ci.invited_email_normalized IS NOT NULL) OR " +
                                "(ci.invited_email_normalized = LOWER((SELECT a.email FROM athletes a WHERE a.id = ?)) AND ci.invited_email_normalized IS NOT NULL)" +
                                ")" +
                                ")" +
                                ") " +
                                "ORDER BY c.start_timestamp ASC, c.id ASC"
                )
        ) {
            statement.setString(1, athleteId);
            statement.setString(2, athleteId);
            statement.setString(3, athleteId);
            statement.setString(4, athleteId);
            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    competitions.add(new CompetitionSummaryView(
                            resultSet.getLong("id"),
                            resultSet.getString("name"),
                            resultSet.getString("timezone"),
                            resultSet.getLong("start_timestamp"),
                            getNullableLong(resultSet, "end_timestamp"),
                            resultSet.getString("status")
                    ));
                }
            }
        }
        return competitions;
    }

    public CompetitionSummaryView findUpcomingCompetition(String athleteId) throws SQLException {
        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "SELECT c.id, c.name, c.timezone, c.start_timestamp, c.end_timestamp, c.status " +
                                "FROM competition_athlete ca " +
                                "JOIN competitions c ON c.id = ca.competition_id " +
                                "WHERE ca.athlete_id = ? AND ca.status = 'active' AND c.status = 'active' AND c.start_timestamp > ? " +
                                "ORDER BY c.start_timestamp ASC, ca.id ASC LIMIT 1"
                )
        ) {
            statement.setString(1, athleteId);
            statement.setLong(2, Instant.now().getEpochSecond());
            try (ResultSet resultSet = statement.executeQuery()) {
                if (resultSet.next()) {
                    return new CompetitionSummaryView(
                            resultSet.getLong("id"),
                            resultSet.getString("name"),
                            resultSet.getString("timezone"),
                            resultSet.getLong("start_timestamp"),
                            getNullableLong(resultSet, "end_timestamp"),
                            resultSet.getString("status")
                    );
                }
            }
        }
        return null;
    }

    public List<CompetitionSummaryView> listUpcomingCompetitions(String athleteId) throws SQLException {
        List<CompetitionSummaryView> competitions = new ArrayList<>();
        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "SELECT c.id, c.name, c.timezone, c.start_timestamp, c.end_timestamp, c.status " +
                                "FROM competition_athlete ca " +
                                "JOIN competitions c ON c.id = ca.competition_id " +
                                "WHERE ca.athlete_id = ? AND ca.status = 'active' AND c.status = 'active' AND c.start_timestamp > ? " +
                                "ORDER BY c.start_timestamp ASC, ca.id ASC"
                )
        ) {
            statement.setString(1, athleteId);
            statement.setLong(2, Instant.now().getEpochSecond());
            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    competitions.add(new CompetitionSummaryView(
                            resultSet.getLong("id"),
                            resultSet.getString("name"),
                            resultSet.getString("timezone"),
                            resultSet.getLong("start_timestamp"),
                            getNullableLong(resultSet, "end_timestamp"),
                            resultSet.getString("status")
                    ));
                }
            }
        }
        return competitions;
    }

    public List<CompetitionSummaryView> listPastCompetitions(String athleteId) throws SQLException {
        List<CompetitionSummaryView> competitions = new ArrayList<>();
        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "SELECT c.id, c.name, c.timezone, c.start_timestamp, c.end_timestamp, c.status " +
                                "FROM competition_athlete ca " +
                                "JOIN competitions c ON c.id = ca.competition_id " +
                                "WHERE ca.athlete_id = ? AND ca.status = 'active' AND c.status = 'active' AND c.end_timestamp IS NOT NULL AND c.end_timestamp < ? " +
                                "ORDER BY c.end_timestamp DESC, ca.id DESC"
                )
        ) {
            statement.setString(1, athleteId);
            statement.setLong(2, Instant.now().getEpochSecond());
            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    competitions.add(new CompetitionSummaryView(
                            resultSet.getLong("id"),
                            resultSet.getString("name"),
                            resultSet.getString("timezone"),
                            resultSet.getLong("start_timestamp"),
                            getNullableLong(resultSet, "end_timestamp"),
                            resultSet.getString("status")
                    ));
                }
            }
        }
        return competitions;
    }

    public List<CompetitionSummaryView> listDeletedCompetitions(String athleteId) throws SQLException {
        List<CompetitionSummaryView> competitions = new ArrayList<>();
        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "SELECT c.id, c.name, c.timezone, c.start_timestamp, c.end_timestamp, c.status " +
                                "FROM competition_athlete ca " +
                                "JOIN competitions c ON c.id = ca.competition_id " +
                                "WHERE ca.athlete_id = ? AND ca.status IN ('active', 'left') AND c.status IN ('ended', 'deleted') " +
                                "ORDER BY c.start_timestamp ASC, ca.id ASC"
                )
        ) {
            statement.setString(1, athleteId);
            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    competitions.add(new CompetitionSummaryView(
                            resultSet.getLong("id"),
                            resultSet.getString("name"),
                            resultSet.getString("timezone"),
                            resultSet.getLong("start_timestamp"),
                            getNullableLong(resultSet, "end_timestamp"),
                            resultSet.getString("status")
                    ));
                }
            }
        }
        return competitions;
    }

    public CompetitionSummaryView findCompetitionSummary(long competitionId) throws SQLException {
        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "SELECT id, name, timezone, start_timestamp, end_timestamp, status FROM competitions WHERE id = ? LIMIT 1"
                )
        ) {
            statement.setLong(1, competitionId);
            try (ResultSet resultSet = statement.executeQuery()) {
                if (resultSet.next()) {
                    return new CompetitionSummaryView(
                            resultSet.getLong("id"),
                            resultSet.getString("name"),
                            resultSet.getString("timezone"),
                            resultSet.getLong("start_timestamp"),
                            getNullableLong(resultSet, "end_timestamp"),
                            resultSet.getString("status")
                    );
                }
            }
        }
        return null;
    }

    public boolean isCompetitionAdmin(long competitionId, String athleteId) throws SQLException {
        if (athleteId == null || athleteId.isBlank()) {
            return false;
        }
        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "SELECT 1 FROM competition_athlete WHERE competition_id = ? AND athlete_id = ? AND role = 'admin' AND status = 'active' LIMIT 1"
                )
        ) {
            statement.setLong(1, competitionId);
            statement.setString(2, athleteId);
            try (ResultSet resultSet = statement.executeQuery()) {
                return resultSet.next();
            }
        }
    }

    public int countCompetitionAdmins(long competitionId) throws SQLException {
        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "SELECT COUNT(*) FROM competition_athlete WHERE competition_id = ? AND role = 'admin' AND status = 'active'"
                )
        ) {
            statement.setLong(1, competitionId);
            try (ResultSet resultSet = statement.executeQuery()) {
                return resultSet.next() ? resultSet.getInt(1) : 0;
            }
        }
    }

    public boolean hasActiveCompetitionInvitationForEmail(long competitionId, String normalizedEmail) throws SQLException {
        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "SELECT 1 FROM competition_invitation WHERE competition_id = ? AND invited_email_normalized = ? AND status = 'pending' LIMIT 1"
                )
        ) {
            statement.setLong(1, competitionId);
            statement.setString(2, normalizedEmail);
            try (ResultSet resultSet = statement.executeQuery()) {
                return resultSet.next();
            }
        }
    }

    public boolean hasActiveCompetitionInvitationForUser(long competitionId, String invitedUserId) throws SQLException {
        if (invitedUserId == null || invitedUserId.isBlank()) {
            return false;
        }
        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "SELECT 1 FROM competition_invitation WHERE competition_id = ? AND invited_user_id = ? AND status = 'pending' LIMIT 1"
                )
        ) {
            statement.setLong(1, competitionId);
            statement.setString(2, invitedUserId);
            try (ResultSet resultSet = statement.executeQuery()) {
                return resultSet.next();
            }
        }
    }

    public long createCompetitionInvitation(long competitionId,
                                            String invitedEmail,
                                            String invitedUserId,
                                            String token,
                                            String invitedByUserId,
                                            Instant expiresAt) throws SQLException {
        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "INSERT INTO competition_invitation (competition_id, invited_email, invited_email_normalized, invited_user_id, token, status, invited_by_user_id, expires_at) VALUES (?, ?, ?, ?, ?, 'pending', ?, ?)",
                        Statement.RETURN_GENERATED_KEYS
                )
        ) {
            statement.setLong(1, competitionId);
            statement.setString(2, invitedEmail);
            statement.setString(3, invitedEmail == null ? null : invitedEmail.toLowerCase(java.util.Locale.ROOT));
            if (invitedUserId == null || invitedUserId.isBlank()) {
                statement.setNull(4, java.sql.Types.VARCHAR);
            } else {
                statement.setString(4, invitedUserId);
            }
            statement.setString(5, token);
            statement.setString(6, invitedByUserId);
            statement.setTimestamp(7, Timestamp.from(expiresAt));
            statement.executeUpdate();
            try (ResultSet resultSet = statement.getGeneratedKeys()) {
                if (resultSet.next()) {
                    return resultSet.getLong(1);
                }
            }
        }
        throw new SQLException("Unable to create competition invitation");
    }

    public CompetitionInvitationView findCompetitionInvitationByToken(String token) throws SQLException {
        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "SELECT ci.*, c.name AS competition_name, " +
                                "a.firstname AS invited_firstname, a.lastname AS invited_lastname, " +
                                "u.display_name AS invited_display_name " +
                                "FROM competition_invitation ci " +
                                "JOIN competitions c ON c.id = ci.competition_id " +
                                "LEFT JOIN app_users u ON u.id = ci.invited_user_id " +
                                "LEFT JOIN athletes a ON a.user_id = u.id " +
                                "WHERE ci.token = ? LIMIT 1"
                )
        ) {
            statement.setString(1, token);
            try (ResultSet resultSet = statement.executeQuery()) {
                if (resultSet.next()) {
                    return mapInvitation(resultSet);
                }
            }
        }
        return null;
    }

    public CompetitionInvitationView findCompetitionInvitationByCompetitionAndToken(long competitionId, String token) throws SQLException {
        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "SELECT ci.*, c.name AS competition_name, " +
                                "a.firstname AS invited_firstname, a.lastname AS invited_lastname, " +
                                "u.display_name AS invited_display_name " +
                                "FROM competition_invitation ci " +
                                "JOIN competitions c ON c.id = ci.competition_id " +
                                "LEFT JOIN app_users u ON u.id = ci.invited_user_id " +
                                "LEFT JOIN athletes a ON a.user_id = u.id " +
                                "WHERE ci.competition_id = ? AND ci.token = ? LIMIT 1"
                )
        ) {
            statement.setLong(1, competitionId);
            statement.setString(2, token);
            try (ResultSet resultSet = statement.executeQuery()) {
                if (resultSet.next()) {
                    return mapInvitation(resultSet);
                }
            }
        }
        return null;
    }

    public CompetitionInvitationView findCompetitionInvitationById(long invitationId) throws SQLException {
        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "SELECT ci.*, c.name AS competition_name, " +
                                "a.firstname AS invited_firstname, a.lastname AS invited_lastname, " +
                                "u.display_name AS invited_display_name " +
                                "FROM competition_invitation ci " +
                                "JOIN competitions c ON c.id = ci.competition_id " +
                                "LEFT JOIN app_users u ON u.id = ci.invited_user_id " +
                                "LEFT JOIN athletes a ON a.user_id = u.id " +
                                "WHERE ci.id = ? LIMIT 1"
                )
        ) {
            statement.setLong(1, invitationId);
            try (ResultSet resultSet = statement.executeQuery()) {
                if (resultSet.next()) {
                    return mapInvitation(resultSet);
                }
            }
        }
        return null;
    }

    public List<CompetitionInvitationView> listPendingCompetitionInvitationsForCompetition(long competitionId) throws SQLException {
        List<CompetitionInvitationView> invitations = new ArrayList<>();
        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "SELECT ci.*, c.name AS competition_name, " +
                                "a.firstname AS invited_firstname, a.lastname AS invited_lastname, " +
                                "u.display_name AS invited_display_name " +
                                "FROM competition_invitation ci " +
                                "JOIN competitions c ON c.id = ci.competition_id " +
                                "LEFT JOIN app_users u ON u.id = ci.invited_user_id " +
                                "LEFT JOIN athletes a ON a.user_id = u.id " +
                                "WHERE ci.competition_id = ? AND ci.status = 'pending' " +
                                "ORDER BY ci.created_at DESC, ci.id DESC"
                )
        ) {
            statement.setLong(1, competitionId);
            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    invitations.add(mapInvitation(resultSet));
                }
            }
        }
        return invitations;
    }

    public List<CompetitionInvitationView> listPendingCompetitionInvitationsForUser(String userId, String email, String athleteId) throws SQLException {
        List<CompetitionInvitationView> invitations = new ArrayList<>();
        if ((userId == null || userId.isBlank()) && (email == null || email.isBlank()) && (athleteId == null || athleteId.isBlank())) {
            return invitations;
        }
        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "SELECT ci.*, c.name AS competition_name, " +
                                "a.firstname AS invited_firstname, a.lastname AS invited_lastname, " +
                                "u.display_name AS invited_display_name " +
                                "FROM competition_invitation ci " +
                                "JOIN competitions c ON c.id = ci.competition_id " +
                                "LEFT JOIN app_users u ON u.id = ci.invited_user_id " +
                                "LEFT JOIN athletes a ON a.user_id = u.id " +
                                "WHERE ci.status = 'pending' AND (" +
                                "(ci.invited_user_id = ? AND ? IS NOT NULL) OR " +
                                "(ci.invited_email_normalized = LOWER(?) AND ? IS NOT NULL) OR " +
                                "(ci.invited_email_normalized = LOWER(?) AND ? IS NOT NULL)" +
                                ") ORDER BY ci.created_at DESC, ci.id DESC"
                )
        ) {
            statement.setString(1, userId);
            statement.setString(2, userId);
            statement.setString(3, email);
            statement.setString(4, email);
            statement.setString(5, athleteId);
            statement.setString(6, athleteId);
            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    invitations.add(mapInvitation(resultSet));
                }
            }
        }
        return invitations;
    }

    public List<CompetitionInviteCandidateView> searchCompetitionInviteCandidates(long competitionId, String query) throws SQLException {
        List<CompetitionInviteCandidateView> candidates = new ArrayList<>();
        String normalizedQuery = query == null ? "" : query.trim().toLowerCase(java.util.Locale.ROOT);
        if (normalizedQuery.isBlank()) {
            return candidates;
        }
        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "SELECT DISTINCT u.id AS user_id, a.id AS athlete_id, u.display_name, u.email, a.profile_medium, a.firstname, a.lastname, a.city, a.state, a.country, " +
                                "EXISTS(SELECT 1 FROM competition_athlete ca WHERE ca.competition_id = ? AND ca.athlete_id = a.id AND ca.status = 'active') AS already_in_competition " +
                                "FROM app_users u " +
                                "LEFT JOIN athletes a ON a.user_id = u.id OR (a.email IS NOT NULL AND LOWER(a.email) = LOWER(u.email)) " +
                                "WHERE (LOWER(u.display_name) LIKE ? OR LOWER(COALESCE(a.firstname, '')) LIKE ? OR LOWER(COALESCE(a.lastname, '')) LIKE ? " +
                                "OR (? <> '' AND (LOWER(u.email) = ? OR LOWER(a.email) = ?))) " +
                                "AND NOT EXISTS (SELECT 1 FROM competition_athlete ca2 WHERE ca2.competition_id = ? AND ca2.athlete_id = a.id AND ca2.status = 'active') " +
                                "ORDER BY already_in_competition ASC, COALESCE(u.display_name, CONCAT(a.firstname, ' ', a.lastname)) ASC"
                )
        ) {
            String like = "%" + normalizedQuery + "%";
            statement.setLong(1, competitionId);
            statement.setString(2, like);
            statement.setString(3, like);
            statement.setString(4, like);
            // An email address only matches when the WHOLE address is typed, so the search cannot be used to discover who is registered.
            String exactEmail = normalizedQuery.contains("@") ? normalizedQuery : "";
            statement.setString(5, exactEmail);
            statement.setString(6, exactEmail);
            statement.setString(7, exactEmail);
            statement.setLong(8, competitionId);
            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    String displayName = resultSet.getString("display_name");
                    if (displayName == null || displayName.isBlank() || displayName.contains("@")) {
                        // Some accounts have their email address saved as the display name; never show that to other people.
                        displayName = (resultSet.getString("firstname") == null ? "" : resultSet.getString("firstname"))
                                + " "
                                + (resultSet.getString("lastname") == null ? "" : resultSet.getString("lastname"));
                        displayName = displayName.trim();
                        if (displayName.isEmpty() || displayName.contains("@")) {
                            displayName = "Frankies Bootcamp athlete";
                        }
                    }
                    candidates.add(new CompetitionInviteCandidateView(
                            resultSet.getString("user_id"),
                            resultSet.getString("athlete_id"),
                            displayName,
                            resultSet.getString("email"),
                            resultSet.getString("profile_medium"),
                            resultSet.getString("city"),
                            resultSet.getString("state"),
                            resultSet.getString("country"),
                            resultSet.getBoolean("already_in_competition")
                    ));
                }
            }
        }
        return candidates;
    }

    /**
     * Everyone (except the person themselves) who was in any OTHER competition that this athlete was also in: one row per
     * person per shared competition, newest competition first. Limited to the athlete's own past competitions on purpose:
     * it is a shortcut list, not a way to browse everyone on the site. The service makes it distinct and sorted.
     */
    public List<com.frankies.bootcamp.model.PastParticipantRow> listPastParticipantRows(long currentCompetitionId, String athleteId) throws SQLException {
        List<com.frankies.bootcamp.model.PastParticipantRow> rows = new ArrayList<>();
        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "SELECT u.id AS user_id, a.id AS athlete_id, u.display_name, a.firstname, a.lastname, COALESCE(u.email, a.email) AS email, " +
                                "a.profile_medium, a.city, a.state, a.country, c.id AS competition_id, c.name AS competition_name, c.start_timestamp " +
                                "FROM competition_athlete mine " +
                                "JOIN competition_athlete other ON other.competition_id = mine.competition_id AND other.athlete_id <> mine.athlete_id " +
                                "JOIN competitions c ON c.id = other.competition_id " +
                                "JOIN athletes a ON a.id = other.athlete_id " +
                                "JOIN app_users u ON u.athlete_id = a.id OR a.user_id = u.id " +
                                "WHERE mine.athlete_id = ? AND mine.competition_id <> ? " +
                                "ORDER BY c.start_timestamp DESC, c.id DESC LIMIT 2000"
                )
        ) {
            statement.setString(1, athleteId);
            statement.setLong(2, currentCompetitionId);
            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    rows.add(new com.frankies.bootcamp.model.PastParticipantRow(
                            resultSet.getString("user_id"),
                            resultSet.getString("athlete_id"),
                            resultSet.getString("display_name"),
                            resultSet.getString("firstname"),
                            resultSet.getString("lastname"),
                            resultSet.getString("email"),
                            resultSet.getString("profile_medium"),
                            resultSet.getString("city"),
                            resultSet.getString("state"),
                            resultSet.getString("country"),
                            resultSet.getLong("competition_id"),
                            resultSet.getString("competition_name"),
                            resultSet.getLong("start_timestamp")
                    ));
                }
            }
        }
        return rows;
    }

    /** The address and athlete of a known user, looked up on the server so the browser never has to send (or see) an email. */
    public com.frankies.bootcamp.model.UserContact findUserContact(String userId) throws SQLException {
        if (userId == null || userId.isBlank()) {
            return null;
        }
        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "SELECT COALESCE(u.email, a.email) AS email, a.id AS athlete_id FROM app_users u " +
                                "LEFT JOIN athletes a ON a.id = u.athlete_id OR a.user_id = u.id WHERE u.id = ? LIMIT 1"
                )
        ) {
            statement.setString(1, userId);
            try (ResultSet resultSet = statement.executeQuery()) {
                return resultSet.next()
                        ? new com.frankies.bootcamp.model.UserContact(resultSet.getString("email"), resultSet.getString("athlete_id"))
                        : null;
            }
        }
    }

    public void acceptCompetitionInvitation(long invitationId, String athleteId, double startingGoal) throws SQLException {
        try (Connection connection = ds.getConnection()) {
            connection.setAutoCommit(false);
            try {
                CompetitionInvitationView invitation = findCompetitionInvitationById(invitationId);
                if (invitation == null) {
                    throw new SQLException("Invitation not found");
                }
                try (PreparedStatement statement = connection.prepareStatement(
                        "INSERT INTO competition_athlete (competition_id, athlete_id, role, starting_goal, status) VALUES (?, ?, 'member', ?, 'active') " +
                                "ON DUPLICATE KEY UPDATE status = 'active', starting_goal = VALUES(starting_goal)"
                )) {
                    statement.setLong(1, invitation.getCompetitionId());
                    statement.setString(2, athleteId);
                    statement.setDouble(3, startingGoal);
                    statement.executeUpdate();
                }
                try (PreparedStatement statement = connection.prepareStatement(
                        "UPDATE competition_invitation SET status = 'accepted', accepted_at = CURRENT_TIMESTAMP WHERE id = ?"
                )) {
                    statement.setLong(1, invitationId);
                    statement.executeUpdate();
                }
                connection.commit();
            } catch (SQLException e) {
                connection.rollback();
                throw e;
            } finally {
                connection.setAutoCommit(true);
            }
        }
    }

    public void declineCompetitionInvitation(long invitationId) throws SQLException {
        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "UPDATE competition_invitation SET status = 'declined', declined_at = CURRENT_TIMESTAMP WHERE id = ? AND status = 'pending'"
                )
        ) {
            statement.setLong(1, invitationId);
            statement.executeUpdate();
        }
    }

    public boolean deleteCompetitionInvitation(long invitationId) throws SQLException {
        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "DELETE FROM competition_invitation WHERE id = ? AND status = 'pending'"
                )
        ) {
            statement.setLong(1, invitationId);
            return statement.executeUpdate() > 0;
        }
    }

    public void expireCompetitionInvitation(long invitationId) throws SQLException {
        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "UPDATE competition_invitation SET status = 'expired' WHERE id = ? AND status = 'pending'"
                )
        ) {
            statement.setLong(1, invitationId);
            statement.executeUpdate();
        }
    }

    public boolean athleteBelongsToCompetition(String athleteId, long competitionId) throws SQLException {
        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "SELECT 1 FROM competition_athlete WHERE athlete_id = ? AND competition_id = ? AND status = 'active' LIMIT 1"
                )
        ) {
            statement.setString(1, athleteId);
            statement.setLong(2, competitionId);
            try (ResultSet resultSet = statement.executeQuery()) {
                return resultSet.next();
            }
        }
    }

    public Long findCompetitionAthleteId(String athleteId, long competitionId) throws SQLException {
        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "SELECT id FROM competition_athlete WHERE athlete_id = ? AND competition_id = ? AND status = 'active' LIMIT 1"
                )
        ) {
            statement.setString(1, athleteId);
            statement.setLong(2, competitionId);
            try (ResultSet resultSet = statement.executeQuery()) {
                if (resultSet.next()) {
                    return resultSet.getLong("id");
                }
            }
        }
        return null;
    }

    /** For display: competition id to a label such as "Run, Walk and Road ride", only for competitions that narrowed the sports. */
    public java.util.Map<Long, String> getEligibleSportLabels(java.util.Collection<Long> competitionIds) throws SQLException {
        java.util.Map<Long, String> labels = new java.util.HashMap<>();
        if (competitionIds == null || competitionIds.isEmpty()) {
            return labels;
        }
        String placeholders = competitionIds.stream().map(id -> "?").collect(java.util.stream.Collectors.joining(","));
        try (Connection connection = ds.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT id, eligible_sports FROM competitions WHERE eligible_sports IS NOT NULL AND id IN (" + placeholders + ")")) {
            int index = 1;
            for (Long id : competitionIds) {
                statement.setLong(index++, id);
            }
            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    labels.put(resultSet.getLong(1), com.frankies.bootcamp.sport.EligibleSports.label(resultSet.getString(2)));
                }
            }
        }
        return labels;
    }

    public CompetitionAthleteConfig getCompetitionAthleteConfig(long competitionAthleteId) throws SQLException {
        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "SELECT ca.competition_id, ca.starting_goal, c.start_timestamp, c.end_timestamp, c.timezone, c.eligible_sports " +
                                "FROM competition_athlete ca " +
                                "JOIN competitions c ON c.id = ca.competition_id " +
                                "WHERE ca.id = ?"
                )
        ) {
            statement.setLong(1, competitionAthleteId);
            try (ResultSet resultSet = statement.executeQuery()) {
                if (resultSet.next()) {
                    return new CompetitionAthleteConfig(
                            resultSet.getLong("competition_id"),
                            resultSet.getDouble("starting_goal"),
                            resultSet.getLong("start_timestamp"),
                            getNullableLong(resultSet, "end_timestamp"),
                            resultSet.getString("timezone"),
                            com.frankies.bootcamp.sport.EligibleSports.parse(resultSet.getString("eligible_sports"))
                    );
                }
            }
        }
        throw new SQLException("Unable to find competition_athlete config " + competitionAthleteId);
    }

    public Set<Integer> listCompetitionSickWeeks(long competitionAthleteId) throws SQLException {
        Set<Integer> sickWeeks = new HashSet<>();
        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "SELECT week_number FROM competition_athlete_sick_week WHERE competition_athlete_id = ?"
                )
        ) {
            statement.setLong(1, competitionAthleteId);
            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    sickWeeks.add(resultSet.getInt("week_number"));
                }
            }
        }
        return sickWeeks;
    }

    public void setCompetitionSickWeek(long competitionId,
                                       String athleteId,
                                       int weekNumber,
                                       boolean sick,
                                       String markedByUserId) throws SQLException {
        if (weekNumber < 1) {
            throw new SQLException("Week number must be greater than zero");
        }
        if (sick) {
            try (
                    Connection connection = ds.getConnection();
                    PreparedStatement statement = connection.prepareStatement(
                            "INSERT INTO competition_athlete_sick_week (competition_athlete_id, week_number, marked_by_user_id) " +
                                    "SELECT ca.id, ?, ? FROM competition_athlete ca " +
                                    "WHERE ca.competition_id = ? AND ca.athlete_id = ? AND ca.status = 'active' " +
                                    "ON DUPLICATE KEY UPDATE marked_at = CURRENT_TIMESTAMP, marked_by_user_id = VALUES(marked_by_user_id)"
                    )
            ) {
                statement.setInt(1, weekNumber);
                statement.setString(2, markedByUserId);
                statement.setLong(3, competitionId);
                statement.setString(4, athleteId);
                statement.executeUpdate();
            }
            return;
        }

        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "DELETE casw FROM competition_athlete_sick_week casw " +
                                "JOIN competition_athlete ca ON ca.id = casw.competition_athlete_id " +
                                "WHERE ca.competition_id = ? AND ca.athlete_id = ? AND casw.week_number = ?"
                )
        ) {
            statement.setLong(1, competitionId);
            statement.setString(2, athleteId);
            statement.setInt(3, weekNumber);
            statement.executeUpdate();
        }
    }

    public void replacePersistentCompetitionState(long competitionAthleteId,
                                                  List<PersistentActivityProcessService.PersistentActivityDetailRow> activityRows,
                                                  List<PersistentActivityProcessService.PersistentWeeklyRow> weeklyRows,
                                                  PersistentActivityProcessService.PersistentSummaryRow summaryRow,
                                                  Map<String, PersistentActivityProcessService.PersistentSummarySportRow> summarySportRows) throws SQLException {
        try (Connection connection = ds.getConnection()) {
            deletePersistentCompetitionState(connection, competitionAthleteId);
            insertActivityRows(connection, competitionAthleteId, activityRows);
            Map<Integer, Long> weeklyIds = insertWeeklyRows(connection, competitionAthleteId, weeklyRows);
            insertWeeklySportRows(connection, weeklyRows, weeklyIds);
            long summaryId = insertSummaryRow(connection, competitionAthleteId, summaryRow);
            insertSummarySportRows(connection, summaryId, summarySportRows);
        }
    }

    public void replaceCompetitionHonourRoll(long competitionId,
                                             Map<Integer, PersistentActivityProcessService.PersistentHonourRollRow> honourRollRows) throws SQLException {
        try (Connection connection = ds.getConnection()) {
            try (PreparedStatement delete = connection.prepareStatement(
                    "DELETE FROM competition_honour_roll WHERE competition_id = ?")) {
                delete.setLong(1, competitionId);
                delete.executeUpdate();
            }

            try (PreparedStatement insert = connection.prepareStatement(
                    "INSERT INTO competition_honour_roll (competition_id, week_number, distance_winner_name, distance_winner_value, percent_winner_name, percent_winner_value) VALUES (?, ?, ?, ?, ?, ?)")) {
                for (PersistentActivityProcessService.PersistentHonourRollRow row : honourRollRows.values()) {
                    insert.setLong(1, competitionId);
                    insert.setInt(2, row.weekNumber());
                    insert.setString(3, row.distanceWinnerName());
                    insert.setDouble(4, row.distanceWinnerValue());
                    insert.setString(5, row.percentWinnerName());
                    insert.setDouble(6, row.percentWinnerValue());
                    insert.addBatch();
                }
                insert.executeBatch();
            }
        }
    }

    public Map<String, HashMap<String, Double>> getPersistentLeaderboardSummaries(long competitionId) throws SQLException {
        HashMap<String, Double> currentWeekPercentageOfGoalSummary = new HashMap<>();
        HashMap<String, Double> currentYearlyScoreSummary = new HashMap<>();

        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "SELECT a.firstname, cs.score_to_date, cs.latest_week_percent_of_goal " +
                                "FROM competition_summary cs " +
                                "JOIN competition_athlete ca ON ca.id = cs.competition_athlete_id " +
                                "JOIN athletes a ON a.id = ca.athlete_id " +
                                "WHERE ca.competition_id = ? AND ca.status = 'active'"
                )
        ) {
            statement.setLong(1, competitionId);
            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    String firstname = resultSet.getString("firstname");
                    currentYearlyScoreSummary.put(firstname, resultSet.getDouble("score_to_date"));
                    currentWeekPercentageOfGoalSummary.put(firstname, resultSet.getDouble("latest_week_percent_of_goal"));
                }
            }
        }

        Map<String, HashMap<String, Double>> summaries = new HashMap<>();
        summaries.put(com.frankies.bootcamp.constant.BootcampConstants.currentWeekPercentageOfGoalSummary, sortByValue(currentWeekPercentageOfGoalSummary));
        summaries.put(com.frankies.bootcamp.constant.BootcampConstants.currentYearlyScoreSummary, sortByValue(currentYearlyScoreSummary));
        return summaries;
    }

    public HashMap<Integer, HashMap<String, Double>> getPersistentHonourRollTotalDistance(long competitionId) throws SQLException {
        return getPersistentHonourRollMap(competitionId, true);
    }

    public HashMap<Integer, HashMap<String, Double>> getPersistentHonourRollPercentageOfGoal(long competitionId) throws SQLException {
        return getPersistentHonourRollMap(competitionId, false);
    }

    public HashMap<Integer, HashMap<String, Double>> calculatePersistentHonourRollMap(long competitionId, boolean distance) throws SQLException {
        HashMap<Integer, HashMap<String, Double>> results = new HashMap<>();
        String valueColumn = distance ? "cws.total_distance" : "cws.total_percent_of_goal";

        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "SELECT cws.week_number, CONCAT(a.firstname, ' ', a.lastname) AS athlete_name, " + valueColumn + " AS winner_value " +
                                "FROM competition_weekly_stats cws " +
                                "JOIN competition_athlete ca ON ca.id = cws.competition_athlete_id " +
                                "JOIN athletes a ON a.id = ca.athlete_id " +
                                "WHERE ca.competition_id = ? AND ca.status = 'active' " +
                                "ORDER BY cws.week_number ASC, winner_value DESC"
                )
        ) {
            statement.setLong(1, competitionId);
            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    int weekNumber = resultSet.getInt("week_number");
                    if (results.containsKey(weekNumber)) {
                        continue;
                    }
                    HashMap<String, Double> winner = new LinkedHashMap<>();
                    winner.put(resultSet.getString("athlete_name"), resultSet.getDouble("winner_value"));
                    results.put(weekNumber, winner);
                }
            }
        }

        return results;
    }

    public List<PersistentActivityProcessService.PersistentActivityDetailRow> getPersistentActivityRows(String athleteId) throws SQLException {
        List<PersistentActivityProcessService.PersistentActivityDetailRow> rows = new ArrayList<>();
        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "SELECT cad.week_number, cad.strava_activity_id, cad.sport_type, cad.original_distance, cad.original_duration, cad.calculated_distance " +
                                "FROM competition_activity_detail cad " +
                                "JOIN competition_athlete ca ON ca.id = cad.competition_athlete_id " +
                                "WHERE ca.competition_id = 1 AND ca.athlete_id = ? " +
                                "ORDER BY cad.week_number ASC, cad.strava_activity_id ASC"
                )
        ) {
            statement.setString(1, athleteId);
            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    rows.add(new PersistentActivityProcessService.PersistentActivityDetailRow(
                            resultSet.getInt("week_number"),
                            resultSet.getLong("strava_activity_id"),
                            resultSet.getString("sport_type"),
                            getNullableDouble(resultSet, "original_distance"),
                            getNullableDouble(resultSet, "original_duration"),
                            resultSet.getDouble("calculated_distance")
                    ));
                }
            }
        }
        return rows;
    }

    public Map<Integer, WeeklyPerformance> getPersistentAthleteHistory(String athleteId, long competitionId) throws SQLException {
        Map<Integer, WeeklyPerformance> history = new LinkedHashMap<>();
        Map<Integer, Long> weeklyIds = new HashMap<>();

        try (
                Connection connection = ds.getConnection();
                PreparedStatement weeklyStatement = connection.prepareStatement(
                        "SELECT cws.id, cws.week_number, cws.week_goal, cws.total_distance, cws.total_percent_of_goal, cws.week_goal_achievement_score, cws.week_progression_bonus, cws.week_score, cws.average_weekly_score, cws.is_sick " +
                                "FROM competition_weekly_stats cws " +
                                "JOIN competition_athlete ca ON ca.id = cws.competition_athlete_id " +
                                "WHERE ca.competition_id = ? AND ca.athlete_id = ? " +
                                "ORDER BY cws.week_number ASC"
                )
        ) {
            weeklyStatement.setLong(1, competitionId);
            weeklyStatement.setString(2, athleteId);
            try (ResultSet resultSet = weeklyStatement.executeQuery()) {
                while (resultSet.next()) {
                    int weekNumber = resultSet.getInt("week_number");
                    WeeklyPerformance week = new WeeklyPerformance(
                            "Week" + weekNumber,
                            0L,
                            resultSet.getDouble("week_goal"),
                            -1.0
                    );
                    week.setPersistedValues(
                            resultSet.getDouble("total_distance"),
                            resultSet.getDouble("total_percent_of_goal"),
                            resultSet.getDouble("week_goal_achievement_score"),
                            resultSet.getDouble("week_progression_bonus"),
                            resultSet.getDouble("week_score"),
                            resultSet.getDouble("average_weekly_score"),
                            resultSet.getBoolean("is_sick")
                    );
                    history.put(weekNumber, week);
                    weeklyIds.put(weekNumber, resultSet.getLong("id"));
                }
            }

            try (PreparedStatement sportStatement = connection.prepareStatement(
                    "SELECT cwss.competition_weekly_stats_id, cwss.sport_type, cwss.activity_count, cwss.calculated_distance_total, cwss.original_distance_total, cwss.original_duration_total " +
                            "FROM competition_weekly_sport_stats cwss " +
                            "JOIN competition_weekly_stats cws ON cws.id = cwss.competition_weekly_stats_id " +
                            "JOIN competition_athlete ca ON ca.id = cws.competition_athlete_id " +
                            "WHERE ca.competition_id = ? AND ca.athlete_id = ?"
            )) {
                sportStatement.setLong(1, competitionId);
                sportStatement.setString(2, athleteId);
                try (ResultSet resultSet = sportStatement.executeQuery()) {
                    while (resultSet.next()) {
                        long weeklyStatsId = resultSet.getLong("competition_weekly_stats_id");
                        Integer weekNumber = weeklyIds.entrySet().stream()
                                .filter(entry -> entry.getValue().equals(weeklyStatsId))
                                .map(Map.Entry::getKey)
                                .findFirst()
                                .orElse(null);
                        if (weekNumber == null) {
                            continue;
                        }

                        WeeklyPerformance week = history.get(weekNumber);
                        if (week == null) {
                            continue;
                        }

                        week.setPersistedSportTotals(
                                resultSet.getString("sport_type"),
                                resultSet.getInt("activity_count"),
                                resultSet.getDouble("calculated_distance_total"),
                                getNullableDouble(resultSet, "original_distance_total"),
                                getNullableDouble(resultSet, "original_duration_total")
                        );
                    }
                }
            }
        }

        return history;
    }

    public Map<Integer, WeeklyPerformance> getPersistentAthleteHistory(String athleteId) throws SQLException {
        Long competitionId = findActiveCompetitionId(athleteId);
        if (competitionId == null) {
            return new LinkedHashMap<>();
        }
        return getPersistentAthleteHistory(athleteId, competitionId);
    }

    public PersistentAthleteSummarySnapshot getPersistentAthleteSummarySnapshot(String athleteId) throws SQLException {
        Long competitionId = findActiveCompetitionId(athleteId);
        if (competitionId == null) {
            return null;
        }
        return getPersistentAthleteSummarySnapshot(athleteId, competitionId);
    }

    public PersistentAthleteSummarySnapshot getPersistentAthleteSummarySnapshot(String athleteId, long competitionId) throws SQLException {
        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "SELECT a.firstname, cs.distance_to_date, cs.score_to_date, cs.original_weekly_goal " +
                                "FROM competition_summary cs " +
                                "JOIN competition_athlete ca ON ca.id = cs.competition_athlete_id " +
                                "JOIN athletes a ON a.id = ca.athlete_id " +
                                "WHERE ca.competition_id = ? AND ca.athlete_id = ?"
                )
        ) {
            statement.setLong(1, competitionId);
            statement.setString(2, athleteId);
            try (ResultSet resultSet = statement.executeQuery()) {
                if (resultSet.next()) {
                    return new PersistentAthleteSummarySnapshot(
                            resultSet.getString("firstname"),
                            resultSet.getDouble("distance_to_date"),
                            resultSet.getDouble("score_to_date"),
                            resultSet.getDouble("original_weekly_goal")
                    );
                }
            }
        }

        return null;
    }

    public Map<String, Double> getPersistentSummarySportTotals(String athleteId) throws SQLException {
        Long competitionId = findActiveCompetitionId(athleteId);
        if (competitionId == null) {
            return new LinkedHashMap<>();
        }
        return getPersistentSummarySportTotals(athleteId, competitionId);
    }

    public Map<String, Double> getPersistentSummarySportTotals(String athleteId, long competitionId) throws SQLException {
        Map<String, Double> sportTotals = new LinkedHashMap<>();
        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "SELECT css.sport_type, css.calculated_distance_total " +
                                "FROM competition_summary_sport_stats css " +
                                "JOIN competition_summary cs ON cs.id = css.competition_summary_id " +
                                "JOIN competition_athlete ca ON ca.id = cs.competition_athlete_id " +
                                "WHERE ca.competition_id = ? AND ca.athlete_id = ? " +
                                "ORDER BY css.calculated_distance_total DESC, css.sport_type ASC"
                )
        ) {
            statement.setLong(1, competitionId);
            statement.setString(2, athleteId);
            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    sportTotals.put(resultSet.getString("sport_type"), resultSet.getDouble("calculated_distance_total"));
                }
            }
        }
        return sportTotals;
    }

    public List<PerformanceResponse> getPersistentPerformanceList(long competitionId) throws SQLException {
        List<PerformanceResponse> performances = new ArrayList<>();

        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "SELECT a.id, a.firstname, a.lastname, a.email, cs.distance_to_date, cs.score_to_date, cs.original_weekly_goal " +
                                "FROM competition_summary cs " +
                                "JOIN competition_athlete ca ON ca.id = cs.competition_athlete_id " +
                                "JOIN athletes a ON a.id = ca.athlete_id " +
                                "WHERE ca.competition_id = ? AND ca.status = 'active'"
                )
        ) {
            statement.setLong(1, competitionId);
            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    BootcampAthlete athlete = new BootcampAthlete();
                    athlete.setId(resultSet.getString("id"));
                    athlete.setFirstname(resultSet.getString("firstname"));
                    athlete.setLastname(resultSet.getString("lastname"));
                    athlete.setEmail(resultSet.getString("email"));
                    athlete.setGoal(resultSet.getDouble("original_weekly_goal"));

                    PerformanceResponse performance = new PerformanceResponse();
                    performance.setAthlete(athlete);
                    performance.setDistanceToDate(resultSet.getDouble("distance_to_date"));
                    performance.setScoreToDate(resultSet.getDouble("score_to_date"));

                    Map<Integer, WeeklyPerformance> history = getPersistentAthleteHistory(athlete.getId(), competitionId);
                    for (Map.Entry<Integer, WeeklyPerformance> entry : history.entrySet()) {
                        performance.addWeeklyPerformance(entry.getValue(), entry.getKey());
                    }
                    for (WeeklyPerformance week : history.values()) {
                        for (Map.Entry<String, Double> sportEntry : week.getSports().entrySet()) {
                            performance.getSports().merge(sportEntry.getKey(), sportEntry.getValue(), Double::sum);
                        }
                    }

                    performances.add(performance);
                }
            }
        }

        return performances;
    }

    public record PersistentAthleteSummarySnapshot(
            String athleteFirstName,
            double distanceToDate,
            double scoreToDate,
            double originalWeeklyGoal
    ) {
    }

    public record CompetitionAthleteConfig(
            long competitionId,
            double startingGoal,
            long startTimestamp,
            Long endTimestamp,
            String timezone,
            java.util.Set<String> eligibleSports
    ) {
        public CompetitionAthleteConfig(long competitionId, double startingGoal, long startTimestamp, Long endTimestamp, String timezone) {
            this(competitionId, startingGoal, startTimestamp, endTimestamp, timezone, null);
        }

        /** Whether an activity of this sport counts in the competition (all sports count unless the competition narrowed it). */
        public boolean allows(String sportType) {
            return com.frankies.bootcamp.sport.EligibleSports.allows(eligibleSports, sportType);
        }

    }

    public void replacePersistentCompetitionStateWithActivities(long competitionAthleteId,
                                                                List<PersistentActivityProcessService.PersistentActivityDetailRow> activityRows,
                                                                List<PersistentActivityProcessService.PersistentWeeklyRow> weeklyRows,
                                                                PersistentActivityProcessService.PersistentSummaryRow summaryRow,
                                                                Map<String, PersistentActivityProcessService.PersistentSummarySportRow> summarySportRows) throws SQLException {
        try (Connection connection = ds.getConnection()) {
            deletePersistentCompetitionDerivedState(connection, competitionAthleteId);
            insertActivityRows(connection, competitionAthleteId, activityRows);
            Map<Integer, Long> weeklyIds = insertWeeklyRows(connection, competitionAthleteId, weeklyRows);
            insertWeeklySportRows(connection, weeklyRows, weeklyIds);
            long summaryId = insertSummaryRow(connection, competitionAthleteId, summaryRow);
            insertSummarySportRows(connection, summaryId, summarySportRows);
        }
    }

    public void addPersistentActivityRow(String athleteId,
                                         PersistentActivityProcessService.PersistentActivityDetailRow row) throws SQLException {
        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "INSERT INTO competition_activity_detail (competition_athlete_id, week_number, strava_activity_id, sport_type, original_distance, original_duration, calculated_distance) " +
                                "SELECT ca.id, ?, ?, ?, ?, ?, ? FROM competition_athlete ca WHERE ca.competition_id = 1 AND ca.athlete_id = ? " +
                                "ON DUPLICATE KEY UPDATE week_number = VALUES(week_number), sport_type = VALUES(sport_type), original_distance = VALUES(original_distance), original_duration = VALUES(original_duration), calculated_distance = VALUES(calculated_distance)"
                )
        ) {
            statement.setInt(1, row.weekNumber());
            statement.setLong(2, row.stravaActivityId());
            statement.setString(3, row.sportType());
            if (row.originalDistance() == null) statement.setNull(4, java.sql.Types.DOUBLE); else statement.setDouble(4, row.originalDistance());
            if (row.originalDuration() == null) statement.setNull(5, java.sql.Types.DOUBLE); else statement.setDouble(5, row.originalDuration());
            statement.setDouble(6, row.calculatedDistance());
            statement.setString(7, athleteId);
            statement.executeUpdate();
        }
    }

    public void deletePersistentActivityRow(String athleteId, long activityId) throws SQLException {
        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "DELETE cad FROM competition_activity_detail cad " +
                                "JOIN competition_athlete ca ON ca.id = cad.competition_athlete_id " +
                                "WHERE ca.competition_id = 1 AND ca.athlete_id = ? AND cad.strava_activity_id = ?"
                )
        ) {
            statement.setString(1, athleteId);
            statement.setLong(2, activityId);
            statement.executeUpdate();
        }
    }

    private HashMap<Integer, HashMap<String, Double>> getPersistentHonourRollMap(long competitionId, boolean distance) throws SQLException {
        HashMap<Integer, HashMap<String, Double>> results = new HashMap<>();
        String nameColumn = distance ? "distance_winner_name" : "percent_winner_name";
        String valueColumn = distance ? "distance_winner_value" : "percent_winner_value";

        try (
                Connection connection = ds.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        "SELECT week_number, " + nameColumn + " AS winner_name, " + valueColumn + " AS winner_value " +
                                "FROM competition_honour_roll WHERE competition_id = ? ORDER BY week_number ASC"
                )
        ) {
            statement.setLong(1, competitionId);
            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    HashMap<String, Double> winner = new LinkedHashMap<>();
                    winner.put(resultSet.getString("winner_name"), resultSet.getDouble("winner_value"));
                    results.put(resultSet.getInt("week_number"), winner);
                }
            }
        }
        return results;
    }

    private HashMap<String, Double> sortByValue(HashMap<String, Double> map) {
        return ActivityProcessService.entriesSortedByValues(map).stream()
                .collect(java.util.stream.Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue, (left, right) -> left, LinkedHashMap::new));
    }

    private Double getNullableDouble(ResultSet resultSet, String columnName) throws SQLException {
        double value = resultSet.getDouble(columnName);
        return resultSet.wasNull() ? null : value;
    }

    private Instant getNullableInstant(ResultSet resultSet, String columnName) throws SQLException {
        Timestamp timestamp = resultSet.getTimestamp(columnName);
        return timestamp == null ? null : timestamp.toInstant();
    }

    private Long getNullableLong(ResultSet resultSet, String columnName) throws SQLException {
        long value = resultSet.getLong(columnName);
        return resultSet.wasNull() ? null : value;
    }

    private CompetitionInvitationView mapInvitation(ResultSet resultSet) throws SQLException {
        return new CompetitionInvitationView(
                resultSet.getLong("id"),
                resultSet.getLong("competition_id"),
                resultSet.getString("competition_name"),
                resultSet.getString("invited_email"),
                resultSet.getString("invited_user_id"),
                resultSet.getString("invited_firstname"),
                resultSet.getString("invited_lastname"),
                resultSet.getString("invited_display_name"),
                resultSet.getString("token"),
                resultSet.getString("status"),
                resultSet.getString("invited_by_user_id"),
                getNullableInstant(resultSet, "created_at"),
                getNullableInstant(resultSet, "updated_at"),
                getNullableInstant(resultSet, "expires_at"),
                getNullableInstant(resultSet, "accepted_at"),
                getNullableInstant(resultSet, "declined_at")
        );
    }

    private void deletePersistentCompetitionDerivedState(Connection connection, long competitionAthleteId) throws SQLException {
        try (PreparedStatement deleteSummary = connection.prepareStatement(
                "DELETE css FROM competition_summary_sport_stats css JOIN competition_summary cs ON css.competition_summary_id = cs.id WHERE cs.competition_athlete_id = ?")) {
            deleteSummary.setLong(1, competitionAthleteId);
            deleteSummary.executeUpdate();
        }
        try (PreparedStatement deleteSummary = connection.prepareStatement("DELETE FROM competition_summary WHERE competition_athlete_id = ?")) {
            deleteSummary.setLong(1, competitionAthleteId);
            deleteSummary.executeUpdate();
        }
        try (PreparedStatement deleteWeeklySport = connection.prepareStatement(
                "DELETE cwss FROM competition_weekly_sport_stats cwss JOIN competition_weekly_stats cws ON cwss.competition_weekly_stats_id = cws.id WHERE cws.competition_athlete_id = ?")) {
            deleteWeeklySport.setLong(1, competitionAthleteId);
            deleteWeeklySport.executeUpdate();
        }
        try (PreparedStatement deleteWeekly = connection.prepareStatement("DELETE FROM competition_weekly_stats WHERE competition_athlete_id = ?")) {
            deleteWeekly.setLong(1, competitionAthleteId);
            deleteWeekly.executeUpdate();
        }
    }

    private void deletePersistentCompetitionState(Connection connection, long competitionAthleteId) throws SQLException {
        deletePersistentCompetitionDerivedState(connection, competitionAthleteId);
        try (PreparedStatement deleteActivity = connection.prepareStatement("DELETE FROM competition_activity_detail WHERE competition_athlete_id = ?")) {
            deleteActivity.setLong(1, competitionAthleteId);
            deleteActivity.executeUpdate();
        }
    }

    private void insertActivityRows(Connection connection,
                                    long competitionAthleteId,
                                    List<PersistentActivityProcessService.PersistentActivityDetailRow> activityRows) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO competition_activity_detail (competition_athlete_id, week_number, strava_activity_id, sport_type, original_distance, original_duration, calculated_distance) " +
                        "VALUES (?, ?, ?, ?, ?, ?, ?)")) {
            for (PersistentActivityProcessService.PersistentActivityDetailRow row : activityRows) {
                statement.setLong(1, competitionAthleteId);
                statement.setInt(2, row.weekNumber());
                statement.setLong(3, row.stravaActivityId());
                statement.setString(4, row.sportType());
                if (row.originalDistance() == null) statement.setNull(5, java.sql.Types.DOUBLE); else statement.setDouble(5, row.originalDistance());
                if (row.originalDuration() == null) statement.setNull(6, java.sql.Types.DOUBLE); else statement.setDouble(6, row.originalDuration());
                statement.setDouble(7, row.calculatedDistance());
                statement.addBatch();
            }
            statement.executeBatch();
        }
    }

    private Map<Integer, Long> insertWeeklyRows(Connection connection,
                                                        long competitionAthleteId,
                                                        List<PersistentActivityProcessService.PersistentWeeklyRow> weeklyRows) throws SQLException {
        Map<Integer, Long> ids = new HashMap<>();
        try (PreparedStatement statement = connection.prepareStatement(
                        "INSERT INTO competition_weekly_stats (competition_athlete_id, week_number, week_start_date, week_end_date, week_goal, total_distance, total_percent_of_goal, distance_left, week_goal_achievement_score, week_progression_bonus, week_score, average_weekly_score, is_sick, activities_summary_text) " +
                        "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                        Statement.RETURN_GENERATED_KEYS
        )) {
            for (PersistentActivityProcessService.PersistentWeeklyRow row : weeklyRows) {
                        statement.setLong(1, competitionAthleteId);
                        statement.setInt(2, row.weekNumber());
                        statement.setDate(3, Date.valueOf(row.weekStartDate()));
                        statement.setDate(4, Date.valueOf(row.weekEndDate()));
                        statement.setDouble(5, row.weekGoal());
                        statement.setDouble(6, row.totalDistance());
                        statement.setDouble(7, row.totalPercentOfGoal());
                        statement.setDouble(8, row.distanceLeft());
                        statement.setDouble(9, row.weekGoalAchievementScore());
                        statement.setDouble(10, row.weekProgressionBonus());
                        statement.setDouble(11, row.weekScore());
                        statement.setDouble(12, row.averageWeeklyScore());
                        statement.setBoolean(13, row.isSick());
                        statement.setString(14, row.activitiesSummaryText());
                        statement.executeUpdate();
                        try (ResultSet keys = statement.getGeneratedKeys()) {
                            if (keys.next()) {
                                ids.put(row.weekNumber(), keys.getLong(1));
                            } else {
                                throw new SQLException("Unable to insert competition_weekly_stats row for week " + row.weekNumber());
                            }
                        }
            }
        }
        return ids;
    }

    private void insertWeeklySportRows(Connection connection,
                                       List<PersistentActivityProcessService.PersistentWeeklyRow> weeklyRows,
                                       Map<Integer, Long> weeklyIds) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO competition_weekly_sport_stats (competition_weekly_stats_id, sport_type, activity_count, calculated_distance_total, original_distance_total, original_duration_total) VALUES (?, ?, ?, ?, ?, ?)")) {
            for (PersistentActivityProcessService.PersistentWeeklyRow weeklyRow : weeklyRows) {
                Long weeklyId = weeklyIds.get(weeklyRow.weekNumber());
                if (weeklyId == null) continue;
                for (PersistentActivityProcessService.PersistentWeeklySportRow sportRow : weeklyRow.sportRows().values()) {
                    statement.setLong(1, weeklyId);
                    statement.setString(2, sportRow.sportType());
                    statement.setInt(3, sportRow.activityCount());
                    statement.setDouble(4, sportRow.calculatedDistanceTotal());
                    if (sportRow.originalDistanceTotal() == null) statement.setNull(5, java.sql.Types.DOUBLE); else statement.setDouble(5, sportRow.originalDistanceTotal());
                    if (sportRow.originalDurationTotal() == null) statement.setNull(6, java.sql.Types.DOUBLE); else statement.setDouble(6, sportRow.originalDurationTotal());
                    statement.addBatch();
                }
            }
            statement.executeBatch();
        }
    }

    private long insertSummaryRow(Connection connection,
                                  long competitionAthleteId,
                                  PersistentActivityProcessService.PersistentSummaryRow summaryRow) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO competition_summary (competition_athlete_id, distance_to_date, score_to_date, current_week, current_week_goal, last_completed_week, original_weekly_goal, latest_week_score, latest_week_percent_of_goal) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                Statement.RETURN_GENERATED_KEYS
        )) {
            statement.setLong(1, competitionAthleteId);
            statement.setDouble(2, summaryRow.distanceToDate());
            statement.setDouble(3, summaryRow.scoreToDate());
            statement.setInt(4, summaryRow.currentWeek());
            statement.setDouble(5, summaryRow.currentWeekGoal());
            statement.setInt(6, summaryRow.lastCompletedWeek());
            statement.setDouble(7, summaryRow.originalWeeklyGoal());
            statement.setDouble(8, summaryRow.latestWeekScore());
            statement.setDouble(9, summaryRow.latestWeekPercentOfGoal());
            statement.executeUpdate();
            try (ResultSet keys = statement.getGeneratedKeys()) {
                if (keys.next()) {
                    return keys.getLong(1);
                }
            }
        }
        throw new SQLException("Unable to insert competition_summary row");
    }

    private void insertSummarySportRows(Connection connection,
                                        long summaryId,
                                        Map<String, PersistentActivityProcessService.PersistentSummarySportRow> summarySportRows) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO competition_summary_sport_stats (competition_summary_id, sport_type, activity_count, calculated_distance_total, original_distance_total, original_duration_total) VALUES (?, ?, ?, ?, ?, ?)")) {
            for (PersistentActivityProcessService.PersistentSummarySportRow row : summarySportRows.values()) {
                statement.setLong(1, summaryId);
                statement.setString(2, row.sportType());
                statement.setInt(3, row.activityCount());
                statement.setDouble(4, row.calculatedDistanceTotal());
                if (row.originalDistanceTotal() == null) statement.setNull(5, java.sql.Types.DOUBLE); else statement.setDouble(5, row.originalDistanceTotal());
                if (row.originalDurationTotal() == null) statement.setNull(6, java.sql.Types.DOUBLE); else statement.setDouble(6, row.originalDurationTotal());
                statement.addBatch();
            }
            statement.executeBatch();
        }
    }
}
