# Local test server (test mode)

A copy of the app that runs on your own PC with a fake Strava, a test login that needs no Auth0, its own database, and emails restricted to addresses you allow. Safe to play with: it uses `stravainfo_test` (never your real database), listens on `127.0.0.1` only, and refuses to start in test mode against a database whose name does not contain `test` or `uat`.

## Start and stop
```
scripts\local-test\start-test-server.ps1 -DummyAuth0          # no Auth0 needed; log in with the test login
scripts\local-test\start-test-server.ps1                      # real Auth0 also available (see below)
scripts\local-test\start-test-server.ps1 -ResetDatabase       # WIPES the test database and starts clean
scripts\local-test\stop-test-server.ps1
```
Then open http://localhost:8081/ . Options: `-Port`, `-BaseDir`, `-DbName` (a second instance, for example automated tests on `-Port 8082 -BaseDir C:\TFS\wildfly-test-auto -DbName stravainfo_test_auto`, never share one with a person who is playing). Stopping and restarting keeps the data; only `-ResetDatabase` removes it.

What the script does: copies your local WildFly configuration into a separate folder (`C:\TFS\wildfly-test-base`), points the datasource at `stravainfo_test`, clones the table STRUCTURE (no data) of your real local database into it (the app cannot create its base tables such as `athletes` on an empty database), builds the WAR and starts WildFly with test mode switched on.

## What test mode changes
- **Fake Strava** at `/test-strava/` (`TestStravaServlet`): an "Authorize" screen where you pick or create a fake athlete (12 weeks of generated activity), token exchange and refresh (tokens really expire), athlete, activities, activity by id (deleted = 404, private = 403, which is what the webhook verification looks for). The app reaches it through `STRAVA_API_BASE` and `STRAVA_AUTHORIZE_URL`.
- **Test login** at `/test-login` (`TestLoginServlet`): Alice, Bob, Carol, Dave or any name and email. It goes through the same code as the Auth0 login. Test accounts are aged 2 days so the 24 hour new-account rule does not block you, except "Dave Newcomer" who stays brand new on purpose. `/login`, `/logout` and switch-user go to it; `/login?auth0=1` uses real Auth0.
- **Email**: only addresses in `BOOTCAMP_TEST_EMAIL_ALLOWLIST` (comma separated) receive anything; everything else is suppressed and logged ("TEST MODE: email to ... suppressed"). Real sending needs the Mailgun settings (`MAILGUN_API_KEY`, `MAILGUN_DOMAIN`, `MAILGUN_FROM`) in your environment. Never send to made-up addresses: bounces damage the sending domain.
- **Everyone may create competitions** (`BOOTCAMP_COMPETITION_CREATORS=*`), but all the usual limits still apply (3 live competitions you admin, 3 created per 30 days, 30 members, invite quotas).
- Safety: `TestModeGuard` fails the deployment if the database name does not contain `test` or `uat`; every test endpoint returns 404 unless `BOOTCAMP_TEST_MODE=true`; never set that property anywhere else.

## Real Auth0 (optional)
Create a separate Auth0 application (ideally a separate free tenant) for testing, allowed callback `http://localhost:8081/auth/external/callback`, allowed logout URL and origin `http://localhost:8081/`, and turn off bot detection and CAPTCHA there. Put `AUTH0_DOMAIN`, `AUTH0_CLIENT_ID`, `AUTH0_CLIENT_SECRET` in your shell environment before running the script (never in the repo or chat). OPENAI_API_KEY is also read from the environment.

## Automated scenarios
A scripted end-to-end run (curl, no browser) on a separate instance covers: test login, Strava link, create competition, invite, the invitee sees and accepts it and becomes a member, the competition limits, the create/invite/delete loop staying closed after deletion, the new-account rule, deleting a competition that has members being refused, a cross-site POST getting 403, and the permanent limit logs. All of it passed on 2026-11-23. The scripts are in `e2e/` (`e2e/run-all.sh` runs all four scenarios on a fresh test database; 70+ checks, all passing on 2026-11-23, including the webhook hardening, token refresh and a clean server log). Next step: Playwright for real browser rendering and mobile screenshots.

Scenario 5 (sports per competition): a runs-only competition scores only the run, one with nothing ticked scores every sport, bad sport names are refused, the competitions page labels restricted competitions, and a Walk arriving by webhook is ignored by the runs-only competition but counted by the other.

## Found while building this (all fixed; deployed to production on 2026-11-23)
- A person whose only competitions are one past and one upcoming got "A linked athlete is required" (HTTP 400) from the History, Summary and Insights tabs: the "competition starts soon" branch of `BootcampServlet` called the page without attaching the athlete to the request. This is the open "history for a past competition" bug from the handover. Regression test: `e2e/04-past-and-upcoming-only.sh`.
- A 403 from Strava (how a hidden activity looks, and what the webhook verification relies on) was logged as an ERROR; it is now a warning.
- `BootcampServlet` sent someone with a pending invitation and no competition back to the onboarding page on every click of "View invitations" (the onboarding gate ran before the invitation pages were allowed through).
- The `SameSite` attribute in `web.xml` is rejected by WildFly's parser and would have failed the production deploy. It is now requested from code (`SessionCookieListener`), but WildFly 34 ignores it: the session cookie has no `SameSite` attribute. The origin check (`OriginCheckFilter`) is the working CSRF defence. Checked on production after the deploy: WildFly 37 also omits it (the origin check is verified working there: a cross-site POST gets 403). If you want SameSite as well, the simplest fix is in nginx on the VM: `proxy_cookie_flags JSESSIONID samesite=lax;` in the location that proxies to WildFly (needs nginx 1.19.3 or newer), then `nginx -t` and reload. That is an infrastructure change, so ask first.
- The app cannot start on an empty database: `athletes` (and possibly other base tables) are not created by any startup code. This is part of why `FBC-32` (migrations) matters.
