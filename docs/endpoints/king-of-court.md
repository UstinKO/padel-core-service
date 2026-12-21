# API: King of Court — `/api/king-of-court`

Команды REST обслуживает `KingOfCourtCommandController` в `padel-web`. Чтение и совместимый `/rollback` обслуживает `KingOfCourtApiController` в том же модуле. Bootstrap связывает чтение с `KingOfCourtService` и получает `conductVersion` в одной транзакции `REPEATABLE_READ` со снимком турнира. Фасад фиксирует историю, делегирует спортивные операции в `KingOfCourtCommands` и передаёт типизированные события адаптеру публикации.

Формат «Король корта» публикует события проведения в `/topic/tournament/{kingId}`. Публичное обновление публикуется в `/topic/public/live/{eventId}`. [Хранилище и транзакции](../modular-monolith/phase-6/king-of-court-storage.md)

---

## Ключевые концепции

- **King (`kingId`)** — отдельная сущность `TournamentKingOfCourt`, связанная с `Tournament`. `kingId` ≠ `tournamentId`.
- **Раунды** — каждый раунд содержит N кортов с матчами.
- **Калибровочные раунды** — первые N раундов, где розыгрыш случаен, без учёта рейтинга.
- **Ротация** — после раунда победители перемещаются на "корт выше", проигравшие — на "корт ниже".

---

## POST `/api/king-of-court/tournaments/{tournamentId}/initialize`

**Кто вызывает:** Организатор через UI (кнопка "Инициализировать KoC" на странице турнира).  
**Аутентификация:** `@PreAuthorize("hasAnyRole('OWNER', 'SUPER_ADMIN', 'ORGANIZER', 'ADMIN', 'CLUB_ADMIN')")` (сверено с кодом 2026-10-16).

### Алгоритм

1. Создаёт `TournamentKingOfCourt` для турнира с `tournamentId`.
2. Распределяет зарегистрированных игроков по кортам.
3. Генерирует первый раунд.

### Контракт

**Path param:** `tournamentId` — Long (ID основного Tournament)

**Request body** `application/json`:
```json
{
  "maxCourts":        2,
  "calibrationRounds": 1
}
```

| Поле | Тип | Правило |
|------|-----|---------|
| `maxCourts` | Integer | ≥1, обязательно |
| `calibrationRounds` | Integer | ≥0, обязательно |

**Response 200 OK** — `KingOfCourtInitializationDTO`. Поле `id` содержит ID проведения, `tournament.id` — ID события. Также возвращаются `maxCourts`, `calibrationRounds`, `currentRound`, `isActive`, `isFinished`, `youtubeLink`, `startedAt`, `finishedAt`, `createdAt` и `updatedAt`. Повторный запуск возвращает текущее проведение с тем же ID.

**Response 400 Bad Request**: сообщение об ошибке (обёрнуто в `ResponseStatusException`)

### Замечания (ревью)

> **[SECURITY — закрыто, сверено с кодом 2026-10-16]** `@PreAuthorize` для ролей управления + `tournamentAccessService.assertCanManageKing`. Исходное замечание: Нет `@PreAuthorize` — любой авторизованный пользователь (включая обычного игрока) может инициализировать KoC-турнир.

> **[закрыто, сверено с кодом 2026-12-08]** Ответ запуска формируется из прикладной модели и содержит идентификаторы и метаданные проведения.

---

## GET `/api/king-of-court/tournaments/{kingId}/state`

**Кто вызывает:** UI (polling или после WebSocket-события).  
**Аутентификация:** без `@PreAuthorize` — правила `SecurityConfig` (сверено с кодом 2026-10-16).

### Контракт

**Response 200 OK** — `KingOfCourtStateDTO`:
```json
{
  "kingId": 1,
  "tournamentId": 5,
  "status": "IN_PROGRESS",
  "currentRound": 3,
  "totalRounds": 0,
  "courts": [
    {
      "courtNumber": 1,
      "teamA": ["Игрок 1", "Игрок 2"],
      "teamB": ["Игрок 3", "Игрок 4"],
      "scoreA": 5,
      "scoreB": 3,
      "completed": false
    }
  ],
  "ranking": [...]
}
```

