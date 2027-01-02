# Auth Flow — padel-core-service

> Полное описание всех механизмов аутентификации и авторизации в системе.

---

## Содержание

1. [Обзор: три способа входа](#1-обзор-три-способа-входа)
2. [Цепочка фильтров Spring Security](#2-цепочка-фильтров-spring-security)
3. [CompositeUserDetailsService — поиск пользователя](#3-compositeuserdetailsservice)
4. [Form Login (сессия)](#4-form-login-сессия)
5. [JWT (API)](#5-jwt-api)
6. [Google OAuth2](#6-google-oauth2)
7. [Сброс пароля](#7-сброс-пароля)
8. [Защита от злоупотреблений при регистрации](#8-защита-при-регистрации)
9. [Rate Limiting](#9-rate-limiting)
10. [Авторизация: роли и правила доступа](#10-авторизация-роли-и-правила-доступа)
11. [Security Headers и CORS](#11-security-headers-и-cors)
12. [Матрица: кто как входит и что получает](#12-матрица-кто-как-входит)

---

## 1. Обзор: три способа входа

В системе два типа пользователей и три способа аутентификации:

| Тип пользователя | Таблица | Роль | Способ входа |
|-----------------|---------|------|--------------|
| **Игрок** (`PlayerPrincipal` в Spring Security) | `player_padel_db` | `ROLE_PLAYER` | Form Login, JWT API, Google OAuth2 |
| **Администратор** (`Owner` в Spring Security) | `owners_db` | `ROLE_SUPER_ADMIN` / `ROLE_ORGANIZER` / `ROLE_ADMIN` / `ROLE_CLUB_ADMIN` | Form Login, JWT API |

После успешного Form Login:
- Игрок → редирект на `/players/dashboard`
- Администратор → редирект на `/admin`

---

## 2. Цепочка фильтров Spring Security

Каждый входящий HTTP-запрос проходит через фильтры в строго определённом порядке:

```
HTTP Request
     │
     ▼
┌──────────────────────────────────────────────────────┐
│  1. RateLimitFilter                                  │
│     Проверяет IP по Bucket4j. Если превышен лимит   │
│     или IP заблокирован — возвращает 429, дальше     │
│     запрос не идёт.                                  │
│     Статические ресурсы (/css/, /js/, /images/,     │
│     /web/) и                                        │
│     whitelisted IP — пропускаются без проверки.     │
└──────────────────────┬───────────────────────────────┘
                       │
                       ▼
┌──────────────────────────────────────────────────────┐
│  2. JwtAuthenticationFilter                          │
│     Ищет заголовок Authorization: Bearer <token>    │
│     Если есть и валиден — устанавливает              │
│     SecurityContext. Без токена — просто пропускает. │
│     Actuator endpoints (/actuator/**) пропускаются. │
└──────────────────────┬───────────────────────────────┘
                       │
                       ▼
┌──────────────────────────────────────────────────────┐
│  3. UsernamePasswordAuthenticationFilter             │
│     (только POST /login)                             │
│     Spring Security form login.                     │
└──────────────────────┬───────────────────────────────┘
                       │
                       ▼
┌──────────────────────────────────────────────────────┐
│  4. OAuth2LoginAuthenticationFilter                  │
│     (только /login/oauth2/code/*)                   │
│     Обрабатывает callback от Google.                │
└──────────────────────┬───────────────────────────────┘
                       │
                       ▼
┌──────────────────────────────────────────────────────┐
│  5. AuthorizationFilter                              │
│     Проверяет права на основе матрицы в             │
│     SecurityConfig.authorizeHttpRequests()          │
└──────────────────────┬───────────────────────────────┘
                       │
                       ▼
                  Controller
```

> **Важно:** `RateLimitFilter` стоит **перед** `JwtAuthenticationFilter`. Это значит, что запрос с невалидным IP блокируется ещё до любой логики аутентификации.

---

## 3. CompositeUserDetailsService

Spring Security использует единственный `UserDetailsService` для загрузки пользователя по email. Поскольку у нас два типа пользователей в разных таблицах, реализован `CompositeUserDetailsService`:

```
loadUserByUsername(email)
        │
        ▼
  OwnerUserService.loadUserByUsername(email)
        │
   найден? ──YES──► вернуть Owner (роль из поля role)
        │
       NO
        │
        ▼
  PlayerUserService.loadUserByUsername(email)
        │
   найден? ──YES──► вернуть PlayerPrincipal (роль ROLE_PLAYER)
        │
       NO
        │
        ▼
  throw UsernameNotFoundException
```

При одинаковом email активный владелец имеет приоритет. Если владелец выключен, поиск продолжается среди игроков. После выбора активного владельца Spring Security проверяет его пароль. Ошибка этой проверки завершает вход.

`OwnerUserService` читает учётные записи через `OwnerAccounts`. JPA-модель `OwnerEntity` и назначения площадок находятся в `padel-persistence`. В форме входа, JWT и MVC используется отдельный `Owner`. Его полное имя класса и идентификатор сериализации сохранены для открытых сессий. Для клубного админа область доступа при проверке назначения берётся из актуальных данных аккаунта.


`PlayerUserService` формирует `PlayerPrincipal`, который содержит `PlayerIdentity` с ID и email. Вход через Google создаёт `OAuth2PlayerPrincipal` с той же идентичностью и атрибутами провайдера. MVC и API используют ID principal. Вход читает запись через `PlayerProfiles`, а профиль и контакты загружаются через прикладные сценарии. JPA-сущность и запросы размещены в `padel-persistence`. При восстановлении ранее записанной сессии формат `PlayerPadel` преобразуется в `PlayerPrincipal` с теми же полномочиями. Старый OAuth2 principal преобразуется при десериализации сессии.

Ключи, состав claims JWT и подпись remember-me сохраняются. При откате на предыдущую сборку продолжают работать JWT и remember-me. Сессия, впервые сохранённая в новом формате, восстанавливается на предыдущей сборке через remember-me. Без этой cookie потребуется вход.

---

## 4. Form Login (сессия)

Используется для входа через браузер. После успеха создаётся сессия Spring (`JSESSIONID` cookie).

### Флоу

```
Браузер                         Spring Security
   │                                 │
   │─── POST /login ─────────────────►│
   │    username=email                │
   │    password=pass                 │
   │    (+ remember-me cookie опц.)   │
   │                                  │
   │                    UsernamePasswordAuthenticationFilter
   │                                  │
   │                    CompositeUserDetailsService.loadUserByUsername(email)
   │                    OwnerUserService → (не найден)
   │                    PlayerUserService → PlayerPrincipal
   │                                  │
   │                    DaoAuthenticationProvider.additionalAuthenticationChecks()
   │                    BCrypt.matches(password, passwordHash)
   │                                  │
   │                    isEnabled() проверка:
   │                    activo = true AND email_confirmado = true
   │                                  │
   │              ┌──── success ───────┤
   │              │                   │
   │              │   customAuthenticationSuccessHandler:
   │              │   если роль ADMIN → /admin
   │              │   иначе           → /players/dashboard
   │              │                   │
   │◄─── 302 redirect ────────────────┤
   │                                  │
   │─── GET /players/dashboard ───────►│
   │    Cookie: JSESSIONID=...         │
   │◄─── 200 OK ──────────────────────┤
```

### Что происходит при неуспехе

| Причина | Редирект |
|---------|---------|
| Неверный пароль | `/login?error=true` |
| Email не подтверждён (`DisabledException`) | `/login?error=not_confirmed` |
| Аккаунт заблокирован (`LockedException`) | `/login?error=not_confirmed` |

### Вход для записи на турнир (LFPT-0834)

Гостевая кнопка в карточке ведёт на `/login?tournamentId=<id>`. Форма передаёт числовой
идентификатор при входе по паролю, а Google-вход хранит его в запросе авторизации,
привязанном к OAuth state. После входа игрок возвращается к блоку записи того же турнира.
При ошибке входа с действительным контекстом форма сохраняет выбранный турнир.
После возврата к открытому парному турниру форма открывается через существующие проверки уровня и контактов. Якорь продолжения потребляется один раз до открытия, поэтому перезагрузка не повторяет действие. Режим «Есть партнёр» и видимость полей сохраняют действующее поведение формы; отправка заявки требует действия игрока. Одиночная запись сохраняет явное нажатие кнопки.
На мобильной карточке открытого турнира основное действие закреплено в нижней
панели. Она использует те же три статуса наличия мест, что главная страница.
Вход и возврат идут по ссылке и якорю той же карточки.

Веб-кнопки записи отправляют в GA4 `tournament_registration_click` с `tournament_id`
при согласии на аналитику, один раз на турнир в текущей вкладке. При переходе по
ссылке событие передаётся странице назначения. При быстром переходе из карточки
на форму входа событие отправляет форма. Показ формы парной записи на карточке
отправляет `tournament_registration_form_opened` при согласии на аналитику.
`tournament_registration_start` отмечает попытку отправки, а
`tournament_registration_complete` — успешный ответ. Для сравнения шагов с открытием
формы берём парную запись: одиночная может пройти без этой формы.

### Remember-me

- Включается через чекбокс на форме входа.
- Для игроков сохранён существующий токен на **30 дней**. Для `Owner` выдача и восстановление через remember-me запрещены; требуется обычный вход.
- Использует `CompositeUserDetailsService` для восстановления пользователя по токену.
- При логауте cookie `JSESSIONID` удаляется, сессия инвалидируется.

### Административная сессия

При `app.security.persistent-web-sessions=true` Spring Session JDBC сохраняет HTTP-сессии в PostgreSQL. Таблицы `SPRING_SESSION` и `SPRING_SESSION_ATTRIBUTES` создаёт Liquibase. В prod флаг включён; на локальном стенде включается явно. Обычные mock-проверки сохраняют `MockHttpSession`.

При входе фиксируются ID владельца, граница 12 часов и отпечаток пароля, роли и назначений клубов. Последующие session-запросы сверяют актуальный аккаунт через `OwnerAccounts`. Активность не сдвигает границу. Блокировка, изменение пароля, роли или назначений прекращают доступ при следующем запросе. Мутация, обнаружившая истечение, не выполняется.

Административная cookie `JSESSIONID`: HttpOnly, SameSite=Lax, Secure на HTTPS, Max-Age равен остатку исходных 12 часов. Закрытие браузера само по себе не завершает вход. Правила входа игрока и Bearer JWT сохраняются. Первое переключение memory → JDBC и откат потребуют нового входа; перезапуск внутри JDBC-режима сохраняет сессии. При отказе БД обход через память не включается. Двухрепличная приёмка Redis/Swarm из #1210 остаётся отдельной задачей.

При чтении `JSESSIONID` JDBC-режим проверяет Base64, UTF-8 и совместимость идентификатора с `SPRING_SESSION.SESSION_ID` до обращения к базе. Пропущенная повреждённая cookie не мешает использовать другие допустимые cookies того же имени. Если других действующих способов входа нет, публичная страница открывается анонимно, а защищённый маршрут сохраняет обычные требования к входу. При отклонении лог `session_cookie_rejected` содержит только ID запроса и счётчики `accepted`, `undecodable`, `nonText` и `unsupported`. `nonText` отдельно отмечает подтип отклонения, соответствующий ошибке чтения сессии из #1952. Значения и хеши cookies не записываются. [LFPT-1952](https://github.com/UstinKO/padel-core-service/issues/1952).

При проверке после выкладки сохраняйте прежний профиль браузера и записывайте время и маршрут запроса. Для подтверждения проблемы на входе сверяйте `session_cookie_rejected` с журналом приложения за этот интервал. Если HTTP 500 повторяется без этого события, проверяйте стек и SQLSTATE нового отказа отдельно.

GET после обнаружения истечения направляется на безопасный локальный `/login?expired=true&destination=...`; изменяющий запрос получает 401 без повторного выполнения. Интерфейс сообщения и черновиков относится к LFPT-1544. См. [спецификацию](../specs/features/LFPT-1543-admin-web-sessions.md).

`admin-session.js` в административном заголовке читает существующий session API при возврате во вкладку, восстановлении сети и по таймеру. Уведомление не перезагружает страницу. Ошибка сети/5xx не считается выходом; 401 и переход к login показывают ссылку повторного входа. Неотправленные результаты автоматически не повторяются. Повторная проверка после возвращения во вкладку не теряется, если предыдущий запрос ещё выполнялся. Team Playoff и индивидуальный Americano добавляют ID владельца к существующим ключам черновиков; безымянные старые ключи не присваиваются другому аккаунту. Это данные ввода, а не хранилище авторизации.

Проверки: `node --test tests/admin-session.test.mjs` и отдельный `AdminSessionBrowserTest` с `-Dbrowser.qa=true`, Playwright и собственной PostgreSQL. Синтетические данные, RU/ES/EN, четыре роли, 1440/390/320, ошибочный пароль, reload, смена вкладок, offline/reconnect, перезапуск процесса Chrome с отдельным профилем и смена аккаунта. Отчёт и снимки: `target/admin-session-qa/`. Длительный реальный прогон: `tests/admin-session-soak.py --fixture <локальный QA JSON> --revision <SHA> --hours 5`; принимает только loopback и аккаунты `@example.test`, не печатает пароли/cookie. Длительная приёмка и ускоренная проверка границы 12 часов учитываются отдельно.

Мониторинг в браузере включён тем же флагом `app.security.persistent-web-sessions`, что серверная политика. При выключенном флаге сохраняется только изоляция ключей черновиков: дополнительных запросов и перехвата fetch нет. После успешного GET на старой странице проверяется текущий аккаунт: это позволяет существующей кнопке восстановления Telegram снова разрешить новое ручное действие, не повторяя прежний POST и не разрешая работу другого владельца.

Для непрерывной проверки без зависимости от локального приложения используется opt-in job `admin-session-soak` в PR Check: маркер `Session-Soak: 5h` в описании PR из этого же репозитория. `AdminSessionSoakTest` создаёт только синтетические аккаунты в отдельной базе `admin_session_soak` на loopback, запускается исключительно с `-Dsession.soak.qa=true` и проверяет пять реальных часов с 60 минутами бездействия. Отчёт без учётных данных сохраняется в артефакт `admin-session-soak`. Остановленный/прерванный прогон не считается пройденным; итог требует `status=passed` и не менее 18000 секунд.

### Выход

```
POST /logout → сессия инвалидирована, JSESSIONID удалён → редирект на /
```

---

## 5. JWT (API)

Используется мобильными клиентами и SPA. Stateless — сессия не создаётся.

### Структура токена

```json
// Access Token (HS256, HMAC-SHA256)
{
  "sub": "player@email.com",   // email (subject)
  "userId": 42,                // ID из player_padel_db
  "fullName": "Juan Perez",    // имя и фамилия
  "role": "ROLE_PLAYER",       // роль
  "tokenType": "access",       // маркер типа
  "iat": 1700000000,           // issued at (Unix timestamp)
  "exp": 1700086400            // expires: iat + 24ч
}

// Refresh Token (HS256)
{
  "sub": "player@email.com",
  "userId": 42,
  "role": "ROLE_PLAYER",
  "tokenType": "refresh",      // маркер типа — важен для isRefreshToken()
  "iat": 1700000000,
  "exp": 1700604800            // expires: iat + 7 дней
}
```

**Ключ подписи:** HMAC-SHA256, секрет из env-переменной `JWT_SECRET`.  
**TTL:** access — `JWT_EXPIRATION` (дефолт 86 400 000 мс = **24 ч**), refresh — `JWT_REFRESH_EXPIRATION` (дефолт 604 800 000 мс = **7 дней**).

`JwtService` выпускает и принимает подписанные токены без сжатия. При разборе токена распаковка отключена для защиты от исчерпания памяти. [CVE-2026-142242](https://www.cve.org/CVERecord?id=CVE-2026-142242)

---

### Флоу: получение токенов

```
Client                          /api/auth/login
  │                                   │
  │─── POST /api/auth/login ──────────►│
  │    { "email": "...",               │
  │      "password": "..." }           │
  │                                    │
  │                    AuthenticationManager.authenticate()
  │                    CompositeUserDetailsService → PlayerPrincipal
  │                    BCrypt проверка пароля
  │                    проверка emailConfirmado и activo
  │                                    │
  │◄─── 200 OK ───────────────────────┤
  │    {                               │
  │      "accessToken":  "eyJ...",     │
  │      "refreshToken": "eyJ...",     │
  │      "email":        "...",        │
  │      "nombreCompleto": "...",      │
  │      "playerId": 42,               │
  │      "expiresIn": 86400000         │
  │    }                               │
```

---

### Флоу: использование токена

```
Client                          JwtAuthenticationFilter
  │                                   │
  │─── GET /api/tournaments ──────────►│
  │    Authorization: Bearer eyJ...    │
  │                                    │
  │                    extractUsername(token) → email
  │                    SecurityContext пуст?
  │                    compositeUserDetailsService.loadUserByUsername(email)
  │                    validateToken(token, userDetails)
  │                    ─── устанавливает Authentication в SecurityContext
  │                                    │
  │                              Controller
  │◄─── 200 OK ───────────────────────┤
```

---

### Флоу: обновление токена

```
Client                          /api/auth/refresh
  │                                   │
  │─── POST /api/auth/refresh ────────►│
  │    body: {"refreshToken": "eyJ..."}│
  │                                    │
  │                    isRefreshToken() → проверяет claim "tokenType" = "refresh"
  │                    validateToken() → проверяет подпись и срок
  │                    loadUserByUsername(email)
  │                    генерирует новую пару: accessToken + refreshToken
  │                                    │
  │◄─── 200 OK (новая пара токенов) ──┤
```

> **Rotation:** при каждом refresh выдаётся новый refresh токен. Старый не инвалидируется явно — он просто перестаёт использоваться. Если нужна строгая ротация с черным списком — требует доработки (например, хранить `jti` в Redis).

---

### Ошибки JWT

| Ситуация | Поведение |
|----------|-----------|
| Нет заголовка `Authorization` | Фильтр пропускает запрос, контроллер получает анонимный SecurityContext |
| Токен истёк | `JwtException` → `SecurityContext` не устанавливается → 403/401 от Spring Security |
| Токен с невалидной подписью | То же |
| Передан refresh вместо access | `JwtAuthenticationFilter` проверяет `tokenType` (`jwtService.isRefreshToken(jwt)`) — `SecurityContext` не устанавливается, запрос идёт дальше анонимным → 401/403 от Spring Security (закрыто LFPT-0608) |
| Пользователь деактивирован | `loadUserByUsername` вернёт пользователя, но `isEnabled() = false` → `validateToken = false` → 403 |

---

## 6. Google OAuth2

Только для **игроков**. Администраторы входят исключительно через форму.

### Флоу

```
Браузер                      Spring Security          Google
  │                               │                     │
  │─── GET /oauth2/authorization/google ──────────────►│
  │                               │ redirect_uri,       │
  │                               │ scope=openid email  │
  │◄────────── redirect ──────────┤                     │
  │                                                     │
  │─── пользователь логинится в Google ────────────────►│
  │◄────────── code=... ──────────────────────────────-─┤
  │                                                     │
  │─── GET /login/oauth2/code/google?code=... ─────────►│
  │                               │                     │
  │                    OAuth2LoginAuthenticationFilter   │
  │                    DefaultOAuth2UserService.loadUser()
  │                    ──── обменивает code на access_token у Google
  │                    ──── загружает профиль (email, given_name, family_name)
  │                               │
  │                    CustomOAuth2UserService.loadUser()
  │                    OAuth2UserManagementService.createOrUpdateUser()
  │                               │
  │               Пользователь существует?
  │               ┌── YES ──────────────────────────────────────┐
  │               │ player.emailConfirmado = true (если не был) │
  │               │ player.oauth2User = true                    │
  │               │ player.provider = "google"                  │
  │               └─────────────────────────────────────────────┘
  │               ┌── NO ───────────────────────────────────────┐
  │               │ создаём PlayerPadel:                        │
  │               │   nombre = given_name                       │
  │               │   apellido = family_name                    │
  │               │   passwordHash = BCrypt(random 32 bytes)    │
  │               │   emailConfirmado = true                    │
  │               │   oauth2User = true                         │
  │               │   provider = "google"                       │
  │               └─────────────────────────────────────────────┘
  │                               │
  │                    OAuth2AuthenticationSuccessHandler.onAuthenticationSuccess()
  │                    SecurityContext.setAuthentication()
  │                    выдаёт remember-me cookie
  │                               │
  │◄─── 302 redirect /players/dashboard ──────────────┤
```

### Особенности

- OAuth2-пользователь **не может** войти через форму паролем — у него `passwordHash` сгенерирован случайно, пользователь его не знает.
- Email считается подтверждённым автоматически (`emailConfirmado = true`).
- Веб-вход через Google сохраняет сессию и выдаёт remember-me cookie. Для входа из мобильного приложения JWT возвращаются во фрагменте URL; параметры перехода к турниру и Telegram обрабатываются прежними правилами.
- При ошибке OAuth2 → редирект на `/login?error=oauth2`.

### Вход из клиента 1Padel.App (`?client=app`, LFPT-0637)

Клиент, размещённый на `/app/` (исходники — `mobile-app/`, сборка — `static/app/`, LFPT-0638), запускает тот же флоу с одним отличием: `GET /oauth2/authorization/google?client=app`.

- `OAuth2AppLoginOriginFilter` (до `OAuth2AuthorizationRequestRedirectFilter`) видит `client=app` на этом конкретном URL и сохраняет флаг в `HttpSession` — **не** принимает произвольный `redirect_uri` от клиента, чтобы не открыть open redirect.
- `OAuth2AuthenticationSuccessHandler` после успешного входа видит флаг, снимает его и редиректит не на `/players/dashboard`, а на `/app/#accessToken=...&refreshToken=...&expiresIn=...` — токены в **fragment** URL (после `#`), не в query: fragment не уходит на сервер и не попадает в access-логи/`Referer`.
- Сессия и remember-me cookie выставляются как обычно (общий код для обоих случаев) — веб-вход без `client=app` не меняется.
- Ошибка OAuth2 для входа из приложения обрабатывается так же, как и для веба (`/login?error=oauth2`) — отдельной обработки на стороне клиента пока нет.
- Клиент при загрузке `/app/` читает токены из fragment и сразу убирает их из адресной строки (`history.replaceState`). Остальные запросы клиента: `POST /api/auth/login`, `POST /api/auth/refresh`, `GET /api/auth/me`, `GET /api/players/me/tournaments` — по Bearer-токену, без cookie сайта (`credentials: omit`). Анонимный/просроченный `/api/**` отвечает редиректом на `/login`, клиент считает его истёкшей сессией.
- Refresh-токен переживает закрытие/повторное открытие вкладки (LFPT-0646): на native — `expo-secure-store`, на вебе — `localStorage` (только за гейтом `secureAuthContext`, т.е. HTTPS или `localhost`/`127.0.0.1`, как и сам вход). Access-токен не персистится, только refresh — на старте клиент меняет его на новый access через `POST /api/auth/refresh`. Логаут удаляет сохранённый refresh-токен из хранилища; сервер при этом остаётся stateless — ничего не ревокирует (см. ниже).

### Ошибки ответов Google (LFPT-0726)

`json-smart` исключён из зависимостей (уязвимость без исправленной версии), а стандартный обработчик ошибок Spring Security разбирает `WWW-Authenticate` через oauth2-oidc-sdk, которому json-smart нужен. Поэтому оба HTTP-вызова к Google — обмен кода на токен (бин `authorizationCodeTokenResponseClient`, подключён в `SecurityConfig` через `tokenEndpoint`) и userinfo (`RestOperations` у `CustomOAuth2UserService`) — используют `OAuth2ProviderErrorHandler` с той же логикой без oidc-sdk. Любая ошибка провайдера заканчивается `/login?error=oauth2`. Discovery по `issuer-uri` (`ClientRegistrations`) требует json-smart — не включать без возврата зависимости.

---

## 7. Сброс пароля

Только для игроков с обычным паролем. OAuth2-пользователи технически тоже могут сбросить — это создаст им пароль, которого раньше не было (возможность входа через форму появится).

### Флоу

```
Игрок                    PasswordResetController / Service       Email
  │                                  │                             │
  │─── POST /recuperar-password/solicitar ───────────────────────►│
  │    { "email": "..." }            │                             │
  │                                  │                             │
  │                    players.findByEmail()                       │
  │                    ┌── не найден → return true (защита от перебора)
  │                    │                                           │
  │                    tokens.revokeForPlayer(playerId)
  │                    token = UUID.randomUUID()
  │                    expiryDate = now + 24ч
  │                    tokens.issue(playerId, token, expiryDate)
  │                                  │                             │
  │                    EmailService.sendPasswordResetEmail() ─────►│
  │                                  │  ссылка: /recuperar-password?token=UUID
  │◄─── 200 { success: true } ───────┤                             │
  │                                                                │
  │  [пользователь переходит по ссылке из письма]                  │
  │                                                                │
  │─── GET /recuperar-password?token=UUID ──────────────────────►  │
  │                                  │
  │                    validateToken() → !used AND !expired
  │                    ┌── невалиден → 302 /login?error=reset_expired
  │                    │
  │◄─── 302 redirect /?token=UUID ──┤
  │     (JS на главной откроет модальное окно)
  │                                  │
  │─── POST /recuperar-password/confirmar ──────────────────────►  │
  │    { "token": "UUID",            │
  │      "newPassword": "...",       │
  │      "confirmPassword": "..." }  │
  │                                  │
  │                    пароли совпадают?
  │                    токен валиден и не использован?
  │                    players.updatePassword(playerId, BCrypt(newPassword))
  │                    tokens.markUsed(tokenId)
  │                                  │
  │◄─── 200 { success: true } ───────┤
```

### Важные детали

- Токен — `UUID.randomUUID()` (строка, хранится в `password_reset_tokens_db`).
- Срок действия — **24 часа** (`TOKEN_EXPIRATION_HOURS = 24`).
- Старые токены удаляются при каждом новом запросе сброса.
- При запросе несуществующего email — всегда возвращается `success: true` (защита от user enumeration).
- После использования токен помечается `used = true`, повторное использование невозможно.
- Порт `PasswordResetTokens` реализуется в `padel-persistence` и хранит связь по `player_id`. Подтверждение удерживает блокировку строки токена до конца общей транзакции записи нового пароля и отметки об использовании. [Граница хранения](modular-monolith/phase-6/identity-storage.md)

---

## 8. Защита при регистрации

Регистрация новых игроков защищена несколькими слоями, которые срабатывают **последовательно**:


В веб-форме создания аккаунта телефон и выбор уровня обязательны, Telegram необязателен. Перед валидацией DTO номер разбирается общей нормализацией контактов по phoneCountry (AR по умолчанию), сохраняется E.164. Sentinel SIN_ESPECIFICAR веб-формой не принимается. При ошибке сохраняются непарольные данные, страна и положительный tournamentId, пароль и CAPTCHA очищаются. Успешное создание аккаунта сохраняет автоматический вход и возвращает /torneo/ID#tournament-registration, если ID передан. Без корректного ID остаётся /?welcome=true. Внешний URL из формы не используется. Открытие формы на карточке — клиентское продолжение записи. Проверка применяется только к POST веб-формы.

```
POST /players/registro
        │
        ▼
┌───────────────────────────────────┐
│  1. RateLimitFilter               │
│  3 запроса / минуту с одного IP   │
│  429 → стоп                       │
└──────────────────┬────────────────┘
                   │
                   ▼
┌───────────────────────────────────┐
│  2. Honeypot                      │
│  Скрытое поле <input name=website>│
│  Боты заполняют → запрос отклонён │
│  + IP +2 к счётчику подозрений    │
└──────────────────┬────────────────┘
                   │
                   ▼
┌───────────────────────────────────┐
│  3. reCAPTCHA v3                  │
│  Проверяем g-recaptcha-response   │
│  score < порога → отклонён        │
│  + IP помечается как подозрит.    │
└──────────────────┬────────────────┘
                   │
                   ▼
┌───────────────────────────────────┐
│  4. @NoBotPattern / BotPattern    │
│  Валидация через аннотацию        │
│  на полях RegistroRequestDto      │
└──────────────────┬────────────────┘
                   │
                   ▼
┌───────────────────────────────────┐
│  5. @ValidDomain                  │
│  Проверка на disposable-email     │
│  домены (mailinator, tempmail...) │
└──────────────────┬────────────────┘
                   │
                   ▼
┌───────────────────────────────────┐
│  6. Bean Validation               │
│  @Valid на RegistroRequestDto:    │
│  формат email, длина полей,       │
│  совпадение паролей               │
└──────────────────┬────────────────┘
                   │
                   ▼
             PlayerService.registrarJugador()
```

**Защита от timing attacks:** при любой ошибке (несовпадение паролей, невалидные данные) контроллер делает `Thread.sleep(2–5 секунд random)` перед ответом.

**Счётчик подозрений:** каждый запрос на регистрацию +1, каждый провал +2. При счётчике ≥ 5 за 15 минут IP получает статус `BLOCKED` — одна попытка на каждые 15 минут.

---

## 9. Rate Limiting

Реализован через `RateLimitFilter` (Bucket4j + Guava Cache).

### Лимиты по категориям

| Категория | Пути | Лимит | Алгоритм |
|-----------|------|-------|----------|
| `AUTH` | `/login`, `/api/auth/**`, `/oauth2/**`, `/login/oauth2/**` | 10 req / мин | classic |
| `REGISTER` | Изменяющие запросы к `/players/registro`, `/api/players/registro`, `/recuperar-password/**`, `/api/password-reset/**`, `/double-registration/**` | 3 req / мин | classic |
| `BLOCKED` | IP с ≥5 провалами за 15 мин | 1 req / 15 мин | classic |
| `API` | `/api/**` (всё остальное) | 60 req / мин | greedy |
| `GENERAL` | Всё остальное | 200 req / мин | greedy |

**Статические ресурсы** (`/css/`, `/js/`, `/images/`, `/webjars/`, `favicon.ico`, `robots.txt`) — не учитываются.

**Whitelisted IP** (разработчики / владелец) — полностью обходят rate limiting. Список задаётся конфигурацией `app.security.whitelisted-ips` (переменная окружения на сервере) и не публикуется.

### Извлечение IP (приоритет)

```
1. CF-Connecting-IP  (Cloudflare)
2. X-Forwarded-For   (первый в списке)
3. X-Real-IP         (Nginx)
4. request.getRemoteAddr()
```

### Ответ при превышении

HTTP `429 Too Many Requests` + `Retry-After: 60`:

```json
{
  "success": false,
  "message": "Demasiados intentos. Intenta en 1 minuto.",
  "retryAfter": 60
}
```

---

## 10. Авторизация: роли и правила доступа

### Роли

| Роль | Тип пользователя | Права |
|------|-----------------|-------|
| `ROLE_PLAYER` | `PlayerPrincipal` | Дашборд, профиль, регистрация на турниры |
| `ROLE_ORGANIZER` | `Owner` | Управление своими турнирами, клубами, игроками |
| `ROLE_OWNER` | `Owner` | То же, что ORGANIZER (legacy, оба проверяются) |
| `ROLE_SUPER_ADMIN` | `Owner` | Полный доступ ко всему |

### Матрица доступа (SecurityConfig)

| Путь | Доступ |
|------|--------|
| `/`, `/torneos`, `/clubs/**`, `/ranking`, `/login` | Публичный |
| `/ig-story` | Публичный фиксированный редирект на главную с метками Instagram Stories |
| `/ig-bio`, `/ig-ru`, `/tg-calendar`, `/tg-posts`, `/wa-info`, `/wa-broadcast`, `/threads` | Публичные фиксированные 302-редиректы на главную со списком турниров и отдельными UTM-кампаниями; авторизация не требуется |
| `/players/registro`, `/api/auth/**` | Публичный |
| `/recuperar-password/**`, `/double-registration/complete` | Публичный |
| `/waitlist/confirm`, `/oauth2/**` | Публичный |
| `/ws/**`, `/actuator/health/**`, `/actuator/prometheus`, `/swagger-ui/**` | Публичный (prometheus снаружи закрыт Nginx, LFPT-0604) |
| `/css/**`, `/js/**`, `/images/**` | Публичный |
| `GET /api/king-of-court/tournaments/*/state` | Публичный |
| `GET /api/king-of-court/tournaments/*/ranking` | Публичный |
| `GET /api/king-of-court/ping` | Публичный |
| `/players/dashboard`, `/perfil/**`, `/players/lista` | Аутентифицированный (`authenticated()`) |
| `/admin/**` | `ROLE_OWNER` **или** `ROLE_SUPER_ADMIN` **или** `ROLE_ORGANIZER` |
| `/api/**` (остальное) | Аутентифицированный |
| `anyRequest()` | Аутентифицированный |

### Method-level security (`@PreAuthorize`)

Используется в REST API контроллерах поверх URL-правил:

```java
// TournamentController
@PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ORGANIZER')")
public ResponseEntity<TournamentDto> createTournament(...)

// AmericanoApiController
@PreAuthorize("hasRole('ADMIN') or @securityService.isRoundOrganizer(#roundId)")
public ResponseEntity<AmericanoRoundDto> startRound(...)
```

### Проверка владельца внутри контроллеров

Для ORGANIZER дополнительно проверяется, что турнир/клуб принадлежит этому Owner:

```java
if (!owner.isSuperAdmin()) {
    if (!tournament.getOwnerId().equals(owner.getId())) {
        throw new SecurityException("No tienes permiso para editar este torneo");
    }
}
```

---

## 11. Security Headers и CORS

### HTTP Security Headers

| Заголовок | Значение | Защищает от |
|-----------|----------|-------------|
| `X-Frame-Options` | `DENY` | Clickjacking |
| `X-Content-Type-Options` | `nosniff` | MIME sniffing |
| `Strict-Transport-Security` | `max-age=31536000; includeSubDomains` | Downgrade attacks |
| `Content-Security-Policy` | (см. ниже) | XSS, data injection |

**CSP политика:**
```
default-src 'self';
script-src 'self' 'unsafe-inline' cdnjs.cloudflare.com fonts.googleapis.com 
           www.google.com www.gstatic.com cdn.jsdelivr.net;
style-src 'self' 'unsafe-inline' cdnjs.cloudflare.com fonts.googleapis.com cdn.jsdelivr.net;
font-src 'self' fonts.gstatic.com cdnjs.cloudflare.com cdn.jsdelivr.net;
img-src 'self' data: https:;
connect-src 'self' www.google.com;
frame-src www.google.com;
frame-ancestors 'none';
```

Для Microsoft Clarity рабочая директива `script-src` разрешает загрузчик
`https://www.clarity.ms` и библиотеку `https://scripts.clarity.ms`. Запросы сбора данных
разрешает `connect-src` для доменов Clarity. Запуск скрипта зависит от согласия на аналитические cookies.

### CORS

Разрешённые origins:

```
http://localhost:8080
http://localhost:8081
http://localhost:3000
https://epadel.org
https://www.epadel.org
```

Разрешённые методы: `GET, POST, PUT, DELETE, OPTIONS`  
Credentials: `allowCredentials = true`  
Preflight cache: `maxAge = 3600s`  
Exposed headers: `Authorization`

### CSRF

CSRF **включён** для cookie-сессии по double-submit схеме:

- Spring Security `withHttpOnlyFalse()` repository выдаёт cookie `XSRF-TOKEN`;
- мутирующий запрос передаёт то же значение в `X-XSRF-TOKEN` (Thymeleaf-формы используют `_csrf`);
- `GET /api/auth/session` форсирует чтение токена через `csrfCookieFilter` и тем самым выдачу cookie;
- `POST /logout` и другие session-cookie мутации без корректной пары получают отказ в доступе:
  SPA-запрос с `Accept: application/json` или `application/problem+json` — фактический `403`
  без редиректа, legacy browser flow — `302 /error/403`;
- исключены Bearer-запросы, stateless JWT-операции `/api/auth/login` и `/api/auth/refresh`,
  а также служебные SockJS-запросы `/ws/**`.

Общее исключение `/api/auth/**` не используется: будущие session-based мутации в этом namespace
должны оставаться защищёнными.

### Web-сессия React и preview

`GET /api/auth/session` читает текущий `SecurityContext`/remember-me и всегда возвращает одну
типизированную схему для anonymous, `PlayerPrincipal` и `Owner`. Ответ `Cache-Control: no-store`,
JWT не выпускается, CSRF token остаётся только в cookie. Неизвестный authenticated principal
получает безопасный `application/problem+json` со стабильным `code`.

React shell хранится под `/web/**`. Статика доступна анонимно и не содержит пользовательских
данных. Маршруты `/preview` и `/preview/**` сервер проверяет на фактический
`ROLE_SUPER_ADMIN` до более широких правил; клиентский route guard не является границей доступа.
Production forward включается только явным `app.spa.routes`, пустым по умолчанию.

### Управление сессией

```java
sessionCreationPolicy = SessionCreationPolicy.IF_REQUIRED
```

Сессия создаётся только если нужна — при Form Login и OAuth2. JWT-запросы сессии не создают (stateless).

---

## 12. Матрица: кто как входит

| Пользователь | Способ | Что получает | Последующие запросы |
|-------------|--------|--------------|---------------------|
| Игрок (браузер) | Form Login | `JSESSIONID` cookie | Cookie в каждом запросе |
| Игрок (API-клиент) | `POST /api/auth/login` | `accessToken` + `refreshToken` | `Authorization: Bearer <token>` |
| Игрок (Google) | OAuth2 redirect | `JSESSIONID` + `Authorization` header | Cookie (браузер), header (API) |
| Администратор | Form Login | `JSESSIONID` cookie | Cookie в каждом запросе |
| Администратор | `POST /api/auth/login` | `accessToken` + `refreshToken` | `Authorization: Bearer <token>` |

`AuthController` аутентифицирует оба типа через `AuthenticationManager` и
`CompositeUserDetailsService`; повторного прямого поиска только в `PlayerRepository` нет.

### Lifecycle токенов

```
Регистрация
     │
     ▼
Email не подтверждён → LOGIN BLOCK
     │
     ▼ (подтверждает email)
isEnabled() = true
     │
     ▼
POST /api/auth/login → access (24ч) + refresh (7д)
     │
     ├── через 24ч access истёк
     │        │
     │        ▼
     │   POST /api/auth/refresh → новый access + новый refresh
     │
     ├── через 7д refresh истёк
     │        │
     │        ▼
     │   Нужен повторный логин
     │
     └── Пользователь деактивирован (activo=false)
              │
              ▼
         isEnabled()=false → validateToken()=false → 403 на следующем запросе
```

## Доступ к QR-атрибуции Reby

`/qr/reby/site` и `/qr/reby/telegram` — точные публичные маршруты; прочие `/qr/**`
не становятся публичными. `/api/admin/marketing/qr-stats` требует ROLE_SUPER_ADMIN
в SecurityConfig и дополнительно через @PreAuthorize. OWNER, ORGANIZER, ADMIN,
CLUB_ADMIN и PLAYER получают 403. Гость не получает данные. Отчёт — read-only,
без персональных идентификаторов. Назначения редиректов фиксированы на сервере.

## Маркетинговая атрибуция Meta

`/api/marketing/*` доступны анонимному посетителю, но изменяющие запросы требуют CSRF; контекст и события дополнительно требуют явного маркетингового согласия и случайного HttpOnly cookie. Вход/OAuth не сбрасывает cookie. Экспорт `/admin/marketing/export.csv` проверяет доступ Owner к выбранному турниру через TournamentAccessService. CSP добавляет только connect.facebook.net в script-src и connect.facebook.net/www.facebook.com в connect-src при включённом Pixel; остальные ограничения сохраняются. [Подробности](endpoints/meta-marketing.md).


/api/admin/marketing/qr-summary требует ROLE_SUPER_ADMIN на HTTP и method-security
уровнях. Обычные роли, включая CLUB_ADMIN, доступа не имеют. Учёт GET / с
разрешёнными QR UTM анонимный, без cookies и без изменения согласий Meta.

Календарный экспорт: анонимно разрешены только GET `/api/public/tournaments/{id}/calendar`, `/api/public/tournaments/{id}/calendar/google`, `/api/public/tournaments/{id}/calendar/event.ics`. Те же правила чтения активного мероприятия по прямой ссылке; нет OAuth-доступа к календарям и мутаций участия.


Публичное чтение UI v2: анонимные GET `/api/public/home`, `/api/public/catalog`, `/api/public/clubs` и `/api/public/clubs/{id}`. Это точечный allowlist; другие API сохраняют действующие требования авторизации.


`GET /api/public/events/{id}` доступен анонимно и возвращает безопасную веб-карточку, без контактов участников. `/preview/**` остаётся под SUPER_ADMIN, с X-Robots-Tag noindex; метаданные не расширяют авторизацию и не активируют production SPA routes.

## Аккаунт UI v2

Веб использует прежний `/login` с JSON content negotiation, серверную сессию и CSRF; JWT остаётся мобильным. Регистрация, profile/reset API и безопасный destination описаны в [контракте аккаунта](endpoints/account.md). Пароли, CAPTCHA и reset-ссылки не логируются.


### LFPT-0903: публичные live-снимки

GET/HEAD `/api/public/events/{eventId}/live` и `/api/public/king-of-court/{kingId}/live` разрешены анонимно, с проверкой active/не BORRADOR, no-store и безопасным DTO для всех ролей. [Контракт, ошибки, пакетное чтение и STOMP](endpoints/public-live.md). В `/topic/public/live/{eventId}` только invalidation после commit; wildcard SUBSCRIBE и клиентский SEND в публичный topic запрещены. Мутации и мобильный API прежние; preview остаётся SUPER_ADMIN.

## Авторизация интеграционного preview

Профиль `preview` используется только в [отдельном закрытом контуре](ui-v2-preview.md). Basic Auth на nginx проверяет любой входящий запрос до приложения. Далее действуют обычные form login, session, CSRF и роли; доступ к `/preview/**` остаётся только у SUPER_ADMIN. Внешний OAuth выключен, его маршруты не выполняют перехода к провайдеру. Управление seed/reset требует SUPER_ADMIN и CSRF, внешний редирект утилиты управления запрещён. Доступы генерируются локально и в Git не попадают.

## Календарь админки

`/api/admin/events/calendar` разрешён только действующим служебным ролям. Дополнительная серверная выборка ограничивает события, клубы и счётчики текущим владельцем, кроме глобальных ADMIN/SUPER_ADMIN. Подробности: [контракт](endpoints/admin-event-calendar.md).

## Предпочтительная сторона игры

Действующая регистрация предлагает необязательное playingSide рядом с уровнем. Google-профиль получает тот же вопрос при посещении кабинета. Отсутствие ответа не препятствует созданию аккаунта и не превращается в EITHER. В /perfil можно сохранить сторону отдельной кнопкой без изменения уровня и остальных несохранённых полей; обычное сохранение профиля также учитывает выбранную сторону. Если уровень не указан, форма явно показывает пустой вариант и не подставляет C9 автоматически.

Опрос содержит один вопрос о предпочтительной стороне без вводного пояснения. Если уровень отсутствует, для сохранения окна необходимо выбрать его; заполненный уровень повторно не спрашивается. Опрос подключён только к /perfil и /players/dashboard: нативный dialog, без предварительного выбора; Escape, закрытие, фон и «Позже» используют серверную отсрочку. Ошибка оставляет выбранный ответ. В публичных списках подпись каждого участника зависит от mostrarNivel; в административных списках и оплатах отсутствие ответа подписано явно. При объединении профилей показываются оба ответа и обязательный выбор при конфликте. Подробнее: LFPT-1270/LFPT-1271.
## Завершение имени нового OAuth-профиля

При включённом PLAYER_LATIN_NAMES_ENABLED новый OAuth-вход с неподдерживаемым
именем использует временный principal без PLAYER, профиля в БД, JWT и remember-me.
После явного заполнения латиницей применяется прежний success handler с сохранённым
назначением. Имена существующих игроков из Google не перезаписываются.
[Контракт](endpoints/player-names.md).
