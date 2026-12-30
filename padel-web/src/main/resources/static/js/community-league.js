import {leagueOperations} from './community-league-operations.js';

const byId = id => document.getElementById(id);
const menu = byId('navbarToggler');
const telegramMode = byId('league').dataset.telegram === 'true';
const apiPath = telegramMode ? '/api/league/telegram' : '/api/league';
let telegramSession;
let telegramMembership;
const words = byId('words').dataset;
const entry = byId('entry');
const confirmation = byId('confirmation');
const moderation = byId('moderation');
const period = byId('period');
const form = byId('entry-form');
const fixed = byId('fixed');
const fixedPair = byId('fixed-pair');
const add = byId('add');
const publicationLeague = byId('publication-league');
const photoInput = byId('league-photo-file');
const photoPreview = byId('league-photo-preview');
const photoPick = byId('league-photo-pick');
const photoRemove = byId('league-photo-remove');
const photoCaption = byId('league-photo-caption');
const photoStatus = byId('league-photo-status');
const language = document.documentElement.lang;
const dateFormat = new Intl.DateTimeFormat(language, { dateStyle: 'medium', timeStyle: 'short' });
const combinations = [[0, 1, 2, 3], [0, 2, 1, 3], [0, 3, 1, 2]];
const selected = new Set();
let league = '1';
let entryLeague;
let data;
let players = new Map();
let offset = 0;
let generation = 0;
let draft = [];
let rotatingDraft = [];
let fixedDraft = [];
let lastPairing = 0;
let submission;
let publicationPhoto;
let photoSelection = 0;
let moderationAction;
let rosterEdit;
let rosterDelegate;
let rosterAccessSaving = false;

const rosterForm = byId('roster-form');
const rosterDialog = byId('roster-editor');
const rosterSearch = byId('roster-search');
const rosterLeague = byId('roster-filter-league');
const rosterStatus = byId('roster-filter-status');
const rosterAccess = byId('roster-access');

function node(tag, text, className) {
    const element = document.createElement(tag);
    if (text != null) element.textContent = text;
    if (className) element.className = className;
    return element;
}

function button(text, action) {
    const element = node('button', text);
    element.type = 'button';
    element.addEventListener('click', action);
    return element;
}

const operations = leagueOperations({request,node,button,saving,words,language});

async function request(path = '', body) {
    const options = { cache: 'no-store', headers: {} };
    if (telegramMode) {
        options.credentials = 'omit';
        if (telegramSession) options.headers['X-League-Telegram-Session'] = telegramSession;
    }
    if (body) {
        options.method = 'POST';
        if (!telegramMode) {
            options.headers[document.querySelector('meta[name="_csrf_header"]').content] =
                document.querySelector('meta[name="_csrf"]').content;
        }
        if (body instanceof FormData) {
            options.body = body;
        } else {
            options.headers['Content-Type'] = 'application/json';
            options.body = JSON.stringify(body);
        }
    }
    const response = await fetch(apiPath + path, options);
    if (!response.ok) {
        const error = await response.json().catch(() => ({}));
        const message = words[error.code] || operations?.error(error.code) || (response.status === 403 ? words.forbidden : words.load);
        throw Object.assign(new Error(message), { code: error.code });
    }
    if (response.status !== 204) return response.json();
}

function formatParams(start) {
    const params = new URLSearchParams({ offset: start });
    const from = period.elements.from.value;
    const until = period.elements.until.value;
    if (from) params.set('from', new Date(from + 'T00:00:00').toISOString());
    if (until) {
        const date = new Date(until + 'T00:00:00');
        date.setDate(date.getDate() + 1);
        params.set('until', date.toISOString());
    }
    return params;
}

async function load(append = false) {
    const turn = ++generation;
    const page = await request('?' + formatParams(append ? offset : 0));
    if (turn !== generation) return;
    data = page;
    players = new Map(page.players.map(player => [player.ref, player]));
    if (!page.canEnterScores) selected.clear();
    for (const ref of selected) {
        if (!players.has(ref) || players.get(ref).archived) selected.delete(ref);
    }
    renderRanking();
    if (!append) {
        offset = 0;
        byId('games').replaceChildren();
    }
    offset += page.history.length;
    if (offset === 0) byId('games').append(node('p', words.noHistory, 'empty'));
    byId('games').append(...page.history.map(gameCard));
    byId('more').hidden = !page.more;
    document.querySelector('[data-panel="admin"]').hidden = !page.admin;
    document.querySelector('[data-panel="scorekeepers"]').hidden = !page.admin;
    if (page.admin) renderLinks();
    const canManageRoster = !telegramMode && page.canManageRoster;
    operations?.setAccess(canManageRoster,players);
    if (!canManageRoster && byId('operations') && !byId('operations').hidden) showPanel('ranking');
    document.querySelector('[data-panel="roster"]').hidden = !canManageRoster;
    rosterAccess.hidden = telegramMode || !page.canAssignRoster;
    if (canManageRoster) {
        renderRoster();
    } else if (!byId('roster').hidden) {
        showPanel('ranking');
    }
}

