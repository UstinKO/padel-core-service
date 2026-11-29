import assert from 'node:assert/strict';
import {readFile, mkdir, writeFile} from 'node:fs/promises';
import {resolve} from 'node:path';
import {pathToFileURL} from 'node:url';

const fixture = JSON.parse(await readFile(process.argv[2], 'utf8'));
const base = new URL(fixture.baseUrl);
assert.equal(base.hostname, '127.0.0.1');
const {chromium} = await import(pathToFileURL(process.env.PLAYWRIGHT_MODULE_PATH).href);
const browser = await chromium.launch({executablePath:process.env.CHROME_EXECUTABLE});
const output = resolve('target/conduct-history-help-qa');
await mkdir(output,{recursive:true});
const checks = [];
const path = event => `/admin/tournaments/${event.id}/conduct-history`;

async function session(account) {
    const context = await browser.newContext({viewport:{width:1440,height:1000},hasTouch:account.role === 'CLUB_ADMIN'});
    await context.route('**/*',route => new URL(route.request().url()).origin === base.origin ? route.continue() : route.abort());
    await context.addCookies([{name:'cookieConsent',value:'rejected',url:base.href}]);
    const page = await context.newPage(), writes=[], errors=[];
    page.on('request',request => {if (!['GET','HEAD'].includes(request.method())) writes.push(request.url());});
    page.on('pageerror',error => errors.push(error.message));
    page.on('dialog',async dialog => {errors.push(dialog.message());await dialog.dismiss();});
    await page.goto(new URL('/login',base).href);
    await page.locator('#username').fill(account.email);
    await page.locator('#password').fill(fixture.password);
    await Promise.all([page.waitForURL(url => url.pathname !== '/login'),page.locator('form.auth-form button[type=submit]').click()]);
    return {context,page,writes,errors};
}

async function go(page,event,version,lang) {
    const url=new URL(path(event),base);
    if (version) url.searchParams.set('version',String(version));
    url.searchParams.set('lang',lang);
    assert.equal((await page.goto(url.href)).status(),200);
}

const draft = page => page.locator('input,select,textarea').evaluateAll(es=>es.map(e=>[e.name,e.value,e.checked]));
async function help(s,topic) {
    const {page,writes}=s;
    const trigger=page.locator(`[data-help-topic="${topic}"]:visible`).first();
    await trigger.scrollIntoViewIfNeeded();
    const values=await draft(page),url=page.url(),count=writes.length;
    const sections=await page.locator('details').evaluateAll(es=>es.map(e=>e.open));
    await trigger.focus();
    await page.keyboard.press('Enter');
    const popup=page.locator('#action-help-popover');
    await popup.waitFor({state:'visible'});
    assert.equal(await popup.locator('h3').textContent(),await trigger.getAttribute('data-help-title'));
    assert.ok((await popup.locator('p').textContent()).length>30);
    const box=await popup.boundingBox(),viewport=page.viewportSize();
    assert.ok(box.x>=0&&box.y>=0&&box.x+box.width<=viewport.width+1&&box.y+box.height<=viewport.height+1,topic);
    if (viewport.width<=390) {
        const size=await trigger.evaluate(e=>({w:parseFloat(getComputedStyle(e).width),h:parseFloat(getComputedStyle(e).height)}));
        assert.ok(size.w>=44&&size.h>=44,topic+' 44px');
    }
    await page.keyboard.press('Escape');
    await popup.waitFor({state:'hidden'});
    assert.equal(await trigger.evaluate(e=>e===document.activeElement),true);
    await trigger.click();
    await popup.locator('button').click();
    await popup.waitFor({state:'hidden'});
    assert.deepEqual(await draft(page),values,topic+' черновик');
    assert.deepEqual(await page.locator('details').evaluateAll(es=>es.map(e=>e.open)),sections,topic+' секции');
    assert.equal(page.url(),url);
    assert.equal(writes.length,count,topic+' без записи');
    assert.ok(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth+1),topic+' без прокрутки страницы');
}

