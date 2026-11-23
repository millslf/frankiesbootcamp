# End-to-end scenarios

Bash + curl scenarios that drive a test-mode server like a user would (login, link the fake Strava, create and join competitions, invite, webhook events, limits, dashboards). They need a test server nobody else is using and a fresh database: see `docs/ops/local-test-server.md`, then `e2e/run-all.sh`.

Scenario 3 also checks the Strava webhook hardening (forged delete/hide ignored, real ones applied, expired token refreshed) and that the server log has no unexpected ERROR lines.
Next step: move these to Playwright for real browser rendering, mobile screenshots and the animated chart.
