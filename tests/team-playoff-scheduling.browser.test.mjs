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
        for (const lang of ['ru', 'es', 'en']) for (const width of [320, 390, 1280, 1366]) {
            await t.test(`${lang}/${width}`, async () => {
                const context = await browser.newContext({ viewport: { width, height: 844 }, locale: lang });
                const page = await context.newPage();
                await page.clock.install();
                let safe = false;
                await page.route('http://schedule.test/**', route => route.request().url().includes('qual-safety')
                    ? route.fulfill({ json: { safe, reason: 'remainder', affectedTeams: [9, 10] } })
                    : route.fulfill({ contentType: 'text/html', body: `<!doctype html><html lang="${lang}"><head><meta name="viewport" content="width=device-width, initial-scale=1"></head><body><button id="opener">Open</button><div style="padding-inline:1rem"><div id="schedulingWaits" style="margin-inline:1.5rem"></div></div><script>const TOURNAMENT_ID=1;window.APP_MESSAGES={};function showToast(){}function refreshCourtBoard(){}</script></body></html>` }));
                await page.goto('http://schedule.test/fixture');
                await page.addScriptTag({ path: root + 'padel-web/src/main/resources/static/js/i18n/t.js' });
                for (const name of ['team-playoff-scheduling-messages.js', 'team-playoff-scheduling.js']) {
                    await page.addScriptTag({ path: root + 'padel-web/src/main/resources/static/js/' + name });
                }
                await page.addStyleTag({ path: root + 'padel-web/src/main/resources/static/css/team-playoff-scheduling.css' });
                await page.evaluate(() => window.teamPlayoffSchedule.update({ teams: [
                    { teamId: 1, number: 1, currentSeconds: 600, maximumSeconds: 900, totalSeconds: 2220, reason: 'preserve_remainder', state: 'waiting', complete: true, firstSeconds: 720, intervals: [
                        {previousMatchId:null,nextMatchId:1,fromStage:'ARRIVAL',toStage:'QUALIFICATION',seconds:720,current:false,since:'2026-11-29T14:00:00-03:00',until:'2026-11-29T14:12:00-03:00'},
                        {previousMatchId:1,nextMatchId:2,fromStage:'QUALIFICATION',toStage:'QUALIFICATION',seconds:900,current:false},
                        {previousMatchId:2,nextMatchId:null,fromStage:'QUALIFICATION',toStage:'NEXT',seconds:600,current:true}
                    ] },
                    { teamId: 2, number: 2, currentSeconds: null, maximumSeconds: 0, totalSeconds: 0, reason: 'not_arrived', state:'not_arrived', complete:false, intervals:[] },
                    {teamId:3,number:3,currentSeconds:null,maximumSeconds:900,totalSeconds:2220,state:'finished',reason:'finished',complete:true,intervals:[]}
                ] }));
                const copy = await page.evaluate(() => ({ confirm: t('team_playoff.schedule.confirm'), cancel: t('team_playoff.schedule.cancel'), title: t('team_playoff.schedule.wait_title') }));
                assert.equal(await page.locator('[data-waits-summary]').textContent(), copy.title);
                await page.locator('[data-waits-summary]').click();
                await page.locator('[data-wait-team="1"]').click();
                assert.equal(await page.locator('[data-team-details="1"] li').count(),3);
                assert.match(await page.locator('[data-team-details="1"] li').first().textContent(),/12/);
                const done=await page.locator('[data-team-wait="3"] [data-wait-timer]').textContent();
                await page.clock.fastForward(60000);
                assert.equal(await page.locator('[data-team-wait="3"] [data-wait-timer]').textContent(),done);
                assert.match(await page.locator('[data-team-details="1"] [data-history-pause="2"]').textContent(),/11/);
                assert.match(await page.locator('[data-team-wait="1"] [data-wait-timer]').textContent(), /11/);
                assert.equal(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth), true);
                assert.equal(await page.locator('.scheduling-table tbody tr').count(), 3);
                assert.equal(await page.locator('[data-team-wait="1"] .scheduling-maximum').textContent(), '15');
                assert.equal(await page.locator('[data-team-wait="1"] [data-wait-total]').textContent(), '38');
                await page.evaluate(() => {
                    const team = {teamId:7,number:7,state:'finished',reason:'finished',complete:false,currentSeconds:null,
                        maximumSeconds:1200,totalSeconds:4200,intervals:[60,1200,1200,600,null,540,600].map((seconds,index)=>({seconds,current:false,
                            previousMatchId:index===0?null:index,nextMatchId:index+1,fromStage:index===0?'ARRIVAL':'QUALIFICATION',toStage:'QUALIFICATION'}))};
                    window.tableFixture={teams:[team]};
                    window.teamPlayoffSchedule.update(window.tableFixture);
                });
                assert.equal(await page.locator('.scheduling-table thead th').count(),9);
                assert.equal(await page.locator('.scheduling-maximum').count(),2);
                assert.equal(await page.locator('[data-pause-index="4"]').textContent(),'?');
                if(width>=1280) assert.equal(await page.locator('.scheduling-table-scroll').evaluate(el=>el.scrollWidth<=el.clientWidth),true);
                await page.locator('[data-wait-cell="7:1"]').click();
                await page.evaluate(()=>window.teamPlayoffSchedule.update(window.tableFixture));
                assert.equal(await page.locator('[data-team-details="7"]').isVisible(),true);
                assert.equal(await page.locator('[data-wait-cell="7:1"]').evaluate(el=>el===document.activeElement),true);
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