---

## GET `/api/king-of-court/tournaments/{kingId}/ranking`

**Аутентификация:** без `@PreAuthorize` — правила `SecurityConfig` (сверено с кодом 2026-10-16).

Возвращает текущий рейтинг как поле из `KingOfCourtStateDTO.ranking`.

**Response 200 OK**: `List<PlayerStatsDTO>`

### Замечания (ревью)

Рейтинг использует отдельную выборку статистики и ручных корректировок.

---

## POST `/api/king-of-court/matches/result`

**Кто вызывает:** Организатор (вводит счёт матча).  
**Аутентификация:** `@PreAuthorize("hasAnyRole('OWNER', 'SUPER_ADMIN', 'ORGANIZER', 'ADMIN', 'CLUB_ADMIN')")` (сверено с кодом 2026-10-16).

### Алгоритм

1. Принимает `MatchResultRequest` с данными матча.
2. Передаёт проверенный запрос в транзакционный `KingOfCourtService.saveMatchResult()` и далее в `KingOfCourtCommands`.
3. Прикладная команда обновляет очки игроков. После фиксации транзакции адаптер публикует события WebSocket.

### Контракт

**Request body** `application/json`:
```json
{
  "roundId":      1,
  "courtNumber":  1,
  "winners":      [playerId1, playerId2],
  "losers":       [playerId3, playerId4],
  "winnersScore": 6,
  "losersScore":  4,
  "manualWinners": false
}
```

При `manualWinners: false` победители должны совпадать с одной из пар сохранённого распределения этого матча. При `true` допустима любая пара из его участников. Без поля сохраняется совместимость с прежним ручным вводом. В обоих режимах результат содержит четырёх разных игроков этого корта. При недопустимом выборе сервер отвечает `409` с локализованным сообщением.

**Response 200 OK**: пустое тело

### Замечания (ревью)

> **[SECURITY — закрыто, сверено с кодом 2026-10-16]** `@PreAuthorize` для ролей управления + `tournamentAccessService.assertCanManageKing`. Исходное замечание: Нет `@PreAuthorize`. Любой пользователь может записать результат матча.

---

## PUT `/api/king-of-court/matches/result/{resultId}`

**Кто вызывает:** Организатор (корректировка счёта).  
**Аутентификация:** `@PreAuthorize("hasAnyRole('OWNER', 'SUPER_ADMIN', 'ORGANIZER', 'ADMIN', 'CLUB_ADMIN')")` (сверено с кодом 2026-10-16).

Контракт аналогичен `POST /matches/result`, но обновляет существующую запись по `resultId`. История сыгранных партнёрств использует сохранённые фактические пары, распределение уже созданных раундов сохраняется.

**Response 200 OK**: пустое тело

---

## POST `/api/king-of-court/tournaments/{kingId}/next-round`

**Кто вызывает:** Организатор (переход к следующему раунду).  
**Аутентификация:** `@PreAuthorize("hasAnyRole('OWNER', 'SUPER_ADMIN', 'ORGANIZER', 'ADMIN', 'CLUB_ADMIN')")` (сверено с кодом 2026-10-16).

### Алгоритм

1. Завершает текущий раунд.
2. Применяет ротацию: победители → корт выше, проигравшие → корт ниже.
3. Генерирует новый раунд.
4. Публикует WebSocket-событие.

**Response 200 OK**: пустое тело

### Замечания (ревью)

> **[SECURITY — закрыто, сверено с кодом 2026-10-16]** `@PreAuthorize` для ролей управления + `tournamentAccessService.assertCanManageKing`. Исходное замечание: Нет `@PreAuthorize`.

---

## POST `/api/king-of-court/tournaments/{kingId}/rollback`

Прежний маршрут отвечает **409 Conflict** и просит обновить страницу. Новый запрос подтверждает сброс конкретного текущего раунда через `POST /api/king-of-court/rounds/{roundId}/reset` с `expectedConductVersion`.

---

## POST `/api/king-of-court/tournaments/{kingId}/finish`

