(() => {
    'use strict';
    const app = document.querySelector('#asado-app');
    if (!app) return;
    const words = new Map([...document.querySelectorAll('#asado-texts [data-key]')].map(e => [e.dataset.key, e.textContent]));
    const text = key => words.get(key) || key;
    const admin = app.dataset.mode === 'admin';
    const locale = document.documentElement.lang || 'es';
    const money = value => new Intl.NumberFormat(locale, { style: 'currency', currency: 'ARS', maximumFractionDigits: 2 }).format(Number(value));
    const feedback = document.querySelector('#asado-feedback');
    const form = document.querySelector('#asado-form');
    let current = null;
    let settings = null;
    let busy = true;

    function node(tag, content, className) {
        const e = document.createElement(tag);
        if (content !== undefined) e.textContent = content;
        if (className) e.className = className;
        return e;
    }

    function message(content, error = false, success = false) {
        feedback.textContent = content;
        feedback.dataset.error = String(error);
        feedback.dataset.success = String(success);
        if (error) feedback.focus();
    }

    async function api(path, method = 'GET', body) {
        const response = await fetch(path + '?lang=' + encodeURIComponent(locale), {
            method, credentials: 'same-origin', cache: 'no-store', redirect: 'manual',
            signal: AbortSignal.timeout(15000),
            headers: { Accept: 'application/json', ...(body ? { 'Content-Type': 'application/json' } : {}) },
            ...(body ? { body: JSON.stringify(body) } : {})
        });
        if (response.status === 401 || response.type === 'opaqueredirect') {
            document.querySelector('#asado-login').hidden = false;
            throw Object.assign(new Error(text('session')), { status: 401 });
        }
        const json = await response.json();
        if (!response.ok) throw Object.assign(new Error(json.detail || text('failed')), { status: response.status });
        return json;
    }

    function availability() {
        if (admin) {
            app.querySelectorAll('button').forEach(b => { b.disabled = busy; });
        } else {
            document.querySelector('#asado-fields').disabled = busy || !settings?.registrationOpen;
            document.querySelector('#asado-cancel').disabled = busy;
        }
    }

    function portionCounts() {
        return {
            small: Number(document.querySelector('#asado-small').value),
            standard: Number(document.querySelector('#asado-standard').value)
        };
    }

    function updatePrice() {
        const { small, standard } = portionCounts();
        const valid = Number.isInteger(small) && Number.isInteger(standard) && small >= 0 && standard >= 0
            && small + standard > 0 && small + standard <= 2147483647;
        document.querySelector('#asado-small').setCustomValidity(valid ? '' : text('portions.required'));
        const total = settings ? small * Number(current?.unitPrice ?? settings.unitPrice)
            + standard * Number(current?.standardUnitPrice ?? settings.standardUnitPrice) : NaN;
        document.querySelector('#asado-total').textContent = valid && Number.isFinite(total) ? money(total) : '—';
    }

    function ownOverview(data) {
        if (!(Number(data.settings.standardUnitPrice) > 0) || !(Number(data.settings.unitPrice) > 0)) {
            throw new Error(text('failed'));
        }
        settings = data.settings;
        current = data.signup;
        document.querySelector('#asado-telegram').value = current?.telegram || app.dataset.profileTelegram || '';
        document.querySelector('#asado-small').value = current?.smallPortions ?? current?.people ?? 1;
        document.querySelector('#asado-standard').value = current?.standardPortions ?? 0;
        document.querySelector('#asado-small-price').textContent = money(current?.unitPrice ?? settings.unitPrice);
        document.querySelector('#asado-standard-price').textContent = money(current?.standardUnitPrice ?? settings.standardUnitPrice);
        document.querySelector('#asado-method').value = current?.paymentMethod || '';
        document.querySelector('#asado-save').textContent = text(current?.active ? 'update' : 'signup');
        document.querySelector('#asado-cancel').hidden = !current?.active;
        document.querySelector('#asado-closed').hidden = settings.registrationOpen;
        const summary = document.querySelector('#asado-current');
        summary.replaceChildren(); summary.hidden = !current;
        if (current) {
            summary.append(node('strong', text(current.active ? 'active' : 'cancelled')));
            summary.append(node('p', text('portions.small') + ': ' + (current.smallPortions ?? current.people)
                + ' · ' + text('portions.standard') + ': ' + (current.standardPortions ?? 0) + ' · ' + current.telegram));
            for (const key of ['total', 'received', 'outstanding', 'overpaid']) {
                summary.append(node('p', text(key) + ': ' + money(key === 'received' ? current.amountPaid : current[key])));
            }
        }
        updatePrice();
    }

    function register(data) {
        const totals = document.querySelector('#asado-totals');
        totals.replaceChildren();
        for (const [key, value] of [['portions.small', data.totals.smallPortions], ['portions.standard', data.totals.standardPortions],
            ['weight', (data.totals.meatGrams / 1000).toLocaleString(locale)], ['total', money(data.totals.total)],
            ['received', money(data.totals.received)], ['outstanding', money(data.totals.outstanding)], ['overpaid', money(data.totals.overpaid)]]) {
            const metric = node('div', undefined, 'asado-metric');
            metric.append(node('span', text(key)), node('b', value)); totals.append(metric);
        }
        const body = document.querySelector('#asado-register'); body.replaceChildren();
        if (!data.signups.length) {
            const row = node('tr'); const cell = node('td', text('admin.empty')); cell.colSpan = 10; row.append(cell); body.append(row);
        }
        for (const signup of data.signups) {
            const row = node('tr', undefined, signup.active ? '' : 'asado-cancelled');
            const name = node('td', signup.name); name.append(node('small', text(signup.active ? 'admin.active' : 'cancelled'))); row.append(name);
            const contact = node('td'); const link = node('a', signup.telegram);
            link.href = signup.telegramUrl; link.target = '_blank'; link.rel = 'noopener noreferrer'; contact.append(link); row.append(contact);
            for (const value of [signup.smallPortions ?? signup.people, signup.standardPortions ?? 0, text(signup.paymentMethod === 'TRANSFER' ? 'method.transfer' : 'method.onsite'),
                money(signup.total), money(signup.amountPaid), money(signup.outstanding), money(signup.overpaid)]) row.append(node('td', value));
            const cell = node('td'); const payment = node('form');
            const label = node('label', text('received') + ' · ' + signup.name, 'sr-only');
            const input = node('input'); input.id = 'asado-payment-' + signup.playerId;
            input.type = 'number'; input.min = '0'; input.step = '0.01'; input.required = true;
            input.value = signup.amountPaid; input.inputMode = 'decimal'; label.htmlFor = input.id;
            const save = node('button', text('admin.save')); save.type = 'submit';
            payment.append(label, input, save); cell.append(payment); row.append(cell); body.append(row);
            payment.addEventListener('submit', async event => {
                event.preventDefault(); if (busy || !payment.reportValidity()) return;
                await mutate(() => api('/api/admin/community/asado/' + signup.playerId + '/payment', 'PUT',
                    { amount: input.value, version: signup.version }));
            });
        }
    }

    async function load() {
        if (admin) register(await api('/api/admin/community/asado'));
        else ownOverview(await api('/api/players/me/asado'));
    }

    async function mutate(action) {
        busy = true; availability();
        try {
            await action();
            await load();
            message(text('saved'), false, true);
        } catch (error) {
            if (error.status === 409) {
                try { await load(); } catch (reloadError) { message(reloadError.status ? reloadError.message : text('failed'), true); return; }
            }
            message(error.status ? error.message : text('failed'), true);
        } finally { busy = false; availability(); }
    }

    if (form) {
        for (const id of ['#asado-small', '#asado-standard']) {
            document.querySelector(id).addEventListener('input', updatePrice);
        }
        form.addEventListener('submit', event => {
            event.preventDefault(); updatePrice(); if (busy || !form.reportValidity()) return;
            void mutate(() => api('/api/players/me/asado', 'PUT', {
                telegram: document.querySelector('#asado-telegram').value.trim(),
                smallPortions: portionCounts().small,
                standardPortions: portionCounts().standard,
                paymentMethod: document.querySelector('#asado-method').value,
                version: current?.version || 0
            }));
        });
        document.querySelector('#asado-cancel').addEventListener('click', () => {
            if (!busy && current?.active && window.confirm(text('cancel.confirm')))
                void mutate(() => api('/api/players/me/asado/cancel', 'POST', { version: current.version }));
        });
    }
    load().then(() => message('')).catch(error => message(error.status ? error.message : text('failed'), true))
        .finally(() => { busy = false; availability(); });
})();
