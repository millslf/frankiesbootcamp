# Strava webhook, deployment, code review notes and UAT plan

Written 2026-11-23 after a first read-through of the repo, Jira (`FBC`) and Confluence (`FB`). No secrets, keys or addresses belong in this file.

## 1. How the Strava webhook works (two separate auth steps)

### 1a. One-time app subscription (NOT in the code)
Strava only sends events to an app that has registered a push subscription. Nothing in this repo creates one. It was done once by hand:

`POST https://www.strava.com/api/v3/push_subscriptions` with `client_id`, `client_secret`, `callback_url` and a `verify_token`.

Strava then calls `GET /api/strava/webhook?hub.mode=subscribe&hub.verify_token=...&hub.challenge=...`. `StravaWebhook.verify` echoes the challenge if the token equals the `STRAVA_VERIFY_TOKEN` system property.

- Strava allows **one subscription per Strava app**. It points at the production callback URL.
- If the callback domain changes, or the Strava app is reset, the subscription must be recreated by hand. Useful calls: `GET /push_subscriptions` (view), `DELETE /push_subscriptions/{id}` (remove), then `POST` again.
- On startup `StravaSubscriptionCacheService` lists subscriptions (client id and secret come from the WildFly credential store: `stravaClientId`, `stravaClientSecret`) and caches the subscription id. `STRAVA_CALLBACK_URL` picks which one when there are several.
- WildFly system properties used: `STRAVA_API_BASE`, `STRAVA_CALLBACK_URL`, `STRAVA_VERIFY_TOKEN`.

### 1b. Per-athlete OAuth (in the code)
Each athlete links Strava with `scope=activity:read` (`strava-onboarding.jsp`, `AuthResource` rejects tokens without the scope). Tokens are stored per athlete. Webhook events arrive keyed on `owner_id` (the Strava athlete id), and `db.findAthleteByStravaID` maps it to the stored athlete and their token.

### 1c. Event handling (`StravaWebhook.receive`)
- Ignores non-`activity` events. If a subscription id is cached and differs from the event's, ignores it.
- Acknowledges immediately, then processes on a `ManagedExecutorService`.
- `create`: refreshes the token, fetches the activity by id, `addActivityEvent`.
- `update`: if `type` changed, remove then re-add (fetches by id). If hidden, remove.
- `delete`: `removeActivityEvent` by activity id. No fetch or verification.
- In persistent mode the add/remove rebuilds the athlete from Strava again (known, tracked in `FBC-91`).

### 1d. Known webhook problems (not yet fixed)
1. POST is unauthenticated (Strava does not sign events). Forged `delete`/`hidden` events remove real data. A forged event of any kind can trigger a full Strava refetch (rate limit risk).
2. `VERIFY_TOKEN` defaults to `""`, so an unset property accepts an empty token in the GET handshake.
3. If the subscription cache failed to load at startup, `getSubscriptionId()` is null and the subscription id check is skipped.
4. `onActivityUpdated` does not call `refreshToken` first, so a type change can fail with an expired access token. (`create` does refresh.)
5. Failures in the async task are rethrown as `RuntimeException` inside the executor. Nothing retries or alerts, so a failed event is silently lost. `FBC-91` plans periodic reconciliation.

## 2. Code review notes (first pass, not a full audit)

Good: prepared statements everywhere (no SQL injection seen), `credentials.json` is gitignored and untracked, the old `Ngrok-Auth-User-Email` auth shortcut is removed, about 75 tests, strong handoff and ADR discipline.

