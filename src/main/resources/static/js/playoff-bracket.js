(() => {
    const root = document.getElementById('playoffOpponentSources');
    if (!root) return;
    const copy = root.dataset;
    const admin = copy.admin === 'true';
    const stages = ['ROUND_OF_16', 'QUARTER_FINAL', 'SEMI_FINAL', 'FINAL'];
    let host;
    let signature;
    let positions = new Map();
    const nodes = new Map();
    const mobile = window.matchMedia('(max-width:768px)');
    const preference = 'playoff-graph-stage:' + copy.url;
    let selectedStage;
    let latestData;
    let tabs;
    let tabsKey;
    let pendingScroll;
    try { selectedStage = sessionStorage.getItem(preference); } catch { /* Выбор работает и без хранилища. */ }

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
        tabs.hidden = !mobile.matches;
        host.classList.toggle('graph-mobile', mobile.matches);
        root.classList.toggle('has-compact-playoff', mobile.matches);
        const viewport = admin ? host.parentElement : document.getElementById('bracketViewport');
        viewport.classList.toggle('graph-compact-viewport', mobile.matches);
        const section = admin ? viewport.parentElement : viewport.closest('.section-card');
        section?.classList.toggle('graph-compact-section', mobile.matches);
        if (!admin) host.parentElement.classList.toggle('graph-compact-stage', mobile.matches);
        host.querySelectorAll('[data-graph-stage]').forEach(node => { node.hidden = mobile.matches && node.dataset.graphStage !== selectedStage; });
        tabs.querySelectorAll('button').forEach(button => {
            button.setAttribute('aria-selected', String(button.dataset.graphSelectStage === selectedStage));
            button.tabIndex = button.dataset.graphSelectStage === selectedStage ? 0 : -1;
        });
        host.setAttribute('role', mobile.matches ? 'tabpanel' : 'group');
        host.setAttribute('aria-label', mobile.matches ? label(selectedStage) : copy.graphTitle);
        headerOffset();
    }
    function reveal(id) {
        if (!mobile.matches || !latestData || !host) return false;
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
        if (!mobile.matches || !host) return;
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
        return host;
    }
    function layout(matches, links, cardHeight) {
        const key = JSON.stringify([matches.map(m => [m.matchId, m.stage]).sort((a,b) => a[0]-b[0]),
            links.map(l => [l.sourceMatchId,l.destinationMatchId,l.destinationSlot,l.state]).sort((a,b)=>a[0]-b[0])]);
        if (key === signature) return positions;
        signature = key;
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
    function compact(match, data) {
        const card = element('article', null, 'playoff-graph-card');
        card.dataset.graphMatch = match.matchId;
        card.append(element('div', copy.matchLabel + match.number + ' · ' + copy.sourcecourt + ': ' + (match.court ?? copy.unassigned), 'graph-meta'));
        for (const [slot, member, games] of [[1,match.first,match.firstGames],[2,match.second,match.secondGames]]) {
            const row = element('div', null, 'graph-team');
            row.dataset.graphSlot = slot;
            const direct=(data.direct || []).find(bye=>bye.destinationMatchId===match.matchId && bye.destinationSlot===slot);
            const incoming=data.transitions.find(link=>link.destinationMatchId===match.matchId && link.destinationSlot===slot);
            const source=data.matches.find(source=>source.matchId===incoming?.sourceMatchId);
            const title=member ? team(member) : direct ? team(direct.team) : source ? copy.source+source.number : copy.graphWaiting;
            row.append(element('span',title),element('strong',match.completed ? games : ''));
            card.append(row);
        }
        card.append(anchor(match.matchId, admin ? copy.graphOpen : copy.graphMatch, admin));
        return card;
    }
    function draw(data) {
        if (!Array.isArray(data.matches)) return;
        const matches = data.matches.filter(m=>stages.includes(m.stage));
        if (!matches.length) {
            if (host) host.hidden = true;
            if (tabs) tabs.hidden = true;
            latestData = undefined;
            return;
        }
        if (!prepare()) return;
        latestData = data;
        const pageScroll = pendingScroll || {left:window.scrollX, top:window.scrollY};
        if (mobile.matches) host.style.minHeight = host.getBoundingClientRect().height + 'px';
        host.hidden = false;
        const ids = new Set(matches.map(m=>m.matchId));
        const links = data.transitions.filter(l=>ids.has(l.sourceMatchId) && ids.has(l.destinationMatchId)
            && stages.indexOf(data.matches.find(m=>m.matchId===l.destinationMatchId).stage)
                === stages.indexOf(data.matches.find(m=>m.matchId===l.sourceMatchId).stage)+1);
        const cardHeight = admin ? 290 : data.waiting.length ? 540 : 340;
        positions = layout(matches, links, cardHeight);
        if (!admin) {
            nodes.clear();
            const originals = new Map([...host.querySelectorAll('[data-playoff-match]')].map(card=>[Number(card.dataset.playoffMatch),card]));
            matches.forEach(m=>{ if (originals.has(m.matchId)) nodes.set(m.matchId,originals.get(m.matchId)); });
        }
        const scroll = host.parentElement;
        const savedScroll = [scroll.scrollLeft,scroll.scrollTop];
        const active = host.contains(document.activeElement) ? document.activeElement?.getAttribute('href') : null;
        host.classList.add('playoff-graph');
        host.replaceChildren();
        const columns = [...new Set(matches.map(m=>m.stage))];
        for (const stage of columns) {
            const title = element('h4',label(stage),'graph-stage-title');
            title.style.left = stages.indexOf(stage)*352+20+'px';
            title.dataset.graphStage = stage;
            host.append(title);
        }
        for (const match of [...matches].sort((a,b) => stages.indexOf(a.stage)-stages.indexOf(b.stage) || positions.get(a.matchId).y-positions.get(b.matchId).y)) {
            const card = !admin && nodes.has(match.matchId) ? nodes.get(match.matchId) : compact(match, data);
            card.dataset.graphMatch = match.matchId;
            card.dataset.graphStage = match.stage;
            if (!admin && !card.id) card.id = 'playoff-match-' + match.matchId;
            card.classList.add('graph-positioned');
            card.style.left = positions.get(match.matchId).x+'px';
            card.style.top = positions.get(match.matchId).y+'px';
            card.querySelectorAll('[data-graph-related]').forEach(n=>n.remove());
            const related = element('nav',null,'graph-related');
            related.dataset.graphRelated = '';
            related.setAttribute('aria-label',copy.graphPath);
            links.filter(l=>l.destinationMatchId===match.matchId).forEach(link=>{
                const source = data.matches.find(m=>m.matchId===link.sourceMatchId);
                const title = (link.state === 'PRELIMINARY' ? copy.badgePreliminary+' · ' : '') + copy.graphFrom + ' ' + label(source.stage) + ' · '+copy.matchLabel+source.number;
                related.append(anchor(source.matchId,title));
            });
            links.filter(l=>l.sourceMatchId===match.matchId).forEach(link=>{
                const destination=data.matches.find(m=>m.matchId===link.destinationMatchId);
                related.append(anchor(destination.matchId,(link.state==='PRELIMINARY'?copy.badgePreliminary+' · ':'')+copy.graphNext+' '+label(destination.stage)+' · '+copy.matchLabel+destination.number));
            });
            if (match.stage !== 'FINAL' && !links.some(l=>l.sourceMatchId===match.matchId)) related.append(element('span',copy.graphWaiting));
            for (const bye of data.direct || []) if (bye.destinationMatchId===match.matchId) related.append(element('span',
                team(bye.team)+' · '+copy.graphDirect+(bye.state==='CONFIRMED'?'':' · '+(bye.state==='PRELIMINARY'?copy.badgePreliminary:copy.badgeUnknown)),'graph-direct'));
            card.append(related);
            host.append(card);
        }
        const width=(Math.max(...matches.map(m=>stages.indexOf(m.stage)))+1)*352+20;
        const height=Math.max(...[...positions.values()].map(p=>p.y))+cardHeight+28;
        host.style.width=width+'px'; host.style.height=height+'px';
        applyMode(matches);
        host.querySelector('.graph-connectors')?.remove();
        host.prepend(connections(host, links, width, height));

        scroll.scrollLeft=savedScroll[0];scroll.scrollTop=savedScroll[1];
        if (active) [...host.querySelectorAll('a')].find(link=>link.getAttribute('href')===active)?.focus({preventScroll:true});
        window.dispatchEvent(new Event('playoff-graph-layout'));
        if (mobile.matches) {
            host.style.minHeight = '';
            const viewport = admin ? host.parentElement : document.getElementById('bracketViewport');
            viewport.style.minHeight = '';
            window.scrollTo({...pageScroll, behavior:'instant'});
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
            const slot=destinationCard.querySelector(admin ? `[data-graph-slot="${link.destinationSlot}"]` : link.destinationSlot===1?'.team-left':'.team-right');
            const hostRect=canvas.getBoundingClientRect();
            const scale=hostRect.width/width || 1;
            const slotRect=slot?.getBoundingClientRect();
            const sy=a.y+sourceHeight/2,dy=slotRect?.height ? (slotRect.top-hostRect.top+slotRect.height/2)/scale : b.y+destinationHeight*(link.destinationSlot===1?.33:.66);
            const path=document.createElementNS(svg.namespaceURI,'path');
            path.setAttribute('d',`M ${a.x+296} ${sy} H ${a.x+320} V ${dy} H ${b.x}`);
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
    mobile.addEventListener('change', () => { if (latestData) draw(latestData); });
    window.addEventListener('resize', () => { if (mobile.matches) headerOffset(); });
    window.PlayoffBracket = {render:draw, reveal, captureView, prepareExport};
})();
