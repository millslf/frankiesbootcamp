// Real-browser check of the "add participants" page under the ENFORCED Content Security Policy: the past participants list is
// filtered as you type, Invite works without a page reload and shows "Invited ✓", and nothing is blocked.
// Run after e2e/08-past-participants-and-search.sh (it leaves Pam with a new competition and Ro in her past list).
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
  const comp = sql("SELECT id, name FROM competitions WHERE name LIKE 'Pam New Comp %' ORDER BY id DESC LIMIT 1").split('\t');
  const email = sql(`SELECT u.email FROM app_users u JOIN competition_athlete ca ON ca.athlete_id=u.athlete_id WHERE ca.competition_id=${comp[0]} LIMIT 1`);
  const browser = await chromium.launch();
  const context = await browser.newContext({ viewport: { width: 400, height: 800 } });
  await context.request.post(BASE + '/test-login', { form: { email, name: 'Pam Plan' }, headers: { Origin: BASE }, maxRedirects: 0 });
  const page = await context.newPage();
  const problems = [];
  page.on('pageerror', (e) => problems.push(e.message));
  page.on('console', (m) => { if (/Content Security Policy|Refused to/.test(m.text())) problems.push(m.text().slice(0, 200)); });
  let navigations = 0;
  page.on('framenavigated', (f) => { if (f === page.mainFrame()) navigations++; });

  await page.goto(`${BASE}/app/competition-invitations?competitionId=${comp[0]}`);
  const rows = page.locator('[data-past-row]');
  check((await rows.count()) >= 1, 'past participants are listed (' + (await rows.count()) + ')', 'no past participant rows');
  check((await page.locator('[data-past-row] .user-avatar-placeholder, [data-past-row] img').count()) >= 1, 'each row has a photo or placeholder', 'rows have no avatar');
  const overflow = await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth);
  check(overflow, 'no sideways scrolling on a phone-width screen', 'page is wider than the screen');
  const maxH = await page.evaluate(() => getComputedStyle(document.querySelector('[data-past-list]')).maxHeight);
  check(/vh|px/.test(maxH) && maxH !== 'none', 'the list scrolls inside a limited height (' + maxH + ')', 'list has no max height');

  await page.fill('input[name="q"]', 'zzzz');
  await page.waitForTimeout(200);
  check((await page.locator('[data-past-row]:visible').count()) === 0, 'typing something that matches nobody hides the list', 'rows still visible');
  check(await page.locator('[data-past-empty]').isVisible(), 'a hint says nothing matched', 'no hint shown');
  await page.fill('input[name="q"]', 'ro');
  await page.waitForTimeout(200);
  check((await page.locator('[data-past-row]:visible').count()) >= 1, 'typing part of a name shows the match again', 'match did not come back');

  // Hide a person from my own list, and restore them.
  await page.fill('form[data-candidate-search] input[name="q"]', '');
  await page.waitForTimeout(300);
  const rowsBefore = await page.locator('[data-past-row]').count();
  if (rowsBefore > 0) {
    const nav0 = navigations;
    await page.locator('[data-past-row] form[data-hide-form] button').first().click();
    await page.waitForTimeout(800);
    check((await page.locator('[data-past-row]').count()) === rowsBefore - 1, 'the x removes the person from the list', 'row still there');
    check(navigations === nav0, 'hiding does not reload the page', 'page reloaded when hiding');
    await page.reload();
    check((await page.locator('[data-hidden-list] li').count()) >= 1, 'after a reload they are under Hidden', 'no Hidden list');
    await page.locator('[data-hidden-list] summary').click();
    await page.locator('[data-hidden-list] button:has-text("Restore")').first().click();
    await page.waitForLoadState('load');
    check((await page.locator('[data-past-row]').count()) === rowsBefore, 'Restore brings them back', 'not restored');
  } else {
    bad('no past participant row to hide in this check');
  }
  const before = navigations;
  const row = page.locator('[data-past-row]:visible').first();
  await row.locator('form[data-invite-form] button[type=submit]').click();
  await page.waitForSelector('[data-past-row]:visible .badge:has-text("Invited")', { timeout: 8000 }).catch(() => {});
  check((await page.locator('.badge:has-text("Invited")').count()) >= 1, 'the row now says Invited ✓', 'no Invited badge');
  check(navigations === before, 'the page did not reload', 'the page reloaded');
  // Email addresses become removable bubbles.
  const chipInput = page.locator('[data-email-chips] input');
  await chipInput.scrollIntoViewIfNeeded();
  await chipInput.fill('first@example.org,');
  check((await page.locator('.email-chip').count()) === 1, 'a comma turns a valid address into a bubble', 'no bubble after comma');
  await chipInput.fill('not-an-email ');
  check((await page.locator('.email-chip').count()) === 1, 'something that is not an email does not become a bubble', 'invalid text became a bubble');
  check(await page.locator('[data-email-chips-error]').isVisible(), 'and a message says so', 'no error message');
  await chipInput.fill('second@example.org third@example.org');
  await chipInput.press('Enter');
  check((await page.locator('.email-chip').count()) === 3, 'several pasted addresses become several bubbles', 'expected 3 bubbles, got ' + (await page.locator('.email-chip').count()));
  await chipInput.fill('FIRST@example.org ');
  check((await page.locator('.email-chip').count()) === 3, 'a duplicate (any case) is not added twice', 'duplicate added');
  await chipInput.fill('mailto:Link@example.org?subject=Hi ');
  check((await page.locator('.email-chip[data-email="Link@example.org"]').count()) === 1, 'a pasted mailto: link becomes a plain address bubble', 'mailto link not translated');
  await page.locator('.email-chip[data-email="Link@example.org"] button').click();
  await page.locator('.email-chip button').first().click();
  check((await page.locator('.email-chip').count()) === 2, 'the x removes a bubble', 'x did not remove');
  check((await page.locator('#emails').inputValue()) === 'second@example.org, third@example.org', 'the form field holds the remaining addresses', 'field: ' + (await page.locator('#emails').inputValue()));
  check(problems.length === 0, 'no CSP violations or script errors', 'problems: ' + problems.join(' | '));
  await page.screenshot({ path: process.env.TEMP + '/invite-page.png', fullPage: true });
  await browser.close();
  console.log('\nfailures: ' + failures);
  process.exit(failures);
})();
