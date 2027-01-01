# Архитектура базы данных — padel-core-service

> **СУБД:** PostgreSQL 15  
> **Версия схемы:** v1.116

## Цена и история Cancha Abierta

Миграция v1.108 создаёт четыре таблицы без изменения прежних регистраций и платежей.
Миграция v1.109 добавляет published: API настроек сохраняет новые версии как
черновики (false), не меняя опубликованное предложение. Прежние конфигурации
сохраняют публикацию. settings читает последнюю версию, configuration — опубликованную.
Миграция v1.110 добавляет отдельные персональные публикации: точная версия только
для одного игрока и канала TELEGRAM, без изменения общего published.

| Таблица | Колонки и назначение |
|---|---|
| `cancha_booking_configurations` | PK `event_id/revision`; `enabled` с DEFAULT false, `percentage`, ровно одно из `hours_before/ends_at`; `channels`, `tariff_codes`, `actor_id`, `created_at`. Настройки каждой версии неизменяемы, FK на мероприятие |
| `cancha_booking_tariffs` | PK `event_id/revision/code`; `duration_minutes`, `amount`, `currency`, `active`; FK на версию конфигурации. Использованный код сохраняется при отключении тарифа |
| `cancha_booking_pilot_publications` | PK `event_id/player_id/revision`; FK на точную версию настроек, `actor_id`, `published_at`. Последний опубликованный факт одного игрока применяется только к TELEGRAM; новый черновик не меняет его |
| `cancha_booking_cycles` | PK `registration_id/registration_version`; `event_id`, `player_id`, `registered_at`, `starts_at`, `channel`, `status`; снимок `tariff_code/duration_minutes/standard_amount/currency/discount_percentage/discount_amount/final_amount/configuration_revision/early_booking/offer_deadline`; `fixed_at` NULL у предварительной цены резерва, `cancelled_at` NULL у действующего цикла |
| `cancha_booking_history` | PK `id`; FK `registration_id/registration_version` на цикл; `action`, `occurred_at`, `starts_at` на момент действия, `status`, полный снимок цены с теми же колонками, `cancellation_event_id` только для CANCELLED. Отмена ссылается на канонический прежний журнал |

Моменты — TIMESTAMPTZ, денежные суммы — NUMERIC(10,2), процент — NUMERIC(5,2).
Проверяется равенство standard_amount − discount_amount = final_amount.
Каналы: WEB, TELEGRAM, ORGANIZER, UNKNOWN. Действия: REGISTERED, OBSERVED,
PROMOTED, MOVED_TO_RESERVE, PRICE_FIXED, CANCELLED. Индексы по событию/времени
цикла и регистрационной строке/версии/ID события истории. FK на текущую регистрацию,
профиль и событие у циклов нет: удаление текущего состава не стирает историю.
Старые циклы автоматически не восстанавливаются. У OBSERVED значение registered_at
остаётся NULL: прежнее локальное время без достоверной зоны не превращается в
выдуманный абсолютный момент; новый факт REGISTERED требует известного времени.
[Контракт](early-booking.md).

`player_telegram_booking_steps` хранит наблюдаемые шаги и исходы записи через бота:
технический ID игрока, тип шага, причину, время и ключ дедупликации. Callback хранится
только как SHA-256; успех имеет ключ регистрация/версия цикла. FK на текущий состав
нет, удаление заявки не переписывает использование. Прежняя история не переносится;
успех записывается атомарно с новым `player_telegram_booking_facts`.

Журнал `player_telegram_booking_facts` хранит успешные оформления через бота по
регистрационной строке и cancellationVersion. Отдельные факты сохраняются после
отмены/удаления состава и используются только для административных агрегатов;
контактов и Telegram ID в журнале нет. Новая миграция не меняет прежние регистрации.

Локализованные кампании: v1.96 добавляет `text_es/text_ru/text_en` (TEXT NOT NULL, пустое значение у прежних кампаний) и `message_locale/message_text` в `telegram_campaign_recipients`. Подготовка фиксирует язык профиля и полный текст каждого адресата; очередь, восстановление и retry используют снимок. Старые строки без снимка используют прежний общий текст. Новая схема не переписывает данные существующих кампаний.

Общий вход Telegram: v1.93 добавляет `player_telegram_onboarding`: UUID, уникальный user_id, равный ему chat_id, уникальный SHA-256 token_hash, expires_at, nullable player_id FK, locale и completed. Один запрос на Telegram, срок 10 минут; истёкшие удаляются при выдаче нового. Кандидат фиксируется POST сайта, связь — только callback исходного Telegram. Прежняя транзакционная блокировка связей сериализует завершение, персональные ссылки, /stop и WhatsApp.
> **Миграции:** Liquibase (YAML), файлы в `padel-persistence/src/main/resources/db/changelog/versions/`
>
> **ddl-auto:** создание и изменение схемы выполняет Liquibase. Hibernate использует `none` или проверку `validate` по среде.

