// Real-browser check of "Delete my account" under the ENFORCED Content Security Policy: the page renders, the
// confirm dialog is wired up, the goodbye page shows, and nothing is blocked. Run LAST (it deletes a test user).
const { chromium } = require('playwright');
const BASE = process.env.BASE || 'http://localhost:8082';
let failures = 0;
const ok = (m) => console.log('  PASS  ' + m);
const bad = (m) => { failures++; console.log('  FAIL  ' + m); };
const check = (c, p, f) => (c ? ok(p) : bad(f));
(async () => {
  const browser = await chromium.launch();
  const context = await browser.newContext({ viewport: { width: 420, height: 900 } });
  await context.request.post(BASE + '/test-login', { form: { email: 'leaver@test.local', name: 'Lee Aver' }, headers: { Origin: BASE }, maxRedirects: 0 });
  await context.request.get(BASE + '/test-strava/authorize/new?redirect_uri=' + encodeURIComponent(BASE + '/api/Auth') + '&state=popup&first=Lee&last=Aver&sex=F');
  const page = await context.newPage();
  const problems = [];
  page.on('pageerror', (e) => problems.push(e.message));
  page.on('console', (m) => { if (/Content Security Policy|Refused to/.test(m.text())) problems.push(m.text().slice(0, 200)); });
  let dialogs = 0;
  page.on('dialog', async (d) => { dialogs++; await d.accept(); });
  await page.goto(BASE + '/app/delete-account');
  const body = await page.textContent('body');
  check(/DELETE/.test(body) || /linked/i.test(body), 'delete page renders', 'delete page did not render: ' + body.slice(0, 120));
  if (await page.$('#confirmation')) {
    await page.fill('#confirmation', 'DELETE');
    await Promise.all([page.waitForLoadState('load'), page.click('form[action$="/app/delete-account"] button[type=submit]')]);
    check(dialogs === 1, 'confirm dialog appeared once', 'confirm dialog count: ' + dialogs);
    check(/deleted/i.test(await page.textContent('body')), 'goodbye page shown', 'no goodbye page');
  } else {
    bad('no delete form: the test person was not linked to Strava');
  }
  check(problems.length === 0, 'no CSP violations or script errors', 'problems: ' + problems.join(' | '));
  await browser.close();
  console.log('\nfailures: ' + failures);
  process.exit(failures);
})();
