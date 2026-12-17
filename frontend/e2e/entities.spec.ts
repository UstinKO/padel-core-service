import { expect, test } from '@playwright/test';

const club = {
  id: 7,
  name: 'Club del barrio',
  address: 'Calle 42',
  city: 'Buenos Aires',
  description: 'Public club description',
  logoUrl: null,
  mapUrl: 'https://maps.example.test/club7',
  websiteUrl: 'https://club.example.test',
  canonicalUrl: 'https://public.example.test/clubs/7',
};
const event = {
  id: 42,
  name: 'Copa del barrio',
  club: { id: 7, name: club.name, address: club.address },
  type: 'AMERICANO_TEAMS',
  modality: 'DOBLES',
  gender: 'MIXTO',
  level: 'C7',
  startsAt: '2026-12-14T18:00:00-03:00',
  timeZone: 'America/Argentina/Buenos_Aires',
  duration: '2h',
  price: 12000,
  currency: 'ARS',
  status: 'REGISTRO_ABIERTO',
  registrationOpen: true,
  capacity: 8,
  capacityUnit: 'PAIRS',
  occupied: 8,
  available: 0,
  waitlistCount: 2,
  websiteUrl: 'https://public.example.test/torneo/42',
  description: 'Public conditions',
  cancellationDeadline: '2026-12-13T18:00:00-03:00',
  participants: {
    confirmed: [{ id: 'pair-1', names: ['Alice', 'Bea'], seekingPartner: false }],
    waitlist: [{ id: 'pair-2', names: ['Clara', 'Dina'], seekingPartner: true }],
  },
};
const details = {
  event,
  organizer: { contact: '+54 911 1234-5678', whatsappUrl: 'https://wa.me/5491112345678' },
  format: 'TEAM_PLAYOFF',
  phase: 'QUALIFICATION',
  actions: [
    { type: 'LIVE', url: '/tournaments/team-playoff/42' },
    { type: 'CALENDAR', url: '/api/public/tournaments/42/calendar/event.ics?download=true' },
  ],
  canonicalUrl: 'https://public.example.test/torneo/42',
  calendarUrl: '/api/public/tournaments/42/calendar/event.ics?download=true',
  pngUrl: null,
};

test.beforeEach(async ({ page }) => {
  await page.addInitScript(() => localStorage.setItem('one-padel-language', 'en'));
  await page.route('**/api/public/events/42', (route) => route.fulfill({ json: details }));
  await page.route('**/api/public/clubs', (route) => route.fulfill({ json: [club] }));
  await page.route('**/api/public/clubs/7', (route) => route.fulfill({ json: club }));
  await page.route('**/api/public/catalog?**', (route) =>
    route.fulfill({ json: { items: [event], page: 0, size: 12, totalElements: 1, totalPages: 1 } }),
  );
});

test('event has server state, public participants and canonical share QR', async ({
  page,
  context,
}) => {
  await context.grantPermissions(['clipboard-read', 'clipboard-write']);
  await page.goto('/preview/torneo/42');
  await expect(page.getByRole('heading', { level: 1 })).toHaveText(event.name);
  await expect(page.getByText('Alice / Bea', { exact: true })).toBeVisible();
  await expect(page.getByText('Clara / Dina', { exact: true })).toBeVisible();
  await expect(page.getByText('0 pairs', { exact: true })).toBeVisible();
  await expect(page.getByRole('link', { name: 'Matches and results' })).toHaveAttribute(
    'href',
    /\/tournaments\/team-playoff\/42$/,
  );
  const share = page.getByRole('button', { name: 'Share', exact: true });
  await share.click();
  const dialog = page.getByRole('dialog');
  await expect(dialog).toBeVisible();
  await expect(dialog.getByRole('textbox')).toHaveValue(details.canonicalUrl);
  await expect(dialog.getByRole('img', { name: 'QR code for the public link' })).toHaveAttribute(
    'src',
    /^data:image\/png;base64,/,
  );
  await expect(dialog.getByRole('link', { name: 'Telegram' })).not.toHaveAttribute(
    'href',
    /preview/,
  );
  await dialog.getByRole('button', { name: 'Copy link' }).click();
  await expect(dialog.getByRole('status')).toHaveText('Link copied');
  await page.keyboard.press('Escape');
  await expect(dialog).not.toBeVisible();
  await expect(share).toBeFocused();
  for (const language of ['ru', 'es', 'en']) {
    await page.locator('.language-picker select').selectOption(language);
    for (const width of [320, 390, 1440]) {
      await page.setViewportSize({ width, height: 900 });
      expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(
        true,
      );
    }
  }
});

