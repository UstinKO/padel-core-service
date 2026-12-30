import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import {pathToFileURL} from 'node:url';

const sample = JSON.parse(await readFile(process.argv[2], 'utf8'));
const base = new URL(sample.baseUrl);
assert.equal(base.hostname, '127.0.0.1');
const {chromium} = await import(pathToFileURL(process.env.PLAYWRIGHT_MODULE_PATH).href);
const browser = await chromium.launch({executablePath:process.env.CHROME_EXECUTABLE});

async function accept(id, width, lang, amounts, expected) {
    const mobile = width < 500;
    const context = await browser.newContext({baseURL:base.href, viewport:{width,height:920}, isMobile:mobile, hasTouch:mobile});
    await context.addCookies([{name:'cookieConsent', value:'rejected', url:base.href}]);
    const forbidden = [];
    await context.route('**/*', route => {
        const url = new URL(route.request().url());
        if (url.origin !== base.origin) return route.abort();
        if (/\/vouchers\/[^/]+\/(telegram|whatsapp)$/.test(url.pathname)) {
            forbidden.push(url.pathname);
            return route.abort();
        }
        return route.continue();
    });
    const page = await context.newPage();
    page.setDefaultTimeout(15000);
    page.on('response', r => {
        if (r.url().includes('/vouchers') && !r.ok()) console.log('Voucher HTTP', r.status(), new URL(r.url()).pathname);
    });
    page.on('pageerror', e => console.log('Page error', e.message.slice(0, 150)));
    const details = '/admin/tournaments/' + id;
    const root = page.locator('#pv');
    const action = key => root.locator('[data-action="' + key + '"]');
    const message = root.locator('[data-message]');
    const select = root.locator('[data-pick]');
    const register = async () => {
        const response = await context.request.get(details + '/vouchers/register', {headers:{Accept:'application/json'}});
        assert.equal(response.status(), 200);
        return (await response.json()).entries.filter(entry => !entry.revoked);
    };
    async function open() {
        assert.equal((await page.goto(details + '?lang=' + lang)).status(), 200);
        await page.locator('#pv-open').click();
    }
    async function confirm() {
        await action('advance').click();
        await action('edit').waitFor();
        await action('advance').click();
        await root.locator('a[download][href$="/zip"]').waitFor();
    }
    async function checkImage() {
        await page.waitForFunction(() => document.querySelector('#pv img.preview')?.naturalWidth === 1440);
        assert.equal(await root.locator('img.preview').evaluate(image => image.naturalHeight), 900);
    }
    try {
        await page.goto('/login');
        await page.locator('#username').fill(sample.email);
        await page.locator('#password').fill(sample.password);
        await Promise.all([page.waitForURL(url => url.pathname !== '/login'),
            page.locator('form.auth-form button[type=submit]').click()]);
        await open();
        for (const [key, amount] of [['first', amounts[0]], ['second', amounts[1]]]) {
            await root.locator('[data-field="' + key + '.kind"]').selectOption('VOUCHER');
            await root.locator('[data-field="' + key + '.amount"]').fill(String(amount));
        }
        await select.nth(expected.length - 1).waitFor();
        assert.equal(await select.count(), expected.length);
        assert.equal((await register()).length, 0);
        for (const locale of ['ru', 'en', 'es']) {
            await root.locator('[data-lang]').selectOption(locale);
            await root.locator('[data-message][lang="' + locale + '"]').waitFor();
            const body = await message.inputValue();
            for (const token of ['sixtypadel.com', 'hws-hollywood-store/', 'wa.me/5491128070554', 'Bonpland 2436', 'DNI']) {
                assert.ok(body.includes(token), locale + ' ' + token);
            }
            assert.ok(body.length <= 1024);
        }
        await checkImage();
        await action('dni').click();
        assert.match(await message.inputValue(), /enviá tu número de DNI/);
        await select.nth(1).click();
        assert.doesNotMatch(await message.inputValue(), /enviá tu número de DNI/);
        await select.first().click();
        await action('restoreMessage').click();
        assert.ok(await root.evaluate(el => el.scrollWidth <= el.clientWidth + 2));
        await confirm();
        await checkImage();
        const issued = await register();
        assert.deepEqual(issued.map(e => Number(e.document.line.amount)), expected);
        assert.equal(new Set(issued.map(e => e.document.code)).size, expected.length);
        await open();
        await select.nth(expected.length - 1).waitFor();
        await checkImage();
        const png = root.locator('a[download][href$="/png"]');
        for (const link of [png, root.locator('a[download][href$="/zip"]')]) {
            const [download] = await Promise.all([page.waitForEvent('download'), link.click()]);
            assert.equal(await download.failure(), null);
            const file = await readFile(await download.path());
            assert.ok(file.length > 1000);
            assert.deepEqual([...file.subarray(0, 2)], link === png ? [137, 80] : [80, 75]);
        }
        if (!mobile) {
            const first = issued[0].document.code;
            await action('VOID').click();
            await root.locator('[data-reason]').fill('QA · corregir un solo voucher');
            await action('save').click();
            await action('one-' + first).click();
            await checkImage();
            await confirm();
            const updated = await register();
            assert.equal(updated.length, 4);
            assert.equal(updated.filter(e => e.document.replaces === first).length, 1);
            assert.deepEqual(updated.slice(1), issued.slice(1));
        }
        assert.deepEqual(forbidden, []);
    } catch (error) {
        console.log('Viewport', width, 'status', await root.locator('.status').allTextContents(),
            'warnings', await root.locator('.notice').allTextContents());
        throw error;
    } finally {
        await context.close();
    }
}

try {
    await accept(sample.pairs, 1440, 'ru', [250000,150000], [125000,125000,75000,75000]);
    await accept(sample.king, 390, 'es', [100000,50000], [100000,50000]);
} finally {
    await browser.close();
}