**Кто вызывает:** Организатор (завершение турнира).  
**Аутентификация:** `@PreAuthorize("hasAnyRole('OWNER', 'SUPER_ADMIN', 'ORGANIZER', 'ADMIN', 'CLUB_ADMIN')")` (сверено с кодом 2026-10-16).

**Response 200 OK**: пустое тело

### Замечания (ревью)

> **[SECURITY — закрыто, сверено с кодом 2026-10-16]** `@PreAuthorize` для ролей управления + `tournamentAccessService.assertCanManageKing`. Исходное замечание: Нет `@PreAuthorize`.

---

## POST `/api/king-of-court/tournaments/{kingId}/youtube`

**Кто вызывает:** Организатор (добавляет ссылку на стрим).  
**Аутентификация:** `@PreAuthorize("hasAnyRole('OWNER', 'SUPER_ADMIN', 'ORGANIZER', 'ADMIN', 'CLUB_ADMIN')")` (сверено с кодом 2026-10-16).

**Query param:** `youtubeLink` — строка URL

**Response 200 OK**: пустое тело

### Замечания (ревью)

> **[SECURITY — закрыто, сверено с кодом 2026-10-16]** Авторизация: `@PreAuthorize` + `assertCanManageKing`. **Открыто:** URL по-прежнему не валидируется. Исходное замечание: Нет `@PreAuthorize`. Нет валидации URL (любая строка принимается как ссылка на YouTube).

---

## GET `/api/king-of-court/tournaments/{kingId}/players/{playerId}/history`

**Аутентификация:** без `@PreAuthorize` — правила `SecurityConfig` (сверено с кодом 2026-10-16).

**Response 200 OK**: `List<MatchHistoryDTO>` — история матчей игрока в данном турнире.

---

## GET `/api/king-of-court/ping`

Health check. Возвращает `"pong"`.

---

## GET `/api/king-of-court/debug/tournaments/{kingId}/check-players`

**Назначение:** Отладочный эндпоинт — проверка игроков и статистики.  
**Аутентификация:** `@PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN', 'ORGANIZER')")` (сверено с кодом 2026-10-16).

**Response 200 OK** — `DebugInfo` с полями `state`, `playerStats`, `rawPlayerStats` и `message`. Каждая строка `rawPlayerStats` содержит ID статистики, ID проведения, ID игрока, итоговые очки, бонусы, сыгранные матчи, победы и поражения в этом порядке.

### Замечания (ревью)

> **[SECURITY — закрыто, сверено с кодом 2026-10-16]** `@PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN', 'ORGANIZER')")`. Исходное замечание: Debug-эндпоинт с реальными данными турнира доступен в продакшене без аутентификации. Нужно либо закрыть `@PreAuthorize`, либо удалить.

---

## WebSocket `/topic/tournament/{kingId}`

Сохранение результата публикует `RESULT_SAVED`. При последнем результате в раунде следуют `ROUND_COMPLETED` и `STATE_UPDATED`. После перехода отправляются `NEXT_ROUND_STARTED` и `STATE_UPDATED`, после завершения — `TOURNAMENT_FINISHED` и `STATE_UPDATED`. При необходимости перед переходом или завершением сервер сначала фиксирует завершение уже сыгранного раунда и публикует соответствующие события. Публикация происходит после фиксации транзакции.

---

## Общие замечания по KoC API

> **[SECURITY — закрыто, сверено с кодом 2026-10-16]** Все перечисленные write-эндпоинты защищены `@PreAuthorize` + `assertCanManageKing`. Исходное замечание: Все write-эндпоинты (`/initialize`, `/next-round`, `/rollback`, `/finish`, `/matches/result`, `/youtube`) не защищены `@PreAuthorize`. Несмотря на то что `JwtAuthenticationFilter` требует авторизацию, любой аутентифицированный игрок может управлять чужим турниром. Нужно добавить `@PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ORGANIZER')")` или кастомную проверку через SpEL-метод.

