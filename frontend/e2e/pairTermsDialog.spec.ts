import { readFile } from 'node:fs/promises';
import { expect, test, type Locator } from '@playwright/test';

const staticRoot = new URL('../../padel-web/src/main/resources/static/', import.meta.url);

async function centered(dialog: Locator) {
  await expect(dialog).toBeVisible();
  const box = await dialog.evaluate((element) => {
    const bounds = element.getBoundingClientRect();
    return {
      x: bounds.x,
      y: bounds.y,
      right: bounds.right,
      bottom: bounds.bottom,
      dx: Math.abs(bounds.x + bounds.width / 2 - innerWidth / 2),
      dy: Math.abs(bounds.y + bounds.height / 2 - innerHeight / 2),
      width: innerWidth,
      height: innerHeight,
    };
  });
  expect(box.dx).toBeLessThanOrEqual(1);
  expect(box.dy).toBeLessThanOrEqual(1);
  expect(box.x).toBeGreaterThanOrEqual(0);
  expect(box.y).toBeGreaterThanOrEqual(0);
  expect(box.right).toBeLessThanOrEqual(box.width);
  expect(box.bottom).toBeLessThanOrEqual(box.height);
}

for (const language of ['ru', 'es', 'en']) {
  for (const viewport of [
    { width: 1440, height: 900 },
    { width: 390, height: 844 },
    { width: 320, height: 568 },
    { width: 390, height: 360 },
  ]) {
    test(`PairTerms: центрирование, прокрутка и действия ${language}/${viewport.width}x${viewport.height}`, async ({
      page,
    }) => {
      await page.setViewportSize(viewport);
      const errors: string[] = [];
      const mutations: string[] = [];
      page.on('pageerror', (error) => errors.push(error.message));
      const messages = await readFile(
        new URL(`js/i18n/messages-${language}.js`, staticRoot),
        'utf8',
      );
      const translate = await readFile(new URL('js/i18n/t.js', staticRoot), 'utf8');
      const script = await readFile(new URL('js/pair-terms.js', staticRoot), 'utf8');
      const styles = await Promise.all(
        ['style', 'dashboard', 'participation'].map((name) =>
          readFile(new URL(`css/${name}.css`, staticRoot), 'utf8'),
        ),
      );
      const terms = {
        eventName: 'Americano QA',
        category: 'TODOS',
        startsAt: '2026-12-04T13:00:00Z',
        freeUntil: '2026-12-03T13:00:00Z',
        currency: 'ARS',
        pricePerPlayer: 0,
        pairPrice: 0,
        lateObligation: 0,
      };
      await page.route('**/*', async (route) => {
        const request = route.request();
        const url = new URL(request.url());
        if (url.hostname !== 'pair-terms.test') return route.abort();
        if (request.method() === 'POST') {
          mutations.push(url.pathname + url.search);
          return route.fulfill({ json: { success: true, legacy: true } });
        }
        if (url.pathname.endsWith('/my-registration')) {
          return route.fulfill({
            json: {
              status: 'CONFIRMED',
              canReplacePartner: true,
              partnerId: 2,
              partnerFirstName: 'QA',
            },
          });
        }
        if (url.pathname.endsWith('/pair-cancellation')) {
          return route.fulfill({ json: { legacy: true, canLeave: true, canReplace: true } });
        }
        if (url.pathname.endsWith('/my-pair-terms')) {
          return route.fulfill({ json: { terms, canAccept: false } });
        }
        if (url.pathname !== '/') return route.abort();
        return route.fulfill({
          contentType: 'text/html',
          body: `<!doctype html><html lang="${language}"><head><meta charset="utf-8">
            <meta name="viewport" content="width=device-width, initial-scale=1">
            <style>${styles.join('\n')}</style></head><body>
            <div style="height:1800px"></div>
            <button id="exit" onclick="PairTerms.withdraw(1,true)">Exit QA</button>
            <button id="cancel" onclick="PairTerms.cancel(1,true)">Cancel QA</button>
            <button id="terms" onclick="PairTerms.reviewCurrent(1)">Terms QA</button>
            <button id="replace" data-replace-partner data-tournament-id="1">Replace QA</button>
            <script>${messages}\n${translate}\n${script}</script></body></html>`,
        });
      });
      await page.goto('http://pair-terms.test/');
      const dialog = page.locator('dialog[open]');
      await page.locator('#exit').scrollIntoViewIfNeeded();
      await expect.poll(() => page.evaluate(() => scrollY)).toBeGreaterThan(0);
      await page.locator('#exit').focus();
      await page.keyboard.press('Enter');
      await centered(dialog);
      await dialog.locator('button[value="back"]').click();
      await expect(dialog).toHaveCount(0);
      expect(mutations).toEqual([]);
      await expect(page.locator('#exit')).toBeFocused();
      await page.locator('#exit').click();
      await dialog.locator('button[value="confirm"]').click();
      await expect(dialog.locator('button[value="confirm"]')).toHaveCount(1);
      await expect.poll(() => mutations.length).toBe(1);
      await expect(dialog.locator('button[value="back"]')).toHaveCount(0);
      await centered(dialog);
      await dialog.locator('button[value="confirm"]').click();
      expect(mutations).toEqual(['/players/tournaments/1/cancel-double?option=self']);
      await page.locator('#cancel').click();
      await centered(dialog);
      await page.keyboard.press('Escape');
      await expect(dialog).toHaveCount(0);
      expect(mutations).toHaveLength(1);
      await page.locator('#terms').click();
      await centered(dialog);
      await dialog.locator('button[value="confirm"]').click();
      await page.locator('#replace').click();
      await centered(dialog);
      await dialog.locator('button[type="button"]:visible').click();
      await expect(dialog).toHaveCount(0);
      terms.eventName = Array(60).fill('Длинные условия / Condiciones / Terms').join(' ');
      await page.locator('#terms').click();
      await centered(dialog);
      expect(await dialog.evaluate((element) => element.scrollHeight > element.clientHeight)).toBe(
        true,
      );
      await dialog.locator('button[value="confirm"]').click();
      await expect(dialog).toHaveCount(0);
      expect(errors).toEqual([]);
      expect(mutations).toHaveLength(1);
    });
  }
}
