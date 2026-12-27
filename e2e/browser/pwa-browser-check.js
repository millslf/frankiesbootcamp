// Real-browser check of the installable app (PWA) under the ENFORCED Content Security Policy: manifest and icons are served,
// the service worker registers, the offline page appears without a connection, and the install button/banner show up.
// Run after e2e/08-past-participants-and-search.sh (it leaves Pam with a competition).
const { chromium } = require('playwright');
const { execSync } = require('child_process');
const path = require('path');

const BASE = process.env.BASE || 'http://localhost:8082';
const root = path.resolve(__dirname, '..', '..');
const sql = (q) => execSync("bash -c '. e2e/lib.sh; sql \"$Q\"'", { cwd: root, env: { ...process.env, Q: q } }).toString().trim();
let failures = 0;
const ok = (m) => console.log('  PASS  ' + m);
const bad = (m) => { failures++; console.log('  FAIL  ' + m); };
const check = (c, p, f) => (c ? ok(p) : bad(f));

(async () => {
  const email = sql("SELECT u.email FROM app_users u JOIN competition_athlete ca ON ca.athlete_id=u.athlete_id JOIN competitions c ON c.id=ca.competition_id WHERE c.name LIKE 'Pam New Comp %' ORDER BY c.id DESC LIMIT 1");
  const browser = await chromium.launch();
  const context = await browser.newContext({ viewport: { width: 400, height: 800 } });
  const problems = [];

  const manifestResponse = await context.request.get(BASE + '/manifest.jsp');
  check(manifestResponse.status() === 200, 'the manifest is served', 'manifest status ' + manifestResponse.status());
  check(/manifest\+json|application\/json/.test(manifestResponse.headers()['content-type'] || ''), 'with the manifest content type', 'content type ' + manifestResponse.headers()['content-type']);
  const manifest = await manifestResponse.json();
  check(manifest.display === 'standalone' && manifest.name === 'Frankies Bootcamp', 'it says standalone, Frankies Bootcamp', 'manifest content: ' + JSON.stringify(manifest).slice(0, 120));
  for (const icon of manifest.icons) {
    const r = await context.request.get(new URL(icon.src, BASE + '/manifest.jsp').href);
    check(r.status() === 200 && /image\/png/.test(r.headers()['content-type'] || ''), 'icon ' + icon.sizes + ' is served', 'icon ' + icon.src + ' status ' + r.status());
  }
  const sw = await context.request.get(BASE + '/sw.js');
  check(sw.status() === 200 && /javascript/.test(sw.headers()['content-type'] || ''), 'the service worker file is served as JavaScript', 'sw.js ' + sw.status() + ' ' + sw.headers()['content-type']);

  await context.request.post(BASE + '/test-login', { form: { email, name: 'Pam Plan' }, headers: { Origin: BASE }, maxRedirects: 0 });
  const page = await context.newPage();
  page.on('pageerror', (e) => problems.push(e.message));
  page.on('console', (m) => { if (/Content Security Policy|Refused to/.test(m.text())) problems.push(m.text().slice(0, 200)); });

  // Install button and banner (the browser's real install prompt cannot be triggered here, so it is simulated)
  await page.goto(BASE + '/app/competitions');
  check((await page.locator('link[rel=manifest]').count()) === 1, 'the page links the manifest', 'no manifest link');
  check((await page.locator('link[rel=apple-touch-icon]').count()) === 1, 'and the iPhone home screen icon', 'no apple-touch-icon');
  await page.evaluate(() => {
    window.__prompted = false;
    const e = new Event('beforeinstallprompt');
    e.prompt = () => { window.__prompted = true; };
    e.userChoice = Promise.resolve({ outcome: 'accepted' });
    window.dispatchEvent(e);
  });
  await page.waitForSelector('#installAppBanner', { timeout: 3000 }).catch(() => {});
  check((await page.locator('#installAppBanner').count()) === 1, 'an Install banner appears when the browser says the app can be installed', 'no banner');
  check(!(await page.locator('#installAppBtn').evaluate((el) => el.classList.contains('d-none'))), 'and the menu has an Install app button', 'menu button still hidden');
  await page.locator('#installAppBanner button:has-text("Install")').click();
  check(await page.evaluate(() => window.__prompted), 'tapping Install opens the browser install prompt', 'prompt not opened');
  await page.locator('#installAppBanner button[aria-label="Not now"]').click().catch(() => {});

  // Service worker and offline page
  await page.goto(BASE + '/privacy.jsp');
  const registered = await page.evaluate(async () => { const r = await navigator.serviceWorker.ready; return !!r.active; });
  check(registered, 'the service worker registers and becomes active under the enforced CSP', 'service worker did not become active');
  await page.reload();
  const cached = await page.evaluate(async () => (await (await caches.open("fbc-shell-v1")).keys()).map((r) => new URL(r.url).pathname));
  check(cached.some((p) => p.endsWith("/offline.html")) && cached.some((p) => p.endsWith("icon-192.png")), "the offline page and icons are stored by the service worker", "cache holds: " + cached.join(", "));
  check(!cached.some((p) => /terms|privacy|\/app\//.test(p)), "and no real page (personal data) is stored", "cache holds pages: " + cached.join(", "));
  if (process.env.PWA_STOP_SERVER === "1") {
    // The real thing: stop the server, then open a page. The service worker must answer with the offline page. Do this last.
    execSync("powershell -NoProfile -File scripts\\local-test\\stop-test-server.ps1 -BaseDir C:\\TFS\\wildfly-test-auto", { cwd: root });
    await page.goto(BASE + "/terms.jsp").catch(() => null);
    check(/You are offline/.test(await page.locator("body").innerText().catch(() => "")), "with the server stopped, the offline page is shown", "no offline page when the server is down");
  }
  check(problems.length === 0, 'no CSP violations or script errors', 'problems: ' + problems.join(' | '));
  await browser.close();
  console.log('\nfailures: ' + failures);
  process.exit(failures);
})();
