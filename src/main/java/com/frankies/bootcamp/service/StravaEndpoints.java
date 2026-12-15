package com.frankies.bootcamp.service;

import com.frankies.bootcamp.testmode.TestMode;
import com.frankies.bootcamp.utils.WildflyUtils;
import jakarta.servlet.http.HttpServletRequest;
import org.wildfly.security.credential.store.CredentialStoreException;

import java.security.NoSuchAlgorithmException;

/**
 * Where the app talks to Strava. Normally the real Strava; in test mode the fake one inside this app
 * (STRAVA_API_BASE and STRAVA_AUTHORIZE_URL system properties point at /test-strava/).
 */
public final class StravaEndpoints {
    private static final String REAL_API_BASE = "https://www.strava.com/api/v3";
    private static final String REAL_AUTHORIZE_URL = "https://www.strava.com/oauth/authorize";
    /** The address Strava sends people back to in production (the Strava app is registered for this domain). */
    private static final String PRODUCTION_ORIGIN = "https://www.frankiesbootcamp.com";

    private StravaEndpoints() {
    }

    public static String apiBase() {
        String value = System.getProperty("STRAVA_API_BASE");
        String base = value == null || value.isBlank() ? REAL_API_BASE : value.trim();
        return base.replaceAll("/+$", "");
    }

    public static String authorizeUrl() {
        String value = System.getProperty("STRAVA_AUTHORIZE_URL");
        return value == null || value.isBlank() ? REAL_AUTHORIZE_URL : value.trim();
    }

    /**
     * Where an athlete's access is revoked. Real Strava: its oauth/deauthorize address. When STRAVA_API_BASE points at the fake
     * Strava (test mode) the fake's own endpoint is used, so a test can never revoke a real person's Strava access.
     */
    public static String deauthorizeUrl() {
        String explicit = System.getProperty("STRAVA_DEAUTHORIZE_URL");
        if (explicit != null && !explicit.isBlank()) {
            return explicit.trim();
        }
        String apiBaseProperty = System.getProperty("STRAVA_API_BASE");
        if (apiBaseProperty != null && !apiBaseProperty.isBlank()) {
            return apiBase() + "/oauth/deauthorize";
        }
        return "https://www.strava.com/oauth/deauthorize";
    }

    /** Client id/secret from the credential store. The fake Strava does not check them, so test mode needs no store. */
    public static String clientCredential(String alias) throws CredentialStoreException, NoSuchAlgorithmException {
        if (TestMode.enabled()) {
            return "test-" + alias;
        }
        return new WildflyUtils().giveMeAPass(alias);
    }

    /** Where the browser comes back to after authorizing: production's fixed address, or this server in test mode. */
    public static String appOrigin(HttpServletRequest request) {
        if (!TestMode.enabled() || request == null) {
            return PRODUCTION_ORIGIN;
        }
        StringBuilder origin = new StringBuilder(request.getScheme()).append("://").append(request.getServerName());
        int port = request.getServerPort();
        if (!(("http".equalsIgnoreCase(request.getScheme()) && port == 80) || ("https".equalsIgnoreCase(request.getScheme()) && port == 443))) {
            origin.append(':').append(port);
        }
        return origin.toString();
    }
}
