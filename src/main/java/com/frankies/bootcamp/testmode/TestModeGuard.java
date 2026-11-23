package com.frankies.bootcamp.testmode;

import jakarta.annotation.PostConstruct;
import jakarta.ejb.Singleton;
import jakarta.ejb.Startup;
import org.jboss.logging.Logger;

import javax.naming.InitialContext;
import javax.sql.DataSource;
import java.sql.Connection;

/**
 * Runs once at startup. When test mode is on it makes sure we are NOT pointed at a production-looking database;
 * if we are, the deployment fails on purpose.
 */
@Singleton
@Startup
public class TestModeGuard {
    private static final Logger log = Logger.getLogger(TestModeGuard.class);

    @PostConstruct
    void check() {
        if (!TestMode.enabled()) {
            return;
        }
        String url;
        try {
            DataSource ds = (DataSource) new InitialContext().lookup("java:jboss/strava");
            try (Connection connection = ds.getConnection()) {
                url = connection.getMetaData().getURL();
            }
        } catch (Exception e) {
            throw new IllegalStateException("Test mode is on but the database could not be checked, refusing to start.", e);
        }
        if (!TestMode.databaseLooksLikeTest(url)) {
            throw new IllegalStateException("BOOTCAMP_TEST_MODE is on but the database (" + TestMode.databaseName(url)
                    + ") does not look like a test database (its name must contain \"test\" or \"uat\"). Refusing to start.");
        }
        log.warn("==================================================================");
        log.warn(" TEST MODE IS ON: fake Strava at /test-strava/, emails restricted");
        log.warn(" to " + System.getProperty(TestMode.EMAIL_ALLOWLIST_PROPERTY, "(nobody: all emails suppressed)"));
        log.warn(" database: " + TestMode.databaseName(url));
        log.warn("==================================================================");
    }
}
