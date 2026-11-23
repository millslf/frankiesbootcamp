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
}
