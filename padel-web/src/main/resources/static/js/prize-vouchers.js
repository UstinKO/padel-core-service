(() => {
    'use strict';
    const root = document.getElementById('pv');
    if (!root) return;
    const view = root.querySelector('[data-content]');
    const status = root.querySelector('.status');
    const tr = Object.fromEntries([...root.querySelectorAll('[data-key]')].map(n => [n.dataset.key, n.textContent]));
    const t = key => Object.hasOwn(tr,key) ? tr[key] : tr.failed;
    const escape = value => String(value ?? '').replace(/[&<>"']/g, c =>
        ({'&':'&amp;', '<':'&lt;', '>':'&gt;', '"':'&quot;', "'":'&#39;'}[c]));
    const money = (n,lang=document.documentElement.lang) => new Intl.NumberFormat(({ru:'ru-RU',en:'en-US',es:'es-AR'})[lang] || 'es-AR', {maximumFractionDigits:2}).format(n) + ' ARS';
    const date = d => d.split('-').reverse().join('.');
    const trophy = '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" aria-hidden="true"><path d="M6 3h12v5a6 6 0 0 1-12 0zM6 5H2v2q0 5 6 5M18 5h4v2q0 5-6 5M12 14v6M7 21h10"/></svg>';
    const arrow = '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" aria-hidden="true"><path d="M4 12h15m-6-6 6 6-6 6"/></svg>';
    const button = (action, label, css='') => '<button type="button" data-action="'+action+'" class="'+css+'">'+label+'</button>';
    const options = (items, current, label=t) => items.map(key => '<option value="'+key+'"'+
        (current === key ? ' selected' : '')+'>'+label(key)+'</option>').join('');
    const warning = key => '<div class="notice">'+t(key)+'</div>';
    const url = root.dataset.url;
    async function api(path, body) {
        const response = await fetch(url + path, {
            method:body ? 'POST' : 'GET', credentials:'same-origin', cache:'no-store',
            headers:{Accept:'application/json', 'Content-Type':'application/json'},
            body:body ? JSON.stringify(body) : undefined
        });
        if (response.redirected || !response.headers.get('Content-Type')?.includes('json')) throw Error('failed');
        const data = await response.json();
        if (!response.ok) throw Error(Object.hasOwn(tr, data.code) ? data.code : 'failed');
        return data;
    }
    function initial() {
        return {kind:'NONE',amount:'',basis:'TEAM',extra:''};
    }
    function download(path, label) {
        return '<a download href="'+escape(url+path)+'">'+label+'</a>';
    }
    const authError = code => ['SESSION_REQUIRED','CSRF_INVALID','ACCESS_DENIED'].includes(code);
    function block(reason) {
        clearTimeout(timer);
        ++epoch;
        messages.clear();
        context = review = prepared = confirming = selected = action = replacement = undefined;
        register = {entries:[],history:[]};
        report = {options:[],history:[]};
        mode='blocked';
        error=reason;
        notice();
        draw();
    }
    async function deliveries() {
        try {
            return await api('/deliveries');
        } catch (e) {
            if (authError(e.message)) throw e;
            return {options:[],history:[],unavailable:true};
        }
    }
    const attempts = (code,purpose) => report.history.filter(a=>a.code===code && a.purpose===purpose);
    function delivery(entry) {
        const {code, line, snapshot} = entry.document;
        if (report.unavailable) return warning('failed');
        const available = report.options.find(o=>o.code===code);
        const last = attempts(code,'DOCUMENT')[0];
        const manual = attempts(code,'WHATSAPP')[0];
        const botLocked = last && ['UNKNOWN','SENT'].includes(last.state);
        const stale = !context?.enabled || context.today > snapshot.expires || entry.used ||
            !context.podium.winners.some(w=>w.slot===line.winner.slot && w.playerId===line.winner.playerId &&
                w.place===line.winner.place && w.name===line.winner.name);
        const state = last ? t(last.state) : !report.botEnabled ? t('unavailable') :
            !available?.telegram ? t('noBot') : t('notSent');
        const title = '<div class="hint">'+t('TELEGRAM')+' · '+state+'</div>';
        if (confirming) return title+'<div class="panel"><b>'+escape(line.winner.name)+'</b><p>'+t('checkSend')+
            '</p><div class="actions">'+button('cancel',t('back'))+button('send',t('confirmSend'),'primary')+'</div></div>';
        const bot = !stale && available?.telegram && !botLocked ? button('telegram',t('deliver'),'primary') : '';
        const chat = !stale && available?.whatsapp && !['UNKNOWN'].includes(last?.state) ?
            (prepared?.code===code ? '<a data-chat target="_blank" rel="noopener noreferrer" href="https://wa.me/'+prepared.phone+
                '?text='+encodeURIComponent(prepared.text)+'">'+t('goChat')+'</a>' : button('whatsapp',t('viaChat'))) : '';
        return title+(bot || chat ? '<div class="actions">'+bot+chat+'</div>':'')+
            (chat ? '<small>'+t('manual')+'</small>':'')+(manual ? '<small>WhatsApp · '+t('PREPARED')+'</small>':'');
    }

    function deliveryLog() {
        if (!report.history.length) return '';
        return '<details class="panel"><summary>'+t('log')+' · '+report.history.length+'</summary><div class="history">'+
            report.history.map(a=>{
                const doc = register.entries.find(e=>e.document.code===a.code)?.document;
                const channel = a.channel==='NONE'||a.channel===a.purpose ? '' : ' · '+t(a.channel);
                return '<div><b>'+escape(doc?.line.winner.name)+' · '+t(a.purpose)+channel+'</b><small>'+
                    escape(new Date(a.started).toLocaleString())+' · № '+escape(a.code.slice(0,8))+
                    (a.actor ? ' · #'+escape(a.actor):'')+'</small>'+t(a.state)+
                    (a.retryAt ? '<small>'+t('later')+' · '+escape(new Date(a.retryAt).toLocaleString())+'</small>':'')+'</div>';
            }).join('')+'</div></details>';
    }

    async function dispatch(channel) {
        const entry = active()[pick()];
        const code = entry.document.code;
        const text = view.querySelector('[data-message]').value.trim();
        if (!text) { notice('required'); return; }
        if (text.length > 1024) { notice('messageLimit'); return; }
        const run = ++epoch;
        busy=true;
        view.inert=true;
        notice('busy');
        try {
            const response = await api('/'+code+'/'+channel,{request:crypto.randomUUID(),revision:entry.revision,
                attempts:attempts(code,'DOCUMENT').length,text,confirmed:true});
            if (run !== epoch) return;
            if (channel==='whatsapp') {
                if (!/^[1-9][0-9]{7,14}$/.test(response.phone)) throw Error('failed');
                prepared={code,phone:response.phone,text};
                report=await deliveries();
            } else report=response;
            if (run !== epoch) return;
            confirming=false;
            draw();
            notice();
            view.querySelector('[data-chat]')?.focus();
        } finally {
            busy=false;
            view.inert=false;
        }
    }
    function close() { root.close(); }
    let context, register, draft, review, mode, error, request, timer, selected, action;
    let report, replacement, prepared, confirming;
    let epoch = 0, busy = false, messages = new Map();
    const active = () => register.entries.filter(e => !e.revoked);
    const hasHistory = () => register.history.length > 0;
    const isIssued = () => mode === 'issued';
    const isEditing = () => mode === 'edit';
    const lines = () => isIssued() ? active().map(e => e.document.line) : review?.preview.lines || [];
    const pick = () => lines().findIndex(l => l.winner.slot === selected);
    const data = () => isIssued() ? active()[pick()]?.document.snapshot : review?.preview;
    const paired = () => context.podium.winners.length === 4;

    function notice(key) {
        status.textContent = key ? t(key) : '';
        if (key && key !== 'busy' && key !== 'copied') status.setAttribute('role','alert');
        else status.setAttribute('role','status');
    }
    function syncSelection() {
        if (pick() < 0) selected = lines()[0]?.winner.slot;
    }
    function startEdit(original) {
        messages.clear();
        replacement=original;
        draft = {first:initial(), second:initial(), expires:context.expires,
            languages:context.podium.winners.map(p => p.language)};
        if (!paired()) draft.first.basis = draft.second.basis = 'PERSON';
        if (original) {
            const {line,snapshot} = original;
            const placeKey = line.winner.place === 1 ? 'first' : 'second';
            draft[placeKey] = {kind:'VOUCHER',basis:'PERSON',amount:String(line.amount),extra:''};
            draft.expires = snapshot.expires > context.today ? snapshot.expires : context.expires;
            const index = snapshot.podium.winners.findIndex(w=>w.slot===line.winner.slot);
            if (context.podium.winners[index]?.playerId===line.winner.playerId) draft.languages[index]=line.language;
            selected=context.podium.winners[index]?.slot;
        }
        mode = 'edit';
        review = undefined;
        request = undefined;
        draw();
        refresh();
    }
    async function open() {
        const run = ++epoch;
        clearTimeout(timer);
        messages.clear();
        prepared = confirming = replacement = undefined;
        context = review = action = error = selected = undefined;
        busy = false;
        notice();
        if (!root.open) root.showModal();
        view.innerHTML = '<div class="head"><h2 id="pv-title">'+t('busy')+'</h2>'+button('close','×','close')+'</div>';
        try {
            const [roster, result] = await Promise.all([api('/register'), api('').catch(e => ({error:e.message}))]);
            if (run !== epoch) return;
            if (authError(result.error)) return block(result.error);
            const latest = await deliveries();
            if (run !== epoch) return;
            register = roster;
            report = latest;
            if (result.error) error = result.error;
            else {
                context = result;
                if (!context.enabled) error = 'TEMPLATE_DENIED';
            }
            if (active().length || hasHistory()) {
                mode = 'issued';
                syncSelection();
                draw();
            } else if (error) {
                mode = 'blocked';
                draw();
            } else startEdit();
        } catch (e) {
            if (run !== epoch) return;
            block(e.message);
        }
    }
    function payload() {
        const prize = p => ({...p, amount:p.kind === 'CASH' || p.kind === 'VOUCHER' ?
            String(p.amount).replace(/\s/g, '').replace(',', '.') : null});
        return {first:prize(draft.first), second:prize(draft.second), expires:draft.expires, languages:[...draft.languages]};
    }
    function refresh(delay=0) {
        const run = ++epoch;
        clearTimeout(timer);
        review = request = undefined;
        notice();
        const body = payload();
        const invalid = [body.first,body.second].some(p => p.amount !== null &&
            (!/^\d{1,12}(\.\d{1,2})?$/.test(p.amount) || Number(p.amount) <= 0));
        if (replacement && body.expires < replacement.snapshot.expires) {
            update();
            notice('shorten');
            return;
        }
        if (invalid || !body.expires || body.expires <= context.today) {
            update();
            notice('INVALID');
            return;
        }
        update(true);
        timer = setTimeout(async () => {
            try {
                const result = await api(replacement ? '/'+replacement.code+'/replacement/preview' : '/preview', body);
                if (run !== epoch) return;
                if (JSON.stringify(result.preview.podium.winners) !== JSON.stringify(context.podium.winners)
                    || result.preview.podium.revision !== context.podium.revision) throw Error('STALE');
                review = result;
                syncSelection();
                update();
            } catch(e) {
                if (run === epoch) {
                    if (authError(e.message)) return block(e.message);
                    update();
                    notice(e.message);
                    if (e.message === 'STALE') view.querySelector('[data-total]').innerHTML=warning('STALE')+button('retry',t('retry'));
                }
            }
        }, delay);
    }
    function prizePanel(key) {
        const p = draft[key];
        const second = key === 'second';
        const idx = second ? 2 : 1;
        const cash = ['VOUCHER','CASH'].includes(p.kind);
        const extra = key+'Extra';
        return '<section class="panel"><div class="bar"><div class="row"><span class="medal '+key+'">'+trophy+
            '</span><h3>'+t(key)+'</h3></div>'+(!replacement && isEditing() ?
                '<select aria-label="'+t(key)+'" data-field="'+key+'.kind">'+options(['VOUCHER','CASH','OTHER','NONE'],p.kind)+'</select>' :
                '<span class="tag">'+t(p.kind)+'</span>')+'</div>'+
            (isEditing() && cash ? '<div class="inputs"><label>'+t('amount')+'<input inputmode="decimal" autocomplete="off" maxlength="20" data-field="'+key+'.amount" value="'+escape(p.amount)+'"></label>'+
                (paired() && !replacement?'<select aria-label="'+t('TEAM')+' / '+t('PERSON')+'" data-field="'+key+'.basis">'+options(['TEAM','PERSON'],p.basis)+'</select>':'')+'</div>' : '')+
            '<div data-place="'+idx+'"></div>'+
            (isEditing() && !replacement && p.kind !== 'NONE' ? '<details class="extra" '+(p.extra || p.kind === 'OTHER'?'open':'')+'><summary>'+t(p.kind === 'OTHER'?'OTHER':'extras')+'</summary><input aria-label="'+t('extras')+'" id="'+extra+'" data-field="'+key+'.extra" maxlength="160" placeholder="'+t('eg')+'" value="'+escape(p.extra)+'"></details>' :
                (p.extra && p.kind !== 'NONE' ? '<p class="cut">'+escape(p.extra)+'</p>' : ''))+'</section>';
    }
    function choices(place) {
        const rows = lines().filter(l => l.winner.place === place);
        if (!rows.length) {
            const people = (isIssued() ? active()[0]?.document.snapshot.podium : context?.podium)?.winners || [];
            return '<div class="cut">'+people.filter(w=>w.place===place).map(w=>escape(w.name)).join(' · ')+
                '<small>'+t('none')+'</small></div>';
        }
        return '<div class="list">'+rows.map(l => '<button type="button" data-pick="'+escape(l.winner.slot)+'" aria-pressed="'+
            (selected === l.winner.slot)+'"><span class="round"></span><span class="name">'+escape(l.winner.name)+
            (l.winner.playerId == null ? '<small>'+t('guest')+'</small>' : '')+'</span><b>'+money(l.amount)+'</b></button>').join('')+
            (rows.some(l => l.remainder) ? '<small>'+t('remainder')+'</small>' : '')+'</div>';
    }
    function reminder(snapshot) {
        const shift = (day, n) => {
            const [year,month,d] = day.split('-').map(Number);
            const end = new Date(Date.UTC(year,month+n,0)).getUTCDate();
            return new Date(Date.UTC(year,month-1+n,Math.min(d,end))).toISOString().slice(0,10);
        };
        const day = shift(snapshot.expires,-1);
        return snapshot.expires > shift(snapshot.issued,1) && day > snapshot.issued ?
            t('remind')+' · '+date(day)+'<br>'+t(report.remindersEnabled?'plan':'automaticOff') : t('short');
    }
    function greeting(line, snapshot) {
        const {winner,language} = line;
        const key = [winner.slot,winner.playerId,language].join('-');
        const place = language==='es' ? t(winner.place===1?'firstEs':'secondEs') : winner.place;
        const values = {name:winner.name,place,event:snapshot.podium.name,amount:money(line.amount,language),
            date:language==='es' ? date(snapshot.expires).replaceAll('.','/') : date(snapshot.expires)};
        const locale = language[0].toUpperCase()+language[1];
        const pattern = t('greet'+locale);
        const doc = isIssued() ? active()[pick()]?.document : null;
        const instructions = doc ? doc.instructions || doc.terms : review?.instructions?.[pick()];
        const greetingText = pattern.replace(/%(\w+)%/g, (_,key) => values[key]);
        const original = [greetingText,instructions].filter(Boolean).join('\n\n');
        const saved = messages.get(key);
        return saved?.original === original ? saved : {key,original,text:original,request:t('dni'+locale)};
    }
    function messageControls(message) {
        const included = message.text.includes(message.request);
        return '<div class="message-tools"><div class="actions">'+
            button('dni',t(included?'removeDni':'askDni'))+
            (message.text!==message.original?button('restoreMessage',t('restoreMessage')):'')+
            '</div><small class="'+(message.text.length>1024?'over-limit':'')+'">'+message.text.length+' / 1024</small></div>';
    }
    function detail(waiting) {
        const index = pick();
        const line = lines()[index];
        if (!line) return '<div class="empty">'+t(waiting?'busy':'empty')+'</div>';
        const snapshot = data();
        const entry = active()[index];
        const doc = entry?.document;
        const lang = line.language;
        const message = greeting(line,snapshot);
        const image = isIssued() ? url+'/'+doc.code+'/png' : 'data:image/png;base64,'+review.images[index];
        return '<div class="bar"><div><small>'+t('recipient')+'</small><h3>'+escape(line.winner.name)+'</h3></div>'+
            (isEditing() ? '<select data-lang aria-label="'+t('language')+'">'+options(['es','ru','en'],lang,k=>k.toUpperCase())+'</select>' :
                '<span class="tag">'+lang.toUpperCase()+'</span>')+'</div>'+
            '<img class="preview" alt="'+t('VOUCHER')+'" src="'+escape(image)+'">'+
            (isIssued()? '<small class="cut">№ '+escape(doc.code)+
                (doc.replaces?' · '+t('source')+' № '+escape(doc.replaces.slice(0,8)):'')+'</small>':'')+
            '<label>'+t('message')+'<textarea data-message lang="'+escape(lang)+'" rows="10" maxlength="1024">'+
            escape(message.text)+'</textarea></label><div data-message-tools>'+messageControls(message)+'</div>'+
            (isIssued()? '<div class="actions">'+download('/'+doc.code+'/png',t('download'))+button('copy',t('copy'))+'</div>'+
                delivery(entry)+usage(entry) : '<small>'+reminder(snapshot)+'</small>');
    }
    function usage(entry) {
        const now = context?.today;
        const snapshot = entry.document.snapshot;
        const expired = now && now > snapshot.expires;
        const sent = attempts(entry.document.code,'REMINDER')[0];
        const extra = (expired ? ' · '+t('expired') : '')+(sent?' · '+t('REMINDER')+' · '+t(sent.state):
            !expired && !entry.used ? ' · '+reminder(snapshot):'');
        if (action) return '<div class="panel"><h3>'+t(action)+'</h3>'+
            (action === 'USED'? '<label>'+t('usedDate')+'<input data-used type="date" min="'+snapshot.issued+'" max="'+
            (expired ? snapshot.expires : now || snapshot.expires)+'" value="'+(expired?snapshot.expires:now || '')+'"></label>':'')+
            '<label>'+t('reason')+'<input required data-reason maxlength="400"></label><div class="actions">'+
            button('cancel',t('back'))+button('save',t(action),'primary')+'</div></div>';
        return '<div class="hint">'+t('usage')+' · '+t(entry.used?'used':'unknown')+extra+'</div><div class="actions">'+
            (entry.used?button('CORRECT',t('CORRECT')):button('USED',t('USED'))+button('VOID',t('VOID'),'danger'))+'</div>';
    }
    function replacements() {
        if (error || !context) return '';
        return register.entries.filter(entry=>{
            if (!entry.revoked || register.entries.some(e=>e.document.replaces===entry.document.code)) return false;
            const original=entry.document;
            const index=original.snapshot.podium.winners.findIndex(w=>w.slot===original.line.winner.slot);
            return !active().some(e=>e.document.snapshot.podium.winners.findIndex(w=>w.slot===e.document.line.winner.slot)===index);
        }).map(({document:doc})=>'<section class="panel"><small>'+t('voided')+' · № '+escape(doc.code.slice(0,8))+
            '</small><div class="bar"><b>'+escape(doc.line.winner.name)+'</b>'+button('one-'+doc.code,t('one'))+
            '</div></section>').join('');
    }
    function history() {
        if (!hasHistory()) return '';
        return '<details class="panel"><summary>'+t('history')+' · '+register.history.length+'</summary><div class="history">'+
            register.history.map(e => {
                const doc = register.entries.find(r=>r.document.code===e.code)?.document;
                return '<div><b>'+escape(doc?.line.winner.name)+' · '+t(e.action)+'</b><small>'+date(e.date)+' · № '+
                    escape(e.code.slice(0,8))+' · #'+escape(e.actor)+'</small>'+escape(e.reason)+'</div>';
            }).join('')+'</div></details>';
    }
    function draw() {
        const snap = active()[0]?.document.snapshot;
        const event = snap?.podium || context?.podium;
        const stale = isIssued() && context && active().some(({document:doc}) =>
            doc.snapshot.podium.revision !== context.podium.revision ||
            JSON.stringify(doc.snapshot.podium.winners) !== JSON.stringify(context.podium.winners));
        let left = '', right = '';
        if (isIssued()) {
            left = [1,2].map(place=>'<section class="panel"><h3>'+t(place===1?'first':'second')+
                '</h3><div data-place="'+place+'"></div></section>').join('')+replacements()+history()+deliveryLog();
            if (!snap && !error) left += button('replace',t('replace'),'primary');
        } else if (mode !== 'blocked') {
            left = (replacement ? '<section class="panel"><b>'+t('replacement')+' · № '+escape(replacement.code.slice(0,8))+
                '</b><p>'+t('singleNote')+'</p>'+button('retry',t('back'))+'</section>'+
                prizePanel(replacement.line.winner.place===1?'first':'second') : prizePanel('first')+prizePanel('second'))+'<section class="panel"><div class="bar"><div><small>'+
                t('template')+'</small><b>Sixty / HWS</b></div><label>'+t('date')+(isEditing()?
                '<input class="date" data-expires type="date" value="'+draft.expires+'" min="'+context.today+'">':
                '<b class="date">'+date(draft.expires)+'</b>')+'</label></div></section>';
        }
        right = '<section class="panel"><div class="bar"><h3>'+t(isIssued()?'issued':'preview')+'</h3>'+
            (isIssued()? (snap?download('/zip',t('all')):''):'<span class="tag">'+t('draft')+'</span>')+
            '</div><div class="stack" data-detail></div></section>';
        view.innerHTML = '<div class="head"><div><h2 id="pv-title">'+t('title')+'</h2><p>'+
            (event?escape([event.name,event.club,date(event.date)].filter(Boolean).join(' · ')):'')+'</p></div><div class="row">'+
            (mode==='review'?button('edit',t('back')):'')+'<button type="button" class="close" data-action="close" aria-label="'+t('close')+'">×</button></div></div>'+
            (error || stale?'<div class="single">'+warning(error || 'STALE')+'</div>':'')+
            (mode==='blocked'?'<div class="single">'+button('retry',t('retry'))+'</div>':
            '<div class="grid"><div class="stack">'+left+'</div>'+right+'</div><div class="summary" data-total></div>');
        update();
    }
    function update(waiting=false) {
        if (mode === 'blocked') return;
        const count = lines().length;
        const total = isIssued() ? lines().reduce((n,l)=>n+Math.round(l.amount*100),0)/100 : data()?.total || 0;
        for (const block of view.querySelectorAll('[data-place]')) {
            block.innerHTML = waiting ? '<small>'+t('busy')+'</small>' : choices(Number(block.dataset.place));
        }
        view.querySelector('[data-detail]').innerHTML = detail(waiting);
        const label = isEditing()?(replacement?'checkOne':'review'):(hasHistory()?'approveReplace':'confirm');
        view.querySelector('[data-total]').innerHTML = '<div class="totals"><div><small>'+t('total')+'</small><strong>'+
            (waiting?'…':money(total))+'</strong></div><div><small>'+t('count')+'</small><strong>'+count+
            '</strong></div></div><div class="hint">'+t(isEditing()?'noCash':isIssued()?'sendNote':'note')+
            '</div>'+(isIssued()?button('retry',t('retry')):button('advance',t(label)+arrow,'primary'));
        const advance = view.querySelector('[data-action="advance"]');
        if (advance) advance.disabled = !count || waiting || busy;
    }
    view.addEventListener('input', e=>{
        const el=e.target;
        if (el.hasAttribute('data-message')) {
            const msg = greeting(lines()[pick()],data());
            messages.set(msg.key,{...msg,text:el.value});
            view.querySelector('[data-message-tools]').innerHTML=messageControls(messages.get(msg.key));
            if (prepared) {
                prepared=undefined;
                const link=view.querySelector('[data-chat]');
                if (link) link.outerHTML=button('whatsapp',t('viaChat'));
            }
        }
        if (el.dataset.field && el.tagName === 'INPUT') {
            const [key,field] = el.dataset.field.split('.');
            draft[key][field] = el.value;
            refresh(320);
        }
    });
    view.addEventListener('change',e=>{
        const el=e.target;
        if (el.matches('select[data-field]')) {
            const [key,field] = el.dataset.field.split('.');
            draft[key][field] = el.value;
            draw();
        } else if (el.hasAttribute('data-lang')) {
            draft.languages[context.podium.winners.findIndex(w=>w.slot===selected)] = el.value;
        } else if (el.hasAttribute('data-expires')) draft.expires=el.value;
        else return;
        refresh();
    });
    async function submit(path, body) {
        busy=true;
        view.inert=true;
        notice('busy');
        const run = ++epoch;
        try {
            const saved = await api(path,body);
            if (run !== epoch) return;
            register=saved;
            report=await deliveries();
            if (run !== epoch) return;
            confirming=prepared=replacement=undefined;
            mode='issued';
            action=undefined;
            syncSelection();
            draw();
            notice();
            root.scrollTop=0;
        } finally {
            busy=false;
            view.inert=false;
        }
    }
    view.addEventListener('click',async e=>{
        const btn=e.target.closest('button');
        if (!btn || busy) return;
        const key=btn.dataset.action;
        notice();
        try {
            if (btn.dataset.pick) {
                confirming=prepared=undefined;
                selected=btn.dataset.pick;
                action=undefined;
                update();
                if (matchMedia('(max-width:820px)').matches) view.querySelector('[data-detail]').scrollIntoView({block:'start'});
                return;
            }
            if (key?.startsWith('one-')) {
                const original=register.entries.find(e=>e.document.code===key.slice(4) && e.revoked);
                if (original) {startEdit(original.document); root.scrollTop=0;}
                return;
            }
            switch(key) {
                case 'dni':
                case 'restoreMessage': {
                    const area=view.querySelector('[data-message]');
                    const msg=greeting(lines()[pick()],data());
                    const included=area.value.includes(msg.request);
                    const next = key==='restoreMessage' ? msg.original : included ?
                        area.value.replace(msg.request,'').trimEnd() : [area.value.trimEnd(),msg.request].filter(Boolean).join('\n\n');
                    if (next.length>1024 && key==='dni' && !included) { notice('messageLimit'); break; }
                    area.value=next;
                    area.dispatchEvent(new Event('input',{bubbles:true}));
                    area.focus();
                    area.scrollTop=key==='dni' && !included ? area.scrollHeight : 0;
                    break;
                }
                case 'telegram':
                    confirming=true;
                    action=undefined;
                    update();
                    view.querySelector('[data-action="send"]').focus();
                    break;
                case 'send': if (confirming) await dispatch('telegram'); break;
                case 'whatsapp': await dispatch('whatsapp'); break;
                case 'close': close(); break;
                case 'retry': await open(); break;
                case 'replace': startEdit(); break;
                case 'edit': mode='edit'; draw(); root.scrollTop=0; break;
                case 'advance':
                    if (!review?.preview.lines.length) return;
                    if (isEditing()) {
                        mode='review'; draw(); root.scrollTop=0; break;
                    }
                    request ||= crypto.randomUUID();
                    await submit(replacement ? '/'+replacement.code+'/replacement':'/issue',{draft:payload(),version:review.version,request,replace:hasHistory()});
                    break;
                case 'VOID': case 'USED': case 'CORRECT': confirming=prepared=undefined; action=key; update(); view.querySelector('[data-reason]').focus(); break;
                case 'cancel': confirming=action=undefined; update(); break;
                case 'save': {
                    const entry = active()[pick()];
                    const reason = view.querySelector('[data-reason]');
                    if (!reason.value.trim()) { reason.focus(); reason.reportValidity(); return; }
                    await submit('/'+entry.document.code+'/history',{action,revision:entry.revision,
                        date:view.querySelector('[data-used]')?.value || null,reason:reason.value.trim()});
                    break;
                }
                case 'copy': {
                    const area = view.querySelector('[data-message]');
                    try { await navigator.clipboard.writeText(area.value); notice('copied'); }
                    catch { area.focus(); area.select(); if (document.execCommand?.('copy')) notice('copied'); }
                    break;
                }
            }
        } catch(err) {
            if (authError(err.message)) return block(err.message);
            notice(err.message);
            if (['STALE','ISSUED','UNFINISHED','AMBIGUOUS'].includes(err.message)) {
                view.querySelector('[data-total]').innerHTML=warning(err.message)+button('retry',t('retry'));
            }
        }
    });
    root.addEventListener('cancel',e=>{if (busy) e.preventDefault();});
    document.getElementById('pv-open').addEventListener('click', open);
})();
