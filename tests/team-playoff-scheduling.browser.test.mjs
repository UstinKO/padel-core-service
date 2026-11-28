import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
import { fileURLToPath } from 'node:url';
const require = createRequire(new URL('../frontend/package.json', import.meta.url));
const { chromium } = require('@playwright/test');
const root = fileURLToPath(new URL('../', import.meta.url));

test('ожидание и подтверждение исключений RU/ES/EN на телефоне и компьютере', async t => {
    const browser = await chromium.launch();
    try {
        for (const lang of ['ru', 'es', 'en']) for (const width of [390, 1280]) {
            await t.test(`${lang}/${width}`, async () => {
                const context = await browser.newContext({ viewport: { width, height: 844 }, locale: lang });
                const page = await context.newPage();
                await page.clock.install();
                let safe = false;
                await page.route('http://schedule.test/**', route => route.request().url().includes('qual-safety')
                    ? route.fulfill({ json: { safe, reason: 'remainder', affectedTeams: [9, 10] } })
                    : route.fulfill({ contentType: 'text/html', body: `<!doctype html><html lang="${lang}"><head><meta name="viewport" content="width=device-width, initial-scale=1"></head><body><button id="opener">Open</button><div id="schedulingWaits"></div><script>const TOURNAMENT_ID=1;window.APP_MESSAGES={};function showToast(){}function refreshCourtBoard(){}</script></body></html>` }));
                await page.goto('http://schedule.test/fixture');
                for (const name of ['i18n/t.js', 'team-playoff-scheduling-messages.js', 'team-playoff-scheduling.js']) {
                    await page.addScriptTag({ path: root + 'src/main/resources/static/js/' + name });
                }
                await page.addStyleTag({ path: root + 'src/main/resources/static/css/team-playoff-scheduling.css' });
                await page.evaluate(() => window.teamPlayoffSchedule.update({ teams: [
                    { teamId: 1, number: 1, currentSeconds: 600, maximumSeconds: 900, totalSeconds: 1200, reason: 'preserve_remainder' },
                    { teamId: 2, number: 2, currentSeconds: null, maximumSeconds: 0, totalSeconds: 0, reason: 'not_arrived' }
                ] }));
                const copy = await page.evaluate(() => ({ confirm: t('team_playoff.schedule.confirm'), cancel: t('team_playoff.schedule.cancel'), title: t('team_playoff.schedule.wait_title') }));
                assert.equal(await page.locator('summary').textContent(), copy.title);
                await page.locator('summary').click();
                await page.clock.fastForward(60000);
                assert.match(await page.locator('[data-team-wait="1"] [data-wait-timer]').textContent(), /11/);
                assert.equal(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth), true);
                await page.evaluate(() => window.teamPlayoffSchedule.update({ teams: [], completable: false, affectedTeams: [9,10] }));
                assert.match(await page.locator('[data-scheduling-warning]').textContent(), /9, 10/);
                await page.locator('#opener').focus();
                await page.evaluate(() => { window.answer = window.teamPlayoffSchedule.approval(6, 8); });
                await page.locator('dialog').waitFor();
                assert.match(await page.locator('dialog').textContent(), /9, 10/);
                assert.equal(await page.locator('dialog').evaluate(el => {
                    const box = el.getBoundingClientRect();
                    return box.left >= 0 && box.right <= innerWidth;
                }), true);
                await page.getByRole('button', { name: copy.confirm, exact: true }).click();
                assert.equal(await page.locator('dialog').isVisible(), true);
                await page.locator('textarea').fill('Осознанное исключение организатора');
                await page.getByRole('checkbox').check();
                await page.getByRole('button', { name: copy.confirm, exact: true }).click();
                assert.deepEqual(await page.evaluate(() => window.answer), { approvedOverride: true, overrideReason: 'Осознанное исключение организатора' });
                assert.equal(await page.locator('#opener').evaluate(el => el === document.activeElement), true);
                await page.evaluate(() => { window.answer = window.teamPlayoffSchedule.approval(6, 8); });
                await page.locator('dialog').waitFor();
                await page.getByRole('button', { name: copy.cancel, exact: true }).click();
                assert.equal(await page.evaluate(() => window.answer), null);
                safe = true;
                assert.deepEqual(await page.evaluate(() => window.teamPlayoffSchedule.approval(1, 3)), {});
                assert.equal(await page.locator('dialog').count(), 0);
                await context.close();
            });
        }
    } finally { await browser.close(); }
});
