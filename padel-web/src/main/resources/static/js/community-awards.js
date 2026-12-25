(() => {
  'use strict';
  const base = '/api/players/me/awards';
  const text = key => document.querySelector(`[data-message="${key}"]`)?.textContent || '';
  const state = new Map();
  const candidateKey = candidate => candidate.guestCandidateKey ? 'guest:' + candidate.guestCandidateKey : String(candidate.id ?? candidate.candidateId);
  const status = document.querySelector('#voting-status');
  const login = document.querySelector('#voting-login');
  const account = document.querySelector('#award-account');
  const accountName = document.querySelector('#award-account-name');
  const accountLink = document.querySelector('#award-account-link');
  const accountLabel = document.querySelector('#award-account-label');
  const loginUrl = accountLink.getAttribute('href');
  let session = {authenticated:false};
  let votingAvailable = false;
  function showAccount(value) {
    session = value;
    account.setAttribute('aria-busy','false');
    accountName.textContent = value.authenticated ? value.fullName || text('signedIn') : '';
    accountName.hidden = !value.authenticated;
    accountLabel.textContent = text(value.authenticated ? 'cabinet' : 'signIn');
    accountLink.href = value.authenticated ? (value.userType === 'PLAYER' ? '/players/dashboard' : '/admin') : loginUrl;
    accountLink.hidden = false;
  }
  function signedIn(value, showLogin = !session.authenticated) {
    votingAvailable = value;
    login.hidden = !showLogin;
    document.querySelectorAll('[data-ballot]').forEach(box => {
      box.querySelector('[data-login]').hidden = !showLogin;
      box.querySelector('[data-search-box]').hidden = !value;
      if (!value) {
        box.querySelectorAll('input,button').forEach(control => { control.disabled = true; });
        box.querySelectorAll('input[type=radio]').forEach(control => { control.checked = false; });
        box.querySelector('[data-saved]').textContent = '';
      }
    });
    if (!value) {
      state.clear();
      document.querySelector('#award-idea button').disabled = true;
    }
  }
  function csrf() {
    const value = document.cookie.split('; ').find(c => c.startsWith('XSRF-TOKEN='));
    return value ? decodeURIComponent(value.substring(11)) : '';
  }
  async function request(path = '', options = {}) {
    const response = await fetch(base + path, {credentials:'same-origin',headers:{'Accept':'application/json','Content-Type':'application/json','X-XSRF-TOKEN':csrf()},...options});
    if (response.status === 401) {
      showAccount({authenticated:false}); signedIn(false);
      status.textContent = text('login'); throw new Error(text('login'));
    }
    if (response.status === 403) {
      signedIn(false,false);
      status.textContent = text('forbidden'); throw new Error(text('forbidden'));
    }
    if (!response.ok) {
      const problem = await response.json().catch(() => ({}));
      throw new Error(problem.detail || text('error'));
    }
    return response.json();
  }
  function choices(box, candidates, ballot, emptyMessage = text('none')) {
    const target = box.querySelector('[data-options]');
    target.setAttribute('role','radiogroup');
    target.replaceChildren();
    if (!candidates.length) { target.textContent = ballot.available ? emptyMessage : ''; return; }
    candidates.forEach(player => {
      const label = document.createElement('label');
      const radio = document.createElement('input');
      radio.type = 'radio'; radio.name = ballot.category; radio.value = candidateKey(player);
      radio.checked = ballot.selected === candidateKey(player); radio.disabled = !ballot.available;
      radio.addEventListener('change', () => { ballot.selected = candidateKey(player); box.querySelector('[data-save]').disabled = !ballot.available; });
      label.append(radio, document.createTextNode(player.name + (player.guestCandidateKey ? ' · ' + text('withoutProfile') : ''))); target.append(label);
    });
  }
  function saved(box, vote) { box.querySelector('[data-saved]').textContent = vote ? text('saved') + ' ' + vote.candidateName : ''; }
  function addSavedCandidate(box, ballot, vote) {
    const candidate = {id:vote.candidateId,name:vote.candidateName,guestCandidateKey:vote.guestCandidateKey};
    if (!ballot.suggestions.some(player => candidateKey(player) === candidateKey(candidate))) {
      ballot.suggestions.push(candidate);
    }
    box.querySelector('[data-search]').value = '';
    choices(box,ballot.suggestions,ballot,text('noSuggestions'));
  }
  async function init() {
    let accountResolved = false;
    signedIn(false,false);
    account.setAttribute('aria-busy','true');
    accountName.hidden = false;
    accountName.textContent = text('checking');
    accountLink.hidden = true;
    try {
      const response = await fetch('/api/auth/session', {credentials:'same-origin',cache:'no-store',headers:{Accept:'application/json'}});
      if (response.status === 401) {
        showAccount({authenticated:false}); signedIn(false); status.textContent = text('login'); return;
      }
      if (!response.ok) { throw new Error(text('sessionError')); }
      const current = await response.json();
      showAccount(current); accountResolved = true;
      if (!current.authenticated) { signedIn(false); status.textContent = text('login'); return; }
      if (current.userType !== 'PLAYER') { status.textContent = text('playerRequired'); return; }
      const data = await request(); signedIn(true);
      status.textContent = data.open ? '' : text('closed');
      document.querySelector('#award-idea button').disabled = false;
      data.ballots.forEach(ballot => {
        const box = document.querySelector(`[data-ballot="${ballot.category}"]`);
        const vote = data.votes.find(v => v.category === ballot.category);
        ballot.version = vote?.version || 0; ballot.selected = vote ? candidateKey(vote) : undefined;
        state.set(ballot.category, ballot); saved(box, vote);
        box.querySelector('[data-search]').disabled = !ballot.available;
        box.querySelector('[data-status]').textContent = ballot.available ? '' : text(data.open ? 'restricted' : 'closed');
        choices(box, ballot.suggestions, ballot, text('noSuggestions'));
        box.querySelector('[data-save]').disabled = !ballot.available || !ballot.selected;
      });
    } catch (error) {
      if (!accountResolved) {
        account.setAttribute('aria-busy','false');
        accountName.textContent = text('sessionError');
        accountLink.hidden = false;
      }
      status.textContent = accountResolved ? error.message : text('sessionError');
    }
  }
  document.querySelectorAll('[data-ballot]').forEach(box => {
    let timer, serial = 0;
    const category = box.dataset.ballot;
    box.querySelector('[data-search]').addEventListener('input', event => {
      clearTimeout(timer); const current = ++serial, q = event.target.value.trim();
      const ballot = state.get(category); if (!ballot) return;
      if (q.length < 2) { choices(box, ballot.suggestions, ballot, text('noSuggestions')); return; }
      timer = setTimeout(async () => {
        try { const players = await request(`/${category}/candidates?q=${encodeURIComponent(q)}`); if (current === serial) choices(box,players,ballot); }
        catch (error) { if(current === serial) box.querySelector('[data-status]').textContent = error.message; }
      },250);
    });
    box.querySelector('[data-save]').addEventListener('click', async event => {
      const ballot = state.get(category); if (!ballot?.selected) return;
      const button = event.currentTarget;
      button.disabled = true;
      try {
        const guest = ballot.selected.startsWith('guest:');
        const vote = await request('/'+category,{method:'PUT',body:JSON.stringify({
          candidateId:guest ? null : Number(ballot.selected),
          guestCandidateKey:guest ? ballot.selected.substring(6) : null,
          version:ballot.version
        })});
        ballot.version = vote.version; saved(box,vote);
        clearTimeout(timer); ++serial;
        addSavedCandidate(box,ballot,vote);
        box.querySelector('[data-status]').textContent = text('savedOk');
      } catch(error) { box.querySelector('[data-status]').textContent = error.message; }
      finally { button.disabled = !ballot.available || !state.has(category); }
    });
  });
  document.querySelector('#award-idea').addEventListener('submit', async event => {
    event.preventDefault(); const button = event.currentTarget.querySelector('button'); button.disabled = true;
    try { await request('/proposals',{method:'POST',body:JSON.stringify({text:document.querySelector('#award-idea-text').value})}); document.querySelector('[data-idea-status]').textContent = text('sent'); document.querySelector('#award-idea-text').value = ''; }
    catch(error) { document.querySelector('[data-idea-status]').textContent = error.message; }
    finally { button.disabled = !votingAvailable; }
  });
  window.addEventListener('pageshow', event => { if (event.persisted) { init(); } });
  init();
})();