test('hidden roster omits both lists and restoring visibility shows them', async ({ page }) => {
  for (const format of [
    'TEAM_PLAYOFF',
    'AMERICANO',
    'KING_OF_COURT',
    'CANCHA_ABIERTA',
    'PADEL_CLINIC',
  ]) {
    for (const participantsVisible of [false, true]) {
      await page.route('**/api/public/events/42', (route) =>
        route.fulfill({ json: { ...details, format, event: { ...event, participantsVisible } } }),
      );
      await page.goto('/preview/torneo/42');
      await expect(page.getByRole('heading', { level: 1 })).toHaveText(event.name);
      await expect(page.getByText('Alice / Bea', { exact: true })).toHaveCount(
        participantsVisible ? 1 : 0,
      );
      await expect(page.getByText('Clara / Dina', { exact: true })).toHaveCount(
        participantsVisible ? 1 : 0,
      );
      await expect(
        page.getByRole('heading', { name: 'Confirmed participants', exact: true }),
      ).toHaveCount(participantsVisible ? 1 : 0);
      await expect(page.getByRole('link', { name: 'Matches and results' })).toBeVisible();
    }
  }
});

test('formats and terminal phases use server fields', async ({ page }) => {
  for (const [format, phase, status, label] of [
    ['TEAM_PAIRS', 'NOT_STARTED', 'REGISTRO_ABIERTO', 'Pairs event'],
    ['TEAM_AMERICANO', 'LIVE', 'CERRADO', 'Team Americano'],
    ['TEAM_PLAYOFF', 'PLAYOFF', 'CERRADO', 'qualification and playoff'],
    ['KING_OF_COURT', 'FINISHED', 'FINALIZADO', 'King of Court'],
    ['AMERICANO', 'CANCELLED', 'CANCELADO', 'Individual Americano'],
  ]) {
    await page.route('**/api/public/events/42', (route) =>
      route.fulfill({
        json: {
          ...details,
          format,
          phase,
          actions: [],
          event: { ...event, status, registrationOpen: false },
        },
      }),
    );
    await page.goto('/preview/torneo/42');
    await expect(page.locator('.entity-heading .kicker')).toContainText(label);
    await expect(page.getByRole('heading', { level: 1 })).toHaveText(event.name);
    await expect(page.getByRole('link', { name: 'Matches and results' })).toHaveCount(0);
  }
});

test('unknown id and unavailable data remain different states', async ({ page }) => {
  await page.route('**/api/public/events/999', (route) =>
    route.fulfill({ status: 404, json: { code: 'EVENT_NOT_FOUND' } }),
  );
  await page.goto('/preview/torneo/999');
  await expect(page.getByRole('heading', { name: 'Page not found' })).toBeVisible();
  await page.route('**/api/public/events/42', (route) =>
    route.fulfill({ status: 503, json: { code: 'PUBLIC_DATA_UNAVAILABLE' } }),
  );
  await page.goto('/preview/torneo/42');
  await expect(page.getByRole('alert')).toBeVisible();
  await expect(page.getByRole('heading', { name: 'Page not found' })).toHaveCount(0);
  await page.goto('/preview/torneo/invalid');
  await expect(page.getByRole('heading', { name: 'Page not found' })).toBeVisible();
});