function reportError(error) {
    byId('feedback').textContent = error.message || words.load;
}

function showPanel(panel) {
    for (const tab of document.querySelectorAll('[data-panel]')) {
        const current = tab.dataset.panel === panel;
        tab.setAttribute('aria-pressed', String(current));
        byId(tab.dataset.panel).hidden = !current;
    }
    if (panel === 'operations') operations?.refresh();
    if (panel === 'scorekeepers') showScorekeeperGrants().catch(scorekeeperError);
}

function renderRanking() {
    if (!data) return;
    const doubles = league !== 'singles';
    const canPick = doubles && Boolean(data.cutoff) && data.canEnterScores;
    const roster = data.players.filter(player => !player.archived &&
        (doubles ? String(player.league) === league : player.league == null))
        .sort((a, b) => b.rating - a.rating);
    const list = byId('players');
    list.replaceChildren();
    const showConnect = doubles && !canPick && telegramMembership === 'CONNECT_ACCOUNT';
    const showHelp = doubles && !canPick && telegramMembership === 'NEEDS_HELP';
    if (telegramMode) {
        byId('league-connect').hidden = !showConnect;
        byId('league-membership-help').hidden = !showHelp;
        byId('league-score-help').hidden = !doubles;
    }
    let hint = '';
    if (doubles && !showConnect && !showHelp) {
        hint = words.unavailable;
        if (data.cutoff) {
            hint = canPick ? (data.canPublishForOthers ? words.select : words.ownMatch) : words.readOnly;
        }
    }
    byId('selection').textContent = selected.size ? selected.size + ' / 4' : hint;
    byId('selection-bar').classList.toggle('with-membership-message', showConnect || showHelp);
    byId('reset').hidden = selected.size === 0;
    for (const [index, player] of roster.entries()) {
        const row = node('li');
        const pick = canPick ? button('', () => togglePlayer(player.ref)) : node('div');
        pick.className = 'player';
        if (canPick) pick.setAttribute('aria-pressed', String(selected.has(player.ref)));
        const label = node('span', player.profileName || player.label);
        if (player.self) label.append(node('small', ' · ' + words.self));
        if (player.profileName && player.label.startsWith('@') && player.label !== player.profileName) {
            label.append(node('small', player.label, 'league-player-handle'));
        }
        pick.append(node('span', index + 1), label, node('span', player.rating));
        row.append(pick);
        list.append(row);
    }
    if (!roster.length) list.append(node('li', words.empty, 'empty'));
}

function togglePlayer(ref) {
    if (selected.has(ref)) selected.delete(ref);
    else if (selected.size < 4) {
        if (selected.size === 0) entryLeague = players.get(ref).league;
        selected.add(ref);
    }
    renderRanking();
    if (selected.size !== 4) return;
    if (!data.canPublishForOthers && ![...selected].some(ref => players.get(ref)?.self)) {
        selected.delete(ref);
        renderRanking();
        byId('selection').textContent = words.ownMatch;
        return;
    }
    rotatingDraft = combinations.map((_, index) => ({ index, a: '', b: '' }));
    fixedDraft = [{ index: 0, a: '', b: '' }];
    draft = rotatingDraft;
    lastPairing = 0;
    fixed.checked = false;
    fixedPair.replaceChildren(...pairingOptions());
    publicationLeague.replaceChildren();
    resetPhoto();
    byId('entry-error').textContent = '';
    renderScores();
    entry.showModal();
    entry.querySelector('h2').focus();
}

function name(ref) {
    return players.get(ref)?.label || ref;
}

function sides(index) {
    const refs = [...selected];
    return combinations[index].map(position => refs[position]);
}

function pairing(index) {
    const refs = sides(index);
    return refs.slice(0, 2).map(name).join(' + ') + ' / ' + refs.slice(2).map(name).join(' + ');
}

