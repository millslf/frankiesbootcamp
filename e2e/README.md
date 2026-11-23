# End-to-end scenarios

Bash + curl scenarios that drive a test-mode server like a user would (login, link the fake Strava, create and join competitions, invite, webhook events, limits, dashboards). They need a test server nobody else is using and a fresh database: see `docs/ops/local-test-server.md`, then `e2e/run-all.sh`.

Scenario 3 also checks the Strava webhook hardening (forged delete/hide ignored, real ones applied, expired token refreshed) and that the server log has no unexpected ERROR lines.
Next step: move these to Playwright for real browser rendering, mobile screenshots and the animated chart.

## Browser checks (Content Security Policy)
`e2e/browser/csp-browser-check.js` drives a real Chromium (Playwright) through the dashboard tabs, the other pages and a confirm
dialog while the policy is ENFORCED, fails on any policy violation or script error, and proves an injected inline script is blocked.
Start the test server with `$env:CSP_MODE = "enforce"` (PowerShell) before `start-test-server.ps1`, run `e2e/run-all.sh` to create the
data, then: `cd e2e/browser; npm install; npx playwright install chromium; node csp-browser-check.js`.
Production runs in `report-only` until this passes on the real site; set `CSP_MODE=enforce` there to switch it on.
