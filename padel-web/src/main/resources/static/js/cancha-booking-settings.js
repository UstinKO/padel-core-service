(() => {
    'use strict';
    const root = document.querySelector('[data-booking-event]');
    if (!root) return;
    const el = key => root.querySelector(`[data-booking-${key}]`);
    const strings = Object.fromEntries([...root.querySelectorAll('[data-key]')].map(node => [node.dataset.key, node.textContent]));
    const t = key => strings[key] || key;
    const base = `/api/admin/tournaments/${encodeURIComponent(root.dataset.bookingEvent)}/booking-settings`;
    const language = document.documentElement.lang || 'es';
    const main = document.getElementById('tournamentForm');
    const scheduleFields = ['fechaInicio', 'horaInicio', 'timeZone', 'tipo', 'modalidad'];
    const initialSchedule = scheduleFields.map(key => document.getElementById(key)?.value);
    let loaded = null, busy = false, dirty = false, stale = false, uncertain = false, leaving = false;
    const scheduleChanged = () => scheduleFields.some((key, i) => document.getElementById(key)?.value !== initialSchedule[i]);
    const status = (value, error = false) => { el('status').textContent = value; el('status').dataset.error = String(error); };
    function controls() {
        const blocked = busy || !loaded || scheduleChanged();
        el('fields').disabled = blocked;
        el('preview').disabled = blocked || stale || uncertain;
        el('save').disabled = blocked || stale || uncertain;
        el('reload').disabled = busy;
        el('publish').disabled = blocked || dirty || stale || uncertain || !loaded.publishAvailable
            || loaded.input.revision <= loaded.publishedRevision;
        const absolute = el('mode').value === 'absolute';
        el('absolute').hidden = !absolute; el('relative').hidden = absolute;
        el('ends').required = absolute; el('ends').disabled = blocked || !absolute;
        el('hours').required = !absolute; el('hours').disabled = blocked || absolute;
    }
    function render(view) {
        loaded = view; dirty = false; stale = false; uncertain = false;
        const input = view.input;
        el('badge').textContent = t(view.publishedRevision > 0 && view.publishedRevision === input.revision ? 'published_badge' : 'draft');
        for (const [key, code] of [['three', 'THREE_HOURS'], ['five', 'FIVE_HOURS']]) {
            const row = input.tariffs.find(tariff => tariff.code === code);
            el(`${key}-active`).checked = row.active; el(`${key}-amount`).value = row.amount;
            el(`${key}-offer`).checked = input.offer.tariffCodes.includes(code);
        }
        el('enabled').checked = input.offer.enabled; el('percentage').value = input.offer.percentage;
        el('mode').value = input.offer.endsAtLocal ? 'absolute' : 'relative';
        el('hours').value = input.offer.hoursBefore ?? 48; el('ends').value = input.offer.endsAtLocal ?? '';
        el('telegram').checked = input.offer.channels.includes('TELEGRAM'); el('web').checked = input.offer.channels.includes('WEB');
        el('context').textContent = `${el('name').textContent || view.eventName} · ${new Intl.DateTimeFormat(language, { dateStyle: 'medium', timeStyle: 'short', timeZone: view.timeZone }).format(new Date(input.startsAt))} · ${view.timeZone}`;
        el('result').hidden = true;
    }
    function input() {
        return { revision: loaded.input.revision, startsAt: loaded.input.startsAt, timeZone: loaded.input.timeZone,
            tariffs: [['three', 'THREE_HOURS'], ['five', 'FIVE_HOURS']].map(([key, code]) => ({ code, amount: Number(el(`${key}-amount`).value), active: el(`${key}-active`).checked })),
            offer: { enabled: el('enabled').checked, percentage: Number(el('percentage').value),
                hoursBefore: el('mode').value === 'relative' ? Number(el('hours').value) : null,
                endsAtLocal: el('mode').value === 'absolute' ? el('ends').value : null,
                channels: ['TELEGRAM', 'WEB'].filter(code => el(code.toLowerCase()).checked),
                tariffCodes: [['three', 'THREE_HOURS'], ['five', 'FIVE_HOURS']].filter(([key]) => el(`${key}-offer`).checked).map(([, code]) => code) } };
    }
    async function request(method, suffix = '', body) {
        const response = await fetch(base + suffix, { method, credentials: 'same-origin', redirect: 'manual', cache: 'no-store',
            headers: { Accept: 'application/json', 'Content-Type': 'application/json' }, body: body ? JSON.stringify(body) : undefined });
        if (response.status === 401 || response.status === 403 || response.type === 'opaqueredirect') throw new Error('session');
        if (response.status === 409) { stale = true; throw new Error('stale'); }
        if (response.status === 422) throw new Error('invalid');
        if (!response.ok) throw new Error('error');
        return response.json();
    }
    async function load() {
        if (busy || dirty && !window.confirm(t('reload_confirm'))) return;
        busy = true; controls(); status(t('loading')); el('result').hidden = true;
        try { const view = await request('GET'); render(view); status(t(view.saved ? 'loaded' : 'preset')); }
        catch (error) { loaded = null; status(t(error.message === 'session' ? 'session' : 'error'), true); }
        finally { busy = false; controls(); if (scheduleChanged()) status(t('schedule'), true); }
    }
    function showPrices(view) {
        el('prices').replaceChildren();
        const money = value => new Intl.NumberFormat(language, { style: 'currency', currency: 'ARS', maximumFractionDigits: 2 }).format(value);
        for (const tariff of view.input.tariffs) {
            const card = document.createElement('section'); card.className = 'booking-settings-price';
            const heading = document.createElement('h4'); heading.textContent = t(tariff.code === 'THREE_HOURS' ? 'three' : 'five'); card.append(heading);
            const telegram = view.prices.find(price => price.tariffCode === tariff.code);
            const web = view.webPrices.find(price => price.tariffCode === tariff.code);
            for (const [label, value] of [['standard', money(tariff.amount)], ['telegram_price', telegram ? money(telegram.finalAmount) : t('inactive')], ['web_price', web ? money(web.finalAmount) : t('inactive')]]) {
                const row = document.createElement('p'), name = document.createElement('span'), amount = document.createElement('strong');
                name.textContent = t(label); amount.textContent = value; row.append(name, amount); card.append(row);
            }
            el('prices').append(card);
        }
        el('deadline').textContent = `${t('deadline')}: ${new Intl.DateTimeFormat(language, { dateStyle: 'medium', timeStyle: 'short', timeZone: view.timeZone }).format(new Date(view.deadline))} · ${view.timeZone}`;
        el('result').hidden = false;
    }
    async function submit(save) {
        if (busy || !loaded || stale || uncertain || scheduleChanged() || !el('form').reportValidity()) return;
        const value = input(); busy = true; controls(); status(t('loading')); el('result').hidden = true;
        try {
            const view = await request(save ? 'PUT' : 'POST', save ? '' : '/preview', value);
            if (save) render(view);
            showPrices(view); status(t(save ? 'saved' : !dirty && loaded.saved ? 'calculated_saved' : 'calculated'));
        } catch (error) {
            if (save && !['session', 'stale', 'invalid'].includes(error.message)) uncertain = true;
            status(t(uncertain ? 'uncertain' : error.message in strings ? error.message : 'error'), true);
        } finally { busy = false; controls(); }
    }
    async function publish() {
        if (el('publish').disabled || !window.confirm(publicationSummary())) return;
        busy = true; controls(); status(t('loading'));
        try {
            const value = loaded.input;
            const view = await request('POST', '/publish', {
                revision: value.revision, startsAt: value.startsAt, timeZone: value.timeZone
            });
            render(view); status(t('published'));
        } catch (error) {
            if (!['session', 'stale', 'invalid'].includes(error.message)) uncertain = true;
            status(t(uncertain ? 'uncertain' : error.message in strings ? error.message : 'error'), true);
        } finally { busy = false; controls(); }
    }
    function publicationSummary() {
        const offer = loaded.input.offer;
        const money = amount => new Intl.NumberFormat(language, {style: 'currency', currency: 'ARS', maximumFractionDigits: 2}).format(amount);
        const tariffs = loaded.input.tariffs.filter(row => row.active).map(row =>
            `${t(row.code === 'THREE_HOURS' ? 'three' : 'five')}: ${money(row.amount)}`);
        const lines = [t('publish_confirm'), '', ...tariffs];
        if (offer.enabled) {
            const percentage = new Intl.NumberFormat(language, {maximumFractionDigits: 2}).format(offer.percentage);
            const deadline = new Intl.DateTimeFormat(language, {dateStyle: 'medium', timeStyle: 'short', timeZone: loaded.timeZone}).format(new Date(loaded.deadline));
            lines.push(`${t('offer_percentage')}: ${percentage}%`, `${t('deadline')}: ${deadline} · ${loaded.timeZone}`,
                `${t('offer_channels')}: ${offer.channels.map(code => t(code === 'WEB' ? 'web_channel' : 'telegram_channel')).join(', ')}`,
                `${t('offer_tariffs')}: ${offer.tariffCodes.map(code => t(code === 'THREE_HOURS' ? 'three' : 'five')).join(', ')}`,
                t('inclusive_deadline'));
        } else lines.push(t('no_discount'));
        return lines.join('\n');
    }
    el('publish').addEventListener('click', publish);
    el('form').addEventListener('submit', event => { event.preventDefault(); submit(true); });
    el('preview').addEventListener('click', () => submit(false));
    el('reload').addEventListener('click', load);
    el('form').addEventListener('input', () => { dirty = true; el('result').hidden = true; status(t('dirty')); controls(); });
    el('form').addEventListener('change', controls);
    function mainChanged() {
        controls(); el('result').hidden = true;
        if (scheduleChanged()) status(t('schedule'), true);
        else status(t(dirty ? 'dirty' : loaded?.saved ? 'loaded' : 'preset'));
    }
    main?.addEventListener('input', mainChanged);
    main?.addEventListener('change', mainChanged);
    main?.addEventListener('submit', event => { if (dirty && !window.confirm(t('leave_confirm'))) event.preventDefault(); else leaving = true; });
    window.addEventListener('beforeunload', event => { if (dirty && !leaving) { event.preventDefault(); event.returnValue = ''; } });
    load();
})();
