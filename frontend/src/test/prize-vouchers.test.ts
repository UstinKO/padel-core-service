import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { fireEvent, waitFor, within } from '@testing-library/react';
import { afterEach, expect, test, vi } from 'vitest';

const read = (file: string) =>
  readFileSync(resolve('../padel-web/src/main/resources', file), 'utf8');
const js = read('static/js/prize-vouchers.js');
const fragment = read('templates/fragments/prize-vouchers.html');
const podium = {
  name: 'Torneo',
  club: 'Club',
  date: '2027-01-10',
  revision: 12,
  winners: [
    { name: 'Mario <script>', slot: 'p1', playerId: 1, language: 'es', place: 1 },
    { name: 'Alex', slot: 'p2', playerId: 2, language: 'ru', place: 2 },
  ],
};

afterEach(() => {
  vi.unstubAllGlobals();
  document.body.replaceChildren();
});

async function mount(issued = false, revoked = false) {
  const bodies: Record<string, unknown>[] = [];
  const line = { winner: podium.winners[0], language: 'es', amount: 125000 };
  const snapshot = {
    podium,
    issued: '2027-01-10',
    expires: '2027-04-10',
    lines: [line],
    total: 125000,
  };
  const doc = { code: 'code-1', snapshot, line };
  const entries = [{ document: doc, revision: 1, used: false, revoked }];
  const history = [{ code: 'code-1', action: 'ISSUE', date: '2027-01-10', actor: 1, reason: '' }];
  const attempts: Record<string, unknown>[] = [];
  const report = {
    options: [{ code: 'code-1', telegram: true, whatsapp: true }],
    history: attempts,
    botEnabled: true,
    remindersEnabled: false,
  };
  const calls: string[] = [];
  const translations = Object.fromEntries(
    read('i18n/messages_ru.properties')
      .split('\n')
      .filter((line) => line.startsWith('prize.ui.') || line.startsWith('account.'))
      .map((line) => [
        line.slice(line.startsWith('prize.ui.') ? 9 : 8, line.indexOf('=')),
        line.slice(line.indexOf('=') + 1),
      ]),
  );
  document.body.innerHTML = fragment;
  const panel = document.querySelector('dialog')!;
  panel.dataset.url = '/admin/tournaments/9/vouchers';
  panel.showModal = () => {
    panel.open = true;
  };
  panel.querySelectorAll<HTMLElement>('[data-key]').forEach((element) => {
    element.textContent = translations[element.dataset.key!]!;
  });
  vi.stubGlobal('fetch', async (path: string, init: RequestInit) => {
    calls.push(path);
    if (path.endsWith('/register'))
      return Response.json(issued ? { entries, history } : { entries: [], history: [] });
    if (path.endsWith('/deliveries')) return Response.json(report);
    if (path.endsWith('/telegram') || path.endsWith('/whatsapp')) {
      const chat = path.endsWith('/whatsapp');
      bodies.push(JSON.parse(String(init.body)));
      attempts.unshift({
        code: doc.code,
        started: '2027-01-11T20:00:00Z',
        purpose: chat ? 'WHATSAPP' : 'DOCUMENT',
        channel: chat ? 'WHATSAPP' : 'TELEGRAM',
        state: chat ? 'PREPARED' : 'SENT',
      });
      return Response.json(chat ? { phone: '5491100000000' } : report);
    }
    if (path.endsWith('/replacement')) {
      bodies.push(JSON.parse(String(init.body)));
      return Response.json({
        entries: [
          ...entries,
          {
            ...entries[0],
            revoked: false,
            document: { ...doc, code: 'new-code', replaces: 'code-1' },
          },
        ],
        history,
      });
    }
    if (path.endsWith('/issue')) return Response.json({ code: 'STALE' }, { status: 409 });
    if (path.endsWith('/preview')) {
      const { first, expires } = JSON.parse(String(init.body));
      const lines =
        first.kind === 'VOUCHER'
          ? [{ winner: podium.winners[0], language: 'es', amount: Number(first.amount) }]
          : [];
      return Response.json({
        images: ['AA=='],
        version: 'v1',
        preview: { podium, issued: '2027-01-10', expires, lines, total: lines[0]?.amount ?? 0 },
      });
    }
    return Response.json({ podium, today: '2027-01-10', expires: '2027-04-10', enabled: true });
  });
  new Function(js)();
  document.getElementById('pv-open')!.click();
  const ui = within(panel.querySelector<HTMLElement>('[data-content]')!);
  if (issued && !revoked) await ui.findByRole('img');
  else if (issued) await ui.findByRole('button', { name: 'Заменить один ваучер' });
  else await waitFor(() => expect(ui.getByText('Нет ваучеров для выдачи')).toBeVisible());
  return { calls, ui, panel, bodies };
}

