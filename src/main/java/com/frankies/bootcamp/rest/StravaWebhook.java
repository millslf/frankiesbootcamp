package com.frankies.bootcamp.rest;
import com.frankies.bootcamp.model.BootcampAthlete;
import com.frankies.bootcamp.model.strava.StravaActivityResponse;
import com.frankies.bootcamp.model.strava.StravaEvent;
import com.frankies.bootcamp.service.ActivityProcessFacade;
import com.frankies.bootcamp.service.DBService;
import com.frankies.bootcamp.service.StravaService;
import com.frankies.bootcamp.service.StravaSubscriptionCacheService;
import jakarta.annotation.Resource;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.json.Json;
import jakarta.json.JsonObject;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.*;
import org.jboss.logging.Logger;

import java.util.Map;
import jakarta.enterprise.concurrent.ManagedExecutorService;

@ApplicationScoped
@Path("/strava/webhook")
public class StravaWebhook {

    @Inject
    private ActivityProcessFacade activityProcessFacade;
    @Inject
    private StravaService stravaService;
    @Inject
    DBService db;

    // Configure from env. If it is not set, the handshake is refused (it used to default to "" and accept an empty token).
    private static final String VERIFY_TOKEN  = System.getProperty("STRAVA_VERIFY_TOKEN", "");

    @Resource
    ManagedExecutorService executor;

    @Inject
    StravaSubscriptionCacheService subCache;

    private static final Logger log = Logger.getLogger(StravaWebhook.class);

    // ---- Verification handshake (Strava calls GET when creating the subscription) ----
    @GET
    @Produces(MediaType.APPLICATION_JSON)
    public Response verify(
            @QueryParam("hub.mode") String mode,
            @QueryParam("hub.verify_token") String token,
            @QueryParam("hub.challenge") String challenge
    ) {
        if (VERIFY_TOKEN.isBlank()) {
            log.warn("StravaWebhook: STRAVA_VERIFY_TOKEN is not set, so the subscription handshake is refused.");
        }
        if ("subscribe".equalsIgnoreCase(mode) && WebhookGuard.verifyTokenAccepted(VERIFY_TOKEN, token)) {
            JsonObject obj = Json.createObjectBuilder()
                    .add("hub.challenge", challenge == null ? "" : challenge)
                    .build();
            return Response.ok(obj).build();
        }
        return Response.status(Response.Status.FORBIDDEN).build();
    }

    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    public Response receive(StravaEvent event) {
        // 1) Basic validation of body
        if (event == null || !"activity".equalsIgnoreCase(event.objectType)) {
            return Response.ok().build(); // ignore non-activity or malformed
        }

        // 2) ACK fast, then do the real work (including the subscription check, which may call Strava) off the request thread
        Response ok = Response.ok().build();
        executor.submit(() -> processEvent(event));
        return ok;
    }

    /**
     * Strava does not sign events, so an event is only a hint. Create/update events re-read the activity from
     * Strava; delete/hidden events are only acted on after Strava confirms the activity is really gone or hidden.
     * Failures are logged (they used to vanish inside the executor).
     */
    void processEvent(StravaEvent event) {
        try {
            if (!subscriptionMatches(event)) {
                return;
            }
            Long athleteId = event.ownerId;
            Long activityId = event.objectId;
            if (athleteId == null || activityId == null || event.aspectType == null) {
                return;
            }
            BootcampAthlete athlete = db.findAthleteByStravaID(athleteId.toString());
            if (athlete == null) {
                log.warn("StravaWebhook: event for unknown athlete " + athleteId + " ignored");
                return;
            }

            switch (event.aspectType) {
                case "create" -> onActivityCreated(athlete, activityId);
                case "update" -> {
                    if (event.isHidden()) onActivityHidden(athlete, activityId, event.updates);
                    else onActivityUpdated(athlete, activityId, event.updates);
                }
                case "delete" -> onActivityDeleted(athlete, activityId);
                default -> { /* ignore */ }
            }
        } catch (Exception e) {
            log.error("StravaWebhook: failed to process " + event.aspectType + " event for activity " + event.objectId
                    + " (athlete " + event.ownerId + ")", e);
        }
    }