try {
    for (const account of fixture.accounts) {
        const s=await session(account),{page}=s;
        for (const lang of ['ru','es','en']) {
            await go(page,account.ready,account.ready.checkpoint,lang);
            for (const width of [1440,390,320]) {
                await page.setViewportSize({width,height:1000});
                for (const topic of ['history-open','history-version','history-checkpoint','history-later','history-restore']) await help(s,topic);
                const details=page.locator('.conduct-help-later details');
                await details.locator('summary').click();
                await help(s,'history-later');
                assert.equal(await details.getAttribute('open'),'');
                await details.locator('summary').click();
                if (account.role==='CLUB_ADMIN'&&lang==='ru'&&width!==320) {
                    await page.locator('[data-help-topic=history-restore]').click();
                    await page.screenshot({path:resolve(output,`history-${width}.png`),fullPage:false});
                    await page.keyboard.press('Escape');
                }
            }
            await go(page,account.ready,account.ready.baseline,lang);
            for (const width of [1440,390,320]) {
                await page.setViewportSize({width,height:1000});
                await help(s,'history-active-roster');
            }
            assert.equal(await page.locator('form[action$="/restore"] button[type=submit]').count(),1);
            for (const [event,topic] of [[account.blocked,'history-roster'],[account.cancelled,'history-cancelled']]) {
                await go(page,event,event.checkpoint,lang);
                for (const width of [1440,390,320]) {
                    await page.setViewportSize({width,height:1000});
                    await help(s,topic);
                }
                assert.equal(await page.locator('form[action$="/restore"] button[type=submit]').count(),0);
            }
            await go(page,{id:account.empty},undefined,lang);
            for (const width of [1440,390,320]) {
                await page.setViewportSize({width,height:1000});
                await help(s,'history-open');
            }
            assert.equal(await page.locator('[data-help-topic=history-version]').count(),0);
            checks.push({role:account.role,lang,history:true,widths:[1440,390,320],noHelpWrites:true});
        }
        await page.setViewportSize({width:390,height:1000});
        assert.equal((await page.goto(new URL(`/tournaments/team-americano/admin/${account.roundRobin}?lang=ru`,base).href)).status(),200);
        const score=page.locator('[data-rr-score]').first();
        await score.locator('[name=team1Score]').fill('17');
        await score.locator('[name=team2Score]').fill('11');
        for (const width of [1440,390,320]) {
            await page.setViewportSize({width,height:1000});
            await help(s,'history-open');
        }
        checks.push({role:account.role,scoreDraftRetained:true,widths:[1440,390,320]});
        if (account.role==='CLUB_ADMIN'||account.role==='ORGANIZER') {
            const other=fixture.accounts.find(a=>a.role==='SUPER_ADMIN').ready;
            const response=await page.goto(new URL(path(other),base).href);
            assert.ok(response.status()===403||new URL(page.url()).pathname==='/error/403');
        }
        if (account.role==='CLUB_ADMIN') {
            await go(page,account.ready,account.ready.checkpoint,'ru');
            const form=page.locator('form[action$="/restore"]');
            const csrf=await form.locator('input[name=_csrf]').inputValue();
            const action=await form.getAttribute('action');
            const stale=await page.request.post(new URL(action,base).href,{form:{_csrf:csrf,expectedVersion:'0'},maxRedirects:0});
            assert.equal(stale.status(),302);
            await go(page,account.ready,undefined,'ru');
            for (const width of [1440,390,320]) {
                await page.setViewportSize({width,height:1000});
                await help(s,'history-stale');
            }
            await go(page,account.ready,account.ready.checkpoint,'ru');
            await Promise.all([page.waitForURL(url=>!url.searchParams.has('version')),page.locator('form[action$="/restore"] button[type=submit]').click()]);
            assert.equal(await page.locator('[role=status].alert-success').count(),1);
            checks.push({role:account.role,staleRejected:true,explicitRestoreSucceeded:true});
        }
        assert.deepEqual(s.errors,[]);
        await s.context.close();
    }
    await writeFile(resolve(output,'report.json'),JSON.stringify({ok:true,checks},null,2));
    console.log('История: все проверки пройдены',checks.length);
} catch(error) {
    await writeFile(resolve(output,'report.json'),JSON.stringify({ok:false,error:error.stack,checks},null,2));
    throw error;
} finally { await browser.close(); }
