package com.frankies.bootcamp.testmode;

import java.util.UUID;

/**
 * Stateless fake OAuth tokens. They carry the athlete id (and the expiry for access tokens) so the fake Strava
 * needs no token table, and expired access tokens really do expire, which exercises the app's refresh path.
 *
 * <pre>
 *   authorization code  fc-&lt;athleteId&gt;
 *   access token        fa-&lt;athleteId&gt;-&lt;expiresAtEpochSeconds&gt;-&lt;nonce&gt;
 *   refresh token       fr-&lt;athleteId&gt;-&lt;nonce&gt;
 * </pre>
 */
final class TestStravaTokens {
    private TestStravaTokens() {
    }

    record AccessToken(long athleteId, long expiresAt) {
    }

    static String authCode(long athleteId) {
        return "fc-" + athleteId;
    }

    static Long athleteFromAuthCode(String code) {
        return numberAfterPrefix(code, "fc-", 2);
    }

    static String accessToken(long athleteId, long expiresAtEpochSeconds) {
        return "fa-" + athleteId + "-" + expiresAtEpochSeconds + "-" + nonce();
    }

    static AccessToken parseAccessToken(String bearer) {
        if (bearer == null || !bearer.startsWith("fa-")) {
            return null;
        }
        String[] parts = bearer.split("-");
        if (parts.length < 4) {
            return null;
        }
        try {
            return new AccessToken(Long.parseLong(parts[1]), Long.parseLong(parts[2]));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    static String refreshToken(long athleteId) {
        return "fr-" + athleteId + "-" + nonce();
    }

    static Long athleteFromRefreshToken(String token) {
        return numberAfterPrefix(token, "fr-", 3);
    }

    /** Pulls the Authorization header value out of "Bearer xyz". */
    static String bearer(String authorizationHeader) {
        if (authorizationHeader == null) {
            return null;
        }
        String trimmed = authorizationHeader.trim();
        return trimmed.regionMatches(true, 0, "Bearer ", 0, 7) ? trimmed.substring(7).trim() : null;
    }

    private static Long numberAfterPrefix(String value, String prefix, int minParts) {
        if (value == null || !value.startsWith(prefix)) {
            return null;
        }
        String[] parts = value.split("-");
        if (parts.length < Math.min(2, minParts)) {
            return null;
        }
        try {
            return Long.parseLong(parts[1]);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String nonce() {
        return UUID.randomUUID().toString().substring(0, 8);
    }
}
