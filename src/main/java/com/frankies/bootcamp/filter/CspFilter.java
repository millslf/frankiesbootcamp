package com.frankies.bootcamp.filter;

import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.annotation.WebFilter;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * Content Security Policy: the browser only runs scripts that carry this request's one-time nonce, so a script
 * injected through text (a name, a blurb) is refused even if escaping ever misses a spot.
 *
 * <p>Pages and servlets read the nonce with {@link #nonce(ServletRequest)} and put it on every {@code <script>} tag.
 * Mode comes from the CSP_MODE system property or environment variable: {@code report-only} (default: nothing is
 * blocked, the browser only logs violations), {@code enforce}, or {@code off}.
 */
@WebFilter(urlPatterns = "/*")
public class CspFilter implements Filter {
    public static final String NONCE_ATTRIBUTE = "cspNonce";
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final ThreadLocal<String> CURRENT = new ThreadLocal<>();

    /** The nonce of the request being handled on this thread, for code that builds script tags without the request at hand. */
    public static String currentNonce() {
        String value = CURRENT.get();
        return value == null ? "" : value;
    }

    /** The nonce for this request, or an empty string if the filter did not run (the tag then simply has an empty nonce). */
    public static String nonce(ServletRequest request) {
        Object value = request.getAttribute(NONCE_ATTRIBUTE);
        return value == null ? "" : value.toString();
    }

    static String policy(String nonce) {
        return "default-src 'self'; "
                + "script-src 'nonce-" + nonce + "' https://cdn.jsdelivr.net; "
                + "style-src 'self' 'unsafe-inline' https://cdn.jsdelivr.net https://fonts.googleapis.com; "
                + "font-src 'self' data: https://cdn.jsdelivr.net https://fonts.gstatic.com; "
                + "img-src 'self' data: https:; "
                + "connect-src 'self'; "
                + "worker-src 'self'; manifest-src 'self'; "
                + "object-src 'none'; base-uri 'self'; frame-ancestors 'self'";
    }

    static String mode() {
        String value = System.getProperty("CSP_MODE", System.getenv("CSP_MODE"));
        return value == null || value.isBlank() ? "report-only" : value.trim().toLowerCase();
    }

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        byte[] bytes = new byte[18];
        RANDOM.nextBytes(bytes);
        String nonce = Base64.getEncoder().encodeToString(bytes);
        request.setAttribute(NONCE_ATTRIBUTE, nonce);
        String mode = mode();
        if (response instanceof HttpServletResponse http && !"off".equals(mode)) {
            String header = "enforce".equals(mode) ? "Content-Security-Policy" : "Content-Security-Policy-Report-Only";
            http.setHeader(header, policy(nonce));
        }
        CURRENT.set(nonce);
        try {
            chain.doFilter(request, response);
        } finally {
            CURRENT.remove();
        }
    }
}