function pairingOptions() {
    return combinations.map((_, index) => new Option(pairing(index), index));
}

function scoreField(label, value, change) {
    const field = node('input', null, 'score-field');
    field.type = 'number';
    field.inputMode = 'numeric';
    field.min = '0';
    field.max = '99';
    field.placeholder = '–';
    field.setAttribute('aria-label', label);
    field.value = value;
    field.addEventListener('input', () => change(field.value));
    return field;
}

function scoreTeam(refs) {
    const team = node('div', null, 'team score-team');
    team.append(...refs.map(ref => node('span', name(ref))));
    return team;
}

function addSet() {
    const index = fixed.checked ? Number(fixedPair.value) : lastPairing;
    draft.push({ index, a: '', b: '', extra: true });
    renderScores();
    byId('scores').lastElementChild.querySelector('.score-field').focus();
}

function moveSet(position, direction) {
    const target = position + direction;
    if (target < 0 || target >= draft.length) return;
    [draft[position], draft[target]] = [draft[target], draft[position]];
    renderScores();
    const row = byId('scores').children[target];
    const next = row.querySelector(`[data-set-move="${direction}"]:enabled`)
        || row.querySelector('[data-set-move]:enabled');
    next.focus({ preventScroll: true });
    next.scrollIntoView({ block: 'nearest' });
}

function setOrder(position, label) {
    const order = node('div', null, 'set-order');
    order.append(node('span', label));
    if (draft.length < 2) return order;
    const actions = node('div', null, 'set-order-actions');
    for (const [direction, icon, action] of [[-1, '↑', words.moveUp], [1, '↓', words.moveDown]]) {
        const control = button(icon, () => moveSet(position, direction));
        control.dataset.setMove = direction;
        control.setAttribute('aria-label', `${action} · ${label}`);
        control.disabled = position + direction < 0 || position + direction >= draft.length;
        actions.append(control);
    }
    order.append(actions);
    return order;
}

function renderScores() {
    const container = byId('scores');
    byId('fixed-pair-label').hidden = !fixed.checked;
    container.replaceChildren();
    for (const [position, score] of draft.entries()) {
        const row = node('div', null, 'score-row');
        const refs = sides(fixed.checked ? Number(fixedPair.value) : score.index);
        const controls = node('div', null, 'score-fields');
        const separator = node('span', ':');
        separator.setAttribute('aria-hidden', 'true');
        const setLabel = `${words.set} ${position + 1}`;
        const label = ` · ${setLabel}`;
        controls.append(scoreField(words.teamA + label, score.a, value => { score.a = value; }), separator,
            scoreField(words.teamB + label, score.b, value => { score.b = value; }));
        controls.addEventListener('input', () => {
            if (!fixed.checked) lastPairing = score.index;
        });
        row.append(setOrder(position, setLabel), scoreTeam(refs.slice(0, 2)), controls, scoreTeam(refs.slice(2)));
        if (score.extra) {
            const actions = node('div', null, 'extra-set-actions');
            if (!fixed.checked) {
                const changePairs = node('select', null, 'change-pairs');
                changePairs.setAttribute('aria-label', words.changePairs + label);
                const placeholder = new Option(words.changePairs, '');
                placeholder.disabled = true;
                changePairs.append(placeholder, ...pairingOptions());
                changePairs.value = '';
                changePairs.addEventListener('change', () => {
                    score.index = Number(changePairs.value);
                    lastPairing = score.index;
                    renderScores();
                    container.children[position].querySelector('.score-field').focus();
                });
                actions.append(changePairs);
            }
            const remove = button(words.remove, () => {
                draft.splice(position, 1);
                renderScores();
                add.focus();
            });
            remove.className = 'remove-set';
            remove.setAttribute('aria-label', words.remove + label);
            actions.append(remove);
            row.append(actions);
        }
        container.append(row);
    }
    add.disabled = draft.length >= 30;
}

