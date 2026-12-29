import assert from 'node:assert/strict';
import { readFile, mkdir } from 'node:fs/promises';
import { pathToFileURL } from 'node:url';
const fixture = JSON.parse(await readFile(process.argv[2], 'utf8'));
const base = new URL(fixture.baseUrl);
assert.equal(base.hostname, '127.0.0.1');
const { chromium } = await import(pathToFileURL(process.env.PLAYWRIGHT_MODULE_PATH).href);
const browser = await chromium.launch({ executablePath: process.env.CHROME_EXECUTABLE });
await mkdir('target/player-names-browser-qa', { recursive: true });
try {
  for (const language of ['ru', 'es', 'en']) {
    const context = await browser.newContext({ viewport: { width: language === 'ru' ? 1440 : 390, height: 900 } });
    await context.route('**/*', route => new URL(route.request().url()).origin === base.origin ? route.continue() : route.abort());
    await context.addCookies([{ name: 'cookieConsent', value: 'rejected', url: base.href }]);
    const page = await context.newPage();
    await page.goto(new URL('/players/registro?lang=' + language, base).href);
    await page.locator('#nombre').fill('Ivаn');
    await page.waitForFunction(() => document.getElementById('nombre').validity.customError);
    assert.equal(await page.locator('#nombre').inputValue(), 'Ivаn');
    assert.equal(await page.locator('#nombre').evaluate(input => input.nextElementSibling.tagName), 'LABEL');
    await page.locator('#nombre').fill('Jose\u0301');
    await page.locator('#apellido').fill('Peña');
    assert.equal(await page.locator('#nombre').evaluate(input => input.validity.customError), false);
    await page.goto(new URL('/login?lang=' + language, base).href);
    await page.locator('#username').fill(fixture.email);
    await page.locator('#password').fill(fixture.password);
    await Promise.all([page.waitForURL(url => url.pathname !== '/login'), page.locator('form.auth-form button[type=submit]').click()]);
    await page.goto(new URL('/perfil?lang=' + language, base).href);
    await page.waitForFunction(() => !!window.PlayerNames);
    await page.waitForSelector('[id^="player-name-"][id$="-hint"]:not([hidden])');
    assert.equal(await page.locator('#nombre').inputValue(), 'Иван');
    assert.equal(await page.locator('#nombre').evaluate(input => input.validity.customError), false);
    await page.locator('#apellido').fill('Другая');
    assert.equal(await page.locator('#apellido').evaluate(input => input.validity.customError), true);
    await page.locator('#apellido').fill('Иванов');
    await page.goto(new URL('/players/name-fixture', base).href);
    await page.waitForURL('**/players/oauth2/name');
    await page.locator('#nombre').fill('Ivаn');
    await page.waitForFunction(() => document.getElementById('nombre').validity.customError);
    await page.locator('#nombre').fill('José');
    await page.locator('#apellido').fill('Peña');
    await page.screenshot({ path: `target/player-names-browser-qa/google-${language}.png`, fullPage: true });
    await Promise.all([page.waitForURL(url => url.pathname !== '/players/oauth2/name'), page.locator('form button[type=submit]').click()]);
    assert.ok(!page.url().includes('/players/oauth2/name'));
    await context.close();
  }
  console.log('Latin names, mixed scripts, old profile and Google completion: RU/ES/EN, desktop/mobile passed');
} finally { await browser.close(); }
