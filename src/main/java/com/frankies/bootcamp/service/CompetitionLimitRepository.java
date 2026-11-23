package com.frankies.bootcamp.service;

import jakarta.annotation.PostConstruct;
import jakarta.enterprise.context.ApplicationScoped;
import org.jboss.logging.Logger;

import javax.naming.InitialContext;
import javax.naming.NamingException;
import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * JDBC storage for {@link CompetitionLimitService}.
 *
 * <p>The two log tables are append-only and deliberately have NO foreign keys: deleting a competition or a user must
 * never remove the record that counts against a limit. All windows use the database clock so they do not depend on
 * time zone settings.
 */
@ApplicationScoped
public class CompetitionLimitRepository implements CompetitionLimitService.LimitsRepository {
    private static final Logger log = Logger.getLogger(CompetitionLimitRepository.class);

    private DataSource ds;

    @PostConstruct
    void init() {
        try {
            ds = (DataSource) new InitialContext().lookup("java:jboss/strava");
            ensureTables();
        } catch (NamingException | SQLException e) {
            throw new IllegalStateException("Unable to prepare the competition limit tables", e);
        }
    }

    private void ensureTables() throws SQLException {
        try (Connection connection = ds.getConnection(); Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE IF NOT EXISTS competition_creation_log (" +
                    "id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, " +
                    "athlete_id VARCHAR(50) NOT NULL, " +
                    "competition_id BIGINT NOT NULL, " +
                    "created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP, " +
                    "INDEX idx_comp_creation_log_athlete (athlete_id, created_at)" +
                    ")");
            statement.execute("CREATE TABLE IF NOT EXISTS invite_send_log (" +
                    "id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, " +
                    "sender_user_id VARCHAR(50) NOT NULL, " +
                    "competition_id BIGINT NOT NULL, " +
                    "recipient_email VARCHAR(255) NOT NULL, " +
                    "sent_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP, " +
                    "INDEX idx_invite_log_sender (sender_user_id, sent_at), " +
                    "INDEX idx_invite_log_recipient (recipient_email, sent_at), " +
                    "INDEX idx_invite_log_sent (sent_at)" +
                    ")");
        }
    }

    @Override
    public int countLiveAdministeredCompetitions(String athleteId, long nowEpochSeconds) throws SQLException {
        return count("SELECT COUNT(DISTINCT c.id) FROM competitions c " +
                        "JOIN competition_athlete ca ON ca.competition_id = c.id " +
                        "WHERE ca.athlete_id = ? AND ca.role = 'admin' AND ca.status = 'active' " +
                        "AND c.status = 'active' AND (c.end_timestamp IS NULL OR c.end_timestamp > ?)",
                athleteId, nowEpochSeconds);
    }

    @Override
    public List<Long> competitionCreationAgesSeconds(String athleteId, Duration window) throws SQLException {
        List<Long> ages = new ArrayList<>();
        try (Connection connection = ds.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT TIMESTAMPDIFF(SECOND, created_at, NOW()) FROM competition_creation_log " +
                             "WHERE athlete_id = ? AND created_at >= NOW() - INTERVAL ? SECOND")) {
            statement.setString(1, athleteId);
            statement.setLong(2, window.getSeconds());
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    ages.add(rs.getLong(1));
                }
            }
        }
        return ages;
    }

    @Override
    public void logCompetitionCreated(String athleteId, long competitionId) throws SQLException {
        try (Connection connection = ds.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "INSERT INTO competition_creation_log (athlete_id, competition_id) VALUES (?, ?)")) {
            statement.setString(1, athleteId);
            statement.setLong(2, competitionId);
            statement.executeUpdate();
        }
    }

    @Override
    public int countActiveMembers(long competitionId) throws SQLException {
        return count("SELECT COUNT(*) FROM competition_athlete WHERE competition_id = ? AND status = 'active'", competitionId);
    }

    @Override
    public int countPendingInvitations(long competitionId) throws SQLException {
        return count("SELECT COUNT(*) FROM competition_invitation WHERE competition_id = ? AND status = 'pending' AND expires_at > NOW()",
                competitionId);
    }

    @Override
    public int countInvitesSentBy(String userId, Duration window) throws SQLException {
        return count("SELECT COUNT(*) FROM invite_send_log WHERE sender_user_id = ? AND sent_at >= NOW() - INTERVAL ? SECOND",
                userId, window.getSeconds());
    }

    @Override
    public int countInvitesSentToEmail(String normalizedEmail, Duration window) throws SQLException {
        return count("SELECT COUNT(*) FROM invite_send_log WHERE recipient_email = ? AND sent_at >= NOW() - INTERVAL ? SECOND",
                normalizedEmail, window.getSeconds());
    }

    @Override
    public int countInvitesSent(Duration window) throws SQLException {
        return count("SELECT COUNT(*) FROM invite_send_log WHERE sent_at >= NOW() - INTERVAL ? SECOND", window.getSeconds());
    }

    @Override
    public void logInviteSent(String userId, long competitionId, String normalizedEmail) throws SQLException {
        try (Connection connection = ds.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "INSERT INTO invite_send_log (sender_user_id, competition_id, recipient_email) VALUES (?, ?, ?)")) {
            statement.setString(1, userId);
            statement.setLong(2, competitionId);
            statement.setString(3, normalizedEmail);
            statement.executeUpdate();
        }
    }

    @Override
    public Long userAgeSeconds(String userId) throws SQLException {
        return age("SELECT TIMESTAMPDIFF(SECOND, created_at, NOW()) FROM app_users WHERE id = ?", userId);
    }

    @Override
    public Long athleteAccountAgeSeconds(String athleteId) throws SQLException {
        return age("SELECT TIMESTAMPDIFF(SECOND, MIN(created_at), NOW()) FROM app_users WHERE athlete_id = ?", athleteId);
    }

    private int count(String sql, Object... params) throws SQLException {
        try (Connection connection = ds.getConnection(); PreparedStatement statement = connection.prepareStatement(sql)) {
            bind(statement, params);
            try (ResultSet rs = statement.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    private Long age(String sql, String id) throws SQLException {
        try (Connection connection = ds.getConnection(); PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, id);
            try (ResultSet rs = statement.executeQuery()) {
                if (rs.next()) {
                    long value = rs.getLong(1);
                    return rs.wasNull() ? null : value;
                }
                return null;
            }
        }
    }

    private static void bind(PreparedStatement statement, Object... params) throws SQLException {
        for (int i = 0; i < params.length; i++) {
            Object value = params[i];
            if (value instanceof Long l) {
                statement.setLong(i + 1, l);
            } else if (value instanceof Integer n) {
                statement.setInt(i + 1, n);
            } else {
                statement.setString(i + 1, String.valueOf(value));
            }
        }
    }
}