Concerns, most important first:
1. Webhook issues above.
2. No CSRF protection found anywhere. State-changing endpoints rely only on the session cookie. Check cookie flags (`HttpOnly` is set in `web.xml`; `Secure` and `SameSite` are not seen).
3. `/switch-user` clears the session on GET (state-changing GET).
4. `DBService` is about 2,500 lines (startup DDL plus every domain's queries). `FBC-32` is the way out.
5. Legacy in-memory path (`ActivityProcessService`, `PerformanceResponse`) still sits beside `PersistentActivityProcessService` (`FBC-92`). It also holds the `ensureWeeksUpTo` off-by-one (`get(w - 2)`).
6. Competition selection logic is spread across `BootcampServlet`, `SelectCompetitionServlet`, `AthleteHistoryServlet` and `AuthSessionService`. Probably the cause of the open past-competition history bug.
7. Not yet reviewed: `AuthSessionService`, the Auth0 callback, invitation tokens, the JSPs (XSS and output escaping).

Suggested order when fixing starts: history bug (one selected-competition resolver), webhook hardening, CSRF, then `FBC-92`, then split `DBService` alongside `FBC-32`.

## 3. Where things run

- **Production:** Azure VM `FBCProd` (Ubuntu 24.04, resource group `FrankiesBootcamp`). WildFly, MySQL (`stravainfo`), nginx in front on 443 with certbot. Shared with the budgeter app. Nightly MySQL dump to Azure Blob. See the all-projects handover in Dropbox (`Documents\Handovers\HANDOVER-ALL-PROJECTS.md`) for the full Azure estate, firewall and restore steps.
- **How WildFly is set up on `FBCProd` (checked 2026-11-23, read-only):**
  - WildFly 37.0.0.Final in `/opt/wildfly-37.0.0.Final` (symlink `/opt/wildfly`), systemd service `wildfly`, runs as user `wildfly`, `standalone.xml`, settings in `/etc/wildfly/wildfly.conf`. Java 23.0.2.
  - The app is deployed **through the management interface**, not by copying into `standalone/deployments` (that folder is empty). `bootcamp.war` is persistent, enabled and OK.
  - `azureuser` has passwordless sudo. `sudo -u wildfly /opt/wildfly/bin/jboss-cli.sh -c --command="deployment-info"` works with local auth (no management password needed).
  - About 3.8 GB RAM, about 1.8 GB available with everything running, 22 GB disk free. Ports 8080 and 9990 are bound on all interfaces (the Azure firewall limits them to the home address).
  - SSH key and host are in the budgeter's `deploy/deploy.local.env` (not in git). Do not copy them into this repo.
- **Deployment lesson (from the old EJB timer days): undeploy, then deploy. Do not hot-replace the WAR.** Replacing a running deployment sometimes left several timer instances running. This still matters: `ActivityProcessJob` is an `@Singleton @Startup` with a persistent `@Schedule` (daily at 00:01 Sydney time), and persistent timers are stored under `standalone/data/timer-service-data`. After a deploy, check the log shows one timer only.
- **Local dev copy:** WildFly 34.0.1.Final under `C:\TFS`, MySQL 9.1 service on the PC, datasource `java:jboss/strava` (database `stravainfo` on localhost). Maven is at `C:\TFS\apache-maven-3.9.16-bin\...\bin`, `JAVA_HOME` is JDK 23. ngrok has been removed and nothing replaced it for local dev: the public domain `frankiesbootcamp.com` points at `FBCProd`, so production is the only public endpoint and the Strava webhook callback is on that domain. History: ngrok was originally both the public tunnel and the login (its built-in Google OAuth set an `Ngrok-Auth-User-Email` header that the app trusted). When login moved to Auth0 ngrok was no longer needed, and the header shortcut was removed from `AuthenticationFilter`. A local WildFly cannot receive real Strava webhooks. Its `STRAVA_CALLBACK_URL` in `standalone.xml` still holds an old ngrok address and is stale.
- The WAR is `target/bootcamp.war` (`finalName` = `bootcamp`, context root `/` in `jboss-web.xml`).

## 4. Deployment plan (not built yet)

Reuse the budgeter's pattern (`npm run deploy`: back up on the VM, install, check it is up, `--rollback` to go back). A `deploy` script for this repo taking `uat` or `prod`:
1. `mvn package` (tests on by default).
2. Copy the WAR to the VM over SSH (key is in Dropbox, Frankies bootcamp Azure folder; never put it in the repo).
3. Keep the previous WAR on the VM. Then `jboss-cli` as the `wildfly` user: `undeploy bootcamp.war`, then `deploy <new war>` (never `--force` replace, see the timer lesson). Wait for `deployment-info` to report OK, check the app answers on 8080, and check the log for a single timer start. Roll back by undeploying and deploying the previous WAR.
4. `prod` requires an explicit argument. Ask before any change to the Azure account or VM.

## 5. UAT plan

- Same VM, second WildFly instance with a port offset, own OS user, own database `stravainfo_uat`, reachable only over Tailscale (as the budgeter is). B2s has about 4 GB RAM and is already 36 to 61 percent used, so watch memory.
- Alternative to Tailscale-only: a public subdomain such as `uat.frankiesbootcamp.com` (DNS record, nginx server block, certbot certificate). That would also let UAT receive real Strava webhooks if it ever gets its own Strava app. Without a separate Strava app, keep it Tailscale-only and use test mode.
- Login stays Auth0. Add the UAT URL to the Auth0 app's allowed callbacks.
- The UAT database never contains production data (real Strava tokens and emails are stored there).

### Test mode (`BOOTCAMP_TEST_MODE`, UAT and local only)
Goal: test without needing real Strava accounts.
1. Turn `StravaService` into an interface: the real implementation plus a generated one (fake activities, no-op token refresh, optionally short-lived tokens so the missing-refresh bug can be reproduced).
2. A seeder: about 10 fake athletes, a competition, memberships and generated activities, including tied scores, goal crushers, sick weeks, mixed sports, and a past competition next to an active one. Deterministic and resettable.
3. "Link Strava" for the tester is one click that attaches a fake Strava id. The tester is made admin of the test competition.
4. An activity simulator page (test mode only): choose an athlete, then add, edit or delete an activity. It writes the fake Strava store and sends the same JSON event to the real webhook handler, so the real code path runs. Update covers type change and hidden. The fake store lives in a test-mode-only table so persistent rebuilds (full refetch) see a consistent activity list.
5. The app refuses to start in test mode if the datasource points at the production database.

Not covered by test mode: real Strava delivering events, real OAuth, real token expiry. For that, one manual smoke test on production with the tester's own Strava account (upload, edit, delete), because the only public callback URL and the only subscription are production's. A separate Strava dev app would be needed to do it from UAT.

## 6. Queue (one thing at a time)
1. This documentation (done).
2. Decide and build the deploy script and UAT environment.
3. Test mode (fake Strava, seeder, simulator).
4. Fix the past-competition history bug, then webhook hardening, CSRF, `FBC-92`.

Also open: record the one-time Strava subscription steps in Confluence and `FBC-52` (WildFly setup doc); delete the stale `STRAVA_CALLBACK_URL` on the local WildFly or point it at something real.

## 7. Update 2026-11-23: deploys, Strava usage and security fixes

### Deploying
- `scripts/deploy.sh prod` is the way to deploy (see section 4). Five deploys were done on 2026-11-23, each with a database backup and exactly one timer afterwards.
- **A deploy does NOT reload from Strava.** In the 4 minutes after each of the first three deploys there were zero Strava calls. The only startup call is `GET /push_subscriptions` (one request). Where Strava calls appeared after a deploy they came from real athletes' uploads: each webhook `create` costs a token refresh plus several activity pages for that athlete (`FBC-91` will fix this). The nightly 00:01 (Sydney) job also rebuilds every active competition.
- Production nginx passes `Host` and `X-Forwarded-Host` (the real site name), `X-Forwarded-Proto` and `X-Forwarded-For`; WildFly runs with `proxy-address-forwarding`.
- Config mismatch seen in the log: production's `STRAVA_CALLBACK_URL` has no `www`, but the real subscription (id 348508) uses `https://www.frankiesbootcamp.com/api/strava/webhook`. It falls back to the first subscription and logs a WARNING. Fix the property on the VM at some point.

### Security fixes (in the repo; deploy when convenient)
- **CSRF:** `OriginCheckFilter` rejects POST/PUT/PATCH/DELETE that came from another site (uses `Sec-Fetch-Site`, then `Origin`, then `Referer`; requests with none of those are allowed because browsers always send at least `Origin` on cross-site POSTs). The Strava webhook path is exempt. Extra allowed hosts: `CSRF_ALLOWED_HOSTS` system property. The session cookie SameSite=Lax is requested from code (`SessionCookieListener`); WildFly 34 ignores it, so check the `Set-Cookie` header on production after deploying (see local-test-server.md). The `web.xml` cookie-config attribute must NOT be used: WildFly rejects it.
- **Accepted for now:** `/logout` and `/switch-user` are still GET links, so another site can log a user out. Low impact; changing it means reworking the profile menu.
- **Webhook:**
  - An unset `STRAVA_VERIFY_TOKEN` no longer accepts an empty token (the handshake is refused).
  - `delete` and `hidden` events are only applied after Strava confirms (using the athlete's own token) that the activity is gone (404) or hidden (403). One extra API call each. If Strava answers 429/5xx the event is not applied (`WebhookGuard`).
  - `update` with a type change now refreshes the token first, and no longer removes the activity before it knows the re-fetch worked.
  - Unknown athletes are ignored, and failures are logged instead of vanishing inside the executor.
  - Still accepted: if the subscription id cannot be loaded the event is processed anyway (otherwise every real update would be dropped); the id is not a secret so this check was never real protection.
  - Not done: a shared secret in the callback URL (would need the Strava subscription recreated by hand).
- Tests: `OriginCheckFilterTest`, `WebhookGuardTest`.

### Still to do before opening competition creation to everyone
- Cap invites per day/competition and competitions per user (invite emails go out from the app's mail account).
- Replace the hard-coded `CompetitionAccessService` email allowlist with something you control (note `support@mail.frankiesbootamp.com` looks misspelled).
- Check the Strava app's athlete capacity and plan for API limits (about 100 requests per 15 minutes, 1,000 per day by default): `FBC-91` first.
- OpenAI spend limit on the key, and `FBC-100` (sick week approval).
- AI model: changed from retired `gpt-4` to `gpt-4.1-mini` (override with the `OPENAI_MODEL` system property); the unmaintained `theokanning` OpenAI client should be replaced.

### Competition and invitation limits (built 2026-11-23, in the repo, not yet deployed)
Why: stop invite spam and create / invite / delete loops. Every limit counts against two append-only log tables, `competition_creation_log` and `invite_send_log` (created automatically on first use, no foreign keys), so deleting a competition never refunds anything. Windows use the database clock.

| Rule | Default | System property (WildFly `standalone.xml`) |
|---|---|---|
| Live competitions you ADMINISTER (being a plain member of others is unlimited) | 3 | `BOOTCAMP_LIMIT_LIVE_COMPETITIONS` |
| Competitions created per rolling 30 days (deleted ones still count) | 3 | `BOOTCAMP_LIMIT_CREATED_PER_30_DAYS` |
| Members plus pending invitations per competition | 30 | `BOOTCAMP_LIMIT_MAX_MEMBERS` |
| Invites sent per user per 24 hours | 30 | `BOOTCAMP_LIMIT_INVITES_PER_USER_PER_DAY` |
| Invites sent per user per 30 days | 90 | `BOOTCAMP_LIMIT_INVITES_PER_USER_PER_30_DAYS` |
| Invites to one email address, from anyone, per 14 days | 3 | `BOOTCAMP_LIMIT_INVITES_PER_EMAIL_PER_14_DAYS` |
| Invite emails sent by the whole app per 24 hours (logs an ERROR when hit) | 150 | `BOOTCAMP_LIMIT_INVITES_APP_WIDE_PER_DAY` |
| Account age before creating competitions / inviting | 24 hours | `BOOTCAMP_LIMIT_MIN_ACCOUNT_AGE_HOURS` |
| Invite message length (links are always stripped) | 280 chars | `BOOTCAMP_LIMIT_INVITE_MESSAGE_CHARS` |

- Where enforced: `CompetitionLimitService` (rules, tested), `CompetitionLimitRepository` (storage), called from `CompetitionSetupService` (create, direct join), `CompetitionInvitationService` (bulk invite, invite existing athlete, accept). Accepting needs a real free seat; invites and direct joins count pending invitations as seats.
- A bulk invite sends as many as the tightest limit allows and reports the rest as "not sent, <reason>".
- Deleting a competition is now only allowed while you are its only member (`ManageCompetitionsServlet`); otherwise end it. Ending keeps everyone's history.
- Who may create/join competitions: `BOOTCAMP_COMPETITION_CREATORS` system property. Unset = the old built-in list; comma-separated emails = only those; `*` = everyone signed in. The limits above apply either way. (The built-in list still has the probably misspelled `support@mail.frankiesbootamp.com`.)
- Sports per competition (`FBC-37`, first slice): a competition can narrow which sports count (default: all, "All Sports Equal"). Chosen when the competition is created (tick-boxes under "Which sports count?"), stored in `competitions.eligible_sports` as `Run|Walk` style names (the names the scoring uses, from `SportsUtils.getAllSportTypes()`; NULL = all sports; the column is added on startup like the other DDL). The filter is applied where activities are turned into scored sports (`PersistentActivityProcessService.rebuildAthleteStateForCompetition`, which every persistent webhook and refresh path goes through), so a non-eligible activity is simply not scored in that competition. The competitions page shows "Counts only: ..." for restricted ones. Not yet: changing the sports of an existing competition (needs a rebuild of every member), showing the sports on the invitation page, per-competition distance ratios (`FBC-38`).
- `scripts/deploy.sh` now rolls back to the previous WAR automatically if the new one fails to start, fails the health check, or leaves the wrong number of timers.

### Verified on the test server (2026-11-23)
The webhook hardening was exercised end to end against the fake Strava (`e2e/03-dashboards-webhook-quotas.sh`): an empty or wrong verify token is refused; an empty event is acknowledged; a forged delete or hide for an activity that still exists is ignored (log: "not applied (Strava says VISIBLE)"); a wrong subscription id is ignored; a real delete and a real hide are applied; a create adds the activity; an expired token is refreshed before a type-change update. The competition limits and invite quotas were verified in `e2e/02` and `e2e/03` (members plus pending never exceed 30; deleting a competition does not refund anything).

### Sport catalogue: every Strava sport now scores (2026-11-23, committed, not yet deployed)
Before this, an activity whose Strava type the scoring did not know (Pickleball, Tennis, Padel, Badminton, Yoga, treadmill/Zwift runs, rowing on water, snow sports and others) was silently dropped. `SportCatalog` (in `sport/`) adds about 40 sports from a simple table; the original sports keep their own classes and values, so existing scoring is unchanged. Unknown sports are still not scored but are now logged per rebuild ("Not scored (sport unknown to the app)") so they can be added.

- Yardstick: 1 km of running is about 1 point, which is about one MET-hour (MET = effort relative to sitting still, Compendium of Physical Activities). Time-based sports earn MET-like points per hour; distance-based sports earn points per km.
- Racquet sports (agreed): Pickleball 4, Tennis 6, Padel 4.5, Badminton 4.5, Table tennis 3.5, Squash 6.5, Racquetball 6.5 per hour. So 2 hours of pickleball is 8 points. (People who log pickleball as a Workout still get 5 per hour; that cannot be policed.)
- Others per hour: HIIT/Crossfit/Hybrid racing 8, Physiotherapy 2.5, Yoga 2.5, Pilates 3, Dance 5, Stair stepper 7.5, Basketball 6, Volleyball 4, Cricket 4, Skateboarding 5, Inline skate 7.5, Roller ski 8, Rock climbing 6, Ice skate 6, Alpine ski 4.5 and Snowboard 4.5 (the lift is in the moving time), Nordic ski 8, Backcountry ski 7, Snowshoe 6, Windsurf 5, Kitesurf 5.5, Sailing 3. Per km: Canoe 1.0, Rowing 0.7, Virtual run 1.0, Wheelchair 0.7, Handcycle 0.5, Velomobile 0.3.
- Wheelchair, Handcycle and Physiotherapy are never used as the AI's joke "try this sport next week".
- Strava's exact identifiers for the newest sports (Padel, Dance, Basketball, Volleyball, Cricket, Hybrid racing, Physiotherapy) could not be confirmed from here; the lookup ignores case, spaces and punctuation, and anything that still does not match shows up in the "Not scored" log line.
- Because each nightly rebuild refetches the whole competition, activities of newly supported sports in past weeks of an all-sports competition will start to count after the next rebuild (a small upward correction for the people who played them). Competitions that narrowed their sports are unaffected.

### Would science-based values for the existing sports change the leaderboard? (analysis, not applied)
The existing multipliers were compared with MET values: most match (Run, Trail run, Walk, Soccer, Gravel, MTB, Virtual ride, Workout); too low are Hike, Golf and Road ride; too high are Swim, Kayak, Virtual row, Elliptical, Stand-up paddling, Surf, E-bikes and Weight training. The app's own `WeeklyPerformance` scoring was replayed over the stored weekly sport totals of the two real competitions (a replay check against the stored weekly scores matched exactly). Result: in both competitions the top 3 and the winner do not change; 4 athletes of 18 (and 4 of 15) swap with an adjacent neighbour, always pairs that were within about 0.1 to 1.6 points of each other. Leaving weight training and surf alone changes 2 positions in one competition and 5 in the other (different pairs), so those two sports drive most of the movement. Nothing was changed; the plan is a per-competition scoring version so new competitions can use the science values while existing ones keep today's.

### Swim and Golf corrected, scoring page generated from the rules (2026-11-23)
- Swim 5.0 to **3.5 points per km** (lap swimming is about 6 to 8 METs, so 5 per km was 30 to 50 percent generous) and Golf 0.75 to **1.7 points per km** (walking a round with clubs is about 4 METs, so the old value was roughly half). Both are little used. Replaying the real scoring over the stored weekly data of the two real competitions: **no athlete changes position** under these two changes alone. The next nightly rebuild applies them to past weeks of existing competitions.
- Remaining sports furthest from the MET values (not changed): Surf (about 2x too high and the most-used of them), E-bikes, Virtual row, Kayak, Elliptical, Stand-up paddling (all generous), Hike (about 45 percent low) and Road ride (about 18 percent low). Weight training was judged close enough.
- The public scoring page (`/scoring`, also shown in the app) now lists every sport by category (foot, cycling, water, winter, team, racket, strength and fitness, other) with its points per km or per hour and an example. It is generated by `SportRates` from the same constants and catalogue the scoring uses, and `SportRatesTest` fails if a listed value ever differs from what the scoring awards, or if a scored sport has no category.

Update (same day): **Golf is now 0.8 points per km, not 1.7.** The 1.7 was derived from time (walking a round with clubs is about 4 METs, but golfers cover only about 2 km per hour, so per hour it looked right and per km it looked generous). The group's rule of thumb is that a golf km should sit between a walk km (0.75) and a hike km (0.85), so it is 0.8; this makes golf roughly 2 points per hour, below the MET value, which was accepted because golf is little used. Hike stays at 0.85: a hike km does not exceed a run km (1.0); the idea of an elevation bonus (climbing is what makes a hike hard) is parked as a scoring-version feature.

### Global admin, and what a full refresh really costs (2026-11-23)
- **Global admin:** the full refresh (`POST /api/Athletes/maintenance/refresh-all`) and `GET /api/Athletes/allAthleteSummary?forceRecalc=true` are now for top-level admins only, through `CompetitionAccessService.isGlobalAdmin` (the owner by default; `BOOTCAMP_ADMIN_EMAILS` overrides, comma separated, and a `*` is ignored). Before, `refresh-all` allowed anyone on the competition creators list, so opening creation to everyone (`BOOTCAMP_COMPETITION_CREATORS=*`) would have let any user trigger a full Strava refresh. Verified on the test server: a creator-allowed normal user is refused and nothing starts; the owner's refresh runs; no login gives 401. (A refused call returns HTTP 200 with the body `401`, an old quirk of these endpoints.)
- **Cost of a full refresh (measured 2026-11-23):** it is per athlete per competition, not per athlete: 46 athlete-in-competition pairs for 19 distinct athletes, 7,915 activities, about 107 activity pages (100 per page) plus up to about 19 token refreshes: roughly 125 Strava calls, not hundreds. CORRECTION (checked 2026-11-24): the nightly 00:01 (Sydney) job does NOT do the same. It processed 18 athletes (the main competition) in the 13:00 UTC hour on each of the last three nights, about 50 calls, with zero failed pages; the 106 and 123 pages counted earlier for 21 and 22 Nov were whole-day totals that included webhook-triggered rebuilds. Only the manual full refresh covers every active competition (about 125 calls).
- **Latent risk found (not fixed):** `StravaService.getAthleteActivitiesForPeriod` treats a failed page (HTTP 500, or 429 when rate limited) as the end of the data and returns what it has. The rebuild then deletes and recreates that athlete's derived rows from a truncated list, so a failed page would shrink their history until the next good rebuild. The logs show 84 such failed pages, in old bursts (Dec 2025, May 2026 and a few others), none recently. Fix when convenient: if any page fails, abort that athlete's rebuild and keep the existing rows (and retry later).

### Stored XSS in competition names, fixed (2026-11-23); readiness to open competition creation
**Found while checking readiness:** competition names were printed into pages without escaping in about 20 places (the header on every page, the competitions page, the dashboard timing summary, onboarding pages, the confirm-dialogs) and nothing cleaned a name on creation. With creation open to everyone, a competition named with markup would run in other people's browsers. Fixed: `HtmlText.escape` and `HtmlText.jsInAttribute` (JavaScript-then-HTML escaping for the End/Leave confirm dialogs) are used at every place a competition name or display name is printed (17 JSP places plus the Java-built timing summary), and creation refuses names over 80 characters or containing `<`, `>` or control characters. Tested by `HtmlTextTest`, `CompetitionSetupServiceTest` and `e2e/06-hostile-names-are-harmless.sh` (a hostile name written straight into the database is shown as visible text on the dashboard and competitions pages). Still to audit: other user-supplied text that reaches an AI prompt (a competition name goes into the AI prompt) or an invitation email body (plain text, but a name could contain a link).

**Open items before setting `BOOTCAMP_COMPETITION_CREATORS=*`:**
1. Strava capacity and limits: CHECKED 15 Dec 2026 on the Strava API settings page: 999 athletes allowed (22 connected), read limits 300 per 15 minutes and 3,000 per day. Usage is about 77-134 calls a day; the nightly burst is about 50 calls in 15 minutes (about 2.6 per athlete), so the 15-minute limit is reached at roughly 100+ athletes (plan for 70-80 as activity counts grow through the year). Spread the nightly job (pause between athletes) from about 50 athletes. Token refreshes do not appear to count.
2. Failed Strava pages: FIXED in commit 01ba52d (not yet deployed at the time of writing). StravaService throws when any page fails; the full rebuild skips that athlete, keeps their stored results and logs "Skipped athlete".
3. Sick weeks are self-service (`FBC-100` wants admin approval).
4. OpenAI spend limit on the key; the AI features run per user.
5. "Delete my account": built (self-service at /app/delete-account, in the profile menu). Removes the person's rows in every table, asks Strava to revoke access, blocks the only admin of a competition that still has other members, replaces their name in stored weekly winners with "Former member" (live competitions rebuild winners nightly anyway). Privacy page updated (Auth0, OpenAI chat, backups kept up to 30 days). STILL TO DO: the contact address on the privacy page is misspelled (frankiesbootamp.com) and needs the right one; the old table athletes_bck_20260609 in the production database holds a copy of every athlete's email and name and is not touched by a deletion, so it should be dropped; the automated e2e scenario for deletion has not been run (SQL was checked by hand against the test database).
6. Alerting and a practised restore (single VM, nightly dump to Azure Blob).
Done and verified: webhook hardening, cross-site request check, invite and creation limits, the global-admin-only refresh, escaping of names.
