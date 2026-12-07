(() => {
    const root = document.querySelector('[data-television]');
    if (!root) return;
    const copy = root.dataset;
    const byId = id => document.getElementById(id);
    const originalTitle = byId('tvTitle').textContent;
    const views = ['overview', 'table', 'bracket'];
    const preference = 'padel-tv:' + copy.event;
    let stored = {};
    try { stored = JSON.parse(sessionStorage.getItem(preference) || '{}'); } catch { /* Доступно без хранилища. */ }
    if (!stored || typeof stored !== 'object') stored = {};
    const pageMap = value => value && typeof value === 'object' && !Array.isArray(value) ? value : {};
    const state = {view: views.includes(stored.view) ? stored.view : 'overview', pages: pageMap(stored.pages), graphPages: pageMap(stored.graphPages)};
    let data;
    let timer;
    let busy = false;
    let lastSuccess;
    const tall = () => window.innerHeight >= 900;
    const element = (tag, text, className) => {
        const node = document.createElement(tag);
        if (text != null) node.textContent = text;
        if (className) node.className = className;
        return node;
    };
    const save = () => { try { sessionStorage.setItem(preference, JSON.stringify(state)); } catch { /* Просмотр продолжается. */ } };
    const pageIndex = (value, count) => Math.max(0, Math.min(Number.isInteger(value) ? value : 0, Math.max(0, count - 1)));
    const chunk = (list, size, page) => {
        const index = page % Math.max(1, Math.ceil(list.length / size));
        return list.slice(index * size, (index + 1) * size);
    };
    function heading() {
        const gender = {MASCULINO: copy.male, FEMENINO: copy.female, MIXTO: copy.mixed}[data.gender] || '';
        const level = data.category || '';
        const category = {TODOS:copy.allLevels,PRINCIPIANTES:copy.beginners}[level]
            || (/^[CD]\d_[CD]\d$/.test(level) ? level.replace('_', '–') : level.replace(/_/g, ' '));
        byId('tvTitle').textContent = data.live.metadata.name === copy.name ? originalTitle : data.live.metadata.name;
        byId('tvSubtitle').textContent = [copy.format,gender,category].filter(Boolean).join(' · ');
        byId('tvEventStatus').textContent = {FINISHED:copy.finished, CANCELLED:copy.cancelled, NOT_STARTED:copy.notStarted}[data.live.metadata.phase] || '';
    }
    function numbered(number, name) {
        const prefix = number == null ? '' : '№' + number + ' ';
        return name.startsWith(prefix) ? name : prefix + name;
    }
    function teamName(side) {
        if (!side) return copy.waiting;
        const name = side.name || (side.players || []).map(player => player.name).join(' / ') || copy.waiting;
        return numbered(side.number, name);
    }
    function teamRow(side) {
        const row = element('div', null, 'tv-side');
        const name = element('span', teamName(side), 'tv-team-name');
        name.title = name.textContent;
        row.append(name, element('strong', side?.games ?? '—', 'tv-score'));
        return row;
    }
    function matchCard(match, title, queued = false) {
        const card = element('article', null, 'tv-match');
        if (match) card.dataset.tvMatch = match.id;
        const header = element('div', null, 'tv-match-header');
        header.append(element('span', title), element('span', match ? queued ? copy.queue : match.completed ? copy.saved : copy.playing : copy.free, 'tv-match-status'));
        card.append(header);
        if (match) card.append(teamRow(match.first), teamRow(match.second));
        else card.append(element('p', copy.free, 'tv-empty'));
        return card;
    }
    function waitingCard(waiting) {
        const card = element('article', null, 'tv-waiting-card');
        card.append(element('strong', numbered(waiting.team?.number, waiting.team?.name || copy.waiting)));
        const source = waiting.source;
        let text = source ? copy.winner + ' ' + copy.match + ' ' + source.number : copy.waiting;
        if (source) text += ' · ' + copy.sourceCourt + ': ' + (source.court ?? copy.unassigned);
        text += ' · ' + copy.destinationCourt + ': ' + (waiting.destinationCourt ?? copy.unassigned);
        if (waiting.state !== 'CONFIRMED') text += ' · ' + (waiting.state === 'PRELIMINARY' ? copy.preliminary : copy.unknown);
        card.append(element('small', text));
        return card;
    }
    function overview() {
        const matches = data.live.rounds.flatMap(round => round.matches);
        const active = matches.filter(match => !match.completed && match.status === 'IN_PROGRESS' && match.court != null);
        const ended = ['FINISHED','CANCELLED'].includes(data.live.metadata.phase);
        const courts = ended ? [] : Array.from({length:data.courts}, (_, index) => index + 1);
        const queued = ended ? [] : data.live.queue;
        const waiting = ended ? [] : data.bracket.waiting || [];
        const courtSize = tall() ? 6 : 3;
        const pages = Math.max(1, Math.ceil(courts.length / courtSize), Math.ceil(queued.length / 2), Math.ceil(waiting.length / 2));
        const page = state.pages.overview = pageIndex(state.pages.overview, pages);
        byId('tvCourts').replaceChildren(...chunk(courts, courtSize, page).map(number =>
            matchCard(active.find(match => match.court === number), copy.court + ' ' + number)));
        if (!courts.length) byId('tvCourts').append(element('p', ended ? data.live.metadata.phase === 'CANCELLED' ? copy.cancelled : copy.finished : copy.notStarted, 'tv-empty'));
        byId('tvQueue').replaceChildren(...chunk(queued, 2, page).map(match => matchCard(match,
            (match.queuePosition == null ? '' : match.queuePosition + '. ') + (match.court == null ? copy.unassigned : copy.court + ' ' + match.court), true)));
        if (!queued.length) byId('tvQueue').append(element('p', copy.noQueue, 'tv-empty'));
        byId('tvWaiting').replaceChildren(...chunk(waiting, 2, page).map(waitingCard));
        if (!waiting.length) byId('tvWaiting').append(element('p', copy.noWaiting, 'tv-empty'));
        paging(page, pages);
    }
    function table() {
        const size = tall() ? 10 : 8;
        const rows = data.live.ranking;
        const pages = Math.max(1, Math.ceil(rows.length / size));
        const page = state.pages.table = pageIndex(state.pages.table, pages);
        byId('tvRanking').replaceChildren(...rows.slice(page * size, (page + 1) * size).map(row => {
            const tr = element('tr');
            const name = numbered(row.teamNumber, row.displayName || copy.waiting);
            [row.currentPosition, name, row.matchesPlayed, row.setsWon, (row.gamesWon ?? 0) + ':' + (row.gamesLost ?? 0), (row.gamesWon ?? 0) - (row.gamesLost ?? 0)]
                .forEach(value => tr.append(element('td', value ?? '—')));
            tr.children[1].title = name;
            return tr;
        }));
        if (!rows.length) {
            const cell = element('td', copy.empty); cell.colSpan = 6;
            const row = element('tr'); row.append(cell); byId('tvRanking').append(row);
        }
        paging(page, pages);
    }
    function graphStage() { return document.querySelector('[data-graph-select-stage][aria-selected="true"]')?.dataset.graphSelectStage || ''; }
    function graphPaging() {
        if (state.view !== 'bracket' || !data) return;
        const host = byId('bracketContent');
        const cards = [...host.querySelectorAll('.graph-positioned')];
        cards.forEach(card => card.classList.remove('tv-page-hidden'));
        const stages = host.classList.contains('graph-mobile');
        byId('tvBracketHint').hidden = stages || !cards.length;
        byId('tvBracketEmpty').hidden = cards.length > 0;
        if (!stages) {
            cards.forEach(card => {card.tabIndex = 0;});
            paging(0, 1);
            return;
        }
        cards.forEach(card => card.removeAttribute('tabindex'));
        const current = cards.filter(card => !card.hidden);
        const size = tall() ? 6 : 4;
        const pages = Math.max(1, Math.ceil(current.length / size));
        const key = graphStage();
        const page = state.graphPages[key] = pageIndex(state.graphPages[key], pages);
        current.forEach((card, index) => card.classList.toggle('tv-page-hidden', index < page * size || index >= (page + 1) * size));
        paging(page, pages);
        save();
    }
    function paging(page, pages) {
        byId('tvPaging').hidden = pages <= 1;
        byId('tvPage').textContent = (page + 1) + ' ' + copy.of + ' ' + pages;
        byId('tvPrevious').disabled = page === 0;
        byId('tvNext').disabled = page + 1 >= pages;
        if (document.activeElement?.disabled) document.querySelector('[data-tv-view="' + state.view + '"]').focus({preventScroll:true});
    }
    function drawGraph() {
        const focused = document.activeElement;
        const focusedMatch = focused?.closest('[data-graph-match]')?.dataset.graphMatch;
        const focusedLink = focusedMatch ? focused.getAttribute('href') : null;
        window.PlayoffBracket?.render(data.bracket);
        graphPaging();
        if (focusedMatch) {
            const card = byId('bracketContent').querySelector('[data-graph-match="' + focusedMatch + '"]');
            const target = focusedLink ? [...(card?.querySelectorAll('a') || [])].find(link => link.getAttribute('href') === focusedLink) : card;
            const fallback = document.querySelector('[data-graph-select-stage][aria-selected="true"]');
            (target?.getClientRects().length ? target : fallback)?.focus({preventScroll:true});
        }
    }
    function render() {
        document.querySelectorAll('[data-tv-screen]').forEach(screen => { screen.hidden = screen.dataset.tvScreen !== state.view; });
        document.querySelectorAll('[data-tv-view]').forEach(button => button.setAttribute('aria-pressed', String(button.dataset.tvView === state.view)));
        if (!data) {byId('tvPaging').hidden = true; return;}
        heading();
        if (state.view === 'overview') overview();
        if (state.view === 'table') table();
        if (state.view === 'bracket') drawGraph();
        save();
    }
    function connection(available) {
        root.classList.toggle('tv-offline', !available);
        byId('tvConnection').textContent = available ? copy.connected : copy.offline;
        if (lastSuccess) {
            const time = clock(lastSuccess);
            byId('tvLast').textContent = copy.last + ' ' + time;
        }
    }
    function clock(date) {
        try {
            return new Intl.DateTimeFormat(document.documentElement.lang, {hour:'2-digit',minute:'2-digit',second:'2-digit',timeZone:'America/Argentina/Buenos_Aires'}).format(date);
        } catch {
            return date.toISOString().slice(11, 19) + ' UTC';
        }
    }
    function snapshotRequest() {
        return new Promise((resolve, reject) => {
            const request = new XMLHttpRequest();
            request.open('GET', copy.url + '?lang=' + encodeURIComponent(document.documentElement.lang), true);
            request.timeout = 10000;
            request.setRequestHeader('Accept', 'application/json');
            request.onload = () => {
                if (request.responseURL && request.responseURL.split('?')[0] !== window.location.origin + copy.url) {
                    reject(new Error('snapshot-redirected'));
                } else resolve({status:request.status,body:request.responseText});
            };
            request.onerror = () => reject(new Error('snapshot-unavailable'));
            request.ontimeout = () => reject(new Error('snapshot-timeout'));
            request.send();
        });
    }
    function denied() {
        data = undefined;
        document.querySelector('.tv-main').dataset.error = copy.unavailable;
        root.classList.add('tv-denied');
        byId('tvCourts').replaceChildren(); byId('tvQueue').replaceChildren(); byId('tvWaiting').replaceChildren();
        byId('tvRanking').replaceChildren(); byId('bracketContent').replaceChildren();
        byId('tvTitle').textContent = copy.unavailable;
        byId('tvPaging').hidden = true;
        byId('tvConnection').textContent = copy.unavailable;
    }
    async function refresh() {
        if (busy) return;
        clearTimeout(timer);
        busy = true;
        try {
            const response = await snapshotRequest();
            if ([401,403,404,409].includes(response.status)) {denied(); return;}
            if (response.status < 200 || response.status >= 300) throw new Error('snapshot-unavailable');
            const next = JSON.parse(response.body);
            if (!next.live?.metadata || !Array.isArray(next.live.rounds) || !Array.isArray(next.live.ranking)
                || !Array.isArray(next.live.queue) || !Array.isArray(next.bracket?.matches)) throw new Error('invalid-snapshot');
            data = next;
            root.classList.remove('tv-denied');
            lastSuccess = new Date(next.live.metadata.generatedAt);
            render();
            connection(true);
        } catch {
            connection(false);
        } finally {
            busy = false;
            timer = setTimeout(refresh, (data?.pollSeconds || 10) * 1000);
        }
    }
    document.querySelectorAll('[data-tv-view]').forEach(button => button.addEventListener('click', () => {
        state.view = button.dataset.tvView; render(); save();
    }));
    function turnPage(delta) {
        if (state.view === 'bracket') {
            const key = graphStage(); state.graphPages[key] = (state.graphPages[key] || 0) + delta; graphPaging();
        } else {state.pages[state.view] = (state.pages[state.view] || 0) + delta; render();}
        save();
    }
    byId('tvPrevious').addEventListener('click', () => turnPage(-1));
    byId('tvNext').addEventListener('click', () => turnPage(1));
    window.addEventListener('playoff-graph-layout', graphPaging);
    window.addEventListener('resize', render);
    window.addEventListener('offline', () => connection(false));
    window.addEventListener('online', refresh);
    root.addEventListener('click', event => {
        const link = event.target.closest('a.graph-jump[href^="#playoff-match-"]');
        const host = byId('bracketContent');
        if (!link || !host.classList.contains('graph-mobile')) return;
        const target = byId(link.getAttribute('href').slice(1));
        if (!target) return;
        const cards = [...host.querySelectorAll('.graph-positioned')].filter(card => card.dataset.graphStage === target.dataset.graphStage);
        state.graphPages[target.dataset.graphStage] = Math.floor(cards.indexOf(target) / (tall() ? 6 : 4));
        save();
    }, true);
    document.addEventListener('focusin', event => {
        if (event.target.matches('[data-graph-match]')) event.target.scrollIntoView({block:'nearest',inline:'nearest',behavior:'instant'});
    });
    document.addEventListener('keydown', event => {
        if (event.defaultPrevented) return;
        const legacyKey = !event.key || event.key === 'Unidentified';
        const rawKey = legacyKey ? {37:'ArrowLeft',38:'ArrowUp',39:'ArrowRight',40:'ArrowDown',13:'Enter',23:'Select'}[event.keyCode] : event.key;
        const key = {Left:'ArrowLeft',Right:'ArrowRight',Up:'ArrowUp',Down:'ArrowDown'}[rawKey] || rawKey;
        if (key === 'Select' || key === 'OK' || legacyKey && key === 'Enter') {event.preventDefault(); document.activeElement?.click(); return;}
        if (!['ArrowLeft','ArrowRight','ArrowUp','ArrowDown'].includes(key)) return;
        const controls = [...document.querySelectorAll('a[href],button:not(:disabled),[data-graph-match][tabindex="0"]')]
            .filter(node => node.getClientRects().length && !node.closest('[hidden],.tv-page-hidden'));
        if (!controls.length) return;
        const focused = document.activeElement;
        const current = focused?.getBoundingClientRect();
        const origin = current?.width ? {x:current.left + current.width / 2,y:current.top + current.height / 2} : undefined;
        let next = controls[0];
        if (origin) {
            const horizontal = ['ArrowLeft','ArrowRight'].includes(key);
            const positive = ['ArrowRight','ArrowDown'].includes(key);
            const candidates = controls.filter(node => node !== focused).map(node => {
                const rect = node.getBoundingClientRect();
                const dx = rect.left + rect.width / 2 - origin.x;
                const dy = rect.top + rect.height / 2 - origin.y;
                return {node,forward:horizontal ? dx : dy,across:horizontal ? dy : dx};
            }).filter(candidate => positive ? candidate.forward > 4 : candidate.forward < -4)
                .sort((a,b) => Math.abs(a.forward) + Math.abs(a.across) * 3 - Math.abs(b.forward) - Math.abs(b.across) * 3);
            next = candidates[0]?.node || focused;
        }
        event.preventDefault();
        next?.focus({preventScroll:true});
    });
    const fullscreen = byId('tvFullscreen');
    fullscreen.hidden = !document.documentElement.requestFullscreen;
    fullscreen.addEventListener('click', () => {
        const action = document.fullscreenElement ? document.exitFullscreen() : document.documentElement.requestFullscreen();
        action.catch(() => fullscreen.focus({preventScroll:true}));
    });
    window.addEventListener('pagehide', () => clearTimeout(timer));
    window.addEventListener('pageshow', event => {if (event.persisted) refresh();});
    render();
    document.querySelector('[data-tv-view="' + state.view + '"]').focus({preventScroll:true});
    root.setAttribute('data-tv-ready', 'true');
    refresh();
})();
