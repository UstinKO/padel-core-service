(() => {
    const root = document.getElementById('playoffOpponentSources');
    if (!root) return;
    const copy = root.dataset;
    const admin = copy.admin === 'true';
    const television = copy.context === 'television';
    const stages = ['ROUND_OF_16', 'QUARTER_FINAL', 'SEMI_FINAL', 'FINAL'];
    let host;
    let signature;
    let positions = new Map();
    const nodes = new Map();
    const mobile = window.matchMedia('(max-width:768px)');
    const preference = 'playoff-graph-stage:' + copy.url + (copy.context || '');
    const viewPreference = 'playoff-graph-view:' + copy.url + (copy.context || '');
    let selectedView;
    let views;
    let selectedStage;
    let latestData;
    let tabs;
    let tabsKey;
    let pendingScroll;
    let watchingDetails = false;
    try { selectedStage = sessionStorage.getItem(preference); } catch { /* Выбор работает и без хранилища. */ }
    try { selectedView = sessionStorage.getItem(viewPreference); } catch { /* Выбор работает и без хранилища. */ }
    function stageView() { return !television && (selectedView === 'stages' || selectedView !== 'scheme' && (copy.defaultView === 'stages' || mobile.matches)); }

    function viewControls() {
        if (television) return;
        if (!views) {
            views = element('div', null, 'graph-view-controls');
            views.setAttribute('role', 'group');
            views.setAttribute('aria-label', copy.graphView);
            for (const [mode, title] of [['scheme',copy.graphScheme],['stages',copy.graphStages]]) {
                const button = element('button', title);
                button.type = 'button';
                button.dataset.graphView = mode;
                button.addEventListener('click', () => {
                    selectedView = mode;
                    try { sessionStorage.setItem(viewPreference, mode); } catch { /* Не блокируем просмотр. */ }
                    draw(latestData);
                });
                views.append(button);
            }
            (admin ? host.parentElement : document.getElementById('bracketViewport')).before(views);
        }
        views.hidden = false;
        views.querySelectorAll('button').forEach(button => button.setAttribute('aria-pressed',
            String(button.dataset.graphView === (stageView() ? 'stages' : 'scheme'))));
    }

    function headerOffset() {
        const header = document.querySelector('header');
        const position = header && getComputedStyle(header).position;
        const height = position === 'fixed' || position === 'sticky' ? header.offsetHeight : 0;
        host?.style.setProperty('--graph-header-offset', height + 'px');
        if (tabs) tabs.style.top = height + 'px';
    }
    function selectStage(stage) {
        selectedStage = stage;
        try { sessionStorage.setItem(preference, stage); } catch { /* Не блокируем просмотр. */ }
        applyMode(latestData.matches);
        window.dispatchEvent(new Event('playoff-graph-layout'));
    }
    function applyMode(matches) {
        if (television) {
            host.classList.remove('graph-mobile');
            host.setAttribute('role', 'group');
            host.setAttribute('aria-label', copy.graphTitle);
            host.querySelectorAll('[data-graph-stage]').forEach(node => { node.hidden = false; });
            return;
        }
        viewControls();
        const compact = stageView();
        const available = stages.filter(stage => matches.some(match => match.stage === stage));
        if (!available.includes(selectedStage)) selectedStage = available[0];
        if (!tabs) {
            tabs = element('nav', null, 'graph-stage-tabs');
            tabs.setAttribute('role', 'tablist');
            tabs.setAttribute('aria-label', copy.graphTitle);
            (admin ? host.parentElement : document.getElementById('bracketViewport')).before(tabs);
        }
        if (tabsKey !== available.join(':')) {
            tabsKey = available.join(':');
            tabs.replaceChildren();
            available.forEach((stage, index) => {
                const short = {ROUND_OF_16:'1/8', QUARTER_FINAL:'1/4', SEMI_FINAL:'1/2', FINAL:copy.graphFinal};
                const button = element('button', short[stage]);
                button.type = 'button';
                button.id = (admin ? 'admin-' : 'public-') + 'graph-tab-' + stage;
                button.dataset.graphSelectStage = stage;
                button.setAttribute('role', 'tab');
                button.setAttribute('aria-label', label(stage));
                button.setAttribute('aria-controls', host.id);
                button.addEventListener('click', () => { selectStage(stage); host.scrollIntoView({block:'start', behavior:'smooth'}); });
                button.addEventListener('keydown', event => {
                    const next = event.key === 'ArrowRight' ? (index + 1) % available.length
                        : event.key === 'ArrowLeft' ? (index + available.length - 1) % available.length
                        : event.key === 'Home' ? 0 : event.key === 'End' ? available.length - 1 : -1;
                    if (next < 0) return;
                    event.preventDefault();
                    selectStage(available[next]);
                    tabs.querySelector('[data-graph-select-stage="' + available[next] + '"]').focus();
                });
                tabs.append(button);
            });
        }
        tabs.hidden = !compact;
        host.classList.toggle('graph-mobile', compact);
        root.classList.add('has-compact-playoff');
        const viewport = admin ? host.parentElement : document.getElementById('bracketViewport');
        viewport.classList.toggle('graph-compact-viewport', compact);
        const section = admin ? viewport.parentElement : viewport.closest('.section-card');
        section?.classList.toggle('graph-compact-section', compact);
        if (!admin) host.parentElement.classList.toggle('graph-compact-stage', compact);
        host.querySelectorAll('[data-graph-stage]').forEach(node => { node.hidden = compact && node.dataset.graphStage !== selectedStage; });
        tabs.querySelectorAll('button').forEach(button => {
            button.setAttribute('aria-selected', String(button.dataset.graphSelectStage === selectedStage));
            button.tabIndex = button.dataset.graphSelectStage === selectedStage ? 0 : -1;
        });
        host.setAttribute('role', compact ? 'tabpanel' : 'group');
        host.setAttribute('aria-label', compact ? label(selectedStage) : copy.graphTitle);
        headerOffset();
    }
    function reveal(id) {
        if (!stageView() || !latestData || !host) return false;
        const match = latestData.matches.find(match => match.matchId === Number(id));
        if (!match) return false;
        selectStage(match.stage);
        const target = host.querySelector('[data-graph-match="' + id + '"]');
        target.tabIndex = -1;
        target.focus({preventScroll:true});
        target.scrollIntoView({block:'start', behavior:'smooth'});
        target.classList.add('playoff-source-highlight');
        setTimeout(() => target.classList.remove('playoff-source-highlight'), 2400);
        return true;
    }
    function captureView() {
        if (!stageView() || !host) return;
        pendingScroll = {left:window.scrollX, top:window.scrollY};
        const viewport = admin ? host.parentElement : document.getElementById('bracketViewport');
        viewport.style.minHeight = viewport.getBoundingClientRect().height + 'px';
    }

    function element(tag, text, className) {
        const node = document.createElement(tag);
        if (text != null) node.textContent = text;
        if (className) node.className = className;
        return node;
    }
    function team(team) { return team ? (team.number == null ? '' : '№' + team.number + ' ') + team.name : copy.graphWaiting; }
    function label(stage) { return copy[{ROUND_OF_16:'graphRound16',QUARTER_FINAL:'graphQuarter',SEMI_FINAL:'graphSemi',FINAL:'graphFinal'}[stage]]; }
    function jump(id, form = false) {
        if (!form && reveal(id)) return;
        const target = document.getElementById((admin ? 'pmatch-' : 'playoff-match-') + id)
            || document.getElementById('queue-match-' + id) || document.getElementById('queued-match-' + id);
        if (!target) return;
        for (let parent = target.parentElement; parent; parent = parent.parentElement) if (parent.tagName === 'DETAILS') parent.open = true;
        if (!admin) window.BracketZoomExport?.reveal?.(target);
        target.tabIndex = -1;
        target.focus({preventScroll:true});
        const scrollTarget = !admin && document.getElementById('bracketContent')?.contains(target)
            ? document.getElementById('bracketViewport') : target;
        scrollTarget.scrollIntoView({behavior:'smooth', block:'center'});
        target.classList.add('playoff-source-highlight');
        setTimeout(() => target.classList.remove('playoff-source-highlight'), 2400);
    }
    function anchor(id, title, form = false) {
        const link = element('a', title);
        link.href = '#' + (admin ? 'pmatch-' : 'playoff-match-') + id;
        link.addEventListener('click', event => { event.preventDefault(); jump(id, form); });
        return link;
    }
    function prepare() {
        if (admin) {
            if (!host) {
                const section = element('section', null, 'playoff-graph-section');
                section.append(element('h3', copy.graphTitle));
                const scroll = element('div', null, 'playoff-graph-scroll');
                scroll.tabIndex = 0;
                scroll.setAttribute('aria-label', copy.graphTitle);
                host = element('div', null, 'playoff-graph');
                host.id = 'adminPlayoffGraph';
                scroll.append(host);
                section.append(scroll);
                root.after(section);
            }
        } else host = document.getElementById('bracketContent');
        if (host && !watchingDetails) {
            watchingDetails = true;
            host.addEventListener('toggle', event => {
                if (event.target.tagName === 'DETAILS' && latestData) requestAnimationFrame(reflow);
            }, true);
        }
        return host;
    }
    function reflow() {
        if (!host || !latestData || stageView()) return;
        const matches = latestData.matches.filter(match => stages.includes(match.stage));
        const ids = new Set(matches.map(match => match.matchId));
        const links = latestData.transitions.filter(link => ids.has(link.sourceMatchId) && ids.has(link.destinationMatchId));
        const cards = [...host.querySelectorAll('.graph-positioned')];
        const height = Math.max(television ? 0 : 140, ...cards.map(card => card.offsetHeight));
        positions = layout(matches, links, height);
        cards.forEach(card => { card.style.top = positions.get(Number(card.dataset.graphMatch)).y + 'px'; });
        host.style.height = Math.max(...[...positions.values()].map(position => position.y)) + height + 28 + 'px';
        host.querySelector('.graph-connectors')?.remove();
        host.prepend(connections(host, links, parseFloat(host.style.width), parseFloat(host.style.height)));
        window.dispatchEvent(new Event('playoff-graph-layout'));
    }
    function layout(matches, links, cardHeight) {
        const key = JSON.stringify([matches.map(m => [m.matchId, m.stage]).sort((a,b) => a[0]-b[0]),
            links.map(l => [l.sourceMatchId,l.destinationMatchId,l.destinationSlot,l.state]).sort((a,b)=>a[0]-b[0])]);
        const geometryKey = key + ':' + cardHeight + (television ? ':' + televisionGeometry(matches).width : '');
        if (geometryKey === signature) return positions;
        signature = geometryKey;
        const incoming = new Map(matches.map(m => [m.matchId, links.filter(l => l.destinationMatchId === m.matchId)
            .sort((a,b)=>a.destinationSlot-b.destinationSlot)]));
        const indexed = new Map(matches.map(m => [m.matchId,m]));
        const result = new Map();
        const ordered = new Map(stages.map(stage=>[stage,[]]));
        const visited = new Set();
        function visit(id) {
            if (visited.has(id)) return;
            visited.add(id);
            const match=indexed.get(id);
            ordered.get(match.stage).push(id);
            incoming.get(id).forEach(link=>{ if(indexed.has(link.sourceMatchId)) visit(link.sourceMatchId); });
        }
        [...matches].sort((a,b)=>stages.indexOf(b.stage)-stages.indexOf(a.stage) || a.matchId-b.matchId).forEach(m=>visit(m.matchId));
        if (television) return televisionLayout(ordered, incoming, result, cardHeight, matches);
        const leafCount=Math.max(...[...ordered.values()].map(ids=>ids.length));
        for(const stage of stages) {
            const column=ordered.get(stage);
            let previous=-Infinity;
            column.forEach((id,index)=>{
                const children=incoming.get(id).map(link=>result.get(link.sourceMatchId)).filter(Boolean);
                const fallback=58+((index+.5)*leafCount/column.length-.5)*(cardHeight+28);
                const center=children.length ? (Math.min(...children.map(p=>p.y))+Math.max(...children.map(p=>p.y)))/2 : fallback;
                const y=Math.max(center,previous+cardHeight+28);
                result.set(id,{x:stages.indexOf(stage)*352+20,y}); previous=y;
            });
        }
        return result;
    }
    function televisionGeometry(matches) {
        const first = Math.min(...matches.map(match => stages.indexOf(match.stage)));
        const last = Math.max(...matches.map(match => stages.indexOf(match.stage)));
        const columns = (last - first) * 2 + 1;
        const width = Math.max(1, document.getElementById('bracketViewport').clientWidth - 16);
        const gap = 14;
        return {first,last,columns,width,gap,cardWidth:(width - gap * (columns - 1)) / columns};
    }
    function televisionLayout(ordered, incoming, result, height, matches) {
        const geometry = televisionGeometry(matches);
        const rows = Math.max(1, ...[...ordered.values()].map(ids => Math.ceil(ids.length / 2)));
        for (const stage of stages) {
            const column = ordered.get(stage);
            const half = Math.ceil(column.length / 2);
            const previous = [-Infinity, -Infinity];
            column.forEach((id, index) => {
                const final = stages.indexOf(stage) === geometry.last;
                const right = !final && index >= half;
                const groupSize = right ? column.length - half : half;
                const localIndex = right ? index - half : index;
                const rank = stages.indexOf(stage) - geometry.first;
                const x = (final ? geometry.columns / 2 - .5 : right ? geometry.columns - 1 - rank : rank) * (geometry.cardWidth + geometry.gap);
                const children = incoming.get(id).map(link => result.get(link.sourceMatchId)).filter(Boolean);
                const fallback = 28 + ((localIndex + .5) * rows / groupSize - .5) * (height + 10);
                const center = children.length ? (Math.min(...children.map(p => p.y)) + Math.max(...children.map(p => p.y))) / 2 : final ? 28 + (rows - 1) * (height + 10) / 2 : fallback;
                const branch = right ? 1 : 0;
                const y = Math.max(center, previous[branch] + height + 10);
                previous[branch] = y;
                result.set(id, {x,y});
            });
        }
        return result;
    }
    function compact(match, data) {
        const card = element('article', null, 'playoff-graph-card');
        card.dataset.graphMatch = match.matchId;
        if (television) card.style.setProperty('width', televisionGeometry(data.matches).cardWidth + 'px', 'important');
        card.setAttribute('aria-label', label(match.stage) + ' · ' + copy.matchLabel + match.number);
        const header = element('div', null, 'graph-meta');
        header.append(element('span', match.court == null ? copy.unassigned : copy.graphCourt + ' ' + match.court));
        if (admin) header.append(iconLink(match.matchId, copy.graphOpen, '↗', true));
        else {
            card.dataset.playoffMatch = match.matchId;
            card.dataset.stage = match.stage;
            card.dataset.team1Id = match.first?.id ?? '';
            card.dataset.team2Id = match.second?.id ?? '';
        }
        card.append(header);
        for (const [slot, member, games] of [[1,match.first,match.firstGames],[2,match.second,match.secondGames]]) {
            const row = element('div', null, 'graph-team');
            row.dataset.graphSlot = slot;
            const direct=(data.direct || []).find(bye=>bye.destinationMatchId===match.matchId && bye.destinationSlot===slot);
            const incoming=data.transitions.find(link=>link.destinationMatchId===match.matchId && link.destinationSlot===slot);
            const source=data.matches.find(source=>source.matchId===incoming?.sourceMatchId);
            const title=member ? team(member) : direct ? team(direct.team) : source ? copy.source+source.number : copy.graphWaiting;
            const name = element('div', null, 'graph-team-name');
            const teamLabel = element('span', null, 'graph-team-label');
            if (television && member) {
                if (member.number != null) teamLabel.append(element('b', '№' + member.number, 'tv-team-number'));
                const players = member.players?.length ? member.players.map(player => player.name) : member.name.split(' / ');
                players.forEach(player => teamLabel.append(element('span', player, 'tv-player')));
            } else teamLabel.textContent = title;
            name.append(teamLabel);
            if (direct) name.append(element('small', copy.graphDirect + (direct.state === 'CONFIRMED' ? '' :
                ' · ' + (direct.state === 'PRELIMINARY' ? copy.badgePreliminary : copy.badgeUnknown)), 'graph-direct'));
            const score = element('strong', match.completed ? games : '—', 'graph-score');
            if (match.completed && games > (slot === 1 ? match.secondGames : match.firstGames)) row.classList.add('graph-winner');
            row.append(name, score);
            card.append(row);
        }
        return card;
    }
    function iconLink(id, title, symbol, form = false) {
        const link = anchor(id, symbol, form);
        link.className = 'graph-jump';
        link.setAttribute('aria-label', title);
        link.title = title;
        return link;
    }
    function draw(data) {
        if (!Array.isArray(data.matches)) return;
        const matches = data.matches.filter(m=>stages.includes(m.stage));
        if (!matches.length) {
            if (host) host.hidden = true;
            if (tabs) tabs.hidden = true;
            if (views) views.hidden = true;
            latestData = undefined;
            return;
        }
        if (!prepare()) return;
        latestData = data;
        const pageScroll = pendingScroll || {left:window.scrollX, top:window.scrollY};
        if (stageView()) host.style.minHeight = host.getBoundingClientRect().height + 'px';
        host.hidden = false;
        const ids = new Set(matches.map(m=>m.matchId));
        const links = data.transitions.filter(l=>ids.has(l.sourceMatchId) && ids.has(l.destinationMatchId)
            && stages.indexOf(data.matches.find(m=>m.matchId===l.destinationMatchId).stage)
                === stages.indexOf(data.matches.find(m=>m.matchId===l.sourceMatchId).stage)+1);
        if (!admin) {
            nodes.clear();
            const originals = new Map([...host.querySelectorAll('[data-playoff-match]')].map(card=>[Number(card.dataset.playoffMatch),card]));
            matches.forEach(m=>{ if (originals.has(m.matchId)) nodes.set(m.matchId,originals.get(m.matchId)); });
        }
        const scroll = host.parentElement;
        const savedScroll = [scroll.scrollLeft,scroll.scrollTop];
        const active = host.contains(document.activeElement) ? document.activeElement?.getAttribute('href') : null;
        host.classList.add('playoff-graph');
        host.classList.remove('graph-mobile');
        host.replaceChildren();
        const columns = [...new Set(matches.map(m=>m.stage))];
        for (const stage of columns) {
            const title = element('h4',label(stage),'graph-stage-title');
            title.style.left = stages.indexOf(stage)*352+20+'px';
            title.dataset.graphStage = stage;
            host.append(title);
        }
        for (const match of [...matches].sort((a,b) => stages.indexOf(a.stage)-stages.indexOf(b.stage) || a.matchId-b.matchId)) {
            const card = compact(match, data);
            if (!admin && nodes.has(match.matchId)) {
                nodes.get(match.matchId).querySelectorAll('.playoff-opponent-info').forEach(info => card.append(info));
            }
            card.dataset.graphMatch = match.matchId;
            card.dataset.graphStage = match.stage;
            if (!admin && !card.id) card.id = 'playoff-match-' + match.matchId;
            card.classList.add('graph-positioned');
            card.querySelectorAll('[data-graph-related]').forEach(n=>n.remove());
            const related = element('nav',null,'graph-related');
            related.dataset.graphRelated = '';
            related.setAttribute('aria-label',copy.graphPath);
            links.filter(l=>l.destinationMatchId===match.matchId).forEach(link=>{
                const source = data.matches.find(m=>m.matchId===link.sourceMatchId);
                const title = (link.state === 'PRELIMINARY' ? copy.badgePreliminary+' · ' : '') + copy.graphFrom + ' ' + label(source.stage) + ' · '+copy.matchLabel+source.number;
                related.append(iconLink(source.matchId,title,'←'));
            });
            links.filter(l=>l.sourceMatchId===match.matchId).forEach(link=>{
                const destination=data.matches.find(m=>m.matchId===link.destinationMatchId);
                related.append(iconLink(destination.matchId,(link.state==='PRELIMINARY'?copy.badgePreliminary+' · ':'')+copy.graphNext+' '+label(destination.stage)+' · '+copy.matchLabel+destination.number,'→'));
            });
            card.querySelector('.graph-meta').append(related);
            host.append(card);
        }
        const cardHeight = Math.max(television ? 0 : 140, ...[...host.querySelectorAll('.graph-positioned')].map(card => card.offsetHeight));
        positions = layout(matches, links, cardHeight);
        const orderedCards = [...host.querySelectorAll('.graph-positioned')].sort((a,b) =>
            stages.indexOf(a.dataset.graphStage)-stages.indexOf(b.dataset.graphStage) || positions.get(Number(a.dataset.graphMatch)).y-positions.get(Number(b.dataset.graphMatch)).y);
        orderedCards.forEach(card => {
            const position = positions.get(Number(card.dataset.graphMatch));
            card.style.left = position.x+'px'; card.style.top = position.y+'px';
            host.append(card);
        });
        const width=television ? televisionGeometry(matches).width : (Math.max(...matches.map(m=>stages.indexOf(m.stage)))+1)*352+20;
        const height=Math.max(...[...positions.values()].map(p=>p.y))+cardHeight+(television ? 4 : 28);
        if (television) {
            const geometry = televisionGeometry(matches);
            host.querySelectorAll('.graph-stage-title').forEach(title => {
                const rank = stages.indexOf(title.dataset.graphStage) - geometry.first;
                title.style.left = rank * (geometry.cardWidth + geometry.gap) + 'px';
                title.style.width = geometry.cardWidth + 'px';
                if (stages.indexOf(title.dataset.graphStage) !== geometry.last) {
                    const mirror = title.cloneNode(true);
                    mirror.style.left = (geometry.columns - 1 - rank) * (geometry.cardWidth + geometry.gap) + 'px';
                    host.append(mirror);
                }
            });
        }
        host.style.width=width+'px'; host.style.height=height+'px';
        applyMode(matches);
        host.querySelector('.graph-connectors')?.remove();
        host.prepend(connections(host, links, width, height));

        scroll.scrollLeft=savedScroll[0];scroll.scrollTop=savedScroll[1];
        if (active) [...host.querySelectorAll('a')].find(link=>link.getAttribute('href')===active)?.focus({preventScroll:true});
        window.dispatchEvent(new Event('playoff-graph-layout'));
        if (stageView()) {
            host.style.minHeight = '';
            const viewport = admin ? host.parentElement : document.getElementById('bracketViewport');
            viewport.style.minHeight = '';
            if (copy.context === 'television') window.scrollTo(pageScroll.left, pageScroll.top);
            else window.scrollTo({...pageScroll, behavior:'instant'});
        }
        pendingScroll = undefined;
    }
    function connections(canvas, links, width, height) {
        const svg=document.createElementNS('http://www.w3.org/2000/svg','svg');
        svg.classList.add('graph-connectors');
        svg.setAttribute('width',width);svg.setAttribute('height',height);svg.setAttribute('aria-hidden','true');
        for (const link of links) {
            const a=positions.get(link.sourceMatchId),b=positions.get(link.destinationMatchId);
            const sourceCard=canvas.querySelector(`[data-graph-match="${link.sourceMatchId}"]`);
            const destinationCard=canvas.querySelector(`[data-graph-match="${link.destinationMatchId}"]`);
            const sourceHeight=sourceCard.offsetHeight, destinationHeight=destinationCard.offsetHeight;
            const slot=destinationCard.querySelector(`[data-graph-slot="${link.destinationSlot}"]`);
            const hostRect=canvas.getBoundingClientRect();
            const scale=hostRect.width/width || 1;
            const slotRect=slot?.getBoundingClientRect();
            const sy=a.y+sourceHeight/2,dy=slotRect?.height ? (slotRect.top-hostRect.top+slotRect.height/2)/scale : b.y+destinationHeight*(link.destinationSlot===1?.33:.66);
            const path=document.createElementNS(svg.namespaceURI,'path');
            if (television) {
                const right = b.x > a.x;
                const start = a.x + (right ? sourceCard.offsetWidth : 0);
                const end = b.x + (right ? 0 : destinationCard.offsetWidth);
                const middle = (start + end) / 2;
                path.setAttribute('d',`M ${start} ${sy} H ${middle} V ${dy} H ${end}`);
            } else path.setAttribute('d',`M ${a.x+296} ${sy} H ${a.x+320} V ${dy} H ${b.x}`);
            path.setAttribute('class',link.state==='PRELIMINARY'?'graph-line preliminary':'graph-line');
            path.dataset.graphSource=link.sourceMatchId;path.dataset.graphDestination=link.destinationMatchId;
            path.dataset.graphDestinationSlot=link.destinationSlot;path.dataset.state=link.state;
            svg.append(path);
        }
        return svg;
    }
    function prepareExport(clone) {
        if (!latestData) return;
        clone.classList.remove('graph-mobile');
        clone.style.minHeight = '';
        clone.querySelectorAll('[data-graph-stage]').forEach(node => { node.hidden = false; });
        const ids = new Set(latestData.matches.map(match => match.matchId));
        const links = latestData.transitions.filter(link => ids.has(link.sourceMatchId) && ids.has(link.destinationMatchId));
        clone.querySelector('.graph-connectors')?.remove();
        clone.prepend(connections(clone, links, parseFloat(clone.style.width), parseFloat(clone.style.height)));
    }
    const viewportChanged = () => { if (latestData) draw(latestData); };
    if (mobile.addEventListener) mobile.addEventListener('change', viewportChanged);
    else mobile.addListener(viewportChanged);
    window.addEventListener('resize', () => { if (stageView()) headerOffset(); });
    window.PlayoffBracket = {render:draw, reveal, captureView, prepareExport};
})();
