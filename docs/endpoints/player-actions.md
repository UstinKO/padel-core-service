# API: Действия игрока — `/players/...`

**Контроллер:** `PlayerDashboardController`  
**Назначение:** Дашборд игрока, регистрация/отмена участия в турнирах, проверка регистрации. Все JSON-эндпоинты вызываются через AJAX с дашборда.

---

Маршруты уведомлений о замене, игровой стороны, статуса участия организатора и предпочтений состава обслуживает `padel-web`. Bootstrap связывает их с проверкой сессии и прав на событие. [Перенос LFPT-2071](../../specs/features/LFPT-2071-participation-web.md).

## GET `/players/dashboard`

Открывает кабинет игрока на Thymeleaf. React-версия остаётся в закрытом предпросмотре и использует [API кабинета](account.md#мои-мероприятия).

## GET `/legacy/players/dashboard`

**Тип:** Thymeleaf view. Дополнительный адрес того же кабинета.
**Аутентификация:** `ROLE_PLAYER` (Spring Security redirect при отсутствии).

### Алгоритм

1. Читает профиль по ID из `PlayerPrincipal` через `PlayerService`.
2. Если principal — `Owner`, редиректит на `/admin`.
3. Загружает через `TournamentService.getVisibleTournamentsForPlayer(activeRegistrationTournamentIds)` открытые турниры. Турниры «Только по ссылке» включаются только при активной записи текущего игрока.
4. Загружает ID турниров, на которые игрок уже зарегистрирован.
5. Сериализует данные в JSON-строки для передачи в Thymeleaf → JavaScript.

### Атрибуты модели

| Атрибут | Тип | Описание |
|---------|-----|----------|
| `player` | PlayerPadel | Текущий игрок |
| `torneosInscritos` | int | Кол-во активных регистраций |
| `tournamentsJson` | String | JSON-массив турниров для JS |
| `historicalJson` | String | JSON-массив прошедших турниров игрока для JS |
| `myTournamentIdsJson` | String | JSON-массив ID турниров игрока для JS |

### Замечания (ревью)

> **[закрыто, сверено с кодом 2026-10-16]** Заглушек `torneosGanados`/`rankingPosition`/`puntosRanking` в модели больше нет.

---

## POST `/players/tournaments/{tournamentId}/register`

**Кто вызывает:** JavaScript на дашборде и странице турнира; клиент 1Padel.App (LFPT-0660) — для индивидуальной записи на King of Court/Americano (INDIVIDUAL)/Padel Clinic/Cancha Abierta, без изменений контракта.  
**Аутентификация:** `ROLE_PLAYER`.  
**Возвращает:** JSON.

### Алгоритм

1. Берёт ID текущего игрока из `PlayerPrincipal`.
2. Проверяет `player.hasValidContact()`: телефон `+54` ИЛИ Telegram username должны быть заполнены.
3. Если контакта нет — возвращает `400` с `"needContact": true` (фронт показывает модалку добавления контакта).
4. Вызывает `TournamentService.registerPlayer(tournamentId, playerId)`.
5. Если мест нет — ставит в лист ожидания (`WAITLIST`), иначе `CONFIRMED`.

### Контракт

**Path param:** `tournamentId` — Long

**Response 200 OK**:
```json
{
  "success": true,
  "message": "¡Registro confirmado!" | "Agregado a la lista de espera",
  "status": "CONFIRMED" | "WAITLIST",
  "position": 3,
  "waitlistPosition": null | 1
}
```

**Response 400** — нет контакта:
```json
{
  "success": false,
  "message": "Para inscribirte en un torneo...",
  "needContact": true
}
```

**Response 400** — другая ошибка:
```json
{
  "success": false,
  "message": "описание ошибки"
}
```

---

## POST `/players/tournaments/{tournamentId}/cancel`

**Кто вызывает:** JavaScript (кнопка отмены регистрации); клиент 1Padel.App (LFPT-0666) — для индивидуальной отмены записи на King of Court/Americano (INDIVIDUAL)/Padel Clinic/Cancha Abierta, без изменений контракта.  
**Аутентификация:** `ROLE_PLAYER`.

### Алгоритм

1. Вызывает `TournamentService.cancelRegistration()`.
   Для полной парной заявки это эквивалент выхода одного участника: оставшийся
   сохраняет место в основе либо исходную очередь в резерве. Пользовательский
   интерфейс парного турнира сначала предлагает явный выбор через `cancel-double`.
2. Делает повторную проверку через `getRegistration()` чтобы убедиться в отмене.
3. При успехе — запускает логику листа ожидания (в сервисе): следующий игрок или готовая пара получает свободное место автоматически.

### Контракт

**Path param:** `tournamentId`  
**Query param:** `reason` (необязательный) — причина отмены

**Response 200 OK**:
```json
{
  "success": true,
  "message": "Inscripción cancelada exitosamente"
}
```

---

## POST `/players/tournaments/{tournamentId}/cancel-double`

**Кто вызывает:** JavaScript (модалка отмены парной регистрации).  
**Аутентификация:** `ROLE_PLAYER`.

### Алгоритм

Принимает `option` — режим отмены:

| option | Условие | Действие |
|--------|---------|----------|
| `self` | партнёр зарегистрирован в системе | Отменяет только себя; партнёр в основе сохраняет место и может добавить замену, в резерве сохраняет очередь |
| `full` | всегда | Отменяет всю пару |
| `replace` | партнёр зарегистрирован в системе | Выходит сам, новый игрок регистрируется сразу через `DoubleTournamentRegistrationService.replacePlayerInPair()`; история прежнего участника сохраняется |

`replaceData` (для option=`replace`) — JSON-строка с полями нового игрока:
```json
{"firstName": "...", "lastName": "...", "phone": "...", "email": "..."}
```

### Контракт

**Path param:** `tournamentId`  
**Form params:** `option`, `reason` (опц.), `replaceData` (опц. JSON-строка)

**Response 200 OK**:
```json
{
  "success": true,
  "message": "..."
}
```

### Замечания (ревью)

> **[STYLE]** `replaceData` передаётся как строка-JSON в form param, а затем парсится вручную через `ObjectMapper`. Это антипаттерн — нужен отдельный `@RequestBody DTO` или хотя бы структурированный form-объект. Сейчас возможны неочевидные ошибки парсинга без валидации.

> **[закрыто, сверено с кодом 2026-10-16]** Используется инжектированный `ObjectMapper`.

---

## GET `/players/tournaments/{tournamentId}/my-registration`

**Кто вызывает:** JavaScript перед показом кнопки отмены парной регистрации; клиент 1Padel.App (`mobile-app/`) — для парной записи внутри приложения (LFPT-0707).  
**Аутентификация:** `ROLE_PLAYER`.

### Контракт

**Response 200 OK** — не зарегистрирован:
```json
{ "registered": false }
```

**Response 200 OK** — зарегистрирован:
```json
{
  "registered": true,
  "partnerId": 15 | null,
  "partnerFirstName": "Ana" | null,
  "partnerLastName": "López" | null,
  "hasRegisteredPartner": true | false,
  "registrationId": 501,
  "status": "CONFIRMED" | "WAITLIST" | "...",
  "waitlistPosition": 3 | null,
  "registrationDate": "2026-10-20T12:00:00",
  "canReplacePartner": true | false,
  "isDoubleRegistration": true | false | null
}
```

`registrationId`/`status`/`waitlistPosition`/`registrationDate`/`isDoubleRegistration` — добавлены в LFPT-0706, напрямую из уже загруженного `TournamentRegistrationDto` (без новых запросов к БД). Контакты партнёра (`telefono`/`telegramUsername`) этот эндпоинт по-прежнему не публикует.

---

Поле `replacementNeeded` в `GET /players/tournaments/{tournamentId}/my-registration` отмечает игрока, сохранившего место или очередь после выхода партнёра. Клиент показывает в карточке действие «Добавить замену».

`canReplacePartner` даёт оформителю активной пары Team Americano отдельное действие «Заменить партнёра». Для старой заявки с неизвестным оформителем организатор сначала отмечает проверенного оформителя.

## Уведомления о замене

`GET /api/players/me/pair-replacement-notices` возвращает до 20 непрочитанных уведомлений текущего игрока по убыванию ID с заголовком `Cache-Control: no-store`. Каждое содержит `id`, `tournamentName`, `bookerName` и `replacementName`.

`POST /api/players/me/pair-replacement-notices/{noticeId}/dismiss` отмечает своё уведомление прочитанным и возвращает 204. Повторное закрытие сохраняет первую отметку времени. Запрос с чужим или отсутствующим ID также возвращает 204.


## Структурированная история отмен — LFPT-0900

[Контекст, совместимость API, версия заявки, права и ограничения](registration-cancellation.md). Текущая регистрационная строка и платежи сохраняются; событие отмены не стирается при повторной записи. Существующие входы используют общий переход в той же транзакции, письма — после commit. REST-контракт кабинета описан в [Моих мероприятиях](account.md#мои-мероприятия).

## Действия в карточках кабинета

Привычные карточки `/players/dashboard` для обычного игрока и в профиле preview дополняет `dashboard-event-actions.js`. Сводка `/api/players/me/events` определяет статусы, очередь, собственную оплату и доступные действия; запросы участия размещаются в карточке своего события. Вкладка «История» включает серверную историю отмен, в том числе после повторной записи. Нужные ответы выделены и доступны через уведомление рядом со вкладками.

Существующие `PairTerms` и форма замены партнёра сохраняют расчёт отмены и подтверждения. Для одиночной заявки в парном событии доступно добавление согласованного партнёра. Действия отправляются с CSRF; неопределённый результат перечитывается без автоматического повторного POST. Прежний отдельный список запросов участия и его обработчик в кабинете не подключаются, чтобы действия не дублировались. Рейтинговые блоки и публичные маршруты SPA не меняются.
