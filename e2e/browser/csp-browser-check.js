// Real-browser checks that every page and control works while the Content Security Policy is ENFORCED.
// Needs a test server started with CSP_MODE=enforce and the data from e2e/run-all.sh (Alice owns "Test Comp One").
//   cd e2e/browser && npm install && npx playwright install chromium && node csp-browser-check.js
const { chromium } = require('playwright');

const BASE = process.env.BASE || 'http://localhost:8082';
let failures = 0;
const ok = (m) => console.log('  PASS  ' + m);
const bad = (m) => { failures++; console.log('  FAIL  ' + m); };
const check = (cond, pass, fail) => (cond ? ok(pass) : bad(fail));

(async () => {
  const browser = await chromium.launch();
  const context = await browser.newContext({ viewport: { width: 420, height: 900 } });
  const login = await context.request.post(BASE + '/test-login', {
    form: { email: 'alice@test.local', name: 'Alice Admin' }, headers: { Origin: BASE }, maxRedirects: 0 });
  check(login.status() < 400, 'logged in as Alice', 'login failed: HTTP ' + login.status());

  const page = await context.newPage();
  const violations = [];
  const pageErrors = [];
  await page.addInitScript(() => {
    window.__csp = [];
    document.addEventListener('securitypolicyviolation', (e) => window.__csp.push(e.violatedDirective + ' ' + e.blockedURI + ' ' + (e.sample || '')));
  });
  page.on('pageerror', (e) => pageErrors.push(e.message));
  page.on('console', (m) => { if (/Content Security Policy|Refused to/.test(m.text())) violations.push(m.text().slice(0, 200)); });

  const collect = async (label) => {
    const inPage = await page.evaluate(() => window.__csp || []).catch(() => []);
    const all = violations.splice(0).concat(inPage);
    check(all.length === 0, label + ': no policy violations', label + ': VIOLATIONS: ' + all.join(' | '));
    check(pageErrors.length === 0, label + ': no script errors', label + ': SCRIPT ERRORS: ' + pageErrors.splice(0).join(' | '));
    pageErrors.length = 0;
  };

  console.log('== Dashboard and its five tabs');
  await page.goto(BASE + '/app/', { waitUntil: 'networkidle' });
  if (page.url().includes('/app/competitions')) {          // no competition selected yet: open the first one
    await page.getByRole('link', { name: 'Open' }).first().click();
    await page.waitForURL((u) => !u.pathname.includes('competitions'));
    await page.waitForLoadState('networkidle');
    await page.goto(BASE + '/app/', { waitUntil: 'networkidle' });
  }
  console.log('  at ' + page.url() + ' tabs: ' + await page.evaluate(() => [...document.querySelectorAll('.tab-button')].map(e => e.tagName).join(',')));
  await collect('/app/');
  const tabs = ['history', 'leaderboard', 'honour-roll', 'insights', 'help'];
  for (const [i, tab] of tabs.entries()) {
    const button = page.locator(`button.tab-button[data-audit-tab="${tab}"]`);
    if (await button.count() === 0) { bad('tab button missing: ' + tab); continue; }
    await button.click();
    await page.waitForTimeout(500);
    const visible = await page.locator('#Tab' + (i + 1) + 'Content').isVisible();
    const active = await button.evaluate((b) => b.classList.contains('active'));
    check(visible && active, 'tab "' + tab + '" opens and is highlighted', 'tab "' + tab + '" did not open (content visible=' + visible + ', active=' + active + ')');
  }
  await collect('after clicking every tab');

  console.log('== Insights chart (script written by the server)');
  await page.locator('button.tab-button[data-audit-tab="insights"]').click();
  await page.waitForTimeout(800);
  const chartScripts = await page.evaluate(() => document.querySelectorAll('script[nonce]').length);
  check(chartScripts > 0, 'scripts carry a nonce (' + chartScripts + ')', 'no script on the page carries a nonce');
  await collect('insights');

  console.log('== Other pages');
  for (const path of ['/app/competitions', '/app/competition-setup', '/app/competition-invitations', '/scoring', '/privacy', '/terms']) {
    const r = await page.goto(BASE + path, { waitUntil: 'networkidle' });
    check(r && r.status() < 400, path + ' loads', path + ' returned ' + (r && r.status()));
    await collect(path);
  }

  console.log('== The End competition confirm dialog (inline onclick is gone)');
  await page.goto(BASE + '/app/competitions', { waitUntil: 'networkidle' });
  const endButton = page.locator('button[data-confirm^="End "]').first();
  if (await endButton.count() === 0) {
    bad('no End competition button found for Alice');
  } else {
    let message = null;
    page.once('dialog', async (d) => { message = d.message(); await d.dismiss(); });
    const before = page.url();
    await endButton.click();
    await page.waitForTimeout(600);
    check(message && message.startsWith('End '), 'the confirm dialog appeared: "' + message + '"', 'no confirm dialog appeared');
    check(page.url() === before, 'cancelling stayed on the page (nothing was ended)', 'cancelling still submitted the form');
  }
  await collect('confirm dialog');

  console.log('== The policy really blocks an injected script');
  await page.goto(BASE + '/app/', { waitUntil: 'networkidle' });
  await page.evaluate(() => {
    const s = document.createElement('script');
    s.textContent = 'window.__pwned = 1';
    document.body.appendChild(s);
  });
  await page.waitForTimeout(300);
  const pwned = await page.evaluate(() => window.__pwned);
  const blocked = await page.evaluate(() => (window.__csp || []).length);
  check(pwned === undefined, 'an injected inline script did not run', 'an injected inline script RAN: the policy is not enforcing');
  check(blocked > 0, 'the browser reported the blocked script', 'no violation reported for the injected script');

  await browser.close();
  console.log('\nfailures: ' + failures);
  process.exit(failures);
})().catch((e) => { console.error(e); process.exit(99); });
