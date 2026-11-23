package com.frankies.bootcamp.service;

import com.frankies.bootcamp.model.AuthenticatedUser;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Who may create/join competitions.
 *
 * <p>Controlled by the BOOTCAMP_COMPETITION_CREATORS system property (set it in WildFly, no rebuild needed):
 * <ul>
 *   <li>unset: the built-in list below (the original behaviour);</li>
 *   <li>a comma separated list of email addresses: only those people;</li>
 *   <li>{@code *}: everyone who is signed in.</li>
 * </ul>
 * Whatever the setting, the per-user limits in {@link CompetitionLimitService} still apply.
 */
@ApplicationScoped
public class CompetitionAccessService {
    static final String PROPERTY = "BOOTCAMP_COMPETITION_CREATORS";

    private static final Set<String> DEFAULT_ALLOWLIST = Set.of(
            "millslf@gmail.com",
            "support@mail.frankiesbootamp.com",
            "conlik@gmail.com",
            "millslf@yahoo.com"
    );

    public boolean canAccessCompetitionSetup(AuthenticatedUser user) {
        if (user == null || user.getEmail() == null || user.getEmail().isBlank()) {
            return false;
        }
        return isAllowed(user.getEmail(), System.getProperty(PROPERTY));
    }

    static boolean isAllowed(String email, String configured) {
        if (email == null || email.isBlank()) {
            return false;
        }
        String normalized = email.trim().toLowerCase(Locale.ROOT);
        if (configured == null || configured.isBlank()) {
            return DEFAULT_ALLOWLIST.contains(normalized);
        }
        Set<String> allowed = new HashSet<>();
        for (String item : Arrays.asList(configured.split(","))) {
            String trimmed = item.trim().toLowerCase(Locale.ROOT);
            if (trimmed.equals("*")) {
                return true;
            }
            if (!trimmed.isEmpty()) {
                allowed.add(trimmed);
            }
        }
        return allowed.contains(normalized);
    }
    /** Top-level admins (BOOTCAMP_ADMIN_EMAILS, comma separated; unset means the owner below). */
    static final String ADMIN_PROPERTY = "BOOTCAMP_ADMIN_EMAILS";

    private static final Set<String> DEFAULT_GLOBAL_ADMINS = Set.of("millslf@gmail.com");

    /**
     * Whether this user is a top-level admin: the only people who may run maintenance such as a full refresh of every
     * competition from Strava (about 125 Strava calls). It is deliberately separate from {@link #canAccessCompetitionSetup},
     * so opening competition creation to everyone (BOOTCAMP_COMPETITION_CREATORS=*) never opens these up. A * here is ignored.
     */
    public boolean isGlobalAdmin(AuthenticatedUser user) {
        if (user == null || user.getEmail() == null || user.getEmail().isBlank()) {
            return false;
        }
        return isGlobalAdmin(user.getEmail(), System.getProperty(ADMIN_PROPERTY));
    }

    static boolean isGlobalAdmin(String email, String configured) {
        if (email == null || email.isBlank()) {
            return false;
        }
        String normalized = email.trim().toLowerCase(Locale.ROOT);
        if (configured == null || configured.isBlank()) {
            return DEFAULT_GLOBAL_ADMINS.contains(normalized);
        }
        for (String item : configured.split(",")) {
            String trimmed = item.trim().toLowerCase(Locale.ROOT);
            if (!trimmed.isEmpty() && !trimmed.equals("*") && trimmed.equals(normalized)) {
                return true;
            }
        }
        return false;
    }
}