    /**
     * The subscription id is not a secret, so this only filters stray events. If the cache is empty we try to reload
     * it once; if that still fails we accept the event (the delete/hidden verification below is the real protection)
     * rather than silently dropping every real update.
     */
    private boolean subscriptionMatches(StravaEvent event) {
        Long expected = subCache.getSubscriptionId();
        if (expected == null) {
            try {
                subCache.refresh();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (Exception e) {
                log.warn("StravaWebhook: could not load the Strava subscription id", e);
            }
            expected = subCache.getSubscriptionId();
        }
        if (expected == null) {
            log.warn("StravaWebhook: no subscription id is known; accepting the event without that check");
            return true;
        }
        if (!expected.equals(event.subscriptionId)) {
            log.warn("StravaWebhook: ignoring event for subscription " + event.subscriptionId);
            return false;
        }
        return true;
    }

    private void onActivityCreated(BootcampAthlete athlete, Long activityId) throws Exception {
        BootcampAthlete fresh = stravaService.refreshToken(athlete);
        StravaActivityResponse stravaActivityResponse = stravaService.getActivityById(activityId, fresh.getAccessToken(), false);
        if (stravaActivityResponse == null) {
            log.warn("StravaWebhook, onActivityCreated: activity " + activityId + " not found for " + fresh.getFirstname());
            return;
        }
        activityProcessFacade.addActivityEvent(athlete.getId(), stravaActivityResponse);
        log.info("StravaWebhook, onActivityCreated" + fresh.getFirstname() + " " + activityId);
    }

    private void onActivityUpdated(BootcampAthlete athlete, Long activityId, Map<String, String> updates) throws Exception {
//      If activity type changes, then remove and re-add.
        if (updates != null && updates.containsKey("type")) {
            // Refresh the token first (it used to be skipped here, so an expired token broke this path).
            BootcampAthlete fresh = stravaService.refreshToken(athlete);
            StravaActivityResponse stravaActivityResponse = stravaService.getActivityById(activityId, fresh.getAccessToken(), false);
            if (stravaActivityResponse == null) {
                log.warn("StravaWebhook, onActivityUpdated: activity " + activityId + " not found; left unchanged");
                return;
            }
            activityProcessFacade.removeActivityEvent(athlete.getId(), activityId);
            activityProcessFacade.addActivityEvent(athlete.getId(), stravaActivityResponse);
            log.info("StravaWebhook, onActivityUpdated, type changed " + fresh.getFirstname() + " " + activityId + " " + updates);
            return;
        }
        log.info("StravaWebhook, onActivityUpdated " + athlete.getFirstname() + " " + activityId + " " + updates);
    }

    private void onActivityHidden(BootcampAthlete athlete, Long activityId, Map<String, String> updates) throws Exception {
        if (!confirmedGoneOrHidden(athlete, activityId, "hidden")) {
            return;
        }
        activityProcessFacade.removeActivityEvent(athlete.getId(), activityId);
        log.info("StravaWebhook, onActivityHidden " + athlete.getFirstname() + " " + activityId + " " + updates);
    }

    private void onActivityDeleted(BootcampAthlete athlete, Long activityId) throws Exception {
        if (!confirmedGoneOrHidden(athlete, activityId, "deleted")) {
            return;
        }
        activityProcessFacade.removeActivityEvent(athlete.getId(), activityId);
        log.info("StravaWebhook, onActivityDeleted " + athlete.getFirstname() + " " + activityId);
    }

    /** Ask Strava, with the owner's own token, whether the activity really is gone or hidden. Costs one API call. */
    private boolean confirmedGoneOrHidden(BootcampAthlete athlete, Long activityId, String what) throws Exception {
        BootcampAthlete fresh = stravaService.refreshToken(athlete);
        WebhookGuard.Visibility visibility = WebhookGuard.classify(
                () -> stravaService.getActivityById(activityId, fresh.getAccessToken(), false));
        if (!WebhookGuard.removalIsGenuine(visibility)) {
            log.warn("StravaWebhook: " + what + " event for activity " + activityId + " not applied (Strava says " + visibility + ")");
            return false;
        }
        return true;
    }

}
