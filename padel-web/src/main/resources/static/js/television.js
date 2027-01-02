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
    const state = {view: views.includes(stored.view) ? stored.view : 'overview'};
    let data;
    let timer;
    let busy = false;
    let lastSuccess;
    const element = (tag, text, className) => {
        const node = document.createElement(tag);
        if (text != null) node.textContent = text;
        if (className) node.className = className;
        return node;
    };
    const save = () => { try { sessionStorage.setItem(preference, JSON.stringify(state)); } catch { /* Просмотр продолжается. */ } };
    function heading() {
        const gender = {MASCULINO: copy.male, FEMENINO: copy.female, MIXTO: copy.mixed}[data.gender] || '';
        const level = data.category || '';
        const category = {TODOS:copy.allLevels,PRINCIPIANTES:copy.beginners}[level]
            || (/^[CD]\d_[CD]\d$/.test(level) ? level.replace('_', '–') : level.replace(/_/g, ' '));
        byId('tvTitle').textContent = data.live.metadata.name === copy.name ? originalTitle : data.live.metadata.name;
        byId('tvSubtitle').textContent = [copy.format,gender,category].filter(Boolean).join(' · ');
        byId('tvEventStatus').textContent = {FINISHED:copy.finished, CANCELLED:copy.cancelled, NOT_STARTED:copy.notStarted}[data.live.metadata.phase] || '';
    }
    function pairLabel(side, className = 'tv-team-name') {
        const label = element('span', null, className);
        if (side?.number != null) label.append(element('b', '№' + side.number, 'tv-team-number'));
        const players = (side?.players || []).map(player => player.name).filter(Boolean);
        if (!players.length && side?.name) players.push(...side.name.replace(/^№\d+\s+/, '').split(' / '));
        const names = element('span', null, 'tv-player-names');
        (players.length ? players : [copy.waiting]).forEach(name => names.append(element('span', name, 'tv-player')));
        label.append(names);
        return label;
    }
    function teamRow(side, showScore = true) {
        const row = element('div', null, 'tv-side');
        row.append(pairLabel(side));
        if (showScore) row.append(element('strong', side?.games ?? '—', 'tv-score'));
        return row;
    }
    function teamDetails(team) {
        if (!team) return team;
        const row = data.live.ranking.find(row => row.id === (team.id ?? team.teamId));
        return row ? {...team, players:[row.player1,row.player2].filter(Boolean)} : team;
    }
    function matchCard(match, title, queued = false) {
        const card = element('article', null, 'tv-match');
        if (match) card.dataset.tvMatch = match.id;
        else card.classList.add('tv-match-free');
        const header = element('div', null, 'tv-match-header');
        header.append(element('span', title));
        if (!queued) header.append(element('span', match ? match.completed ? copy.saved : copy.playing : copy.free, 'tv-match-status'));
        card.append(header);
        if (match) card.append(teamRow(match.first, !queued), teamRow(match.second, !queued));
        else card.append(element('p', copy.free, 'tv-empty'));
        return card;
    }
    function waitingCard(waiting) {
        const card = element('article', null, 'tv-waiting-card');
        card.append(pairLabel(teamDetails(waiting.team)));
        const source = waiting.source;
        const knownSource = source?.number != null && waiting.state !== 'UNKNOWN';
        const sourceText = knownSource ? (waiting.state === 'CONFIRMED' ? copy.waitingWinner : copy.possibleWinner) + ' ' + source.number
            + (source.court == null ? '' : ' (' + copy.court + ' ' + source.court + ')') : copy.opponentPending;
        card.dataset.state = waiting.state;
        card.append(element('small', sourceText));
        if (waiting.state === 'CONFIRMED' && waiting.destinationCourt != null) {
            card.append(element('small', copy.nextCourt + ' ' + waiting.destinationCourt));
        }
        return card;
    }
    function overview() {
        const matches = data.live.rounds.flatMap(round => round.matches);
        const active = matches.filter(match => !match.completed && match.status === 'IN_PROGRESS' && match.court != null);
        const ended = ['FINISHED','CANCELLED'].includes(data.live.metadata.phase);
        const courts = ended ? [] : Array.from({length:data.courts}, (_, index) => index + 1);
        const queued = ended ? [] : data.live.queue;
        const waiting = ended ? [] : data.bracket.waiting || [];
        byId('tvOverview').dataset.density = courts.length > 5 || queued.length > 3 || waiting.length > 4 ? 'dense' : 'normal';
        byId('tvCourts').dataset.count = courts.length;
        byId('tvCourts').replaceChildren(...courts.map(number =>
            matchCard(active.find(match => match.court === number), copy.court + ' ' + number)));
        if (!courts.length) byId('tvCourts').append(element('p', ended ? data.live.metadata.phase === 'CANCELLED' ? copy.cancelled : copy.finished : copy.notStarted, 'tv-empty'));
        byId('tvQueue').replaceChildren(...queued.map(match => matchCard(match,
            copy.queueItem + (match.queuePosition == null ? '' : ' ' + match.queuePosition) + (match.court == null ? '' : ' · ' + copy.court + ' ' + match.court), true)));
        if (!queued.length) byId('tvQueue').append(element('p', copy.noQueue, 'tv-empty'));
        byId('tvWaiting').replaceChildren(...waiting.map(waitingCard));
        if (!waiting.length) byId('tvWaiting').append(element('p', copy.noWaiting, 'tv-empty'));
        for (const [id,count] of [['tvCourts',courts.length],['tvQueue',queued.length],['tvWaiting',waiting.length]]) {
            const list = byId(id);
            list.style.display = 'flex';
            list.style.flexWrap = 'wrap';
            const capacity = id === 'tvCourts' ? 5 : 3;
            const columns = Math.ceil((count || 1) / Math.ceil((count || 1) / capacity));
            [...list.children].forEach(card => {card.style.width = (100 / columns) + '%';});
            if (id !== 'tvCourts') list.parentElement.style.flex = Math.max(1, Math.min(id === 'tvQueue' ? 6 : 4, count * (id === 'tvQueue' ? 2 : 1)));
        }
        fitContent(byId('tvOverview'));
    }
    function table() {
        const rows = data.live.ranking;
        byId('tvRanking').replaceChildren(...rows.map(row => {
            const tr = element('tr');
            const name = element('td');
            name.append(pairLabel({number:row.teamNumber,name:row.displayName,players:[row.player1,row.player2].filter(Boolean)}));
            tr.append(element('td', row.currentPosition ?? '—'), name);
            [row.matchesPlayed, row.setsWon, (row.gamesWon ?? 0) + ':' + (row.gamesLost ?? 0), (row.gamesWon ?? 0) - (row.gamesLost ?? 0)]
                .forEach(value => tr.append(element('td', value ?? '—')));
            return tr;
        }));
        if (!rows.length) {
            const cell = element('td', copy.empty); cell.colSpan = 6;
            const row = element('tr'); row.append(cell); byId('tvRanking').append(row);
        }
        fitContent(byId('tvTable'));
    }
    function fitContent(screen) {
        let low = 8;
        let high = window.innerHeight >= 900 ? 32 : 24;
        for (let step = 0; step < 9; step++) {
            const size = (low + high) / 2;
            screen.style.fontSize = size + 'px';
            if (screen.scrollHeight <= screen.clientHeight + 1 && screen.scrollWidth <= screen.clientWidth + 1) low = size;
            else high = size;
        }
        screen.style.fontSize = low + 'px';
    }
    function fitGraph() {
        const host = byId('bracketContent');
        const viewport = byId('bracketViewport');
        const width = parseFloat(host.style.width) || 1;
        const height = parseFloat(host.style.height) || 1;
        const scale = Math.min(1, (viewport.clientWidth - 12) / width, (viewport.clientHeight - 12) / height);
        const stage = byId('bracketStage');
        stage.style.width = width * scale + 'px';
        stage.style.height = height * scale + 'px';
        host.style.transformOrigin = '0 0';
        host.style.transform = 'scale(' + scale + ')';
        viewport.scrollLeft = 0; viewport.scrollTop = 0;
        byId('tvBracketEmpty').hidden = data.bracket.matches.length > 0;
    }
    function drawGraph() {
        const host = byId('bracketContent');
        host.style.transform = '';
        const graph = {...data.bracket,matches:data.bracket.matches.map(match => ({...match,first:teamDetails(match.first),second:teamDetails(match.second)}))};
        let low = 8;
        let high = window.innerHeight >= 900 ? 26 : 20;
        const available = byId('bracketViewport').clientHeight - 12;
        for (let step = 0; step < 9; step++) {
            const size = (low + high) / 2;
            host.style.fontSize = size + 'px';
            window.PlayoffBracket?.render(graph);
            if ((parseFloat(host.style.height) || 1) <= available) low = size;
            else high = size;
        }
        host.style.fontSize = low + 'px';
        window.PlayoffBracket?.render(graph);
        fitGraph();
    }
    function render() {
        document.querySelectorAll('[data-tv-screen]').forEach(screen => { screen.hidden = screen.dataset.tvScreen !== state.view; });
        document.querySelectorAll('[data-tv-view]').forEach(button => button.setAttribute('aria-pressed', String(button.dataset.tvView === state.view)));
        if (!data) return;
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
    window.addEventListener('resize', render);
    window.addEventListener('offline', () => connection(false));
    window.addEventListener('online', refresh);
    document.addEventListener('keydown', event => {
        if (event.defaultPrevented) return;
        const legacyKey = !event.key || event.key === 'Unidentified';
        const rawKey = legacyKey ? {37:'ArrowLeft',38:'ArrowUp',39:'ArrowRight',40:'ArrowDown',13:'Enter',23:'Select'}[event.keyCode] : event.key;
        const key = {Left:'ArrowLeft',Right:'ArrowRight',Up:'ArrowUp',Down:'ArrowDown'}[rawKey] || rawKey;
        if (key === 'Select' || key === 'OK' || legacyKey && key === 'Enter') {event.preventDefault(); document.activeElement?.click(); return;}
        if (!['ArrowLeft','ArrowRight','ArrowUp','ArrowDown'].includes(key)) return;
        const controls = [...document.querySelectorAll('a[href],button:not(:disabled)')]
            .filter(node => node.getClientRects().length && !node.closest('[hidden]'));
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
