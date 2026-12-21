# API: Турниры — `/api/tournaments`

Источники ожидаемых соперников Team Playoff: `GET /api/public/events/{eventId}/playoff-opponents` и `GET /api/admin/tournaments/{eventId}/playoff-opponents`. Первый использует PublicLiveAccess (активное событие вне черновика), второй — текущие роли проведения и проверку конкретного турнира. Оба возвращают `Cache-Control: no-store` и один `PlayoffOpponentSources`: `waiting` и `transitions`, общее пояснение `reason`/`pendingMatchIds` при незавершённой квалификации. `CONFIRMED` — сохранённая связь, `PRELIMINARY` — изменяемый прогноз без записи, `UNKNOWN` — отсутствие источника. Источник включает ID/номер/этап/статус/корт/команды; отдельные destinationMatchId/destinationSlot/destinationCourt относятся к 1/4. Если участник уже назначен, ожидание отсутствует. Контакты, оплаты и служебные часы не выдаются. [Спецификация](../../specs/features/LFPT-1717-playoff-opponent-sources.md).

**Контроллер:** `TournamentController`  
**Назначение:** CRUD-операции над турнирами. Read-эндпоинты публичные, write — только для `SUPER_ADMIN` / `ORGANIZER`.

---

## Модель данных `TournamentDto`

| Поле | Тип | Описание |
|------|-----|----------|
| `id` | Long | ID турнира |
| `clubId` | Long | ID клуба |
| `ownerId` | Long | ID владельца/организатора |
| `clubNombre` | String | Название клуба (denormalized) |
| `clubDireccion` | String | Адрес клуба (denormalized) |
| `nombre` | String | Название турнира |
| `fechaInicio` | LocalDate | Дата начала |
| `horaInicio` | LocalTime | Время начала |
| `duracion` | String | Продолжительность (строка) |
| `generoFormato` | GenderFormat | MASCULINO / FEMENINO / MIXTO |
| `categoriaNivel` | String | Категория уровня (free text) |
| `tipo` | TournamentType | BRACKET / KING_OF_COURT / AMERICANO / TEAM_AMERICANO |
| `modalidad` | Modalidad | SINGLES / DOUBLES |
| `cupoMax` | Integer | Максимум участников |
| `precio` | BigDecimal | Взнос |
| `moneda` | String | Валюта (ARS, etc.) |
| `estado` | TournamentStatus | BORRADOR / REGISTRO_ABIERTO / EN_CURSO / FINALIZADO / CANCELADO |
| `deadlineCancelacion` | LocalDateTime | Дедлайн отмены регистрации, заданный администратором (может быть `null`) |
| `cancellationDeadlineFormatted` | String | Дедлайн отмены (LFPT-0662): индивидуальный, если задан, иначе "старт − 24ч" — тот же, что реально проверяет `Tournament.canCancelRegistration()`, отформатирован `dd/MM/yyyy HH:mm` |
| `infoDetallada` | String | Подробное описание |
| `contactoOrganizador` | String | Контакт организатора |
| `faqUrl` | String | Ссылка на FAQ |
| `inscritosActuales` | Integer | Текущее кол-во подтверждённых участников |
| `disponibles` | Integer | Свободных мест |
| `waitlistCount` | Integer | Кол-во в листе ожидания |

---

## GET `/api/tournaments` — Все турниры

**Аутентификация:** Не требуется (публичный).

Возвращает все турниры без фильтрации.

**Response 200 OK**: `List<TournamentDto>`

### Замечания (ревью)

> **[PERFORMANCE]** Нет пагинации. При большом числе турниров вернёт всё.  
> **[MINOR]** Непонятно, включает ли этот список удалённые (`isActive=false`) турниры — нужно явно проверить в `TournamentService.getAllTournaments()`.

---

## GET `/api/tournaments/upcoming` — Предстоящие турниры

**Аутентификация:** Не требуется.

Возвращает турниры с открытой регистрацией / в будущем.

**Response 200 OK**: `List<TournamentDto>`

---

## GET `/api/tournaments/{id}` — Турнир по ID

**Аутентификация:** Не требуется.

**Path param:** `id` — Long  
**Response 200 OK**: `TournamentDto`  
**Response 404 Not Found**

---

## GET `/api/tournaments/club/{clubId}` — Турниры клуба

**Аутентификация:** Не требуется.

**Path param:** `clubId` — Long  
**Response 200 OK**: `List<TournamentDto>`

---

## GET `/api/tournaments/status/{status}` — Турниры по статусу

**Аутентификация:** Не требуется.

