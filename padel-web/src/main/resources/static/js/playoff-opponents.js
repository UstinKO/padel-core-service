(() => {
    const root = document.getElementById('playoffOpponentSources');
    if (!root) return;
    const text = root.dataset;
    const admin = text.admin === 'true';
    const fallback = root.querySelector('[data-opponent-fallback]');
    const error = root.querySelector('[data-opponent-error]');
    const expanded = new Set();
    let snapshot;
    let revision = 0;
    let loading = false;
    let queued = false;

    function element(tag, content, className) {
        const node = document.createElement(tag);
        if (content != null) node.textContent = content;
        if (className) node.className = className;
        return node;
    }

    function teamLabel(team) {
        return team ? (team.number == null ? '' : '№' + team.number + ' · ') + team.name : '';
    }

    function sourceCard(id) {
        const prefixes = admin ? ['pmatch-', 'queue-match-'] : ['playoff-match-', 'queued-match-'];
        return prefixes.map(prefix => document.getElementById(prefix + id)).find(Boolean);
    }

    function jump(event, id) {
        const target = sourceCard(id);
        if (!target) return;
        event.preventDefault();
        if (window.PlayoffBracket?.reveal(id)) return;
        for (let parent = target.parentElement; parent; parent = parent.parentElement) {
            if (parent.tagName === 'DETAILS') parent.open = true;
        }
        if (!admin) window.BracketZoomExport?.reveal?.(target);
        target.tabIndex = -1;
        target.focus({preventScroll: true});
        const scrollTarget = !admin && document.getElementById('bracketContent')?.contains(target)
            ? document.getElementById('bracketViewport') : target;
        scrollTarget.scrollIntoView({behavior:'smooth', block:'center'});
        target.classList.add('playoff-source-highlight');
        setTimeout(() => target.classList.remove('playoff-source-highlight'), 2400);
    }

    function sourceInfo(wait) {
        const box = element('section', null, 'playoff-opponent-info');
        box.dataset.opponentTeam = wait.team.id;
        box.dataset.state = wait.state;
        box.setAttribute('aria-label', text.title);
        box.append(element('span', text['badge' + wait.state[0] + wait.state.slice(1).toLowerCase()], 'opponent-state'));
        box.append(element('p', teamLabel(wait.team), 'opponent-team'));
        box.append(element('p', text.waiting, 'opponent-caption'));
        const source = wait.source;
        if (source) {
            box.dataset.sourceMatch = source.matchId;
            const link = element('a', text.source + source.number, 'opponent-source-link');
            link.href = '#' + (sourceCard(source.matchId)?.id || (admin ? 'pmatch-' : 'playoff-match-') + source.matchId);
            link.addEventListener('click', event => jump(event, source.matchId));
            box.append(link);
            box.append(element('p', [teamLabel(source.first), teamLabel(source.second)].join(' — '), 'opponent-pair'));
            const status = source.completed ? text.completed : source.status === 'IN_PROGRESS' ? text.playing : text.pending;
            box.append(element('p', status, 'opponent-match-status'));
            if (source.completed && source.winnerTeamId != null) {
                const winner = source.first?.id === source.winnerTeamId ? source.first : source.second;
                box.append(element('p', text.winner + ': ' + teamLabel(winner), 'opponent-caption'));
            }
            box.append(element('p', text.sourcecourt + ': ' + (source.court ?? text.unassigned), 'opponent-source-court'));
        }
        box.append(element('p', text.destinationcourt + ': ' + (wait.destinationCourt ?? text.unassigned), 'opponent-destination-court'));
        const explanation = wait.state === 'CONFIRMED' ? text.confirmed : wait.state === 'PRELIMINARY' ? text.preliminary
            : wait.pendingMatchIds.length ? text.unknown : text.review;
        if (wait.state === 'PRELIMINARY') {
            const details = element('details', null, 'opponent-explanation');
            details.open = expanded.has(String(wait.team.id));
            details.append(element('summary', text.details), element('p', explanation));
            details.addEventListener('toggle', () => {
                if (details.open) expanded.add(String(wait.team.id));
                else expanded.delete(String(wait.team.id));
            });
            box.append(details);
        } else box.append(element('p', explanation, 'opponent-caption'));
        return box;
    }

    function render(data) {
        // Здесь обновляются только информационные блоки, без полей счёта и фактических ID команд.
        document.querySelectorAll('.playoff-opponent-info').forEach(node => node.remove());
        document.querySelectorAll('.opponent-empty').forEach(node => node.classList.remove('opponent-empty'));
        fallback.replaceChildren();
        if (data.reason === 'QUALIFICATION') fallback.append(element('p', text.qualification, 'opponent-caption'));
        for (const wait of data.waiting) {
            const destination = wait.destinationMatchId == null ? null
                : document.querySelector('[data-playoff-match="' + wait.destinationMatchId + '"]');
            if (destination && !destination.dataset.team1Id && !destination.dataset.team2Id) destination.classList.add('opponent-empty');
            (destination || fallback).append(sourceInfo(wait));
            if (!admin && destination) {
                const mobile = element('div', null, 'opponent-mobile');
                mobile.append(sourceInfo(wait));
                fallback.append(mobile);
            }
        }
        window.PlayoffBracket?.render(data);
    }

    async function refreshActualCards() {
        if (admin) {
            if (window.teamPlayoffEarly) await window.teamPlayoffEarly.refreshBracket();
            return;
        }
        const bracket = document.getElementById('bracketContent');
        if (!bracket) return;
        const response = await fetch(location.pathname + location.search, {cache: 'no-store', signal: AbortSignal.timeout(10000)});
        if (!response.ok) throw new Error();
        const page = new DOMParser().parseFromString(await response.text(), 'text/html');
        const next = page.getElementById('bracketContent');
        if (!next) throw new Error();
        window.PlayoffBracket?.captureView();
        bracket.replaceChildren(...next.childNodes);
    }

    async function refresh() {
        if (document.hidden || !navigator.onLine) return;
        if (loading) { queued = true; return; }
        loading = true;
        const current = ++revision;
        try {
            const response = await fetch(text.url, {cache: 'no-store', headers: {Accept: 'application/json'}, signal: AbortSignal.timeout(10000)});
            if (!response.ok) throw new Error();
            const data = await response.json();
            if (current !== revision) return;
            // Обновляем карточки вместе со связями, используя существующее сохранение черновиков.
            if (snapshot && (snapshot.waiting.length || snapshot.transitions.length || snapshot.reason
                    || JSON.stringify(snapshot) !== JSON.stringify(data))) await refreshActualCards();
            snapshot = data;
            render(data);
            error.hidden = true;
        } catch {
            error.textContent = text.error;
            error.hidden = false;
        } finally {
            loading = false;
            if (queued) { queued = false; refresh(); }
        }
    }

    window.addEventListener('team-playoff-update', refresh);
    window.addEventListener('playoff-bracket-updated', () => { if (snapshot) render(snapshot); });
    window.addEventListener('focus', refresh);
    window.addEventListener('online', refresh);
    document.addEventListener('visibilitychange', () => { if (!document.hidden) refresh(); });
    setInterval(refresh, 20000);
    refresh();
})();
