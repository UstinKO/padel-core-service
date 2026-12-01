import assert from 'node:assert/strict';
import {readFile,mkdir,writeFile,mkdtemp,rm} from 'node:fs/promises';
import {tmpdir} from 'node:os';
import {join} from 'node:path';
import {resolve} from 'node:path';
import {pathToFileURL} from 'node:url';
const fixture=JSON.parse(await readFile(process.argv[2],'utf8'));
const base=new URL(fixture.baseUrl);assert.equal(base.hostname,'127.0.0.1');
const {chromium}=await import(pathToFileURL(process.env.PLAYWRIGHT_MODULE_PATH).href);
const browser=await chromium.launch({executablePath:process.env.CHROME_EXECUTABLE});
const output=resolve('target/admin-session-qa');await mkdir(output,{recursive:true});
const report=[];
async function reset(context){assert.equal((await context.request.get(new URL('/api/public/events/session-qa',base).href)).status(),200);}
async function login(page,account){
    await page.locator('#username').fill(account.email);await page.locator('#password').fill(fixture.password);
    await Promise.all([page.waitForURL(u=>u.pathname!=='/login'),page.locator('form.auth-form button[type=submit]').click()]);
}
async function openScores(page,account){
    const section=page.locator('#qualificationMatches');
    if(!await section.evaluate(e=>e.open))await section.locator('summary').click();
    await page.locator('#qg1-'+account.match).waitFor({state:'visible'});
}
async function scores(page,account){return [await page.locator('#qg1-'+account.match).inputValue(),await page.locator('#qg2-'+account.match).inputValue()];}
try{
for(const account of fixture.accounts)for(const lang of ['ru','es','en'])for(const width of [1440,390,320]){
    const context=await browser.newContext({viewport:{width,height:1000},isMobile:width<640,hasTouch:width<640});
    await context.route('**/*',route=>new URL(route.request().url()).origin===base.origin?route.continue():route.abort());
    await reset(context);
    await context.addCookies([{name:'lang',value:lang,url:base.href},{name:'cookieConsent',value:'rejected',url:base.href}]);
    const page=await context.newPage();
    const writes=[];page.on('request',r=>{if(!['GET','HEAD'].includes(r.method()))writes.push(r.url());});
    await page.goto(new URL('/login',base).href);await login(page,account);
    const path='/tournaments/team-playoff/admin/'+account.event;
    assert.equal((await page.goto(new URL(path+'?lang='+lang,base).href)).status(),200);
    await openScores(page,account);
    await page.locator('#qg1-'+account.match).fill('6');await page.locator('#qg2-'+account.match).fill('2');
    await page.reload();await openScores(page,account);
    assert.deepEqual(await scores(page,account),['6','2'],'Draft survives refresh');
    const spare=await context.newPage();await spare.goto(new URL('/admin',base).href);await page.bringToFront();await spare.close();
    assert.deepEqual(await scores(page,account),['6','2'],'Draft survives tab switch');
    const initialWrites=writes.length;
    await context.setOffline(true);
    await page.evaluate(()=>window.dispatchEvent(new Event('focus')));
    assert.deepEqual(await scores(page,account),['6','2']);
    assert.equal(await page.locator('[data-admin-session]').isVisible(),false);
    await context.setOffline(false);await page.waitForFunction(()=>navigator.onLine);await page.evaluate(()=>window.dispatchEvent(new Event('online')));
    await page.waitForFunction(()=>document.querySelector('[data-admin-session]').hidden);
    assert.equal(writes.length,initialWrites);
    await page.locator('#qg2-'+account.match).scrollIntoViewIfNeeded();
    assert.equal((await context.request.get(new URL('/api/public/events/session-qa?advance=true',base).href)).status(),200);
    await page.evaluate(()=>window.dispatchEvent(new Event('focus')));
    await page.locator('[data-admin-session]').waitFor({state:'visible'});
    assert.deepEqual(await scores(page,account),['6','2']);
    assert.equal(writes.length,initialWrites,'No score POST after expiry');
    const bounds=await page.locator('[data-admin-session]').boundingBox();
    assert.ok(bounds.x>=0&&bounds.x+bounds.width<=width+1,'Banner fits phone');
    assert.ok(bounds.y>=0&&bounds.y+bounds.height<=1000,'Expiry is visible without scrolling away from score');
    await page.locator('[data-admin-session-login]').scrollIntoViewIfNeeded();
    if(account.role==='CLUB_ADMIN'&&lang==='ru')await page.screenshot({path:resolve(output,'expired-'+width+'.png')});
    await page.locator('[data-admin-session-login]').click();
    await page.locator('[data-session-expired-message]').waitFor({state:'visible'});
    assert.equal(await page.locator('#remember-me').isVisible(),false);
    assert.equal(new URL(page.url()).searchParams.get('destination'),path+'?lang='+lang);
    if(account.role==='SUPER_ADMIN'&&lang==='ru'&&width===1440){
        await page.locator('#username').fill(account.email);await page.locator('#password').fill('incorrect-qa-password');
        await Promise.all([page.waitForURL(u=>u.searchParams.has('error')),page.locator('form.auth-form button[type=submit]').click()]);
        assert.equal(new URL(page.url()).searchParams.get('destination'),path+'?lang='+lang);
    }
    await login(page,account);await openScores(page,account);
    assert.equal(new URL(page.url()).pathname,path);
    assert.deepEqual(await scores(page,account),['6','2'],'Same owner draft survives login');
    assert.equal(writes.filter(x=>!new URL(x).pathname.startsWith('/login')).length,0,'No score is submitted by reconnect/login');
    const text=await page.locator('[data-admin-session]').textContent();assert.ok(!text.includes('??'));
    report.push({role:account.role,lang,width,passed:true});console.log('PASS',account.role,lang,width);
    await context.close();
}
// Both global roles may view this event, but a different account must not inherit its score draft.
const first=fixture.accounts.find(a=>a.role==='SUPER_ADMIN');const second=fixture.accounts.find(a=>a.role==='ADMIN');
const context=await browser.newContext();await reset(context);await context.route('**/*',r=>new URL(r.request().url()).origin===base.origin?r.continue():r.abort());
const page=await context.newPage();await page.goto(new URL('/login',base).href);await login(page,first);
const sharedPath='/tournaments/team-playoff/admin/'+first.event;
await page.goto(new URL(sharedPath,base).href);await openScores(page,first);
const originalScores=await scores(page,first);
await page.locator('#qg1-'+first.match).fill('6');await page.locator('#qg2-'+first.match).fill('2');
await page.locator('form[action="/logout"] button').click();
await page.goto(new URL('/login?destination='+encodeURIComponent(sharedPath),base).href);await login(page,second);await openScores(page,first);
assert.equal(await page.locator('[data-admin-session]').getAttribute('data-owner-id'),String(second.id));
assert.deepEqual(await scores(page,first),originalScores,'Different owner sees server defaults');
assert.notDeepEqual(await scores(page,first),['6','2'],'Different owner cannot restore first owner draft');
report.push({check:'different-account-drafts',passed:true});await context.close();
const profile=await mkdtemp(join(tmpdir(),'padel-session-browser-'));let persistent;
try{
    persistent=await chromium.launchPersistentContext(profile,{executablePath:process.env.CHROME_EXECUTABLE,headless:true,viewport:{width:390,height:1000}});
    await persistent.route('**/*',r=>new URL(r.request().url()).origin===base.origin?r.continue():r.abort());
    await reset(persistent);let reopened=await persistent.newPage();await reopened.goto(new URL('/login',base).href);await login(reopened,first);
    await reopened.goto(new URL(sharedPath,base).href);await openScores(reopened,first);
    await reopened.locator('#qg1-'+first.match).fill('6');await reopened.locator('#qg2-'+first.match).fill('2');
    await persistent.close();persistent=null;
    persistent=await chromium.launchPersistentContext(profile,{executablePath:process.env.CHROME_EXECUTABLE,headless:true,viewport:{width:390,height:1000}});
    await persistent.route('**/*',r=>new URL(r.request().url()).origin===base.origin?r.continue():r.abort());
    reopened=await persistent.newPage();await reopened.goto(new URL(sharedPath,base).href);
    assert.equal(new URL(reopened.url()).pathname,sharedPath,'Browser restart keeps authorization');await openScores(reopened,first);
    assert.deepEqual(await scores(reopened,first),['6','2'],'Browser restart keeps draft');
    await reopened.locator('#qg2-'+first.match).scrollIntoViewIfNeeded();await reopened.screenshot({path:resolve(output,'reopened-390.png')});
    report.push({check:'browser-process-reopen',passed:true});
}finally{if(persistent)await persistent.close();await rm(profile,{recursive:true,force:true});}

await writeFile(resolve(output,'report.json'),JSON.stringify(report,null,2));
}finally{await browser.close();}
