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

async function mount() {
  const calls: string[] = [];
  const translations = Object.fromEntries(
    read('i18n/messages_ru.properties')
      .split('\n')
      .filter((line) => line.startsWith('prize.ui.'))
      .map((line) => [line.slice(9, line.indexOf('=')), line.slice(line.indexOf('=') + 1)]),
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
    if (path.endsWith('/register')) return Response.json({ entries: [], history: [] });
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
  await waitFor(() => expect(ui.getByText('Нет ваучеров для выдачи')).toBeVisible());
  return { calls, ui, panel };
}

test('Открытие не выдаёт призы. Номинал сохраняется при смене вида награды', async () => {
  const { ui, panel, calls } = await mount();
  expect(panel.querySelector('script')).toBeNull();
  expect(panel.textContent).toContain('Mario <script>');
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