Модуль `padel-persistence` владеет JPA-сущностями, JDBC-адаптерами и схемой. `padel-bootstrap` подключает одну PostgreSQL, один persistence context и главный changelog. Остальные модули работают со снимками и портами из `padel-application`. Обновление JAR сохраняет идентификаторы и classpath-пути changeset. [Архитектура модулей](modular-monolith/target-architecture.md), [возврат приложения](ui-v2-release.md#ручное-восстановление)

---

Миграция v1.88 сохраняет нормализацию телефонов, но квалифицирует вызов
`public.player_claim_phone_argentina` внутри `public.player_claim_phone`.
Это позволяет pg_restore создать индекс `idx_player_claim_phone` при ограниченном
search_path. Новых таблиц/колонок нет; прежние JAR совместимы. SQL rollback
сохраняет безопасную квалификацию функции, не возвращая дефект восстановления.

## Содержание

1. [Обзор доменов](#1-обзор-доменов)
2. [Схема связей (ERD)](#2-схема-связей-erd)
3. [Пользователи и авторизация](#3-пользователи-и-авторизация)
   - [player_padel_db](#player_padel_db)
   - [owners_db](#owners_db)
   - [password_reset_tokens_db](#password_reset_tokens_db)
4. [Клубы](#4-клубы)
   - [club_db](#club_db)
5. [Турниры и регистрации](#5-турниры-и-регистрации)
   - [tournaments_db](#tournaments_db)
   - [tournament_registrations_db](#tournament_registrations_db)
   - [payments_db](#payments_db)
6. [Рейтинг и матчи (bracket)](#6-рейтинг-и-матчи-bracket)
   - [matches_db](#matches_db)
   - [ranking_db](#ranking_db)
7. [King of Court](#7-king-of-court)
   - [tournament_king_of_court_db](#tournament_king_of_court_db)
   - [king_of_court_round_db](#king_of_court_round_db)
   - [king_of_court_court_db](#king_of_court_court_db)
   - [court_players_db](#court_players_db)
   - [court_teams_db](#court_teams_db)
   - [king_of_court_player_stats_db](#king_of_court_player_stats_db)
   - [king_of_court_match_result_db](#king_of_court_match_result_db)
8. [Americano](#8-americano)
   - [americano_rounds_db](#americano_rounds_db)
   - [americano_matches_db](#americano_matches_db)
   - [americano_players_db](#americano_players_db)
   - [americano_teams_db](#americano_teams_db)
8a. [Служебные таблицы](#8a-служебные-таблицы)
   - [telegram_pipeline_state_db](#telegram_pipeline_state_db)
9. [Справочник enum-значений](#9-справочник-enum-значений)
10. [Ключевые бизнес-правила и ограничения](#10-ключевые-бизнес-правила-и-ограничения)
11. [История миграций](#11-история-миграций)

---

## 1. Обзор доменов

Ниже основные группы общей схемы PostgreSQL. Порты и адаптеры отвечают за их прикладные границы.

| Домен | Таблицы | Описание |
|-------|---------|----------|
| **Пользователи** | `player_padel_db`, `owners_db`, `password_reset_tokens_db` | Два типа пользователей: игроки и администраторы |
| **Клубы** | `club_db` | Площадки, где проводятся турниры |
| **Турниры** | `tournaments_db`, `tournament_registrations_db`, `payments_db` | Ядро системы: создание, регистрация, оплата |
| **Bracket / Рейтинг** | `matches_db`, `ranking_db` | Матчи плей-офф и накопленный рейтинг игроков |
| **King of Court** | 7 таблиц (`tournament_king_of_court_db`, `king_of_court_*`, `court_players_db`, `court_teams_db`) | Отдельный формат турнира с поротным перемещением |
| **Americano** | 4 таблицы `americano_*` | Форматы Americano, Team Americano и плей-офф |
| **Служебные** | `telegram_pipeline_state_db` | Выключатель Telegram-входа в конвейер |

---

## 2. Схема связей (ERD)

Схема показывает связи основных игровых таблиц. Служебные таблицы, маркетинговая атрибуция, снимки и очереди описаны отдельно ниже.

```
player_padel_db ──────────────────────────────────────────────────────────┐
  │                                                                        │
  │ 1:N  tournament_registrations_db  N:1  tournaments_db  N:1  club_db   │
  │        │                                                               │
  │        │ 1:N  payments_db                                              │
  │                                                                        │
  │ 1:1  ranking_db                                                        │
  │                                                                        │
  │ 1:N  password_reset_tokens_db                                          │
  │                                                                        │
  │  [King of Court]                                                       │
  │  tournaments_db ──1:1── tournament_king_of_court_db                   │
  │                              │                                         │
  │                              ├─1:N── king_of_court_round_db            │
  │                              │           │                             │
  │                              │           └─1:N── king_of_court_court_db│
  │                              │                       │                 │
  │                              │                       ├─M:N── player_padel_db (court_players_db)
  │                              │                       └─1:1── king_of_court_match_result_db
  │                              │                                   └─ winner1/2, loser1/2 → player_padel_db
  │                              └─1:N── king_of_court_player_stats_db    │
  │                                          └─ player → player_padel_db  │
  │                                                                        │
  │  [Americano]                                                           │
  │  tournaments_db ──1:N── americano_rounds_db                           │
  │                              └─1:N── americano_matches_db             │
  │                                          └─ team1/2_player1/2 → player_padel_db
  │                                                                        │
  │  tournaments_db ──1:N── americano_players_db → player_padel_db        │
  │  tournaments_db ──1:N── americano_teams_db → player1/2 → player_padel_db
  │                                                                        │
owners_db ────────────────────────────────────────────────────────────────┘
  (created_by в tournament_db, club_db — денормализованный FK на owners_db.id)
```

---

## 3. Пользователи и авторизация

### `player_padel_db`

JPA-владелец профиля и контактных запросов находится в `padel-persistence`. Регистрации, рейтинг, Americano и King of Court используют прежние FK на эту таблицу. При объединении гостя JDBC-адаптер меняет ссылки в исходных строках в транзакции сценария объединения.

Основная таблица зарегистрированных игроков. Реализует `UserDetails` Spring Security с ролью `ROLE_PLAYER`.

| Колонка | Тип | Nullable | По умолчанию | Описание |
|---------|-----|----------|--------------|----------|
| `id` | `BIGSERIAL` | NOT NULL | auto | PK |
| `nombre` | `VARCHAR(100)` | NOT NULL | — | Имя |
| `apellido` | `VARCHAR(100)` | NOT NULL | — | Фамилия |
| `email` | `VARCHAR(150)` | NOT NULL | — | Уникальный, используется как логин |
| `telefono` | `VARCHAR(20)` | NULL | — | Телефон. Для регистрации на турнир нужен `+54` или Telegram |
| `telegram_username` | `VARCHAR(64)` | NULL | — | Ник в Telegram (без `@`), уникальный (v1.41) |
| `telegram_chat_id` | `BIGINT` | NULL | — | Chat id из `/start` боту — для личных DM-напоминаний |
| `password_hash` | `VARCHAR(255)` | NOT NULL | — | BCrypt-хэш пароля |
| `fecha_registro` | `TIMESTAMP` | NOT NULL | now() | Дата создания аккаунта (immutable) |
| `fecha_actualizacion` | `TIMESTAMP` | NULL | — | Дата последнего обновления |
| `email_confirmado` | `BOOLEAN` | NOT NULL | `false` | Флаг подтверждения email |
| `fecha_confirmacion_email` | `TIMESTAMP` | NULL | — | Когда подтвердил email |
| `codigo_confirmacion` | `VARCHAR(50)` | NULL | — | Временный токен подтверждения, обнуляется после подтверждения |
| `activo` | `BOOLEAN` | NOT NULL | `true` | Мягкая деактивация аккаунта |
| `oauth2_user` | `BOOLEAN` | NOT NULL | `false` | `true` — вошёл через Google OAuth2 |
| `provider` | `VARCHAR(50)` | NULL | — | OAuth2-провайдер (`google`) |
| `password_changed_at` | `TIMESTAMP` | NULL | — | Момент последней смены пароля |
| `nivel_jugador` | `VARCHAR(20)` | NOT NULL | `SIN_ESPECIFICAR` | Уровень игрока (enum `Nivel`; NOT NULL с v1.44) |
| `playing_side` | `VARCHAR(8)` | NULL | — | LEFT/RIGHT/EITHER, отсутствие ответа отдельно |
| `playing_side_prompt_after` | `TIMESTAMPTZ` | NULL | — | Следующий показ опроса для аккаунта |
| `preferred_locale` | `VARCHAR(5)` | NULL | `es` | Язык писем (`es`/`ru`/`en`) |

**Индексы / ограничения:**
- `UNIQUE (email)`
- Аккаунт считается активным (`isEnabled()`) только если `activo = true AND email_confirmado = true`

---

### `owners_db`

Учётные записи администраторов и организаторов. Таблицу и назначения площадок хранит `OwnerEntity` в `padel-persistence`. При входе `OwnerUserService` создаёт отдельный `Owner` для Spring Security с ролью из поля `role`.

| Колонка | Тип | Nullable | По умолчанию | Описание |
|---------|-----|----------|--------------|----------|
| `id` | `BIGSERIAL` | NOT NULL | auto | PK |
| `email` | `VARCHAR(255)` | NOT NULL | — | Уникальный логин |
| `password` | `VARCHAR(255)` | NOT NULL | — | BCrypt-хэш |
| `organization_name` | `VARCHAR(120)` | NULL | — | Отображаемое название организации |
| `first_name` | `VARCHAR(255)` | NOT NULL | — | Имя |
| `last_name` | `VARCHAR(255)` | NOT NULL | — | Фамилия |
| `phone` | `VARCHAR(255)` | NULL | — | Телефон |
| `role` | `VARCHAR(30)` | NOT NULL | `ORGANIZER` | Роль (enum `OwnerAccount.Role`) |
| `created_at` | `TIMESTAMP` | NOT NULL | now() | Дата создания |
| `updated_at` | `TIMESTAMP` | NOT NULL | now() | Дата обновления |
| `last_login_at` | `TIMESTAMP` | NULL | — | Последний вход |
| `is_active` | `BOOLEAN` | NOT NULL | `true` | Активен ли аккаунт |
| `club_id` | `BIGINT` | NULL | — | Клуб `CLUB_ADMIN` (без FK, как `tournaments_db.club_id`); доступ только к турнирам этого клуба (LFPT-375/376) |

**Индексы / ограничения:**
- `UNIQUE (email)`

---


Коллекция назначенных площадок хранится отдельно в `owner_club_access_db` со ссылкой `owner_id`, не в строке аккаунта.

### `owner_club_access_db`

Назначенные площадки клубного аккаунта. Составной ключ (`owner_id`, `club_id`), ссылка `owner_id` на `owners_db` с каскадным удалением. Миграция v1.79 переносит прежний непустой `owners_db.club_id` для CLUB_ADMIN. Колонка `owners_db.club_id` сохраняется как совместимая одиночная привязка и синхронизируется при назначении.

Назначения разрешают создание/перенос мероприятия на площадку. Управление существующим мероприятием определяется `tournament.owner_id`, не совпадением площадки. Изменение назначений не меняет автора турнира.

### `password_reset_tokens_db`

Одноразовые токены для сброса пароля игроков.

| Колонка | Тип | Nullable | Описание |
|---------|-----|----------|----------|
| `id` | `BIGSERIAL` | NOT NULL | PK |
| `token` | `VARCHAR(255)` | NOT NULL | Уникальный токен сброса |
| `player_id` | `BIGINT` | NOT NULL | FK → `player_padel_db.id` |
| `expiry_date` | `TIMESTAMP` | NOT NULL | Дата истечения токена |
| `used` | `BOOLEAN` | NOT NULL | `false` если ещё не использован |
| `created_at` | `TIMESTAMP` | NOT NULL | Дата создания |
| `updated_at` | `TIMESTAMP` | NULL | Дата обновления |

**Индексы / ограничения:**
- `UNIQUE (token)`

---

## 4. Клубы

### `club_db`

Площадки для проведения турниров.

| Колонка | Тип | Nullable | По умолчанию | Описание |
|---------|-----|----------|--------------|----------|
| `id` | `BIGSERIAL` | NOT NULL | auto | PK |
| `nombre` | `VARCHAR(255)` | NOT NULL | — | Название клуба (уникальное) |
| `direccion` | `VARCHAR(500)` | NULL | — | Адрес |
| `zona_ciudad` | `VARCHAR(100)` | NULL | — | Район / город |
| `telefono_contacto` | `VARCHAR(50)` | NULL | — | Контактный телефон |
| `email_contacto` | `VARCHAR(255)` | NULL | — | Контактный email |
| `mapa_url` | `VARCHAR(500)` | NULL | — | Ссылка на Google Maps |
| `website_url` | `VARCHAR(500)` | NULL | — | Сайт клуба |
| `descripcion` | `TEXT` | NULL | — | Описание |
| `logo_url` | `VARCHAR(500)` | NULL | — | Ссылка на логотип |
| `created_at` | `TIMESTAMP` | NOT NULL | now() | Дата создания |
| `updated_at` | `TIMESTAMP` | NOT NULL | now() | Дата обновления |
| `created_by` | `BIGINT` | NULL | — | ID владельца (owners_db), создавшего клуб |
| `is_active` | `BOOLEAN` | NOT NULL | `true` | Мягкое удаление |

**Индексы / ограничения:**
- `UNIQUE (nombre)`

---

## 5. Турниры и регистрации

### `tournaments_db`

| Колонка | Тип | Nullable | Описание |
|---------|-----|----------|----------|
| `team_waiting_start_at` | `TIMESTAMP` | NULL | Плановый старт, зафиксированный при начале проведения Team Playoff |
| `team_waiting_finished_at` | `TIMESTAMP` | NULL | Окончание проведения для остановки ожидания |

`americano_final_order` хранит итоговый порядок индивидуального Americano. У старых турниров значение может отсутствовать.

`tournament_social_packages` хранит по одному комплекту на турнир. В строке находятся версия, время, автор, режим, две подписи и JPG по слотам. Удаление турнира каскадно удаляет комплект.


Центральная таблица системы. Хранит все форматы турниров.

| Колонка | Тип | Nullable | По умолчанию | Описание |
|---------|-----|----------|--------------|----------|
| `id` | `BIGSERIAL` | NOT NULL | auto | PK |
| `club_id` | `BIGINT` | NOT NULL | — | FK → `club_db.id` |
| `nombre` | `VARCHAR(255)` | NOT NULL | — | Название турнира |
| `fecha_inicio` | `DATE` | NOT NULL | — | Дата начала |
| `hora_inicio` | `TIME` | NOT NULL | — | Время начала |
| `duracion` | `VARCHAR(50)` | NULL | — | Продолжительность (свободный текст) |
| `duration_minutes` | `INTEGER` | NULL | — | Точная длительность для календаря; CHECK > 0, приоритет над свободным текстом |
| `time_zone` | `VARCHAR(100)` | NOT NULL | `America/Argentina/Buenos_Aires` | IANA-зона мероприятия; проверяется в настройках |
| `genero_formato` | `VARCHAR(20)` | NOT NULL | — | Формат по полу: `MASCULINO` / `FEMENINO` / `MIXTO` |
| `categoria_nivel` | `VARCHAR(30)` | NULL | — | Уровень игроков (enum `Nivel`) |
| `tipo` | `VARCHAR(20)` | NOT NULL | — | Тип турнира (enum `TournamentType`) |
| `modalidad` | `VARCHAR(20)` | NOT NULL | — | Режим: `DOBLES` / `INDIVIDUAL` |
| `cupo_max` | `INTEGER` | NOT NULL | — | Максимальное количество участников |
| `precio` | `DECIMAL(10,2)` | NOT NULL | — | Взнос |
| `moneda` | `VARCHAR(10)` | NOT NULL | `ARS` | Валюта (ISO 4217, ARS по умолчанию) |
| `estado` | `VARCHAR(30)` | NOT NULL | `REGISTRO_ABIERTO` | Статус (enum `TournamentStatus`) |
| `deadline_cancelacion` | `TIMESTAMP` | NULL | — | Дедлайн отмены регистрации. Если NULL — автоматически за 24 ч до старта |
| `info_detallada` | `TEXT` | NULL | — | Подробное описание турнира |
| `contacto_organizador` | `VARCHAR(100)` | NOT NULL | — | Legacy-контакт; после явного сохранения — канонический телефон |
| `organizer_name` | `VARCHAR(160)` | NULL | — | Имя контактного лица |
| `organizer_phone` | `VARCHAR(20)` | NULL | — | Проверенный телефон E.164 |
| `organizer_country` | `VARCHAR(2)` | NULL | — | ISO-страна номера |
| `organizer_contact_original` | `TEXT` | NULL | — | Первоначальный контакт до исправления, задаётся сервером |
| `payment_instructions` | `TEXT` | NULL | — | Реквизиты оплаты для конкретного мероприятия |
| `pair_terms_version` | `INTEGER` | NOT NULL | `1` | Текущая версия условий парного Americano |
| `faq_url` | `VARCHAR(500)` | NULL | — | Ссылка на FAQ |
| `created_at` | `TIMESTAMP` | NOT NULL | now() | Дата создания |
| `updated_at` | `TIMESTAMP` | NOT NULL | now() | Дата обновления |
| `created_by` | `BIGINT` | NULL | — | ID создателя (owners_db) |
| `is_active` | `BOOLEAN` | NOT NULL | `true` | Мягкое удаление |
| `is_test_tournament` | `BOOLEAN` | NOT NULL | `false` | Тестовое мероприятие исключено из рейтинга Elo (v1.80) |
| `owner_id` | `BIGINT` | NULL | — | ID владельца-организатора |
| `pair_reminder_sent_at` | `TIMESTAMP` | NULL | — | Когда ушло email-напоминание за 5 ч до старта парного турнира; не NULL — повторно не шлётся (LFPT-437) |
| `start_reminder_sent_at` | `TIMESTAMP` | NULL | — | То же для индивидуальных форматов (AMERICANO, KING_OF_COURT) и Cancha Abierta (LFPT-443) |
| `mostrar_nivel` | `BOOLEAN` | NOT NULL | `false` | Показывать уровень игроков в публичном списке участников (LFPT-483) |
| `mostrar_participantes` | `BOOLEAN` | NOT NULL | `true` | Показывать основной состав и резерв в публичной карточке мероприятия; независимо от видимости турнира |
| `visibilidad` | `VARCHAR(30)` | NOT NULL | `PUBLICO` | Видимость (enum `TournamentVisibility`): `SOLO_POR_ENLACE` — нет в списках, доступен по ссылке `/torneo/{id}` |

---

### `tournament_registrations_db`

| Колонка | Тип | Nullable | Описание |
|---------|-----|----------|----------|
| `attended_at` | `TIMESTAMP` | NULL | Первая отметка прихода игрока; повтор сохранения не меняет время |
| `partner_attended_at` | `TIMESTAMP` | NULL | Первая отметка прихода гостевого напарника |


Регистрации игроков на турниры. Поддерживает как одиночную, так и парную регистрацию.

| Колонка | Тип | Nullable | По умолчанию | Описание |
|---------|-----|----------|--------------|----------|
| `id` | `BIGSERIAL` | NOT NULL | auto | PK |
| `tournament_id` | `BIGINT` | NOT NULL | — | FK → `tournaments_db.id` |
| `player_id` | `BIGINT` | NOT NULL | — | FK → `player_padel_db.id` (главный игрок) |
| `registration_date` | `TIMESTAMP` | NOT NULL | now() | Дата регистрации |
| `queued_at` | `TIMESTAMP` | NULL | — | Время заявки в очереди парного турнира |
| `replacement_search` | `BOOLEAN` | NOT NULL | false | Игрок в основе включил поиск замены |
| `status` | `VARCHAR(20)` | NOT NULL | — | Статус регистрации (enum `RegistrationStatus`) |
| `position` | `INTEGER` | NULL | — | Позиция в основном составе |
| `partner_id` | `BIGINT` | NULL | — | FK → `player_padel_db.id` (партнёр-участник сайта) |
| `cancellation_version` | `BIGINT` | NOT NULL | `0` | Версия перехода в отмену, сохраняется при повторной записи |
| `cancellation_date` | `TIMESTAMP` | NULL | — | Дата отмены |
| `cancellation_reason` | `VARCHAR(255)` | NULL | — | Причина отмены |
| `waitlist_position` | `INTEGER` | NULL | — | Позиция в листе ожидания |
| `notified_about_vacancy` | `BOOLEAN` | NULL | — | Получил ли уведомление об освободившемся месте |
| `invitation_expires_at` | `TIMESTAMP` | NULL | — | Дедлайн подтверждения приглашения из лейста ожидания (5 мин) |
| `invitation_attempts` | `INTEGER` | NOT NULL | `0` | Счётчик попыток приглашения (максимум 2, затем CANCELLED) |
| `waitlist_confirmation_token` | `VARCHAR(64)` | NULL | — | Одноразовый токен ссылки `/waitlist/confirm` вместо угадываемого id (issue #194), индекс |
| `updated_at` | `TIMESTAMP` | NULL | — | Дата последнего обновления |
| `is_active` | `BOOLEAN` | NOT NULL | `true` | Мягкое удаление |
| `attended` | `BOOLEAN` | NOT NULL | `false` | Игрок явился на турнир |
| `partner_attended` | `BOOLEAN` | NOT NULL | `false` | Отдельная явка текстового гостевого партнёра |
| `participation_confirmed` | `BOOLEAN` | NOT NULL | `false` | Участие подтверждено организатором |
| `is_double_registration` | `BOOLEAN` | NOT NULL | `false` | Флаг парной регистрации |
| `main_player_id` | `BIGINT` | NULL | — | ID инициатора парной регистрации |
| `pair_booking_id` | `UUID` | NULL | — | Постоянный ID заявки пары; у старых записей может отсутствовать до сверки |
| `pair_booked_by` | `BIGINT` | NULL | — | Неизменяемый ID игрока, оформившего пару; у организаторских и старых заявок требует уточнения |
| `pair_terms_version` | `INTEGER` | NULL | — | Версия условий: 0 — прежние правила, NULL — ещё не классифицирована |
| `pair_terms_accepted_at` | `TIMESTAMP` | NULL | — | Время явного принятия новой версии |
| `pair_terms_accepted_by` | `BIGINT` | NULL | — | Аккаунт, принявший условия |
| `pair_terms_price_per_player` | `DECIMAL(10,2)` | NULL | — | Снимок цены за игрока |
| `pair_terms_currency` | `VARCHAR(10)` | NULL | — | Снимок валюты |
| `pair_terms_free_until` | `TIMESTAMP` | NULL | — | Снимок границы бесплатной отмены |
| `pair_terms_late_fraction` | `DECIMAL(5,4)` | NULL | — | Доля стоимости пары при поздней отмене |
| `partner_first_name` | `VARCHAR(255)` | NULL | — | Имя незарегистрированного партнёра |
| `partner_last_name` | `VARCHAR(255)` | NULL | — | Фамилия незарегистрированного партнёра |
| `partner_phone` | `VARCHAR(255)` | NULL | — | Телефон незарегистрированного партнёра |
| `partner_email` | `VARCHAR(255)` | NULL | — | Email незарегистрированного партнёра |
| `partner_telegram` | `VARCHAR(255)` | NULL | — | Telegram-юзернейм незарегистрированного партнёра (LFPT-0687) |
| `partner_registration_token` | `VARCHAR(255)` | NULL | — | Токен подтверждения для второго игрока — легаси-путь для записей, созданных до LFPT-0687 (с неё пара без аккаунта регистрируется сразу, без ожидания подтверждения) |
| `partner_token_expiry` | `TIMESTAMP` | NULL | — | Дата истечения токена партнёра |
| `share_contacts` | `BOOLEAN` | NOT NULL | `false` | Соло-регистрация: согласие показать контакты другим ищущим пару |
| `solo_reminder_sent` | `BOOLEAN` | NOT NULL | `false` | Соло-регистрация: напоминание добавить партнёра отправлено |
| `pair_proposer_reg_id` | `BIGINT` | NULL | — | Регистрация игрока, предложившего объединиться в пару (`SOLO_SEARCH`) |
| `late_arrival` | `BOOLEAN` | NOT NULL | `false` | Опоздал к началу индивидуального турнира — штраф −10 к результату (LFPT-443) |
| `final_reminder_sent` | `BOOLEAN` | NOT NULL | `false` | Отправлено повторное напоминание за 3ч до старта (резервная заявка без партнёра) (LFPT-0668) |
| `partner_action_token` | `VARCHAR(64)` | NULL | — | Токен self-service действий из email (подтвердить/отменить) для резервной заявки без партнёра (LFPT-0668) |

При обработке напоминания `JpaSoloRegistrationReminders` блокирует турнир и повторно читает заявку. Для финального письма он сохраняет существующий `partner_action_token` или присваивает новый. Каждому виду напоминания соответствует своя отметка отправки.

**Флоу статусов регистрации:**

```
Одиночная:
  → CONFIRMED          — основной состав
  → WAITLIST           — лист ожидания
  → CANCELLED          — отменён (сам или после 2 неответов)

Парная:
  PARTNER_INVITED      — партнёр приглашён (незарегистрированный)
  PENDING_PARTNER      — ожидаем подтверждения зарегистрированного партнёра
  PAIR_REGISTERED      — оба игрока подтверждены
  → CONFIRMED          — после завершения парной регистрации

Соло на парный турнир:
  SOLO_ADD_LATER       — добавит партнёра позже (напоминание, затем SOLO_EXPIRED)
  SOLO_SEARCH          — ищет пару через сайт (предложения пары, автосведение)
  SOLO_EXPIRED         — срок добавления партнёра истёк
```

---

### `payments_db`

Платежи за регистрацию. Один платёж привязан к одной регистрации; возможно несколько попыток (повторная оплата после FAILED).

| Колонка | Тип | Nullable | По умолчанию | Описание |
|---------|-----|----------|--------------|----------|
| `id` | `BIGSERIAL` | NOT NULL | auto | PK |
| `registration_id` | `BIGINT` | NOT NULL | — | FK → `tournament_registrations_db.id` |
| `pair_booking_id` | `UUID` | NULL | — | ID заявки на момент создания платежа; не меняется при замене игрока |
| `amount` | `DECIMAL(10,2)` | NOT NULL | — | Сумма |
| `currency` | `VARCHAR(10)` | NOT NULL | `ARS` | Валюта (ISO 4217, поддерживает USDT и др.) |
| `status` | `VARCHAR(20)` | NOT NULL | `PENDING` | Статус (enum `PaymentStatus`) |
| `payment_method` | `VARCHAR(30)` | NULL | — | Способ оплаты (enum `PaymentMethod`) |
| `payment_date` | `TIMESTAMP` | NULL | — | Дата успешного платежа |
| `transaction_id` | `VARCHAR(100)` | NULL | — | ID транзакции платёжного провайдера |
| `payment_provider` | `VARCHAR(50)` | NULL | — | Провайдер (MercadoPago, Stripe, …) |
| `notes` | `TEXT` | NULL | — | Комментарии / причина возврата |
| `created_by` | `BIGINT` | NULL | — | Кто создал/подтвердил платёж |
| `created_at` | `TIMESTAMP` | NOT NULL | now() | Дата создания записи |
| `updated_at` | `TIMESTAMP` | NOT NULL | now() | Дата обновления |
| `is_active` | `BOOLEAN` | NOT NULL | `true` | Мягкое удаление |

---

### `pair_replacement_notices_db`

Входящие уведомления для прежнего партнёра после замены оформителем. Адаптер `registration.JdbcPairReplacementNotices` в `padel-persistence` создаёт запись в транзакции изменения состава. Хранятся идентификаторы адресата и турнира, название турнира, имена оформителя и нового игрока, а также время отметки о прочтении.

### `pair_cancellations_db`

Фиксирует подтверждённый расчёт полной отмены по принятой версии условий. Одна запись на `booking_id`.
Сохраняются `tournament_id`, `cancelled_by`, `cancelled_at`, `terms_version`, `currency`, `obligation`,
`already_paid`, `remaining_due`, `refundable`, имена участников и отметку неявки.
Организатор может зафиксировать оплаченную замену с её ID и временем подтверждения.

### `pair_booker_reviews_db`

Журнал проверки оформителя прежней заявки. Поля: `booking_id`, `tournament_id`, `player_id`, `reviewed_by` и `reviewed_at`.

## 6. Рейтинг и матчи (bracket)

### `matches_db`

Матчи одиночной и парной классической сетки. JPA-сущность и репозиторий находятся в `padel-persistence`. [Хранение сетки](modular-monolith/phase-6/bracket-match-storage.md)

| Колонка | Тип | Nullable | По умолчанию | Описание |
|---------|-----|----------|--------------|----------|
| `id` | `BIGSERIAL` | NOT NULL | auto | PK |
| `tournament_id` | `BIGINT` | NOT NULL | — | FK → `tournaments_db.id` |
| `ronda` | `INTEGER` | NOT NULL | — | Номер раунда (1 = первый раунд, 4 = финал) |
| `partido_numero` | `INTEGER` | NOT NULL | — | Номер матча в раунде |
| `tipo` | `VARCHAR(20)` | NOT NULL | — | `INDIVIDUAL` / `PAREJAS` |
| `player1_id` | `BIGINT` | NULL | — | FK → `player_padel_db.id` |
| `player2_id` | `BIGINT` | NULL | — | FK → `player_padel_db.id` |
| `player3_id` | `BIGINT` | NULL | — | FK → `player_padel_db.id` (пары: 2-й игрок команды 1) |
| `player4_id` | `BIGINT` | NULL | — | FK → `player_padel_db.id` (пары: 2-й игрок команды 2) |
| `equipo1_nombre` | `VARCHAR(255)` | NULL | — | Отображаемое название команды 1 |
| `equipo2_nombre` | `VARCHAR(255)` | NULL | — | Отображаемое название команды 2 |
| `set1_equipo1` / `set1_equipo2` | `INTEGER` | NULL | — | Счёт первого сета |
| `set2_equipo1` / `set2_equipo2` | `INTEGER` | NULL | — | Счёт второго сета |
| `set3_equipo1` / `set3_equipo2` | `INTEGER` | NULL | — | Счёт третьего сета |
| `super_set_equipo1` / `super_set_equipo2` | `INTEGER` | NULL | — | Супер тай-брейк |
| `ganador_id` | `BIGINT` | NULL | — | ID победителя |
| `perdedor_id` | `BIGINT` | NULL | — | ID проигравшего |
| `puntos_equipo1` / `puntos_equipo2` | `INTEGER` | NULL | — | Итоговые очки команды |
| `estado` | `VARCHAR(20)` | NOT NULL | `PROGRAMADO` | Статус матча (enum `MatchStatus`) |
| `fecha_programada` | `TIMESTAMP` | NULL | — | Запланированное время |
| `fecha_inicio` | `TIMESTAMP` | NULL | — | Фактическое начало |
| `fecha_fin` | `TIMESTAMP` | NULL | — | Фактическое завершение |
| `cancha` | `VARCHAR(50)` | NULL | — | Номер / название корта |
| `arbitro` | `VARCHAR(255)` | NULL | — | Судья |
| `observaciones` | `TEXT` | NULL | — | Наблюдения |
| `created_by` | `BIGINT` | NULL | — | Создатель записи |
| `created_at` | `TIMESTAMP` | NOT NULL | now() | — |
| `updated_at` | `TIMESTAMP` | NOT NULL | now() | — |
| `is_active` | `BOOLEAN` | NOT NULL | `true` | — |

---

### `ranking_db`

Накопленный рейтинг игрока по всем турнирам. Один ряд на игрока (`1:1` с `player_padel_db`). JPA-сущность и репозиторий принадлежат `padel-persistence`. `JpaClassicRankings` реализует прикладной порт `ClassicRankings`. [Чтение и запись рейтинга](modular-monolith/phase-6/remaining-storage.md#классический-рейтинг-игроков)

| Колонка | Тип | Nullable | По умолчанию | Описание |
|---------|-----|----------|--------------|----------|
| `id` | `BIGSERIAL` | NOT NULL | auto | PK |
| `player_id` | `BIGINT` | NOT NULL | — | FK → `player_padel_db.id` (уникальный) |
| `puntos` | `INTEGER` | NOT NULL | — | Накопленные очки |
| `torneos_jugados` | `INTEGER` | NOT NULL | — | Количество сыгранных турниров |
| `torneos_ganados` | `INTEGER` | NOT NULL | — | Количество выигранных турниров |
| `partidos_ganados` | `INTEGER` | NOT NULL | — | Победы в матчах |
| `partidos_perdidos` | `INTEGER` | NOT NULL | — | Поражения в матчах |
| `sets_ganados` | `INTEGER` | NOT NULL | — | Выигранных сетов |
| `sets_perdidos` | `INTEGER` | NOT NULL | — | Проигранных сетов |
| `nivel_actual` | `VARCHAR(10)` | NULL | — | Текущий уровень игрока |
| `posicion_actual` | `INTEGER` | NULL | — | Текущая позиция в рейтинге |
| `posicion_anterior` | `INTEGER` | NULL | — | Позиция в предыдущем расчёте |
| `mejor_posicion` | `INTEGER` | NULL | — | Лучшая позиция за всё время; NULL — ещё не было (DEFAULT 0 убран в v1.54) |
| `rachas_actual` | `INTEGER` | NULL | — | Текущая серия побед |
| `rachas_maxima` | `INTEGER` | NULL | — | Максимальная серия побед |
| `created_at` | `TIMESTAMP` | NOT NULL | now() | — |
| `updated_at` | `TIMESTAMP` | NOT NULL | now() | — |
| `last_calculated_at` | `TIMESTAMP` | NULL | — | Когда пересчитывался рейтинг |

**Индексы / ограничения:**
- `UNIQUE (player_id)`

---

## 7. King of Court

Формат, где игроки поротно меняются между кортами по результатам. Real-time обновления через WebSocket `/topic/king-of-court/{tournamentId}`.

```
tournament_king_of_court_db
  └── 1:N king_of_court_round_db
              └── 1:N king_of_court_court_db
                          ├── M:N player_padel_db  (через court_players_db)
                          ├── 1:N court_teams_db → player1/2 → player_padel_db
                          └── 1:1 king_of_court_match_result_db
  └── 1:N king_of_court_player_stats_db
```

---

### `tournament_king_of_court_db`

Конфигурация King of Court турнира. Один к одному с `tournaments_db`.

| Колонка | Тип | Nullable | По умолчанию | Описание |
|---------|-----|----------|--------------|----------|
| `id` | `BIGSERIAL` | NOT NULL | auto | PK |
| `tournament_id` | `BIGINT` | NOT NULL | — | FK → `tournaments_db.id` (уникальный) |
| `max_courts` | `INTEGER` | NOT NULL | `5` | Максимальное количество кортов |
| `calibration_rounds` | `INTEGER` | NOT NULL | `3` | Калибровочные раунды (без подъёма/спуска) |
| `current_round` | `INTEGER` | NOT NULL | `0` | Текущий номер раунда |
| `is_active` | `BOOLEAN` | NOT NULL | `false` | Турнир запущен |
| `is_finished` | `BOOLEAN` | NOT NULL | `false` | Турнир завершён |
| `youtube_link` | `VARCHAR(500)` | NULL | — | Ссылка на трансляцию |
| `started_at` | `TIMESTAMP` | NULL | — | Время старта |
| `finished_at` | `TIMESTAMP` | NULL | — | Время завершения |
| `created_at` | `TIMESTAMP` | NOT NULL | now() | — |
| `updated_at` | `TIMESTAMP` | NOT NULL | now() | — |

---

### `king_of_court_round_db`

Один раунд (все корты играют одновременно).

| Колонка | Тип | Nullable | По умолчанию | Описание |
|---------|-----|----------|--------------|----------|
| `id` | `BIGSERIAL` | NOT NULL | auto | PK |
| `tournament_king_id` | `BIGINT` | NOT NULL | — | FK → `tournament_king_of_court_db.id` |
| `round_number` | `INTEGER` | NOT NULL | — | Порядковый номер раунда |
| `is_completed` | `BOOLEAN` | NOT NULL | `false` | Все корты сыграли |
| `created_at` | `TIMESTAMP` | NOT NULL | now() | — |
| `completed_at` | `TIMESTAMP` | NULL | — | Время завершения раунда |

---

### `king_of_court_court_db`

Конкретный корт в конкретном раунде.

| Колонка | Тип | Nullable | По умолчанию | Описание |
|---------|-----|----------|--------------|----------|
| `id` | `BIGSERIAL` | NOT NULL | auto | PK |
| `round_id` | `BIGINT` | NOT NULL | — | FK → `king_of_court_round_db.id` |
| `court_number` | `INTEGER` | NOT NULL | — | Номер корта (от 1 до max_courts) |

---

### `court_players_db`

Связующая таблица M:N: какие игроки играли на каком корте.

| Колонка | Тип | Описание |
|---------|-----|----------|
| `court_id` | `BIGINT` | FK → `king_of_court_court_db.id` |
| `player_id` | `BIGINT` | FK → `player_padel_db.id` |

---

### `court_teams_db`

Команда (пара игроков) на конкретном корте в раунде. Сущность `CourtTeam`.

| Колонка | Тип | Nullable | Описание |
|---------|-----|----------|----------|
| `id` | `BIGSERIAL` | NOT NULL | PK |
| `court_id` | `BIGINT` | NOT NULL | FK → `king_of_court_court_db.id` |
| `team_number` | `INTEGER` | NOT NULL | Номер команды на корте (1 или 2) |
| `player1_id` | `BIGINT` | NULL | FK → `player_padel_db.id` |
| `player2_id` | `BIGINT` | NULL | FK → `player_padel_db.id` |

---

### `king_of_court_player_stats_db`

Накопленная статистика игрока в конкретном King of Court турнире.

| Колонка | Тип | Nullable | По умолчанию | Описание |
|---------|-----|----------|--------------|----------|
| `id` | `BIGSERIAL` | NOT NULL | auto | PK |
| `tournament_king_id` | `BIGINT` | NOT NULL | — | FK → `tournament_king_of_court_db.id` |
| `player_id` | `BIGINT` | NOT NULL | — | FK → `player_padel_db.id` |
| `total_points` | `INTEGER` | NOT NULL | `0` | Очки за победы |
| `bonus_points` | `INTEGER` | NOT NULL | `0` | Бонусные очки |
| `games_played` | `INTEGER` | NOT NULL | `0` | Сыгранных матчей |
| `wins` | `INTEGER` | NOT NULL | `0` | Победы |
| `losses` | `INTEGER` | NOT NULL | `0` | Поражения |

---

### `king_of_court_match_result_db`

Результат матча на одном корте в одном раунде. Один к одному с `king_of_court_court_db`.

| Колонка | Тип | Nullable | По умолчанию | Описание |
|---------|-----|----------|--------------|----------|
| `id` | `BIGSERIAL` | NOT NULL | auto | PK |
| `court_id` | `BIGINT` | NOT NULL | — | FK → `king_of_court_court_db.id` (уникальный) |
| `winner1_id` | `BIGINT` | NULL | — | FK → `player_padel_db.id` |
| `winner2_id` | `BIGINT` | NULL | — | FK → `player_padel_db.id` |
| `loser1_id` | `BIGINT` | NULL | — | FK → `player_padel_db.id` |
| `loser2_id` | `BIGINT` | NULL | — | FK → `player_padel_db.id` |
| `winners_score` | `INTEGER` | NOT NULL | — | Счёт победителей |
| `losers_score` | `INTEGER` | NOT NULL | — | Счёт проигравших |
| `created_at` | `TIMESTAMP` | NOT NULL | now() | — |

---

## 8. Americano

Поддерживает три подформата через поля `is_doubles` (раунды) и `tipo` (турнир):

| Подформат | `TournamentType` | Основная сущность |
|-----------|-----------------|-------------------|
| Americano (индивидуальный) | `AMERICANO` | `AmericanoPlayer` |
| Americano (парный) | `AMERICANO` | `AmericanoPlayer` |
| Team Americano | `AMERICANO_TEAMS` | `AmericanoTeam` |

```
tournaments_db
  ├── 1:N americano_rounds_db
  │           └── 1:N americano_matches_db
  ├── 1:N americano_players_db   (для AMERICANO)
  └── 1:N americano_teams_db     (для AMERICANO_TEAMS)
```

---

### `americano_rounds_db`

Раунд Americano турнира. Каждый раунд — все матчи идут параллельно. Раунды, матчи, команды и игроки этого формата имеют общего JPA-владельца в `padel-persistence`. [Хранение Americano](modular-monolith/phase-6/americano-storage.md)

| Колонка | Тип | Nullable | По умолчанию | Описание |
|---------|-----|----------|--------------|----------|
| `id` | `BIGSERIAL` | NOT NULL | auto | PK |
| `tournament_id` | `BIGINT` | NOT NULL | — | FK → `tournaments_db.id` |
| `round_number` | `INTEGER` | NOT NULL | — | Номер раунда |
| `status` | `VARCHAR(20)` | NOT NULL | `PENDING` | `PENDING` / `IN_PROGRESS` / `COMPLETED` / `CANCELLED` |
| `started_at` | `TIMESTAMP` | NULL | — | Время начала |
| `completed_at` | `TIMESTAMP` | NULL | — | Время завершения |
| `points_per_match` | `INTEGER` | NOT NULL | — | Общий пул очков за матч (например, 32) |
| `is_doubles` | `BOOLEAN` | NOT NULL | — | `true` — парный раунд |
| `courts` | `INTEGER` | NULL | — | Количество активных кортов в раунде |
| `note` | `VARCHAR(255)` | NULL | — | Заметка |
| `scoring_mode` | `VARCHAR(16)` | NULL | — | POINTS/SETS; NULL у прежних раундов означает POINTS |
| `phase` | `VARCHAR(20)` | NULL | — | Фаза: `QUALIFICATION` / `PLAYOFF` |
| `created_at` | `TIMESTAMP` | NOT NULL | now() | — |
| `updated_at` | `TIMESTAMP` | NOT NULL | now() | — |

---

### `americano_matches_db`

Один матч в раунде Americano.

| Колонка | Тип | Nullable | По умолчанию | Описание |
|---------|-----|----------|--------------|----------|
| `id` | `BIGSERIAL` | NOT NULL | auto | PK |
| `round_id` | `BIGINT` | NOT NULL | — | FK → `americano_rounds_db.id` |
| `tournament_id` | `BIGINT` | NOT NULL | — | FK → `tournaments_db.id` |
| `match_number` | `INTEGER` | NOT NULL | — | Номер матча в раунде |
| `team1_player1_id` | `BIGINT` | NULL | — | FK → `player_padel_db.id` |
| `team1_player2_id` | `BIGINT` | NULL | — | FK → `player_padel_db.id` (парный) |
| `team2_player1_id` | `BIGINT` | NULL | — | FK → `player_padel_db.id` |
| `team2_player2_id` | `BIGINT` | NULL | — | FK → `player_padel_db.id` (парный) |
| `team1_score` | `INTEGER` | NULL | — | Очки команды 1 |
| `team2_score` | `INTEGER` | NULL | — | Очки команды 2 |
| `placement_start` | `INTEGER` | NULL | — | Первое из двух разыгрываемых мест; NULL — отдельная встреча без назначения мест |
| `round_robin_request_id` | `UUID` | NULL, UNIQUE для непустых | — | Ключ повторной отправки дополнительной встречи |
| `team1_games` | `INTEGER` | NULL | — | Геймы команды 1 (Team Americano сетовый формат) |
| `team2_games` | `INTEGER` | NULL | — | Геймы команды 2 |
| `is_doubles` | `BOOLEAN` | NOT NULL | — | Парный матч |
| `priority` | `BOOLEAN` | NOT NULL | `false` | Play-in (1/8 финала) — запускать как можно раньше |
| `next_match_id` | `BIGINT` | NULL | — | Play-in: матч четвертьфинала, куда сразу проходит победитель |
| `next_match_slot` | `INTEGER` | NULL | — | Play-in: слот (1/2) в `next_match_id` |
| `status` | `VARCHAR(20)` | NOT NULL | `PENDING` | Статус матча |
| `started_at` | `TIMESTAMP` | NULL | — | — |
| `completed_at` | `TIMESTAMP` | NULL | — | — |
| `court_number` | `INTEGER` | NULL | — | Номер корта |
| `note` | `VARCHAR(255)` | NULL | — | Заметка |
| `team1_id` | `BIGINT` | NULL | — | FK → `americano_teams_db.id` (Team Americano) |
| `team2_id` | `BIGINT` | NULL | — | FK → `americano_teams_db.id` |
| `playoff_stage` | `VARCHAR(20)` | NULL | — | Стадия плей-офф: `QUARTER_FINAL`, `SEMI_FINAL`, `FINAL` |
| `playoff_play_started` | `BOOLEAN` | NULL | — | Фактическое начало, отмеченное координатором; NULL для игр без отметки из старой сетки |
| `playoff_pair_changed` | `BOOLEAN` | NULL | — | Состав изменялся; сервер принимает счёт только с указанием обеих команд |
| `created_at` | `TIMESTAMP` | NOT NULL | now() | — |
| `updated_at` | `TIMESTAMP` | NOT NULL | now() | — |

---

В v1.97 добавлены `pairing_confirmed` BOOLEAN NOT NULL DEFAULT FALSE (явно закреплённый состав) и `pairing_override_reason` VARCHAR(500) (причина ручного исключения). Автоматические рекомендации не закрепляются. Существующие queued/completed/started встречи сохраняются закреплёнными.

`team_playoff_first_completion`: `match_id` BIGINT PK, `tournament_id` BIGINT FK tournaments_db ON DELETE CASCADE, `completed_at` TIMESTAMP NOT NULL. Триггер americano_matches_db сохраняет первое достоверное время и восстанавливает его при повторной вставке снимка истории; удаление матча не уничтожает реестр. Исторический NULL не заменяется временем исправления счёта.


### `americano_players_db`

Участник Americano турнира с накопленной статистикой.

| Колонка | Тип | Nullable | По умолчанию | Описание |
|---------|-----|----------|--------------|----------|
| `id` | `BIGSERIAL` | NOT NULL | auto | PK |
| `tournament_id` | `BIGINT` | NOT NULL | — | FK → `tournaments_db.id` |
| `player_id` | `BIGINT` | NOT NULL | — | FK → `player_padel_db.id` |
| `initial_position` | `INTEGER` | NOT NULL | — | Начальная позиция (посев) |
| `current_position` | `INTEGER` | NULL | — | Текущая позиция в рейтинге |
| `status` | `VARCHAR(20)` | NOT NULL | `ACTIVE` | `ACTIVE` / `DROPPED_OUT` / `DISQUALIFIED` / `NO_SHOW` (LFPT-0729) |
| `total_score` | `INTEGER` | NOT NULL | `0` | Сумма набранных очков |
| `matches_played` | `INTEGER` | NOT NULL | `0` | — |
| `matches_won` | `INTEGER` | NOT NULL | `0` | — |
| `matches_lost` | `INTEGER` | NOT NULL | `0` | — |
| `matches_drawn` | `INTEGER` | NOT NULL | `0` | — |
| `points_scored` | `INTEGER` | NOT NULL | `0` | Набранных очков (детально) |
| `points_conceded` | `INTEGER` | NOT NULL | `0` | Пропущенных очков |
| `bye_count` | `INTEGER` | NOT NULL | `0` | Пропущенных раундов |
| `last_bye_round` | `INTEGER` | NULL | — | Последний раунд с bye (для детекции подряд) |
| `unique_partners` | `INTEGER` | NOT NULL | `0` | Уникальных партнёров |
| `unique_opponents` | `INTEGER` | NOT NULL | `0` | Уникальных соперников |
| `dropped_out_at` | `TIMESTAMP` | NULL | — | Когда выбыл |
| `dropped_out_reason` | `VARCHAR(255)` | NULL | — | Причина выбывания |
| `created_at` | `TIMESTAMP` | NOT NULL | now() | — |
| `updated_at` | `TIMESTAMP` | NOT NULL | now() | — |

---

### `americano_teams_db`

| Колонка | Тип | Nullable | Описание |
|---------|-----|----------|----------|
| `waiting_stopped_at` | `TIMESTAMP` | NULL | Фиксированное время снятия/неявки команды; повторная правка оплаты его не меняет |

| Колонка | Тип | Nullable | Описание |
|---------|-----|----------|----------|
| `ready_at` | `TIMESTAMP` | NULL | Сохранённая отметка готовности обоих игроков; неизвестные исторические времена не заполняются |

Фиксированная пара игроков в Team Americano турнире. Статистика накапливается на уровне команды.

| Колонка | Тип | Nullable | По умолчанию | Описание |
|---------|-----|----------|--------------|----------|
| `id` | `BIGSERIAL` | NOT NULL | auto | PK |
| `tournament_id` | `BIGINT` | NOT NULL | — | FK → `tournaments_db.id` |
| `player1_id` | `BIGINT` | NOT NULL | — | FK → `player_padel_db.id` (инициатор) |
| `player2_id` | `BIGINT` | NULL | — | FK → `player_padel_db.id` (партнёр на сайте) |
| `player2_name` | `VARCHAR(200)` | NULL | — | Имя партнёра вне сайта |
| `player2_phone` | `VARCHAR(30)` | NULL | — | Телефон партнёра вне сайта |
| `team_number` | `INTEGER` | NOT NULL | — | Порядковый номер команды |
| `current_position` | `INTEGER` | NULL | — | Текущая позиция |
| `status` | `VARCHAR(20)` | NOT NULL | `ACTIVE` | `ACTIVE` / `DROPPED_OUT` / `DISQUALIFIED` / `NO_SHOW` — «не пришла», исключена из подсчёта квалификации/посева плей-офф (LFPT-0729) |
| `total_score` | `INTEGER` | NOT NULL | `0` | Сумма очков |
| `matches_played` | `INTEGER` | NOT NULL | `0` | — |
| `matches_won` | `INTEGER` | NOT NULL | `0` | — |
| `matches_lost` | `INTEGER` | NOT NULL | `0` | — |
| `matches_drawn` | `INTEGER` | NOT NULL | `0` | — |
| `points_scored` | `INTEGER` | NOT NULL | `0` | — |
| `points_conceded` | `INTEGER` | NOT NULL | `0` | — |
| `sets_won` | `INTEGER` | NOT NULL | `0` | Для сетового формата |
| `sets_lost` | `INTEGER` | NOT NULL | `0` | — |
| `games_won` | `INTEGER` | NOT NULL | `0` | Геймов выиграно |
| `games_lost` | `INTEGER` | NOT NULL | `0` | — |
| `registration_source` | `VARCHAR(20)` | NULL | — | `ONLINE` / `ADMIN` |
| `has_paid` | `BOOLEAN` | NOT NULL | `false` | — |
| `attended` | `BOOLEAN` | NOT NULL | `false` | — |
| `admin_comment` | `VARCHAR(500)` | NULL | — | Заметка администратора |
| `created_at` | `TIMESTAMP` | NOT NULL | now() | — |
| `updated_at` | `TIMESTAMP` | NOT NULL | now() | — |

**Индексы / ограничения:**
- `UNIQUE (tournament_id, player1_id)` — игрок может быть в одной команде на турнир

---

## 8a. Служебные таблицы

### `telegram_pipeline_state_db`

Пауза Telegram-конвейера хранится в строке с `id = 1`, которую создаёт миграция v1.46. Страница `/admin/telegram-pipeline` переключает флаг через порт `TelegramPipelineControl`. Адаптер `JdbcTelegramPipelineControl` обновляет флаг, автора и время одной командой PostgreSQL.

| Колонка | Тип | Nullable | По умолчанию | Описание |
|---------|-----|----------|--------------|----------|
| `id` | `BIGINT` | NOT NULL | auto | PK |
| `paused` | `BOOLEAN` | NOT NULL | `false` | Конвейер на паузе — relay не передаёт сообщения |
| `updated_at` | `TIMESTAMP` | NOT NULL | now() | Момент последнего переключения |
| `updated_by` | `VARCHAR(255)` | NULL | — | Кто переключил (email владельца) |

---

## 9. Справочник enum-значений

### `TournamentType` — тип турнира
| Значение | Описание |
|----------|----------|
| `KING_OF_COURT` | King of Court (поротное движение по кортам) |
| `AMERICANO` | Americano (одиночный или парный, меняются партнёры) |
| `AMERICANO_TEAMS` | Team Americano (фиксированные пары, квалификация + плей-офф) |
| `CANCHA_ABIERTA` | Открытая сетка (bracket) |
| `PADEL_CLINIC` | Клиника (тренировка), без турнирного движка |

### `TournamentStatus` — статус турнира
| Значение | Описание |
|----------|----------|
| `BORRADOR` | Черновик |
| `PUBLICADO` | Опубликован, регистрация ещё не открыта |
| `REGISTRO_ABIERTO` | Открыта регистрация |
| `CERRADO` | Регистрация закрыта, турнир идёт |
| `FINALIZADO` | Завершён |
| `CANCELADO` | Отменён |

### `RegistrationStatus` — статус регистрации
| Значение | Описание |
|----------|----------|
| `CONFIRMED` | Подтверждён, основной состав |
| `WAITLIST` | Лист ожидания |
| `CANCELLED` | Отменён |
| `PARTICIPATED` | Участвовал (архивный) |
| `PENDING_PARTNER` | Парная: ожидание зарегистрированного партнёра |
| `PARTNER_INVITED` | Парная: незарегистрированный партнёр приглашён |
| `PAIR_REGISTERED` | Парная: оба игрока подтверждены |
| `SOLO_ADD_LATER` | Соло на парный турнир: добавит партнёра позже |
| `SOLO_SEARCH` | Соло на парный турнир: ищет пару через сайт |
| `SOLO_EXPIRED` | Соло на парный турнир: срок добавления партнёра истёк |

### `Modalidad` — режим
| Значение | Описание |
|----------|----------|
| `DOBLES` | Парный |
| `INDIVIDUAL` | Одиночный |

### `GenderFormat` — гендерный формат
| Значение | Описание |
|----------|----------|
| `MASCULINO` | Мужской |
| `FEMENINO` | Женский |
| `MIXTO` | Смешанный |

### `Nivel` — уровень игроков
Значения с привязкой к гендерному формату турнира (`Nivel.genderFormat`):

- мужские (`MASCULINO`): `C9`, `C8`, `C7`, `C6`, `C5`, `C4`, `C3`, `C9_C8`, `C8_C7`, `C7_C6`, `C6_C5`, `C5_C4`, `C4_C3`
- женские (`FEMENINO`): `D9`, `D8`, `D7`, `D6`, `D5`, `D4`, `D9_D8`, `D7_D8`, `D7_D6`, `D6_D5`, `D5_D4`
- микст, сумма категорий пары (`MIXTO`): `SUMA_16`, `SUMA_15`, `SUMA_14`, `SUMA_13`, `SUMA_12`, `SUMA_11`, `SUMA_10`
- любой формат: `TODOS`, `PRINCIPIANTES`, `SIN_ESPECIFICAR` (дефолт `player_padel_db.nivel_jugador`)

### `TournamentVisibility` — видимость турнира
`PUBLICO` (в списках и календаре), `SOLO_POR_ENLACE` (только по прямой ссылке)

### `MatchStatus` — статус матча (bracket)
| Значение | Описание |
|----------|----------|
| `PROGRAMADO` | Запланирован |
| `EN_CURSO` | Идёт |
| `FINALIZADO` | Завершён |
| `SUSPENDIDO` | Приостановлен |
| `CANCELADO` | Отменён |
| `WALKOVER` | Победа за неявку соперника |

### `PaymentStatus` — статус платежа
| Значение | Описание |
|----------|----------|
| `PENDING` | Ожидает |
| `PROCESSING` | Обрабатывается |
| `PAID` | Оплачено |
| `FAILED` | Ошибка |
| `REFUNDED` | Возврат |
| `CANCELLED` | Отменён |

### `OwnerRole` — роль администратора

В JPA используется `OwnerAccount.Role`. Имена значений совпадают с перечислением сессии `OwnerRole`.

| Значение | Права |
|----------|-------|
| `SUPER_ADMIN` | Полные права |
| `ORGANIZER` | Управление своими турнирами |
| `ADMIN` | Администратор admin-панели (v1.38, заводится вручную через SQL); в `@PreAuthorize` идёт наравне с `ORGANIZER` |
| `CLUB_ADMIN` | Клубный администратор: только турниры/регистрации/оплаты/матчи клуба `owners_db.club_id` (LFPT-375/376) |

---

## 10. Ключевые бизнес-правила и ограничения

### Регистрация на турнир
- Игрок может зарегистрироваться только если `PlayerPadel.hasValidContact() == true`: нужен телефон `+54` **или** Telegram username.
- Если мест нет — попадает в `WAITLIST`.
- Лист ожидания: при освобождении места сервер сразу подтверждает следующего игрока в индивидуальном турнире или первую готовую пару в парном.
- Максимум 2 попытки приглашения (`invitation_attempts`). После второго отказа — `CANCELLED`.

### Парная регистрация
- `partner_id` — если оба игрока зарегистрированы на сайте.
- `partner_first_name/last_name/phone/email` — если партнёр вне сайта.
- Токен (`partner_registration_token`) действует до `partner_token_expiry`.

### Мягкое удаление
Все основные сущности имеют `is_active = true`. Физическое удаление применяется только через специальные "hard delete" endpoint-ы (только для клубов). Везде используйте фильтр `is_active = true` при запросах.

### Денормализованные FK
`tournaments_db.club_id`, `tournaments_db.created_by`, `tournaments_db.owner_id`, `club_db.created_by`, `matches_db.tournament_id` — хранятся как `BIGINT` без JPA `@ManyToOne` (намеренно, для упрощения кэширования и избежания N+1).

---

## 11. История миграций

| Версия | Файл | Что изменено |
|--------|------|-------------|
| v1.0 | `v1.0-create-player-table` | Создана таблица `player_padel_db` |
| v1.1 | `v1.1-create-owner-table` | Создана таблица `owners_db` |
| v1.2 | `v1.2-create-tournament-table` | Создана таблица `tournaments_db` |
| v1.3 | `v1.3-create-club-table` | Создана таблица `club_db` |
| v1.4 | `v1.4-create-tournament-registration-table` | Создана `tournament_registrations_db` |
| v1.5 | `v1.5-create-ranking-table` | Создана `ranking_db` |
| v1.6 | `v1.6-create-matches-table` | Создана `matches_db` |
| v1.7 | `v1.7-create-king-of-court-tables` | Созданы все таблицы King of Court |
| v1.8 | `v1.8-alter-tournament-categoria-nivel` | Изменён тип поля категории уровня |
| v1.9 | `v1.9-add-waitlist-fields` | Добавлены поля листа ожидания в регистрации |
| v1.10 | `v1.10-add-nivel-tournament` | Добавлен уровень к турниру |
| v1.11 | `v1.11-add-last-calculated-to-ranking` | `last_calculated_at` в рейтинге |
| v1.12 | `v1.12-add-mejor-posicion-to-ranking` | `mejor_posicion` в рейтинге |
| v1.13 | `v1.13-add-missing-ranking-columns` | Дополнительные столбцы рейтинга |
| v1.14 | `v1.14-update-owner-credential` | Обновлена модель credentials у owner |
| v1.15 | `v1.15-add-modalidad-to-tournament` | Добавлено поле `modalidad` к турниру |
| v1.16 | `v1.16-update-categoria-nivel-constraint` | Обновлён CHECK constraint уровня |
| v1.17 | `v1.17-create-payments-table` | Создана `payments_db` |
| v1.18 | `v1.18-add-attended-to-registration` | Поле `attended` в регистрациях |
| v1.19 | `v1.19-create-password-reset-token` | Создана `password_reset_tokens_db` |
| v1.20 | `v1.20-add-oauth2-fields-to-player` | Поля `oauth2_user`, `provider` у игрока |
| v1.21 | `v1.21-add-double-tournament-fields` | Поля парной регистрации |
| v1.22 | `v1.22-update-nivel-constraint` | Расширен список значений уровня |
| v1.23 | `v1.23-create-americano-tables` | Созданы `americano_rounds_db`, `americano_matches_db`, `americano_players_db` |
| v1.24 | `v1.24-add-contact-fields-to-player` | Поле `telegram_username` у игрока |
| v1.25 | `v1.25-add-nivel-c4-suma14` | Добавлены уровни `C4`, `SUMA_14` |
| v1.26 | `v1.26-create-americano-teams` | Создана `americano_teams_db` |
| v1.27 | `v1.27-americano-teams-playoff` | Поля плей-офф для Team Americano |
| v1.28 | `v1.28-add-participation-confirmed-to-registration` | Поле `participation_confirmed` |
| v1.29 | `v1.29-drop-old-categoria-nivel-constraint` | Удалён устаревший CHECK |
| v1.30 | `v1.30-add-invitation-attempts` | Счётчик попыток приглашения |
| v1.31 | `v1.31-extend-currency-field` | Расширено поле `currency` до `VARCHAR(10)` |
| v1.32 | `v1.32-add-nivel-todos` | Добавлен уровень `TODOS` |
| v1.33 | `v1.33-fix-confirmed-null-positions` | Фикс NULL-позиций у подтверждённых регистраций |
| v1.34 | `v1.34-add-telegram-chat-id` | Поле `telegram_chat_id` у игрока (для Telegram-бота) |
| v1.35 | `v1.35-add-nivel-jugador-to-player` | Уровень игрока (`nivel_jugador`) хранится в профиле, не только в турнире |
| v1.36 | `v1.36-add-solo-registration-fields` | Поля одиночной регистрации без пары в `tournament_registrations_db` |
| v1.37 | `v1.37-add-pair-proposal-field` | Поле предложения пары в `tournament_registrations_db` |
| v1.38 | `v1.38-add-admin-role-users` | Роль admin для пользователей |
| v1.39 | `v1.39-add-preferred-locale` | Поле `preferred_locale` у игрока (для i18n email) |
| v1.40 | `v1.40-add-waitlist-confirmation-token` | Токен подтверждения приглашения из листа ожидания |
| v1.41 | `v1.41-unique-index-telegram-username` | Уникальный индекс на `telegram_username` |
| v1.42 | `v1.42-add-playin-match-fields` | Play-in в `americano_matches_db`: `priority`, `next_match_id`, `next_match_slot` |
| v1.43 | `v1.43-add-nivel-d9` | Значение `D9` в `Nivel` (данные) |
| v1.44 | `v1.44-nivel-jugador-not-null` | `nivel_jugador` NOT NULL, DEFAULT `SIN_ESPECIFICAR` |
| v1.45 | `v1.45-add-nivel-suma16` | Значение `SUMA_16` в `Nivel` (данные) |
| v1.46 | `v1.46-create-telegram-pipeline-state` | Таблица `telegram_pipeline_state_db` |
| v1.47 | `v1.47-add-nivel-categories` | Новые категории `Nivel` (данные) |
| v1.48 | `v1.48-add-club-id-to-owner` | `owners_db.club_id` для `CLUB_ADMIN` |
| v1.49 | `v1.49-add-pair-reminder-sent-at-to-tournament` | `tournaments_db.pair_reminder_sent_at` |
| v1.50 | `v1.50-add-start-reminder-sent-at-to-tournament` | `tournaments_db.start_reminder_sent_at` |
| v1.51 | `v1.51-add-late-arrival-to-registration` | `tournament_registrations_db.late_arrival` |
| v1.52 | `v1.52-add-mostrar-nivel-to-tournament` | `tournaments_db.mostrar_nivel` |
| v1.53 | `v1.53-add-visibilidad-to-tournament` | `tournaments_db.visibilidad` |
| v1.54 | `v1.54-ranking-mejor-posicion-drop-default` | `ranking_db.mejor_posicion`: убран DEFAULT 0, нули → NULL |
| v1.55 | `v1.55-add-partner-reserve-fields` | `tournament_registrations_db.final_reminder_sent`, `partner_action_token` |
| v1.56 | `v1.56-add-partner-telegram` | `tournament_registrations_db.partner_telegram` |
| v1.57 | `v1.57-unaccent-extension` | Расширение Postgres `unaccent` (диакритика в поиске партнёра, LFPT-0720) — не таблица/колонка |
| v1.62 | `v1.62-pair-terms` | ID заявки пары, снимок условий и реквизиты мероприятия; старые заявки остаются на прежних условиях |

| v1.58 | `v1.58-marketing-qr-daily` | Атомарные дневные счётчики QR-переходов Reby на сайт и в Telegram |
| v1.58 | `v1.58-meta-marketing` | Атрибуция Meta и транзакционный журнал/очередь; историческая база без отправки |
| v1.59 | `v1.59-meta-payment-source` | Неизменяемый источник каждого поступления: CASH на месте → physical_store, прочие/неизвестные → other; существующие события остаются other |

| v1.67 | `v1.67-event-calendar` | Точная длительность и IANA-зона мероприятия, CHECK положительной длительности |
| v1.68 | `v1.68-additional-points` | Знаковые ручные корректировки по игроку и этапу проведения |
| v1.69 | `v1.69-playoff-match-start` | Отметки фактического начала и изменения состава матча Team Playoff |

| v1.84 | `v1.84-nivel-c3` | CHECK категорий турнира расширен C3 и C4_C3; существующие значения сохранены |
| v1.86 | `v1.86-organizer-organization` | Отдельное nullable название организации служебного аккаунта |

## QR-переходы Reby

### `marketing_qr_daily_db`

Серверные агрегаты, миграция `v1.58-marketing-qr-daily.yaml`. Без связей с игроками.

| Колонка | Тип | Назначение |
|---|---|---|
| `fecha` | DATE NOT NULL | День America/Argentina/Buenos_Aires |
| `origen` | VARCHAR(32) NOT NULL | `reby`, `black_padel`, `15cero_villa_crespo`, `15cero_saavedra` (v1.60) |
| `destino` | VARCHAR(16) NOT NULL | `site` или `telegram` |
| `aperturas` | BIGINT NOT NULL DEFAULT 0 | Неотрицательное количество открытий |

Первичный ключ: (`fecha`, `origen`, `destino`). Один атомарный upsert увеличивает
счётчик; параллельные обращения не теряют инкременты. Перезапуск приложения
и повторный деплой не обнуляют таблицу. IP, cookies, идентификаторы посетителей,
полные User-Agent не сохраняются в этой таблице. Это открытия, а не уникальные люди.


## Таблицы маркетинговой атрибуции

Модуль `marketing/` использует JDBC в транзакциях JPA; таблицы не являются новыми бизнес-статусами.

| Таблица | Колонки и назначение |
|---|---|
| `marketing_visitors_db` | `id` UUID PK; `consent` boolean; `first_touch`, `last_touch` text (JSON пяти UTM и времени); `fbc` varchar(256), `fbp` varchar(128); `created_at`, `updated_at` timestamptz |
| `marketing_registrations_db` | `registration_id` PK/FK записи; `visitor_id` nullable FK посетителя; `first_touch`, `last_touch` text; `expected_amount` numeric(10,2), `expected_currency` varchar(10); `fbc`, `fbp`; `created_at`. Неизменяемый снимок источника и стоимости участия; при отзыве согласия рекламные данные очищаются |
| `marketing_payment_progress_db` | `payment_id` PK/FK платежа; `high_water` numeric(10,2), `currency` varchar(10). Максимальная подтверждённая накопительная сумма, а не сумма последнего события |
| `marketing_events_db` | `event_id` UUID PK, `event_key` varchar(160) UNIQUE; `event_name`, `channel`, `test_mode`, `action_source` varchar(32) NOT NULL (physical_store/other); FK `registration_id`, nullable `payment_id`, `visitor_id`; `registration_status`, `tournament_id`; `amount`, `cumulative_amount`, `currency`, `paid_participants`; `state`, `occurred_at`, `attempts`, `next_attempt_at`, `lease_until`, `last_http_status`. Индекс доставки: channel/state/next_attempt_at |
| `marketing_paid_slots_db` | Составной PK/FK `registration_id` + `partner_slot` boolean. Однократный учёт полной оплаты основного/гостевого слота |

Миграция заполняет снимки старых регистраций без visitor_id и исходные high_water старых оплат; событий не создаёт. Дедупликация и ограничения валют/согласия описаны в [Meta marketing](endpoints/meta-marketing.md).


### v1.60 — источники печатных QR
v1.60-qr-club-sources расширяет CHECK origen в marketing_qr_daily_db:
reby, black_padel, 15cero_villa_crespo, 15cero_saavedra. Структура, PK и
история не меняются. Rollback возвращает CHECK reby как NOT VALID, сохраняя
собранные новые строки; полная валидация старого ограничения возможна только
после отдельного решения о судьбе новых агрегатов. Новые вставки ограничены.

### Дополнительные очки в проведении

За запросы к `tournament_additional_points` для редактора и расчёта отвечает `JdbcAdditionalPoints` в `padel-persistence`. Правила замещения исторического штрафа и суммы по этапам находятся в `padel-application`. [Границы хранения](modular-monolith/phase-6/remaining-storage.md#дополнительные-очки)

`tournament_additional_points` хранит отдельные знаковые записи игрока по этапам. Номер `0` означает «До первого раунда», для «Короля корта» указан ID проведения. Отмена хранится в той же записи. Снимок проведения включает её состояние, а журнал содержит автора, время и действие. Редактор читает историю изменений очков через `ConductVersions.pointsAudit`. [Хранение журнала и снимков](modular-monolith/phase-6/conduct-history-storage.md) Исторические −10 в накопленной статистике выделяются при чтении по фактически учтённой разнице. Явная запись с тем же стабильным ID заменяет историческое значение.


## История отмен регистраций

Миграция `v1.71-registration-cancellation-history` добавляет в `tournament_registrations_db` поле `cancellation_version` (bigint, NOT NULL, default 0, CHECK >=0). Оно увеличивается только при успешной отмене и сохраняется при повторном использовании регистрационного ID. Версия проверяет цикл записи, не является номером места в очереди.

### `registration_cancellations`

| Поле | Тип | Назначение |
|---|---|---|
| id | uuid, PK | Единая операция отмены |
| tournament_id | bigint, NOT NULL | FK tournaments_db, ON DELETE CASCADE |
| cancelled_at | timestamp, nullable | Известное время отмены; при неизвестном историческом времени NULL |
| recorded_at | timestamp, NOT NULL | Время записи события, отдельно от времени исторической отмены |
| actor_kind | varchar(16), NOT NULL | PLAYER / OWNER / SYSTEM / UNKNOWN |
| actor_id | bigint, nullable | Внутренний ID известного инициатора; в пользовательскую проекцию не входит |
| scope | varchar(16), NOT NULL | PARTICIPANT / PAIR |
| reason_code | varchar(40), NOT NULL | Устойчивый код причины |
| channel | varchar(20), NOT NULL | ACCOUNT / ORGANIZER / RESERVE_LINK / REPLACEMENT / SYSTEM / LEGACY |
| organizer_comment | varchar(255), nullable | Разрешённый обычный текст организатора |
| receipt_actor | bigint, nullable | Игрок, подтвердивший полную отмену через PairTerms |
| receipt_registration | bigint, nullable | Его регистрационный ряд |
| receipt_version | bigint, nullable | Цикл отмены для повторного ответа |
| request_digest | varchar(64), nullable | SHA-256 токена проверки условий; исходный токен не хранится |
| receipt | jsonb, nullable | Сохранённый ответ PairTerms с пустым token; не публичный журнал |

### `registration_cancellation_members`

| Поле | Тип | Назначение |
|---|---|---|
| event_id | uuid, NOT NULL | FK registration_cancellations, ON DELETE CASCADE |
| registration_id | bigint, NOT NULL | Снимок ID строки заявки |
| version | bigint, NOT NULL | Положительная версия перехода |
| player_id | bigint, NOT NULL | Снимок ID затронутого участника |
| previous_status | varchar(24), NOT NULL | Статус перед отменой; UNKNOWN при историческом переносе |
| registration_date | timestamp, nullable | Дата текущего цикла записи |
| pair_booking_id | uuid, nullable | Известный UUID пары в момент операции |
| partner_id | bigint, nullable | Известный партнёр в момент операции |

PK `(registration_id, version)` исключает два факта одного перехода; UNIQUE `(event_id, registration_id)` не допускает дублирование участника операции. Индексы: событие по tournament_id/recorded_at, участник по player_id/event_id и повтор по receipt_registration/receipt_version/receipt_actor. Идентификаторы профиля и регистрационной строки — снимки без новых FK: удаление синтетического профиля не блокируется и не каскадирует в платежи или журнал; обычная отмена ничего физически не удаляет. При удалении самого турнира журнал удаляется вместе с его данными.

Коды причин: PARTICIPANT_WITHDRAWAL, PAIR_WITHDRAWAL, ORGANIZER_REMOVAL, PLAYER_DEACTIVATED, PARTICIPANT_REPLACED, LEGACY_UNKNOWN. Миграция переносит сохранившиеся CANCELLED-строки с UNKNOWN/LEGACY_UNKNOWN, без копирования служебного cancellation_reason в публичный комментарий. Один такой факт описывает наблюдаемую строку; прежнюю область парной операции достоверно восстановить нельзя. Уже удалённые или ранее стёртые при реактивации факты не восстанавливаются.

## Метаданные отдельного preview-контура

В выделенной БД `padel_ui_v2_preview` Compose-init создаёт `ui_preview.control(instance_id uuid PRIMARY KEY, state jsonb)`. UUID сверяется до Liquibase; `state` хранит только ID собственных seed-сущностей для идемпотентного старта и ограниченного reset. Таблица не входит в production changelog и не создаётся в обычных профилях. Основная схема проходит те же действующие миграции. См. [runbook контура](ui-v2-preview.md).

### Подтверждение гостевых профилей

Миграция `v1.72-guest-profile-claims` добавляет индекс точного поиска по функции `player_claim_phone` среди активных профилей. Таблица `guest_profile_claims` хранит ID заявки, исходного и целевого профилей, время, внутренний ключ телефона и ID подтвердившего организатора. У гостя может быть только одна завершённая привязка. Запись завершённой привязки используется для отображения прежних отмен и нормализации ID при восстановлении снимка проведения. Исторические строки и снимки не переписываются.

Миграция `v1.73-guest-claim-phone-plus-seven` сохраняет десятизначные ключи аргентинских номеров и добавляет одиннадцатизначные ключи номеров с кодом `+7`, включая код страны. Миграция расширяет колонку ключа до 15 символов и пересоздаёт индекс для поиска по обоим форматам.

### Время очереди парных турниров

Миграция `v1.74-doubles-queue-time` заполняет `queued_at` для парных турниров по дате основной записи. Для исторических взаимных пар без основной записи берётся более ранняя дата. Снятие старого статуса приглашения проверяется условием Liquibase: запрос на количество `WAITLIST_INVITED` должен вернуть ноль до обновления схемы.

### Ответы на запрос участия

Миграция `v1.75-participation-requests` создаёт `participation_requests_db` со ссылкой на регистрацию и её версию. Хранятся состояние ответа, причина запроса, допустимый оформитель гостя, время отправки и ответа. Частичный уникальный индекс оставляет один текущий запрос на регистрационную строку. В `pair_proposal_responses_db` адаптер `JdbcPairProposalResponses` сохраняет первый исход предложения пары и время ответа. При повторном обращении по токену порт `PairProposalResponses` читает сохранённый исход.

#### `participation_requests_db`

| Колонка | Тип | Назначение |
|---|---|---|
| `id` | UUID | Ссылка на запрос |
| `registration_id` | BIGINT | Регистрационная строка |
| `registration_version` | BIGINT | Версия цикла регистрации |
| `delegate_player_id` | BIGINT | Игрок с правом ответить за гостя |
| `trigger_kind` | VARCHAR(24) | Перевод из резерва или замена |
| `participation_status` | VARCHAR(16) | Ожидается ответ, подтверждено или отказ |
| `requested_at` | TIMESTAMPTZ | Время создания |
| `expires_at` | TIMESTAMPTZ | Срок действия ссылки |
| `responded_at` | TIMESTAMPTZ | Время ответа |
| `responded_by` | BIGINT | Кто ответил |
| `superseded_at` | TIMESTAMPTZ | Время закрытия старого запроса |

Миграция v1.81: режим счёта кругового этапа и дополнительные встречи PLACEMENT. Строки прежних проведений не переписываются.

### Одиночные заявки и действия состава

`solo_roster_operations_db`: составной ключ `tournament_id`, `request_id`; `actor_id`, `action`, `request_hash`, `result`, `before_state`, `after_state`, `created_at`. Адаптер `JdbcSoloRosterOperations` в `padel-persistence` записывает журнал в транзакции изменения состава. Составной ключ позволяет найти результат повтора для конкретного турнира. При удалении турнира записи удаляются каскадно. `tournament_registrations_db.partner_attended` — отдельная явка текстового гостевого партнёра, false по умолчанию; существующие отметки основного игрока не копируются.

## Предпочтительная сторона

`player_padel_db.playing_side` — nullable varchar(8), CHECK LEFT/RIGHT/EITHER; NULL означает отсутствие ответа. `playing_side_prompt_after` — nullable timestamptz, следующая допустимая дата показа опроса для аккаунта. Старые профили не заполняются автоматически.

## Telegram для игроков: v1.85

player_telegram_connections хранит проверенную связь player_id и Telegram user_id/chat_id. player_telegram_tokens хранит только SHA-256 одноразовой ссылки и expires_at. player_telegram_deliveries хранит dedupe_key, связи с турниром/регистрацией, состояние и message_id. player_telegram_poll хранит next_offset, lease_id и lease_until. Прежний telegram_chat_id не подтверждает личность. Запросы участия с причиной `ORGANIZER` записывает `JpaParticipationRequests` в `padel-persistence`. Частичный уникальный индекс `uq_participation_current` обеспечивает один действующий запрос на регистрацию. Оплаты не меняются.

Организации организаторов: owners_db.organization_name VARCHAR(120) NULL, новая миграция v1.86. Имя аккаунта и привязки клубов не меняются; исходные значения остаются NULL.

Предпочтение связи: v1.87, `player_contact_preferences` — одна строка на игрока, UNSPECIFIED / TELEGRAM / WHATSAPP. WhatsApp не создаёт автоматических сообщений.

Чеки: v1.89, `payment_receipts` привязывает ограниченный BYTEA (JPEG/PNG/PDF до 5 МиБ) к регистрационному ID и версии отмены. Статусы PENDING/ACCEPTED/REJECTED отделены от платежей; принятие хранит payment_id, организатора и время, отклонение — причину. Уникальность (registration_id, registration_version, sha256) исключает повторное хранение одного файла. `telegram_receipt_uploads` хранит отдельный выбор мероприятия для каждого Telegram update; срок выбора — 20 минут. Непривязанные просроченные контексты очищаются при следующем приёме. С v1.114 временный выбор через кнопку хранится в `telegram_receipt_targets` по игроку, личному чату и времени связки. При первой подходящей загрузке он переносится на запись Telegram update в той же транзакции.

Ручное объединение: v1.90, `guest_profile_claims.contact_resolution` фиксирует выбор KEEP_ACCOUNT/USE_GUEST_PHONE. NULL phone_key допустим только у завершённого ADMIN-объединения с IN_PERSON/OTHER.

## Кампании Telegram — v1.91

`telegram_campaigns`: id UUID PK; owner_id BIGINT и author VARCHAR(255) — снимок автора; tournament_id BIGINT nullable — историческая область; request_id UUID и fingerprint VARCHAR(64) — идемпотентность; source_id UUID nullable — исходник пробы; kind MESSAGE/TEST, state DRAFT/QUEUED/FINISHED; message_text TEXT до 4096 символов; created_at/expires_at/confirmed_at TIMESTAMPTZ (последнее nullable). UNIQUE(owner_id,request_id), индекс истории по created_at.

`telegram_campaign_recipients`: campaign_id UUID FK на кампанию и player_id BIGINT образуют PK; player_name VARCHAR(255), category VARCHAR(30), groups_text VARCHAR(100) — неизменяемый снимок; chat_id BIGINT и connection_at TIMESTAMPTZ nullable — серверный адрес/поколение; state PENDING/IN_FLIGHT/SENT/FAILED/BLOCKED/UNKNOWN/SKIPPED, reason VARCHAR(40), attempt INTEGER, updated_at TIMESTAMPTZ. Индекс очереди по state/updated_at.

`telegram_campaign_actions`: campaign_id UUID FK и request_id UUID образуют PK, created_at TIMESTAMPTZ. Защита повторного запуска FAILED. Исторические owner_id/tournament_id/player_id без FK сохраняют аудит после удаления исходных записей; текущие права и существование проверяются перед отправкой. Клиент не получает chat_id/connection_at/fingerprint.

Приглашение Telegram: v1.94-telegram-invitation-dismissal добавляет telegram_invitation_dismissed BOOLEAN NOT NULL DEFAULT false в player_contact_preferences. Поле независимо от preference; отказ не отключает связь и не назначает канал.

Журнал `tournament_result_exports` хранит факт формирования универсального отчёта: субъект, время UTC, турнир, формат, контактный режим и число строк. Телефонов, результатов и содержимого файла в журнале нет. Таблица сохраняет аудит независимо от удаления мероприятия. См. [контракт экспорта](endpoints/tournament-results-export.md).

## Реестры времени Team Playoff (v1.100)

team_playoff_arrival_time: team_id PK, tournament_id FK турнира ON DELETE CASCADE, ready_at TIMESTAMP NULL.
team_playoff_start_time: match_id PK, tournament_id FK турнира ON DELETE CASCADE, started_at TIMESTAMP NULL.
Ссылок FK на команды/матчи нет: записи переживают восстановление истории через удаление и вставку. NULL в существующей записи фиксирует явную отмену; триггеры сохраняют первые времена. Старые времена прибытия и отсутствующие старты не выдумываются. Реестр completedAt из v1.97 сохраняется. [Правила](../specs/features/LFPT-1541-team-waiting-timeline.md).

Миграция v1.101 завершает ранее ошибочно оставленные IN_PROGRESS раунды CONFIRMED_ROUND_OF_16 только при наличии матчей и завершении каждого из них. Счета, реестры времени и открытая ранняя сетка не меняются. [Правила](../specs/features/LFPT-1675-early-round-completion.md).

## Отдельная запись на асадо (v1.102)

`community_asado_signup`: составной ключ tournament_id/player_id, telegram, people, payment_method, unit_price, amount_paid, active, version, updated_at.
`community_asado_change`: снимки каждой версии, action, actor_id, organizer, changed_at; запись и история атомарны.
Оплаты отменённых заявок сохраняются. Турнирные регистрации и платежи не изменяются. [Контракт](endpoints/asado.md).

## Голосование сообщества (v1.103)

Таблицы community_award_vote, community_award_eligibility, community_award_proposal. [Контракт](community-awards.md).

## Кандидаты наград без профиля (v1.104)

community_award_guest_candidate хранит утверждённых кандидатов отдельно от аккаунтов. В голосе заполняется ровно одно из candidate_id/guest_candidate_key. Голосующий всегда ссылается на player_padel_db. [Контракт](community-awards.md).

Миграция v1.111 добавляет standard_portions и standard_unit_price в заявку асадо и журнал.
Прежнее people — общее количество порций, небольших people − standard_portions.
Оплаты и снимки прежних записей сохраняются.

### Призовые ваучеры

v1.115 добавляет `prize_vouchers` (версия условий и результата, PNG, ключ выдачи, дата напоминания, независимые признаки использования и аннулирования) и `prize_voucher_history` (автор, действие, время, дата, основание). Уникальность активной позиции турнира и запроса защищена в БД. [Операции](endpoints/prize-vouchers.md).

v1.116 добавляет уникальность замены исходного ваучера, индекс срока, журнал `prize_delivery_attempts` и пустую таблицу явных разрешений `prize_email_permissions`. Уникальная пара документа и цели при SENT или UNKNOWN исключает второй успешный вызов. Переход к ручному чату не подтверждает доставку.
