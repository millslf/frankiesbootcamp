package com.frankies.bootcamp.rest;

import com.frankies.bootcamp.model.strava.StravaActivityResponse;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Decisions for the Strava webhook, kept free of servlet/CDI types so they can be unit tested.
 *
 * <p>Strava does not sign webhook events, so an event is only a hint. For destructive events (delete, or an
 * activity turning private) we ask Strava, using the athlete's own token, whether the activity really is gone or
 * hidden before removing anything.
 */
final class WebhookGuard {
    private WebhookGuard() {
    }

    /** What Strava says about an activity when asked with the owner's token. */
    enum Visibility {
        /** Strava returned the activity: it exists and is readable, so a delete/hide event for it is false. */
        VISIBLE,
        /** 404 or 403: the activity is gone or not readable with our scope, which is what a real delete/hide looks like. */
        NOT_VISIBLE,
        /** Rate limit, server error or network failure: we cannot tell, so do not act on the event. */
        UNKNOWN
    }

    @FunctionalInterface
    interface ActivityFetch {
        StravaActivityResponse fetch() throws IOException;
    }

    static Visibility classify(ActivityFetch fetch) {
        try {
            return fetch.fetch() == null ? Visibility.NOT_VISIBLE : Visibility.VISIBLE;
        } catch (IOException e) {
            String message = e.getMessage() == null ? "" : e.getMessage();
            if (message.contains("HTTP 403") || message.contains("HTTP 404")) {
                return Visibility.NOT_VISIBLE;
            }
            return Visibility.UNKNOWN;
        } catch (RuntimeException e) {
            return Visibility.UNKNOWN;
        }
    }

    /** Remove an activity only when Strava confirms it is gone or hidden. */
    static boolean removalIsGenuine(Visibility visibility) {
        return visibility == Visibility.NOT_VISIBLE;
    }

    /**
     * The handshake token must be configured (non-blank) and match exactly. An unset STRAVA_VERIFY_TOKEN used to
     * default to the empty string, which made an empty token valid.
     */
    static boolean verifyTokenAccepted(String configured, String supplied) {
        if (configured == null || configured.isBlank() || supplied == null) {
            return false;
        }
        return MessageDigest.isEqual(configured.getBytes(StandardCharsets.UTF_8), supplied.getBytes(StandardCharsets.UTF_8));
    }
}
