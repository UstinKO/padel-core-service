(() => {
 'use strict';
 const base='/api/admin/community/awards';
 const text=k=>document.querySelector(`[data-message="${k}"]`).textContent;
 const status=document.querySelector('#admin-status');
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
 document.querySelector('#award-admission').addEventListener('submit',async event=>{
  event.preventDefault();const button=event.currentTarget.querySelector('button');button.disabled=true;
  try {await request('/eligibility/'+document.querySelector('#admission-id').value,{method:'PUT',body:JSON.stringify({voter:document.querySelector('#admission-voter').checked,candidate:document.querySelector('#admission-candidate').checked})});await refresh();status.textContent=text('savedOk');}
  catch(error){status.textContent=error.message;} finally{button.disabled=false;}
 });refresh().catch(error=>{status.textContent=error.message;});
})();
