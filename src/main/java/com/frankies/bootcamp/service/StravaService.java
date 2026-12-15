package com.frankies.bootcamp.service;

import com.frankies.bootcamp.model.BootcampAthlete;
import com.frankies.bootcamp.model.strava.StravaActivityResponse;
import com.frankies.bootcamp.model.strava.StravaAuthResponse;
import com.frankies.bootcamp.model.strava.StravaRefreshResponse;
import com.frankies.bootcamp.utils.WildflyUtils;
import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import okhttp3.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.wildfly.security.credential.store.CredentialStoreException;

import java.io.IOException;
import java.lang.reflect.Type;
import java.security.NoSuchAlgorithmException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.sql.SQLException;
import java.time.Instant;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

@ApplicationScoped
public class StravaService {
    private DBService db;

    private static final Logger log = LoggerFactory.getLogger(StravaService.class);

    @Inject
    public StravaService(DBService db) {
        this.db = db;
    }

    protected StravaService() {
        // for CDI proxying
    }

    public String getClientId() {
        try {
            return StravaEndpoints.clientCredential("stravaClientId");
        } catch (Exception e) {
            log.debug("StravaService.getClientId: credential store lookup failed, falling back to env", e);
            String env = System.getenv("STRAVA_CLIENT_ID");
            return env == null || env.isBlank() ? "143025" : env;
        }
    }

    public String buildCallbackUrl(HttpServletRequest req) {
        String scheme = req.getScheme();
        String host = req.getServerName();
        int port = req.getServerPort();
        StringBuilder base = new StringBuilder();
        base.append(scheme).append("://").append(host);
        if (port != 80 && port != 443) {
            base.append(":").append(port);
        }
        base.append(req.getContextPath());
        base.append("/api/Auth");
        return base.toString();
    }

    public String buildAuthUrl(HttpServletRequest req, String state) {
        String clientId = getClientId();
        String callback = buildCallbackUrl(req);
        try {
            return StravaEndpoints.authorizeUrl() +
                    "?client_id=" + URLEncoder.encode(clientId, StandardCharsets.UTF_8.toString()) +
                    "&redirect_uri=" + URLEncoder.encode(callback, StandardCharsets.UTF_8.toString()) +
                    "&response_type=code&scope=activity:read&state=" + URLEncoder.encode(state == null ? "" : state, StandardCharsets.UTF_8.toString());
        } catch (Exception e) {
            log.error("StravaService.buildAuthUrl encoding failed", e);
            // fallback non-encoded
            return StravaEndpoints.authorizeUrl() + "?client_id=" + clientId + "&redirect_uri=" + callback + "&response_type=code&scope=activity:read&state=" + (state==null?"":state);
        }
    }

    public BootcampAthlete tokenExchange(String code, String userId, String userEmail) throws CredentialStoreException, NoSuchAlgorithmException, IOException, SQLException, StravaLinkConflictException {
        OkHttpClient client = new OkHttpClient().newBuilder()
                .build();
        WildflyUtils wf = new WildflyUtils();

        RequestBody body = new MultipartBody.Builder().setType(MultipartBody.FORM)
                .addFormDataPart("client_id", StravaEndpoints.clientCredential("stravaClientId"))
                .addFormDataPart("client_secret",StravaEndpoints.clientCredential("stravaClientSecret"))
                .addFormDataPart("code", code)
                .addFormDataPart("grant_type", "authorization_code")
                .build();
        Request request = new Request.Builder()
                .url(StravaEndpoints.apiBase() + "/oauth/token")
                .method("POST", body)
                .build();
        try (Response response = client.newCall(request).execute()) {
            if (response.isSuccessful()) {
                StravaAuthResponse data = new Gson().fromJson(response.body().string(), StravaAuthResponse.class);
                BootcampAthlete athlete = data.getBootcampAthlete();
                athlete.setUserId(userId);
                if (athlete.getEmail() == null || athlete.getEmail().isBlank()) {
                    athlete.setEmail(userEmail);
                }
                if (athlete.getGoal() == null || athlete.getGoal() <= 0) {
                    athlete.setGoal(20.0);
                }
                try {
                    db.saveAthlete(athlete);
                } catch (SQLIntegrityConstraintViolationException e) {
                    throw new StravaLinkConflictException("This Strava profile is already linked to another Frankies Bootcamp user.", e);
                }
                db.saveAthleteAuditEvent(athlete.getId(), "login", "Initial Strava token exchange");
                return athlete;
            }
        }
        return null;
    }

