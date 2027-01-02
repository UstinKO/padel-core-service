import assert from 'node:assert/strict';
import { readFile, writeFile, mkdir } from 'node:fs/promises';
const { chromium } = await import(process.env.PLAYWRIGHT_MODULE_PATH);
const fixture = JSON.parse(await readFile(process.argv[2], 'utf8'));
const origin = new URL(fixture.baseUrl);
assert.equal(origin.hostname, '127.0.0.1');
const output = 'target/telegram-browser-qa';
await mkdir(output, { recursive: true });
const labels = { ru: ['Развернуть', 'Свернуть'], es: ['Expandir', 'Contraer'], en: ['Expand', 'Collapse'] };
const declineHeadings = { ru: 'Отказались', es: 'No pueden asistir', en: 'Declined' };
const checks = [], errors = [], writes = [];
const browser = await chromium.launch({ executablePath: process.env.BROWSER_CHROMIUM_PATH });
const context = await browser.newContext({ viewport: { width: 1440, height: 1100 } });
await context.route('**/*', route => {
    const url = new URL(route.request().url());
    const asset = ['stylesheet', 'script', 'font', 'image'].includes(route.request().resourceType());
    const cdn = ['cdnjs.cloudflare.com', 'cdn.jsdelivr.net', 'fonts.googleapis.com', 'fonts.gstatic.com'];
    return url.origin === origin.origin || asset && cdn.includes(url.hostname) ? route.continue() : route.abort();
});
const page = await context.newPage();
page.setDefaultTimeout(15000);
page.on('pageerror', error => errors.push(String(error)));
page.on('request', request => { if (request.method() !== 'GET') writes.push(request.url()); });
page.on('dialog', dialog => dialog.type() === 'beforeunload' ? dialog.accept() : dialog.dismiss());
const panel = page.locator('[data-tg-admin]');
const disclosure = panel.locator('[data-tg-disclosure]');
const heading = disclosure.locator('summary');
const isOpen = () => disclosure.evaluate(el => el.open);
// Событие toggle сохраняет выбор отдельной задачей; перед навигацией дожидаемся записи.
const stored = async () => {
    const expected = await isOpen();
    await page.waitForFunction(open => {
        const panel = document.querySelector('[data-tg-admin]');
        const details = panel.querySelector('[data-tg-disclosure]');
        const key = 'telegram-admin-expanded:' + details.dataset.preferenceUserId + ':' + panel.dataset.tournamentId;
        return details.open === open && localStorage.getItem(key) === String(open);
    }, expected);
};
const ready = () => page.waitForFunction(() => document.querySelector('[data-tg-admin]')?.dataset.busy === 'false');
const record = name => { checks.push(name); console.log('PASS ' + name); };
const visit = async (id, language) => {
    const summaryRead = page.waitForResponse(r => new URL(r.url()).pathname === '/api/admin/tournaments/' + id + '/telegram');
    const response = await page.goto(fixture.baseUrl + '/admin/tournaments/' + id + '/payments?lang=' + language);
    assert.equal(response.status(), 200);
    assert.equal((await summaryRead).status(), 200, 'Сводка Telegram должна успешно загрузиться');
    await ready();
};
const formData = () => page.locator('#paymentForm').evaluate(form => [...new FormData(form)]);
async function fits(width) {
    await page.setViewportSize({ width, height: 1100 });
    const bounds = await panel.boundingBox();
    assert.ok(bounds.x >= 0 && bounds.x + bounds.width <= width + 1, 'Панель выходит за экран ' + width);
    assert.ok(await panel.evaluate(el => el.scrollWidth <= el.clientWidth + 1), 'Горизонтальная прокрутка панели');
    assert.ok((await heading.boundingBox()).height >= 44);
}
try {
    for (const account of fixture.accounts) {
        // Все браузерные сценарии делят один IP; новый блок начинается после полного окна лимитов API и входа.
        await new Promise(resolve => setTimeout(resolve, 61_000));
        await context.clearCookies();
        await page.goto(fixture.baseUrl + '/login');
        const rejectCookies = page.locator('#cookieConsentBanner .cookie-btn-reject');
        if (await rejectCookies.isVisible()) await rejectCookies.click();
        await page.locator('#username').fill(account.email);
        await page.locator('#password').fill(fixture.password);
        await Promise.all([page.waitForURL(url => url.pathname === '/admin'), page.locator('form.auth-form button[type=submit]').click()]);
        if (account.role === 'ADMIN') {
            await visit(fixture.accounts[0].eventIds[0], 'ru');
            assert.equal(await isOpen(), false);
            record('Состояние другого аккаунта в том же браузере не применяется');
        }
        const [eventId, secondId] = account.eventIds;
        for (const language of ['ru', 'es', 'en']) {
            await visit(eventId, language);
            assert.equal(await isOpen(), false);
            assert.equal(await disclosure.getAttribute('data-preference-user-id'), String(account.ownerId));
            assert.equal(await panel.locator('[data-tg-total]').textContent(), '20');
            assert.equal(await panel.locator('[data-tg-participants]').isVisible(), false);
            assert.equal(await panel.locator('[data-tg-request]').isVisible(), true);
            assert.equal(await disclosure.locator('.telegram-disclosure-expand').innerText(), labels[language][0]);
            for (const width of [1440, 390, 320]) {
                await fits(width);
                assert.ok((await panel.boundingBox()).height < 560, 'Panel too tall: ' + width + 'px, ' + (await panel.boundingBox()).height + 'px');
                if (account.role === 'SUPER_ADMIN' && language === 'ru') {
                    await panel.screenshot({ path: `${output}/disclosure-closed-${width}.png` });
                }
            }
            const row = page.locator('#paymentForm tbody tr').first();
            await row.locator('input[name$=".amount"]').fill('123.45');
            await row.locator('input[name$=".attended"]').check();
            await row.locator('input[name$=".participationConfirmed"]').check();
            await row.locator('select[name$=".currency"]').selectOption('USD');
            await row.locator('select[name$=".paymentStatus"]').selectOption('PAID');
            await row.locator('input[name$=".notes"]').fill('QA draft, do not save');
            const draft = await formData();
            const writeCount = writes.length;
            await heading.click(); await stored();
            assert.equal(await isOpen(), true);
            assert.equal(await disclosure.locator('.telegram-disclosure-collapse').innerText(), labels[language][1]);
            assert.equal(await panel.locator('[data-tg-summary]').isVisible(), account.role === 'SUPER_ADMIN');
            for (const width of [1440, 390, 320]) {
                await fits(width);
                if (account.role === 'SUPER_ADMIN' && language === 'ru') {
                    await panel.screenshot({ path: `${output}/disclosure-open-${width}.png` });
                }
            }
            await heading.press('Enter'); await stored();
            assert.equal(await isOpen(), false);
            await heading.press('Space'); await stored();
            assert.equal(await isOpen(), true);
            assert.deepEqual(await formData(), draft);
            assert.equal(writes.length, writeCount);
            const refreshed = page.waitForResponse(r => new URL(r.url()).pathname.endsWith('/telegram') && r.request().method() === 'GET');
            await panel.locator('[data-tg-refresh]').click();
            const summary = await (await refreshed).json();
            await ready();
            assert.equal(await isOpen(), true);
            const previewRoute = '**/telegram/confirmations/preview';
            const sendRoute = '**/telegram/confirmations/send';
            const dialog = page.locator('[data-tg-compose-dialog]');
            const fixturePreview = {draftId:'00000000-0000-4000-8000-000000000001',total:20,
                expiresAt:new Date(Date.now()+600000).toISOString(),messages:[{registrationId:1,playerName:'QA Player',language,text:'Base message'}]};
            const prepared = async route => route.fulfill({status:200,contentType:'application/json',body:JSON.stringify(fixturePreview)});
            await page.route(previewRoute, prepared);
            let sends = 0, submitted;
            const accepted = async route => {
                sends++; submitted=route.request().postDataJSON();
                await route.fulfill({status:200,contentType:'application/json',body:JSON.stringify(summary)});
            };
            await page.route(sendRoute, accepted);
            await panel.locator('[data-tg-request]').click();
            const editor = dialog.locator('textarea');
            await editor.waitFor();
            const edited = '<img src=x onerror="window.confirmationXss=true"> Added instructions';
            await editor.fill(edited);
            assert.equal(sends, 0);
            await dialog.locator('[data-confirmation-review]').click();
            assert.equal(await dialog.locator('[data-confirmation-final-messages] p').innerText(),edited);
            assert.equal(await dialog.locator('[data-confirmation-final-messages] img').count(),0);
            assert.equal(await page.evaluate(() => window.confirmationXss),undefined);
            await dialog.locator('[data-confirmation-back]').click();
            assert.equal(await editor.inputValue(),edited);
            await dialog.locator('[data-confirmation-close]').click();
            assert.equal(sends,0);
            await panel.locator('[data-tg-request]').click();
            await editor.waitFor();
            await page.waitForFunction(() => !document.querySelector('[data-confirmation-review]').disabled);
            assert.equal(await editor.inputValue(),edited);
            await dialog.locator('[data-confirmation-review]').click();
            for (const width of [1440,390,320]) {
                await page.setViewportSize({width,height:1100});
                assert.ok(await dialog.evaluate(element => element.scrollWidth <= element.clientWidth+1));
                if (account.role==='SUPER_ADMIN') await dialog.screenshot({path:output+'/confirmation-'+language+'-'+width+'.png'});
            }
            await dialog.locator('[data-confirmation-send]').click();
            await page.waitForFunction(() => document.querySelector('[data-confirmation-send]').disabled &&
                document.querySelector('[data-confirmation-messages]').children.length===0);
            assert.equal(sends,1);
            assert.equal(submitted.confirmed,true);
            assert.deepEqual(submitted.messages,[{registrationId:1,text:edited}]);
            await dialog.locator('[data-confirmation-close]').click();
            await page.unroute(sendRoute,accepted);
            const uncertain = async route => { sends++; await route.abort(); };
            await page.route(sendRoute,uncertain);
            await panel.locator('[data-tg-request]').click();
            await editor.waitFor();
            await page.waitForFunction(() => !document.querySelector('[data-confirmation-review]').disabled);
            await dialog.locator('[data-confirmation-review]').click();
            await dialog.locator('[data-confirmation-send]').click();
            await page.waitForFunction(() => document.querySelector('[data-confirmation-status]').textContent &&
                !document.querySelector('[data-confirmation-close]').disabled);
            assert.equal(await dialog.locator('[data-confirmation-send]').isDisabled(),true);
            assert.equal(sends,2);
            await dialog.locator('[data-confirmation-close]').click();
            assert.deepEqual(await formData(),draft);
            await page.unroute(previewRoute,prepared);
            await page.unroute(sendRoute,uncertain);
            const failed = async route => route.fulfill({status:500,contentType:'application/json',body:'{}'});
            await page.route(previewRoute,failed);
            await panel.locator('[data-tg-request]').click();
            await page.waitForFunction(() => !document.querySelector('[data-confirmation-refresh]').disabled);
            assert.equal(await dialog.locator('[data-confirmation-review]').isDisabled(),true);
            assert.equal(sends,2);
            await dialog.locator('[data-confirmation-close]').click();
            await page.unroute(previewRoute,failed);
            await heading.click(); await stored();
            await page.reload(); await ready();
            assert.equal(await isOpen(), false);
            await heading.click(); await stored();
            await page.reload(); await ready();
            assert.equal(await isOpen(), true);
            await visit(secondId, language);
            assert.equal(await isOpen(), false);
            const declines = page.locator('[data-tg-declines]');
            assert.equal(await declines.isVisible(), true);
            assert.match(await declines.locator('h3').innerText(), new RegExp(declineHeadings[language]));
            const expectedDeclines = account.role === 'SUPER_ADMIN' ? 1 : 0;
            assert.equal(Number(await declines.locator('[data-tg-declines-count]').innerText()), expectedDeclines);
            assert.equal(await declines.evaluate(el => el.open), false);
            await declines.locator('summary').click();
            assert.equal(await declines.evaluate(el => el.open), true);
            assert.equal(await declines.locator('[data-tg-declines-empty]').isVisible(), expectedDeclines === 0);
            if (expectedDeclines) {
                const reply = declines.locator('[data-tg-declines-list] li');
                assert.equal(await reply.locator('strong').innerText(), 'Telegram declined');
                assert.match(await reply.locator('time').innerText(), /10:42/);
                assert.ok(!(await panel.locator('[data-tg-participants]').textContent()).includes('Telegram declined'));
            }
            await fits(320);
            assert.ok(await declines.evaluate(el => el.scrollWidth <= el.clientWidth + 1),
                'Список отказов выходит за мобильную панель');
            await visit(eventId, language);
            assert.equal(await isOpen(), true);
            assert.equal(await declines.isVisible(), true);
            assert.equal(Number(await declines.locator('[data-tg-declines-count]').innerText()), expectedDeclines);
            assert.equal(await declines.evaluate(el => el.open), false);
            await declines.locator('summary').click();
            assert.equal(await declines.evaluate(el => el.open), true);
            assert.equal(await declines.locator('[data-tg-declines-empty]').isVisible(), expectedDeclines === 0);
            if (expectedDeclines) {
                const reply = declines.locator('[data-tg-declines-list] li');
                assert.equal(await reply.locator('strong').innerText(), 'Telegram withdrawal');
                assert.ok(Number.isFinite(Date.parse(await reply.locator('time').getAttribute('datetime'))));
                assert.ok(!(await panel.locator('[data-tg-participants]').textContent()).includes('Telegram withdrawal'));
            }
            await heading.click(); await stored();
            record(`${account.role} / ${language}: сводка, клавиатура, 320/390/1440, черновик, запросы и сохранение состояния`);
        }
        await heading.click(); await stored();
        if (['ORGANIZER', 'CLUB_ADMIN'].includes(account.role)) {
            const forbidden = await context.request.get(fixture.baseUrl + '/api/admin/tournaments/' + fixture.accounts[0].eventIds[0] + '/telegram');
            assert.equal(forbidden.status(), 403);
            record(`${account.role}: чужое мероприятие недоступно`);
        }
    }
    assert.equal(writes.some(url => url.includes('/payments/save')), false);
    assert.deepEqual(errors, []);
    await writeFile(output + '/disclosure-report.json', JSON.stringify({ ok: true, checks }, null, 2));
} catch (error) {
    console.error(error);
    await page.screenshot({ path: output + '/disclosure-failure.png', fullPage: true }).catch(() => {});
    await writeFile(output + '/disclosure-report.json', JSON.stringify({ ok: false, checks, error: String(error), errors }, null, 2));
    process.exitCode = 1;
} finally {
    await browser.close();
}
