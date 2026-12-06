# API: Americano — `/api/tournaments/americano`

**Контроллер:** `AmericanoApiController`  
**Назначение:** Управление турнирами формата Americano и Team Americano: регистрация, инициализация, раунды, матчи, рейтинг, завершение.

---

Реализации портов чтения таблицы, записи позиций и завершения турнира находятся в `padel-persistence`. [Хранение Americano](../modular-monolith/phase-6/americano-storage.md)

## Форматы

| Тип | Описание |
|-----|----------|
| **Americano** | Индивидуальный: все играют со всеми, партнёры меняются |
| **Team Americano** | Командный: пары фиксированы, раунды меняются соперники |
| **Full Americano** | Математически полный граф пар (все комбинации) |
| **Flex Americano** | Приближённый граф (когда Full невозможен из-за числа игроков/раундов) |

Алгоритм выбирается через `AmericanoConfigDto.generationMode` (AUTO / FULL / FLEX), результат проверяется постфактум (`AmericanoService.verifyFormat`), независимо от запрошенного режима.

**Генератор расписания** (LFPT-0749) — `AmericanoScheduleEngine` (чистый класс без Spring/JPA, `service/americano/`), не часть `AmericanoService`:
- Партнёрские пары — методом круга (round-robin 1-factorization), когда весь турнир играет каждый раунд без bye (`N` кратно 4 и `N <= courts*4`) — математическая гарантия нулевых повторов партнёров на полном цикле `N-1` раундов. Иначе (bye неизбежен) — минимальное по весу совершенное паросочетание по накопленной истории (без такой гарантии).
- Группировка партнёрских пар в матчи (кто кому соперник) и назначение кортов — отдельные шаги, оба решаются точным битмаск-ДП (минимальное паросочетание/назначение по истории соперников/кортов), а не жадным или случайным перебором. Строится несколько кандидатов расписания, выбирается лучший по разбросу встреч соперников и сериям на одном корте.
- Результат проверяет `AmericanoScheduleValidator` (тоже чистый класс): обязательные условия (раунд/матч корректен) — нарушение бросает `InvalidStateException`, расписание не сохраняется.

---

## РЕГИСТРАЦИЯ

### POST `/{tournamentId}/register/{playerId}`

**Кто вызывает:** Организатор через UI тест-управления или API.  
**Аутентификация:** `@PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN', 'ORGANIZER', 'CLUB_ADMIN')")` (сверено с кодом 2026-10-16).

Регистрирует игрока `playerId` на турнир `tournamentId`.

**Response 200 OK**: `TournamentRegistrationDto`

### Замечания (ревью)

> **[SECURITY — закрыто, сверено с кодом 2026-10-16]** `@PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN', 'ORGANIZER', 'CLUB_ADMIN')")`. Исходное замечание: Нет авторизации — любой пользователь может зарегистрировать любого игрока на любой турнир. Нужен `@PreAuthorize("hasAnyRole('SUPER_ADMIN','ORGANIZER')")` или проверка что `playerId == currentUser.id`.

---

### DELETE `/{tournamentId}/cancel/{playerId}`

**Аутентификация:** `@PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN', 'ORGANIZER', 'CLUB_ADMIN')")` + проверка доступа к клубу турнира.

**Query param:** `reason` (необязательный)

Отменяет регистрацию игрока.

**Response 200 OK**: пустое тело

### Замечания (ревью)

> **[SECURITY — закрыто, сверено с кодом 2026-10-16]** `@PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN', 'ORGANIZER', 'CLUB_ADMIN')")`. Исходное замечание: Нет авторизации — любой может отменить регистрацию любого игрока.

---

## ИНИЦИАЛИЗАЦИЯ

Инициализация Americano — только form-POST в `AmericanoViewController` (`/tournaments/americano/initialize` и др., см. `domain-overview.md` § 8); REST-эндпоинта `POST /{tournamentId}/initialize` нет (сверено 2026-10-16).

### GET `/{tournamentId}/initialized`

Проверяет, был ли турнир инициализирован.

**Response 200 OK**: `true` / `false`

---

## РАУНДЫ

### GET `/{tournamentId}/rounds`

Список всех раундов турнира.

**Response 200 OK**: `List<AmericanoRoundDto>`

### AmericanoRoundDto

```json
{
  "id": 1,
  "tournamentId": 10,
  "roundNumber": 1,
  "status": "PENDING|IN_PROGRESS|COMPLETED",
  "pointsPerMatch": 32,
  "matches": [...]
}
```

