(() => {
 'use strict';
 const base='/api/admin/community/awards';
 const text=k=>document.querySelector(`[data-message="${k}"]`).textContent;
 const status=document.querySelector('#admin-status');
 const results = document.querySelector('#award-results');
 const resultsStatus = document.querySelector('#results-status');
 const categories = document.querySelector('#results-categories');
 const meta = document.querySelector('#results-meta');
 const refreshButton = document.querySelector('#results-refresh');
 let resultsSerial = 0;
 const locale = document.documentElement.lang || 'es';
 const date = value => value ? new Intl.DateTimeFormat(locale, {
  dateStyle: 'short', timeStyle: 'short', timeZone: 'America/Argentina/Buenos_Aires'
 }).format(new Date(value)) : '—';
 async function request(path,options={}) {
  const token=document.cookie.split('; ').find(c=>c.startsWith('XSRF-TOKEN='));
  const response=await fetch(base+path,{credentials:'same-origin',headers:{Accept:'application/json','Content-Type':'application/json','X-XSRF-TOKEN':token?decodeURIComponent(token.substring(11)):''},...options});
  if(!response.ok) throw new Error(text('error'));
  return response.status===204 || response.headers.get('content-length')==='0' ? undefined : response.text().then(t=>t?JSON.parse(t):undefined);
 }
 async function refresh() {
  const [people,proposals]=await Promise.all([request('/eligibility'),request('/proposals')]);
  const list=document.querySelector('#admission-list');list.replaceChildren();
  people.forEach(p=>{const li=document.createElement('li');li.textContent=`#${p.playerId} ${p.name} · ${p.voter?'✓':'–'} / ${p.candidate?'✓':'–'}`;list.append(li);});
  const ideas=document.querySelector('#proposal-list');ideas.replaceChildren();
  proposals.forEach(p=>{const article=document.createElement('article');const heading=document.createElement('h3');heading.textContent=`#${p.playerId} ${p.name}`;const body=document.createElement('p');body.textContent=p.text;article.append(heading,body);ideas.append(article);});
 }
 function renderCategory(category) {
  const fragment = document.querySelector('#results-category-template').content.cloneNode(true);
  const card = fragment.querySelector('.result-card');
  card.dataset.resultCategory = category.category;
  const title = fragment.querySelector('[data-result-title]');
  title.textContent = text(category.category);
  title.id = `result-${category.category}`;
  const table = fragment.querySelector('table');
  table.setAttribute('aria-labelledby', title.id);
  fragment.querySelector('[data-result-total]').textContent = category.totalVotes;
  fragment.querySelector('[data-result-empty]').hidden = category.totalVotes > 0;
  const tied = category.candidates.filter(row => row.leader).length > 1;
  const body = fragment.querySelector('tbody');
  category.candidates.forEach(row => {
   const tr = document.createElement('tr');
   tr.classList.toggle('is-leader', row.leader);
   const name = document.createElement('td');
   const label = document.createElement('span');
   label.className = 'result-candidate-name'; label.textContent = row.candidate.name; name.append(label);
   if (row.candidate.guestCandidateKey) {
    const guest = document.createElement('small');
    guest.className = 'result-guest'; guest.textContent = text('withoutProfile'); name.append(guest);
   }
   if (row.leader) {
    const leader = document.createElement('span');
    leader.className = 'result-leader'; leader.textContent = text(tied ? 'resultsTied' : 'resultsLeader'); name.append(leader);
   }
   const votes = document.createElement('td'); votes.textContent = row.votes;
   tr.append(name, votes); body.append(tr);
  });
  table.hidden = category.candidates.length === 0;
  return fragment;
 }
 function clearResults() {
  categories.replaceChildren(); meta.hidden = true;
  document.querySelector('#results-state').textContent = '';
  document.querySelector('#results-deadline').textContent = '';
  document.querySelector('#results-updated').textContent = '';
 }
 async function loadResults() {
  const serial = ++resultsSerial;
  clearResults();
  refreshButton.disabled = true; results.setAttribute('aria-busy', 'true');
  resultsStatus.textContent = text('resultsLoading');
  try {
   const data = await request('/results');
   if (serial !== resultsSerial) return;
   categories.replaceChildren(...data.categories.map(renderCategory));
   document.querySelector('#results-state').textContent = text(data.open ? 'resultsOpen' : 'resultsClosed');
   document.querySelector('#results-deadline').textContent = date(data.closesAt);
   document.querySelector('#results-updated').textContent = date(data.updatedAt);
   meta.hidden = false; resultsStatus.textContent = '';
  } catch {
   if (serial === resultsSerial) { clearResults(); resultsStatus.textContent = text('resultsError'); }
  } finally {
   if (serial === resultsSerial) { refreshButton.disabled = false; results.setAttribute('aria-busy', 'false'); }
  }
 }
 refreshButton.addEventListener('click', loadResults);
 window.addEventListener('pagehide', () => { ++resultsSerial; clearResults(); });
 window.addEventListener('pageshow', event => { if (event.persisted) loadResults(); });
 document.querySelector('#award-admission').addEventListener('submit',async event=>{
  event.preventDefault();const button=event.currentTarget.querySelector('button');button.disabled=true;
  try {await request('/eligibility/'+document.querySelector('#admission-id').value,{method:'PUT',body:JSON.stringify({voter:document.querySelector('#admission-voter').checked,candidate:document.querySelector('#admission-candidate').checked})});await refresh();status.textContent=text('savedOk');}
  catch(error){status.textContent=error.message;} finally{button.disabled=false;}
 });refresh().catch(error=>{status.textContent=error.message;});
 loadResults();
})();
