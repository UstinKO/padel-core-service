import fs from 'node:fs/promises';
const { chromium } = await import(process.env.PLAYWRIGHT_MODULE_PATH);
const fixture = JSON.parse(await fs.readFile(process.argv[2], 'utf8'));
const { origin, gatewayPassword, password } = fixture;
const browser = await chromium.launch({ headless: true });
const require = (condition, message) => { if (!condition) throw new Error(message); };
let nextApiRequest = 0;
async function context(authenticated = true) {
  const context = await browser.newContext(authenticated ? {httpCredentials: {username: 'preview', password: gatewayPassword}} : {});
  await context.route('**/*', async route => {
    const url = new URL(route.request().url());
    if (url.origin !== origin) return route.abort();
    if (url.pathname.startsWith('/api/')) {
      // Несколько браузерных сессий используют общий серверный лимит одного IP.
      const scheduled = Math.max(Date.now(), nextApiRequest);
      nextApiRequest = scheduled + 750;
      await new Promise(resolve => setTimeout(resolve, scheduled - Date.now()));
    }
    return route.continue();
  });
  return context;
}
async function login(context, email) {
  const page = await context.newPage();
  await page.goto(origin + '/login?lang=ru');
  await page.locator('#username').fill(email);
  await page.locator('#password').fill(password);
  await Promise.all([page.waitForURL(url => !url.pathname.startsWith('/login')), page.locator('form.auth-form').evaluate(form => form.requestSubmit())]);
  if (email.startsWith('preview-player-')) {
    const survey = page.locator('[data-playing-side-survey]');
    try {
      await survey.waitFor({state: 'visible', timeout: 5000});
      await survey.locator('[data-side-later]').first().click();
      await survey.waitFor({state: 'hidden'});
    } catch (error) {
      if (error.name !== 'TimeoutError' || await survey.isVisible()) throw error;
    }
  }
  return page;
}
async function csrf(context) {
  const cookie = (await context.cookies()).find(cookie => cookie.name === 'XSRF-TOKEN');
  return {'X-XSRF-TOKEN': decodeURIComponent(cookie.value)};
}
try {
  require(['registrations', 'playoff'].includes(fixture.fixtureSet), 'Неизвестный набор данных smoke');
  const external = await context(false);
  for (const path of ['/__preview', '/preview/torneos', '/api/public/config', '/web/index.html', '/app/', '/login', '/actuator/health/readiness', '/__preview/mail']) {
    const response = await external.request.get(origin + path);
    require(response.status() === 401, 'Нет внешнего барьера: ' + path);
    require(response.headers()['x-robots-tag']?.includes('noindex'), 'Нет noindex: ' + path);
  }
  const guest = await context();
  const guestPage = await guest.newPage();
  require((await guestPage.goto(origin + '/preview/torneos')).status() === 200,
    'Каталог закрытого стенда недоступен за внешним паролем');
  require((await guestPage.reload()).status() === 200, 'Refresh каталога гостя отклонён');
  for (const path of ['/preview', '/preview/clubs', '/preview/terminos', '/preview/privacidad',
    '/preview/cookies', '/preview/login', '/preview/players/registro', '/preview/recuperar-password']) {
    require((await guest.request.get(origin + path)).status() === 200, 'Прямой GET закрытого стенда отклонён: ' + path);
    require((await guest.request.head(origin + path)).status() === 200, 'HEAD закрытого стенда отклонён: ' + path);
  }
  for (const path of ['/preview/perfil', '/preview/players/dashboard', '/preview/players/events']) {
    const response = await guest.request.get(origin + path, {maxRedirects: 0});
    require(response.status() === 302 && new URL(response.headers().location, origin).pathname === '/login',
      'Личная страница разрешена без входа: ' + path);
  }
  const player = await context();
  const playerPage = await login(player, 'preview-player-0@example.test');
  const forbidden = await player.request.get(origin + '/api/internal/ui-preview');
  require(forbidden.status() === 403, 'Игрок читает административную диагностику');
  const forbiddenReset = await player.request.post(origin + '/api/internal/ui-preview/reset', {headers: await csrf(player)});
  require(forbiddenReset.status() === 403, 'Игрок выполняет reset');
  const preview = await playerPage.goto(origin + '/preview/torneos');
  require(preview.status() === 200, 'Неожиданный ответ preview для игрока: HTTP ' + preview.status()
    + ', путь ' + new URL(preview.url()).pathname);
  require((await playerPage.reload()).status() === 200, 'Refresh каталога игрока отклонён');
  if (fixture.fixtureSet === 'registrations') {
    require(Array.isArray(fixture.tournamentIds) && fixture.tournamentIds.length === 6
      && fixture.tournamentIds.every(Number.isSafeInteger), 'Нужны шесть ID мероприятий регистрационного набора');
    const booking = await playerPage.goto(origin + '/preview/torneo/' + fixture.tournamentIds[1]);
    require(booking.status() === 200, 'Карточка React недоступна синтетическому игроку');
    await playerPage.locator('header a[href="/preview/torneos"]').click();
    await playerPage.waitForURL(origin + '/preview/torneos');
    require((await playerPage.reload()).status() === 200, 'Переход из карточки в каталог ломается при refresh');
    await playerPage.getByRole('heading', {level: 1}).waitFor();
    await playerPage.screenshot({path: 'target/ui-preview-qa/catalog-refresh.png', fullPage: true});
    const requests = await playerPage.goto(origin + '/preview/players/events');
    require(requests.status() === 200, 'Панель заявок возвращает ошибочный HTTP-статус');
    require((await player.request.head(origin + '/preview/players/events')).status() === 200,
      'HEAD панели заявок возвращает ошибочный HTTP-статус');
    const profile = await playerPage.goto(origin + '/preview/perfil');
    require(profile.status() === 200, 'Профиль React недоступен синтетическому игроку');
    for (const path of ['/preview/torneo/0', '/preview/torneo/not-an-id', '/preview/torneo/1/edit', '/preview/admin', '/preview/unknown']) {
      require((await player.request.get(origin + path)).status() === 403, 'Игроку открыт соседний preview-маршрут: ' + path);
    }
    require((await player.request.post(origin + '/preview/perfil', {headers: await csrf(player)})).status() === 403,
      'Разрешение чтения preview допускает запись');
    await playerPage.goto(origin + '/preview/players/events?lang=ru');
    const eventLink = playerPage.getByRole('link', {name: 'Preview 1', exact: true});
    const eventPath = '/preview/torneo/' + fixture.tournamentIds[1];
    require(await eventLink.getAttribute('href') === eventPath + '?lang=ru',
      'Ссылка совместимого списка теряет закрытый адрес или язык');
    await eventLink.click();
    await playerPage.waitForURL(url => url.pathname === eventPath && url.searchParams.get('lang') === 'ru');
    require((await playerPage.reload()).status() === 200, 'Обновление карточки из списка отклонено');
    await playerPage.goto(origin + '/preview/players/dashboard?lang=ru');
    await playerPage.waitForURL(url => url.pathname === '/players/dashboard');
    await playerPage.locator('#tabMisTorneos').waitFor();
    require(await playerPage.locator('#root').count() === 0, 'Текущий кабинет заменён React-экраном');
    require(await playerPage.locator('a[href="/preview/players/events"]').count() === 0, 'Добавлен отдельный переход к заявкам');
    require(await playerPage.locator('#dashboardEventActions').count() === 1, 'Действия не встроены в кабинет');
    const cabinet = await playerPage.goto(origin + '/players/dashboard?lang=ru');
    require(cabinet.status() === 200, 'Кабинет React недоступен синтетическому игроку');
    await playerPage.locator('#dashboardEventActions').waitFor({state: 'attached'});
    const searchCard = playerPage.locator('.torneo-card[data-tournament-id="' + fixture.tournamentIds[3] + '"]');
    await searchCard.locator('[data-registration-status]').waitFor();
    const searchManagement = searchCard.locator('.dashboard-event-management');
    require(!await searchManagement.evaluate(element => element.open), 'Управление не свёрнуто по умолчанию');
    await searchManagement.locator('summary').press('Enter');
    const consent = searchCard.getByRole('checkbox', {name: /Показывать мои контакты|Compartir mis datos|Show my contact/});
    const contactSaved = playerPage.waitForResponse(response => response.request().method() === 'PUT' && response.url().endsWith('/contact-visibility'));
    await consent.check();
    require((await contactSaved).ok(), 'Согласие не сохранено');
    await playerPage.waitForFunction(id => document.querySelector('.torneo-card[data-tournament-id="' + id + '"] input[data-event-action="CHANGE_CONTACT_VISIBILITY"]')?.checked && !document.querySelector('.torneo-card[data-tournament-id="' + id + '"] input[data-event-action="CHANGE_CONTACT_VISIBILITY"]')?.disabled, fixture.tournamentIds[3]);
    require(await searchManagement.evaluate(element => element.open), 'После сохранения потеряно раскрытие управления');
    require(await consent.evaluate(element => document.activeElement === element), 'После сохранения потерян фокус переключателя');
    await playerPage.reload();
    await searchCard.locator('[data-registration-status]').waitFor();
    await searchManagement.locator('summary').click();
    require(await consent.isChecked(), 'Согласие не сохранено после refresh');
    await consent.uncheck();
    await playerPage.waitForFunction(id => document.querySelector('.torneo-card[data-tournament-id="' + id + '"] input[data-event-action="CHANGE_CONTACT_VISIBILITY"]')?.checked === false && !document.querySelector('.torneo-card[data-tournament-id="' + id + '"] input[data-event-action="CHANGE_CONTACT_VISIBILITY"]')?.disabled, fixture.tournamentIds[3]);
    let failedChanges = 0;
    await playerPage.route('**/contact-visibility', route => {
      failedChanges++;
      return route.abort();
    });
    await consent.check();
    await playerPage.waitForFunction(id => {
      const input = document.querySelector('.torneo-card[data-tournament-id="' + id + '"] input[data-event-action="CHANGE_CONTACT_VISIBILITY"]');
      return input && !input.checked && !input.disabled;
    }, fixture.tournamentIds[3]);
    require(failedChanges === 1, 'Неопределённый результат повторно отправляет изменение контактов');
    require((await playerPage.locator('[data-event-feedback]').innerText()).includes('Сверьте текущий статус'), 'Ошибка переключателя скрыта');
    await playerPage.unroute('**/contact-visibility');

    const ownOverview = await (await player.request.get(origin + '/api/players/me/events')).json();
    const guestOverview = structuredClone(ownOverview);
    const guestEntry = guestOverview.upcoming.find(entry => entry.event.id === fixture.tournamentIds[4]);
    guestEntry.participation = [{requestId: 'guest-contract-check', playerName: 'Preview Guest', status: 'PENDING', delegated: true, availableActions: ['CONFIRM', 'DECLINE']}];
    await playerPage.route('**/api/players/me/events', route => route.fulfill({json: guestOverview}));
    await playerPage.reload();
    const guestCard = playerPage.locator('.torneo-card[data-tournament-id="' + fixture.tournamentIds[4] + '"]');
    await guestCard.getByRole('button', {name: 'Подтвердить за Preview Guest', exact: true}).waitFor();
    await guestCard.getByRole('button', {name: 'Отказаться за Preview Guest', exact: true}).click();
    require((await playerPage.getByRole('dialog').innerText()).includes('его участию, а не к вашему'), 'Отказ за гостя смешан с личным ответом');
    await playerPage.getByRole('dialog').getByRole('button', {name: 'Назад', exact: true}).click();
    await playerPage.unroute('**/api/players/me/events');
    await playerPage.reload();
    await searchCard.locator('[data-registration-status]').waitFor();

    const pairCard = playerPage.locator('.torneo-card[data-tournament-id="' + fixture.tournamentIds[2] + '"]');
    await pairCard.locator('.dashboard-event-management summary').click();
    await pairCard.locator('[data-event-action=WITHDRAW]').click();
    require((await playerPage.getByRole('dialog').innerText()).includes('Партнёр сохранит место'), 'Личный выход снова предлагает снять всю пару');
    require(await playerPage.getByRole('dialog').getByRole('button', {name: 'Снять всю пару', exact: true}).count() === 0, 'В личный выход добавлена отмена пары');
    await playerPage.getByRole('dialog').getByRole('button', {name: 'Назад', exact: true}).click();
    await pairCard.locator('.dashboard-event-management summary').waitFor();
    if (!await pairCard.locator('details').evaluate(element => element.open)) await pairCard.locator('summary').click();
    await pairCard.locator('[data-event-action=CANCEL_PAIR]').click();
    await playerPage.getByRole('dialog').locator('.btn-primary').click();
    await playerPage.getByRole('dialog').locator('.btn-primary').click();
    await pairCard.waitFor({state: 'hidden'});
    await playerPage.locator('#tabHistorial').click();
    await pairCard.getByText(/Пара снялась|Se retiró la pareja|Pair withdrew/).waitFor();
    const playerEvents = await player.request.get(origin + '/api/players/me/events');
    const overview = await playerEvents.json();
    require(playerEvents.status() === 200 && overview.history.some(entry => entry.event.name === 'Preview 2'
      && entry.cancellations.some(item => item.reasonCode === 'PAIR_WITHDRAWAL')),
    'API не сохранил отмену пары в истории');

    const promoted = await context();
    const promotedPage = await login(promoted, 'preview-player-2@example.test');
    await promotedPage.goto(origin + '/players/dashboard?lang=ru');
    const promotedCard = promotedPage.locator('.torneo-card[data-tournament-id="' + fixture.tournamentIds[2] + '"]');
    await promotedCard.getByRole('button', {name: /Подтверждаю|Confirmo|I confirm/}).waitFor();
    require(await promotedCard.locator('[data-event-action=WITHDRAW]').count() === 0, 'Личный отказ дублируется выходом');
    require(await promotedCard.locator('[data-event-action=CANCEL_PAIR]').isHidden(), 'Отмена пары не свёрнута');
    await promotedCard.getByRole('button', {name: 'Не смогу сыграть', exact: true}).click();
    require((await promotedPage.getByRole('dialog').innerText()).includes('своего участия'), 'Отказ не указывает личную область');
    await promotedPage.getByRole('dialog').getByRole('button', {name: 'Назад', exact: true}).click();
    await promotedPage.waitForFunction(id => {
      const control = document.querySelector('.torneo-card[data-tournament-id="' + id + '"] [data-event-action$="-confirm"]');
      return control && !control.disabled;
    }, fixture.tournamentIds[2]);
    let releaseOldRead, markReadReady, held = false, reads = 0, answers = 0;
    const oldReadGate = new Promise(resolve => { releaseOldRead = resolve; });
    const oldReadReady = new Promise((resolve, reject) => {
      const timer = setTimeout(() => reject(new Error('Не началось фоновое чтение статусов')), 10000);
      markReadReady = () => { clearTimeout(timer); resolve(); };
    });
    await promotedPage.route('**/api/players/me/events', async route => {
      reads++;
      if (held) return route.continue();
      held = true;
      const response = await route.fetch();
      markReadReady();
      await oldReadGate;
      await route.fulfill({response});
    });
    promotedPage.on('request', request => {
      if (request.method() === 'POST' && new URL(request.url()).pathname.startsWith('/api/players/me/participation/')) answers++;
    });
    await promotedPage.evaluate(() => window.dispatchEvent(new Event('focus')));
    await oldReadReady;
    const answerSaved = promotedPage.waitForResponse(response => response.request().method() === 'POST'
      && new URL(response.url()).pathname.startsWith('/api/players/me/participation/'));
    await promotedCard.getByRole('button', {name: /Подтверждаю|Confirmo|I confirm/}).click();
    require((await answerSaved).ok(), 'Подтверждение не сохранено');
    releaseOldRead();
    await promotedCard.getByText(/Preview Player 2 · (Подтверждено|Confirmada|Confirmed)/).waitFor();
    require(reads >= 2 && answers === 1, 'Запоздалое чтение не сверено с сервером либо ответ отправлен повторно');
    await promotedPage.unroute('**/api/players/me/events');
    console.log('Привычные карточки: согласие на показ контактов, отмена пары в истории и подтверждение после продвижения из резерва проверены');
  }
  console.log('Preview: меню, прямой вход, refresh и HEAD согласованы; внешний пароль, личные страницы и административные запреты сохранены');
  const admin = await context();
  const page = await login(admin, 'preview-admin@example.test');
  const status = await admin.request.get(origin + '/api/internal/ui-preview');
  require(status.status() === 200 && (await status.json()).environment === 'preview', 'Нет диагностики preview');
  require((await admin.request.post(origin + '/api/internal/ui-preview/reset')).status() === 403, 'Reset обходит CSRF');
  for (const path of ['/preview/torneos', '/web/index.html', '/', '/app/']) {
    const response = await page.goto(origin + path);
    require(response.status() === 200, 'Недоступен маршрут: ' + path);
    require(response.headers()['x-environment'] === 'preview', 'Нет маркировки среды: ' + path);
    if (path.startsWith('/preview')) {
      await page.locator('#root').waitFor();
      await page.reload();
      require(await page.locator('#root').innerText() !== '', 'React не отрисовался');
    }
  }
  require((await admin.request.get(origin + '/oauth2/authorization/google')).status() === 404, 'OAuth доступен в preview');
  await page.goto(origin + '/__preview');
  require((await page.textContent('body')).includes('Тестовый контур'), 'Нет маркированной точки входа');
  await page.screenshot({path: 'target/ui-preview-qa/landing.png', fullPage: true});
  console.log('Браузер: внешний барьер, роли, session/CSRF, deep link/refresh, React/legacy/Expo и отключение OAuth проверены');
} finally { await browser.close(); }