form.addEventListener('submit', event => {
    event.preventDefault();
    const error = byId('entry-error');
    error.textContent = '';
    if (!data.canPublishForOthers && ![...selected].some(ref => players.get(ref)?.self)) {
        error.textContent = words.forbidden;
        return;
    }
    const scored = draft.filter(score => score.a !== '' || score.b !== '');
    if (!scored.length || scored.some(score => score.a === '' || score.b === '' || Number(score.a) + Number(score.b) === 0)) {
        error.textContent = words.score;
        return;
    }
    const scores = scored.map(score => ({
        players: sides(fixed.checked ? Number(fixedPair.value) : score.index), a: Number(score.a), b: Number(score.b)
    }));
    const leagues = [...new Set([...selected].map(ref => players.get(ref).league))].sort();
    const lastChoice = Number(publicationLeague.value);
    const preferred = leagues.includes(lastChoice) ? lastChoice : entryLeague;
    publicationLeague.replaceChildren(...leagues.map(number => new Option(`${words.title} ${number}`, number)));
    publicationLeague.value = leagues.includes(preferred) ? preferred : leagues[0];
    byId('publication-league-label').hidden = leagues.length < 2;
    if (!submission || JSON.stringify(submission.scores) !== JSON.stringify(scores)) {
        submission = { id: crypto.randomUUID(), scores };
        byId('league-played-at').value = '';
    }
    byId('preview').replaceChildren(...scores.map(score => match(score)));
    byId('confirmation-error').textContent = '';
    entry.close();
    confirmation.showModal();
    confirmation.querySelector('h2').focus();
});

async function saving(event, errorId, save) {
    event.preventDefault();
    const control = event.submitter;
    if (control?.disabled) return;
    if (control) control.disabled = true;
    byId(errorId).textContent = '';
    try {
        await save();
    } catch (error) {
        byId(errorId).textContent = error.message || words.load;
    } finally {
        if (control) control.disabled = false;
    }
}

function setPhoto(photo) {
    publicationPhoto = photo?.jpeg;
    if (photo) photoPreview.src = photo.preview;
    else photoPreview.removeAttribute('src');
    photoPreview.hidden = !photo;
    photoRemove.hidden = !photo;
    byId('league-photo-caption-label').hidden = !photo;
    photoPick.textContent = photo ? words.photoReplace : words.photoAdd;
}

function resetPhoto() {
    photoSelection++;
    photoInput.value = '';
    photoCaption.value = '';
    photoStatus.textContent = '';
    photoPick.disabled = false;
    setPhoto(undefined);
}

function photoDataUrl(file) {
    return new Promise((resolve, reject) => {
        const reader = new FileReader();
        reader.onload = () => resolve(reader.result);
        reader.onerror = () => reject(reader.error);
        reader.readAsDataURL(file);
    });
}

async function preparePhoto(file) {
    const image = new Image();
    image.src = await photoDataUrl(file);
    await image.decode();
    const scale = Math.min(1, 1600 / Math.max(image.naturalWidth, image.naturalHeight));
    const canvas = document.createElement('canvas');
    canvas.width = Math.max(1, Math.round(image.naturalWidth * scale));
    canvas.height = Math.max(1, Math.round(image.naturalHeight * scale));
    const context = canvas.getContext('2d', {alpha:false});
    context.fillStyle = '#fff';
    context.fillRect(0, 0, canvas.width, canvas.height);
    context.drawImage(image, 0, 0, canvas.width, canvas.height);
    const jpeg = await new Promise(resolve => canvas.toBlob(resolve, 'image/jpeg', .83));
    if (!jpeg || jpeg.type !== 'image/jpeg' || jpeg.size > 2 * 1024 * 1024) throw Error(words.photo);
    return {jpeg, preview:await photoDataUrl(jpeg)};
}

photoPick.addEventListener('click', () => photoInput.click());
photoRemove.addEventListener('click', () => { resetPhoto(); photoPick.focus(); });
photoInput.addEventListener('change', async () => {
    const file = photoInput.files[0];
    if (!file) return;
    photoInput.value = '';
    const choice = ++photoSelection;
    photoPick.disabled = true;
    photoStatus.textContent = words.photoPreparing;
    try {
        const photo = await preparePhoto(file);
        if (choice !== photoSelection) return;
        setPhoto(photo);
        photoStatus.textContent = '';
    } catch {
        if (choice === photoSelection) photoStatus.textContent = words.photo;
    } finally {
        if (choice === photoSelection) photoPick.disabled = false;
    }
});

byId('confirmation-form').addEventListener('submit', event => saving(event, 'confirmation-error', async () => {
    if (photoPick.disabled) return;
    const playedLocalAt = byId('league-played-at').value || null;
    const publication = { ...submission, league: Number(publicationLeague.value), playedLocalAt };
    let games;
    if (publicationPhoto) {
        const body = new FormData();
        body.append('publication', new Blob([JSON.stringify(publication)], {type:'application/json'}));
        body.append('photo', publicationPhoto, 'match.jpg');
        body.append('caption', photoCaption.value);
        games = await request('/days/photo', body);
    } else {
        games = await request('/days', publication);
    }
    confirmation.close();
    resetPhoto();
    submission = undefined;
    selected.clear();
    renderRanking();
    showPanel('history');
    const receipt = byId('receipt');
    receipt.replaceChildren(totals(games));
    receipt.hidden = false;
    byId('feedback').textContent = words.receipt;
    await load().catch(reportError);
}));

