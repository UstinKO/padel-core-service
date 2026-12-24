(() => {
    'use strict';
    const root = document.getElementById('finished-results-editor');
    if (!root) return;
    const text = window.finishedResultsText;
    const form = document.getElementById('finished-results-form');
    const list = document.getElementById('finished-results-matches');
    const status = document.getElementById('finished-results-status');
    const error = document.getElementById('finished-results-error');
    const reload = document.getElementById('finished-results-reload');
    const confirmation = document.getElementById('finished-results-confirm');
    let editor;
    let busy = false;
    let uncertain = false;
    const fields = new Map();

    function controls() {
        form.querySelectorAll('input,select,button').forEach(element => { element.disabled = busy || uncertain; });
        reload.disabled = busy;
        root.setAttribute('aria-busy', String(busy));
    }
    function showError(message) {
        error.textContent = message;
        error.hidden = false;
        error.focus();
    }
    function element(tag, content, className) {
        const node = document.createElement(tag);
        if (content !== undefined) node.textContent = content;
        if (className) node.className = className;
        return node;
    }
    function side(row, first, number) {
        const prefix = first ? 'first' : 'second';
        const block = element('div', undefined, 'finished-results-side');
        const nameLabel = element('label', text[first ? 'first' : 'second']);
        let team;
        if (editor.format === 'PLAYOFF') {
            team = element('select');
            team.required = true;
            team.append(new Option(text.select, ''));
            editor.teams.forEach(candidate => team.append(new Option(candidate.name, String(candidate.id))));
            team.value = row[`${prefix}TeamId`] == null ? '' : String(row[`${prefix}TeamId`]);
            team.setAttribute('aria-label', `${text.match} ${number}: ${text[first ? 'first' : 'second']}`);
            nameLabel.append(team);
        } else {
            nameLabel.append(element('p', row[`${prefix}Name`]));
        }
        const scoreLabel = element('label', text.score);
        const score = element('input');
        score.type = 'number'; score.min = '0'; score.max = editor.format === 'PLAYOFF' ? '7' : '1000'; score.step = '1';
        score.value = row[`${prefix}Score`] == null ? '' : String(row[`${prefix}Score`]);
        score.required = editor.format === 'PLAYOFF' || row[`${prefix}Score`] != null;
        score.setAttribute('aria-label', `${text.match} ${number}: ${text.score} — ${text[first ? 'first' : 'second']}`);
        scoreLabel.append(score);
        block.append(nameLabel, scoreLabel);
        return {block, team, score};
    }
    function render() {
        list.replaceChildren(); fields.clear(); confirmation.checked = false;
        const groups = new Map();
        editor.matches.forEach((row, index) => {
            const key = `${row.stage}:${row.round}`;
            if (!groups.has(key)) {
                const section = element('section', undefined, 'finished-results-stage');
                section.append(element('h2', text[row.stage] || `${text.round} ${row.round}`));
                groups.set(key, section); list.append(section);
            }
            const card = element('article', undefined, 'finished-results-match');
            card.append(element('h3', `${text.match} ${index + 1}`));
            const first = side(row, true, index + 1);
            const second = side(row, false, index + 1);
            card.append(first.block, second.block);
            groups.get(key).append(card);
            fields.set(row.id, {first, second});
        });
        document.getElementById('finished-results-format-note').textContent = editor.format === 'PLAYOFF'
            ? text.playoffNote : editor.format === 'KING' ? text.kingNote : text.scoreNote;
        form.hidden = false;
    }
    async function load(saved = false) {
        if (busy) return;
        busy = true; controls(); error.hidden = true;
        status.textContent = saved ? text.saved : text.loading;
        try {
            const response = await fetch(root.dataset.url, {headers: {Accept: 'application/json'}, cache: 'no-store'});
            const result = await response.json();
            if (!response.ok || !Array.isArray(result.matches)) throw new Error(result.message || text.loadError);
            editor = result; uncertain = false; render();
            status.textContent = saved ? text.saved : text.ready;
        } catch (failure) {
            showError(failure.message || text.loadError);
        } finally { busy = false; controls(); }
    }
    form.addEventListener('submit', async event => {
        event.preventDefault();
        if (busy || uncertain || !editor || !form.reportValidity()) return;
        const changes = editor.matches.map(row => {
            const field = fields.get(row.id);
            const number = input => input.value === '' ? null : Number(input.value);
            return {id: row.id, firstTeamId: field.first.team ? number(field.first.team) : (row.firstTeamId ?? null),
                secondTeamId: field.second.team ? number(field.second.team) : (row.secondTeamId ?? null),
                firstScore: number(field.first.score), secondScore: number(field.second.score)};
        });
        busy = true; controls(); error.hidden = true; status.textContent = text.saving;
        const headers = {'Content-Type': 'application/json', Accept: 'application/json'};
        const csrf = document.querySelector('meta[name="_csrf"]')?.content;
        const csrfHeader = document.querySelector('meta[name="_csrf_header"]')?.content;
        if (csrf && csrfHeader) headers[csrfHeader] = csrf;
        let saved = false;
        try {
            const response = await fetch(root.dataset.url, {method: 'POST', headers,
                body: JSON.stringify({expectedVersion: editor.version, confirmed: confirmation.checked, matches: changes})});
            let result;
            try { result = await response.json(); }
            catch { uncertain = true; throw new Error(text.uncertain); }
            if (!response.ok) { showError(result.message || text.loadError); status.textContent = ''; }
            else if (result.success !== true) { uncertain = true; showError(text.uncertain); }
            else { saved = true; status.textContent = text.saved; }
        } catch (failure) {
            uncertain = true; status.textContent = ''; showError(text.uncertain);
        } finally { busy = false; controls(); }
        if (saved) await load(true);
    });
    reload.addEventListener('click', () => load());
    load();
})();