test('club navigation and club catalogue cannot be changed by a foreign club query', async ({
  page,
}) => {
  await page.goto('/preview/clubs');
  await page.getByRole('link', { name: club.name, exact: true }).click();
  await expect(page).toHaveURL(/\/preview\/clubs\/7$/);
  await expect(page.getByRole('heading', { level: 1 })).toHaveText(club.name);
  let selected = '';
  await page.route('**/api/public/catalog?**', (route) => {
    selected = new URL(route.request().url()).searchParams.get('clubId') ?? '';
    return route.fulfill({
      json: { items: [event], page: 0, size: 12, totalElements: 1, totalPages: 1 },
    });
  });
  await page.goto('/preview/clubs/7?clubId=99');
  await expect(page.getByRole('heading', { name: event.name })).toBeVisible();
  expect(selected).toBe('7');
  await expect(page.getByRole('link', { name: 'View event: Copa del barrio' })).toHaveAttribute(
    'href',
    '/preview/torneo/42',
  );
  await page.getByRole('link', { name: 'View event: Copa del barrio' }).click();
  await expect(page).toHaveURL(/\/preview\/torneo\/42$/);
  await page.goBack();
  await expect(page.getByRole('heading', { level: 1 })).toHaveText(club.name);
});

test('registration checks the server after losing the response to a single submission', async ({
  page,
}) => {
  let saved = false;
  let submissions = 0;
  await page.route('**/api/public/events/42', (route) =>
    route.fulfill({
      json: {
        ...details,
        event: { ...event, modality: 'INDIVIDUAL' },
        phase: 'NOT_STARTED',
        actions: [{ type: 'REGISTRATION_INFO', url: '/torneo/42' }],
      },
    }),
  );
  await page.route('**/api/auth/session', (route) =>
    route.fulfill({
      json: { authenticated: true, userType: 'PLAYER', id: 1, hasValidContact: true, roles: [] },
    }),
  );
  await page.route('**/players/tournaments/42/my-registration', (route) =>
    route.fulfill({
      json: saved
        ? { registered: true, registrationId: 1, status: 'WAITLIST', waitlistPosition: 2 }
        : { registered: false },
    }),
  );
  await page.route('**/players/tournaments/42/register', async (route) => {
    submissions++;
    saved = true;
    await route.abort('failed');
  });
  await page.goto('/preview/torneo/42');
  const booking = page.locator('#tournament-registration');
  await booking.getByRole('button', { name: 'Register', exact: true }).click();
  await expect(booking).toContainText('Waiting list position: 2');
  await expect(booking.getByRole('button', { name: 'Register', exact: true })).toHaveCount(0);
  expect(submissions).toBe(1);
});

test('потеря ответа и недоступная сверка блокируют повторную запись', async ({ page }) => {
  let submissions = 0;
  let unavailable = false;
  await page.route('**/api/public/events/42', (route) =>
    route.fulfill({
      json: {
        ...details,
        event: { ...event, modality: 'INDIVIDUAL' },
        actions: [{ type: 'REGISTRATION_INFO', url: '/torneo/42' }],
      },
    }),
  );
  await page.route('**/api/auth/session', (route) =>
    route.fulfill({
      json: { authenticated: true, userType: 'PLAYER', id: 1, hasValidContact: true, roles: [] },
    }),
  );
  await page.route('**/players/tournaments/42/my-registration', (route) =>
    unavailable ? route.abort('failed') : route.fulfill({ json: { registered: false } }),
  );
  await page.route('**/players/tournaments/42/register', async (route) => {
    submissions++;
    unavailable = true;
    await route.abort('failed');
  });
  await page.goto('/preview/torneo/42');
  const booking = page.locator('#tournament-registration');
  const submit = booking.getByRole('button', { name: 'Register', exact: true });
  await submit.click();
  await expect(booking.getByRole('button', { name: 'Check my registration' })).toBeVisible();
  await expect(submit).toBeDisabled();
  await booking.getByRole('button', { name: 'Check my registration' }).click();
  await expect(submit).toBeDisabled();
  expect(submissions).toBe(1);
  unavailable = false;
  await booking.getByRole('button', { name: 'Check my registration' }).click();
  await expect(submit).toBeEnabled();
  await expect(booking).toContainText('Your registration did not change. You can try again.');
  expect(submissions).toBe(1);
});

