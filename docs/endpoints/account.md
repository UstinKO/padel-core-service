# API аккаунта UI v2

Контроллеры: `AccountController`, `PublicAccountConfigController`; сервис `AccountService`, маппер `AccountMapper`.
Контракт ошибок и успешных ответов — типизированные DTO Java 17; схемы — [OpenAPI](../frontend-react/contract/account.openapi.json).
Все ответы аккаунта `Cache-Control: no-store`. Все мутации требуют cookie `XSRF-TOKEN` и заголовок `X-XSRF-TOKEN`.
Мобильные `POST /api/auth/login` и `/api/auth/refresh` сохраняют JWT и прежний формат.

| Метод | URL | Доступ | Контракт |
|---|---|---|---|
| POST | `/login` | Анонимный + CSRF | form-urlencoded username/password/remember-me/destination; Accept JSON → Login(success, session, destination), неверный вход 401 LOGIN_INVALID. HTML сохраняет redirect |
| POST | `/logout` | CSRF | Accept JSON → Result(LOGGED_OUT); HTML → `/`; Spring очищает сессию и remember-me |
| GET | `/api/public/config` | Публичный | captchaEnabled/captchaSiteKey/googleEnabled/supportedLocales/locale; ключ CAPTCHA только публичный, если включён |
| POST | `/api/players/registro` | Анонимный + CSRF | RegistroRequestDto + website honeypot/destination; 201 REGISTERED, затем обычный `/login`. Правило телефон ИЛИ Telegram, email автоматически подтверждается |
| GET | `/api/players/me` | PlayerPadel или Google-player | Собственный `PlayerProfileResponse` из `padel-web`. Общая модель ответа для GET и PUT |
| PUT | `/api/players/me` | PlayerPadel или Google-player + CSRF | Полный ProfileUpdate, те же редактируемые поля; email меняется только у guest; сервер не принимает id/роль/активность |
| PATCH | `/api/players/me/level` | PlayerPadel или Google-player + CSRF | Принимает `{"nivelJugador":"C7"}`, меняет только уровень собственного активного профиля. Ответ 204. |
| POST | `/api/players/me/password` | PlayerPadel или Google-player + CSRF | currentPassword/newPassword/confirmPassword; текущий пароль обязателен, минимальная длина нового 6 как в существующем reset; успех PASSWORD_CHANGED |
| POST | `/api/password-reset/request` | Анонимный + CSRF | email/destination; одинаковый RESET_REQUESTED для известной и неизвестной почты |
| GET | `/api/password-reset/validate` | Публичный | token; valid/code TOKEN_VALID или RESET_TOKEN_INVALID, без изменения токена |
| POST | `/api/password-reset/confirm` | Анонимный + CSRF | token/newPassword/confirmPassword/destination; одноразовое использование под блокировкой строки, PASSWORD_CHANGED или 422 |

Owner с совпадающим id никогда не считается PlayerPadel. Профиль перечитывается из БД, сессия показывает обновлённое имя/язык. Отдельная политика отзыва всех сессий не вводится.

## Ошибки и лимиты

Новые операции возвращают ProblemDetail: type/title/status/detail/instance/code/fieldErrors; fieldErrors — список {field, code, message} без rejectedValue.
422 VALIDATION_ERROR содержит INVALID_FIELD, EMAIL_DOMAIN_INVALID, NAME_INVALID, CONTACT_REQUIRED, PASSWORD_MISMATCH, EMAIL_DUPLICATE, PHONE_DUPLICATE, TELEGRAM_DUPLICATE, CONTACT_DUPLICATE, EMAIL_IMMUTABLE, CURRENT_PASSWORD_INVALID, CAPTCHA_INVALID, RESET_TOKEN_INVALID.
401 SESSION_REQUIRED/LOGIN_INVALID, 403 PLAYER_REQUIRED/CSRF_INVALID/ACCESS_DENIED, 503 ACCOUNT_UNAVAILABLE. Тексты ES/RU/EN, ручная cookie lang важнее Accept-Language.
Все `/api/**` без сессии/Bearer возвращают 401 JSON вместо redirect; старые защищённые HTML-страницы сохраняют переход к `/login`.

