package com.frankies.bootcamp.filter;

import jakarta.servlet.ServletContextEvent;
import jakarta.servlet.ServletContextListener;
import jakarta.servlet.annotation.WebListener;
import org.jboss.logging.Logger;

/**
 * Marks the login (session) cookie SameSite=Lax, so browsers do not send it on cross-site POSTs (CSRF defence).
 * Normal links and the Auth0/Strava redirects back to the site still carry it.
 *
 * <p>This is done in code rather than in web.xml because WildFly's web.xml parser rejects the cookie-config
 * attribute element. If the server cannot set the attribute we log a warning and carry on: the origin check in
 * {@link OriginCheckFilter} is the main defence either way.
 */
@WebListener
public class SessionCookieListener implements ServletContextListener {
    private static final Logger log = Logger.getLogger(SessionCookieListener.class);

    @Override
    public void contextInitialized(ServletContextEvent event) {
        try {
            event.getServletContext().getSessionCookieConfig().setAttribute("SameSite", "Lax");
            log.info("Requested SameSite=Lax on the session cookie (verify the Set-Cookie header: some servers ignore this)");
        } catch (RuntimeException | LinkageError e) {
            log.warn("Could not set SameSite on the session cookie; relying on the origin check only", e);
        }
    }
}
