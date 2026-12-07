import assert from 'node:assert/strict';
import {readFile,mkdir,writeFile} from 'node:fs/promises';
import {resolve} from 'node:path';
import {pathToFileURL} from 'node:url';
const fixture=JSON.parse(await readFile(process.argv[2],'utf8'));
const base=new URL(fixture.baseUrl); assert.equal(base.hostname,'127.0.0.1');
const {chromium}=await import(pathToFileURL(process.env.PLAYWRIGHT_MODULE_PATH).href);
const browser=await chromium.launch({executablePath:process.env.CHROME_EXECUTABLE});
const output=resolve('target/playoff-bracket-qa');await mkdir(output,{recursive:true});
const report={cases:[],errors:[]};
const exportStyle='#bracketContent{background:#f8fafc!important}header{visibility:hidden!important}.section-card{overflow:visible!important}html,body{overflow:visible!important}.bracket-viewport,.playoff-graph-scroll{overflow:visible!important;max-height:none!important}.bracket-stage{transform:none!important}';
function links(data){return data.transitions.map(l=>[l.sourceMatchId,l.destinationMatchId,l.destinationSlot,l.state].join(':')).sort();}
async function actual(p){return p.locator('.graph-connectors path').evaluateAll(paths=>paths.map(n=>[n.dataset.graphSource,n.dataset.graphDestination,n.dataset.graphDestinationSlot,n.dataset.state].join(':')).sort());}
async function positions(p){return p.locator('.graph-positioned').evaluateAll(cards=>cards.map(c=>[c.dataset.graphMatch,c.style.left,c.style.top]).sort());}
async function refresh(p){const response=p.waitForResponse(r=>r.url().includes('/playoff-opponents') && r.status()===200);await p.evaluate(()=>window.dispatchEvent(new Event('focus')));await response;await p.waitForTimeout(550);}
async function compactStages(p,data){
 const host=p.locator('.playoff-graph.graph-mobile');
 const available=[...new Set(data.matches.map(match=>match.stage))];
 for(const stage of available){
  await p.locator(`[data-graph-select-stage="${stage}"]`).click();
  assert.equal(await host.locator('.graph-positioned:visible').count(),data.matches.filter(match=>match.stage===stage).length);
  assert.equal(await host.locator(`.graph-positioned:visible:not([data-graph-stage="${stage}"])`).count(),0);
  assert.equal(await host.locator('.graph-positioned:visible').evaluateAll(cards=>cards.every((card,index)=>{
   if(!index)return true;
   const gap=card.getBoundingClientRect().top-cards[index-1].getBoundingClientRect().bottom;
   return gap>=11 && gap<=13;
  })),true,'Phone cards have a 12px gap without branch spacers');
 }
 const selected=await p.locator('[data-graph-select-stage][aria-selected="true"]').getAttribute('data-graph-select-stage');
 await p.waitForTimeout(1000);
 const scroll=await p.evaluate(()=>window.scrollY);
 await refresh(p);
 assert.equal(await p.locator('[data-graph-select-stage][aria-selected="true"]').getAttribute('data-graph-select-stage'),selected,'Refresh retains selected stage');
 const after=await p.evaluate(()=>window.scrollY);
 assert.ok(Math.abs(after-scroll)<=2,`Refresh retains native page scroll: ${p.url()}, ${await p.evaluate(()=>innerWidth)}px, ${scroll} → ${after}`);
 if(await p.locator('#bracketContent').count()){
  const exported=await p.evaluate(()=>{
   const host=document.getElementById('bracketContent'),clone=host.cloneNode(true),slot=document.createElement('div');
   slot.style.cssText='position:absolute;left:-100000px;top:0';slot.append(clone);document.body.append(slot);
   window.PlayoffBracket.prepareExport(clone);
   const result={cards:[...clone.querySelectorAll('.graph-positioned')].filter(n=>n.offsetHeight>0).length,width:clone.offsetWidth,paths:clone.querySelectorAll('.graph-connectors path').length};
   slot.remove();return result;
  });
  assert.equal(exported.cards,data.matches.length,'Mobile export includes all stages');
  assert.ok(exported.width>1000);
  assert.equal(exported.paths,data.transitions.length);
  assert.equal(await p.locator('[data-graph-select-stage][aria-selected="true"]').getAttribute('data-graph-select-stage'),selected,'Export leaves mobile stage unchanged');
 }
}
async function mobileComparison(p, example, data) {
 const link=data.transitions.find(link=>data.matches.find(match=>match.matchId===link.sourceMatchId)?.stage==='ROUND_OF_16'
  && data.matches.find(match=>match.matchId===link.sourceMatchId)?.number===1);
 assert.ok(link);
 const viewport=p.locator('#bracketViewport');
 async function photo(name,id){
  await p.evaluate(id=>{
   if(window.PlayoffBracket?.reveal(id))return;
   document.getElementById('bracketViewport').scrollLeft=0;
   document.getElementById('bracketViewport').scrollTop=0;
   window.BracketZoomExport.reveal(document.getElementById('playoff-match-'+id));
  },id);
  const compact=await p.locator('#bracketContent.graph-mobile').count();
  if(!compact){await viewport.evaluate(node=>node.scrollIntoView({block:'start'}));await p.evaluate(()=>window.scrollBy(0,-90));}
  await p.waitForTimeout(1000);
  await p.screenshot({path:resolve(output,name)});
  const shown=await p.locator('#playoff-match-'+id).boundingBox(),bounds=await viewport.boundingBox();
  assert.ok(shown.x<bounds.x+bounds.width && shown.x+shown.width>bounds.x && shown.y<bounds.y+bounds.height && shown.y+shown.height>bounds.y,'Selected match is in the phone canvas');
  assert.ok(compact || (await p.locator('#bracketStage').getAttribute('style')).includes('scale(1)'),'Both phone examples use 100%');
 }
 for(const mode of ['before','after']){
  const block=route=>route.abort();
  if(mode==='before')await p.route('**/js/playoff-bracket*.js',block);
  await p.setViewportSize({width:390,height:1000});
  await p.goto(new URL(`/tournaments/team-playoff/${example.event}?lang=ru`,base).href);
  if(mode==='after')await p.waitForFunction(count=>document.querySelectorAll('.graph-positioned').length===count,data.matches.length);
  if(mode==='before')await p.locator('#bracketZoomReset').click();
  await photo(`${example.pairs}-phone-${mode}-round16.png`,link.sourceMatchId);
  if(mode==='after'){
   await p.locator(`#playoff-match-${link.sourceMatchId} a[href="#playoff-match-${link.destinationMatchId}"]`).click();
   await p.locator(`#playoff-match-${link.destinationMatchId}.playoff-source-highlight`).waitFor();
   const box=await p.locator('#playoff-match-'+link.destinationMatchId).boundingBox(),v=await viewport.boundingBox();
   assert.ok(box.x>=v.x-1 && box.x+box.width<=v.x+v.width+1,'Next link brings quarterfinal into the phone canvas');
  }
  await photo(`${example.pairs}-phone-${mode}-quarter.png`,link.destinationMatchId);
  if(mode==='before')await p.unroute('**/js/playoff-bracket*.js',block);
 }
 await writeFile(resolve(output,`${example.pairs}-phone-path.json`),JSON.stringify({pairs:example.pairs,scale:1,source:link.sourceMatchId,destination:link.destinationMatchId,slot:link.destinationSlot,sourceTeam:data.matches.find(m=>m.matchId===link.sourceMatchId).first.name},null,2));
}

