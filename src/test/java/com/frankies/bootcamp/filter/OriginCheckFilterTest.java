package com.frankies.bootcamp.filter;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OriginCheckFilterTest {
    private static final List<String> HOSTS = List.of("frankiesbootcamp.com", "10.0.0.5:8080");

    private static boolean allowed(String method, String path, String fetchSite, String origin, String referer) {
        return OriginCheckFilter.isAllowed(method, path, fetchSite, origin, referer, HOSTS);
    }

    @Test
    void safeMethodsAreAlwaysAllowed() {
        assertTrue(allowed("GET", "/app", "cross-site", "https://evil.example", null));
        assertTrue(allowed("HEAD", "/app", null, "https://evil.example", null));
    }

    @Test
    void sameSitePostsAreAllowed() {
        assertTrue(allowed("POST", "/app/competition-setup", "same-origin", null, null));
        assertTrue(allowed("POST", "/app/competition-setup", null, "https://frankiesbootcamp.com", null));
        assertTrue(allowed("POST", "/app/competition-setup", null, null, "https://frankiesbootcamp.com/app?tab=insights"));
        assertTrue(allowed("POST", "/app/x", null, "http://10.0.0.5:8080", null));
        // typing the address directly gives Sec-Fetch-Site: none
        assertTrue(allowed("POST", "/app/x", "none", null, null));
    }

    @Test
    void crossSitePostsAreBlocked() {
        assertFalse(allowed("POST", "/app/manage-competitions", "cross-site", "https://evil.example", null));
        assertFalse(allowed("POST", "/app/manage-competitions", "same-site", "https://other.frankiesbootcamp.com", null));
        assertFalse(allowed("POST", "/app/manage-competitions", null, "https://evil.example", null));
        assertFalse(allowed("DELETE", "/app/x", null, null, "https://evil.example/page"));
    }

    @Test
    void lookAlikeAndNullOriginsAreBlocked() {
        assertFalse(allowed("POST", "/app/x", null, "https://frankiesbootcamp.com.evil.example", null));
        assertFalse(allowed("POST", "/app/x", null, "https://evilfrankiesbootcamp.com", null));
        assertFalse(allowed("POST", "/app/x", null, "null", null));
        assertFalse(allowed("POST", "/app/x", null, "not a url at all", null));
    }

    @Test
    void secFetchSiteWinsOverAForgedOrigin() {
        assertFalse(allowed("POST", "/app/x", "cross-site", "https://frankiesbootcamp.com", null));
    }

    @Test
    void requestsWithNoOriginHintsAreAllowedBecauseBrowsersAlwaysSendOne() {
        assertTrue(allowed("POST", "/app/x", null, null, null));
    }

    @Test
    void stravaWebhookIsExempt() {
        assertTrue(allowed("POST", "/api/strava/webhook", null, "https://www.strava.com", null));
        assertTrue(allowed("POST", "/api/strava/webhook", "cross-site", null, null));
        assertFalse(allowed("POST", "/api/strava/webhook/other", "cross-site", null, null));
    }
}
