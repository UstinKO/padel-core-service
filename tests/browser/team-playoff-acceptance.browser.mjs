import assert from 'node:assert/strict';
import {readFile, mkdir, writeFile} from 'node:fs/promises';
import {resolve} from 'node:path';
import {pathToFileURL} from 'node:url';

const fixture = JSON.parse(await readFile(process.argv[2], 'utf8'));
const base = new URL(fixture.baseUrl);
assert.equal(base.hostname, '127.0.0.1');
const {chromium} = await import(pathToFileURL(process.env.PLAYWRIGHT_MODULE_PATH).href);
const browser = await chromium.launch({executablePath:process.env.CHROME_EXECUTABLE});
const output = resolve('target/team-playoff-acceptance-qa');
await mkdir(output, {recursive:true});
const report = [];
let currentPage;
const navigate = async (page, action) => Promise.all([page.waitForNavigation(), action()]);
async function expandStages(page) {
    for (const stage of await page.locator('#playoffSection details.stage-details').all()) {
        if (!await stage.evaluate(element => element.open)) await stage.locator(':scope > summary').click();
    }
}
async function waiting(page) {
    const box = page.locator('#schedulingWaits');
    await box.locator('[data-waits-summary]').waitFor();
    if (!await box.locator('details').first().evaluate(element => element.open)) await box.locator('[data-waits-summary]').click();
    return box;
}
async function waitValues(box) {
    return box.locator('tbody tr[data-team-wait]').evaluateAll(rows => rows.map(row => ({
        team:row.dataset.teamWait,
        cells:Array.from(row.querySelectorAll('th, td'), cell => cell.textContent.trim()),
        state:row.querySelector('[data-wait-team]').title
    })).sort((left,right) => Number(left.team)-Number(right.team)));
}
try {
    for (const scenario of fixture.scenarios) {
        const context = await browser.newContext({viewport:{width:1440,height:1000}});
        await context.route('**/*', route => new URL(route.request().url()).origin === base.origin ? route.continue() : route.abort());
        await context.addCookies([{name:'cookieConsent',value:'rejected',url:base.href}]);
        const page = await context.newPage();
        currentPage=page;
        const errors = [];
        page.on('pageerror', error => errors.push(error.message));
        page.on('dialog', dialog => dialog.accept());
        await page.goto(new URL('/login',base).href);
        await page.locator('#username').fill(scenario.email);
        await page.locator('#password').fill(fixture.password);
        await navigate(page,()=>page.locator('form.auth-form button[type=submit]').click());
        const url = new URL(`/tournaments/team-playoff/admin/${scenario.event}?lang=ru`,base).href;
        assert.equal((await page.goto(url)).status(),200);
        if (scenario.pairs === 7) {
            await page.locator('#adminPlayoffGraph .graph-direct').waitFor();
            assert.equal(await page.locator('#adminPlayoffGraph .graph-direct').count(), 1);
            const snapshot = await page.locator('#playoffOpponentSources').getAttribute('data-url');
            const data = await (await context.request.get(new URL(snapshot, base).href)).json();
            assert.equal(data.matches.filter(match => match.stage === 'QUARTER_FINAL').length, 3);
            assert.equal(data.matches.filter(match => match.stage === 'SEMI_FINAL').length, 2);
            assert.equal(data.direct.length, 1);
            assert.equal(data.direct[0].state, 'CONFIRMED');
            assert.equal(data.matches.find(match => match.matchId === data.direct[0].destinationMatchId).stage, 'SEMI_FINAL');
            const labels = {ru:'Прямой выход',es:'Pase directo',en:'Direct entry'};
            for (const [lang,label] of Object.entries(labels)) {
                for (const path of [`/tournaments/team-playoff/admin/${scenario.event}`,`/tournaments/team-playoff/${scenario.event}`]) {
                    assert.equal((await page.goto(new URL(`${path}?lang=${lang}`,base).href)).status(),200);
                    await page.locator('.graph-direct').waitFor();
                    assert.deepEqual((await page.locator('.graph-direct').allTextContents()).map(text => text.trim()),[label]);
                }
            }
            await page.goto(url);
        }
        if (scenario.lastQualification) {
            const id=scenario.lastQualification;
            if (!await page.locator('#qualificationMatches').evaluate(element=>element.open)) {
                await page.locator('#qualificationMatches > summary').click();
            }
            await page.locator(`#qg1-${id}`).fill('0');
            await page.locator(`#qg2-${id}`).fill('6');
            const response=page.waitForResponse(r=>r.request().method()==='POST'&&r.url().includes(`/qual-matches/${id}/result`));
            const [saved] = await Promise.all([response, page.locator(`#qmatch-${id} [onclick="submitQualScore(this)"]`).click()]);
            assert.equal(saved.status(),200);
            await page.reload();
            const stage=page.locator('#playoffSection details').filter({has:page.locator(`#pmatch-${scenario.early}`)});
            assert.equal(await stage.locator('summary .info-pill').textContent(),'COMPLETED');
            assert.match(await page.locator(`#pmatch-${scenario.early} .score-display`).textContent(),/6\s*:\s*2/);
        }
        let scoreWrites=0;
        for (let step=0; step<90; step++) {
            await expandStages(page);
            const queue = page.locator('#queueList');
            if (await queue.count()) {
                await queue.locator(':scope > *').first().waitFor({state: 'attached'});
            }
            const cards=page.locator('#playoffSection .match-card');
            const completed=await cards.locator('.score-display').count();
            if (completed===scenario.pairs-1) break;
            const draft=page.locator('button[onclick*="confirmDraft"]:visible').first();
            if (await draft.count()) {
                await navigate(page,()=>draft.click());
                continue;
            }
            const score=cards.locator('input[id^="pg1-"]:visible').first();
            if (await score.count()) {
                const id=(await score.getAttribute('id')).substring(4);
                await score.fill('6');
                await page.locator(`#pg2-${id}`).fill(String(scoreWrites%6));
                const response=page.waitForResponse(r=>r.request().method()==='POST'&&r.url().includes(`/playoff-matches/${id}/result`));
                const [saved] = await Promise.all([response, page.locator(`#pmatch-${id} [onclick="submitPlayoffScore(this)"]`).click()]);
                assert.equal(saved.status(),200);
                await page.locator(`#pmatch-${id} .score-display`).waitFor({state:'attached'});
                await page.reload();
                scoreWrites++;
                continue;
            }
            const queued=page.locator('[id^="queue-match-"] button[onclick^="assignCourtFromQueue"]:enabled').first();
            if (await queued.count()) {
                const id=(await queued.getAttribute('onclick')).match(/\d+/)[0];
                await page.locator(`#queue-court-${id}`).selectOption('1');
                const [saved]=await Promise.all([
                    page.waitForResponse(r=>r.request().method()==='POST'&&r.url().includes(`/matches/${id}/assign-court`)),
                    queued.click()
                ]);
                assert.equal(saved.status(),200);
                await page.locator(`#pg1-${id}`).waitFor({state:'attached'});
                await page.reload();
                continue;
            }
            const assign=cards.locator('.playoff-start-state button[data-court-match]:visible').first();
            assert.equal(await assign.count(),1,`Нет доступного продолжения ${scenario.pairs}/${scenario.courts}`);
            await assign.click();
            const dialog=page.locator('#playoff-courts');
            await dialog.locator('[data-court-options] input[value="1"]').waitFor();
            assert.equal(await dialog.locator('[data-court-options] input[type="radio"]').count(),scenario.courts+1);
            await dialog.locator('[data-court-options] input[value="1"]').check();
            await dialog.locator('[data-court-consent]').check();
            await navigate(page,()=>dialog.locator('[data-court-save]').click());
        }
        await expandStages(page);
        const cards=page.locator('#playoffSection .match-card');
        assert.equal(await cards.locator('.score-display').count(),scenario.pairs-1);
        for (const status of await page.locator('#playoffSection details > summary .info-pill').allTextContents()) assert.equal(status,'COMPLETED');
        const final=cards.last();
        const saved=await final.locator('.score-display').innerText();
        await final.locator('.edit-btn').click();
        const draft=final.locator('input[id^="pg2-"]');
        await draft.fill('5');
        const writes=[];
        page.on('request',request=>{if(request.method()==='POST') writes.push(request.url());});
        const box=await waiting(page);
        for (const width of [1440,390,320]) {
            await page.setViewportSize({width,height:1000});
            await box.locator('[data-wait-team]').first().click();
            assert.equal(await draft.inputValue(),'5');
            assert.ok(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth+1));
            assert.equal(writes.length,0,'Детали ожидания не записывают результат');
        }
        if (scenario.pairs===9 || scenario.pairs===16) {
            await page.screenshot({path:resolve(output,`${scenario.pairs}-${scenario.courts}-mobile.png`)});
        }
        const waits=await waitValues(box);
        assert.equal(waits.length,scenario.pairs);
        await page.reload();
        await expandStages(page);
        assert.equal(await page.locator('#playoffSection .match-card').last().locator('.score-display').innerText(),saved);
        assert.deepEqual(await waitValues(await waiting(page)),waits,'Завершённое ожидание и статусы команд не меняются');
        assert.equal(errors.length,0,errors.join('\n'));
        report.push({pairs:scenario.pairs,courts:scenario.courts,role:scenario.role,status:'PASS',playoffResults:scenario.pairs-1,
            earlyCompleted:scenario.early>0,viewports:[1440,390,320],draftPreserved:true});
        console.log(`PASS ${scenario.pairs}/${scenario.courts} ${scenario.role}`);
        await writeFile(resolve(output,'report.json'),JSON.stringify(report,null,2));
        await context.close();
    }
    assert.equal(report.length,20);
} catch (error) {
    console.error(error);
    if (currentPage && !currentPage.isClosed()) {
        await currentPage.screenshot({path:resolve(output,'failure.png')});
        await writeFile(resolve(output,'failure.html'),await currentPage.content());
    }
    throw error;
} finally {
    await browser.close();
}
