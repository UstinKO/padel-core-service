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
} finally {
    await browser.close();
}