RateLimitFilter учитывает метод: AUTH 10/мин только попытки входа/refresh и OAuth, REGISTER 3/мин — мутации регистрации/reset, API 60/мин — чтение session/config и остальные API, GENERAL 200/мин. GET формы не считается регистрацией. Обычные ошибки валидации/дубликаты не увеличивают suspicious counters. Эскалация остаётся для превышения квоты и провала CAPTCHA/honeypot. 429 JSON содержит фактические Retry-After, retryAfter и blockedUntil, в том числе для XHR `/login`.
CAPTCHA при недоступности провайдера не считается успешной; secret/token передаются POST-телом и не логируются.

## Возврат

destination — только проверенный same-origin относительный путь: отклоняются внешние URL, //, обратный слэш, управляющие символы и многократное URL-кодирование. tournamentId сохраняет прежний возврат на запись. OAuth хранит destination в AuthorizationRequest, доверяет ему только после проверки state; мобильный client=app сохраняет прежний токенный callback. Reset-письмо переносит безопасный destination; legacy GET сохраняет его в переходе к действующей модалке. Новые production-маршруты не активируются.
Настройка `app.auth.google-enabled` управляет отображением публичной кнопки; для изолированного локального теста задаётся false, production по умолчанию true.

Для legal/system frontend сервер сохраняет HTTP-статус preview deep link: неизвестный route — 404, `/preview/error/401`, `/403`, `/429`, `/503` — соответствующий статус, offline — 503. Legal preview содержит canonical на действующий публичный URL. Все preview/error страницы noindex; известные auth-маршруты по-прежнему используют SPA, production allowlist не меняется.

## Объединение гостевого профиля

| Метод | URL | Доступ | Контракт |
|---|---|---|---|
| POST | `/api/players/me/guest-profile-claims` | PLAYER + CSRF | `phone` → 201, `reference`, `number`, `status`, `createdAt`, `playerName` и необязательный `whatsappUrl`. Повтор для того же контакта возвращает существующую заявку. |
| GET | `/api/players/me/guest-profile-claims` | PLAYER | Собственные заявки с текущими статусами. |
| GET | `/api/admin/guest-profile-claims` | ORGANIZER / SUPER_ADMIN | Очередь с `pendingCount`, `items`, `hasMore`. Фильтры `search`, `status`, `page` (с нуля). |
| GET | `/api/admin/guest-profile-claims/{reference}` | ORGANIZER / SUPER_ADMIN | Сравнение целевого аккаунта и найденного гостя, контакты, число записей и результатов, `conflicts`, `differences` и последний `reviewReason`. |
| POST | `/api/admin/guest-profile-claims/{reference}/decision` | ORGANIZER / SUPER_ADMIN + CSRF | `decision` со значением `NEEDS_DETAILS` или `REJECTED`. |
| POST | `/api/admin/guest-profile-claims/{reference}/approve` | ORGANIZER / SUPER_ADMIN + CSRF | `verified: true`, `verificationMethod`, для WhatsApp `whatsappSenderPhone`, опционально `guestId` и `replacePhone` → `playerId`. |
| GET | `/api/admin/guest-profile-claims/profiles` | ORGANIZER / SUPER_ADMIN | Поиск кандидатов по `search` и типу `guest` для ручной сверки. |
| GET / POST | `/api/admin/guest-profile-claims/manual` | ORGANIZER / SUPER_ADMIN, POST + CSRF | GET сравнивает профили по `guestId` и `accountId`. POST подтверждает направление с теми же полями проверки и сохраняет инициатора в истории. |
| POST | `/api/admin/players/{guestId}/activate-guest-profile` | ORGANIZER / SUPER_ADMIN + CSRF | `whatsappSenderPhone` и `email` → прежний `playerId`. Игрок самостоятельно запускает восстановление пароля. |