---

### GET `/rounds/{roundId}`

Один раунд по ID.

**Response 200 OK**: `AmericanoRoundDto`

---

### POST `/rounds/{roundId}/start`

**Аутентификация:** `@PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN', 'ORGANIZER', 'CLUB_ADMIN')")` + проверка доступа к клубу турнира.

Запускает раунд, меняет статус на `IN_PROGRESS`.

**Response 200 OK**: `AmericanoRoundDto`

### Замечания (ревью)

> **[закрыто, сверено с кодом 2026-10-16]** `@PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN', 'ORGANIZER', 'CLUB_ADMIN')")`; роль `ADMIN` существует (`OwnerRole.ADMIN`, v1.38).

---

### POST `/rounds/{roundId}/complete`

**Аутентификация:** Аналогично `/start`.

Завершает раунд, меняет статус на `COMPLETED`.

**Response 200 OK**: `AmericanoRoundDto`

---

## МАТЧИ

### GET `/{tournamentId}/matches`

Все матчи турнира.

**Response 200 OK**: `List<AmericanoMatchDto>`

### AmericanoMatchDto

```json
{
  "id": 1,
  "roundId": 1,
  "courtNumber": 1,
  "team1Players": [playerId1, playerId2],
  "team2Players": [playerId3, playerId4],
  "team1Score": 15,
  "team2Score": 10,
  "status": "PENDING|IN_PROGRESS|COMPLETED"
}
```

---

### GET `/rounds/{roundId}/matches`

Матчи конкретного раунда.

**Response 200 OK**: `List<AmericanoMatchDto>`

---

### GET `/matches/{matchId}`

Один матч по ID.

**Response 200 OK**: `AmericanoMatchDto`

---

### POST `/matches/{matchId}/result`

**Кто вызывает:** Организатор (ввод счёта).  
**Аутентификация:** `@PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN', 'ORGANIZER', 'CLUB_ADMIN')")` + проверка доступа к клубу турнира.

### Контракт

**Request body** `application/json`:
```json
{
  "team1Score": 15,
  "team2Score": 10
}
```
(поле `matchId` устанавливается из path param, переопределяет тело)

**Response 200 OK**: `AmericanoMatchDto` с обновлёнными очками

### Замечания (ревью)

> **[SECURITY — закрыто, сверено с кодом 2026-10-16]** `@PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN', 'ORGANIZER', 'CLUB_ADMIN')")`. Исходное замечание: Нет авторизации — любой может ввести результат любого матча.

---

### GET `/{tournamentId}/players/{playerId}/matches`

Матчи конкретного игрока в турнире.

**Response 200 OK**: `List<AmericanoMatchDto>`

---

## РЕЙТИНГ И СТАТИСТИКА

### GET `/{tournamentId}/ranking`

**Query params:**
- `sortBy` (по умолчанию: `score`) — поле сортировки
- `ascending` (по умолчанию: `false`) — направление

**Response 200 OK**: `AmericanoRankingDto`

```json
{
  "tournamentId": 10,
  "players": [
    {
      "playerId": 1,
      "playerName": "Juan Pérez",
      "totalScore": 120,
      "gamesPlayed": 8,
      "wins": 5,
      "position": 1
    }
  ]
}
```

---

### GET `/{tournamentId}/ranking/simple`

**Query params:**
- `sortBy` (по умолчанию: `score`)
- `sortDirection` (по умолчанию: `DESC`)

Упрощённый список без агрегатов.

**Response 200 OK**: `List<AmericanoPlayerDto>`

---

### GET `/{tournamentId}/players/{playerId}/stats`

Статистика конкретного игрока.

**Response 200 OK**: `AmericanoPlayerDto`

---

### GET `/{tournamentId}/players/count`

Количество активных (не выбывших) игроков.

**Response 200 OK**: `Integer`

---

## УПРАВЛЕНИЕ ИГРОКАМИ

### POST `/{tournamentId}/players/{playerId}/dropout`

**Аутентификация:** `hasRole('ADMIN') or @securityService.isTournamentOrganizer(#tournamentId)` — та же проблема с `ADMIN`.

Помечает игрока как выбывшего (dropout). Игрок больше не участвует в розыгрыше, но его результаты сохраняются.

**Request body** `application/json` (`AmericanoDropoutDto`):
```json
{
  "reason": "Травма (опционально)"
}
```

**Response 200 OK**: пустое тело

---

## ЗАВЕРШЕНИЕ ТУРНИРА

