(() => {
    'use strict';
    const root = document.querySelector('[data-tg-admin]');
    if (!root) return;
    const dialog = root.querySelector('[data-tg-compose-dialog]');
    if (!dialog) return;
    const el = key => dialog.querySelector(`[data-confirmation-${key}]`);
    const strings = Object.fromEntries([...dialog.querySelectorAll('[data-key]')].map(node => [node.dataset.key, node.textContent]));
    const t = key => strings[key] || key;
    const base = '/api/admin/tournaments/' + encodeURIComponent(root.dataset.tournamentId) + '/telegram/confirmations/';
    let draft = null, busy = false, reviewing = false, generation = 0, uncertain = false;
    const edits = new Map(), originals = new Map();
    const setStatus = message => { el('status').textContent = message; };
    const valid = () => draft?.messages.length > 0 && draft.messages.every(message => {
        const value = edits.get(message.registrationId) || '';
        return value.trim() && value.length <= 4096;
    });
    const controls = () => {
        el('review').disabled = busy || uncertain || !valid();
        el('send').disabled = busy || uncertain || !valid() || !reviewing;
        el('refresh').disabled = busy;
        el('back').disabled = busy;
        el('close').disabled = busy;
        el('messages').querySelectorAll('textarea').forEach(field => { field.disabled = busy; });
        el('edit').hidden = reviewing;
        el('final').hidden = !reviewing;
    };
    async function request(action, body) {
        const response = await fetch(base + action, {
            method: 'POST', credentials: 'same-origin', redirect: 'manual', cache: 'no-store',
            headers: { Accept: 'application/json', 'Content-Type': 'application/json' },
            body: body ? JSON.stringify(body) : undefined
        });
        if (response.status === 401 || response.type === 'opaqueredirect') throw new Error('session');
        if (response.status === 409) throw new Error('stale');
        if (!response.ok) throw new Error('error');
        return response.json();
    }
    function renderEditors() {
        el('messages').replaceChildren();
        for (const message of draft.messages) {
            const label = document.createElement('label'); label.className = 'telegram-confirmation-message';
            const name = document.createElement('strong');
            name.textContent = message.playerName + ' · ' + t('language_' + message.language);
            const field = document.createElement('textarea'); field.rows = 6; field.maxLength = 4096;
            field.value = edits.get(message.registrationId); field.lang = message.language;
            field.dataset.registrationId = String(message.registrationId);
            const length = document.createElement('small');
            const update = () => { edits.set(message.registrationId, field.value); length.textContent = field.value.length + ' / 4096'; controls(); };
            field.addEventListener('input', update); update();
            label.append(name, field, length); el('messages').append(label);
        }
        el('counts').textContent = t('recipients') + ': ' + draft.messages.length + ' / ' + draft.total;
        el('empty').hidden = draft.messages.length > 0;
    }
    async function load() {
        const current = ++generation;
        busy = true; reviewing = false; uncertain = false; draft = null; controls(); setStatus(t('loading'));
        try {
            const result = await request('preview');
            if (generation !== current || !dialog.open) return;
            draft = result;
            for (const message of draft.messages) {
                if (originals.get(message.registrationId) !== message.text) edits.set(message.registrationId, message.text);
                originals.set(message.registrationId, message.text);
            }
            renderEditors(); setStatus('');
        } catch (error) {
            if (generation === current) setStatus(t(error.message));
        } finally {
            if (generation === current) { busy = false; controls(); }
        }
    }
    root.querySelector('[data-tg-request]').addEventListener('click', () => {
        if (dialog.open) return;
        dialog.showModal(); load();
    });
    root.addEventListener('telegram:state', controls);
    el('refresh').addEventListener('click', load);
    el('close').addEventListener('click', () => { if (!busy) dialog.close(); });
    dialog.addEventListener('cancel', event => { if (busy) event.preventDefault(); });
    dialog.addEventListener('close', () => { generation++; draft = null; uncertain = false; controls(); });
    el('review').addEventListener('click', () => {
        if (!valid() || busy || uncertain) return;
        el('final-messages').replaceChildren();
        for (const message of draft.messages) {
            const item = document.createElement('section');
            const heading = document.createElement('h4'); heading.textContent = message.playerName + ' · ' + t('language_' + message.language);
            const content = document.createElement('p'); content.className = 'telegram-approved-text';
            content.textContent = edits.get(message.registrationId); item.append(heading, content); el('final-messages').append(item);
        }
        reviewing = true; controls(); el('send').focus();
    });
    el('back').addEventListener('click', () => { reviewing = false; controls(); el('messages').querySelector('textarea')?.focus(); });
    el('send').addEventListener('click', async () => {
        if (!reviewing || busy || uncertain || !valid()) return;
        busy = true; controls(); setStatus(t('sending'));
        try {
            await request('send', { draftId: draft.draftId, confirmed: true,
                messages: draft.messages.map(message => ({ registrationId: message.registrationId, text: edits.get(message.registrationId) })) });
            draft = null; reviewing = false; edits.clear(); originals.clear();
            el('messages').replaceChildren(); el('counts').textContent = ''; setStatus(t('sent'));
            root.querySelector('[data-tg-refresh]').click();
        } catch (error) {
            uncertain = true;
            setStatus(t(error.message === 'stale' || error.message === 'session' ? error.message : 'uncertain'));
        } finally { busy = false; controls(); }
    });
})();