Статусы заявки: `PENDING`, `NEEDS_DETAILS`, `MERGED`, `REJECTED`. Ответы помечены `Cache-Control: no-store`. Сохранение заявки и её прочтение не проверяют WhatsApp и не раскрывают совпадения игроку. Номера сравниваются после существующей нормализации, которая учитывает код страны. При несовпадении номера отправителя или при блокирующем конфликте подтверждение через заявку переводит её в `NEEDS_DETAILS` и возвращает 409.

## Мои мероприятия

- `GET /api/players/me/events` обслуживает `padel-web` через общую с Telegram типизированную проекцию `PlayerEventOverview`. Ответ содержит `upcoming` и `history` текущего игрока. В карточке есть версия заявки, статус, режим участия, имя партнёра, позиция и время очереди, собственный платёж, запросы участия и допустимые действия. Причины отмены возвращаются только затронутому игроку. После повторной записи прежняя отмена остаётся в истории отдельной карточкой.
- `POST /api/players/me/events/{registrationId}/withdraw` — личный выход с обязательной версией заявки в JSON (`version`). Повтор завершённой операции допускается. Выход из пары сохраняет место за вторым участником по действующим правилам.
- `PUT /api/players/me/events/{registrationId}/contact-visibility` — собственное согласие на показ контактов в списке поиска партнёра (`version`, `shareContacts`). Обновление разрешено в доступном поиске партнёра. Оба изменения возвращают 204, при недоступном действии или изменении версии — 409. Чужая или неизвестная заявка возвращает 404.

Контроллеры обзора и двух действий находятся в `padel-web`. Bootstrap подключает текущего игрока, общий обработчик ошибок и транзакционные сценарии.

Маршруты требуют роль PLAYER. Ответы помечены `Cache-Control: no-store`. Для запросов из браузера действует CSRF. Подтверждение участия, отказ после перевода из резерва и полная отмена пары используют существующие маршруты и условия. Старая выдача для мобильного приложения сохраняет свой формат.

## Предпочтительная сторона

| Метод | URL | Доступ | Действие |
|---|---|---|---|
| PATCH | `/api/players/me/playing-side` | Игрок/Google + CSRF | Answer: playingSide LEFT/RIGHT/EITHER, необязательный nivelJugador. Только свой активный профиль; side/level сохраняются независимо. |
| POST | `/api/players/me/playing-side/visit` | Игрок/Google + CSRF | State: playingSide, nivelJugador, ask, levelMissing. Показ резервируется в БД на 24 часа под блокировкой профиля. Вызывается только в кабинете. |
| POST | `/api/players/me/playing-side/defer` | Игрок/Google + CSRF | Отсрочка с момента закрытия на 24 часа. |
| POST | `/admin/players/{id}/playing-side` | SUPER_ADMIN + CSRF | Изменение стороны в рамках существующих прав редактирования профиля. |

Account Profile и регистрация поддерживают playingSide. Оплаты и scoped SoloRoster возвращают сторону каждого игрока; создание гостя допускает отсутствие ответа и не перезаписывает существующий профиль. При объединении профилей ответ входит в сравнение, PLAYING_SIDE_DIFFERS требует sideChoice ACCOUNT/GUEST, иначе GUEST_CLAIM_PLAYING_SIDE_CONFLICT до переноса. Внутренние legacy DTO-поля стороны не сериализуются в общий JSON; PublicLive Participant маскирует поле при выключенном mostrarNivel.

`GET /api/admin/events/{id}/participant-preferences` — действующая служебная роль и право управления конкретным турниром. Минимальный список playerId/level/playingSide без контактов; для динамических сведений участника в проведении. Чужой турнир запрещён на сервере. Поиск партнёра также маскирует уровень/сторону при выключенном mostrarNivel.

Уровень C3 доступен игроку и в существующих административных операциях. JSON и параметры форм/фильтров приводят кириллическую С к латинской C; диапазон C4_C3 является только категорией мероприятия. Сохранение использует прежние права, проверки контактов и сессии.