function match(score, opening, closing) {
    const details = node('div', null, 'match');
    const middle = score.players.length / 2;
    for (const start of [0, middle]) {
        const side = node('div', null, 'team');
        for (let index = start; index < start + middle; index++) {
            const row = node('div', name(score.players[index]));
            if (closing) {
                const delta = closing[index] - opening[index];
                row.append(node('span', ' ' + signed(delta), delta < 0 ? 'change loss' : 'change'));
            }
            side.append(row);
        }
        if (start === middle) details.append(node('strong', score.a + ':' + score.b, 'game-score'));
        details.append(side);
    }
    return details;
}

function signed(delta) {
    return delta > 0 ? '+' + delta : String(delta);
}

function totals(games) {
    const values = new Map();
    for (const game of games) {
        game.score.players.forEach((ref, index) => {
            values.set(ref, [values.get(ref)?.[0] ?? game.opening[index], game.closing[index]]);
        });
    }
    const summary = node('section', null, 'league-summary');
    summary.append(node('strong', words.total));
    for (const [ref, [before, after]] of values) {
        const row = node('div');
        const delta = after - before;
        row.append(node('span', name(ref)),
            node('span', before + ' → ' + after + ' (' + signed(delta) + ')', delta < 0 ? 'change loss' : 'change'));
        summary.append(row);
    }
    return summary;
}

function gameCard(game) {
    const card = node('article', null, 'game');
    const header = node('header', null, 'game-header');
    const status = node('span', words[game.status] +
        (game.status === 'published' ? ' · ' + game.confirmed + '/' + game.required : ''), 'game-status');
    status.dataset.status = game.status;
    header.append(node('time', dateFormat.format(new Date(game.playedAt))), status);
    card.append(header, match(game.score, game.opening, game.closing));
    const actions = node('div', null, 'league-controls');
    if (game.canConfirm) {
        const confirm = button(words.confirm, async () => {
            confirm.disabled = true;
            try {
                await request('/games/' + encodeURIComponent(game.id) + '/review',
                    { version: game.version, decision: 'CONFIRMED' });
                await refreshMatch();
            } catch (error) {
                reportError(error);
                confirm.disabled = false;
            }
        });
        confirm.disabled = game.response === 'CONFIRMED';
        actions.append(confirm);
    }
    if (game.canReport) actions.append(button(words.report, () => openModeration(game, 'review')));
    if (game.canCorrect) actions.append(button(words.correct, () => openModeration(game, 'correction')));
    if (game.canVoid) {
        const cancel = button(words.void, () => openModeration(game, 'void'));
        cancel.className = 'cancel-result';
        actions.append(cancel);
    }
    if (actions.childElementCount) card.append(actions);
    for (const review of game.reviews) {
        if (review.reason) card.append(node('p', name(review.playerRef) + ' · ' + review.reason));
    }
    return card;
}

function openModeration(game, mode) {
    const fields = byId('moderation-form').elements;
    const cancel = mode === 'void';
    const correct = mode === 'correction';
    moderationAction = { game, mode };
    byId('moderation-title').textContent = { review: words.report, correction: words.correct, void: words.void }[mode];
    byId('moderation-submit').textContent = cancel ? words.void : words.save;
    byId('moderation-error').textContent = '';
    byId('moderation-match').replaceChildren(...(cancel ? [match(game.score)] : []));
    byId('moderation-match').hidden = !cancel;
    byId('moderation-void-help').hidden = !cancel;
    byId('moderation-score').hidden = !correct;
    for (const field of [fields.a, fields.b, fields.voided]) field.disabled = !correct;
    fields.a.value = game.score.a;
    fields.b.value = game.score.b;
    fields.voided.checked = game.status === 'voided';
    fields.reason.value = '';
    moderation.showModal();
    byId('moderation-title').focus();
}

async function refreshMatch(feedback = words.done) {
    byId('receipt').hidden = true;
    byId('feedback').textContent = feedback;
    await load();
}

