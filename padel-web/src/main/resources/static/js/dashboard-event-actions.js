(() => {
    'use strict';
    const text = (key, ...args) => t('dashboard.actions.' + key, ...args);
    function node(tag, content, className) {
        const element = document.createElement(tag);
        if (content) element.textContent = content;
        if (className) element.className = className;
        return element;
    }
    function button(label, action, callback) {
        const control = node('button', label, 'btn btn-outline btn-small');
        control.type = 'button';
        control.dataset.eventAction = action;
        control.addEventListener('click', callback);
        return control;
    }
    function checkbox(label, help, action, checked, callback) {
        const wrapper = node('label', '', 'dashboard-event-switch');
        const control = node('input');
        control.type = 'checkbox';
        control.checked = checked;
        control.dataset.eventAction = action;
        control.addEventListener('change', callback);
        const caption = node('span', label);
        if (help) caption.append(node('small', help));
        wrapper.append(control, caption);
        return wrapper;
    }
    async function read(path, options = {}) {
        const response = await fetch(path, {
            ...options, redirect: 'manual', cache: 'no-store',
            signal: AbortSignal.timeout(12000),
            headers: { Accept: 'application/json', ...options.headers }
        });
        if (response.status === 401 || response.type === 'opaqueredirect') throw new Error('session');
        if (!response.ok) throw new Error('request');
        return response.status === 204 ? null : response.json();
    }
    const send = (path, body, method = 'POST') => read(path, {
        method, headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body)
    });
    function confirmAction(title, help) {
        return new Promise(resolve => {
            const dialog = node('dialog', '', 'participation-dialog dashboard-action-dialog');
            const heading = node('h3', title);
            heading.id = 'dashboardActionTitle';
            dialog.setAttribute('aria-labelledby', heading.id);
            const back = button(text('back'), 'back', () => dialog.close('back'));
            back.autofocus = true;
            dialog.append(heading, node('p', help), back,
                button(text('apply'), 'apply', () => dialog.close('apply')));
            document.body.append(dialog);
            dialog.addEventListener('close', () => {
                const accepted = dialog.returnValue === 'apply';
                dialog.remove();
                resolve(accepted);
            }, { once: true });
            dialog.showModal();
        });
    }
    function tournament(entry, original) {
        const event = entry.event;
        const parts = new Intl.DateTimeFormat('en-CA', {
            timeZone: 'America/Argentina/Buenos_Aires', year: 'numeric', month: '2-digit',
            day: '2-digit', hour: '2-digit', minute: '2-digit', hourCycle: 'h23'
        }).formatToParts(new Date(event.startsAt));
        const date = Object.fromEntries(parts.map(part => [part.type, part.value]));
        return { ...original, id: event.id, nombre: event.name, tipo: event.type,
            modalidad: event.modality, generoFormato: event.gender, categoriaNivel: event.level,
            clubNombre: event.clubName, estado: event.status,
            fechaInicio: [Number(date.year), Number(date.month), Number(date.day)],
            horaInicio: [Number(date.hour), Number(date.minute)], dashboardEntry: entry, dashboardSummaryOnly: !original };
    }
    const needsAnswer = entry => entry.participation.some(request => request.availableActions.includes('CONFIRM'));

    window.DashboardEventActions = {
        create(onChange) {
            const panel = document.getElementById('dashboardEventActions');
            if (!panel) return null;
            const feedback = panel.querySelector('[data-event-feedback]');
            const attention = panel.querySelector('[data-event-attention]');
            const retry = panel.querySelector('[data-event-retry]');
            const login = panel.querySelector('[data-event-login]');
            let overview = null, busy = false, loading = false, unavailable = false;
            let notice = '';
            const registrations = new Map();
            const expanded = new Set();
            function inform(key) {
                feedback.textContent = key ? text(key) : '';
                login.hidden = key !== 'session';
                retry.hidden = !['error', 'uncertain'].includes(key);
            }
            function updateAttention() {
                const count = overview?.upcoming.filter(needsAnswer).length || 0;
                attention.hidden = count === 0;
                attention.textContent = text('attention', count);
            }
            async function load(force = false) {
                if (loading) {
                    await loading;
                    if (force) return load(true);
                    return;
                }
                if (busy && !force) return;
                retry.disabled = true;
                loading = (async () => {
                    try {
                        const next = await read('/api/players/me/events');
                        const changed = unavailable || JSON.stringify(next) !== JSON.stringify(overview);
                        overview = next;
                        const active = new Set(next.upcoming.map(entry => entry.registrationId));
                        for (const id of expanded) if (!active.has(id)) expanded.delete(id);
                        unavailable = false;
                        inform(notice);
                        updateAttention();
                        if (changed || force) onChange();
                    } catch (error) {
                        unavailable = true;
                        inform(error.message === 'session' ? 'session' : 'error');
                        onChange();
                    } finally {
                        loading = false;
                        retry.disabled = false;
                    }
                })();
                return loading;
            }
            async function mutate(entry, action, operation) {
                if (busy || unavailable) return;
                busy = true;
                notice = '';
                document.querySelectorAll('#dashboardTorneosGrid button, #dashboardTorneosGrid input')
                    .forEach(control => { control.disabled = true; });
                try {
                    await operation();
                } catch (error) {
                    notice = error.message === 'session' ? 'session' : 'uncertain';
                } finally {
                    await load(true);
                    busy = false;
                    onChange();
                    restoreFocus(entry, action);
                }
            }
            function restoreFocus(entry, action) {
                const card = document.querySelector('#dashboardTorneosGrid [data-registration-id="' + entry.registrationId + '"]');
                let target = card?.querySelector('[data-event-action="' + action + '"]');
                const details = target?.closest('details');
                if (details && !details.open) target = details.querySelector('summary');
                if (!target || target.disabled) target = card?.querySelector('summary, .torneo-footer a');
                (target || document.querySelector('.dashboard-tabs .tab-btn.active'))?.focus({ preventScroll: true });
            }
            function management(entry) {
                const details = node('details', '', 'dashboard-event-management');
                const summary = node('summary', text('manage'));
                summary.dataset.eventAction = 'MANAGE';
                const content = node('div', '', 'dashboard-event-management-content');
                details.append(summary, content);
                details.open = expanded.has(entry.registrationId);
                details.addEventListener('toggle', () => {
                    if (details.open) expanded.add(entry.registrationId);
                    else expanded.delete(entry.registrationId);
                });
                return { details, content };
            }
            function participation(entry, controls, content) {
                for (const request of entry.participation) {
                    const pending = request.availableActions.includes('CONFIRM');
                    const section = node('section', '', pending ? 'dashboard-participation' : 'dashboard-participation-status');
                    section.append(node('p', request.playerName + ' · ' + text('participation.' + request.status)));
                    if (request.delegated) section.append(node('small', text('delegated')));
                    const actions = node('div', '', 'dashboard-participation-actions');
                    for (const decision of request.availableActions) {
                        const key = decision === 'CONFIRM' ? 'confirm' : 'decline';
                        const label = request.delegated ? key + 'Guest' : pending ? key : 'declineOwn';
                        const control = button(text(label, request.playerName), request.requestId + '-' + key,
                            () => mutate(entry, request.requestId + '-' + key, async () => {
                                if (decision === 'DECLINE' && !await confirmAction(
                                    text(request.delegated ? 'declineGuest' : 'declineOwn', request.playerName),
                                    text(request.delegated ? 'declineGuestPrompt' : 'declinePrompt', request.playerName))) return;
                                await send('/api/players/me/participation/' + encodeURIComponent(request.requestId), { decision });
                            }));
                        if (decision === 'CONFIRM') control.classList.replace('btn-outline', 'btn-primary');
                        else control.classList.add(pending ? 'dashboard-participation-decline' : 'dashboard-event-destructive');
                        (pending ? actions : content).append(control);
                    }
                    if (pending) section.append(actions);
                    if (pending || request.status !== 'NOT_REQUIRED') controls.append(section);
                }
            }
            function actions(entry, controls, footer) {
                const { details, content } = management(entry);
                participation(entry, controls, content);
                const add = (action, label, operation) => {
                    if (!entry.availableActions.includes(action)) return;
                    const control = button(text(label), action, () => mutate(entry, action, operation));
                    control.classList.add('dashboard-event-destructive');
                    content.append(control);
                };
                const toggle = (action, label, help, checked, operation) => {
                    if (entry.availableActions.includes(action)) content.append(checkbox(text(label), help && text(help), action,
                        checked, () => mutate(entry, action, operation)));
                };
                toggle('CHANGE_CONTACT_VISIBILITY', 'shareContacts', 'shareContactsHelp', entry.shareContacts,
                    () => send('/api/players/me/events/' + entry.registrationId + '/contact-visibility', {
                        version: entry.version, shareContacts: !entry.shareContacts
                    }, 'PUT'));
                toggle('SEARCH_REPLACEMENT', 'searchReplacement', '', entry.replacementSearch,
                    () => send('/api/players/me/tournaments/' + entry.event.id + '/replacement-search', {
                        enabled: !entry.replacementSearch
                    }, 'PUT'));
                const terms = footer.querySelector('[data-event-terms]');
                if (terms) content.append(terms);
                const partner = footer.querySelector('[data-event-partner]');
                if (partner) {
                    partner.dataset.eventAction = 'PARTNER';
                    (entry.replacementNeeded || !entry.partnerName ? controls : content).append(partner);
                }
                const canDeclineOwn = entry.participation.some(request => !request.delegated && request.availableActions.includes('DECLINE'));
                if (!canDeclineOwn) add('WITHDRAW', entry.mode === 'PAIR' ? 'withdraw' : 'withdrawIndividual', async () => {
                    if (entry.mode === 'PAIR') return window.PairTerms.withdraw(entry.event.id, true);
                    if (await confirmAction(text('withdrawIndividual'), text('withdrawPrompt')))
                        await send('/api/players/me/events/' + entry.registrationId + '/withdraw', { version: entry.version });
                });
                add('CANCEL_PAIR', 'cancelPair', () => window.PairTerms.cancel(entry.event.id, true));
                if (content.childElementCount) footer.after(details);
            }
            function decorate(card, item, history) {
                const entry = item.dashboardEntry;
                if (!entry) {
                    if (unavailable && card.classList.contains('my-tournament')) {
                        card.querySelectorAll('button').forEach(control => { control.disabled = true; });
                        const badge = card.querySelector('.my-tournament-badge');
                        if (badge) badge.textContent = text('error');
                    }
                    return;
                }
                card.dataset.registrationId = entry.registrationId;
                card.classList.add('dashboard-event-card');
                card.classList.toggle('dashboard-pair-card', entry.mode === 'PAIR' && item.tipo === 'AMERICANO_TEAMS');
                card.setAttribute('aria-label', entry.event.name);
                card.classList.toggle('needs-participation', !history && needsAnswer(entry));
                card.classList.toggle('my-tournament', !history);
                const body = card.querySelector('.torneo-card-body');
                const footer = card.querySelector('.torneo-footer');
                if (entry.event.name !== body.querySelector('.torneo-title').textContent) {
                    body.querySelector('.torneo-title').after(node('p', entry.event.name, 'dashboard-event-name'));
                }
                card.querySelector('.my-tournament-badge')?.remove();
                card.querySelector('.btn-register')?.remove();
                card.querySelector('.btn-cancel')?.remove();
                const modality = body.querySelector('.tournament-modalidad');
                modality.classList.add('dashboard-event-modality');
                const status = !history && needsAnswer(entry) ? 'needsAnswer'
                    : !history && entry.replacementNeeded && entry.registrationStatus === 'CONFIRMED' ? 'replacementNeeded'
                    : 'registration.' + entry.registrationStatus;
                const state = node('p', text(status), 'dashboard-registration-status');
                state.dataset.registrationStatus = entry.registrationStatus;
                if (entry.registrationStatus.startsWith('SOLO_')) state.textContent = text('registration.WAITLIST') + ' · ' + state.textContent;
                if (item.dashboardSummaryOnly) Array.from(body.querySelectorAll('.torneo-info-item')).slice(2).forEach(row => row.remove());
                if (entry.registrationStatus === 'WAITLIST' || entry.registrationStatus.startsWith('SOLO_')) state.classList.add('in-reserve');
                modality.after(state);
                const facts = node('div', '', 'dashboard-registration-facts');
                const fact = (label, value) => facts.append(node('p', text(label) + ': ' + value));
                if (entry.partnerName) fact('partner', entry.partnerName);
                if (entry.queuePosition != null) fact('queue', entry.queuePosition);
                if (entry.paymentStatus) fact('payment', text('payments.' + entry.paymentStatus));
                if (!history && entry.replacementNeeded) facts.append(node('p', text(entry.registrationStatus === 'CONFIRMED'
                    ? 'placeRetained' : 'replacementNeeded')));
                if (facts.childElementCount) body.querySelector('.torneo-info').after(facts);
                const controls = node('div', '', 'dashboard-inline-actions');
                if (!history) actions(entry, controls, footer);
                for (const cancellation of entry.cancellations) {
                    const reason = node('p', text('initiator.' + cancellation.initiator) + ' · ' + text('reason.' + cancellation.reasonCode));
                    if (cancellation.organizerComment) reason.append(node('span', ' · ' + cancellation.organizerComment));
                    controls.append(reason);
                }
                if (controls.childElementCount) footer.before(controls);
                if (busy || unavailable) card.querySelectorAll('button, input').forEach(control => { control.disabled = true; });
            }
            retry.textContent = text('retry');
            retry.addEventListener('click', () => { notice = ''; load(); });
            attention.addEventListener('click', () => {
                window.switchTab('mis');
                document.querySelector('.needs-participation')?.scrollIntoView({ block: 'center', behavior: 'instant' });
                document.querySelector('.needs-participation [data-event-action]')?.focus({ preventScroll: true });
            });
            window.addEventListener('focus', () => { if (!document.querySelector('dialog[open]')) load(); });
            document.addEventListener('visibilitychange', () => { if (!document.hidden && !document.querySelector('dialog[open]')) load(); });
            return {
                load, decorate,
                get ready() { return overview !== null; },
                ids: () => overview?.upcoming.map(entry => entry.event.id) || [],
                registration(item) {
                    const signature = JSON.stringify(item.dashboardEntry);
                    return () => {
                        const cached = registrations.get(item.id);
                        if (cached?.signature === signature && Date.now() - cached.at < 30000) return cached.promise;
                        const promise = read('/players/tournaments/' + item.id + '/my-registration');
                        registrations.set(item.id, { signature, at: Date.now(), promise });
                        promise.catch(() => {
                            if (registrations.get(item.id)?.promise === promise) registrations.delete(item.id);
                        });
                        return promise;
                    };
                },
                list(tab, active, historical) {
                    const originals = new Map([...historical, ...active].map(item => [item.id, item]));
                    const rows = tab === 'historial' ? overview.history : overview.upcoming;
                    if (tab === 'todos') return active.filter(item => !overview.upcoming.some(entry => entry.event.id === item.id));
                    const entries = rows.map(entry => tournament(entry, originals.get(entry.event.id)));
                    if (tab === 'historial') {
                        const seen = new Set(rows.map(entry => entry.event.id));
                        entries.push(...historical.filter(item => !seen.has(item.id)));
                    } else entries.sort((a, b) => Number(needsAnswer(b.dashboardEntry)) - Number(needsAnswer(a.dashboardEntry)));
                    return entries;
                }
            };
        }
    };
})();
