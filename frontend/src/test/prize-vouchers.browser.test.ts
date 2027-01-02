import { existsSync, readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { expect, test } from 'vitest';

// В штатном Ubuntu CI установлен Chrome. Тесту не нужны сервер, секреты или выход в сеть.
const chrome = process.env.PARTICIPATION_CHROME ?? '/usr/bin/google-chrome';
const resource = (path: string) =>
  readFileSync(resolve('../padel-web/src/main/resources', path), 'utf8');

test.skipIf(!existsSync(chrome) && !(process.env.CI && process.platform === 'linux'))(
  'Панель наград работает на телефоне и компьютере без переполнения и случайной отправки',
  async () => {
    const { chromium } = await import('@playwright/test');
    const browser = await chromium.launch({ executablePath: chrome });
    try {
      for (const [width, lang] of [
        [390, 'es'],
        [1440, 'ru'],
      ] as const) {
        const page = await browser.newPage({
          viewport: { width, height: 844 },
          locale: lang,
          hasTouch: width < 500,
          isMobile: width < 500,
        });
        page.setDefaultTimeout(5000);
        const labels = Object.fromEntries(
          resource('i18n/messages_' + lang + '.properties')
            .split('\n')
            .filter((line) => line.startsWith('prize.ui.'))
            .map((line) => [line.slice(9, line.indexOf('=')), line.slice(line.indexOf('=') + 1)]),
        );
        const markup = resource('templates/fragments/prize-vouchers.html').replace(
          '<body>',
          '<head><meta name="viewport" content="width=device-width, initial-scale=1"></head><body>',
        );
        const winners = ['Juan Martín', 'Eva', 'Luz', 'Pedro'].map((name, i) => ({
          name,
          slot: 's' + i,
          playerId: i + 1,
          language: lang,
          place: i < 2 ? 1 : 2,
        }));
        const podium = {
          name: 'Par Americano C7',
          club: 'Club',
          date: '2027-01-10',
          revision: 12,
          winners,
        };
        const snapshot = { podium, issued: '2027-01-10', expires: '2027-04-10' };
        const entries = winners.map((winner, i) => ({
          document: {
            code: 'v' + i,
            instructions:
              'Sixty / HWS Hollywood Store\nhttps://listado.mercadolibre.com.ar/tienda/hws-hollywood-store/#global_position=1\nBonpland 2436 · 9:00 a 17:00',
            snapshot,
            line: { winner, amount: i < 2 ? 125000 : 75000, language: lang },
          },
          revision: 1,
          used: false,
          revoked: false,
        }));
        const requests: string[] = [];
        await page.route('**/*', async (route) => {
          const req = route.request();
          if (!req.url().startsWith('https://vouchers.test/')) return route.abort();
          const path = new URL(req.url()).pathname;
          if (req.method() !== 'GET') {
            requests.push(path);
            return route.abort();
          }
          if (path === '/') return route.fulfill({ contentType: 'text/html', body: markup });
          if (path.endsWith('/png'))
            return route.fulfill({
              contentType: 'image/svg+xml',
              body: '<svg xmlns="http://www.w3.org/2000/svg" width="720" height="460"/>',
            });
          if (path.endsWith('/register')) return route.fulfill({ json: { entries, history: [] } });
          if (path.endsWith('/deliveries'))
            return route.fulfill({
              json: {
                history: [],
                options: entries.map((e) => ({
                  code: e.document.code,
                  telegram: true,
                  whatsapp: true,
                })),
                botEnabled: true,
              },
            });
          return route.fulfill({
            json: { podium, today: snapshot.issued, expires: snapshot.expires, enabled: true },
          });
        });
        await page.goto('https://vouchers.test/');
        await page.evaluate(
          ({ lang, labels }) => {
            document.documentElement.lang = lang;
            document.getElementById('pv')!.dataset.url = '/admin/tournaments/9/vouchers';
            document.getElementById('pv-open')!.textContent = labels.title;
            document.querySelectorAll<HTMLElement>('[data-key]').forEach((el) => {
              el.textContent = labels[el.dataset.key!]!;
            });
          },
          { lang, labels },
        );
        await page.addStyleTag({ content: resource('static/css/prize-vouchers.css') });
        await page.addScriptTag({ content: resource('static/js/prize-vouchers.js') });
        await page.locator('#pv-open').click();
        await page.locator('[data-pick="s3"]').click();
        await page.locator('[data-action="dni"]').click();
        const text = await page.locator('[data-message]').inputValue();
        expect(text).toContain('Bonpland 2436');
        expect(text).toContain('DNI');
        await page.locator('[data-action="telegram"]').click();
        await page.locator('[data-action="send"]').waitFor();
        expect(await page.locator('[data-detail] h3').first().textContent()).toBe('Pedro');
        expect(
          await page.locator('#pv').evaluate((el) => el.scrollWidth - el.clientWidth),
        ).toBeLessThanOrEqual(1);
        expect(
          await page
            .locator('#pv .grid')
            .evaluate((el) => getComputedStyle(el).gridTemplateColumns.split(' ').length),
        ).toBe(width < 500 ? 1 : 2);
        await page.locator('[data-action="cancel"]').click();
        expect(requests).toEqual([]);
        await page.close();
      }
    } finally {
      await browser.close();
    }
  },
  30000,
);