byId('moderation-form').addEventListener('submit', event => saving(event, 'moderation-error', async () => {
    const { game, mode } = moderationAction;
    const fields = event.currentTarget.elements;
    const input = { version: game.version, reason: fields.reason.value };
    if (mode === 'correction') Object.assign(input, { a: Number(fields.a.value), b: Number(fields.b.value), voided: fields.voided.checked });
    if (mode === 'review') input.decision = 'REPORTED';
    await request('/games/' + encodeURIComponent(game.id) + '/' + mode, input);
    moderation.close();
    await refreshMatch(mode === 'void' ? words.voidDone : words.done).catch(reportError);
}));

function renderLinks() {
    const rows = [];
    for (const player of data.players.filter(item => !item.archived)) {
        const row = node('form', null, 'link-row');
        const label = node('label', words.profileId);
        const account = node('input');
        account.type = 'number';
        account.min = '1';
        account.required = true;
        account.value = player.linkedAccount ?? '';
        label.append(account);
        row.append(node('span', player.label), label, node('button', words.link));
        row.addEventListener('submit', async event => {
            event.preventDefault();
            event.submitter.disabled = true;
            try {
                await request('/players/' + encodeURIComponent(player.ref) + '/account',
                    { accountId: account.value });
                await refreshMatch();
            } catch (error) {
                reportError(error);
            } finally {
                event.submitter.disabled = false;
            }
        });
        rows.push(row);
    }
    byId('links').replaceChildren(...rows);
}

function renderRoster() {
    const filter = rosterSearch.value.trim().toLocaleLowerCase(language);
    const archived = rosterStatus.value === 'archived';
    const rows = data.players.filter(player => player.league != null && player.archived === archived
            && (!rosterLeague.value || String(player.league) === rosterLeague.value)
            && player.label.toLocaleLowerCase(language).includes(filter))
        .sort((left, right) => left.league - right.league || right.rating - left.rating
            || left.label.localeCompare(right.label, language))
        .map(player => {
            const row = node('li', null, 'roster-row');
            const profile = node('div', null, 'roster-profile');
            profile.append(node('strong', player.label),
                node('span', rosterLeague.options[player.league].textContent));
            const rating = node('strong', player.rating, 'roster-points');
            rating.setAttribute('aria-label', words.rosterRating + ' ' + player.rating);
            const edit = button(words.rosterEdit, () => openRosterEditor(player));
            edit.setAttribute('aria-label', words.rosterEdit + ' ' + player.label);
            row.append(profile, rating, edit);
            return row;
        });
    byId('roster-players').replaceChildren(...(rows.length ? rows : [node('li', words.rosterEmpty, 'empty')]));
}

function openRosterEditor(player) {
    if (telegramMode || !data?.canManageRoster) return;
    rosterEdit = { player };
    rosterForm.reset();
    byId('roster-editor-title').textContent = player?.label ?? words.rosterAdd;
    byId('roster-name-label').hidden = Boolean(player);
    rosterForm.elements.label.disabled = Boolean(player);
    rosterForm.elements.division.value = player?.league ?? rosterLeague.value;
    rosterForm.elements.rating.value = player?.rating ?? '';
    byId('roster-rating-label').textContent = player ? words.rosterRating : words.rosterStartRating;
    byId('roster-state-label').hidden = !player;
    rosterForm.elements.state.value = player?.archived ? 'archived' : 'active';
    byId('roster-status').textContent = '';
    byId('roster-error').textContent = '';
    updateRosterEditor();
    rosterDialog.showModal();
    byId('roster-editor-title').focus();
}

function updateRosterEditor() {
    const player = rosterEdit.player;
    const rating = rosterForm.elements.rating.valueAsNumber;
    const needsReason = Boolean(player) && Number.isFinite(rating) && rating !== player.rating;
    byId('roster-reason-label').hidden = !needsReason;
    rosterForm.elements.reason.required = needsReason;
    const preview = byId('roster-rating-preview');
    preview.hidden = !needsReason;
    preview.textContent = needsReason ? player.rating + ' → ' + rating : '';
    byId('roster-archive-help').hidden = rosterForm.elements.state.value !== 'archived';
}

