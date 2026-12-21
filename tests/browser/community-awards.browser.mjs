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
  assert.equal(await page.locator('.asado-portion-prices b').allTextContents().then(values=>values.join('|')),'20 000 ARS|33 000 ARS');
  await page.locator('#award-account[aria-busy="false"]').waitFor();
  assert.equal(await page.locator('#award-account-name').isVisible(),false);
  assert.ok((await page.locator('#award-account-link').getAttribute('href')).startsWith('/login?destination='));
  assert.equal(await page.locator('[data-login]:visible').count(),5);
  assert.equal(await page.locator('[data-search]:visible').count(),0);
  assert.match(await page.locator('[data-ballot=DREAM_PARTNER] [data-options]').innerText(),/Nikita Khvostikov/);
  assert.equal(await page.locator('[data-options] input[type=radio]').count(),0);
  assert.equal((await page.request.get(f.baseUrl+'/api/players/me/awards')).status(),401);
  assert.equal((await page.request.get(f.baseUrl+'/api/admin/community/awards/results')).status(),401);
  assert.equal((await page.request.get(f.baseUrl+'/api/admin/community/awards/results/STABILITY/votes')).status(),401);
  await page.locator('[data-ballot=DREAM_PARTNER] [data-login]').click();await page.locator('#username').fill(f.playerEmail);await page.locator('#password').fill(f.password);
  const banner=page.locator('#cookieConsentBanner');if(await banner.isVisible())await banner.locator('.cookie-btn-reject').click();
  await Promise.all([page.waitForURL(u=>u.pathname==='/community/awards/2026'),page.locator('form.auth-form button[type=submit]').click()]);
  const box=page.locator('[data-ballot=DREAM_PARTNER]');
  await page.locator('[data-search]:visible').first().waitFor();
  assert.equal(await page.locator('[data-login]:visible').count(),0);
  const session=await (await page.request.get(f.baseUrl+'/api/auth/session')).json();
  assert.equal(await page.locator('#award-account-name').innerText(),session.fullName);
  assert.equal(await page.locator('#award-account-link').getAttribute('href'),'/players/dashboard');
  assert.equal(new URL(page.url()).searchParams.get('lang'),lang);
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
  assert.equal((await page.request.get(f.baseUrl+'/api/admin/community/awards/results/STABILITY/votes')).status(),403);
  assert.equal(data.votes.filter(v=>v.category==='DREAM_PARTNER').length,1);assert.equal(data.votes.find(v=>v.category==='DREAM_PARTNER').candidateId,null);assert.equal(data.votes.find(v=>v.category==='DREAM_PARTNER').guestCandidateKey,'nikita-khvostikov');
  assert.equal(Object.hasOwn(data,'totals'),false);assert.equal(Object.hasOwn(data,'winners'),false);
  await page.locator('#award-idea-text').fill('<img src=x onerror=alert(1)> Private award idea');
  await page.locator('#award-idea button').click();await page.waitForFunction(()=>document.querySelector('[data-idea-status]').textContent.length>0);
  assert.equal(await page.locator('#award-idea-text').inputValue(),'');
  await page.goto(f.baseUrl+'/community/asado?lang='+lang);
  await page.waitForFunction(()=>!document.querySelector('#asado-fields').disabled);
  await page.locator('#asado-telegram').fill('@asado_browser');
  await page.locator('#asado-small').fill('2');await page.locator('#asado-standard').fill('1');
  await page.locator('#asado-method').selectOption('TRANSFER');
  const displayedTotal=await page.locator('#asado-total').innerText();
  assert.equal(displayedTotal,await page.evaluate(language=>new Intl.NumberFormat(language,{style:'currency',currency:'ARS',maximumFractionDigits:2}).format(73000),lang));
  const saved=page.waitForResponse(response=>response.url().includes('/api/players/me/asado?')&&response.request().method()==='PUT');
  await page.locator('#asado-save').click();
  assert.equal((await (await saved).json()).total,73000);
  await page.waitForFunction(()=>!document.querySelector('#asado-fields').disabled);
  await page.reload();await page.waitForFunction(()=>!document.querySelector('#asado-fields').disabled);
  assert.equal(await page.locator('#asado-small').inputValue(),'2');
  assert.equal(await page.locator('#asado-standard').inputValue(),'1');
  await page.locator('#asado-small').fill('0');await page.locator('#asado-standard').fill('0');
  assert.equal(await page.locator('#asado-small').evaluate(input=>input.checkValidity()),false);
  await page.locator('#asado-small').fill('2');await page.locator('#asado-standard').fill('1');
  page.once('dialog',dialog=>dialog.accept());
  const cancelled=page.waitForResponse(response=>response.url().includes('/api/players/me/asado/cancel?'));
  await page.locator('#asado-cancel').click();
  const cancellation=await (await cancelled).json();assert.equal(cancellation.total,0);assert.equal(cancellation.standardPortions,1);
  await page.waitForFunction(()=>document.querySelector('#asado-cancel').hidden);
  const restored=page.waitForResponse(response=>response.url().includes('/api/players/me/asado?')&&response.request().method()==='PUT');
  await page.locator('#asado-save').click();assert.equal((await (await restored).json()).total,73000);
  await page.waitForFunction(()=>!document.querySelector('#asado-fields').disabled);
  assert.equal(await page.evaluate(()=>document.documentElement.scrollWidth>window.innerWidth+1),false);
  await page.screenshot({path:`target/community-awards-qa/asado-${lang}-${width}.png`,fullPage:true});

  await page.goto(f.baseUrl+'/community/awards/2026?lang='+lang);
  await page.locator('[data-search]:visible').first().waitFor();
  assert.equal(await page.evaluate(()=>document.documentElement.scrollWidth>window.innerWidth+1),false);
  assert.deepEqual(errors,[]);await page.screenshot({path:`target/community-awards-qa/${lang}-${width}.png`,fullPage:true});
  const fullName='<img src=x onerror=alert(1)> '+ 'VeryLongPlayerName'.repeat(12);
  await page.route('**/api/auth/session',route=>route.fulfill({status:200,contentType:'application/json',body:JSON.stringify({...session,fullName})}));
  await page.reload();await page.locator('[data-search]:visible').first().waitFor();
  assert.equal(await page.locator('#award-account-name').innerText(),fullName);
  assert.equal(await page.locator('#award-account img').count(),0);
  assert.equal(await page.evaluate(()=>document.documentElement.scrollWidth>window.innerWidth+1),false);
  const denied='**/api/players/me/awards/*/candidates?**';
  await page.route(denied,route=>route.fulfill({status:403,contentType:'application/json',body:'{}'}));
  await box.locator('[data-search]').fill('Denied lookup');
  await page.waitForFunction(()=>document.querySelector('[data-search-box]').hidden);
  assert.equal(await page.locator('#award-account-name').innerText(),fullName);
  assert.equal(await page.locator('#award-account-link').getAttribute('href'),'/players/dashboard');
  assert.equal(await page.locator('[data-login]:visible').count(),0);
  assert.equal(await page.locator('[data-save]:enabled').count(),0);
  await page.unroute(denied);
  await page.route('**/api/players/me/awards',route=>route.fulfill({status:401,contentType:'application/json',body:'{}'}));
  await page.reload();await page.locator('#voting-login:visible').waitFor();
  assert.equal(await page.locator('#award-account-name').isVisible(),false);
  assert.ok((await page.locator('#award-account-link').getAttribute('href')).startsWith('/login?destination='));
  assert.equal(await page.locator('[data-login]:visible').count(),5);
  assert.equal(await page.locator('[data-save]:enabled').count(),0);
  checks.push({lang,width,persistentVote:true,privateResults:true,accountName:true,longNameEscaped:true,forbiddenKeepsAccount:true,expiredSession:true});await context.close();
 }
 for (const [lang,width] of [['ru',1440],['es',390],['en',320]]) {
  const context=await browser.newContext({locale:lang,viewport:{width,height:950}});
  await context.route('**/*',route=>new URL(route.request().url()).origin===f.baseUrl?route.continue():route.abort());
  const page=await context.newPage();const errors=[];page.on('pageerror',error=>errors.push(error.message));
  await page.goto(f.baseUrl+'/login?destination=%2Fadmin&lang='+lang);
  await page.locator('#username').fill(f.adminEmail);await page.locator('#password').fill(f.password);
  const banner=page.locator('#cookieConsentBanner');if(await banner.isVisible())await banner.locator('.cookie-btn-reject').click();
  await Promise.all([page.waitForURL(url=>url.pathname==='/admin'),page.locator('form.auth-form button[type=submit]').click()]);
  await page.goto(f.baseUrl+'/community/awards/2026?lang='+lang);
  await page.locator('#award-account[aria-busy="false"]').waitFor();
  const adminSession=await (await page.request.get(f.baseUrl+'/api/auth/session')).json();
  assert.equal(await page.locator('#award-account-name').innerText(),adminSession.fullName);
  assert.equal(await page.locator('#award-account-link').getAttribute('href'),'/admin');
  assert.equal(await page.locator('[data-login]:visible').count(),0);
  assert.equal(await page.locator('[data-save]:enabled').count(),0);
  assert.equal(await page.locator('#voting-status').innerText(),{
   ru:'Вы вошли как организатор. Для голосования нужен аккаунт игрока.',
   es:'Ingresaste como organizador. Para votar necesitás una cuenta de jugador.',
   en:'You are signed in as an organizer. Voting requires a player account.'
  }[lang]);
  assert.equal(await page.evaluate(()=>document.documentElement.scrollWidth>window.innerWidth+1),false);
  await page.locator('#award-account-link').focus();await page.keyboard.press('Enter');
  await page.waitForURL(url=>url.pathname==='/admin');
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
  const detailPath=f.baseUrl+'/api/admin/community/awards/results/STABILITY/votes';
  const detail=await (await page.request.get(detailPath)).json();
  assert.equal(detail.reconciled,true);
  assert.equal(detail.voterCount,2);
  assert.equal(new Set(detail.votes.map(vote=>vote.voterName)).size,1);
  assert.equal(new Set(detail.votes.map(vote=>vote.voterId)).size,2);
  const toggle=stability.locator('[data-breakdown-toggle]');
  const panel=stability.locator('[data-breakdown]');
  assert.equal(await panel.isVisible(),false);
  assert.equal(await panel.locator('tbody tr').count(),0);
  await toggle.focus();await page.keyboard.press('Enter');
  await stability.locator('[data-breakdown][aria-busy="false"]').waitFor();
  assert.equal(await panel.locator('tbody tr').count(),2);
  assert.equal(await panel.locator('[data-breakdown-voters]').innerText(),'2');
  for (const vote of detail.votes) {
   const row=panel.locator('tr[data-voter-id="'+vote.voterId+'"]');
   assert.match(await row.innerText(),new RegExp('#'+vote.voterId+'\\b'));
   assert.ok((await row.innerText()).includes(vote.candidate.name));
   assert.ok((await row.innerText()).includes('#'+vote.candidate.id));
  }
  assert.equal(await panel.locator('img').count(),0);
  assert.equal(await panel.locator('[data-breakdown-state]').innerText(),{
   ru:'Расшифровка совпадает с итогом.',es:'El detalle coincide con el total.',en:'The breakdown matches the total.'
  }[lang]);
  await partners.locator('[data-breakdown-toggle]').click();
  await partners.locator('[data-breakdown][aria-busy="false"]').waitFor();
  assert.match(await partners.locator('[data-breakdown-body]').innerText(),/Nikita Khvostikov/);
  assert.doesNotMatch(await partners.locator('[data-breakdown-body]').innerText(),/#null|#undefined/);
  await page.screenshot({path:`target/community-awards-qa/breakdown-${lang}-${width}.png`,fullPage:true});
  await page.locator('#results-refresh').click();
  await page.locator('#award-results[aria-busy="false"]').waitFor();
  await stability.locator('[data-breakdown][aria-busy="false"]').waitFor();
  assert.equal(await panel.locator('tbody tr').count(),2);
  assert.equal(await toggle.getAttribute('aria-expanded'),'true');
  await toggle.click();
  assert.equal(await panel.isVisible(),false);
  assert.equal(await panel.locator('tbody tr').count(),0);
  await page.route(detailPath,route=>route.fulfill({status:200,contentType:'application/json',body:JSON.stringify({...detail,reconciled:false})}));
  await toggle.click();await stability.locator('[data-breakdown][aria-busy="false"]').waitFor();
  assert.equal(await panel.locator('[data-breakdown-state]').getAttribute('role'),'alert');
  assert.equal(await panel.locator('.breakdown-warning').count(),1);
  await toggle.click();await page.unroute(detailPath);
  let finish,started;
  const delayed=new Promise(resolve=>{finish=resolve;});
  const requested=new Promise(resolve=>{started=resolve;});
  await page.route(detailPath,async route=>{
   started();await delayed;
   await route.fulfill({status:200,contentType:'application/json',body:JSON.stringify(detail)});
  });
  const lateResponse=page.waitForResponse(detailPath);
  await toggle.click();await requested;await toggle.click();finish();await lateResponse;
  await page.waitForTimeout(100);
  assert.equal(await panel.isVisible(),false);
  assert.equal(await panel.locator('tbody tr').count(),0);
  await page.unroute(detailPath);
  await page.route(detailPath,route=>route.fulfill({status:403,contentType:'application/json',body:'{}'}));
  await toggle.click();await page.waitForFunction(()=>document.querySelectorAll('[data-result-category]').length===0);
  assert.equal(await page.locator('#results-meta').isVisible(),false);
  await page.unroute(detailPath);await page.locator('#results-refresh').click();
  await page.locator('#award-results[aria-busy="false"]').waitFor();
  checks.push({lang,width,breakdown:true,profileIds:true,guest:true,reconciliationWarning:true,clearedOnCollapse:true,lateResponseIgnored:true,detailsForbiddenClearsAll:true});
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
  await page.goto(f.baseUrl+'/admin/community/asado?lang='+lang);
  await page.locator('#asado-register form').waitFor();
  const asadoRegister=await (await page.request.get(f.baseUrl+'/api/admin/community/asado')).json();
  assert.equal(asadoRegister.totals.smallPortions,2);assert.equal(asadoRegister.totals.standardPortions,1);
  assert.equal(asadoRegister.totals.meatGrams,1000);assert.equal(asadoRegister.totals.total,73000);
  assert.equal(await page.locator('#asado-register tr').count(),1);
  assert.equal(await page.locator('#asado-register tr td').nth(2).innerText(),'2');
  assert.equal(await page.locator('#asado-register tr td').nth(3).innerText(),'1');
  await page.screenshot({path:`target/community-awards-qa/asado-admin-${lang}-${width}.png`,fullPage:true});
  const asadoOverflow=await page.evaluate(()=>({
   viewport:window.innerWidth,document:document.documentElement.scrollWidth,
   outside:[...document.querySelectorAll('body *')].filter(element=>element.getBoundingClientRect().right>window.innerWidth+1)
    .map(element=>({tag:element.tagName,id:element.id,className:element.className})).slice(0,15)
  }));
  assert.equal(asadoOverflow.document>asadoOverflow.viewport+1,false,JSON.stringify(asadoOverflow));
  await page.screenshot({path:`target/community-awards-qa/asado-admin-${lang}-${width}.png`,fullPage:true});

  await context.close();
 }
 await writeFile('target/community-awards-qa/browser.json',JSON.stringify(checks));
} finally {await browser.close();}
