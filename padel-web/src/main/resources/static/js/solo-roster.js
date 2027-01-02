/* Управление составом на обычной странице оплат. */
(function () {
    'use strict';
    const host = document.getElementById('solo-roster');
    if (!host) return;
    const m = window.soloRosterMessages;
    const base = '/admin/tournaments/' + host.dataset.eventId + '/participants';
    const get = id => document.getElementById('solo-' + id);
    const dialog = get('dialog');
    const paymentForm = document.getElementById('paymentForm');
    let board = {singles: [], cancelled: [], history: []};
    let action, source, selected, preview, command, busy = false, dirty = false, searchTimer, searchVersion = 0, trigger, submitted = false;
    const mode = get('mode');
    const disclosureKey = 'solo-roster-expanded:' + host.dataset.eventId;
    try { host.open = sessionStorage.getItem(disclosureKey) === 'true'; }
    catch { /* Без хранилища блок по умолчанию остаётся свёрнутым. */ }
    host.addEventListener('toggle', () => {
        try { sessionStorage.setItem(disclosureKey, String(host.open)); }
        catch { /* Недоступное хранилище не мешает обычному сворачиванию. */ }
    });
    const say = (id, value) => { get(id).textContent = value || ''; };
    const node = (tag, text, cls) => {
        const element = document.createElement(tag);
        if (text !== undefined) element.textContent = text;
        if (cls) element.className = cls;
        return element;
    };
    const button = (text, run, cls = 'btn btn-outline') => {
        const element = node('button', text, cls); element.type = 'button'; element.addEventListener('click', run); return element;
    };
    function status(value) {
        return ({CONFIRMED:m.main, WAITLIST:m.reserve, SOLO_SEARCH:m.looking, SOLO_ADD_LATER:m.later,
            CANCELLED:m.cancelled, NEW:m.newPlayer, PAIR_REGISTERED:m.main, PARTNER_INVITED:m.invited})[value] || value;
    }
    function money(payment) {
        return [payment.amount, payment.currency || 'ARS', m['payment_' + payment.status] || payment.status,
            m['method_' + payment.method] || payment.method, payment.transactionId, payment.notes].filter(Boolean).join(' · ');
    }
    function preference(row) {
        return window.PadelPlayingSide?.format(row.level, row.playingSide, true)
            || (row.level && row.level !== 'SIN_ESPECIFICAR' ? row.level : m.unknown);
    }
    function playerLabel(row) {
        return [row.name, preference(row)].filter(Boolean).join(' · ');
    }
    function person(row, actions) {
        const card = node('article', undefined, 'solo-person');
        card.append(node('h3', row.name));
        card.append(node('span', status(row.status), 'solo-tag'));
        if (row.status.startsWith('SOLO_') || row.status === 'NEW') card.append(node('span', m.unplaced, 'solo-tag'));
        card.append(node('p', preference(row) + ' · ' + (row.attended ? m.present : m.absent)));
        if (!row.payments.length) card.append(node('p', m.unpaid));
        row.payments.forEach(payment => card.append(node('p', money(payment))));
        if (actions) {
            const bar = node('div', undefined, 'solo-actions');
            const actionsWithHelp = [
                [button(m.partner, event => open('PAIR', row, 'search', event.currentTarget)), 'solo-partner'],
                [button(m.merge, event => open('PAIR', row, 'single', event.currentTarget)), 'solo-pair'],
                [button(m.remove, event => open('REMOVE', row, 'search', event.currentTarget)), 'solo-remove']
            ];
            actionsWithHelp.forEach(([actionButton, topic]) => {
                const group = node('span', undefined, 'solo-action-help');
                group.append(actionButton);
                const help = document.querySelector('#solo-action-help-copies [data-help-copy="' + topic + '"] button');
                if (help) group.append(help.cloneNode(true));
                bar.append(group);
            });
            bar.append(button(m.payment, () => focusPayment(row.registrationId)));
            card.append(bar);
        }
        return card;
    }
    function focusPayment(id) {
        const row = document.querySelector('#paymentForm tr[data-registration-id="' + Number(id) + '"]');
        if (!row) return;
        row.scrollIntoView({block:'center',behavior:'smooth'});
        row.classList.add('solo-payment-focus');
        row.querySelector('input:not([type=hidden]),select,button')?.focus({preventScroll:true});
        setTimeout(() => row.classList.remove('solo-payment-focus'), 3000);
    }
    async function api(path, payload) {
        const response = await fetch(base + path, {
            method: payload ? 'POST' : 'GET', credentials:'same-origin', cache:'no-store',
            headers:{Accept:'application/json', ...(payload ? {'Content-Type':'application/json'} : {})},
            ...(payload ? {body:JSON.stringify(payload)} : {})
        });
        if (response.redirected || !response.headers.get('content-type')?.includes('json')) throw new Error(m.session);
        const result = await response.json();
        if (!response.ok) throw Object.assign(new Error(result.detail || m.error), {code:result.code});
        return result;
    }
    let pair;
    const labels = {REPORTED_EXIT: 'WITHDRAW', REPORTED_PAIR: 'CANCEL_PAIR'};
    const actionLabel = name => m['action_' + (labels[name] || name)];
    function dateLabel(value) {
        // LocalDateTime уже содержит местное время турнира. OffsetDateTime переводим в часовой пояс клуба.
        const local = !/(Z|[+-]\d{2}:\d{2})$/i.test(value);
        return new Date(local ? value + 'Z' : value).toLocaleString(document.documentElement.lang || 'es', {
            dateStyle: 'short', timeStyle: 'short', timeZone: local ? 'UTC' : 'America/Argentina/Buenos_Aires'
        });
    }
    function pairActions() {
        const extra = get('extra');
        extra.replaceChildren();
        const header = paymentForm?.querySelector('th.pair-roster-cell');
        const rows = header ? Array.from(paymentForm.querySelectorAll('tr[data-registration-id]')) : [];
        const byId = new Map(rows.filter(row => !row.classList.contains('partner-row'))
            .map(row => [Number(row.dataset.registrationId), row]));
        const links = [];
        for (const item of board.pairs || []) {
            const members = [byId.get(item.firstId), byId.get(item.secondId)].filter(Boolean)
                .sort((a, b) => a.rowIndex - b.rowIndex);
            const label = m.manage + ' · ' + item.firstName + ' / ' + item.secondName;
            const control = button(members.length ? m.manage : label,
                event => open('REPLACE', null, 'search', event.currentTarget, item), 'pair-roster-link');
            control.setAttribute('aria-label', label);
            control.title = label;
            control.setAttribute('aria-haspopup', 'dialog');
            control.setAttribute('aria-controls', dialog.id);
            if (members.length) links.push({members, control});
            else extra.append(control);
        }
        if (!links.length) return;
        header.hidden = false;
        const cells = new Map(rows.map(row => {
            const cell = node('td', undefined, 'pair-roster-cell');
            row.append(cell);
            return [row, cell];
        }));

        function align() {
            for (const {members, control} of links) {
                const [first, second] = members;
                const together = second && first.nextElementSibling === second &&
                    !members.some(row => row.classList.contains('receipt-filtered-out'));
                const anchor = second && first.classList.contains('receipt-filtered-out') ? second : first;
                cells.get(first).rowSpan = together ? 2 : 1;
                if (second) cells.get(second).hidden = together;
                const cell = cells.get(anchor);
                if (control.parentNode !== cell) cell.append(control);
            }
        }
        align();
        paymentForm.addEventListener('payment-rows-filtered', align);
    }
    function renderDepartures() {
        const departures = board.departures || [];
        get('departures').hidden = !departures.length;
        say('total', '(' + departures.length + ')');
        get('records').replaceChildren(...departures.map(entry => {
            const card = node('article', undefined, 'solo-person');
            const profile = node('a', entry.name);
            profile.href = '/admin/players/' + Number(entry.playerId);
            card.append(profile);
            if (entry.partner) card.append(node('p', entry.name + ' / ' + entry.partner));
            let reason = m[entry.reason];
            if (entry.actor === 'OWNER' && ['PARTICIPANT_WITHDRAWAL', 'PAIR_WITHDRAWAL'].includes(entry.reason)) {
                reason = m.reported;
            }
            card.append(node('span', reason || m.cancelled, 'solo-tag'));
            card.append(node('p', [entry.at && dateLabel(entry.at), m[entry.actor],
                entry.actorId && '#' + entry.actorId].filter(Boolean).join(' · ')));
            if (!entry.payments.length) card.append(node('p', m.unpaid));
            entry.payments.forEach(payment => card.append(node('p', money(payment))));
            return card;
        }));
    }
    function syncGuestNames() {
        const active = mode.value === 'guest' && ['ADD', 'PAIR', 'REPLACE'].includes(action);
        const names = [get('first'), get('last')];
        for (const input of names) input.disabled = busy || !active;
        // Сброс формы не сбрасывает setCustomValidity от предыдущего открытия.
        if (active && !busy) window.PlayerNames?.validate(...names);
    }
    function chooseAction() {
        action = get('action').value;
        resetPreview();
        get('member-field').hidden = action === 'CANCEL_PAIR';
        get('reason-field').hidden = !['WITHDRAW','CANCEL_PAIR'].includes(action);
        get('picker').hidden = action !== 'REPLACE';
        syncGuestNames();
        say('member-label', action === 'SPLIT' ? m.keep : m.leave);
        get('member').value = '';
        get('reason').value = 'reported';
    }
    function preparePair() {
        get('pair').hidden = !pair;
        if (!pair) return;
        get('member').replaceChildren(...['', pair.firstName, pair.secondName].map((name, i) => {
            const option = node('option', name || m.choose);
            option.value = ['', 'first', 'second'][i];
            return option;
        }));
        for (const option of get('action').options) option.disabled = pair.started && option.value !== 'REPLACE';
        get('action').value = 'REPLACE';
        get('started').hidden = !pair.started;
        chooseAction();
        say('source', pair.firstName + ' / ' + pair.secondName);
        say('dialog-title', m.manage);
    }
    function pairCommand() {
        const member = get('member').value;
        if (!member && action !== 'CANCEL_PAIR') throw new Error(m.choose);
        const reported = get('reason').value === 'reported';
        const reason = {WITHDRAW:'REPORTED_EXIT', CANCEL_PAIR:'REPORTED_PAIR'};
        const player = action !== 'REPLACE' ? null : mode.value === 'single'
            ? {id: board.singles.find(row => String(row.registrationId) === get('single').value)?.playerId} : input();
        if (player && mode.value === 'single' && !player.id) throw new Error(m.choose);
        return {requestId:crypto.randomUUID(), action:reported && reason[action] || action,
            registrationId:member === 'second' ? pair.secondId : pair.firstId,
            partnerRegistrationId:member === 'second' ? pair.firstId : pair.secondId,
            player, overrideLevel:false};
    }
    function amountLabel(amount, currency, separator = ' ') {
        return Number(amount).toLocaleString(document.documentElement.lang || 'es', {maximumFractionDigits:2}) + separator + currency;
    }
    function renderSplitTerms(panel, terms, first, other) {
        const row = (title, label, value) => {
            const section = node('section', undefined, 'pair-allocation');
            section.append(node('h4', title), node('p', label), node('strong', value));
            panel.append(section);
            return section;
        };
        const kept = row(first.name + ' · ' + m.retainedTerms, m.bookingPaid, amountLabel(terms.keptPaid, terms.currency));
        kept.append(node('p', m.freeUntil + ' ' + dateLabel(terms.freeUntil), 'pair-deadline'),
            node('p', m.lateCharge), node('strong', amountLabel(terms.lateObligation, terms.currency)));
        row(other.name + ' · ' + m.reserve, m.reservePaid, amountLabel(terms.reservePaid, terms.currency));
        panel.append(node('p', m.noNewCharge));
    }
    function renderImpact() {
        const info = preview.impact;
        const panel = get('impact');
        panel.replaceChildren();
        panel.hidden = !info;
        if (!info) return;
        const line = text => panel.append(node('p', text));
        const [first, other, next] = preview.participants;
        const before = status(first.status) + (info.position ? ' #' + info.position : '');
        line((pair ? actionLabel(action) : m.remove) + ' · ' + before);
        if (first.status === 'WAITLIST' && info.queuedAt) line(m.queue + ' ' + dateLabel(info.queuedAt));
        if (pair) {
            const outcome = {
                REPLACE: other.name + ' / ' + next?.name + ' · ' + before,
                WITHDRAW: other.name + ' · ' + before + ' · ' + m.needsPartner,
                CANCEL_PAIR: first.name + ' / ' + other.name + ' · ' + m.cancelled,
                SPLIT: first.name + ' · ' + before + ' · ' + m.needsPartner + '\n' + other.name + ' · ' + m.reserve + ' · ' + m.needsPartner
            };
            say('result',outcome[action]);
            if (action === 'WITHDRAW' || action === 'REPLACE') line(first.name + ' · ' + m.cancelled);
            if (['WITHDRAW','CANCEL_PAIR'].includes(action)) line(get('reason').value === 'reported' ? m.reported : m.initiated);
            line(({REPLACE:m.replaceNote,WITHDRAW:m.leaveNote,CANCEL_PAIR:m.cancelNote,SPLIT:m.splitNote})[action]);
        }
        if (info.usesSingle) line(m.reuse);
        if (info.releasesPlace) line(m.release);
        if (action === 'SPLIT' && info.splitTerms) renderSplitTerms(panel, info.splitTerms, first, other);
        const quote = info.settlement;
        if (quote?.legacy) line(m.prior);
        else if (quote) {
            line(m.freeUntil + ' ' + dateLabel(quote.freeUntil));
            for (const [label, amount] of [[m.obligation,quote.obligation],[m.paid,quote.alreadyPaid],
                    [m.due,quote.remainingDue],[m.refund,quote.refundable]]) {
                line(label + ' · ' + amountLabel(amount, quote.currency, ' · '));
            }
        }
        line(m.reviewMoney);
        if (action === 'REPLACE' && !info.afterStart && first.status === 'CONFIRMED') line(m.request);
        say('preview-note',m.notify);
        say('confirm',m.confirm + ' · ' + (pair ? actionLabel(action) : m.remove));
    }
    function showFailure(error) {
        say('error',error.message);
        get('conduct').hidden = !['solo.error.stage','solo.error.matches','pair.roster.team'].includes(error.code);
        get('refresh').hidden = !['solo.error.stale','solo.error.request','pair.roster.started'].includes(error.code);
        get('error').scrollIntoView?.({block:'nearest'});
    }
    async function load() {
        try {
            board = await api('');
            pairActions();
            renderDepartures();
            say('count', '(' + board.singles.length + ')');
            get('count').hidden = false;
            get('list').replaceChildren(...board.singles.map(row => person(row, true)));
            if (!board.singles.length) get('list').append(node('p', m.empty));
            get('cancelled').replaceChildren(...(board.departures ? [] : board.cancelled).map(row => person(row, false)));
            get('history').replaceChildren(...board.history.map(entry => {
                let people = [];
                try { people = JSON.parse(entry.before); } catch { /* Старый журнал может не содержать состава. */ }
                return node('li', [dateLabel(entry.at),
                    actionLabel(entry.action), m.actor + ' #' + entry.actorId,
                    people.map(row => row.name).join(' / ')].filter(Boolean).join(' · '));
            }));
            say('notice','');
        } catch (error) { host.open = true; say('notice', error.message); }
    }
    function busyState(value) {
        busy = value;
        dialog.querySelectorAll('button,input,select').forEach(element => { element.disabled = value; });
        get('override').disabled = value || submitted;
        syncGuestNames();
        if (!value && pair) {
            for (const option of get('action').options) option.disabled = pair.started && option.value !== 'REPLACE';
        }
        dialog.setAttribute('aria-busy', String(value));
    }
    function resetPreview() {
        if (busy) return;
        preview = null; command = null; submitted = false;
        get('refresh').hidden = true; get('conduct').hidden = true;
        get('preview').hidden = true; get('form').hidden = false;
        say('error','');
    }
    function updateMode() {
        resetPreview(); selected = null; searchVersion++;
        get('search-pane').hidden = mode.value !== 'search';
        get('single-pane').hidden = mode.value !== 'single';
        get('guest-pane').hidden = mode.value !== 'guest';
        syncGuestNames();
        get('kind-pane').hidden = action !== 'ADD';
        get('mode').querySelector('option[value=single]').disabled = action === 'ADD';
        get('search-results').replaceChildren();say('selected','');
        say('single-selected','');
    }
    function open(nextAction, row, nextMode, opener, currentPair) {
        if (dirty) {
            host.open = true; say('notice',m.unsaved);
            paymentForm.querySelector('button[type=submit]')?.focus();return;
        }
        pair = currentPair; action = nextAction;source = row;trigger = opener;
        get('form').reset();resetPreview();mode.value = nextMode;updateMode();
        get('single').replaceChildren(node('option', m.choose));get('single').firstChild.value = '';
        board.singles.filter(candidate => candidate.registrationId !== row?.registrationId).forEach(candidate => {
            const option = node('option',playerLabel(candidate) + ' · ' + status(candidate.status));option.value = candidate.registrationId;
            get('single').append(option);
        });
        say('dialog-title', action === 'ADD' ? m.add : action === 'REMOVE' ? m.remove : m.partner);
        say('source', row ? playerLabel(row) : '');
        get('picker').hidden = action === 'REMOVE';get('remove-note').hidden = action !== 'REMOVE';
        preparePair();
        dialog.showModal();
        if (pair) { get('action').focus(); return; }
        (action === 'REMOVE' ? get('review') : get(nextMode === 'single' ? 'single' : 'search')).focus();
    }
    function close() { if (!busy) { dialog.close();trigger?.focus(); } }
    function input() {
        if (action === 'REMOVE') return null;
        if (mode.value === 'guest') return {firstName:get('first').value.trim(),lastName:get('last').value.trim(),phone:get('phone').value.trim(),telegram:get('telegram').value.trim(),playingSide:get('side').value || null};
        if (mode.value === 'single') return null;
        if (!selected) throw new Error(m.choose);
        return {id:selected.playerId};
    }
    async function review(event) {
        event.preventDefault();if (busy) return;
        say('error','');busyState(true);
        try {
            const partnerId = action === 'PAIR' && mode.value === 'single' ? Number(get('single').value) : null;
            if (action === 'PAIR' && mode.value === 'single' && !partnerId) throw new Error(m.choose);
            command = pair ? pairCommand() : {requestId:crypto.randomUUID(),action,registrationId:source?.registrationId || null,
                partnerRegistrationId:partnerId,player:input(),kind:action === 'ADD' ? get('kind').value : null,overrideLevel:false};
            preview = await api('/preview', command);command.expectedState = preview.state;
            get('preview-people').replaceChildren(...preview.participants.map(row => person(row,false)));
            say('result',status(preview.resultingStatus));
            say('preview-note', action === 'REMOVE' ? m.removeNote : m.preserve);
            get('preview-note').classList.toggle('solo-warning', action === 'REMOVE');
            get('level-warning').hidden = !preview.levelOverrideRequired;get('override').checked = false;
            get('confirm').textContent = preview.existingRegistrationId ? m.openExisting : m.confirm;
            if (preview.existingPair) get('preview-people').append(node('p',m.existing + ' ' + preview.existingPair));
            renderImpact();
            get('form').hidden = true;get('preview').hidden = false;
            dialog.scrollTop = 0;
        } catch (error) { showFailure(error); }
        finally { busyState(false); }
        if (preview) get('confirm').focus({preventScroll:true});
    }
    async function confirm() {
        if (busy || !preview) return;
        if (preview.existingRegistrationId) {const id=preview.existingRegistrationId;close();focusPayment(id);return;}
        if (preview.levelOverrideRequired && !get('override').checked) {say('error',m.override);get('override').focus();return;}
        if (!submitted) command.overrideLevel = get('override').checked;
        submitted = true;
        busyState(true);say('error','');
        try {
            await api('', command);
            dialog.close();say('notice',m.saved);window.location.reload();
        } catch (error) { showFailure(error); }
        finally { busyState(false); }
    }
    get('action').addEventListener('change',chooseAction);
    get('refresh').addEventListener('click',() => window.location.reload());
    mode.addEventListener('change',updateMode);
    get('single').addEventListener('change', () => {
        const candidate = board.singles.find(row => String(row.registrationId) === get('single').value);
        say('single-selected', candidate ? playerLabel(candidate) + ' · ' + status(candidate.status) : '');
    });
    get('form').addEventListener('submit',review);
    get('confirm').addEventListener('click',confirm);
    get('back').addEventListener('click',resetPreview);
    dialog.querySelector('[data-roster-close]').addEventListener('click',close);
    dialog.addEventListener('cancel',event => {if(busy) event.preventDefault();});
    get('search').addEventListener('input',() => {
        selected=null;preview=null;command=null;say('selected','');clearTimeout(searchTimer);
        const version=++searchVersion, query=get('search').value.trim();
        get('search-results').replaceChildren();
        if(query.length<2) return;
        searchTimer=setTimeout(async () => {
            try {
                const found=await api('/search?q='+encodeURIComponent(query));
                if(version !== searchVersion) return;
                get('search-results').replaceChildren(...found.filter(player => player.playerId !== source?.playerId).map(player =>
                    button(playerLabel(player)
                        + (player.registrationId ? ' · '+(player.single?status(player.status):player.pair) : ''), () => {
                        selected=player;say('selected',m.selected+' '+playerLabel(player));get('search-results').replaceChildren();
                    },'solo-search-option')));
                if(!found.length) get('search-results').append(node('p',m.noResults));
            } catch(error) {if(version===searchVersion) say('error',error.message);}
        },250);
    });
    document.querySelectorAll('[data-roster-action=ADD]').forEach(element => element.addEventListener('click',event => open('ADD',null,'search',event.currentTarget)));
    paymentForm?.addEventListener('input',() => {dirty=true;});
    paymentForm?.addEventListener('change',() => {dirty=true;});
    load();
})();
