package com.frankies.bootcamp.filter;

import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.annotation.WebFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.jboss.logging.Logger;

import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * CSRF defence for state-changing requests: a POST/PUT/PATCH/DELETE must come from this site.
 *
 * <p>Browsers attach the login cookie to every request, including ones another website triggers. Modern browsers
 * also say where a request came from (Sec-Fetch-Site, Origin, Referer), so we reject unsafe requests that came
 * from somewhere else. Requests that carry none of those headers cannot be browser-driven CSRF (a browser always
 * sends at least Origin on a cross-site POST), so they are allowed.
 *
 * <p>The Strava webhook is exempt: Strava posts to it from outside, and it has its own checks.
 * Extra allowed hosts (for example a www alias) can be listed in the CSRF_ALLOWED_HOSTS system property, comma separated.
 */
@WebFilter(urlPatterns = "/*")
public class OriginCheckFilter implements Filter {
    private static final Logger log = Logger.getLogger(OriginCheckFilter.class);
    private static final Set<String> SAFE_METHODS = Set.of("GET", "HEAD", "OPTIONS", "TRACE");
    private static final Set<String> EXEMPT_PATHS = Set.of("/api/strava/webhook");

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        HttpServletRequest req = (HttpServletRequest) request;
        HttpServletResponse resp = (HttpServletResponse) response;
        String path = req.getRequestURI().substring(req.getContextPath().length());

        if (!isAllowed(req.getMethod(), path, req.getHeader("Sec-Fetch-Site"), req.getHeader("Origin"),
                req.getHeader("Referer"), expectedHosts(req))) {
            log.warnf("Blocked cross-site %s %s (Sec-Fetch-Site=%s, Origin=%s)", req.getMethod(), path,
                    req.getHeader("Sec-Fetch-Site"), req.getHeader("Origin"));
            resp.sendError(HttpServletResponse.SC_FORBIDDEN, "Cross-site request blocked.");
            return;
        }
        chain.doFilter(request, response);
    }

    /** Pure decision logic, kept free of servlet types so it can be tested directly. */
    static boolean isAllowed(String method, String path, String secFetchSite, String origin, String referer,
                             List<String> expectedHosts) {
        if (method == null || SAFE_METHODS.contains(method.toUpperCase(Locale.ROOT)) || EXEMPT_PATHS.contains(path)) {
            return true;
        }
        if (secFetchSite != null && !secFetchSite.isBlank()) {
            String site = secFetchSite.trim().toLowerCase(Locale.ROOT);
            return site.equals("same-origin") || site.equals("none");
        }
        if (origin != null && !origin.isBlank()) {
            return hostMatches(origin, expectedHosts);
        }
        if (referer != null && !referer.isBlank()) {
            return hostMatches(referer, expectedHosts);
        }
        return true;
    }

    private static boolean hostMatches(String url, List<String> expectedHosts) {
        String authority;
        try {
            authority = URI.create(url.trim()).getAuthority();
        } catch (IllegalArgumentException e) {
            return false;
        }
        if (authority == null) {
            return false;   // for example the literal "null" origin
        }
        String actual = authority.toLowerCase(Locale.ROOT);
        for (String expected : expectedHosts) {
            if (expected != null && !expected.isBlank() && actual.equals(expected.trim().toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    private static List<String> expectedHosts(HttpServletRequest req) {
        List<String> hosts = new ArrayList<>();
        String forwarded = req.getHeader("X-Forwarded-Host");
        if (forwarded != null && !forwarded.isBlank()) {
            hosts.add(forwarded.split(",")[0].trim());
        }
        String host = req.getHeader("Host");
        if (host != null && !host.isBlank()) {
            hosts.add(host.trim());
        }
        String extra = System.getProperty("CSRF_ALLOWED_HOSTS", "");
        for (String item : extra.split(",")) {
            if (!item.isBlank()) {
                hosts.add(item.trim());
            }
        }
        return hosts;
    }
}
