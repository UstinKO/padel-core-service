import assert from 'node:assert/strict';
import {readFile, mkdir, writeFile} from 'node:fs/promises';
import {resolve} from 'node:path';
import {pathToFileURL} from 'node:url';

const f = JSON.parse(await readFile(process.argv[2], 'utf8'));
const base = new URL(f.baseUrl);
assert.equal(base.hostname, '127.0.0.1');
const {chromium} = await import(pathToFileURL(process.env.PLAYWRIGHT_MODULE_PATH).href);
const browser = await chromium.launch({executablePath:process.env.CHROME_EXECUTABLE});
const output = resolve('target/playoff-opponents-qa');
await mkdir(output, {recursive:true});
const report = {pairs:12, courts:5, languages:[], checks:[]};
let page;
async function expand() {
    await page.locator('#playoffSection details.stage-details').evaluateAll(stages => stages.forEach(s => s.open = true));
}
async function assertQuarterHeading(p, lang) {
    const stages = p.locator('#playoffSection details.stage-details').filter({has:p.locator('[data-stage="QUARTER_FINAL"]')});
    assert.equal(await stages.count(),1);
    const title = {ru:'Четвертьфинал',es:'Cuartos de Final',en:'Quarterfinal'}[lang];
    assert.equal((await stages.locator(':scope > summary > .playoff-stage-label').textContent()).trim(),title);
    assert.doesNotMatch(await p.locator('#playoffSection').textContent(),/\?\?team_playoff\.stage\./i);
}
async function showWaitingStage(p) {
    if (await p.locator('#bracketContent.graph-mobile').count()) {
        await p.locator('[data-graph-select-stage="QUARTER_FINAL"]').click();
    }
}
async function api(context, path, data) {
    const csrf = (await context.cookies()).find(c => c.name === 'XSRF-TOKEN');
    const response = await context.request.fetch(new URL(path, base).href, {
        method:data ? 'POST' : 'GET', data, headers:csrf ? {'X-XSRF-TOKEN':decodeURIComponent(csrf.value)} : {}
    });
    assert.equal(response.status(),200,await response.text());
    const result = await response.json();
    assert.notEqual(result.success,false,JSON.stringify(result));
    return result;
}
async function refresh(...pages) {
    for (const p of pages) await p.evaluate(() => window.dispatchEvent(new Event('focus')));
}
async function assertWaiting(p,data) {
    const expected=data.waiting.map(w=>[String(w.team.id),String(w.source?.matchId ?? ''),w.state].join(':')).sort();
    await p.waitForFunction(expected=>{
        const actual=[...new Set([...document.querySelectorAll('.playoff-opponent-info')]
            .map(n=>[n.dataset.opponentTeam,n.dataset.sourceMatch||'',n.dataset.state].join(':')))].sort();
        return JSON.stringify(actual)===JSON.stringify(expected);
    },expected);
}
async function changeCourt(context,id,courtNumber,swapMatchId=null) {
    const path = `/tournaments/team-playoff/api/matches/${id}/court-assignment`;
    const options = await api(context,path);
    await api(context,path,{version:options.version,courtNumber,swapMatchId,confirmed:true});
}
async function state(context) {return api(context,`/api/public/events/${f.event}/playoff-opponents`);}
async function score(context,id,g1,g2) {
    const options = await api(context,`/tournaments/team-playoff/api/matches/${id}/court-assignment`);
    const match = options.match;
    await api(context,`/tournaments/team-playoff/api/playoff-matches/${id}/result?expectedTeam1=${match.team1Id}&expectedTeam2=${match.team2Id}`,
        {team1Games:g1,team2Games:g2});
}
try {
    const admin = await browser.newContext({viewport:{width:1440,height:1000}});
    const viewer = await browser.newContext({viewport:{width:1440,height:1000}});
    for (const context of [admin,viewer]) {
        await context.route('**/*',route=>new URL(route.request().url()).origin === base.origin ? route.continue() : route.abort());
        await context.addCookies([{name:'cookieConsent',value:'rejected',url:base.href}]);
    }
    page = await admin.newPage();
    const publicPage = await viewer.newPage();
    const errors=[];
    page.setDefaultTimeout(15000); publicPage.setDefaultTimeout(15000);
    for (const p of [page,publicPage]) p.on('pageerror',e=>errors.push(e.message));
    await page.goto(new URL('/login',base).href);
    await page.locator('#username').fill(f.email);
    await page.locator('#password').fill(f.password);
    await Promise.all([page.waitForNavigation(),page.locator('form.auth-form button[type=submit]').click()]);
    const titles={ru:'Предварительно',es:'Provisorio',en:'Preliminary'};
    for (const lang of ['ru','es','en']) {
        for (const [p,path] of [[page,`/tournaments/team-playoff/admin/${f.event}`],[publicPage,`/tournaments/team-playoff/${f.event}`]]) {
            assert.equal((await p.goto(new URL(path+'?lang='+lang,base).href)).status(),200);
            await p.locator('.playoff-opponent-info').first().waitFor({state:'attached'});
            assert.equal(await p.locator('.playoff-opponent-info').first().getAttribute('data-state'),'PRELIMINARY');
            assert.equal(await p.locator('.opponent-state').first().textContent(),titles[lang]);
        }
        await expand();
        await assertQuarterHeading(page,lang);
        await page.locator(`#pg2-${f.draft}`).fill('5');
        let writes=0;
        const count=request=>{if(request.method()==='POST') writes++;};
        page.on('request',count);
        for (const width of [1440,390,320]) {
            for (const p of [page,publicPage]) {
                await p.setViewportSize({width,height:1000});
                await p.waitForTimeout(100);
                await showWaitingStage(p);
                const box=p.locator('.playoff-opponent-info:visible').first();
                if (!await box.locator('details').evaluate(d=>d.open)) await box.locator('summary').click();
                assert.equal(await box.locator('details').evaluate(d=>d.open),true);
                await box.locator('.opponent-source-link').click();
                await p.waitForTimeout(100);
                assert.ok(await p.locator('.playoff-source-highlight').count());
                await showWaitingStage(p);
                const bounds=await box.boundingBox();
                assert.ok(bounds.width<=width,`Card overflow ${lang}/${width}`);
                assert.ok(await p.evaluate(()=>document.documentElement.scrollWidth<=innerWidth+1),`Page overflow ${lang}/${width}`);
                await box.scrollIntoViewIfNeeded();
                if (lang==='ru' && width!==320) await p.screenshot({path:resolve(output,`${p===page?'admin':'public'}-${width}.png`)});
            }
            assert.equal(await page.locator(`#pg2-${f.draft}`).inputValue(),'5');
            assert.equal(writes,0,'Opening details and source links must not submit scores');
        }
        page.off('request',count);
        report.languages.push({language:lang,widths:[1440,390,320],views:['admin','public'],draftPreserved:true});
    }
    await page.setViewportSize({width:390,height:1000});
    // Временная ошибка чтения сохраняет последнюю информацию и введённый счёт.
    const unavailable = route=>route.abort('connectionfailed');
    await page.route('**/playoff-opponents',unavailable);
    await refresh(page);
    await page.locator('[data-opponent-error]:visible').waitFor();
    assert.equal(await page.locator(`#pg2-${f.draft}`).inputValue(),'5');
    await page.unroute('**/playoff-opponents',unavailable);
    await refresh(page);
    await page.locator('[data-opponent-error]').waitFor({state:'hidden'});
    assert.equal(await page.locator(`#pg2-${f.draft}`).inputValue(),'5');
    report.checks.push('temporary read failure and recovery preserve information and score draft');
    const original = (await state(admin)).waiting.find(w=>w.source.matchId===f.source);
    const otherId = (await state(admin)).waiting.find(w=>w.source.matchId!==f.source && w.source.matchId!==f.draft).source.matchId;
    const originalCourt = original.source.court;
    // Учебный матч без результата возвращаем в очередь, затем назначаем на корт 5.
    await page.locator(`#pg2-${f.source}`).fill('1');
    await changeCourt(admin,f.source,null);
    await refresh(page,publicPage);
    await page.waitForFunction(id=>document.querySelector(`[data-source-match="${id}"] .opponent-source-court`)?.textContent.includes('not assigned'),f.source);
    assert.equal((await state(admin)).waiting.find(w=>w.team.id===original.team.id).source.matchId,f.source);
    assert.equal(await page.locator(`#pg2-${f.draft}`).inputValue(),'5');
    await page.locator(`[data-score-draft-match="${f.source}"]`).waitFor();
    await changeCourt(admin,f.source,5);
    await changeCourt(admin,otherId,originalCourt);
    await refresh(page,publicPage);
    for (const p of [page,publicPage]) {
        await p.waitForFunction(id=>document.querySelector(`[data-source-match="${id}"] .opponent-source-court`)?.textContent.endsWith(': 5'),f.source);
    }
    assert.equal((await state(admin)).waiting.find(w=>w.team.id===original.team.id).source.matchId,f.source);
    assert.equal(await page.locator(`#pg2-${f.draft}`).inputValue(),'5');
    assert.equal(await page.locator(`#pg2-${f.source}`).inputValue(),'1');
    await page.locator(`#pg2-${f.source}`).fill('4'); // Сбрасываем этот черновик перед явным сохранением результата исходного матча.
    report.checks.push('no court → court 5; another match reuses previous court; source ID unchanged');
    const sourceBefore = (await api(admin,`/tournaments/team-playoff/api/matches/${f.source}/court-assignment`)).match;
    await score(admin,f.source,6,2);
    await refresh(page,publicPage);
    for (const p of [page,publicPage]) {
        await p.waitForFunction(winner=>[...document.querySelectorAll('[data-stage="QUARTER_FINAL"]')]
            .some(card=>card.dataset.team1Id===String(winner)||card.dataset.team2Id===String(winner)),sourceBefore.team1Id);
    }
    const changed=await state(admin);
    for (const p of [page,publicPage]) await assertWaiting(p,changed);
    assert.notEqual(changed.waiting.find(w=>w.team.id===original.team.id)?.source?.matchId,original.source.matchId);
    report.checks.push('preliminary source changed after actual pairing; both views match the new server snapshot');
    await score(admin,f.source,6,3);
    await refresh(page,publicPage);
    for (const p of [page,publicPage]) {
        await p.waitForFunction(winner=>[...document.querySelectorAll('[data-stage="QUARTER_FINAL"]')]
            .some(card=>card.dataset.team1Id===String(winner)||card.dataset.team2Id===String(winner)),sourceBefore.team1Id);
    }
    assert.equal(await page.locator(`#pg2-${f.draft}`).inputValue(),'5');
    for (const p of [page,publicPage]) {
        const prefix=p===page?'pmatch-':'playoff-match-';
        await p.waitForFunction(({prefix,id})=>{
            const card=document.getElementById(prefix+id);
            const scores=card?.querySelectorAll('.graph-score');
            return scores?.length ? [...scores].map(n=>n.textContent).join(':')==='6:3'
                : card?.querySelector('.score-display')?.textContent.replace(/\s/g,'').includes('6:3');
        },{prefix,id:f.source});
    }
    report.checks.push('saved 6:2, allowed same-winner correction 6:3; actual opponent and other draft preserved');
    // Открытая правка завершённого результата тоже сохраняется при обновлении сетки.
    await page.locator(`#pmatch-${f.source} .edit-btn`).click();
    await page.locator(`#pg2-${f.source}`).fill('1');
    for (const width of [1440,390]) {
        await page.setViewportSize({width,height:1000});
        const updated=page.evaluate(()=>new Promise((resolve,reject)=>{
            const timer=setTimeout(()=>reject(new Error('Bracket refresh timed out')),10000);
            window.addEventListener('playoff-bracket-updated',()=>{clearTimeout(timer);resolve(true);},{once:true});
        }));
        await refresh(page);
        await updated;
        assert.equal(await page.locator(`#pg2-${f.source}`).inputValue(),'1');
        assert.equal(await page.locator(`#pg2-${f.draft}`).inputValue(),'5');
    }
    report.checks.push('unsaved edit of completed result survives refresh on desktop and mobile; saved result stays 6:3');
    // Проверяем реальный таймер без внешних WebSocket-скриптов и ручного события обновления.
    const polling=publicPage.waitForResponse(r=>r.url().includes('/playoff-opponents')&&r.status()===200,{timeout:25000});
    await polling;
    report.checks.push('20-second polling fallback works');
    // Завершаем остальные 1/8: фактические участники четвертьфиналов заменяют прогнозы.
    const incoming=await page.locator('[data-playoff-match][data-stage="ROUND_OF_16"]').evaluateAll(cards=>cards.map(c=>Number(c.dataset.playoffMatch)));
    for (const id of incoming) if (id!==f.draft && id!==f.source) await score(admin,id,6,3);
    // Сохраняем черновик до явного подтверждения последнего результата организатором.
    assert.equal(await page.locator(`#pg2-${f.draft}`).inputValue(),'5');
    const draftState = await api(admin,`/tournaments/team-playoff/api/matches/${f.draft}/court-assignment`);
    assert.equal(draftState.match.isCompleted,false,'Refreshing did not save the draft');
    await score(admin,f.draft,6,5); // Явное сохранение после проверки черновика при посторонних изменениях.
    await refresh(page,publicPage);
    await page.waitForFunction(()=>!document.querySelector('#playoffSection .playoff-opponent-info'));
    await publicPage.waitForFunction(()=>!document.querySelector('.playoff-opponent-info'));
    await expand();
    for (const p of [page,publicPage]) {
        const quarters=p.locator('[data-playoff-match][data-stage="QUARTER_FINAL"]');
        assert.equal(await quarters.count(),4);
        for (const card of await quarters.all()) {
            assert.ok(await card.getAttribute('data-team1-id'));
            assert.ok(await card.getAttribute('data-team2-id'));
        }
    }
    report.checks.push('all round-of-16 results saved; actual quarterfinal opponents replace waiting cards');
    // Подтверждённая корректировка меняет связи, но не применяет старый черновик к новым командам.
    const quarter = page.locator('[data-stage="QUARTER_FINAL"]').filter({has:page.locator('.team-name')});
    const selected = await quarter.evaluateAll((cards,winner)=>{
        const card=cards.find(c=>c.dataset.team1Id===String(winner)||c.dataset.team2Id===String(winner));
        return {id:Number(card.dataset.playoffMatch),slot:card.dataset.team1Id===String(winner)?1:2};
    },sourceBefore.team1Id);
    await changeCourt(admin,selected.id,1);
    await refresh(page,publicPage);
    await page.locator(`#pg2-${selected.id}`).fill('2');
    const winners=new Set();
    for (const id of incoming) winners.add((await api(admin,`/tournaments/team-playoff/api/matches/${id}/court-assignment`)).match.team1Id);
    const preview=await api(admin,`/tournaments/team-playoff/api/matches/${selected.id}/pair-options?slot=${selected.slot}&correction=true`);
    const candidate=preview.options.candidates.find(c=>!c.block && winners.has(c.team.id) && !c.secondScoreRequired);
    assert.ok(candidate,'A permitted correction between quarterfinal pairs is available');
    const linksBefore=(await state(admin)).transitions;
    await api(admin,`/tournaments/team-playoff/api/matches/${selected.id}/correct-pair?expectedConductVersion=${preview.version}`,{
        exchange:{slot:selected.slot,otherMatchId:candidate.matchId,otherSlot:candidate.slot,
            confirmNotStarted:true,confirmRematch:true,overrideReason:'Isolated QA: source links and unsaved score'},
        confirmCorrection:true,firstScore:{firstGames:6,secondGames:3},secondScore:null
    });
    await refresh(page,publicPage);
    for (const p of [page,publicPage]) {
        await p.waitForFunction(({id,slot,team})=>document.querySelector(`[data-playoff-match="${id}"]`)?.dataset['team'+slot+'Id']===String(team),
            {id:selected.id,slot:selected.slot,team:candidate.team.id});
    }
    const preserved=page.locator(`[data-score-draft-match="${selected.id}"]`);
    await preserved.waitFor();
    assert.match(await preserved.textContent(),/6\s*:\s*2/);
    assert.equal(await page.locator(`#pg2-${selected.id}`).count(),0,'The old draft is not applied to the new participants');
    assert.match(await page.locator(`#pmatch-${selected.id} .score-display`).textContent(),/6\s*:\s*3/);
    assert.notDeepEqual((await state(admin)).transitions,linksBefore,'Actual source links follow the corrected participants');
    report.checks.push('permitted pair correction updates actual links in both views; old draft is preserved separately and not applied to new teams');
    const stateTitles={
        ru:{CONFIRMED:'Связь определена',UNKNOWN:'Источник пока не определён'},
        es:{CONFIRMED:'Cruce definido',UNKNOWN:'Origen aún no definido'},
        en:{CONFIRMED:'Link confirmed',UNKNOWN:'Source not yet known'}
    };
    for (const [event,expected] of [[f.confirmed,'CONFIRMED'],[f.unknown,'UNKNOWN']]) {
        for (const lang of ['ru','es','en']) {
            for (const [p,path] of [[page,`/tournaments/team-playoff/admin/${event}`],[publicPage,`/tournaments/team-playoff/${event}`]]) {
                await p.goto(new URL(path+'?lang='+lang,base).href);
                await p.locator(`.playoff-opponent-info[data-state="${expected}"]`).first().waitFor({state:'attached'});
                if (p===page) {
                    await expand();
                    await assertQuarterHeading(p,lang);
                }
                assert.equal(await p.locator(`.playoff-opponent-info[data-state="${expected}"] .opponent-state`).first().textContent(),stateTitles[lang][expected]);
                for (const width of [1440,390]) {
                    await p.setViewportSize({width,height:1000});
                    await p.waitForTimeout(100);
                    await showWaitingStage(p);
                    const box=p.locator(`.playoff-opponent-info[data-state="${expected}"]:visible`).first();
                    await box.scrollIntoViewIfNeeded();
                    assert.ok(await p.evaluate(()=>document.documentElement.scrollWidth<=innerWidth+1));
                }
            }
        }
        report.checks.push(expected+' displayed from persisted isolated fixture on desktop/mobile in RU/ES/EN');
    }
    assert.equal(errors.length,0,errors.join('\n'));
    await writeFile(resolve(output,'report.json'),JSON.stringify({...report,status:'PASS'},null,2));
    console.log('PASS',JSON.stringify(report));
} catch(error) {
    if(page) await writeFile(resolve(output,'failure.html'),await page.content()).catch(()=>{});
    if(page) await page.screenshot({path:resolve(output,'failure.png'),fullPage:true}).catch(()=>{});
    await writeFile(resolve(output,'report.json'),JSON.stringify({...report,status:'FAIL',error:error.stack},null,2));
    throw error;
} finally {await browser.close();}
