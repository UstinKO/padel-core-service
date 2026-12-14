import assert from 'node:assert/strict';

export function capacitySnapshot(base, queue, scenario) {
    const data = structuredClone(base);
    data.courts = scenario.courts;
    const active = data.live.rounds.flatMap(round => round.matches).find(match => !match.completed);
    assert.ok(active,'Нужен активный учебный матч');
    assert.ok(queue,'Нужен учебный матч очереди');
    data.live.rounds = [{matches:Array.from({length:scenario.courts},(_,index) => ({...structuredClone(active),id:200000+index,court:index+1,completed:false,status:'IN_PROGRESS'}))}];
    data.live.queue = Array.from({length:scenario.queued},(_,index) => ({...structuredClone(queue),id:300000+index,queuePosition:index+1}));
    const source = data.bracket.waiting.find(waiting => waiting.source);
    assert.ok(source,'Нужен учебный источник соперника');
    data.bracket.waiting = Array.from({length:scenario.waiting},(_,index) => {
        const waiting = structuredClone(source);
        waiting.state = ['CONFIRMED','CONFIRMED','PRELIMINARY','UNKNOWN'][index%4];
        waiting.destinationCourt = index%4===0 ? 4 : index%4===2 ? 5 : null;
        if (waiting.state==='UNKNOWN') waiting.source=null;
        else if (index%4===1) waiting.source.court=null;
        return waiting;
    });
    return data;
}

async function waitingCopy(page, language) {
    const prefixes = {ru:['Ждёт','Возможный соперник','Соперник уточняется'],es:['Espera','Posible rival','Rival por confirmar'],en:['Waiting','Possible opponent','Opponent to be confirmed']}[language];
    const cards = await page.locator('#tvWaiting .tv-waiting-card').evaluateAll(cards => cards.map(card => ({
        state:card.dataset.state,lines:[...card.querySelectorAll('small')].map(line=>line.textContent)
    })));
    for (const [index,card] of cards.entries()) {
        const prefix=prefixes[card.state==='CONFIRMED'?0:card.state==='PRELIMINARY'?1:2];
        assert.ok(card.lines[0].startsWith(prefix),JSON.stringify(card));
        assert.equal(card.lines.length,index%4===0?2:1,'Следующий корт показывается только для подтверждённого известного назначения');
        assert.doesNotMatch(card.lines.join(' '),/undefined|null/);
    }
    const unassigned = await page.locator('[data-television]').getAttribute('data-unassigned');
    assert.ok(!(await page.locator('#tvWaiting').textContent()).includes(unassigned));
    assert.ok(!(await page.locator('#tvQueue').textContent()).includes(unassigned));
    assert.doesNotMatch(await page.locator('#tvQueue').textContent(),/undefined|null/);
    assert.equal(await page.locator('#tvQueue .tv-score,#tvQueue .tv-match-status').count(),0);
}

export async function verifyTelevisionCapacity(suite, {context,api,geometry,screenshot,report,url}) {
    const [sourceContext] = await context({width:1280,height:720});
    const base = await api(sourceContext,`/api/public/events/${suite.cases[0].event}/television`);
    const qualification = await api(sourceContext,`/api/public/events/${suite.cases[0].qualification}/television`);
    await sourceContext.close();
    for (const scenario of [{courts:6,queued:4,waiting:4,columns:3},{courts:8,queued:6,waiting:6,columns:4},{courts:10,queued:8,waiting:8,columns:5}]) {
        const snapshot = capacitySnapshot(base,qualification.live.queue[0],scenario);
        for (const language of ['ru','es','en']) for (const viewport of [{width:1280,height:720},{width:1920,height:1080}]) for (const legacy of [false,true]) {
            const [c,p]=await context(viewport,legacy);
            await c.route('**/api/public/events/*/television?*',route=>route.fulfill({status:200,contentType:'application/json',body:JSON.stringify(snapshot)}));
            await p.goto(url(`/tournaments/team-playoff/${suite.cases[0].event}/tv?lang=${language}`));
            await p.waitForFunction(()=>document.getElementById('tvLast').textContent.trim());
            await geometry(p,'overview');await waitingCopy(p,language);
            assert.equal(await p.locator('#tvCourts .tv-match').count(),scenario.courts);
            assert.equal(await p.locator('#tvQueue .tv-match').count(),scenario.queued);
            assert.equal(await p.locator('#tvWaiting .tv-waiting-card').count(),scenario.waiting);
            const grid = await p.locator('#tvCourts .tv-match').evaluateAll(cards=>({columns:new Set(cards.map(card=>Math.round(card.getBoundingClientRect().left))).size,rows:new Set(cards.map(card=>Math.round(card.getBoundingClientRect().top))).size}));
            assert.deepEqual(grid,{columns:scenario.columns,rows:2});
            const order = await p.locator('#tvQueue .tv-match').evaluateAll(cards=>cards.sort((a,b)=>Math.round(a.getBoundingClientRect().top)-Math.round(b.getBoundingClientRect().top)||a.getBoundingClientRect().left-b.getBoundingClientRect().left).map(card=>Number(card.dataset.tvMatch)));
            assert.deepEqual(order,snapshot.live.queue.map(match=>match.id));
            if(language==='ru')await screenshot(p,`capacity-${scenario.courts}-${viewport.width}${legacy?'-tv49':''}`);
            report.capacityCases.push({courts:scenario.courts,queued:scenario.queued,waiting:scenario.waiting,language,viewport,legacy,rows:2,columns:scenario.columns,queueOrder:true,waitingStates:true,presentationOnly:true});
            await c.close();
        }
    }
}