**Path param:** `status` — `TournamentStatus` enum:  
`BORRADOR` | `REGISTRO_ABIERTO` | `EN_CURSO` | `FINALIZADO` | `CANCELADO`

**Response 200 OK**: `List<TournamentDto>`

---

## GET `/api/tournaments/search` — Поиск турниров

**Аутентификация:** Не требуется.

### Параметры запроса

| Param | Тип | Описание |
|-------|-----|----------|
| `clubId` | Long | Фильтр по клубу |
| `genero` | GenderFormat | MASCULINO / FEMENINO / MIXTO |
| `nivel` | String | Уровень (текст) |
| `tipo` | TournamentType | BRACKET / KING_OF_COURT / AMERICANO / TEAM_AMERICANO |
| `estado` | TournamentStatus | Статус турнира |

Все параметры опциональны.

**Response 200 OK**: `List<TournamentDto>`

---

## POST `/api/tournaments` — Создать турнир

**Аутентификация:** `ROLE_SUPER_ADMIN` или `ROLE_ORGANIZER`.

### Алгоритм

1. Извлекает `Owner` из `Authentication.getPrincipal()`.
2. Валидирует тело запроса (`@Valid`).
3. Делегирует в `TournamentService.createTournament(dto, owner.getId())`.

### Контракт

**Request body** `application/json`: `TournamentDto` (без `id`, `inscritosActuales`, `disponibles`, `waitlistCount`)

**Response 200 OK**: созданный `TournamentDto` с присвоенным `id`

### Замечания (ревью)

> **[MINOR]** Возвращает `200 OK` вместо `201 Created` для операции создания ресурса. По REST-стандарту должно быть `201` с заголовком `Location`.

---

## PUT `/api/tournaments/{id}` — Обновить турнир

**Аутентификация:** `ROLE_SUPER_ADMIN` или `ROLE_ORGANIZER`.

### Алгоритм

1. Извлекает `Owner`.
2. `TournamentService.updateTournament()` — проверяет, является ли owner владельцем турнира (если не `SUPER_ADMIN`).

**Response 200 OK**: обновлённый `TournamentDto`  
**Response 404 Not Found**: турнир не найден

---

## PATCH `/api/tournaments/{id}/status` — Изменить статус

**Аутентификация:** `ROLE_SUPER_ADMIN` или `ROLE_ORGANIZER`.

**Query param:** `status` — `TournamentStatus`

**Response 200 OK**: `TournamentDto` с новым статусом  
**Response 404 Not Found**

### Замечания (ревью)

> **[закрыто, сверено с кодом 2026-10-16]** Вызывается перегрузка `updateTournamentStatus(id, status, updatedBy, owner)` — второй `owner.getId()` это `updatedBy`, не дубль.

---

## DELETE `/api/tournaments/{id}` — Удалить турнир

**Аутентификация:** `ROLE_SUPER_ADMIN` или `ROLE_ORGANIZER`.

### Алгоритм

1. Если не `SUPER_ADMIN` — проверяет, что `tournament.ownerId == owner.getId()`.
2. Если нет — выбрасывает `SecurityException` → `GlobalExceptionHandler` отвечает 403 (issue #125).
3. Вызывает `TournamentService.deleteTournament(id)`.

**Response 204 No Content**: удалён  
**Response 404 Not Found**: не найден

### Замечания (ревью)

> **[закрыто, сверено с кодом 2026-10-16]** `SecurityException` перехватывает `GlobalExceptionHandler` (403).

> **[MINOR]** Дублирование авторизационной логики в контроллере: проверка `owner.getId() == tournament.ownerId` должна быть в сервисе.

---

## GET `/api/tournaments/my` — Мои турниры

**Аутентификация:** `ROLE_SUPER_ADMIN` или `ROLE_ORGANIZER`.

Возвращает турниры, созданные текущим владельцем. `SUPER_ADMIN` видит все.

**Response 200 OK**: `List<TournamentDto>`

### POST /admin/tournaments/{id}/test-status

Только SUPER_ADMIN, с CSRF. Параметр `testTournament` включает или снимает отметку тестового турнира; такие мероприятия исключаются из рейтинга Elo. После сохранения возвращает на административную страницу турнира. Не меняет состав и результаты.

### GET и POST `/admin/tournaments/{tournamentId}/finished-results/data`

HTTP редактора принадлежит `padel-web`. Bootstrap связывает запрос с организатором, применяет сценарий коррекции и возвращает прежние статусы и сообщения.

Для управляющего завершённым турниром. `GET` возвращает данные редактора и версию проведения. `POST` сохраняет подтверждённое исправление с ожидаемой версией. Конфликт возвращает 409.
