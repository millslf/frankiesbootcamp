package com.frankies.bootcamp.filter;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CspFilterTest {

    @Test
    void policyOnlyAllowsScriptsWithTheNonceOrTheBootstrapCdn() {
        String policy = CspFilter.policy("abc123");
        assertTrue(policy.contains("script-src 'nonce-abc123' https://cdn.jsdelivr.net;"));
        assertFalse(policy.contains("script-src 'unsafe-inline'"), "inline scripts must not be allowed");
        assertFalse(policy.contains("'unsafe-eval'"));
        assertTrue(policy.contains("object-src 'none'"));
        assertTrue(policy.contains("base-uri 'self'"));
        assertTrue(policy.contains("worker-src 'self'"), "the installable app needs its service worker");
        assertTrue(policy.contains("manifest-src 'self'"));
    }

    @Test
    void defaultModeReportsButDoesNotBlock() {
        String old = System.getProperty("CSP_MODE");
        try {
            System.clearProperty("CSP_MODE");
            if (System.getenv("CSP_MODE") == null) {
                assertEquals("report-only", CspFilter.mode());
            }
            System.setProperty("CSP_MODE", "ENFORCE");
            assertEquals("enforce", CspFilter.mode());
        } finally {
            if (old == null) System.clearProperty("CSP_MODE"); else System.setProperty("CSP_MODE", old);
        }
    }
}
