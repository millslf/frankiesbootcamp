package com.frankies.bootcamp.testmode;

import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Test mode: a fake Strava inside the app plus safety rails, so competitions, invitations and the rest of the
 * app can be exercised without real Strava accounts and without emailing strangers.
 *
 * <p>Turned on only by the BOOTCAMP_TEST_MODE system property. Never set it on production: the app refuses to start
 * in test mode unless the database name contains "test" or "uat" (see {@link TestModeGuard}).
 *
 * <p>Email: in test mode an email is only sent to addresses listed in BOOTCAMP_TEST_EMAIL_ALLOWLIST (comma
 * separated, for example your own plus-addressed inboxes). Anything else is suppressed and logged, so test users with
 * made-up addresses never cause bounces on your real sending domain.
 */
public final class TestMode {
    public static final String PROPERTY = "BOOTCAMP_TEST_MODE";
    public static final String EMAIL_ALLOWLIST_PROPERTY = "BOOTCAMP_TEST_EMAIL_ALLOWLIST";
    public static final String TEST_STRAVA_PREFIX = "/test-strava/";
    public static final String TEST_LOGIN_PATH = "/test-login";

    private TestMode() {
    }

    public static boolean enabled() {
        return Boolean.parseBoolean(System.getProperty(PROPERTY, "false"));
    }

    /** Test-only pages (fake Strava and the test login) are public, but only in test mode. */
    public static boolean isTestPath(String path) {
        return enabled() && path != null && (path.startsWith(TEST_STRAVA_PREFIX) || path.equals(TEST_LOGIN_PATH));
    }

    /** The fake Strava endpoints are public (the app calls them server to server) but only in test mode. */
    public static boolean isTestStravaPath(String path) {
        return enabled() && path != null && path.startsWith(TEST_STRAVA_PREFIX);
    }

    /** jdbc:mysql://host:3306/stravainfo_test?x=y gives "stravainfo_test". */
    static String databaseName(String jdbcUrl) {
        if (jdbcUrl == null) {
            return "";
        }
        int slashes = jdbcUrl.indexOf("//");
        int start = jdbcUrl.indexOf('/', slashes < 0 ? 0 : slashes + 2);
        if (start < 0) {
            return "";
        }
        String rest = jdbcUrl.substring(start + 1);
        int end = rest.indexOf('?');
        return (end < 0 ? rest : rest.substring(0, end)).trim().toLowerCase(Locale.ROOT);
    }

    /** Test mode may only run against a database whose name says it is not production. */
    public static boolean databaseLooksLikeTest(String jdbcUrl) {
        String name = databaseName(jdbcUrl);
        return name.contains("test") || name.contains("uat");
    }

    public static boolean emailAllowed(String to) {
        return emailAllowed(to, System.getProperty(EMAIL_ALLOWLIST_PROPERTY));
    }

    static boolean emailAllowed(String to, String allowlist) {
        if (to == null || to.isBlank() || allowlist == null || allowlist.isBlank()) {
            return false;
        }
        Set<String> allowed = Arrays.stream(allowlist.split(","))
                .map(s -> s.trim().toLowerCase(Locale.ROOT))
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toSet());
        return allowed.contains(to.trim().toLowerCase(Locale.ROOT));
    }
}
