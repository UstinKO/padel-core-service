export function leagueOperations({request, node, button, saving, words, language, playerName}) {
    const get = id => document.getElementById(id);
    const root = get('operations');
    if (!root) return null;

    const labels = get('operation-words').dataset;
    const division = get('operation-league');
    const bookingForm = get('operation-booking-form');
    const lineupForm = get('operation-lineup-form');
    const reportForm = get('operation-report-form');
    const bookingDialog = get('operation-booking-dialog');
    const lineupDialog = get('operation-lineup-dialog');
    const notices = get('operation-message');
    const service = '/operations';
    const zone = 'America/Argentina/Buenos_Aires';
    const date = new Intl.DateTimeFormat(language, {dateStyle:'medium', timeZone:'UTC'});
    const time = new Intl.DateTimeFormat(language, {dateStyle:'medium',timeStyle:'short',timeZone:zone});
    const wallTime = new Intl.DateTimeFormat(language, {dateStyle:'medium',timeStyle:'short',timeZone:'UTC'});
    const fields = new Intl.DateTimeFormat('sv-SE', {year:'numeric',month:'2-digit',day:'2-digit',hour:'2-digit',
        minute:'2-digit',hourCycle:'h23',timeZone:zone});
    let roster = new Map();
    let permitted = false;
    let selected = 'bookings';
    let generation = 0;
    let booking;
    let lineup;
    let ready;

    const byRef = ref => {
        const player = roster.get(ref);
        return player ? playerName(player) : ref;
    };
    const localField = instant => fields.format(new Date(instant)).replace(' ','T');
    const delta = value => value > 0 ? '+'+value : value < 0 ? '−'+Math.abs(value) : '0';
    const species = state => labels[state.toLowerCase()+'State'];
    const deliveries = {PENDING:labels.statePending,SENDING:labels.statePending,SENT:labels.stateSent,
        FAILED:labels.stateFailed,BLOCKED:labels.stateFailed,UNKNOWN:labels.stateUnknown};

    function showError(error) { notices.textContent = error.message || words.load; }

    function updatePreview() {
        const form = new FormData(bookingForm);
        const location = [form.get('club'),form.get('court')].filter(Boolean).join(' · ');
        const inputDate = form.get('plays');
        const when = inputDate ? wallTime.format(new Date(inputDate+'Z')) : '';
        get('operation-booking-preview').textContent = [
            'LIGA '+division.value+' · '+labels.title,
            [when,location].filter(Boolean).join(' · '), form.get('description'),
            form.has('weekly') ? labels.repeat : labels.once
        ].filter(Boolean).join('\n');
    }

    function openBooking(item) {
        booking = item || {id:crypto.randomUUID(),league:Number(division.value)};
        bookingForm.reset();
        get('operation-booking-error').textContent = '';
        for (const name of ['club','court','description']) bookingForm.elements[name].value = booking[name] ?? '';
        bookingForm.elements.weekly.checked = Boolean(booking.weekly);
        for (const name of ['opens','closes','plays']) {
            bookingForm.elements[name].value = booking[name] ? localField(booking[name]) : name==='opens' ? localField(Date.now()) : '';
        }
        updatePreview();
        bookingDialog.showModal();
    }

    async function activate(item, active, control) {
        control.disabled = true;
        notices.textContent = '';
        try {
            await request(service+'/bookings/'+item.id+'/activation',{active,version:item.version});
            await loadBookings();
            notices.textContent = labels.queued;
        } catch (error) { showError(error); }
        finally { control.disabled = false; }
    }

    function bookingCard(item) {
        const card = node('article',null,'operation-card');
        const head = node('header',null,'operation-card-head');
        head.append(node('h3',item.club+' · '+item.court),node('span',species(item.state),'operation-status'));
        card.append(head,node('p',time.format(new Date(item.plays))+' · '+(item.weekly ? labels.repeat : labels.once)));
        if (item.description) card.append(node('p',item.description,'operation-muted'));
        card.append(node('p',labels.open+' '+time.format(new Date(item.opens))+' · '+labels.close+' '+
            time.format(new Date(item.closes)),'operation-muted'));
        const actions = node('div',null,'league-controls');
        if (item.state==='DRAFT') {
            actions.append(button(labels.edit,()=>openBooking(item)));
            const launch = button(labels.launch,e=>activate(item,true,e.currentTarget));
            launch.className='action';
            launch.disabled=!ready;
            actions.append(launch);
        } else if (item.state==='PAUSED') {
            actions.append(button(labels.resume,e=>activate(item,true,e.currentTarget)));
        } else if (item.state==='ACTIVE' && item.weekly) {
            actions.append(button(labels.pause,e=>activate(item,false,e.currentTarget)));
        }
        card.append(actions);
        return card;
    }

    function openLineup(poll) {
        lineup=poll;
        lineupForm.elements.note.value=poll.note || '';
        const candidates=[...roster.values()].filter(p=>!p.archived && p.league===Number(division.value))
            .sort((a,b)=>playerName(a).localeCompare(playerName(b),language));
        const choices = Array.from({length:4},(_, index)=>{
            const label=node('label');
            const select=node('select');
            select.name='seat'+(index+1);
            const free=node('option',labels.emptySeat);
            free.value='';
            select.append(free);
            candidates.forEach(item=>{
                const caption = item.profileName && item.label.startsWith('@') && item.label !== item.profileName
                    ? playerName(item)+' · '+item.label
                    : playerName(item);
                const option=node('option',caption);
                option.value=item.ref;
                select.append(option);
            });
            const current=poll.selected[index];
            if (current && !candidates.some(item=>item.ref===current)) {
                const option=node('option',byRef(current));
                option.value=current;
                select.append(option);
            }
            select.value=current ?? '';
            label.append(node('span',labels.player+' '+(index+1)),select);
            return label;
        });
        get('operation-select-players').replaceChildren(...choices);
        get('operation-lineup-error').textContent='';
        lineupDialog.showModal();
    }

    function pollCard(item) {
        const card=node('article',null,'operation-card');
        const head=node('header',null,'operation-card-head');
        head.append(node('h3',item.club+' · '+item.court),
            node('span',item.finished?labels.closedState:labels.openState,'operation-status'));
        card.append(head,node('p',time.format(new Date(item.plays))));
        const state=deliveries[item.finished ? item.resultStatus : item.pollStatus];
        if (state) card.append(node('p',labels.publish+' · '+state,'operation-muted'));
        if (item.selected.length) card.append(node('p', item.selected.map(byRef).join(' · ')));
        if (item.reserve.length) card.append(node('p',labels.reserve+' · '+item.reserve.map(byRef).join(', '),'operation-muted'));
        if (item.note) card.append(node('p',item.note,'operation-muted'));
        if (item.finished) card.append(button(labels.editResult,()=>openLineup(item)));
        return card;
    }

    async function loadBookings() {
        const number=++generation;
        const result=await request(service+'?'+new URLSearchParams({league:division.value}));
        if (number!==generation) return;
        ready=result.telegramReady;
        if (!ready) notices.textContent=labels.noDestination;
        get('operation-booking-list').replaceChildren(...(result.bookings.length ? result.bookings.map(bookingCard) :
            [node('p',labels.noBookings,'operation-muted')]));
        get('operation-poll-list').replaceChildren(...(result.polls.length ? result.polls.map(pollCard) :
            [node('p',labels.noPolls,'operation-muted')]));
    }

    function buildReport(value) {
        const wrap=node('article',null,'operation-card operation-report');
        const kind=value.period.kind==='WEEK'?'weekly':'monthly';
        wrap.append(node('h3',labels[kind]));
        const first=date.format(new Date(value.period.first+'T00:00Z'));
        const last=date.format(new Date(Date.parse(value.period.after+'T00:00Z')-86400000));
        wrap.append(node('p',labels.reportRange+' · '+first+' — '+last,'operation-muted'));
        wrap.append(node('p',labels.reportAt+' '+time.format(new Date(value.asOf)),'operation-muted'));
        if (value.leaders.length) {
            const award=node('div',null,'operation-award');
            const week=kind==='weekly';
            const key=value.leaders.length===1 ? (week?'weekSingle':'monthSingle') : (week?'weekLeader':'monthLeader');
            award.append(node('strong','🏆 '+labels[key]),node('span',value.leaders.map(row=>row.label).join(', ')+'  '+delta(value.leaders[0].gain)));
            wrap.append(award);
        }
        if (value.players.length) {
            const table=node('table');
            const header=node('tr');
            for (const text of [labels.player,labels.sets,labels.rating,labels.change]) {
                const cell=node('th',text);
                cell.scope='col';
                header.append(cell);
            }
            table.createTHead().append(header);
            const body=table.createTBody();
            for (const row of value.players) {
                const line=node('tr');
                line.append(node('td',row.label),node('td',row.sets),node('td',row.rating),
                    node('td',delta(row.gain),row.gain<0?'change loss':row.gain>0?'change':'operation-muted'));
                body.append(line);
            }
            wrap.append(table);
        } else {
            wrap.append(node('p',labels.noPlayers,'operation-muted'));
        }
        wrap.append(node('p',kind==='weekly'?labels.weeklyNotice:labels.monthlyNotice,'operation-muted'));
        return wrap;
    }

    async function loadReport() {
        const number=++generation;
        const result=get('operation-report');
        result.replaceChildren();
        notices.textContent='';
        const params=new URLSearchParams({league:division.value,kind:reportForm.elements.kind.value,date:reportForm.elements.date.value});
        try {
            const report=await request(service+'/report?'+params);
            if (number===generation) result.append(buildReport(report));
        } catch (error) {
            if (number===generation) notices.textContent=error.code==='operationsDate' ? labels.reportError : error.message;
        }
    }

    function selectTab(tab) {
        selected=tab;
        get('operation-bookings').hidden=tab!=='bookings';
        get('operation-reports').hidden=tab!=='reports';
        get('operation-bookings-tab').setAttribute('aria-pressed',String(tab==='bookings'));
        get('operation-reports-tab').setAttribute('aria-pressed',String(tab==='reports'));
        notices.textContent='';
        if(tab==='bookings') loadBookings().catch(showError); else loadReport();
    }

    reportForm.elements.date.value=localField(Date.now()).slice(0,10);
    reportForm.addEventListener('submit',event=>{event.preventDefault();loadReport();});
    division.addEventListener('change',()=>selectTab(selected));
    get('operation-bookings-tab').addEventListener('click',()=>selectTab('bookings'));
    get('operation-reports-tab').addEventListener('click',()=>selectTab('reports'));
    get('operation-refresh').addEventListener('click',()=>selectTab('bookings'));
    get('operation-add').addEventListener('click',()=>openBooking());
    root.querySelectorAll('[data-operation-close]').forEach(control=>{
        control.addEventListener('click',()=>control.closest('dialog').close());
    });
    bookingForm.addEventListener('input',updatePreview);
    bookingForm.addEventListener('submit',event=>saving(event,'operation-booking-error',async()=>{
        const draft=Object.fromEntries(new FormData(bookingForm));
        await request(service+'/bookings/'+booking.id,{...draft,weekly:Boolean(draft.weekly),
            league:booking.league,version:booking.version??null});
        bookingDialog.close();
        await loadBookings();
        notices.textContent=labels.queued;
    }));
    lineupForm.addEventListener('submit',event=>saving(event,'operation-lineup-error',async()=>{
        const form=new FormData(lineupForm);
        const selected=[1,2,3,4].map(index=>form.get('seat'+index)).filter(Boolean);
        await request(service+'/polls/'+lineup.id+'/result',{selected,note:form.get('note'),version:lineup.version});
        lineupDialog.close();
        await loadBookings();
        notices.textContent=labels.queued;
    }));

    return {
        error(code){return labels[code];},
        setAccess(canManage, players) {
            roster=players;
            permitted=canManage;
            document.querySelector('[data-panel="operations"]').hidden=!permitted;
        },
        refresh(){if(permitted) selectTab(selected);}
    };
}
