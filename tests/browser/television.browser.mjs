import assert from 'node:assert/strict';
import {readFile, mkdir, writeFile} from 'node:fs/promises';
import {resolve} from 'node:path';
import {pathToFileURL} from 'node:url';
const suite = JSON.parse(await readFile(process.argv[2], 'utf8'));
const base = new URL(suite.baseUrl);
assert.equal(base.hostname, '127.0.0.1');
const {chromium} = await import(pathToFileURL(process.env.PLAYWRIGHT_MODULE_PATH).href);
const browser = await chromium.launch({executablePath:process.env.CHROME_EXECUTABLE});
const output = resolve('target/television-qa');
await mkdir(output, {recursive:true});
const report = {cases:[],checks:[],screenshots:[],realTelevisionTested:false};
const errors = [];
const contexts = [];
const url = path => new URL(path, base).href;
async function context(viewport, legacy=false) {
    const c = await browser.newContext({viewport,userAgent:legacy?'Mozilla/5.0 (Linux; SmartTV) AppleWebKit/537.36 Chrome/49.0.2623.112 Safari/537.36':undefined}); contexts.push(c);
    if(legacy) await c.addInitScript(() => {
        if(!window.location.pathname.endsWith('/tv')) return;
        window.AbortController=undefined;
        window.fetch=undefined;
        Element.prototype.replaceChildren=undefined;
        Element.prototype.append=undefined;
        Element.prototype.prepend=undefined;
        Element.prototype.requestFullscreen=undefined;
        const boundingRect=Element.prototype.getBoundingClientRect;
        Element.prototype.getBoundingClientRect=function(){
            const rect=boundingRect.call(this);
            return {left:rect.left,top:rect.top,right:rect.right,bottom:rect.bottom,width:rect.width,height:rect.height};
        };
        Array.prototype.flatMap=undefined;
        const supports=CSS.supports.bind(CSS);
        CSS.supports=(name,value)=>name==='display'&&value==='grid'||name.indexOf('--')===0?false:supports(name,value);
        const matchMedia=window.matchMedia.bind(window);
        window.matchMedia=query=>{
            const media=matchMedia(query);
            media.addEventListener=undefined;
            return media;
        };
    });
    await c.route('**/*', route => new URL(route.request().url()).origin === base.origin ? route.continue() : route.abort());
    const p = await c.newPage();
    p.setDefaultTimeout(16000);
    p.on('pageerror', error => errors.push(error.message));
    return [c,p];
}
async function api(c, path, body) {
    const token = (await c.cookies()).find(cookie => cookie.name === 'XSRF-TOKEN');
    const response = await c.request.fetch(url(path), {method:body ? 'POST' : 'GET', data:body,
        headers:token ? {'X-XSRF-TOKEN':decodeURIComponent(token.value)} : {}});
    assert.equal(response.status(),200,await response.text());
    const value = await response.json();
    assert.notEqual(value.success,false,JSON.stringify(value));
    return value;
}
async function remote(p, selector) {await p.locator(selector).focus(); await p.keyboard.press('Enter');}
async function ready(p) {await p.waitForFunction(() => Boolean(document.getElementById('tvLast')?.textContent?.trim()));}
async function geometry(p, view) {
    const issues = await p.evaluate(view => {
        const result=[];
        if (document.documentElement.scrollHeight > innerHeight + 2) result.push('page-vertical-overflow');
        if (document.documentElement.scrollWidth > innerWidth + 2) result.push('page-horizontal-overflow');
        const screen=document.querySelector(`[data-tv-screen="${view}"]`).getBoundingClientRect();
        if(view==='bracket' && !document.getElementById('bracketContent').classList.contains('graph-mobile')) return result;
        const cards=[...document.querySelectorAll(view==='overview' ? '#tvCourts .tv-match' : view==='bracket' ? '.graph-positioned' : '.tv-table tbody tr')]
            .filter(node => node.getClientRects().length && !node.closest('[hidden],.tv-page-hidden'));
        for(const card of cards){const r=card.getBoundingClientRect();if(r.bottom>screen.bottom+2 || r.right>screen.right+2 || r.left<screen.left-2)result.push('card-outside-screen:'+card.id);}
        for(const row of document.querySelectorAll('.tv-side,.graph-team')) {
            if(!row.getClientRects().length || row.closest('[hidden],.tv-page-hidden')) continue;
            const name=row.querySelector('.tv-team-name,.graph-team-name');const score=row.querySelector('.tv-score,.graph-score');
            if(name && score && name.getBoundingClientRect().right>score.getBoundingClientRect().left+1)result.push('name-score-overlap');
        }
        return result;
    },view);
    assert.deepEqual(issues,[],JSON.stringify(issues));
}
async function assertConnections(c,p,event) {
    const graph=await api(c,`/api/public/events/${event}/playoff-opponents`);
    const ids=new Set(graph.matches.map(match=>match.matchId));
    const expected=graph.transitions.filter(link=>ids.has(link.sourceMatchId)&&ids.has(link.destinationMatchId))
        .map(link=>[String(link.sourceMatchId),String(link.destinationMatchId),String(link.destinationSlot),link.state].join(':')).sort();
    const actual=await p.locator('.graph-connectors path').evaluateAll(paths=>paths.map(path=>
        [path.dataset.graphSource,path.dataset.graphDestination,path.dataset.graphDestinationSlot,path.dataset.state].join(':')).sort());
    assert.deepEqual(actual,expected);
    const teams=await p.locator('.graph-positioned').evaluateAll(cards=>cards.map(card=>[card.dataset.graphMatch,card.dataset.team1Id,card.dataset.team2Id].join(':')).sort());
    const expectedTeams=graph.matches.map(match=>[String(match.matchId),String(match.first?.id??''),String(match.second?.id??'')].join(':')).sort();
    assert.deepEqual(teams,expectedTeams);
}
async function screenshot(p, name) {const path=resolve(output,name+'.png'); await p.screenshot({path}); report.screenshots.push(name+'.png');}
async function score(c,id,second) {
    const options=await api(c,`/tournaments/team-playoff/api/matches/${id}/court-assignment`);
    await api(c,`/tournaments/team-playoff/api/playoff-matches/${id}/result?expectedTeam1=${options.match.team1Id}&expectedTeam2=${options.match.team2Id}`,{team1Games:6,team2Games:second});
}
try {
    const [admin,phone]=await context({width:390,height:844});
    await phone.goto(url('/login?lang=ru'));
    await phone.locator('#username').fill(suite.email);await phone.locator('#password').fill(suite.password);
    await Promise.all([phone.waitForNavigation(),phone.locator('form.auth-form button[type=submit]').click()]);
    for(const example of suite.cases) {
        for(const lang of ['ru','es','en']) for(const viewport of [{width:1920,height:1080},{width:1280,height:720}]) for(const legacy of [false,true]) {
            const [c,p]=await context(viewport,legacy);
            let writes=0;p.on('request',request=>{if(request.method()!=='GET' && request.method()!=='HEAD')writes++;});
            assert.equal((await p.goto(url(`/torneo/${example.event}?lang=${lang}`))).status(),200);
            const entry=p.locator('[data-tv-entry]');assert.equal(await entry.count(),1);
            await Promise.all([p.waitForURL('**/tv?*'),entry.click()]);await ready(p);
            assert.equal(await p.evaluate(()=>getComputedStyle(document.body).backgroundColor),'rgb(245, 247, 251)');
            assert.equal(await p.evaluate(()=>document.documentElement.classList.contains('tv-legacy-layout')),legacy);
            assert.equal(await p.locator('[data-tv-view="overview"]').getAttribute('aria-pressed'),'true');
            assert.equal(await p.locator('form,input,[href*="/admin/"]').count(),0);
            await geometry(p,'overview');if(lang==='ru')await screenshot(p,`${example.pairs}-${viewport.width}-overview${legacy?'-tv49':''}`);
            await p.locator('[data-tv-view="overview"]').focus();
            if(legacy) await p.evaluate(()=>{
                document.dispatchEvent(new KeyboardEvent('keydown',{key:'Unidentified',keyCode:39,bubbles:true,cancelable:true}));
                document.dispatchEvent(new KeyboardEvent('keydown',{key:'Unidentified',keyCode:13,bubbles:true,cancelable:true}));
            });
            else {await p.keyboard.press('ArrowRight');await p.keyboard.press('Enter');}
            assert.equal(await p.locator('[data-tv-view="table"]').getAttribute('aria-pressed'),'true');
            await geometry(p,'table');
            assert.doesNotMatch(await p.locator('#tvRanking').textContent(), /№(\d+)\s+№\1\s/);
            if(viewport.height===720){await p.keyboard.press('ArrowDown');assert.equal(await p.locator('#tvNext').evaluate(n=>document.activeElement===n),true);await p.keyboard.press('Enter');assert.match(await p.locator('#tvPage').textContent(),/^2 /);await p.reload();await ready(p);assert.match(await p.locator('#tvPage').textContent(),/^2 /);}
            if(lang==='ru')await screenshot(p,`${example.pairs}-${viewport.width}-table${legacy?'-tv49':''}`);
            await remote(p,'[data-tv-view="bracket"]');await p.locator('[data-graph-view="stages"]').waitFor();
            assert.equal(await p.locator('[data-graph-view="stages"]').getAttribute('aria-pressed'),'true');
            for(const stage of ['ROUND_OF_16','QUARTER_FINAL','SEMI_FINAL','FINAL']) {
                await remote(p,`[data-graph-select-stage="${stage}"]`);await geometry(p,'bracket');
                assert.equal(await p.locator(`[data-graph-select-stage="${stage}"]`).getAttribute('aria-selected'),'true');
                if(stage==='ROUND_OF_16' && example.pairs===16){
                    await remote(p,'#tvNext');assert.match(await p.locator('#tvPage').textContent(),/^2 /);await geometry(p,'bracket');
                    await remote(p,'#tvPrevious');assert.match(await p.locator('#tvPage').textContent(),/^1 /);
                }
            }
            await remote(p,'[data-graph-select-stage="QUARTER_FINAL"]');
            await assertConnections(c,p,example.event);
            assert.equal(await p.locator('.graph-direct').count(),example.pairs===12?4:0);
            if(example.pairs===16){
                const href=await p.evaluate(() => {
                    const host=document.getElementById('bracketContent');
                    const sources=[...host.querySelectorAll('.graph-positioned')].filter(card=>card.dataset.graphStage==='ROUND_OF_16');
                    const pageSize=innerHeight>=900?6:4;
                    const links=[...host.querySelectorAll('a.graph-jump')].filter(link=>link.getClientRects().length&&!link.closest('[hidden],.tv-page-hidden'));
                    return links.find(link=>sources.indexOf(document.getElementById(link.getAttribute('href').slice(1)))>=pageSize)?.getAttribute('href');
                });
                if(href){
                    await remote(p,`a.graph-jump[href="${href}"]:visible`);
                    assert.equal(await p.locator(href).isVisible(),true);
                    assert.match(await p.locator('#tvPage').textContent(),/^2 /);
                    await geometry(p,'bracket');
                    await remote(p,'[data-graph-select-stage="QUARTER_FINAL"]');
                } else {
                    const graph=await api(c,`/api/public/events/${example.event}/playoff-opponents`);
                    assert.equal(graph.transitions.length,0,'До определения соперников 16 пар связи не выдумываются');
                }
            }
            if(lang==='ru')await screenshot(p,`${example.pairs}-${viewport.width}-bracket${legacy?'-tv49':''}`);
            await remote(p,'[data-graph-view="scheme"]');await p.keyboard.press('ArrowDown');
            assert.ok(await p.evaluate(()=>document.activeElement?.hasAttribute('data-graph-match')));
            await p.keyboard.press('ArrowRight');assert.ok(await p.evaluate(()=>document.activeElement?.hasAttribute('data-graph-match')));
            await remote(p,'[data-graph-view="stages"]');
            await remote(p,'#tvBack');await p.waitForURL(current => current.pathname === `/tournaments/team-playoff/${example.event}`);await p.locator('[data-tv-entry]').waitFor();assert.equal(await p.locator('[data-tv-entry]').count(),1);
            assert.equal(writes,0,'TV navigation never posts a result');
            report.cases.push({pairs:example.pairs,language:lang,viewport,legacy,screens:['overview','table','bracket'],remote:true,pages:true});
            await c.close();
        }
        await phone.goto(url(`/tournaments/team-playoff/admin/${example.event}?lang=ru`));
        await phone.locator(`#pg2-${example.draft}`).fill('5');
        const [c,p]=await context({width:1280,height:720},true);
        await p.goto(url(`/tournaments/team-playoff/${example.event}/tv?lang=ru`));await ready(p);
        await remote(p,'[data-tv-view="bracket"]');await remote(p,'[data-graph-select-stage="QUARTER_FINAL"]');
        const focusedLink=p.locator('.graph-related a:visible').first();
        const focusedCard=await focusedLink.count() ? await focusedLink.evaluate(link=>link.closest('[data-graph-match]').dataset.graphMatch) : null;
        const focusedHref=focusedCard ? await focusedLink.getAttribute('href') : null;
        await (focusedCard ? focusedLink : p.locator('[data-tv-view="bracket"]')).focus();
        const started=Date.now();await score(admin,example.source,3);
        await p.waitForFunction(({id})=>[...document.querySelectorAll(`#playoff-match-${id} .graph-score`)].map(n=>n.textContent).join(':')==='6:3',{id:example.source},{timeout:15000});
        const elapsed=Date.now()-started;assert.ok(elapsed<15000,`update ${elapsed} ms`);
        await assertConnections(c,p,example.event);
        assert.equal(await p.locator('[data-graph-select-stage="QUARTER_FINAL"]').getAttribute('aria-selected'),'true');
        if(focusedCard){
            const retainedLink=p.locator(`[data-graph-match="${focusedCard}"] a[href="${focusedHref}"]`);
            if(await retainedLink.count()) assert.equal(await retainedLink.evaluate(n=>n===document.activeElement),true);
            else assert.equal(await p.locator('[data-graph-select-stage="QUARTER_FINAL"]').evaluate(n=>n===document.activeElement),true);
        } else assert.equal(await p.locator('[data-tv-view="bracket"]').evaluate(n=>n===document.activeElement),true);
        await c.setOffline(true);await p.waitForFunction(()=>document.body.classList.contains('tv-offline'));
        const old=await p.locator(`#playoff-match-${example.source} .graph-score`).allTextContents();
        await score(admin,example.source,2);
        await p.waitForTimeout(11000);
        assert.deepEqual(await p.locator(`#playoff-match-${example.source} .graph-score`).allTextContents(),old);
        assert.ok((await p.locator('#tvLast').textContent()).length>10);
        await c.setOffline(false);
        await p.waitForFunction(({id})=>[...document.querySelectorAll(`#playoff-match-${id} .graph-score`)].map(n=>n.textContent).join(':')==='6:2',{id:example.source});
        assert.equal(await p.locator('[data-graph-select-stage="QUARTER_FINAL"]').getAttribute('aria-selected'),'true');
        assert.equal(await phone.locator(`#pg2-${example.draft}`).inputValue(),'5');
        await p.goto(url(`/tournaments/team-playoff/${example.qualification}/tv?lang=ru`));await ready(p);
        await remote(p,'[data-tv-view="overview"]');await remote(p,'#tvNext');
        const options=await api(admin,`/tournaments/team-playoff/api/matches/${example.qualificationMatch}/court-assignment`);
        await api(admin,`/tournaments/team-playoff/api/matches/${example.qualificationMatch}/court-assignment`,{version:options.version,courtNumber:4,swapMatchId:null,confirmed:true});
        await p.locator(`#tvCourts [data-tv-match="${example.qualificationMatch}"]`).waitFor({timeout:15000});
        assert.match(await p.locator(`#tvCourts [data-tv-match="${example.qualificationMatch}"] .tv-match-header`).textContent(),/4/);
        assert.match(await p.locator('#tvPage').textContent(),/^2 /);
        await geometry(p,'overview');
        await remote(p,'[data-tv-view="table"]');await remote(p,'#tvNext');
        const previousUpdate=await p.locator('#tvLast').textContent();
        await api(admin,`/tournaments/team-playoff/api/qual-matches/${example.qualificationMatch}/result`,{team1Games:6,team2Games:4});
        await p.waitForFunction(text=>document.getElementById('tvLast').textContent!==text,previousUpdate,{timeout:15000});
        assert.equal(await p.locator('[data-tv-view="table"]').getAttribute('aria-pressed'),'true');
        assert.match(await p.locator('#tvPage').textContent(),/^2 /);
        await geometry(p,'table');
        report.checks.push({pairs:example.pairs,automaticUpdateMs:elapsed,correction:true,offlineRetained:true,recovery:true,courtTransfer:true,phoneDraftRetained:true,selectedStageRetained:true,tablePageRetainedOnUpdate:true,focusRetainedOrMovedToStage:true});
        await c.close();
    }
    const [pendingContext,pending]=await context({width:1280,height:720});
    await pending.goto(url(`/tournaments/team-playoff/${suite.pending}/tv?lang=ru`));await ready(pending);
    assert.ok((await pending.locator('#tvCourts').textContent()).includes('не начался'));await geometry(pending,'overview');
    await pendingContext.route('**/api/public/events/*/television?*',route=>route.fulfill({status:403,contentType:'application/problem+json',body:'{}'}));
    await pending.evaluate(()=>window.dispatchEvent(new Event('online')));await pending.waitForFunction(()=>document.body.classList.contains('tv-denied'));
    assert.equal(await pending.locator('#tvCourts .tv-match').count(),0);
    const cancelled=await api(pendingContext,`/api/public/events/${suite.cases[0].qualification}/television`);
    cancelled.live.metadata.phase='CANCELLED';
    await pendingContext.route('**/api/public/events/*/television?*',route=>route.fulfill({status:200,contentType:'application/json',body:JSON.stringify(cancelled)}));
    await pending.goto(url(`/tournaments/team-playoff/${suite.cases[0].qualification}/tv?lang=ru`));await ready(pending);
    await remote(pending,'[data-tv-view="overview"]');
    assert.equal(await pending.locator('#tvCourts .tv-match').count(),0);
    assert.equal(await pending.locator('#tvQueue .tv-match').count(),0);
    assert.match(await pending.locator('#tvCourts').textContent(),/отменён/);
    const [blockedContext,blocked]=await context({width:1280,height:720});
    await blockedContext.route('**/js/television-tv*.js',route=>route.abort());
    await blocked.goto(url(`/tournaments/team-playoff/${suite.pending}/tv?lang=ru`));
    await blocked.waitForFunction(()=>document.getElementById('tvConnection').textContent===document.body.getAttribute('data-browser-error'),null,{timeout:20000});
    assert.match(await blocked.locator('#tvConnection').textContent(),/Обновите/);
    assert.deepEqual(errors,[],JSON.stringify(errors));
    report.success=true;await writeFile(resolve(output,'report.json'),JSON.stringify(report,null,2));
} catch(error) {report.success=false;report.error=String(error.stack||error);await writeFile(resolve(output,'report.json'),JSON.stringify(report,null,2));throw error;}
finally {await browser.close();}
