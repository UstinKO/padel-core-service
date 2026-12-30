import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { fireEvent, waitFor, within } from '@testing-library/react';
import { afterEach, beforeEach, expect, test, vi } from 'vitest';

const code = readFileSync(
  resolve('../padel-web/src/main/resources/static/js/solo-roster.js'),
  'utf8',
);
const sideCode = readFileSync(
  resolve('../padel-web/src/main/resources/static/js/playing-side.js'),
  'utf8',
);
const fragment = readFileSync(
  resolve('../padel-web/src/main/resources/templates/fragments/solo-roster.html'),
  'utf8',
);
const bindings = [...fragment.matchAll(/^\s*(\w+): \/\*\[\[#\{([\w.]+)\}/gm)];
let messages: Record<string, string>;
const a = {
  registrationId: 1,
  playerId: 101,
  name: 'Ana <script>',
  level: 'C7',
  playingSide: 'RIGHT',
  status: 'SOLO_SEARCH',
  reserve: true,
  attended: true,
  payments: [{ amount: 100, currency: 'ARS', status: 'PAID', method: 'CASH' }],
};
const b = {
  ...a,
  registrationId: 2,
  playerId: 102,
  name: 'Bea',
  attended: false,
  payments: [{ amount: 20, currency: 'USD', status: 'PAID', method: 'BANK_TRANSFER' }],
};
let calls: { path: string; body: Record<string, unknown> | undefined }[];
const registered = {
  ...a,
  name: 'Tom',
  registrationId: 3,
  playerId: 103,
  status: 'CONFIRMED',
};
const partner = { ...registered, name: 'Luis', registrationId: 4, playerId: 104 };
let failWrite: boolean;
let blockWrite: boolean;
let failPreview: boolean;
function response(value: unknown) {
  return {
    ok: true,
    redirected: false,
    headers: new Headers({ 'content-type': 'application/json' }),
    json: async () => value,
  };
}
beforeEach(async () => {
  calls = [];
  failWrite = false;
  blockWrite = false;
  failPreview = false;
  document.body.innerHTML =
    fragment.replace(/<script[\s\S]*?<\/script>/g, '') +
    `<form id="paymentForm"><table class="payments-table">
      <thead><tr><th>Player</th><th>Notes</th><th class="pair-roster-cell" hidden>Actions</th></tr></thead>
      <tbody>${[4, 3, 1, 2].map((id) => `<tr data-registration-id="${id}"><td><div class="player-info-line"></div></td><td>Notes</td></tr>`).join('')}</tbody>
    </table><input name="amount"><button type="submit">Save</button></form>`;
  document.getElementById('solo-roster')!.dataset.eventId = '99';
  messages = Object.fromEntries(bindings.map(([, key]) => [key, key]));
  Object.assign(window, { soloRosterMessages: messages });
  Object.assign(window, {
    playingSideMessages: {
      LEFT: 'Слева',
      RIGHT: 'Справа',
      EITHER: 'Обе стороны',
      missing: 'Сторона не указана',
    },
  });
  new Function(sideCode)();
  HTMLDialogElement.prototype.showModal = function () {
    this.open = true;
  };
  HTMLDialogElement.prototype.close = function () {
    this.open = false;
  };
  vi.stubGlobal(
    'fetch',
    vi.fn(async (path: string, options: RequestInit) => {
      const body = options.body
        ? (JSON.parse(String(options.body)) as Record<string, unknown>)
        : undefined;
      calls.push({ path, body });
      if (path.endsWith('/preview') && failPreview) throw new Error('Please check the phone');
      if (path.endsWith('/preview') && [3, 4].includes(Number(body?.registrationId))) {
        const people = body?.registrationId === 3 ? [registered, partner] : [partner, registered];
        return response({
          state: 'current-version',
          participants: body?.action === 'REPLACE' ? [...people, b] : people,
          resultingStatus: 'CONFIRMED',
          impact: {
            position: 1,
            usesSingle: body?.action === 'REPLACE',
            splitTerms:
              body?.action === 'SPLIT'
                ? {
                    freeUntil: '2027-01-10T10:00:00-03:00',
                    currency: 'ARS',
                    lateObligation: 500,
                    keptPaid: body.registrationId === 3 ? 100 : 0,
                    reservePaid: body.registrationId === 3 ? 0 : 100,
                  }
                : null,
            releasesPlace: body?.action === 'CANCEL_PAIR',
            settlement:
              body?.action === 'CANCEL_PAIR'
                ? {
                    freeUntil: '2026-12-29T10:00:00-03:00',
                    currency: 'ARS',
                    obligation: 1000,
                    alreadyPaid: 1100,
                    remainingDue: 0,
                    refundable: 100,
                  }
                : null,
          },
        });
      }
      if (path.endsWith('/preview'))
        return response({
          state: 'checked',
          participants: [a, b],
          resultingStatus: 'WAITLIST',
          levelOverrideRequired: false,
        });
      if (body) {
        if (blockWrite) await new Promise(() => {});
        if (failWrite) throw new Error('Connection lost');
        return response({ status: 'WAITLIST' });
      }
      if (path.includes('/search?'))
        return response([{ ...b, single: true, name: 'Bea <img onerror=alert(1)>' }]);
      return response({
        singles: [a, b],
        cancelled: [],
        history: [],
        pairs: [{ firstId: 3, secondId: 4, firstName: 'Tom', secondName: 'Luis', started: false }],
        departures: [
          {
            playerId: 105,
            name: 'Eva <img>',
            at: '2026-12-29T18:35:00',
            partner: 'Luis',
            reason: 'NO_SHOW',
            actor: 'OWNER',
            actorId: 6,
            payments: b.payments,
          },
        ],
      });
    }),
  );
  new Function(code)();
  await waitFor(() => expect(document.querySelectorAll('#solo-list article')).toHaveLength(2));
});
afterEach(() => {
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
});
async function reviewPair() {
  fireEvent.click(
    within(document.querySelector('#solo-list article')!).getByRole('button', {
      name: 'merge',
    }),
  );
  fireEvent.change(document.getElementById('solo-single')!, { target: { value: '2' } });
  fireEvent.submit(document.getElementById('solo-form')!);
  await waitFor(() =>
    expect(document.getElementById('solo-preview')).not.toHaveAttribute('hidden'),
  );
}
test('preview shows both currencies and individual attendance without interpreting names as markup', async () => {
  expect(document.querySelector('#solo-list h3')).toHaveTextContent('Ana <script>');
  expect(document.querySelector('#solo-list script')).toBeNull();
  await reviewPair();
  expect(document.getElementById('solo-preview-people')).toHaveTextContent('100 · ARS');
  expect(document.getElementById('solo-preview-people')).toHaveTextContent('20 · USD');
  expect(document.getElementById('solo-preview-people')).toHaveTextContent('present');
  expect(document.getElementById('solo-preview-people')).toHaveTextContent('absent');
  expect(calls.at(-1)?.body).toMatchObject({
    action: 'PAIR',
    registrationId: 1,
    partnerRegistrationId: 2,
  });
});
test('unsaved payment changes prevent losing the form when opening a roster action', () => {
  fireEvent.input(document.querySelector('#paymentForm input')!, { target: { value: '500' } });
  fireEvent.click(document.querySelector('[data-roster-action=ADD]')!);
  expect(document.getElementById('solo-dialog')).not.toHaveAttribute('open');
  expect(document.getElementById('solo-notice')).toHaveTextContent('unsaved');
  expect(document.querySelector<HTMLInputElement>('#paymentForm input')!.value).toBe('500');
});
test('double click sends one mutation and keeps the preview while it is pending', async () => {
  await reviewPair();
  blockWrite = true;
  fireEvent.click(document.getElementById('solo-confirm')!);
  fireEvent.click(document.getElementById('solo-confirm')!);
  await waitFor(() =>
    expect(calls.filter((call) => call.body && !call.path.endsWith('/preview'))).toHaveLength(1),
  );
  expect(document.getElementById('solo-confirm')).toBeDisabled();
});
test('retry after a lost response sends the identical request ID and payload', async () => {
  await reviewPair();
  failWrite = true;
  fireEvent.click(document.getElementById('solo-confirm')!);
  await waitFor(() =>
    expect(document.getElementById('solo-error')).toHaveTextContent('Connection lost'),
  );
  fireEvent.click(document.getElementById('solo-confirm')!);
  await waitFor(() =>
    expect(calls.filter((call) => call.body && !call.path.endsWith('/preview'))).toHaveLength(2),
  );
  const writes = calls.filter((call) => call.body && !call.path.endsWith('/preview'));
  expect(writes[1].body).toEqual(writes[0].body);
  expect(document.getElementById('solo-dialog')).toHaveAttribute('open');
});

test('a preview error preserves guest fields and does not submit a mutation', async () => {
  fireEvent.click(document.querySelector('[data-roster-action=ADD]')!);
  fireEvent.change(document.getElementById('solo-mode')!, { target: { value: 'guest' } });
  fireEvent.input(document.getElementById('solo-first')!, { target: { value: 'Nora' } });
  fireEvent.input(document.getElementById('solo-last')!, { target: { value: 'Guest' } });
  fireEvent.input(document.getElementById('solo-phone')!, { target: { value: 'bad number' } });
  failPreview = true;
  fireEvent.submit(document.getElementById('solo-form')!);
  await waitFor(() =>
    expect(document.getElementById('solo-error')).toHaveTextContent('Please check the phone'),
  );
  expect(document.querySelector<HTMLInputElement>('#solo-first')!.value).toBe('Nora');
  expect(document.querySelector<HTMLInputElement>('#solo-phone')!.value).toBe('bad number');
  expect(calls.filter((call) => call.body && !call.path.endsWith('/preview'))).toHaveLength(0);
});

test('the source and single candidate retain their level and side before preview', async () => {
  fireEvent.click(
    within(document.querySelector('#solo-list article')!).getByRole('button', {
      name: 'merge',
    }),
  );
  expect(document.getElementById('solo-source')).toHaveTextContent('Ana <script> · C7 · Справа');
  const candidate = document.querySelector<HTMLOptionElement>('#solo-single option[value="2"]')!;
  expect(candidate).toHaveTextContent('Bea · C7 · Справа · looking');
  fireEvent.change(document.getElementById('solo-single')!, { target: { value: '2' } });
  expect(document.getElementById('solo-single-selected')).toHaveTextContent('Bea · C7 · Справа');
  await reviewPair();
  expect(document.querySelectorAll('#solo-preview-people article')).toHaveLength(2);
  expect(document.getElementById('solo-level-warning')).toHaveAttribute('hidden');
  expect(document.getElementById('solo-preview-people')).toHaveTextContent('100 · ARS');
  expect(document.getElementById('solo-preview-people')).toHaveTextContent('20 · USD');
  expect(calls.at(-1)?.body).toMatchObject({
    action: 'PAIR',
    partnerRegistrationId: 2,
    player: null,
  });
});

test.each([
  ['ru', { LEFT: 'Слева', RIGHT: 'Справа', EITHER: 'Обе стороны', missing: 'Сторона не указана' }],
  [
    'es',
    { LEFT: 'Izquierda', RIGHT: 'Derecha', EITHER: 'Ambos lados', missing: 'Lado sin indicar' },
  ],
  ['en', { LEFT: 'Left', RIGHT: 'Right', EITHER: 'Either side', missing: 'Side not specified' }],
])('search and selected profile use the shared side formatter in %s', async (_, labels) => {
  Object.assign(window, { playingSideMessages: labels });
  new Function(sideCode)();
  fireEvent.click(document.querySelector('#solo-list article button')!);
  fireEvent.input(document.getElementById('solo-search')!, { target: { value: 'Bea' } });
  await waitFor(() =>
    expect(document.getElementById('solo-search-results')).toHaveTextContent(
      `C7 · ${labels.RIGHT}`,
    ),
  );
  expect(document.querySelector('#solo-search-results img')).toBeNull();
  fireEvent.click(document.querySelector('#solo-search-results button')!);
  expect(document.getElementById('solo-selected')).toHaveTextContent(
    `Bea <img onerror=alert(1)> · C7 · ${labels.RIGHT}`,
  );
  fireEvent.submit(document.getElementById('solo-form')!);
  await waitFor(() =>
    expect(document.getElementById('solo-preview')).not.toHaveAttribute('hidden'),
  );
  expect(calls.at(-1)?.body?.player).toEqual({ id: 102 });
});

test.each([
  ['LEFT', 'Слева'],
  ['RIGHT', 'Справа'],
  ['EITHER', 'Обе стороны'],
  [null, 'Сторона не указана'],
])('a candidate with side %s preserves its own preference label', async (side, label) => {
  const original = b.playingSide;
  Object.assign(b, { playingSide: side });
  try {
    fireEvent.click(
      within(document.querySelector('#solo-list article')!).getByRole('button', {
        name: 'merge',
      }),
    );
    expect(document.querySelector('#solo-single option[value="2"]')).toHaveTextContent(
      `C7 · ${label}`,
    );
    if (side === null)
      expect(document.querySelector('#solo-single option[value="2"]')).not.toHaveTextContent(
        'Обе стороны',
      );
  } finally {
    Object.assign(b, { playingSide: original });
  }
});

test('one action spans both rows on the right in payment order, independently of player ID', () => {
  const table = document.querySelector<HTMLTableElement>('.payments-table')!;
  const [first, second, solo] = table.tBodies[0].rows;
  const control = within(table).getByRole('button', { name: 'manage · Tom / Luis' });
  expect(table.querySelector('th.pair-roster-cell')).toBeVisible();
  expect(first.lastElementChild).toHaveAttribute('rowspan', '2');
  expect(first.lastElementChild).toContainElement(control);
  expect(second.lastElementChild).not.toBeVisible();
  expect(solo.lastElementChild).toBeEmptyDOMElement();
  expect(table.querySelector('.player-info-line button')).toBeNull();
  expect(control).toHaveAttribute('type', 'button');
  expect(table.querySelectorAll('.pair-roster-link')).toHaveLength(1);
});

test('unrelated rows between partners are never covered by a shared action', () => {
  const form = document.getElementById('paymentForm')!;
  const [first, second, solo] = form.querySelectorAll('tbody tr');
  second.before(solo);
  fireEvent(form, new Event('payment-rows-filtered'));
  expect(first.lastElementChild).toHaveAttribute('rowspan', '1');
  expect(second.lastElementChild).toBeVisible();
  expect(solo.lastElementChild).toBeEmptyDOMElement();
  expect(form.querySelectorAll('.pair-roster-link')).toHaveLength(1);
});

test('filtering receipts keeps the same action beside the visible partner without touching payments', () => {
  const form = document.getElementById('paymentForm') as HTMLFormElement;
  const [first, second] = form.querySelectorAll('tbody tr');
  const control = form.querySelector<HTMLButtonElement>('.pair-roster-link')!;
  const original = [...new FormData(form)];
  for (const row of [first, second]) {
    row.classList.add('receipt-filtered-out');
    fireEvent(form, new Event('payment-rows-filtered'));
    expect(first.lastElementChild).toHaveAttribute('rowspan', '1');
    expect((row === first ? second : first).lastElementChild).toContainElement(control);
    expect(second.lastElementChild).toBeVisible();
    row.classList.remove('receipt-filtered-out');
    fireEvent(form, new Event('payment-rows-filtered'));
    expect(first.lastElementChild).toHaveAttribute('rowspan', '2');
    expect(first.lastElementChild).toContainElement(control);
    expect(form.querySelectorAll('.pair-roster-link')).toHaveLength(1);
  }
  expect([...new FormData(form)]).toEqual(original);
  fireEvent.click(control);
  expect(document.getElementById('solo-dialog')).toHaveAttribute('open');
});

function startChange(action: string) {
  fireEvent.click(document.querySelector('.pair-roster-link')!);
  fireEvent.change(document.getElementById('solo-action')!, { target: { value: action } });
}
async function checkChange() {
  fireEvent.submit(document.getElementById('solo-form')!);
  await waitFor(() =>
    expect(document.getElementById('solo-preview')).not.toHaveAttribute('hidden'),
  );
}

test('invalid guest names cannot block another replacement mode or splitting a pair', () => {
  startChange('REPLACE');
  const mode = document.getElementById('solo-mode')!;
  const first = document.querySelector<HTMLInputElement>('#solo-first')!;
  const form = document.querySelector<HTMLFormElement>('#solo-form')!;
  expect(first).toHaveAttribute('data-player-name', 'nombre');
  expect(document.getElementById('solo-last')).toHaveAttribute('data-player-name', 'apellido');
  fireEvent.change(mode, { target: { value: 'guest' } });
  first.setCustomValidity('Invalid name');
  expect(form.checkValidity()).toBe(false);
  fireEvent.change(mode, { target: { value: 'single' } });
  expect(form.checkValidity()).toBe(true);
  fireEvent.change(mode, { target: { value: 'guest' } });
  expect(form.checkValidity()).toBe(false);
  fireEvent.change(document.getElementById('solo-action')!, { target: { value: 'SPLIT' } });
  expect(form.checkValidity()).toBe(true);
});

test('the person selected for a split keeps the place and the second stays active', async () => {
  startChange('SPLIT');
  fireEvent.submit(document.getElementById('solo-form')!);
  await waitFor(() => expect(document.getElementById('solo-error')).toHaveTextContent('choose'));
  expect(calls.filter((call) => call.body)).toHaveLength(0);
  fireEvent.change(document.getElementById('solo-member')!, { target: { value: 'second' } });
  await checkChange();
  expect(calls.at(-1)?.body).toMatchObject({
    action: 'SPLIT',
    registrationId: 4,
    partnerRegistrationId: 3,
  });
  expect(document.getElementById('solo-result')).toHaveTextContent('Luis · main #1 · needsPartner');
  expect(document.getElementById('solo-result')).toHaveTextContent('Tom · reserve');
  expect(document.getElementById('solo-impact')).toHaveTextContent('splitNote');
});

test('a replacement uses a single profile without overwriting the two original registration IDs', async () => {
  startChange('REPLACE');
  fireEvent.change(document.getElementById('solo-member')!, { target: { value: 'first' } });
  fireEvent.change(document.getElementById('solo-mode')!, { target: { value: 'single' } });
  fireEvent.change(document.getElementById('solo-single')!, { target: { value: '2' } });
  await checkChange();
  expect(calls.at(-1)?.body).toMatchObject({
    action: 'REPLACE',
    registrationId: 3,
    partnerRegistrationId: 4,
    player: { id: 102 },
  });
  expect(document.getElementById('solo-result')).toHaveTextContent('Luis / Bea');
  expect(document.getElementById('solo-impact')).toHaveTextContent('reuse');
  expect(document.getElementById('solo-preview-people')).toHaveTextContent('20 · USD');
});

test('withdrawal by request keeps the partner and is distinct from cancelling the pair', async () => {
  startChange('WITHDRAW');
  fireEvent.change(document.getElementById('solo-member')!, { target: { value: 'second' } });
  await checkChange();
  expect(calls.at(-1)?.body).toMatchObject({
    action: 'REPORTED_EXIT',
    registrationId: 4,
    partnerRegistrationId: 3,
  });
  expect(document.getElementById('solo-result')).toHaveTextContent('Tom · main #1');
  expect(document.getElementById('solo-impact')).not.toHaveTextContent('release');
});

test('the financial preview is visible before sending the versioned full cancellation', async () => {
  startChange('CANCEL_PAIR');
  fireEvent.change(document.getElementById('solo-reason')!, { target: { value: 'owner' } });
  await checkChange();
  expect(document.getElementById('solo-impact')).toHaveTextContent('refund · 100 · ARS');
  expect(document.getElementById('solo-impact')).toHaveTextContent('release');
  expect(calls.filter((call) => call.body)).toHaveLength(1);
  blockWrite = true;
  fireEvent.click(document.getElementById('solo-confirm')!);
  fireEvent.click(document.getElementById('solo-confirm')!);
  expect(calls.at(-1)?.body).toMatchObject({
    action: 'CANCEL_PAIR',
    expectedState: 'current-version',
  });
  expect(calls.filter((call) => call.body)).toHaveLength(2);
});

test('recorded no-show uses a separate history block and renders profile names as text', () => {
  expect(document.getElementById('solo-departures')).not.toHaveAttribute('open');
  expect(document.getElementById('solo-records')).toHaveTextContent('NO_SHOW');
  expect(document.getElementById('solo-records')).toHaveTextContent('20 · USD');
  expect(document.querySelector('#solo-records img')).toBeNull();
  expect(document.querySelector('#solo-records a')).toHaveAttribute('href', '/admin/players/105');
});

test('club time stays local in the history even when the browser is in a different zone', () => {
  const label = new Date('2026-12-29T18:35:00Z').toLocaleString(
    document.documentElement.lang || 'es',
    { dateStyle: 'short', timeStyle: 'short', timeZone: 'UTC' },
  );
  expect(document.getElementById('solo-records')).toHaveTextContent(label);
});

test.each([
  ['es', 'Falta compañero'],
  ['ru', 'Нужен партнёр'],
  ['en', 'Needs a partner'],
])('the %s withdrawal preview uses real translated partner labels', async (locale, expected) => {
  const dictionary = readFileSync(
    resolve(`../padel-web/src/main/resources/i18n/messages_${locale}.properties`),
    'utf8',
  );
  const translations = new Map(
    [...dictionary.matchAll(/^([\w.]+)=(.+)$/gm)].map(([, key, value]) => [key, value]),
  );
  for (const [, name, key] of bindings) {
    expect(translations.has(key), key).toBe(true);
    messages[name] = translations.get(key)!;
  }
  startChange('WITHDRAW');
  fireEvent.change(document.getElementById('solo-member')!, { target: { value: 'first' } });
  await checkChange();
  expect(document.getElementById('solo-result')).toHaveTextContent(expected);
  expect(document.getElementById('solo-preview')).not.toHaveTextContent('undefined');
});

test.each([
  ['first', 'Tom', 'Luis', '100', '0'],
  ['second', 'Luis', 'Tom', '0', '100'],
])(
  'split terms stay with the selected %s member and are not a refund',
  async (choice, kept, reserve, credit, personal) => {
    startChange('SPLIT');
    fireEvent.change(document.getElementById('solo-member')!, { target: { value: choice } });
    await checkChange();
    const sections = document.querySelectorAll('#solo-impact .pair-allocation');
    expect(sections).toHaveLength(2);
    expect(sections[0]).toHaveTextContent(kept + ' · retainedTerms');
    expect(sections[0].querySelector('strong')).toHaveTextContent(
      new RegExp('^' + credit + ' ARS$'),
    );
    expect(sections[0]).toHaveTextContent('lateCharge');
    expect(sections[0]).toHaveTextContent('500 ARS');
    expect(sections[1]).toHaveTextContent(reserve + ' · reserve');
    expect(sections[1].querySelector('strong')).toHaveTextContent(
      new RegExp('^' + personal + ' ARS$'),
    );
    expect(sections[1]).not.toHaveTextContent('lateCharge');
    expect(document.getElementById('solo-impact')).toHaveTextContent('noNewCharge');
    expect(document.getElementById('solo-impact')).not.toHaveTextContent('refund');
  },
);