test('Открытие не выдаёт призы. Номинал сохраняется при смене вида награды', async () => {
  const { ui, panel, calls } = await mount();
  expect(panel.querySelector('script')).toBeNull();
  expect(panel.querySelector('[data-content]')?.textContent).toContain('Mario <script>');
  const prize = ui.getByLabelText('1-е место');
  fireEvent.change(prize, { target: { value: 'VOUCHER' } });
  fireEvent.input(ui.getByLabelText('Сумма, ARS'), { target: { value: '125000' } });
  await ui.findByRole('img');
  fireEvent.change(ui.getByLabelText('1-е место'), { target: { value: 'CASH' } });
  await waitFor(() => expect(ui.getByText('Нет ваучеров для выдачи')).toBeVisible());
  expect(ui.getByLabelText('Сумма, ARS')).toHaveValue('125000');
  expect(ui.getByRole('button', { name: 'Проверить комплект' })).toBeDisabled();
  expect(calls.every((url) => !url.endsWith('/issue'))).toBe(true);
});

test('Перед выдачей нужно подтверждение. Конфликт требует нового просмотра', async () => {
  const { ui, calls } = await mount();
  fireEvent.change(ui.getByLabelText('1-е место'), { target: { value: 'VOUCHER' } });
  fireEvent.input(ui.getByLabelText('Сумма, ARS'), { target: { value: '45000' } });
  await ui.findByRole('img');
  ui.getByRole('button', { name: 'Проверить комплект' }).click();
  expect(calls.some((url) => url.endsWith('/issue'))).toBe(false);
  const submit = ui.getByRole('button', { name: 'Подтвердить выдачу' });
  submit.click();
  submit.click();
  await waitFor(() => expect(ui.getByRole('button', { name: 'Обновить' })).toBeEnabled());
  expect(calls.filter((url) => url.endsWith('/issue'))).toHaveLength(1);
});

test('Подтверждение отправляет только выбранный PNG с отредактированным текстом', async () => {
  const { ui, panel, bodies } = await mount(true);
  fireEvent.input(ui.getByRole('textbox'), { target: { value: '¡Felicitaciones!' } });
  ui.getByRole('button', { name: 'Отправить в Telegram' }).click();
  expect(bodies).toHaveLength(0);
  const send = ui.getByRole('button', { name: 'Отправить PNG и поздравление' });
  send.click();
  send.click();
  await waitFor(() =>
    expect(panel.querySelector('[data-content]')?.textContent).toContain('Telegram · Отправлено'),
  );
  expect(bodies).toHaveLength(1);
  expect(bodies[0]).toEqual({
    request: expect.any(String),
    text: '¡Felicitaciones!',
    attempts: 0,
    confirmed: true,
    revision: 1,
  });
  expect(ui.queryByRole('button', { name: 'Отправить в Telegram' })).toBeNull();
});

test('WhatsApp готовит ручной переход и исключает ложный статус доставки', async () => {
  const { panel, ui, calls } = await mount(true);
  fireEvent.input(ui.getByRole('textbox'), { target: { value: 'Hola & suerte' } });
  ui.getByRole('button', { name: 'Подготовить WhatsApp' }).click();
  const link = await ui.findByRole('link', { name: 'Открыть WhatsApp' });
  expect(link).toHaveAttribute('href', 'https://wa.me/5491100000000?text=Hola%20%26%20suerte');
  expect(panel.querySelector('[data-content]')?.textContent).toContain('Доставка не подтверждена');
  expect(panel.querySelector('[data-content]')?.textContent).not.toContain('Отправлено');
  fireEvent.input(ui.getByRole('textbox'), { target: { value: 'Cambio' } });
  expect(ui.queryByRole('link', { name: 'Открыть WhatsApp' })).toBeNull();
  expect(calls.every((url) => url.startsWith('/admin/tournaments/9/vouchers'))).toBe(true);
});

test('Аннулированный номер заменяется отдельно после предпросмотра', async () => {
  const { ui, calls, bodies, panel } = await mount(true, true);
  ui.getByRole('button', { name: 'Заменить один ваучер' }).click();
  await ui.findByRole('img');
  expect(calls.at(-1)).toMatch(/code-1\/replacement\/preview$/);
  expect(ui.getByLabelText('Сумма, ARS')).toHaveValue('125000');
  ui.getByRole('button', { name: 'Проверить замену' }).click();
  expect(bodies).toHaveLength(0);
  ui.getByRole('button', { name: 'Подтвердить замену' }).click();
  await waitFor(() =>
    expect(panel.querySelector('[data-content]')?.textContent).toContain('new-code'),
  );
  expect(calls.filter((path) => path.endsWith('code-1/replacement'))).toHaveLength(1);
  expect(calls.some((path) => path.endsWith('/issue'))).toBe(false);
  expect(bodies[0]).toMatchObject({ replace: true, version: 'v1' });
  expect(ui.queryByRole('button', { name: 'Заменить один ваучер' })).toBeNull();
});

test('При потере сессии панель убирает документы и не повторяет отправку', async () => {
  const { ui, panel } = await mount(true);
  const request = vi.fn(async () =>
    Response.json(
      { code: 'SESSION_REQUIRED' },
      { status: 401, headers: { 'Content-Type': 'application/problem+json' } },
    ),
  );
  vi.stubGlobal('fetch', request);
  ui.getByRole('button', { name: 'Отправить в Telegram' }).click();
  ui.getByRole('button', { name: 'Отправить PNG и поздравление' }).click();
  await ui.findByText('Войдите, чтобы продолжить.');
  expect(request).toHaveBeenCalledTimes(1);
  expect(ui.queryByRole('img')).toBeNull();
  expect(panel.querySelector('[data-content]')?.textContent).not.toContain('Mario');
});