### POST `/{tournamentId}/finish`

**Аутентификация:** `hasRole('ADMIN') or ...` — та же проблема.

**Query params:** `sortBy`, `ascending`

Завершает турнир, формирует финальный рейтинг.

**Response 200 OK**: `AmericanoRankingDto` — финальная таблица

---

## ДОПОЛНИТЕЛЬНЫЕ

### PUT `/rounds/{roundId}/points-limit`

**Аутентификация:** `@PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN', 'ORGANIZER', 'CLUB_ADMIN')")` + проверка доступа к клубу турнира.

Изменяет лимит очков в раунде (только до начала раунда).

**Request body** `application/json`:
```json
{
  "pointsPerMatch": 15 | 21 | 24 | 32 | 40
}
```

**Response 200 OK**: пустое тело  
**Response 400**: `"Invalid points limit"` (если значение не из разрешённого списка)

### Замечания (ревью)

> **[MINOR]** Допустимые значения (15, 21, 24, 32, 40) захардкожены в контроллере. Лучше вынести в `enum` или конфигурацию.

> **[SECURITY — закрыто, сверено с кодом 2026-10-16]** `@PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN', 'ORGANIZER', 'CLUB_ADMIN')")`. Исходное замечание: Нет авторизации.

---

## Общие замечания по Americano API

> **[BUG — КРИТИЧНО]** `hasRole('ADMIN')` в `@PreAuthorize` никогда не срабатывает — такой роли нет. Нужно заменить на `hasAnyRole('SUPER_ADMIN','ORGANIZER')` во всех эндпоинтах, где используется этот паттерн.

> **[SECURITY — закрыто, сверено с кодом 2026-10-16]** `@PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN', 'ORGANIZER', 'CLUB_ADMIN')")`. Исходное замечание: Большинство write-эндпоинтов не имеют авторизации вообще. Нужен систематический аудит всех методов.

> **[DESIGN]** Инициализация (`POST /{tournamentId}/initialize`) — смешение MVC и REST паттернов в одном контроллере. Нужно разделить.

## История проведения

Индивидуальный и парный Americano и Team Playoff используют общий журнал проведения по адресу `/admin/tournaments/{tournamentId}/conduct-history`. Снимки фиксируются в транзакции изменения и содержат расписание, очередь, корты, результаты, начисления и связи сетки. Снимок перед пересборкой позволяет вернуть старую сетку без повторного посева. Для изменения результата, от которого зависит сетка, координатор может выбрать в истории версию до формирования зависимого этапа.

Восстановление добавляет версию и предварительную контрольную точку. Регистрации и платежи не откатываются. При расхождении регистраций восстановление блокируется, при отличии игрового состава перед подтверждением появляется предупреждение.

### Привязка участника завершённого Team Playoff

`GET /tournaments/team-playoff/admin/matches/{matchId}/participant/{side}` показывает матч и поиск активных игроков (`query`). `POST` на тот же адрес принимает `expectedName` и либо `playerId`, либо `firstName` и `lastName` для гостя. `side` выбирает пару 1 или 2. Доступ проверяется по матчу, форма записи защищена CSRF.

Операция применима к завершённому матчу квалификации или плей-офф, если счёт сохранён, а второй игрок пары известен по имени и ещё не связан с профилем. При повторе или устаревшем составе форма сообщает об ошибке. Запись `MATCH_PARTICIPANT` в журнале фиксирует новый ID. Счёт, сетка и регистрации сохраняются. Гостевая карточка и связь с матчем создаются в одной транзакции.

### Дополнительные очки

Публичный рейтинг отдаёт `matchPoints` и `additionalPoints` с суммой и разбивкой по этапам. Итог равен очкам за матчи и ручной сумме. При сортировке по победам победы остаются первым критерием.

Координатор управляет записями по `/admin/tournaments/{tournamentId}/additional-points`. Для завершённого турнира используется `/admin/tournaments/{tournamentId}/finished-results/additional-points`. `GET` отдаёт форму и журнал. `POST` создаёт запись, `POST /admin/tournaments/{tournamentId}/additional-points/{id}` меняет её. `POST /admin/tournaments/{tournamentId}/additional-points/{id}/cancel` отменяет запись. Для записи требуются ключ `Idempotency-Key`, версия `expectedConductVersion` и проверка прав на турнир.


## LFPT-0903: публичный live snapshot UI v2

