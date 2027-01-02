import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';

const { chromium, devices } = await import(process.env.PLAYWRIGHT_MODULE_PATH ?? 'playwright');
const f = JSON.parse(await readFile(process.argv[2], 'utf8'));
const browser = await chromium.launch({ executablePath: process.env.PARTICIPATION_CHROME || undefined });
const desktop = { viewport: { width: 1440, height: 960 }, locale: 'ru-RU' };
const mobile = { ...devices['iPhone 13'], locale: 'es-AR' };

async function session(options, email) {
    const context = await browser.newContext(options);
    await context.addCookies([{ name: 'cookieConsent', value: 'rejected', url: f.baseUrl }]);
    await context.route('**/*', route => route.request().url().startsWith(f.baseUrl + '/') ? route.continue() : route.abort());
    const page = await context.newPage();
    page.setDefaultTimeout(12000);
    if (email) {
        await page.goto(f.baseUrl + '/login');
        await page.locator('#username').fill(email);
        await page.locator('#password').fill(f.password);
        await Promise.all([
            page.waitForURL(url => url.pathname !== '/login'),
            page.locator('form.auth-form button[type=submit]').click()
        ]);
    }
    return page;
}

async function read(page, path) {
    const response = await page.request.get(f.baseUrl + path, { maxRedirects: 0 });
    assert.equal(response.status(), 200, path + ' HTTP ' + response.status());
    return response.json();
}

const board = (page, id) => read(page, '/admin/tournaments/' + id + '/participants');
const detail = (page, id) => read(page, '/api/public/tournaments/' + id);
const ownEvent = async page => (await read(page, '/api/players/me/events')).upcoming.find(r => r.event.id === f.eventId);
const names = rows => rows.flatMap(r => r.names).join(' ');

async function checkHidden(visitor) {
    const hidden = await detail(visitor, f.hiddenId);
    assert.equal(hidden.participantsVisible, false);
    assert.deepEqual(hidden.participants, { confirmed: [], waitlist: [] });
}

const control = (page, name) => page.locator('.pair-roster-link[aria-label*="' + name + '"]');

async function payments(page, id, lang, name) {
    const url = f.baseUrl + '/admin/tournaments/' + id + '/payments?lang=' + lang;
    assert.equal((await page.goto(url)).status(), 200);
    await control(page, name).waitFor();
    assert.equal(await page.locator('html').getAttribute('lang'), lang);
}

async function layout(page, name, touch) {
    const link = control(page, name);
    assert.equal(await link.count(), 1);
    const row = link.locator('xpath=ancestor::tr[1]');
    const cell = link.locator('..');
    assert.equal(await cell.getAttribute('rowspan'), '2');
    assert.equal(await cell.evaluate(td => td === td.parentNode.lastElementChild), true);
    const width = async selector => (await row.locator(selector).boundingBox()).width;
    const id = await width('.transaction-input');
    assert.ok(await width('.method-select') > id * 2);
    assert.ok(await width('.notes-input') > id * 2);
    assert.ok(await width('.status-select') > id);
    if (touch) assert.ok((await link.boundingBox()).height >= 44);
    await row.locator('.transaction-input').focus();
    assert.ok(await width('.transaction-input') > id * 2);
    await link.focus();
}

async function submit(page, id, selector, preview) {
    const path = '/admin/tournaments/' + id + '/participants' + (preview ? '/preview' : '');
    const [response] = await Promise.all([
        page.waitForResponse(r => r.request().method() === 'POST' && new URL(r.url()).pathname === path),
        page.locator(selector).click()
    ]);
    assert.equal(response.status(), 200, path + ' HTTP ' + response.status());
    // Подтверждение сразу перезагружает документ. После него читаем сохранённый состав.
    if (preview) return response.json();
}

async function change(page, id, name, action, member) {
    await control(page, name).click();
    await page.selectOption('#solo-action', action);
    if (member) await page.selectOption('#solo-member', member);
    if (action === 'REPLACE') {
        await page.selectOption('#solo-mode', 'single');
        await page.selectOption('#solo-single', String(f.singleId));
    }
    const preview = await submit(page, id, '#solo-review', true);
    await page.locator('#solo-confirm').waitFor();
    assert.equal(preview.levelOverrideRequired, false);
    assert.ok(await page.locator('#solo-dialog').evaluate(d => d.scrollWidth <= d.clientWidth + 1));
    if (action === 'SPLIT') {
        const terms = preview.impact.splitTerms;
        assert.equal(terms.currency, 'ARS');
        assert.equal(terms.keptPaid, 400);
        assert.equal(terms.reservePaid, 700);
        assert.equal(terms.lateObligation, 1000);
        assert.ok(!preview.impact.settlement);
        const amounts = page.locator('.pair-allocation');
        assert.equal(await amounts.count(), 2);
        assert.match(await amounts.first().innerText(), /400/);
        assert.match(await amounts.last().innerText(), /700/);
    }
    await Promise.all([
        page.waitForEvent('domcontentloaded'),
        submit(page, id, '#solo-confirm', false)
    ]);
    console.log('Pair roster QA: ' + action + ' confirmed');
    return board(page, id);
}