    public BootcampAthlete backfillAthleteProfileIfMissing(BootcampAthlete athlete) throws CredentialStoreException, NoSuchAlgorithmException, IOException, SQLException {
        if (athlete == null || !isProfileBackfillRequired(athlete) || athlete.getAccessToken() == null || athlete.getAccessToken().isBlank()) {
            return athlete;
        }

        BootcampAthlete refreshedAthlete = refreshToken(athlete);
        StravaAuthResponse.Athlete stravaAthlete = fetchCurrentAthleteProfile(refreshedAthlete.getAccessToken());
        if (stravaAthlete == null) {
            return refreshedAthlete;
        }

        boolean changed = applyProfileDetails(refreshedAthlete, stravaAthlete);
        if (changed) {
            db.saveAthlete(refreshedAthlete);
        }
        return refreshedAthlete;
    }

    public StravaAuthResponse.Athlete fetchCurrentAthleteProfile(String bearer) throws IOException {
        OkHttpClient client = new OkHttpClient().newBuilder().build();
        Request request = new Request.Builder()
                .url(StravaEndpoints.apiBase() + "/athlete")
                .method("GET", null)
                .addHeader("Authorization", "Bearer " + bearer)
                .build();

        try (Response response = client.newCall(request).execute()) {
            String body = response.body() == null ? "" : response.body().string();
            if (response.isSuccessful()) {
                try {
                    return new Gson().fromJson(body, StravaAuthResponse.Athlete.class);
                } catch (RuntimeException e) {
                    throw new IOException("Unable to parse Strava athlete profile", e);
                }
            }

            if (response.code() == 403) {
                log.info("StravaService: athlete profile unavailable (403); skipping backfill");
                return null;
            }

            log.warn("StravaService: failed to fetch athlete profile. Code: {} Body: {}", response.code(), body);
            throw new IOException("Strava athlete profile fetch failed, HTTP " + response.code());
        }
    }

    public BootcampAthlete refreshToken(BootcampAthlete athlete) throws CredentialStoreException, NoSuchAlgorithmException, IOException, SQLException {
        Instant expiry = Instant.ofEpochSecond(athlete.getExpiresAt());
        if (Instant.now().isAfter(expiry.minusSeconds(60))) {
            OkHttpClient client = new OkHttpClient().newBuilder()
                    .build();
            WildflyUtils wf = new WildflyUtils();
            log.info("StravaService, Refreshing token for athlete: " + athlete.getFirstname() + " " + athlete.getLastname());
            RequestBody body = new MultipartBody.Builder().setType(MultipartBody.FORM)
                    .addFormDataPart("client_id", StravaEndpoints.clientCredential("stravaClientId"))
                    .addFormDataPart("client_secret", StravaEndpoints.clientCredential("stravaClientSecret"))
                    .addFormDataPart("refresh_token", athlete.getRefreshToken())
                    .addFormDataPart("grant_type", "refresh_token")
                    .build();
            Request request = new Request.Builder()
                    .url(StravaEndpoints.apiBase() + "/oauth/token")
                    .method("POST", body)
                    .build();
            try (Response response = client.newCall(request).execute()) {
                if (response.isSuccessful()) {
                    StravaRefreshResponse data = new Gson().fromJson(response.body().string(), StravaRefreshResponse.class);
                    BootcampAthlete refreshedAthlete = data.getBootcampAthlete(athlete);
                    db.saveAthlete(refreshedAthlete);
                    db.saveAthleteAuditEvent(refreshedAthlete.getId(), "refresh", "Strava token refresh");
                    athlete.setAccessToken(data.getAccess_token());
                }
            }
        }
        return athlete;
    }

    /**
     * Revokes this app's access to the athlete's Strava account (the same as them removing it in Strava settings).
     * Best effort: returns false and logs when Strava cannot be reached or refuses, so the caller can tell the person to do it themselves.
     */
    public boolean deauthorize(String accessToken) {
        if (accessToken == null || accessToken.isBlank()) {
            return false;
        }
        try {
            OkHttpClient client = new OkHttpClient.Builder().build();
            Request request = new Request.Builder()
                    .url(StravaEndpoints.deauthorizeUrl())
                    .post(new okhttp3.FormBody.Builder().add("access_token", accessToken).build())
                    .build();
            try (Response response = client.newCall(request).execute()) {
                if (response.isSuccessful()) {
                    return true;
                }
                log.warn("StravaService: deauthorize was refused, HTTP " + response.code());
                return false;
            }
        } catch (Exception e) {
            log.warn("StravaService: deauthorize failed: " + e.getMessage());
            return false;
        }
    }

    public List<StravaActivityResponse> getAthleteActivitiesForPeriod(long after, String bearer) throws IOException {
        return getAthleteActivitiesForPeriod(after, null, bearer);
    }