try {
 const admin=await browser.newContext({viewport:{width:1440,height:1000}}),publicContext=await browser.newContext({viewport:{width:1440,height:1000}});
 for(const context of [admin,publicContext]){await context.route('**/*',route=>new URL(route.request().url()).origin===base.origin?route.continue():route.abort());await context.addCookies([{name:'cookieConsent',value:'rejected',url:base.href}]);}
 const control=await admin.newPage(),viewer=await publicContext.newPage();
 for(const p of [control,viewer]){p.setDefaultTimeout(15000);p.on('pageerror',error=>report.errors.push(error.message));}
 await control.goto(new URL('/login',base).href);await control.locator('#username').fill(fixture.email);await control.locator('#password').fill(fixture.password);
 await Promise.all([control.waitForNavigation(),control.locator('form.auth-form button[type=submit]').click()]);
 for(const example of fixture.cases){
  let data=await (await admin.request.get(new URL(`/api/admin/tournaments/${example.event}/playoff-opponents`,base).href)).json();
  assert.equal(data.matches.length,example.pairs===16?15:11);
  if(example.advanced) assert.equal(data.transitions.length,example.pairs===16?14:10);
  for(const lang of ['ru','es','en']){
   for(const [p,path] of [[control,`/tournaments/team-playoff/admin/${example.event}`],[viewer,`/tournaments/team-playoff/${example.event}`]]){
    assert.equal((await p.goto(new URL(path+'?lang='+lang,base).href)).status(),200);
    await p.waitForFunction(count=>document.querySelectorAll('.graph-positioned').length===count,data.matches.length);
    assert.deepEqual(await actual(p),links(data));
    if(lang==='ru')assert.equal(await p.locator('[data-graph-view][aria-pressed="true"]').getAttribute('data-graph-view'),p.viewportSize().width<769?'stages':'scheme','Initial view follows viewport without saved preference');
   }
   await control.locator('#playoffSection details.stage-details').evaluateAll(stages=>stages.forEach(s=>s.open=true));
   await control.locator(`#pg1-${example.draft}`).fill('6');await control.locator(`#pg2-${example.draft}`).fill('5');
   if(lang==='ru'){
    const other=data.matches.find(match=>match.matchId!==example.draft && match.first && match.second && match.court!=null);
    const token=(await admin.cookies()).find(cookie=>cookie.name==='XSRF-TOKEN');
    const response=await admin.request.post(new URL(`/tournaments/team-playoff/api/playoff-matches/${other.matchId}/result?expectedTeam1=${other.first.id}&expectedTeam2=${other.second.id}`,base).href,{
     data:{team1Games:6,team2Games:3},headers:{'X-XSRF-TOKEN':decodeURIComponent(token.value)}
    });
    assert.equal(response.status(),200,await response.text());
    assert.notEqual((await response.json()).success,false);
    await refresh(control);await refresh(viewer);
    data=await(await admin.request.get(new URL(`/api/admin/tournaments/${example.event}/playoff-opponents`,base).href)).json();
    assert.equal(await control.locator(`#pg2-${example.draft}`).inputValue(),'5','Another result must not discard draft');
  if(example.advanced){
   const block=route=>route.abort();
   await viewer.route('**/js/playoff-bracket*.js',block);
   await viewer.goto(new URL(`/tournaments/team-playoff/${example.event}?lang=ru`,base).href);
   await viewer.locator('#bracketContent').screenshot({style:exportStyle,path:resolve(output,`${example.pairs}-before-public.png`)});
   await viewer.unroute('**/js/playoff-bracket*.js',block);
  }
    if(example.advanced){await viewer.goto(new URL(`/tournaments/team-playoff/${example.event}?lang=ru`,base).href);await viewer.waitForFunction(count=>document.querySelectorAll('.graph-positioned').length===count,data.matches.length);}
   }
   let writes=0;const count=r=>{if(r.method()==='POST')writes++;};control.on('request',count);
   for(const width of [1440,390,320]){
    for(const mode of ['scheme','stages']){
     for(const p of [control,viewer]){
      const chosen=await p.locator('[data-graph-view][aria-pressed="true"]').getAttribute('data-graph-view');
      await p.setViewportSize({width,height:1000});
      await p.waitForTimeout(200);
      if(width!==1440||mode==='stages')assert.equal(await p.locator('[data-graph-view][aria-pressed="true"]').getAttribute('data-graph-view'),chosen,'Explicit view survives resize');
      await p.locator(`[data-graph-view="${mode}"]`).click();
      await p.waitForTimeout(200);
      assert.equal(await p.locator(`[data-graph-view="${mode}"]`).getAttribute('aria-pressed'),'true');
      const old=await positions(p);
      if(mode==='stages')await compactStages(p,data);
      if(width===390 && lang==='ru' && p===viewer){
       const selected=await p.locator('[data-graph-select-stage][aria-selected="true"]').getAttribute('data-graph-select-stage');
       await p.reload();
       await p.waitForFunction(count=>document.querySelectorAll('.graph-positioned').length===count,data.matches.length);
       assert.equal(await p.locator(`[data-graph-view="${mode}"]`).getAttribute('aria-pressed'),'true','Reload retains chosen view');
       assert.equal(await p.locator('[data-graph-select-stage][aria-selected="true"]').getAttribute('data-graph-select-stage'),selected,'Reload retains selected stage');
      }
      if(p===viewer && mode==='scheme'){
       await p.locator('#bracketFitScreen').click();
       await p.locator('#bracketZoomReset').click();
       await p.locator('#bracketZoomIn').click();
      }
      const transform=p===viewer?await p.locator('#bracketStage').getAttribute('style'):null;
      await refresh(p);
      assert.equal(await p.locator(`[data-graph-view="${mode}"]`).getAttribute('aria-pressed'),'true','Refresh retains chosen view');
      if(transform)assert.equal(await p.locator('#bracketStage').getAttribute('style'),transform,'Refresh preserves zoom and pan');
      assert.deepEqual(await positions(p),old,'Unchanged links retain positions');
      assert.deepEqual(await actual(p),links(data),'Both views match canonical transitions');
      assert.ok(await p.evaluate(()=>document.documentElement.scrollWidth<=innerWidth+1),'No page overflow');
      const overlap=await p.locator('.graph-positioned').evaluateAll(cards=>cards.some(a=>cards.some(b=>a!==b&&a.style.left===b.style.left&&a.offsetTop<b.offsetTop&&a.offsetTop+a.offsetHeight>b.offsetTop)));
      assert.equal(overlap,false,'Cards in one stage must not overlap');
      assert.equal(await p.locator('.graph-team .graph-score').count(),data.matches.length*2,'Each pair has its own score');
      assert.equal(await p.locator('.graph-team .graph-direct').count(),data.direct.length,'Direct entry stays beside its pair');
      const directLabel={ru:'Прямой выход',es:'Pase directo',en:'Direct entry'}[lang];
      assert.ok((await p.locator('.graph-team .graph-direct').allTextContents()).every(text=>text.trim().startsWith(directLabel)),'Прямой проход не называет неверный этап');
      assert.ok((await p.locator('.graph-related a').allTextContents()).every(t=>t==='←'||t==='→'),'No repeated prose links');
      if(mode==='stages'){
       const link=p.locator('.graph-related a:visible').first();
       if(await link.count()){
        const id=(await link.getAttribute('href')).split('-').at(-1);
        await link.click();
        await p.locator(`[data-graph-match="${id}"].playoff-source-highlight`).waitFor();
        assert.ok(await p.locator(`[data-graph-match="${id}"]`).isVisible(),'Arrow reveals the related match');
       }
      }
      if(lang==='ru' && ((width===390 && mode==='stages')||(width===1440 && mode==='scheme'))){
       await p.locator(p===control?'.playoff-graph-scroll':'#bracketViewport').evaluate(node=>node.scrollIntoView({block:'start'}));
       await p.waitForTimeout(1000);
       await p.screenshot({path:resolve(output,`${example.pairs}-${example.advanced?'assigned':'waiting'}-${p===control?'admin':'public'}-${width}-${mode}.png`)});
      }
     }
     assert.equal(await control.locator(`#pg2-${example.draft}`).inputValue(),'5');
     assert.equal(await control.locator(`#pg1-${example.draft}`).inputValue(),'6');
     assert.equal(writes,0,'Changing views, stages and paths must not submit scores');
    }
   }
   control.off('request',count);
   const unchanged=await(await admin.request.get(new URL(`/api/admin/tournaments/${example.event}/playoff-opponents`,base).href)).json();
   assert.deepEqual(unchanged,data,'UI reads never change fixtures or results');
   report.cases.push({pairs:example.pairs,advanced:example.advanced,lang,widths:[1440,390,320],views:['admin','public'],modes:['scheme','stages'],draftPreserved:true,otherResultUpdated:true,links:data.transitions.length});
   if(lang==='ru' && example.advanced){await mobileComparison(viewer,example,data);}
  }
 }
 assert.deepEqual(report.errors,[]);
 await writeFile(resolve(output,'report.json'),JSON.stringify(report,null,2));
 console.log('PASS',JSON.stringify(report));
}finally{await browser.close();}