`GET /api/public/events/{eventId}/live` — типизированный снимок King of Court, индивидуального Americano или Team Playoff. `GET /api/public/king-of-court/{kingId}/live` — проверяемый alias текущего KoC. Оба разрешают анонимный GET/HEAD, отвечают `Cache-Control: no-store`. Нулевой/некорректный ID — 422; отсутствующий/неактивный/BORRADOR event — 404 независимо от роли. SOLO_POR_ENLACE доступен по прямой ссылке. Мобильный контракт и прежние URL сохраняются.

Контракт и ошибки: [public-live.md](public-live.md). Новый топик `/topic/public/live/{eventId}` передаёт только invalidation; прежние `/topic/tournament/{kingId}` и `/topic/team-playoff/{eventId}` сохраняют payload. Публичный снимок не содержит контактов игроков, внутренних заметок или аудита. Административные мутации не меняются.


## Структурированная история отмен — LFPT-0900

[Контекст, совместимость API, версия заявки, права и ограничения](registration-cancellation.md). Текущая регистрационная строка и платежи сохраняются; событие отмены не стирается при повторной записи. Существующие входы используют общий переход в той же транзакции, письма — после commit. REST-контракт кабинета описан в [Моих мероприятиях](account.md#мои-мероприятия).


## Круговой Team Americano

Парное мероприятие AMERICANO_TEAMS (и ранее созданное AMERICANO/DOBLES) может запускаться через `POST /tournaments/team-americano/initialize`: tournamentId, courts (1–10), scoringMode POINTS/SETS, pointsPerMatch (1–1000 для POINTS). В SETS допустимы 6:0–6:5. Уже запущенное проведение нельзя переключить на другой вариант. Добавленные вручную подтверждённые пары переиспользуются без дублирования.

`POST /tournaments/team-americano/api/round-robin/{id}/additional` принимает JSON team1Id, team2Id, courtNumber, nullable placementStart, label (до 80 символов), UUID requestId. Возможен после полного круга. Места не пересекаются, команды не участвуют в нескольких матчах за места, занятые корт/команда отклоняются. Повтор с тем же requestId возвращает сохранённую встречу. Результаты дополнительных раундов PLACEMENT не входят в круговую статистику.

`POST /tournaments/team-americano/api/round-robin/matches/{id}/result`: JSON team1Score/team2Score. Для матчей за места ничья запрещена. Оба действия требуют CSRF, роль координатора и владение мероприятием (SUPER_ADMIN/ADMIN сохраняют общий доступ). Ошибки бизнес-правил — локализованный ProblemDetail 409, неизвестный ресурс — 404.

Существующий ranking JSON дополнен scoringMode, courts, pointsPerMatch, roundRobinComplete, additionalMatches и finalRanking. Последние два списка не содержат контактов. Круговые rounds отделены от дополнительных; финальная таблица учитывает результаты вручную назначенных встреч. Завершение доступно после всех результатов, без обязательного финала. Nullable scoringMode у старых раундов читается как POINTS. Миграция v1.81 добавляет поля без изменения сохранённых результатов, история захватывает их вместе с раундами/матчами.

На административной и публичной круговой странице у каждого раунда отображаются отдыхающие пары с постоянным номером и составом. Они определяются по идентификаторам основных игроков пар, отсутствующих в сохранённых матчах раунда. Внесение результатов не меняет отдых; при меньшем количестве кортов строк может быть несколько, при полном занятии команд — ни одной. Контакты не выводятся.

Публичные круговые раунды раскрыты по умолчанию, включая завершённые. Составы и счета расположены двумя компактными строками; действия организатора отсутствуют. В SETS таблица выводит место, пару, победы и разницу геймов в порядке критериев; выигранные геймы убраны из основных столбцов. Дополнительное правило личных встреч поясняется под заголовком. POINTS сохраняет свои столбцы.
В SETS порядок круговой таблицы: победы, общая разница геймов, затем победы и разница геймов только во встречах группы с равными первыми двумя показателями. Дополнительные и несохранённые матчи исключены. Полное равенство даёт общее место (1, 1, 3); номер пары служит только для стабильного порядка строк. Выигранные геймы не являются следующим критерием. Сравнение выполняется по актуальным сохранённым матчам при чтении и после исправлений. POINTS не меняет порядок.

## Компактный административный рейтинг

В пультах индивидуальных форматов итог расположен сразу после имени. До 900 px показываются место, игрок и итог, остальные показатели и прежние действия раскрываются в строке. Бонус за корт есть только в King of Court. Дополнительная статистика Americano сохраняется в подробностях. Обновление не пересоздаёт редактор корректировок и сохраняет раскрытые строки. Рейтинг и история находятся рядом только от 1600 px; иначе история ниже. Публичная таблица показывает весь состав: только место, имя и итог на любой ширине; уровень и сторона в рейтинге не выводятся. Все показатели и этапы ручных очков доступны раскрытием. Исходные строки присутствуют в серверном HTML. Управляющих действий, редактора и служебных комментариев в публичном режиме нет; расчёт и права сохраняются. См. [спецификацию](../../specs/features/LFPT-1401-compact-individual-ranking.md).

## Безопасное распределение Team Playoff

| Метод | URL | Назначение |
|---|---|---|
| GET | `/tournaments/team-playoff/api/{tournamentId}/qual-safety` | Проверка firstId/secondId: safe, repeat, affectedTeams (номера команд), reason; действующие права управления |
| POST | `/tournaments/team-playoff/api/matches/{matchId}/confirm-pair` | Явное закрепление предложенного состава; approvedOverride/overrideReason для исключения |

Создание и очередь квалификации дополнительно принимают approvedOverride и overrideReason. Проверка глобального остатка повторяется под блокировкой турнира; отказ 409. Court-board.scheduling содержит serverTime и ожидания команд (currentSeconds nullable, maximumSeconds, totalSeconds, since, reason). Рекомендация содержит mixed; оба DTO команды — время ожидания. Queue содержит team1WaitingSeconds/team2WaitingSeconds отдельно от возраста пары. Early-playoff принимает overrideReason, возвращает consequences (пары, которые станут повторными), manualStatus=remainder. При неизвестном/ограниченном расчёте положительного доказательства нет. Подробности: [спецификация](../../specs/features/LFPT-1520-team-playoff-scheduling.md).

## Информационные связи сетки Team Playoff

GET `/api/public/events/{eventId}/playoff-opponents` и GET `/api/admin/tournaments/{eventId}/playoff-opponents` сохраняют прежний допуск. `matches` содержит публичные данные всех матчей плей-офф и счёт; `transitions` — связи до финала; `direct` — фактические или предварительные места прямого прохода. Исторический переход выводится только по однозначному ID победителя и слоту соседнего этапа. Чтение не сохраняет назначения. [Правила](../../specs/features/LFPT-1740-playoff-bracket-links.md).

Интерфейс связей использует `playoff-bracket.js` в публичной схеме и административном обзоре. Порядок — по переходам, кеш позиций не зависит от корта и счёта. До 768 px отображается плотный список выбранного этапа с переключателями; выбор хранится в sessionStorage, связанные матчи открывают нужный этап. Экспорт включает все этапы. Реальные формы остаются в пульте; переход к ним не отправляет результат. Сохранение масштаба/панорамирования, выбранного этапа и черновика проверяет расширенный PlayoffOpponentBrowserTest. [Отображение](../../specs/features/LFPT-1741-playoff-bracket-layout.md).


### Виды связанной сетки

Серверный снимок используется без изменений. Публичная сетка и административный обзор переключаются между общей схемой и просмотром по этапам на любой ширине. Явный выбор и этап хранятся в sessionStorage отдельно по URL снимка; обновление данных их сохраняет. Карточки показывают счёт у каждой пары, прямой проход под ней и короткие стрелки с доступными именами. Административные формы остаются отдельными. Переключение не отправляет POST; полный экспорт не зависит от выбранного вида. Спецификация: [LFPT-1761](../../specs/features/LFPT-1761-playoff-bracket-views.md).

### Телевизионный просмотр Team Playoff

- `GET /api/public/events/{eventId}/television` — согласованный публичный снимок `TelevisionSnapshot`: `live`, `category`, `gender`, `courts`, `bracket`, `pollSeconds=10`. `live.queue` содержит только встречи с двумя определёнными командами и `pairingConfirmed=true`; прежний live API не меняется. `Cache-Control: no-store`; read-only REPEATABLE_READ. Контактов/оплат/служебных комментариев нет.
- `GET /tournaments/team-playoff/{eventId}/tv` — вход в TV выбранного события, без авторизации для публично читаемого мероприятия. До установки UI возвращает обычную страницу результатов.
- Доступ — прежний `PublicLiveAccess`: SOLO_POR_ENLACE читается по прямому адресу; черновик/неактивное событие 404, неверный ID 422, неподдерживаемое проведение 409. POST не поддерживается. Существующие live API и подсчёт не меняются.