rosterSearch.addEventListener('input', renderRoster);
rosterLeague.addEventListener('change', renderRoster);
rosterStatus.addEventListener('change', renderRoster);
rosterForm.elements.rating.addEventListener('input', updateRosterEditor);
rosterForm.elements.state.addEventListener('change', updateRosterEditor);
byId('roster-add').addEventListener('click', () => openRosterEditor());
byId('roster-close').addEventListener('click', () => {
    if (!rosterForm.querySelector('[type=submit]').disabled) rosterDialog.close();
});
rosterDialog.addEventListener('cancel', event => {
    if (rosterForm.querySelector('[type=submit]').disabled) event.preventDefault();
});
rosterForm.addEventListener('submit', event => saving(event, 'roster-error', async () => {
    const player = rosterEdit.player;
    const current = { league: Number(rosterForm.elements.division.value), rating: rosterForm.elements.rating.valueAsNumber,
        archived: rosterForm.elements.state.value === 'archived' };
    const payload = player
        ? { previous: { league: player.league, rating: player.rating, archived: player.archived },
            current, reason: rosterForm.elements.reason.value }
        : { label: rosterForm.elements.label.value, league: current.league, rating: current.rating };
    const signature = JSON.stringify(payload);
    if (rosterEdit.signature !== signature) {
        rosterEdit.signature = signature;
        rosterEdit.id = crypto.randomUUID();
    }
    const path = player ? '/players/' + encodeURIComponent(player.ref) + '/roster' : '/players';
    try {
        await request(path, { id: rosterEdit.id, ...payload });
    } catch (error) {
        if (error.code === 'rosterVersion') await load().catch(reportError);
        throw error;
    }
    if (!player) rosterSearch.value = '';
    rosterStatus.value = current.archived ? 'archived' : 'active';
    if (rosterLeague.value) rosterLeague.value = String(current.league);
    await load();
    rosterDialog.close();
    const status = byId('roster-status');
    status.textContent = words.done;
    status.focus();
}));

const rosterAccessSearch = byId('roster-access-search');
const rosterAccessResults = byId('roster-access-results');
const rosterAccessStatus = byId('roster-access-status');

function rosterAccessError(error) {
    rosterAccessStatus.textContent = error.message || words.load;
}

function accessRow(account, label, accountId) {
    const row = node('div', null, 'scorekeeper-row');
    const detail = node('div');
    detail.append(node('strong', account.name), node('small', account.email));
    const action = button(label, async () => {
        if (rosterAccessSaving) return;
        rosterAccessSaving = true;
        action.disabled = true;
        rosterAccessStatus.textContent = '';
        try {
            await request('/roster-access', { accountId });
            rosterAccessResults.replaceChildren();
            rosterAccessSearch.reset();
            await loadRosterAccess();
            rosterAccessStatus.textContent = words.done;
        } catch (error) {
            rosterAccessError(error);
        } finally {
            rosterAccessSaving = false;
            action.disabled = false;
        }
    });
    row.append(detail, action);
    return row;
}

async function loadRosterAccess() {
    ({ delegate: rosterDelegate } = await request('/roster-access'));
    byId('roster-delegate').replaceChildren(rosterDelegate
        ? accessRow(rosterDelegate, words.rosterRevoke, null)
        : node('p', words.rosterNoDelegate));
}

rosterAccess.addEventListener('toggle', () => {
    if (rosterAccess.open && data?.canAssignRoster && !telegramMode) {
        loadRosterAccess().catch(rosterAccessError);
    }
});
rosterAccessSearch.addEventListener('submit', event => saving(event, 'roster-access-status', async () => {
    const query = rosterAccessSearch.elements.query.value.trim();
    const candidates = await request('/roster-access/search?' + new URLSearchParams({ query }));
    const action = rosterDelegate ? words.rosterReplace : words.rosterAssign;
    const rows = candidates.map(account => accessRow(account, action, account.id));
    rosterAccessResults.replaceChildren(...(rows.length ? rows : [node('p', words.scorekeeperNoResults)]));
}));

const scorekeeperSearch = byId('scorekeeper-search');
const scorekeeperStatus = byId('scorekeeper-status');

function scorekeeperError(error) {
    scorekeeperStatus.textContent = error.message || words.load;
}

function scorekeeperList(accounts, enable) {
    if (!accounts.length) {
        return [node('p', enable ? words.scorekeeperNoResults : words.scorekeeperEmpty, 'empty')];
    }
    return accounts.map(account => {
        const row = node('div', null, 'scorekeeper-row');
        const profile = node('div');
        profile.append(node('strong', account.name), node('small', account.email));
        const action = button(enable ? words.scorekeeperGrant : words.scorekeeperRevoke, async () => {
            action.disabled = true;
            scorekeeperStatus.textContent = '';
            try {
                await request('/scorekeepers/' + encodeURIComponent(account.id), { enabled: enable });
                await showScorekeeperGrants();
                if (enable) row.remove();
                scorekeeperStatus.textContent = words.done;
            } catch (error) {
                scorekeeperError(error);
            } finally {
                action.disabled = false;
            }
        });
        row.append(profile, action);
        return row;
    });
}

