import assert from 'node:assert/strict';
import {readFile,writeFile} from 'node:fs/promises';
const {chromium}=await import(process.env.PLAYWRIGHT_MODULE_PATH);
const f=JSON.parse(await readFile(process.argv[2],'utf8'));
assert.equal(new URL(f.baseUrl).hostname,'127.0.0.1');
const browser=await chromium.launch();const checks=[];
try {
 for(const [lang,width] of [['ru',1440],['es',390],['en',320]]) {
  const context=await browser.newContext({locale:lang,viewport:{width,height:950}});
  await context.route('**/*',route=>new URL(route.request().url()).origin===f.baseUrl?route.continue():route.abort());
  const page=await context.newPage();const errors=[];page.on('pageerror',e=>errors.push(e.message));
  await page.goto(f.baseUrl+'/community/awards/2026?lang='+lang);
  assert.equal(await page.locator('h1').innerText(),{ru:'Новогодняя\nCancha Abierta',es:'Fin de año\nCancha Abierta',en:'Year-end\nCancha Abierta'}[lang]);
  if(lang!=='ru')assert.doesNotMatch(await page.locator('#evening').innerText(),/[А-Яа-яЁё]/u);
  assert.equal(await page.locator('[data-login]:visible').count(),5);
  assert.equal(await page.locator('[data-search]:visible').count(),0);
  assert.match(await page.locator('[data-ballot=DREAM_PARTNER] [data-options]').innerText(),/Nikita Khvostikov/);
  assert.equal(await page.locator('[data-options] input[type=radio]').count(),0);
  assert.equal((await page.request.get(f.baseUrl+'/api/players/me/awards')).status(),401);
  assert.equal((await page.request.get(f.baseUrl+'/api/admin/community/awards/results')).status(),401);
  await page.locator('[data-ballot=DREAM_PARTNER] [data-login]').click();await page.locator('#username').fill(f.playerEmail);await page.locator('#password').fill(f.password);
  const banner=page.locator('#cookieConsentBanner');if(await banner.isVisible())await banner.locator('.cookie-btn-reject').click();
  await Promise.all([page.waitForURL(u=>u.pathname==='/community/awards/2026'),page.locator('form.auth-form button[type=submit]').click()]);
  const box=page.locator('[data-ballot=DREAM_PARTNER]');
  await page.locator('[data-search]:visible').first().waitFor();
  assert.equal(await page.locator('[data-login]:visible').count(),0);
  await box.locator('[data-search]').fill('Awards Target');await box.locator('input[type=radio][value="'+f.targetId+'"]').check();
  await box.locator('[data-save]').click();await page.waitForFunction(()=>document.querySelector('[data-ballot=DREAM_PARTNER] [data-saved]').textContent.includes('Target'));
  await page.reload();await page.waitForFunction(()=>document.querySelector('[data-ballot=DREAM_PARTNER] [data-saved]').textContent.includes('Target'));
  await box.locator('[data-search]').fill('Awards Other');await box.locator('input[type=radio][value="'+f.otherId+'"]').check();await box.locator('[data-save]').click();
  await page.waitForFunction(()=>document.querySelector('[data-ballot=DREAM_PARTNER] [data-saved]').textContent.includes('Other'));
  await box.locator('[data-search]').fill('');
  await box.locator('input[type=radio][value="guest:nikita-khvostikov"]').check();
  await box.locator('[data-save]').click();
  await page.waitForFunction(()=>document.querySelector('[data-ballot=DREAM_PARTNER] [data-saved]').textContent.includes('Khvostikov'));
  await page.reload();
  await page.waitForFunction(()=>document.querySelector('[data-ballot=DREAM_PARTNER] [data-saved]').textContent.includes('Khvostikov'));
  assert.equal(await box.locator('input[type=radio][value="guest:nikita-khvostikov"]:checked').count(),1);
  for(const category of ['STABILITY','WOMEN_PLAYER_YEAR']) {
   const ballot=page.locator('[data-ballot='+category+']');
   assert.equal(await ballot.locator('[data-search]').isDisabled(),false);
   await ballot.locator('[data-search]').fill('Awards Target');
   await ballot.locator('input[type=radio][value="'+f.targetId+'"]').check();
   await ballot.locator('[data-save]').click();
   await page.waitForFunction(c=>document.querySelector('[data-ballot='+c+'] [data-saved]').textContent.includes('Target'),category);
   await page.waitForFunction(c=>document.querySelector('[data-ballot='+c+'] [data-search]').value==='',category);
   assert.equal(await ballot.locator('input[type=radio][value="'+f.targetId+'"]:checked').count(),1);
   await page.reload();
   await page.waitForFunction(c=>document.querySelector('[data-ballot='+c+'] [data-saved]').textContent.includes('Target'),category);
   assert.equal(await ballot.locator('input[type=radio][value="'+f.targetId+'"]:checked').count(),1);
  }
  const response=await page.request.get(f.baseUrl+'/api/players/me/awards');const data=await response.json();
  assert.equal((await page.request.get(f.baseUrl+'/api/admin/community/awards/results')).status(),403);
  assert.equal(data.votes.filter(v=>v.category==='DREAM_PARTNER').length,1);assert.equal(data.votes.find(v=>v.category==='DREAM_PARTNER').candidateId,null);assert.equal(data.votes.find(v=>v.category==='DREAM_PARTNER').guestCandidateKey,'nikita-khvostikov');
  assert.equal(Object.hasOwn(data,'totals'),false);assert.equal(Object.hasOwn(data,'winners'),false);
  await page.locator('#award-idea-text').fill('<img src=x onerror=alert(1)> Private award idea');
  await page.locator('#award-idea button').click();await page.waitForFunction(()=>document.querySelector('[data-idea-status]').textContent.length>0);
  assert.equal(await page.locator('#award-idea-text').inputValue(),'');
  assert.equal(await page.evaluate(()=>document.documentElement.scrollWidth>window.innerWidth+1),false);
  assert.deepEqual(errors,[]);await page.screenshot({path:`target/community-awards-qa/${lang}-${width}.png`,fullPage:true});
  checks.push({lang,width,persistentVote:true,privateResults:true});await context.close();
 }
 for (const [lang,width] of [['ru',1440],['es',390],['en',320]]) {
  const context=await browser.newContext({locale:lang,viewport:{width,height:950}});
  await context.route('**/*',route=>new URL(route.request().url()).origin===f.baseUrl?route.continue():route.abort());
  const page=await context.newPage();const errors=[];page.on('pageerror',error=>errors.push(error.message));
  await page.goto(f.baseUrl+'/login?destination=%2Fadmin&lang='+lang);
  await page.locator('#username').fill(f.adminEmail);await page.locator('#password').fill(f.password);
  const banner=page.locator('#cookieConsentBanner');if(await banner.isVisible())await banner.locator('.cookie-btn-reject').click();
  await Promise.all([page.waitForURL(url=>url.pathname==='/admin'),page.locator('form.auth-form button[type=submit]').click()]);
  await page.locator('a[href="/admin/community/awards"]').click();
  await page.locator('#award-results[aria-busy="false"]').waitFor();
  assert.equal(await page.locator('[data-result-category]').count(),5);
  const stability=page.locator('[data-result-category=STABILITY]');
  assert.equal(await stability.locator('[data-result-total]').innerText(),'2');
  assert.equal(await stability.locator('.result-leader').count(),2);
  assert.equal(await stability.locator('.result-leader').first().innerText(),{
   ru:'Лидеры · равенство голосов',es:'Líderes · empate',en:'Leaders · tied'
  }[lang]);
  assert.match(await stability.innerText(),/Target <img src=x onerror=alert\(1\)>/);
  assert.equal(await stability.locator('img').count(),0);
  const partners=page.locator('[data-result-category=DREAM_PARTNER]');
  assert.match(await partners.innerText(),/Nikita Khvostikov/);
  assert.equal(await partners.locator('.result-guest').count(),1);
  assert.equal(await page.locator('[data-result-category=FIRE_ON_COURT] .result-leader').count(),0);
  assert.equal(await page.locator('[data-result-category=FIRE_ON_COURT] [data-result-empty]').isVisible(),true);
  assert.equal(await page.evaluate(()=>document.documentElement.scrollWidth>window.innerWidth+1),false);
  assert.deepEqual(errors,[]);
  await page.screenshot({path:`target/community-awards-qa/admin-${lang}-${width}.png`,fullPage:true});
  const live=await (await page.request.get(f.baseUrl+'/api/admin/community/awards/results')).json();
  await page.route('**/api/admin/community/awards/results',route=>route.fulfill({status:200,contentType:'application/json',body:JSON.stringify({...live,open:false})}));
  await page.locator('#results-refresh').focus();await page.keyboard.press('Enter');
  await page.waitForFunction(expected=>document.querySelector('#results-state').textContent===expected,{
   ru:'Голосование закрыто',es:'Votación cerrada',en:'Voting is closed'
  }[lang]);
  assert.equal(await stability.locator('[data-result-total]').innerText(),'2');
  await page.unroute('**/api/admin/community/awards/results');
  let deny;
  const pending = new Promise(resolve => { deny = resolve; });
  await page.route('**/api/admin/community/awards/results',async route=>{
   await pending;
   await route.fulfill({status:403,contentType:'application/json',body:'{}'});
  });
  await page.locator('#results-refresh').click();
  assert.equal(await page.locator('[data-result-category]').count(),0);
  assert.equal(await page.locator('#results-refresh').isDisabled(),true);
  deny();
  await page.waitForFunction(()=>document.querySelector('#results-status').textContent.length>0 && document.querySelector('#award-results').getAttribute('aria-busy')==='false');
  assert.equal(await page.locator('[data-result-category]').count(),0);
  assert.equal(await page.locator('#results-meta').isVisible(),false);
  checks.push({lang,width,privateAdminResults:true,ties:true,escapedNames:true,clearedOnForbidden:true});
  await context.close();
 }
 await writeFile('target/community-awards-qa/browser.json',JSON.stringify(checks));
} finally {await browser.close();}