    public List<StravaActivityResponse> getAthleteActivitiesForPeriod(long after, Long before, String bearer) throws IOException {
        OkHttpClient client = new OkHttpClient().newBuilder()
                .build();
        List<StravaActivityResponse> stravaActivityResponses = new ArrayList<>();
        int page = 1;
        boolean hasMoreData = true;
        while (hasMoreData) {
            String beforeQuery = before == null ? "" : "&before=" + before;
            Request request = new Request.Builder()
                    .url(StravaEndpoints.apiBase() + "/athlete/activities?after=" + after + beforeQuery + "&per_page=100&page=" + page)
                    .method("GET", null)
                    .addHeader("Authorization", "Bearer " + bearer)
                    .build();
            List<StravaActivityResponse> outputList = List.of();
            // A page that fails (rate limit, timeout, bad token, bad JSON) must NOT look like "no more activities": the caller would
            // then rebuild the athlete from a partial list and their totals would shrink. So it fails the whole fetch instead.
            try (Response response = client.newCall(request).execute()) {
                Type listOfMyClassObject = new TypeToken<ArrayList<StravaActivityResponse>>() {
                }.getType();
                if (!response.isSuccessful()) {
                    String body = response.body() == null ? "" : response.body().string();
                    log.error("StravaService, page {} of the activity list failed: HTTP {} {}", page, response.code(), body);
                    throw new IOException("Strava activity list failed on page " + page + ", HTTP " + response.code());
                }
                List<StravaActivityResponse> parsed = new Gson().fromJson(response.body().string(), listOfMyClassObject);
                outputList = parsed == null ? List.of() : parsed;
                log.info("Page number: {}", page);
            } catch (IOException e) {
                throw e;
            } catch (Exception e) {
                log.error("StravaService, could not process page {} of the activity list", page, e);
                throw new IOException("Strava activity list could not be processed on page " + page, e);
            }
            if (!outputList.isEmpty()) {
                stravaActivityResponses.addAll(outputList);
                page++;
                if (outputList.size() < 100) {
                    hasMoreData = false;
                }
            } else {
                hasMoreData = false;
            }
        }
        return stravaActivityResponses;
    }

    public StravaActivityResponse getActivityById(long activityId, String bearer, boolean includeAllEfforts) throws IOException {
        OkHttpClient client = new OkHttpClient.Builder().build();

        HttpUrl url = HttpUrl.parse(StravaEndpoints.apiBase() + "/activities/" + activityId)
                .newBuilder()
                .addQueryParameter("include_all_efforts", String.valueOf(includeAllEfforts))
                .build();

        Request request = new Request.Builder()
                .url(url)
                .get()
                .addHeader("Authorization", "Bearer " + bearer)
                .build();

        try (Response response = client.newCall(request).execute()) {
            int code = response.code();
            String body = response.body() != null ? response.body().string() : "";

            if (response.isSuccessful()) {
                // parse single activity
                return new Gson().fromJson(body, StravaActivityResponse.class);
            }

            if (code == 403) {
                // Private activities answer 403 with activity:read only. The webhook relies on that to confirm a hide, so it is normal.
                log.warn("StravaService: activity " + activityId + " is not readable (403), probably private.");
                throw new IOException("Strava activity fetch failed, HTTP 403");
            }

            if (code == 404) {
                // Activity might be deleted/hidden or wrong ID
                log.warn("StravaService: activity " + activityId + " not found. Response: " + response);
                return null;
            }

            // Helpful log for other failures (401 scopes, 403 visibility, 429 rate limit, etc.)
            log.error("StravaService: failed to fetch activity " + activityId + ". Code: " + code + " Body: " + body);
            throw new IOException("Strava activity fetch failed, HTTP " + code);
        } catch (IOException ioe) {
            if (ioe.getMessage() == null || !ioe.getMessage().contains("HTTP 403")) {
                log.error("StravaService: IO error fetching activity " + activityId, ioe);
            }
            throw ioe;
        } catch (Exception e) {
            log.error("StravaService: unexpected error fetching activity " + activityId, e);
            throw new IOException(e);
        }
    }

    private boolean isProfileBackfillRequired(BootcampAthlete athlete) {
        return isBlank(athlete.getCity())
                || isBlank(athlete.getState())
                || isBlank(athlete.getCountry())
                || isBlank(athlete.getProfileMedium());
    }

    private boolean applyProfileDetails(BootcampAthlete target, StravaAuthResponse.Athlete source) {
        boolean changed = false;
        changed |= setIfBlank(target.getCity(), source.getCity(), target::setCity);
        changed |= setIfBlank(target.getState(), source.getState(), target::setState);
        changed |= setIfBlank(target.getCountry(), source.getCountry(), target::setCountry);
        changed |= setIfBlank(target.getProfileMedium(), source.getProfile_medium(), target::setProfileMedium);
        return changed;
    }

    private boolean setIfBlank(String existing, String incoming, java.util.function.Consumer<String> setter) {
        if (!isBlank(existing) || isBlank(incoming)) {
            return false;
        }
        setter.accept(incoming.trim());
        return true;
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }


}