test('телефон обязателен даже при наличии Telegram, профиль сохраняет путь возврата', async ({
  page,
}) => {
  let submissions = 0;
  await page.route('**/api/public/events/42', (route) =>
    route.fulfill({
      json: {
        ...details,
        event: { ...event, modality: 'INDIVIDUAL' },
        actions: [{ type: 'REGISTRATION_INFO', url: '/torneo/42' }],
      },
    }),
  );
  await page.route('**/api/auth/session', (route) =>
    route.fulfill({
      json: { authenticated: true, userType: 'PLAYER', id: 1, hasValidContact: false, roles: [] },
    }),
  );
  await page.route('**/players/tournaments/42/my-registration', (route) =>
    route.fulfill({ json: { registered: false } }),
  );
  await page.route('**/players/tournaments/42/register', async (route) => {
    submissions++;
    await route.abort('failed');
  });
  await page.goto('/preview/torneo/42');
  const booking = page.locator('#tournament-registration');
  await booking.getByRole('button', { name: 'Register', exact: true }).click();
  await expect(booking).toContainText(
    'Add a phone number to your profile to continue. Telegram is optional.',
  );
  const profile = new URL(
    (await booking.getByRole('link', { name: 'Open my profile' }).getAttribute('href'))!,
    page.url(),
  );
  expect(profile.pathname).toBe('/preview/perfil');
  expect(profile.searchParams.get('destination')).toBe(
    '/preview/torneo/42#tournament-registration',
  );
  expect(submissions).toBe(0);
});

test('парная запись требует согласия с полученными от сервера условиями', async ({ page }) => {
  let saved = false;
  let submissions = 0;
  await page.route('**/api/public/events/42', (route) =>
    route.fulfill({
      json: { ...details, actions: [{ type: 'REGISTRATION_INFO', url: '/torneo/42' }] },
    }),
  );
  await page.route('**/api/auth/session', (route) =>
    route.fulfill({
      json: { authenticated: true, userType: 'PLAYER', id: 1, hasValidContact: true, roles: [] },
    }),
  );
  await page.route('**/players/tournaments/42/my-registration', (route) =>
    route.fulfill({
      json: saved
        ? { registered: true, registrationId: 1, partnerId: 2, status: 'WAITLIST' }
        : { registered: false },
    }),
  );
  await page.route('**/api/players/search?**', (route) =>
    route.fulfill({ json: [{ id: 2, nombreCompleto: 'Test Partner', nivelJugador: 'C7' }] }),
  );
  await page.route('**/api/tournaments/double/42/pair-terms', (route) =>
    route.fulfill({
      json: {
        token: 'synthetic-terms',
        freeUntil: '2026-12-13T18:00:00-03:00',
        pricePerPlayer: 12000,
        pairPrice: 24000,
        lateObligation: 24000,
        currency: 'ARS',
        regulationUrl: 'https://example.test/rules',
      },
    }),
  );
  await page.route('**/api/tournaments/double/42/register', async (route) => {
    submissions++;
    expect(route.request().postDataJSON()).toEqual({
      existingUserId: 2,
      pairTermsToken: 'synthetic-terms',
    });
    saved = true;
    await route.fulfill({ json: { success: true, status: 'WAITLIST' } });
  });
  await page.goto('/preview/torneo/42');
  const booking = page.locator('#tournament-registration');
  await booking.getByLabel('Search by name, phone or Telegram', { exact: true }).fill('Test');
  await booking.getByRole('button', { name: 'Test Partner · C7' }).click();
  await booking.getByRole('button', { name: 'Register', exact: true }).click();
  const consent = booking.getByRole('checkbox', { name: 'I accept the registration conditions' });
  await expect(consent).toBeVisible();
  await expect(booking.getByRole('link', { name: 'Read the rules' })).toHaveAttribute(
    'href',
    'https://example.test/rules',
  );
  await booking.getByRole('button', { name: 'Register', exact: true }).click();
  await expect(booking).toContainText('Accept the conditions to continue.');
  expect(submissions).toBe(0);
  await consent.check();
  await booking.getByRole('button', { name: 'Register', exact: true }).click();
  await expect(booking.getByText('On the waiting list', { exact: true })).toBeVisible();
  expect(submissions).toBe(1);
});
