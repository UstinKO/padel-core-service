import { createRequire } from 'node:module';
import { readFile } from 'node:fs/promises';
import assert from 'node:assert/strict';
import { pathToFileURL } from 'node:url';

const require = createRequire(import.meta.url);
const { chromium } = process.env.PLAYWRIGHT_MODULE_PATH
    ? await import(pathToFileURL(process.env.PLAYWRIGHT_MODULE_PATH).href) : require('playwright');
const script = await readFile(new URL('../../padel-web/src/main/resources/static/js/payment-attendance.js', import.meta.url), 'utf8');
const css = await readFile(new URL('../../padel-web/src/main/resources/static/css/payment-attendance.css', import.meta.url), 'utf8');
const browser = await chromium.launch({ headless: true, executablePath: process.env.CHROME_EXECUTABLE });
let checked = 0;
try {
    for (const width of [320, 390, 1440]) {
        for (const language of ['ru', 'es', 'en']) {
            const page = await browser.newPage({ viewport: { width, height: 900 } });
            let submitted = '';
            await page.route('http://presence.test/attendance', route => {
                submitted = route.request().postData();
                return route.fulfill({ contentType: 'text/html', body: '<p>saved</p>' });
            });
            const properties = await readFile(new URL(`../../padel-web/src/main/resources/i18n/messages_${language}.properties`, import.meta.url), 'utf8');
            const value = key => properties.split('\n').find(line => line.startsWith(`admin.payments.presence.${key}=`)).split('=').slice(1).join('=');
            const fixture = `<!doctype html><html lang="${language}"><head><style>dialog { margin: 0; } ${css}</style></head><body>
                <dialog class="attendance-review" data-attendance-review aria-labelledby="title">
                    <h2 id="title">${value('review_title')}</h2>
                    <p>${value('review_description')}</p>
                    <form method="post" action="http://presence.test/attendance">
                        <div class="attendance-review-players">
                            <label class="attendance-review-player"><input type="hidden" name="choices[0].registrationId" value="101">
                                <input type="checkbox" name="choices[0].arrived" value="true">Игрок / Jugador / Player</label>
                            <label class="attendance-review-player"><input type="hidden" name="choices[1].registrationId" value="102">
                                <input type="checkbox" name="choices[1].arrived" value="true">Гость / Invitado / Guest</label>
                        </div>
                        <div class="attendance-review-actions"><button type="submit">${value('confirm')}</button>
                            <button type="button" data-attendance-dismiss>${value('not_yet')}</button></div>
                    </form>
                </dialog></body></html>`;
            await page.setContent(fixture);
            await page.addScriptTag({ content: script });
            const dialog = page.locator('dialog');
            assert.equal(await dialog.isVisible(), true);
            assert.equal(await page.locator('button[type="submit"]').isEnabled(), false);
            const box = await dialog.boundingBox();
            assert.ok(box.x >= 0 && box.x + box.width <= width + 1);
            assert.ok(Math.abs(box.x - (width - box.width) / 2) <= 1);
            await page.locator('[data-attendance-dismiss]').click();
            assert.equal(await dialog.isVisible(), false);
            assert.equal(submitted, '');

            await page.setContent(fixture);
            await page.addScriptTag({ content: script });
            await page.keyboard.press('Escape');
            assert.equal(await dialog.isVisible(), false);
            assert.equal(submitted, '');

            await page.setContent(fixture);
            await page.addScriptTag({ content: script });
            await page.locator('input[name="choices[1].arrived"]').check();
            assert.equal(await page.locator('button[type="submit"]').isEnabled(), true);
            await Promise.all([page.waitForURL('http://presence.test/attendance'), page.locator('button[type="submit"]').click()]);
            const data = new URLSearchParams(submitted);
            assert.equal(data.get('choices[1].arrived'), 'true');
            assert.equal(data.has('choices[0].arrived'), false);
            assert.equal([...data.keys()].some(key => key.includes('payment')), false);
            await page.close();
            checked++;
        }
    }
    console.log(`Payment attendance dialog: ${checked} browser cases passed`);
} finally {
    await browser.close();
}
