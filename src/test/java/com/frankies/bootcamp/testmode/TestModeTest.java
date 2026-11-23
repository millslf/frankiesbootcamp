package com.frankies.bootcamp.testmode;

import com.frankies.bootcamp.model.BootcampAthlete;
import com.frankies.bootcamp.model.strava.StravaActivityResponse;
import com.frankies.bootcamp.model.strava.StravaAuthResponse;
import com.frankies.bootcamp.service.StravaEndpoints;
import com.frankies.bootcamp.sport.BaseSport;
import com.frankies.bootcamp.sport.SportFactory;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class TestModeTest {

    @AfterEach
    void clearProperties() {
        System.clearProperty("STRAVA_API_BASE");
        System.clearProperty("STRAVA_AUTHORIZE_URL");
        System.clearProperty(TestMode.PROPERTY);
    }

    // ---- the safety rails

    @Test
    void testModeIsOffUnlessSwitchedOn() {
        assertFalse(TestMode.enabled());
        assertFalse(TestMode.isTestStravaPath("/test-strava/v3/athlete"));
        System.setProperty(TestMode.PROPERTY, "true");
        assertTrue(TestMode.enabled());
        assertTrue(TestMode.isTestStravaPath("/test-strava/v3/athlete"));
        assertFalse(TestMode.isTestStravaPath("/app/test-strava/x"));
        assertTrue(TestMode.isTestPath("/test-login"));
        assertTrue(TestMode.isTestPath("/test-strava/authorize"));
        assertFalse(TestMode.isTestPath("/test-login/other"));
        assertFalse(TestMode.isTestPath("/app"));
    }

    @Test
    void onlyTestLookingDatabasesAreAcceptedForTestMode() {
        assertTrue(TestMode.databaseLooksLikeTest("jdbc:mysql://localhost:3306/stravainfo_test"));
        assertTrue(TestMode.databaseLooksLikeTest("jdbc:mysql://localhost:3306/stravainfo_uat?useSSL=false"));
        assertFalse(TestMode.databaseLooksLikeTest("jdbc:mysql://localhost:3306/stravainfo"));
        // a host or parameter containing "test" must not fool the check; only the database name counts
        assertFalse(TestMode.databaseLooksLikeTest("jdbc:mysql://test-server:3306/stravainfo?user=test"));
        assertFalse(TestMode.databaseLooksLikeTest(null));
        assertEquals("stravainfo_test", TestMode.databaseName("jdbc:mysql://h:3306/StravaInfo_Test?x=1"));
    }

    @Test
    void emailsOnlyGoToAllowlistedAddressesInTestMode() {
        String list = " me+one@example.com , Me+Two@Example.com ";
        assertTrue(TestMode.emailAllowed("me+one@example.com", list));
        assertTrue(TestMode.emailAllowed("ME+TWO@example.com", list));
        assertFalse(TestMode.emailAllowed("stranger@example.com", list));
        assertFalse(TestMode.emailAllowed("me+one@example.com", null));
        assertFalse(TestMode.emailAllowed("me+one@example.com", ""));
        assertFalse(TestMode.emailAllowed(null, list));
    }

    // ---- where the app talks to Strava

    @Test
    void stravaEndpointsDefaultToTheRealStravaAndCanBePointedAtTheFake() {
        assertEquals("https://www.strava.com/api/v3", StravaEndpoints.apiBase());
        assertEquals("https://www.strava.com/oauth/authorize", StravaEndpoints.authorizeUrl());
        System.setProperty("STRAVA_API_BASE", "http://localhost:8080/test-strava/v3/");
        System.setProperty("STRAVA_AUTHORIZE_URL", "http://localhost:8080/test-strava/authorize");
        assertEquals("http://localhost:8080/test-strava/v3", StravaEndpoints.apiBase());
        assertEquals("http://localhost:8080/test-strava/authorize", StravaEndpoints.authorizeUrl());
    }

    @Test
    void productionKeepsItsFixedCallbackOriginWhenTestModeIsOff() {
        assertEquals("https://www.frankiesbootcamp.com", StravaEndpoints.appOrigin(null));
    }

    // ---- fake tokens

    @Test
    void fakeTokensCarryTheAthleteAndExpire() {
        assertEquals(9000005L, TestStravaTokens.athleteFromAuthCode(TestStravaTokens.authCode(9000005L)));
        assertEquals(9000005L, TestStravaTokens.athleteFromRefreshToken(TestStravaTokens.refreshToken(9000005L)));
        TestStravaTokens.AccessToken access = TestStravaTokens.parseAccessToken(TestStravaTokens.accessToken(9000005L, 1_900_000_000L));
        assertEquals(9000005L, access.athleteId());
        assertEquals(1_900_000_000L, access.expiresAt());
        assertNull(TestStravaTokens.parseAccessToken("garbage"));
        assertNull(TestStravaTokens.parseAccessToken(null));
        assertNull(TestStravaTokens.athleteFromAuthCode("fr-123-abc"));
        assertEquals("abc", TestStravaTokens.bearer("Bearer abc"));
        assertNull(TestStravaTokens.bearer("Basic abc"));
    }

    // ---- generated training history

    @Test
    void generatedHistoryIsRepeatableAndNeverInTheFuture() {
        Instant now = Instant.parse("2026-11-23T05:00:00Z");
        List<TestActivityGenerator.Spec> a = TestActivityGenerator.generate(9000001L, now, 12);
        List<TestActivityGenerator.Spec> b = TestActivityGenerator.generate(9000001L, now, 12);
        assertEquals(a, b);
        assertFalse(a.isEmpty());
        assertTrue(a.stream().allMatch(s -> s.startEpoch() < now.getEpochSecond()));
        assertTrue(a.stream().allMatch(s -> s.startEpoch() > now.minusSeconds(13L * 7 * 86400).getEpochSecond()));
        assertNotEquals(a, TestActivityGenerator.generate(9000002L, now, 12));
    }

    @Test
    void generatedSportsAreAllOnesTheAppUnderstands() {
        Instant now = Instant.parse("2026-11-23T05:00:00Z");
        Set<String> seen = new HashSet<>();
        for (long athlete = 9000001L; athlete < 9000040L; athlete++) {
            for (TestActivityGenerator.Spec spec : TestActivityGenerator.generate(athlete, now, 12)) {
                JsonObject json = new JsonObject();
                json.addProperty("type", spec.type());
                json.addProperty("sport_type", spec.sportType());
                json.addProperty("distance", spec.distanceMeters());
                json.addProperty("moving_time", spec.movingSeconds());
                StravaActivityResponse activity = new Gson().fromJson(json, StravaActivityResponse.class);
                BaseSport sport = SportFactory.getSport(activity);
                assertNotNull(sport, "the app does not understand " + spec.type() + "/" + spec.sportType());
                assertTrue(sport.getCalculatedDistance() > 0, spec.type() + " must score something");
                seen.add(spec.type());
            }
        }
        assertTrue(seen.size() >= 5, "expected a mix of sports, saw " + seen);
    }

    // ---- the fake's JSON must be readable by the app's own response classes

    @Test
    void fakeActivityJsonParsesInTheAppsActivityClass() {
        TestStravaStore.FakeActivity fake = new TestStravaStore.FakeActivity(7000000001L, 9000001L, "Morning Run", "Run", "Run",
                8200.0, 2700, 2820, Instant.parse("2026-11-20T20:30:00Z").getEpochSecond(), false, false);
        JsonObject json = TestStravaServlet.activityJson(fake);
        StravaActivityResponse activity = new Gson().fromJson(json, StravaActivityResponse.class);

        assertEquals(7000000001L, activity.getId());
        assertEquals("Run", activity.getType());
        assertEquals(8200.0, activity.getDistance());
        assertEquals(2700, activity.getMoving_time());
        // the scoring code parses this with Instant.parse, so it must be ISO-8601 UTC
        assertEquals(Instant.parse("2026-11-20T20:30:00Z").getEpochSecond(), Instant.parse(activity.getStart_date()).getEpochSecond());
        assertNotNull(SportFactory.getSport(activity));
    }

    @Test
    void fakeTokenResponseParsesInTheAppsAuthClass() {
        TestStravaStore.FakeAthlete fake = new TestStravaStore.FakeAthlete(9000001L, "Alex", "Test", "F", "Sydney", "NSW", "Australia");
        JsonObject out = new JsonObject();
        out.addProperty("token_type", "Bearer");
        out.addProperty("expires_at", 1_900_000_000L);
        out.addProperty("expires_in", 21600);
        out.addProperty("refresh_token", TestStravaTokens.refreshToken(9000001L));
        out.addProperty("access_token", TestStravaTokens.accessToken(9000001L, 1_900_000_000L));
        out.add("athlete", TestStravaServlet.athleteJson(fake));

        StravaAuthResponse response = new Gson().fromJson(out, StravaAuthResponse.class);
        BootcampAthlete athlete = response.getBootcampAthlete();
        assertEquals("9000001", athlete.getId());
        assertEquals("Alex", athlete.getFirstname());
        assertEquals("F", athlete.getSex());
        assertEquals(1_900_000_000L, athlete.getExpiresAt());
        assertNotNull(athlete.getAccessToken());
        assertNotNull(athlete.getRefreshToken());
    }
}
