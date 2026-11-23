package com.frankies.bootcamp.rest;

import com.frankies.bootcamp.model.strava.StravaActivityResponse;
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WebhookGuardTest {

    @Test
    void anActivityStravaStillReturnsMeansADeleteOrHideEventIsFalse() {
        WebhookGuard.Visibility v = WebhookGuard.classify(StravaActivityResponse::new);
        assertEquals(WebhookGuard.Visibility.VISIBLE, v);
        assertFalse(WebhookGuard.removalIsGenuine(v));
    }

    @Test
    void notFoundOrForbiddenMeansGoneOrHidden() {
        assertEquals(WebhookGuard.Visibility.NOT_VISIBLE, WebhookGuard.classify(() -> null));
        assertEquals(WebhookGuard.Visibility.NOT_VISIBLE,
                WebhookGuard.classify(() -> { throw new IOException("Strava activity fetch failed, HTTP 403"); }));
        assertEquals(WebhookGuard.Visibility.NOT_VISIBLE,
                WebhookGuard.classify(() -> { throw new IOException("Strava activity fetch failed, HTTP 404"); }));
        assertTrue(WebhookGuard.removalIsGenuine(WebhookGuard.Visibility.NOT_VISIBLE));
    }

    @Test
    void rateLimitsAndOutagesAreNeverTreatedAsConfirmation() {
        for (String message : new String[]{"Strava activity fetch failed, HTTP 429", "Strava activity fetch failed, HTTP 500", "timeout", null}) {
            WebhookGuard.Visibility v = WebhookGuard.classify(() -> { throw new IOException(message); });
            assertEquals(WebhookGuard.Visibility.UNKNOWN, v, String.valueOf(message));
            assertFalse(WebhookGuard.removalIsGenuine(v));
        }
        assertEquals(WebhookGuard.Visibility.UNKNOWN, WebhookGuard.classify(() -> { throw new IllegalStateException("boom"); }));
    }

    @Test
    void verifyTokenMustBeConfiguredAndMatchExactly() {
        assertTrue(WebhookGuard.verifyTokenAccepted("s3cret", "s3cret"));
        assertFalse(WebhookGuard.verifyTokenAccepted("s3cret", "S3cret"));
        assertFalse(WebhookGuard.verifyTokenAccepted("s3cret", ""));
        assertFalse(WebhookGuard.verifyTokenAccepted("s3cret", null));
        // the old bug: an unset property defaulted to "" so an empty token was accepted
        assertFalse(WebhookGuard.verifyTokenAccepted("", ""));
        assertFalse(WebhookGuard.verifyTokenAccepted("   ", "   "));
        assertFalse(WebhookGuard.verifyTokenAccepted(null, null));
    }
}