> **[DESIGN]** `kingId` и `tournamentId` используются вперемешку в разных эндпоинтах. Клиент должен знать оба ID. Стоит либо унифицировать (работать всегда с `tournamentId`, резолвя `kingId` на сервере), либо чётко документировать разницу в UI.

## Продолжение и история проведения

Карточка `GET /admin/tournaments/{tournamentId}` открывает сохранённое проведение по ID события. При повторном запуске сервер возвращает существующее проведение. После завершения доступна ссылка на его результаты.

`POST /api/king-of-court/rounds/{roundId}/reset` очищает счёт указанного текущего раунда и отменяет соответствующие начисления. Корты, составы пар и результаты предыдущих раундов сохраняются. Старый маршрут `POST /api/king-of-court/tournaments/{kingId}/rollback` отвечает 409 и требует обновить страницу.

`GET /api/king-of-court/tournaments/{kingId}/state` возвращает `conductVersion`. Клиент передаёт её как `expectedConductVersion` при подтверждении действий. Устаревшая версия даёт 409. Повтор изменения с тем же заголовком `Idempotency-Key` (UUID организатора в пределах турнира) не применяется повторно.

История и восстановление находятся на `/admin/tournaments/{tournamentId}/conduct-history`. Подтверждение восстановления отправляет `POST /admin/tournaments/{tournamentId}/conduct-history/{versionId}/restore` с текущей версией из формы. Доступ ограничен правами управления событием. Полный перезапуск сохраняет контрольную точку с прежними раундами, кортами, парами и результатами.

### Дополнительные очки

Публичный рейтинг отдаёт `matchPoints` и `additionalPoints` с суммой и разбивкой по этапам. Итог равен очкам за матчи, бонусу за корт и ручной сумме. Для завершённого проведения используется отдельный административный маршрут редактирования результата.

Координатор управляет записями по `/admin/tournaments/{tournamentId}/additional-points`. Для завершённого турнира используется `/admin/tournaments/{tournamentId}/finished-results/additional-points`. `GET` отдаёт форму и журнал. `POST` создаёт запись, `POST /admin/tournaments/{tournamentId}/additional-points/{id}` меняет её. `POST /admin/tournaments/{tournamentId}/additional-points/{id}/cancel` отменяет запись. Для записи требуются ключ `Idempotency-Key`, версия `expectedConductVersion` и проверка прав на турнир.


## LFPT-0903: публичный live snapshot UI v2

`GET /api/public/events/{eventId}/live` — типизированный снимок King of Court, индивидуального Americano или Team Playoff. `GET /api/public/king-of-court/{kingId}/live` — проверяемый alias текущего KoC. Оба разрешают анонимный GET/HEAD, отвечают `Cache-Control: no-store`. Нулевой/некорректный ID — 422; отсутствующий/неактивный/BORRADOR event — 404 независимо от роли. SOLO_POR_ENLACE доступен по прямой ссылке. Мобильный контракт и прежние URL сохраняются.

Контракт и ошибки: [public-live.md](public-live.md). Новый топик `/topic/public/live/{eventId}` передаёт только invalidation; прежние `/topic/tournament/{kingId}` и `/topic/team-playoff/{eventId}` сохраняют payload. Публичный снимок не содержит контактов игроков, внутренних заметок или аудита. Административные мутации не меняются.

## Компактный административный рейтинг

В пультах индивидуальных форматов итог расположен сразу после имени. До 900 px показываются место, игрок и итог, остальные показатели и прежние действия раскрываются в строке. Бонус за корт есть только в King of Court. Дополнительная статистика Americano сохраняется в подробностях. Обновление не пересоздаёт редактор корректировок и сохраняет раскрытые строки. Рейтинг и история находятся рядом только от 1600 px; иначе история ниже. Публичная таблица показывает весь состав: только место, имя и итог на любой ширине; уровень и сторона в рейтинге не выводятся. Все показатели и этапы ручных очков доступны раскрытием. Исходные строки присутствуют в серверном HTML. Управляющих действий, редактора и служебных комментариев в публичном режиме нет; расчёт и права сохраняются. См. [спецификацию](../../specs/features/LFPT-1401-compact-individual-ranking.md).