try {
    const admin = await session(desktop, f.admin);
    const organizer = await session(mobile, f.organizer);
    const player = await session(mobile, f.player);
    const visitor = await session(desktop);
    assert.equal((await board(admin, f.hiddenId)).pairs.length, 1);
    assert.equal((await board(organizer, f.eventId)).pairs.length, 4);
    const own = await ownEvent(player);
    assert.match(own.partnerName, /Bruno/);
    assert.equal(own.paymentStatus, 'PAID');
    const initial = await detail(visitor, f.eventId);
    assert.equal(initial.participantsVisible, true);
    assert.match(names(initial.participants.confirmed), /Alma/);
    await checkHidden(visitor);
    console.log('Pair roster QA: staff sessions, player account and public visibility OK');
    await payments(admin, f.hiddenId, 'ru', 'Julia');
    await layout(admin, 'Julia', false);
    const privateChange = await change(admin, f.hiddenId, 'Julia', 'WITHDRAW', 'second');
    assert.ok(privateChange.departures.some(p => p.name.includes('Kevin')));
    await checkHidden(visitor);

    await payments(organizer, f.eventId, 'es', 'Alma');
    await layout(organizer, 'Alma', true);
    const split = await change(organizer, f.eventId, 'Alma', 'SPLIT', 'first');
    assert.equal(split.departures.length, 0);
    for (const [name, amount, status] of [['Alma', 400, 'CONFIRMED'], ['Bruno', 700, 'WAITLIST']]) {
        const person = split.singles.find(p => p.name.includes(name));
        assert.equal(person.status, status);
        assert.deepEqual(person.payments.map(p => p.amount), [amount]);
    }
    const after = await ownEvent(player);
    assert.equal(after.registrationId, own.registrationId);
    assert.equal(after.paymentStatus, 'PAID');
    assert.ok(!after.partnerName);
    await player.goto(f.baseUrl + '/players/dashboard?lang=es');
    await player.locator('.torneo-card[data-tournament-id="' + f.eventId + '"]').first().waitFor({ state: 'attached' });
    const main = async () => names((await detail(visitor, f.eventId)).participants.confirmed);
    assert.match(await main(), /Alma/);
    assert.doesNotMatch(await main(), /Bruno|Gustavo/);

    const replaced = await change(organizer, f.eventId, 'Clara', 'REPLACE', 'second');
    assert.ok(replaced.pairs.some(p => p.firstName.includes('Clara') && p.secondName.includes('Ivan')));
    assert.match(await main(), /Ivan/);
    assert.doesNotMatch(await main(), /Diego/);
    const partial = await change(organizer, f.eventId, 'Elena', 'WITHDRAW', 'second');
    assert.ok(partial.singles.some(p => p.name.includes('Elena') && p.status === 'CONFIRMED'));
    assert.match(await main(), /Elena/);
    assert.doesNotMatch(await main(), /Fabio|Gustavo/);
    await payments(organizer, f.eventId, 'en', 'Clara');
    const cancelled = await change(organizer, f.eventId, 'Clara', 'CANCEL_PAIR');
    const final = await detail(visitor, f.eventId);
    assert.equal(final.occupied, initial.occupied);
    assert.match(names(final.participants.confirmed), /Gustavo/);
    assert.match(names(final.participants.confirmed), /Hugo/);
    assert.doesNotMatch(names(final.participants.confirmed), /Clara|Diego|Ivan|Fabio/);
    assert.doesNotMatch(names(final.participants.waitlist), /Gustavo|Hugo/);
    for (const name of ['Diego', 'Fabio', 'Clara', 'Ivan']) {
        assert.equal(cancelled.departures.filter(d => d.name.includes(name)).length, 1);
    }
    console.log('Pair roster QA: RU desktop, ES/EN mobile, money, cabinet, reserve and public list OK');
} finally {
    await browser.close();
}