async function showScorekeeperGrants() {
    const accounts = await request('/scorekeepers');
    byId('scorekeeper-grants').replaceChildren(...scorekeeperList(accounts, false));
}

scorekeeperSearch.addEventListener('submit', event => saving(event, 'scorekeeper-status', async () => {
    const query = scorekeeperSearch.elements.query.value.trim();
    const accounts = await request('/scorekeepers/search?' + new URLSearchParams({ query }));
    byId('scorekeeper-candidates').replaceChildren(...scorekeeperList(accounts, true));
}));

for (const tab of document.querySelectorAll('[data-panel]')) {
    tab.addEventListener('click', () => showPanel(tab.dataset.panel));
}
for (const tab of document.querySelectorAll('[data-league]')) {
    tab.addEventListener('click', () => {
        league = tab.dataset.league;
        for (const control of document.querySelectorAll('[data-league]')) {
            control.setAttribute('aria-pressed', String(control === tab));
        }
        renderRanking();
    });
}
byId('reset').addEventListener('click', () => { selected.clear(); renderRanking(); });
byId('close-entry').addEventListener('click', () => entry.close());
entry.addEventListener('close', () => {
    if (confirmation.open) return;
    selected.delete([...selected].at(-1));
    renderRanking();
});
fixed.addEventListener('change', () => {
    draft = fixed.checked ? fixedDraft : rotatingDraft;
    renderScores();
});
fixedPair.addEventListener('change', renderScores);
add.addEventListener('click', addSet);
byId('back').addEventListener('click', () => { confirmation.close(); entry.showModal(); });
confirmation.addEventListener('cancel', event => {
    event.preventDefault();
    if (!confirmation.querySelector('[type=submit], .action').disabled) byId('back').click();
});
byId('close-moderation').addEventListener('click', () => moderation.close());
period.addEventListener('submit', event => { event.preventDefault(); load().catch(reportError); });
byId('all-time').addEventListener('click', () => { period.reset(); load().catch(reportError); });
byId('more').addEventListener('click', () => load(true).catch(reportError));
menu?.addEventListener('click', () => {
    const open = byId('navbarNav').classList.toggle('show');
    menu.classList.toggle('active', open);
    menu.setAttribute('aria-expanded', String(open));
});
async function openTelegramSession(initData) {
    const session = await request('/session', { initData });
    telegramSession = session.token;
    telegramMembership = session.membership;
}

function bindTelegramConnection(app) {
    const link = byId('league-connect-link');
    if (typeof app.openLink === 'function') {
        link.addEventListener('click', event => {
            event.preventDefault();
            app.openLink(link.href);
        });
    }
    const check = byId('league-connect-check');
    const status = byId('league-connect-status');
    check.addEventListener('click', async () => {
        check.disabled = true;
        status.textContent = '';
        try {
            await openTelegramSession(app.initData);
            await load();
            if (byId('league-connect').hidden) {
                document.querySelector('#divisions [aria-pressed="true"]').focus();
            } else {
                status.textContent = words.membershipPending;
            }
        } catch (error) {
            status.textContent = error.code === 'telegramSession' ? words.membershipReopen : (error.message || words.load);
        } finally {
            check.disabled = false;
        }
    });
}

async function start() {
    if (telegramMode) {
        const app = window.Telegram?.WebApp;
        if (!app?.initData) throw Error(words.telegramSession);
        app.ready();
        await openTelegramSession(app.initData);
        bindTelegramConnection(app);
        const linkedLeague = /^liga_([1-3])$/.exec(new URLSearchParams(app.initData).get('start_param'));
        if (linkedLeague) document.querySelector(`[data-league="${linkedLeague[1]}"]`).click();
    }
    await load();
    const tab = new URLSearchParams(location.search).get('tab');
    if (tab === 'operations' && operations && !telegramMode && data?.canManageRoster) {
        showPanel('operations');
    } else if (tab === 'roster' && !telegramMode && data?.canManageRoster) {
        showPanel('roster');
    } else if (data?.admin && (tab === 'scorekeepers' || tab === 'roster')) {
        showPanel('scorekeepers');
    }
}

start().catch(reportError);
