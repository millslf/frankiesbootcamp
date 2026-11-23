// Real-browser check of the two-step competition wizard and of editing a competition, with the Content Security Policy enforced.
// Uses its own test user, so run it against the test server (CSP_MODE=enforce) after or without e2e/run-all.sh:
//   cd e2e/browser && node wizard-browser-check.js
const { chromium } = require('playwright');

const BASE = process.env.BASE || 'http://localhost:8082';
const STAMP = String(Date.now()).slice(-6);
let failures = 0;
const ok = (m) => console.log('  PASS  ' + m);
const bad = (m) => { failures++; console.log('  FAIL  ' + m); };
const check = (cond, pass, fail) => (cond ? ok(pass) : bad(fail));
const inDays = (n) => new Date(Date.now() + n * 86400000).toISOString().slice(0, 10);

(async () => {
  const browser = await chromium.launch();
  const context = await browser.newContext({ viewport: { width: 420, height: 900 } });
  const email = `wizard${STAMP}@test.local`;
  await context.request.post(BASE + '/test-login', { form: { email, name: 'Wizard Tester' }, headers: { Origin: BASE }, maxRedirects: 0 });
  const linked = await context.request.get(`${BASE}/test-strava/authorize/new?redirect_uri=${BASE}/api/Auth&state=popup&first=Wiz&last=Ard${STAMP}&sex=F`);
  check(linked.status() === 200, 'test user linked to the fake Strava', 'linking returned ' + linked.status());

  const page = await context.newPage();
  const problems = [];
  page.on('pageerror', (e) => problems.push('script error: ' + e.message));
  page.on('console', (m) => { if (/Content Security Policy|Refused to/.test(m.text())) problems.push(m.text().slice(0, 160)); });
  const noProblems = (label) => { check(problems.length === 0, label + ': no script errors or policy violations', label + ': ' + problems.join(' | ')); problems.length = 0; };

  console.log('== Step 1 of the wizard');
  await page.goto(BASE + '/app/competition-setup', { waitUntil: 'networkidle' });
  check(await page.locator('[data-wizard-step="1"]').isVisible(), 'step 1 is shown first', 'step 1 is not visible');
  check(!(await page.locator('[data-wizard-step="2"]').isVisible()), 'step 2 is hidden', 'step 2 is visible too early');
  await page.fill('#competitionName', 'Wizard Comp ' + STAMP);
  await page.locator('[data-wizard-next]').click();
  check(await page.locator('[data-wizard-step="1"]').isVisible(), 'Next is refused while the start date is empty', 'moved on without a start date');

  await page.fill('#startDate', inDays(30));
  await page.fill('#startingGoal', '15');
  await page.locator('[data-wizard-next]').click();
  check(await page.locator('[data-wizard-step="2"]').isVisible(), 'Next opens step 2', 'step 2 did not open');
  const summary = await page.locator('[data-wizard-summary]').innerText();
  check(summary.includes('Wizard Comp ' + STAMP) && summary.includes('every sport counts'), 'summary reads: "' + summary + '"', 'unexpected summary: ' + summary);
  noProblems('step 2');

  console.log('== Step 2: choosing sports');
  check(await page.locator('#sportsAll').isChecked(), '"Everything counts" is the default', 'default is not "everything counts"');
  check(!(await page.locator('[data-sports-picker]').isVisible()), 'the sport list is hidden until asked for', 'the sport list is already open');
  await page.locator('#sportsPick').check();
  check(await page.locator('[data-sports-picker]').isVisible(), 'choosing "only the sports I pick" shows the list', 'the list did not open');
  const groups = await page.locator('[data-sport-group]').count();
  check(groups >= 6, groups + ' sport groups are listed', 'only ' + groups + ' groups');
  await page.locator('[data-competition-create-button]').click();
  await page.waitForTimeout(300);
  check(await page.locator('[data-sports-error]').isVisible() && page.url().includes('competition-setup'), 'creating with no sport ticked is refused with a message', 'it was not refused');
  await page.locator('#sport-Run').check();
  await page.locator('#sport-Walk').check();
  const summary2 = await page.locator('[data-wizard-summary]').innerText();
  check(summary2.includes('2 sports count'), 'summary counts the picked sports', 'unexpected summary: ' + summary2);
  await page.locator('[data-wizard-back]').click();
  check(await page.locator('[data-wizard-step="1"]').isVisible(), 'Back returns to step 1', 'Back did not work');
  await page.locator('[data-wizard-next]').click();
  await Promise.all([page.waitForURL(/competition-invitations/), page.locator('[data-competition-create-button]').click()]);
  ok('the competition was created and the invitation page opened');
  noProblems('create');

  console.log('== The sports were saved, and Edit shows them');
  await page.goto(BASE + '/app/competitions', { waitUntil: 'networkidle' });
  const row = page.locator('li.list-group-item', { hasText: 'Wizard Comp ' + STAMP });
  check((await row.innerText()).includes('Counts only'), 'the competitions page says it counts only some sports', 'no "Counts only" line');
  await row.getByRole('link', { name: 'Edit' }).click();
  await page.waitForURL(/competition-setup\?edit=/);
  check((await page.locator('#competitionName').inputValue()) === 'Wizard Comp ' + STAMP, 'the edit form is filled with the current name', 'name not prefilled');
  check((await page.locator('#startDate').inputValue()) === inDays(30), 'and the start date', 'start date not prefilled: ' + await page.locator('#startDate').inputValue());
  check((await page.locator('#startingGoal').inputValue()) === '15', 'and the goal', 'goal not prefilled');
  await page.locator('[data-wizard-next]').click();
  check(await page.locator('#sportsPick').isChecked() && await page.locator('#sport-Run').isChecked() && !(await page.locator('#sport-Swim').isChecked()), 'and the chosen sports', 'sports not prefilled');

  console.log('== Changing it before it starts');
  await page.locator('#sportsAll').check();
  await page.locator('[data-wizard-back]').click();
  await page.fill('#competitionName', 'Wizard Renamed ' + STAMP);
  await page.fill('#startDate', inDays(40));
  await page.locator('[data-wizard-next]').click();
  await Promise.all([page.waitForURL(/\/app\/competitions$/), page.locator('[data-competition-create-button]').click()]);
  const row2 = page.locator('li.list-group-item', { hasText: 'Wizard Renamed ' + STAMP });
  const text2 = await row2.innerText();
  check(await row2.count() === 1 && !text2.includes('Counts only'), 'renamed, and now every sport counts', 'edit did not apply: ' + text2.replace(/\n/g, ' | '));
  noProblems('edit before start');

  console.log('== A competition that has started: only the name');
  await page.goto(BASE + '/app/competition-setup', { waitUntil: 'networkidle' });
  await page.fill('#competitionName', 'Started Comp ' + STAMP);
  await page.fill('#startDate', inDays(-10));
  await page.locator('[data-wizard-next]').click();
  await Promise.all([page.waitForURL(/competition-invitations/), page.locator('[data-competition-create-button]').click()]);
  await page.goto(BASE + '/app/competitions', { waitUntil: 'networkidle' });
  await page.locator('li.list-group-item', { hasText: 'Started Comp ' + STAMP }).getByRole('link', { name: 'Edit' }).click();
  await page.waitForURL(/competition-setup\?edit=/);
  check(await page.locator('#competitionName').isEnabled(), 'the name can be edited', 'the name is locked');
  check(await page.locator('#startDate').isDisabled() && await page.locator('#endDate').isDisabled() && await page.locator('#startingGoal').isDisabled() && await page.locator('#timezone').isDisabled(), 'dates, timezone and goal are locked', 'something that should be locked is editable');
  check(!(await page.locator('[data-wizard-next]').count()), 'there is no second step', 'a second step is offered');
  await page.fill('#competitionName', 'Started Renamed ' + STAMP);
  await Promise.all([page.waitForURL(/\/app\/competitions$/), page.getByRole('button', { name: 'Save name' }).click()]);
  const text3 = await page.locator('li.list-group-item', { hasText: 'Started Renamed ' + STAMP }).innerText();
  check(text3.includes('Start: ' + new Date(inDays(-10) + 'T12:00:00Z').toLocaleDateString('en-GB', { day: '2-digit', month: 'short', year: 'numeric', timeZone: 'UTC' })), 'renamed, and the start date did not move', 'unexpected row: ' + text3.split(String.fromCharCode(10)).join(' | '));
  noProblems('edit after start');

  console.log('== Someone else cannot edit it');
  const other = await browser.newContext();
  await other.request.post(BASE + '/test-login', { form: { email: 'stranger' + STAMP + '@test.local', name: 'Stranger' }, headers: { Origin: BASE }, maxRedirects: 0 });
  await other.request.get(`${BASE}/test-strava/authorize/new?redirect_uri=${BASE}/api/Auth&state=popup&first=Str&last=Anger${STAMP}&sex=M`);
  const href = await page.locator('li.list-group-item', { hasText: 'Started Renamed ' + STAMP }).getByRole('link', { name: 'Edit' }).getAttribute('href');
  const attempt = await other.request.get(BASE + href, { maxRedirects: 0 });
  check(attempt.status() === 302, 'a non-admin is redirected away from the edit page', 'a non-admin got HTTP ' + attempt.status());
  const post = await other.request.post(BASE + '/app/competition-setup', { form: { action: 'update', competitionId: href.split('=')[1], competitionName: 'Hijacked' }, headers: { Origin: BASE }, maxRedirects: 0 });
  await page.goto(BASE + '/app/competitions', { waitUntil: 'networkidle' });
  check((await page.locator('li.list-group-item', { hasText: 'Hijacked' }).count()) === 0, 'and cannot rename it by posting directly', 'a non-admin renamed the competition');

  console.log('== Search existing users: only from 3 letters, and as you type');
  const compId = href.split('=')[1];
  await page.goto(`${BASE}/app/competition-invitations?competitionId=${compId}`, { waitUntil: 'networkidle' });
  const box = page.locator('input[name="q"]');
  await box.fill('St');
  await page.waitForTimeout(700);
  check((await page.locator('[data-candidate-results]').innerText()).includes('at least 3 letters'), 'two letters: asks for at least 3', 'no hint for two letters');
  check((await page.locator('[data-candidate-results] .list-group-item').count()) === 0, 'two letters: nothing is listed', 'two letters listed people');
  await box.fill('Str');
  await page.locator('[data-candidate-results] .list-group-item').first().waitFor({ timeout: 5000 }).catch(() => {});
  const found = await page.locator('[data-candidate-results]').innerText();
  check(found.includes('Stranger'), 'three letters: the person appears without pressing Search', 'no result for "Str": ' + found.replace(/\s+/g, ' ').slice(0, 120));
  check(page.url().includes('competitionId') && !page.url().includes('q='), 'the page did not reload', 'the page reloaded');
  await box.fill('Zzzzqq');
  await page.waitForTimeout(900);
  check((await page.locator('[data-candidate-results]').innerText()).includes('No one found'), 'no match says so', 'no "No one found" message');
  const direct = await page.request.get(`${BASE}/app/competition-invitations?competitionId=${compId}&q=St`);
  check(!(await direct.text()).includes('Stranger'), 'asking the server directly with 2 letters returns no people', 'the server listed people for 2 letters');
  noProblems('search');

  await browser.close();
  console.log('\nfailures: ' + failures);
  process.exit(failures);
})().catch((e) => { console.error(e); process.exit(99); });
