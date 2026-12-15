# Архитектура приложения — padel-core-service

Среда агентской разработки перенесена на Codex: корневой `AGENTS.md`, правила и навыки в `.agents/`,
исполняемый Telegram-адаптер в `automation/telegram-relay/`. Порядок отдельной активации воркера —
[codex-migration.md](codex-migration.md); приложение и его схема развёртывания этим не меняются.

Приложение собирается одним Maven reactor с пятью модулями. В `padel-persistence` уже перенесены клубы, учётные записи, турнир, регистрации, запросы на подтверждение участия, ответы на предложение пары, уведомления о замене партнёра, хранение напоминаний по одиночным заявкам, журнал операций с одиночными заявками, оплаты и связанные JDBC-журналы. В этом модуле выполняются запросы публичного каталога, главной и календаря, а также пакетный подсчёт основных и резервных мест. Модуль также хранит проведение King of Court, Americano, матчи классической сетки, снимки игровых таблиц, журнал версий, ручные корректировки очков, классический рейтинг игроков и состояние Telegram-конвейера. Все JPA-сущности размещены в этом модуле. [Размещение исходников и тестов](../.agents/PROJECT.md#размещение-исходников) · [Текущая фаза хранения](modular-monolith/phase-6/README.md) · [Целевая архитектура из семи модулей](modular-monolith/target-architecture.md)

[Места кругового POINTS](modular-monolith/phase-3/round-robin-points-extraction.md) и компаратор RoundRobinRules.order также вычисляет engines; MapStruct связывает результат с исходными командами по индексу строки.

Подготовлена [фаза 4](modular-monolith/phase-4/README.md), #1374: baseline #1375 → finalOrder #1376 → application read-сценарий #1377 → приёмка #1378. Baseline #1375 включён через PR #1379, [итоговые места #1376](modular-monolith/phase-4/final-order-extraction.md) выделены в engines (10 вычислений, 24 обязательных вложенных типа). В #1377 [композиция круговой таблицы и итоговых мест перенесена в application](modular-monolith/phase-4/application-query.md); [Независимая техническая приёмка #1378](modular-monolith/phase-4/acceptance.md) включена через PR #1398, read-фаза завершена. [Фаза 5 / #1402](modular-monolith/phase-5/README.md) подготавливает сохранение круговых позиций и завершение; [Команда позиций #1404](modular-monolith/phase-5/position-command.md) уже в application с общей подготовкой standings для query/write; [Команда завершения #1405](modular-monolith/phase-5/finish-command.md) также принадлежит application. Фасад ConductChange и веб-DTO находятся в bootstrap. Реализации трёх портов кругового турнира и их MapStruct-мапперы находятся в `padel-persistence`. [Хранение Americano](modular-monolith/phase-6/americano-storage.md) [Независимая приёмка фазы 5](modular-monolith/phase-5/acceptance.md) подтверждает совместимость принятого JAR и фиксирует следующие границы. [Анализ](modular-monolith/phase-4/code-analysis.md) учитывает ответы initialize/finish внутри write-транзакции и точечные разрешения engines в guards.

---

## Содержание

1. [Общий обзор](#1-общий-обзор)
2. [Слои приложения](#2-слои-приложения)
3. [Конфигурация и среды запуска](#3-конфигурация-и-среды-запуска)
4. [База данных и миграции](#4-база-данных-и-миграции)
5. [Observability: метрики, логи, трейсинг](#5-observability)
6. [AOP: сквозные аспекты](#6-aop-сквозные-аспекты)
7. [Email и уведомления](#7-email-и-уведомления)
8. [WebSocket](#8-websocket)
9. [Docker и инфраструктура](#9-docker-и-инфраструктура)
10. [CI/CD и деплой](#10-cicd-и-деплой)

---

## 1. Общий обзор

**padel-core-service** — Spring Boot 4.x монолит. Действующие страницы рендерятся через
Thymeleaf; React UI v2 подключается поэкранно из независимой зоны `/web/**`, а `/app/**` остаётся
Expo web-клиентом 1Padel.App. REST API выставлен параллельно для мобильных и web-клиентов.

```
┌──────────────────────────────────────────────────────────────────┐
│                        Браузер / API Client                      │
└────────────────────────────┬─────────────────────────────────────┘
                             │ HTTPS
                             ▼
                    ┌────────────────┐
                    │  Nginx 1.18    │  rate limiting, SSL termination,
                    │  :443          │  proxy → :8080, /grafana/ → :3000
                    └───────┬────────┘
                            │
                            ▼
             ┌──────────────────────────────┐
             │   Spring Boot (Docker :8080) │
             │                              │
             │  ┌──────────────────────┐    │
             │  │   Filter Chain       │    │
             │  │  RateLimit → JWT     │    │
             │  │  → FormLogin / OAuth │    │
             │  └──────────┬───────────┘    │
             │             │                │
             │  ┌──────────▼───────────┐    │
             │  │     Controllers      │    │
             │  │  (MVC + REST)        │    │
             │  └──────────┬───────────┘    │
             │             │                │
             │  ┌──────────▼───────────┐    │
             │  │      Services        │    │
             │  │  (@Transactional)    │    │
             │  └──────────┬───────────┘    │
             │             │                │
             │  ┌──────────▼───────────┐    │
             │  │    Repositories      │    │
             │  │   (Spring Data JPA)  │    │
             │  └──────────┬───────────┘    │
             └─────────────┼────────────────┘
                           │
                           ▼
              ┌────────────────────────┐
              │  PostgreSQL 15         │
              │  (Docker :5432)        │
              └────────────────────────┘
```

**Стек:**
- Java 17 (source) / Java 21 (Docker/CI)
- Spring Boot 4.1 (Spring Framework 7, Spring Security 7, Hibernate 7, Jackson 3, Tomcat 11)
- PostgreSQL 15 + Liquibase
- Thymeleaf (SSR)
- React 19 + TypeScript + Vite + pnpm (`frontend/`, UI v2)
- Spring Security (JWT + Form Login + Google OAuth2)
- Spring WebSocket (STOMP/SockJS)
- Micrometer + Prometheus + Grafana + Loki
- Bucket4j, MapStruct, Lombok

### Сосуществование Thymeleaf, React и Expo

- React shell размещается в `classpath:/static/web/`; `/web/index.html` имеет `no-cache`,
  `/web/assets/**` — долгий immutable cache.
- `/preview/**` форвардится на React только после server-side проверки `ROLE_SUPER_ADMIN`.
- Production forward работает только для `GET|HEAD` patterns из `app.spa.routes`; список пуст
  по умолчанию, catch-all и серверные namespaces запрещены. Поэтому неизвестный URL остаётся `404`,
  а старый Thymeleaf-контроллер работает до явного переключения.
- Allowlist не меняет Security rules исходного URL. Откат экрана — удалить его pattern.
- `/app/**`, OAuth redirect и JWT-контракт Expo не меняются.
- React читает same-origin сессию через `GET /api/auth/session` и использует существующий
  double-submit CSRF. Maven ставит закреплённые Node/pnpm, запускает frozen install и Vite build,
  затем включает `target/generated-resources/frontend/static/web/**` в jar. Флаг
  `-Dskip.frontend=true` оставлен для локальных backend-итераций; production/CI его не используют.

---

## 2. Слои приложения

Reactor включает `padel-api-contract`, `padel-tournament-engines`, `padel-application`, `padel-persistence` и `padel-bootstrap`. Bootstrap собирает единственный Boot JAR и подключает `PersistenceConfiguration`. Сценарии и порты отделённых областей находятся в application, чистые алгоритмы в engines, выделенный HTTP-контракт клубов в api-contract. Persistence подключает хранилища к общим `DataSource` и `EntityManagerFactory`. [Клубы](modular-monolith/phase-6/club-persistence.md) · [Идентичность](modular-monolith/phase-6/identity-storage.md) · [Регистрации и оплаты](modular-monolith/phase-6/registration-payment-storage.md)

### Структура пакетов

Это пакеты оставшегося кода из корневого `src/main/java`, который компилирует bootstrap. Выделенные классы находятся в [соответствующих модулях](../.agents/PROJECT.md#размещение-исходников).

```
com.padle.core.padelcoreservice
├── config/           ← Spring конфиги (Security, WebSocket, Beans)
├── controller/
│   ├── view/         ← Thymeleaf-страницы (публичные)
│   ├── player/       ← Дашборд, профиль, сброс пароля
│   ├── admin/        ← Панель администратора
│   ├── api/          ← REST JSON endpoints
│   │   └── americano/
│   └── test/         ← Только для тестирования организатором
├── service/          ← Бизнес-логика
│   └── americano/
├── repository/       ← Spring Data JPA
│   └── americano/
├── model/            ← JPA entities
│   ├── americano/
│   └── enums/
├── dto/              ← Data Transfer Objects
│   └── americano/
├── mapper/           ← MapStruct mappers
│   └── americano/
├── security/         ← JWT, фильтры, OAuth2
│   └── oauth2/
├── aspect/           ← AOP (Timed, Counted, TrackErrors)
├── annotation/       ← Кастомные аннотации
├── metrics/          ← MetricsService, EmailMetricsService
├── validation/       ← @NoBotPattern, @ValidDomain
├── exception/        ← Кастомные исключения
├── logging/          ← MaskingConverter (маскировка PII в логах)
└── util/             ← SecurityUtils, PasswordGenerator
```

### Слой Controller

Два типа контроллеров живут рядом:

| Тип | Аннотация | Возвращает | Пример |
|-----|-----------|-----------|--------|
| MVC (Thymeleaf) | `@Controller` | `String` (имя шаблона) или `redirect:` | `AdminController`, `TorneosController` |
| REST API | `@RestController` | `ResponseEntity<T>` / JSON | `TournamentController`, `AmericanoApiController` |

**Правило:** контроллеры не содержат бизнес-логики — только маппинг запрос → сервис → ответ.

`config/PageModelAdvice` через `@ControllerAdvice` и `@ModelAttribute` добавляет общий атрибут `siteBaseUrl: String` в модели публичных страниц, кабинета игрока и админки. В Thymeleaf он доступен как `${siteBaseUrl}`. Значение берётся из `app.base-url` с удалением всех завершающих `/`; схема, порт и префикс пути сохраняются. Заголовки запроса на значение не влияют. Обработчики с `@ResponseBody` на методе или классе, включая `@RestController` и составные аннотации, исключаются. Письма используют отдельный Thymeleaf context. MVC-тесты подтверждают сохранение `Location` с существующими query-параметрами для `redirect:` и `RedirectView` без явного `RedirectAttributes`; глобальные настройки редиректов не менялись.

### Слой Service

Все сервисы по умолчанию `@Transactional(readOnly = true)` на уровне класса. Методы записи явно помечены `@Transactional`.

Ключевые сервисы:

| Сервис | Ответственность |
|--------|----------------|
| `TournamentService` | CRUD турниров + регистрация/отмена + waitlist |
| `DoubleTournamentRegistrationService` | Допуск, гостевой профиль, транзакция, токены и уведомления парной регистрации |
| `PairRegistrationCommand` (`padel-application`) | Запись готовой пары и неполной заявки, связывание партнёров, место, очередь и журнал завершённых предложений |
| `KingOfCourtService` | Логика формата King of Court, расчёт очков |
| `AmericanoService` | Americano: генерация раундов, статистика |
| `TeamAmericanoService` | Round Robin для фиксированных пар |
| `TeamPlayoffService` | Плей-офф квалификация + сетка |
| `BracketService` | Bracket-турниры, продвижение победителей |
| `PlayerService` | CRUD игроков, регистрация, подтверждение email |
| `EmailService` | Отправка всех транзакционных писем через Brevo SMTP |
| `PaymentService` | Учёт оплат |
| `RankingService` (`padel-application`) | Пересчёт классического рейтинга и обновление статистики участников матча |
| `JwtService` | Генерация/валидация JWT |
| `WebSocketService` | Публикация событий в STOMP-топики |

### Слой Repository

Чистые Spring Data JPA репозитории. Кастомные JPQL-запросы через `@Query`.

**Важно:** `TestTournamentController` работает напрямую через `DataSource` (JDBC), минуя JPA — только для внутреннего тестирования.

### Слой Mapper

Все преобразования entity ↔ DTO через **MapStruct** (`componentModel = "spring"`). Ручной маппинг в контроллерах и сервисах запрещён.

```
Entity → DTO:  mapper.toDto(entity)
DTO → Entity:  mapper.toEntity(dto)
```

Lombok отрабатывает до MapStruct — обеспечивается `lombok-mapstruct-binding` в POM.

---

## 3. Конфигурация и среды запуска

### Переменные окружения

Все секреты вынесены в env-переменные с дефолтами для dev:

| Переменная | Дефолт | Описание |
|-----------|--------|----------|
| `DB_URL` | `jdbc:postgresql://localhost:5432/player_padel_db` | JDBC URL |
| `DB_USERNAME` | `epadel_user` | Пользователь БД |
| `DB_PASSWORD` | _(из yml)_ | Пароль БД |
| `JWT_SECRET` | _(из yml)_ | HMAC-ключ подписи JWT |
| `JWT_EXPIRATION` | `86400000` | TTL access token (мс) |
| `JWT_REFRESH_EXPIRATION` | `604800000` | TTL refresh token (мс) |
| `MAIL_USERNAME` | _(из yml)_ | SMTP логин Brevo |
| `MAIL_PASSWORD` | _(из yml)_ | SMTP пароль |
| EMAIL_SUPPORT_ADDRESS | soporte@1-padel.com | Адрес для ссылки Contacto в письмах |
| `GOOGLE_CLIENT_ID` | _(из yml)_ | OAuth2 Google |
| `GOOGLE_CLIENT_SECRET` | _(из yml)_ | OAuth2 Google |
| `SITE_KEY` / `SECRET_KEY` | _(из yml)_ | reCAPTCHA v3 |
| `LOKI_ENABLED` | `false` в приложении; `true` в Docker Compose | Включает отправку логов в Loki независимо от профиля |
| `LOKI_URL` | `http://loki:3100/...` | Адрес Loki |
| `APP_BASE_URL` | `http://localhost:8080` | Свойство `app.base-url`: источник `siteBaseUrl` для моделей страниц и базовый URL для всех пользовательских ссылок на сайт в письмах (`EmailService`/`TournamentService`/`DoubleTournamentRegistrationService` и др. — единая точка, в шаблонах `templates/email/**` домен не хардкодится, LFPT-0618). На проде должен быть публичным доменом сайта (`https://1-padel.com`), а не серверным доменом из раздела «Сервер» ниже — это два разных адреса. |

### Локальный запуск

```bash
# Сборка без тестов; обязательный verify выполняется отдельно с тестовой PostgreSQL.
./mvnw clean package -DskipTests

# Запуск с окружением своей БД и интеграций.
java -jar padel-bootstrap/target/padel-core-service-0.0.1-SNAPSHOT.jar

# Полный стек: приложение + postgres + loki + prometheus + grafana.
docker compose up -d
```

### Конфигурация подключений (HikariCP)

```yaml
hikari:
  maximum-pool-size: 10    # env: DB_POOL_SIZE
  minimum-idle: 5          # env: DB_MIN_IDLE
  connection-timeout: 30000
```

### Важные флаги

| Флаг | Dev | Prod |
|------|-----|------|
| `JPA_DDL_AUTO` | `none` | `validate` |
| `THYMELEAF_CACHE` | `false` | `true` |
| `AUTO_CONFIRM_EMAIL` | `false` | `false` |
| `LOKI_ENABLED` | `false` | `false` |
| `JPA_SHOW_SQL` | `false` | `false` |

Для `LOKI_ENABLED` указаны умолчания приложения. В `docker-compose.yml`
используется `${LOKI_ENABLED:-true}`, поэтому Compose по умолчанию включает Loki.
Сам профиль `prod` или `production` отправку логов не включает.

---

## 4. База данных и миграции

### Liquibase

- **Только Liquibase** управляет схемой (`ddl-auto = none`).
- Файлы миграций находятся в `padel-persistence/src/main/resources/db/changelog/versions/`.
- Мастер-файл расположен в `padel-persistence/src/main/resources/db/changelog/changelog-master.yaml`. Порядок include определяет порядок выполнения.
- Текущая версия: **v1.105**

**Добавление новой миграции:**
```
1. Создать файл `padel-persistence/src/main/resources/db/changelog/versions/v1.XX-<описание>.yaml` со следующим номером.
2. Добавить в конец changelog-master.yaml:
   - include:
       file: versions/v1.XX-<описание>.yaml
       relativeToChangelogFile: true
```

### Именование таблиц

Все таблицы с суффиксом `_db`:
- `player_padel_db`, `owners_db`, `club_db`
- `tournaments_db`, `tournament_registrations_db`, `payments_db`
- `matches_db`, `ranking_db`
- `tournament_king_of_court_db`, `king_of_court_*_db`
- `americano_*_db`, `court_players_db`

### Транзакционность

- Read-only операции: `@Transactional(readOnly = true)` (дефолт на классе)
- Write операции: `@Transactional` на методе (переопределяет дефолт)
- `open-in-view: false` — соединение с БД не держится открытым в слое представления

---

## 5. Observability

### Стек

```
Spring Boot → Micrometer → Prometheus (scrape /actuator/prometheus)
                                    │
                                    ▼
                             Prometheus :9090
                                    │
                               Grafana :3000 (/grafana/)
                                    │
                    ┌──────────────┴──────────────┐
                    │                             │
              JVM дашборд                  APM дашборд

Spring Boot → loki4j appender (JSON-шаблон сообщения) → Loki :3100
                                              │
                                        Grafana Loki datasource
                                              │
                                        Application Logs дашборд

CrowdSec → Prometheus scrape :6060 → Grafana CrowdSec дашборд
```

### Grafana дашборды

| Дашборд | Что смотреть |
|---------|-------------|
| **JVM Micrometer** | Heap, GC, thread pool, CPU load |
| **SpringBoot APM** | HTTP latency, error rate, throughput |
| **Application Logs** | Лог-стримы в реальном времени (фильтр по уровню, тексту) |
| **Email Business Metrics** | Дневной лимит писем, ошибки, распределение по типам |
| **CrowdSec Security** | Активные блокировки IP, алерты, атаки |

Grafana: `https://epadel.org/grafana/`

### Prometheus метрики приложения

#### Автоматические (Spring Boot Actuator)

| Метрика | Описание |
|---------|----------|
| `http.server.requests` | Latency, count, error rate по эндпоинтам |
| `hikari.connections.*` | Состояние пула БД |
| `jvm.memory.*` | Heap, non-heap |
| `jvm.gc.*` | GC паузы, коллекции |
| `system.cpu.usage` | CPU нагрузка |

#### Кастомные (Email)

| Метрика | Тип | Описание |
|---------|-----|----------|
| `email.daily.total` | Gauge | Отправлено писем сегодня |
| `email.daily.limit` | Gauge | Дневной лимит (300) |
| `email.send.attempts{type}` | Counter | Попыток отправки по типу |
| `email.sent.total{type}` | Counter | Успешно отправлено |
| `email.errors.total{type,error}` | Counter | Ошибок при отправке |
| `email.rejected.total{type,reason}` | Counter | Отклонено (превышен лимит) |

Типы писем в тегах: `REGISTRATION_CONFIRMATION`, `TOURNAMENT_CONFIRMATION`, `VACANCY_INVITATION`, `WAITLIST_NOTIFICATION`, `NEW_PARTNER_INVITATION`, `PASSWORD_RESET`

#### Кастомные (через AOP-аннотации)

Метрики создаются автоматически для методов, помеченных `@Timed`, `@Counted`, `@TrackErrors` — подробнее в разделе 6.

### Логирование

Формат — структурированный JSON: файл `*-json.log` пишет встроенный `ch.qos.logback.classic.encoder.JsonEncoder`, в Loki уходит JSON-шаблон сообщения через `loki-logback-appender` 2.x (метки `app/host/level/environment`, без structured metadata) — см. `logback-spring.xml`.

В основной конфигурации `logback-spring.xml` создание, запуск и подключение
Loki-аппендера зависят от `logging.loki.enabled`. При `false` или отсутствии
свойства аппендер не создаётся и HTTP-запросов к Loki нет; при `true` к логгеру
`com.padle.core` подключается один запущенный Loki-аппендер.
При явной перезагрузке конфигурации с переходом `true → false` прежний аппендер
останавливается, последующие сообщения в Loki не отправляются.
Профиль `preview` использует отдельный `logback-preview.xml` с отключённым Loki.

```yaml
logging:
  level:
    com.padle.core: INFO       # env: LOG_LEVEL
    org.springframework.security: WARN
    org.hibernate: WARN
```

**Маскировка PII:** `MaskingConverter` скрывает чувствительные данные (email, телефоны) в логах перед отправкой в Loki.

**Ротация файлов:**
- `max-file-size: 10MB`
- `max-history: 30` дней
- `total-size-cap: 1GB`

### Actuator endpoints

Эндпоинты (`/actuator/*`, LFPT-0604):

| Endpoint | Доступ |
|---------|----------|
| `/actuator/health`, `/actuator/health/{liveness,readiness}` | Анонимно; снаружи через Nginx — тоже (мониторинг, readiness деплоя) |
| `/actuator/prometheus` | Анонимно, но только изнутри Docker-сети (скрейп Prometheus `padel-app:8080`); снаружи Nginx отдаёт 404 |
| `/actuator/metrics`, `/actuator/info`, `/actuator/loggers` | Только после логина; в prod не выставлены (`exposure: health,prometheus`) |

Снаружи Nginx пропускает из `/actuator` только `health`, остальное — 404.

---

## 6. AOP: сквозные аспекты

Три кастомных аннотации для инструментирования методов сервисного слоя:

### `@Timed`

Измеряет latency метода и пишет в Prometheus `Timer`.

```java
@Timed(name = "tournament.register", description = "Player registration time")
public TournamentRegistrationDto registerPlayer(Long tournamentId, Long playerId) { ... }
```

**Поведение:**
- При успехе → `Timer.stop(sample)` с тегами
- При ошибке → `Timer.stop(sample)` + добавляет тег `error=ExceptionClassName`
- Имя метрики: если `name` не задан → `ClassName.methodName`
- Теги в формате `"key=value"` в массиве `tags`

### `@Counted`

Инкрементирует `Counter` при каждом вызове метода.

```java
@Counted(name = "player.registration.attempts", description = "Registration attempts")
public PlayerResponseDto registrarJugador(RegistroRequestDto request) { ... }
```

**Поведение:**
- Срабатывает **до** выполнения (`@Before`)
- Дополнительно считает по типу результата (`AfterReturning`)

### `@TrackErrors`

Инкрементирует `Counter` только при выбросе исключения.

```java
@TrackErrors(name = "email.send.errors", exceptions = {MailException.class})
public void sendEmail(...) { ... }
```

**Поведение:**
- Срабатывает только при `@AfterThrowing`
- Если `exceptions = {}` — трекает все исключения
- Автоматически добавляет тег `exception=ExceptionClassName`

### Принцип работы

```
Вызов метода сервиса
        │
        ▼
   TimedAspect.measure()      ← @Around
        │
        ▼
   CountedAspect.count()      ← @Before
        │
        ▼
   [метод выполняется]
        │
        ├── успех → CountedAspect.countWithResult() [@AfterReturning]
        │            TimedAspect завершает таймер
        │
        └── ошибка → TrackErrorsAspect.trackError() [@AfterThrowing]
                      TimedAspect завершает таймер с тегом error=...
```

---

## 7. Email и уведомления

### Провайдер

**Brevo (ex Sendinblue)** через SMTP-relay:
- Host: `smtp-relay.brevo.com:587`
- STARTTLS обязателен
- Дневной лимит: **300 писем** (отслеживается через `EmailMetricsService`)

### Шаблоны

HTML-письма используют Thymeleaf-шаблоны в `padel-integrations/src/main/resources/templates/email/`:

| Шаблон | Событие-триггер |
|--------|----------------|
| `bienvenida.html` | Регистрация нового игрока |
| `confirmacion.html` | Ожидание подтверждения email |
| `tournament-confirmation.html` | Регистрация на турнир подтверждена |
| `new-partner-invitation.html` | Приглашение партнёра в пару |
| `vacancy-invitation.html` | Приглашение из листа ожидания |
| `waitlist-notification.html` | Попал в лист ожидания |
| `no-spots-left.html` | Мест нет совсем |
| `recuperar-password.html` | Сброс пароля |
| `registration-cancelled.html` | Отмена регистрации на турнир (LFPT-0752) |
| `registration-moved-to-reserve.html` | Перевод из основного состава в резерв администратором (LFPT-0752) |

### Защита от переспама

При превышении лимита (`email.daily.total >= email.daily.limit`):
- Письмо не отправляется
- `EmailMetricsService.recordEmailRejected()` инкрементирует счётчик

### Cron-задача: лист ожидания

```
0 */10 * * * *  →  TournamentService.checkExpiredInvitations()
```
Резерв продвигается автоматически при освобождении места. Парный состав и очередь изменяются под блокировкой турнира.

---

## 8. WebSocket

Используется только для формата **King of Court** — real-time обновления состояния турнира на экране организатора и зрителей.

### Конфигурация

```java
// WebSocketConfig
registry.addEndpoint("/ws").withSockJS();  // SockJS fallback
registry.enableSimpleBroker("/topic");
registry.setApplicationDestinationPrefixes("/app");
```

### Топики

| Топик | Кто подписывается | Когда публикуется |
|-------|------------------|------------------|
| `/topic/king-of-court/{tournamentId}` | Браузер организатора, зрители | После сохранения результата матча или перехода раунда |

### WebSocketService

```java
simpMessagingTemplate.convertAndSend(
    "/topic/king-of-court/" + tournamentId,
    stateDTO
);
```

Публикует полный `KingOfCourtStateDTO` — клиент перерисовывает весь экран.

---

## 9. Docker и инфраструктура

Актуальная инвентаризация production на 19.11.2026, ресурсный расчёт и ограничения приведены
в [реестре Swarm](swarm/README.md), целевая схема — в [ADR-0001](swarm/adr/0001-single-vm.md).

Изолированный локальный полный стек LFPT-1208 запускается через
`automation/swarm/lab.py`: отдельный Engine 4 GiB / 2 CPU, одна app replica,
синтетическая PostgreSQL, private overlay, digest-образы и Swarm secrets/configs.
[Запуск и границы проверок](swarm/lab.md).

LFPT-1209 добавляет [репетицию сохранения данных](swarm/data-recovery.md):
явные external volumes, custom backup PostgreSQL, отдельный restore volume,
остановленные копии Grafana/Prometheus/Loki, проверка одного писателя и возврат
Compose на актуальные тома после Swarm. v1.88 устраняет зависимость индексной
функции телефона от search_path при pg_restore без изменения нормализации.
RabbitMQ исключён пересмотром 20.11.2026: выбран внутренний REST между app tasks,
без изменения браузерного WS/STOMP-контракта. Сеть `events` и резерв ключа готовы;
endpoint, after-commit fan-out/retry/dedup и восстановление пропусков — #1211.
gRPC рассмотрен и отложен; результаты одной JVM не доказывают достаточность двух.
Владелец согласовал полный стек Swarm на одной ВМ с двумя app tasks. Сейчас проверены
Compose и одна JVM. Допуск production требует проверки памяти и репетиции #1217.
Владелец выбрал текущие 4 GiB RAM (3911 MiB по ОС) для стенда. Добавочная оценка
второй JVM и Redis оставляет около 1231 MiB MemAvailable до расходов REST. Достаточность
проверяется нагрузкой; первый режим обновления — stop-first, parallelism=1.
Приняты цели стенда 15 min первичного окна, 5 min возврата приложения,
30 min restore БД и аварийный RPO ≤24 h с обязательной проверкой.

### Сервисы docker-compose

| Сервис | Image | Порт (host) | Описание |
|--------|-------|-------------|----------|
| `padel-app` | custom build | `8080` | Spring Boot приложение |
| `postgres` | `postgres:15` | `5432` | База данных |
| `loki` | `grafana/loki:3.0.0` | `3100` | Агрегатор логов |
| `prometheus` | `prom/prometheus:2.53.0` | `9090` | Сбор метрик |
| `grafana` | `grafana/grafana:11.0.0` | `3000` | Визуализация |

В репозитории сервисы подключены к `padel-network` (bridge), порты Compose опубликованы без
ограничения интерфейса. Read-only проверка production 19.11.2026 подтвердила loopback
для портов приложения, PostgreSQL и мониторинга. Nginx работает на хосте на 80/443.
Его TLS, real-IP и интеграция CrowdSec/UFW переносятся и проверяются по #1208.

### Зависимости запуска

```
postgres (healthcheck: pg_isready)
    └── padel-app (depends_on: postgres healthy)

loki
prometheus
    └── grafana (depends_on: loki, prometheus)
```

### Volumes

| Volume | Монтируется в | Содержимое |
|--------|--------------|-----------|
| `postgres_data` | `/var/lib/postgresql/data` | Данные PostgreSQL |
| `loki-data` | `/loki` | Индексы и чанки логов |
| `prometheus-data` | `/prometheus` | TSDB метрик (retention 30d) |
| `grafana-data` | `/var/lib/grafana` | Дашборды, datasources |
| `./logs` | `/app/logs` | Логи приложения (bind mount) |

### Конфигурация Prometheus scrape

Текущий `prometheus.yml` опрашивает `padel-app:8080` по `/actuator/prometheus` каждые
10 секунд. Для двух реплик #1216 вводит discovery каждой task и service/task/node/revision
labels. Один балансируемый адрес не доказывает наличие метрик обоих процессов.
Базовые probes уже включены, effective production health, Docker healthcheck и завершение
активных операций проверяются по #1216.

---

## 10. CI/CD и деплой

### GitHub Actions

В PR Check после сборки приложения отдельно запускается `python3 automation/openapi-probe/verify.py`: два ожидаемых отказа исходных шаблонов, две чистые генерации Java DTO, JSON/MapStruct/Jakarta-проверки, сравнение исходников, Java 17 bytecode и дерево зависимостей. Evidence публикуется артефактом `openapi-dto-probe`. Проба не входит в reactor или выпускаемый jar. [Конфигурация и ограничения](modular-monolith/phase-2/generator-probe.md).

Браузерная матрица модульного пилота проверяет отдельные restore MESSAGE и конечный UI legacy/React, переход после квалификации с отрицательными случаями и функциональный API Expo через явно обозначенный QA-адаптер шлюза. После выпуска/отката выполняются ранние 9/16/SF; результаты сохранены в `modular-pilot-qa`. [Границы приёмки](modular-monolith/phase-1/followup-2026-11-20.md).

Для [ручного выпуска или hotfix](weekly-releases.md) ответственный запускает `.github/workflows/production-release.yml`.

1. CI собирает jar с React/Expo, проверяет Vite graph и SHA-256 каждого ресурса; собирает закреплённый runtime-образ с метками revision/jar SHA.
2. На сервер передаются пакет `image.tar` + публичный manifest и автономный Python runner. Сервер не пересобирает образ.
3. Runner сохраняет приватные снимки фактического Compose/env/secrets и исходного работающего образа. Candidate проверяется до переключения; приложение запускается по точному image ID без пересоздания зависимых сервисов.
4. Readiness, `X-Release-Revision`, HTTP-хеши, cache headers, 404 missing chunk и прежняя публичная главная подтверждают выпуск. После smoke фиксируются версия и указатели current/previous.
5. При сбое восстанавливаются образ, Compose/env и метаданные предыдущего выпуска; незавершённая операция оставляет журнал для `recover`. Старые hashed React chunks сохраняются для открытых вкладок.

[Подробности, команды восстановления и границы гарантий](ui-v2-release.md). Это транзакционное управление выпуском с перезапуском одного контейнера; zero-downtime и откат данных/миграций не обещаются. Production SPA allowlist остаётся пустым.

### Сервер

| Параметр | Значение |
|---------|---------|
| IP | не публикуется (приватная заметка, `.agents/SECURITY.md`) |
| Домен | `epadel.org` (инфраструктурный — SSH, Grafana, имена сервисных учёток; не публичный домен сайта, см. `APP_BASE_URL` выше) |
| ОС | Ubuntu 22.04.5 LTS |
| Docker Compose | `/opt/padel-app/docker-compose.yml` |
| Снимки выпусков / журнал | `/opt/padel-app/releases/`, `/opt/padel-app/release-state/` (приватные) |

### Локальная сборка для диагностики

```bash
# Сборка образа
docker compose build --no-cache padel-app

# Запуск полного стека
docker compose up -d

# Логи приложения
docker compose logs -f padel-app

# Статус контейнеров
docker compose ps
```

### Тесты

Тесты поднимают полный Spring-контекст и требуют реальный PostgreSQL.

В CI (GitHub Actions) поднимается service container:
```yaml
services:
  postgres:
    image: postgres:15
    env:
      POSTGRES_USER: epadel_user
      POSTGRES_PASSWORD: test
      POSTGRES_DB: player_padel_db
```

Запуск локально:
```bash
./mvnw clean verify   # требует PostgreSQL на localhost:5432
```

## Измерение рекламы Meta

JPA callback записывает JDBC-журнал и outbox в `padel-persistence` в транзакции регистрации или оплаты. Bootstrap получает контекст согласия и выполняет фоновую доставку CAPI. Включение и токен задаются конфигурацией. [Контракт и ограничения](endpoints/meta-marketing.md).


### Серверные метаданные SPA

`SpaPageService` формирует SEO head для распознанных карточек события/клуба, сохраняя script/link Vite. Работает только внутри уже сопоставленных `SpaForwardHandlerMapping` путей: `/preview/**` закрыт и noindex; боевые пути останутся legacy до отдельного изменения allowlist. Метаданные экранируются, HTML no-store, неизвестные id дают 404, хранилище — 503. Canonical основан на app.base-url.


### Ресурсы и логирование тестов

Maven Surefire задаёт общий бюджет тестового JVM: Hikari maximum-pool-size=4, minimum-idle=0, Spring context cache=8. Это предотвращает исчерпание соединений PostgreSQL при нескольких кешированных контекстах. `src/test/resources/logback-test.xml` выводит маскированные сообщения в консоль без Loki/Telegram и файловых аппендеров. Настройки не включаются в production jar и не меняют пулы или логирование приложения.

`LokiLoggingConfigurationTest` отдельно проверяет основную конфигурацию
`logback-spring.xml` через Spring Boot LoggingSystem в дочерних JVM,
без PostgreSQL и внешних сервисов. Локальный HTTP-сервер подтверждает доставку
контрольного сообщения при включённом Loki и отсутствие запросов при выключенном.
Проверяются отсутствие свойства, значения `false` и `true` во всей матрице профилей,
повторная загрузка с `false`, переход `true → false`, а также сохранение остальных
аппендеров, уровня и `additivity` логгера `com.padle.core`.

## Закрытая интеграционная среда UI v2

Отдельный профиль `preview` и Compose-проект используют собственные PostgreSQL/Mailpit, синтетический seed и nginx с Basic Auth. Приложение не имеет исходящего маршрута; в профиле не регистрируются scheduled jobs и внешние log appenders. Конфигурация и UUID-маркер БД проверяются до Liquibase; обычные профили сохраняют прежнее поведение. [Запуск и проверка](ui-v2-preview.md), [контракт диагностики](endpoints/ui-preview.md). PR Check проверяет сетевую изоляцию и реальные браузеры, затем останавливает собственный контур.

В задании `browser-marketing` сценарий `RegistrationSourceBrowserTest` использует отдельный сервис `signup-postgres` через `REGISTRATION_BROWSER_QA_DB_URL`. Общие Telegram и административные сценарии сохраняют прежнюю БД. Изоляция не даёт синтетическому каталогу соседних проверок разрастаться на главной странице мобильного WebKit; сам путь через главную, создание аккаунта и реальную запись пары сохраняется.

Кампании Telegram используют отдельную PostgreSQL-очередь и неизменяемый снимок текста/адресатов, существующие transport и ledger; [контракт и ограничения](endpoints/player-telegram.md). Флаг отправки по умолчанию выключен.

Журнал `tournament_result_exports` хранит факт формирования универсального отчёта: субъект, время UTC, турнир, формат, контактный режим и число строк. Телефонов, результатов и содержимого файла в журнале нет. Таблица сохраняет аудит независимо от удаления мероприятия. См. [контракт экспорта](endpoints/tournament-results-export.md).

## Отдельная запись на асадо (v1.102)

`community_asado_signup`: составной ключ tournament_id/player_id, telegram, people, payment_method, unit_price, amount_paid, active, version, updated_at.
`community_asado_change`: снимки каждой версии, action, actor_id, organizer, changed_at; запись и история атомарны.
Оплаты отменённых заявок сохраняются. Турнирные регистрации и платежи не изменяются. [Контракт](endpoints/asado.md).

## Голосование сообщества (v1.103)

Таблицы community_award_vote, community_award_eligibility, community_award_proposal. [Контракт](community-awards.md).

## Кандидаты наград без профиля (v1.104)

community_award_guest_candidate хранит утверждённых кандидатов отдельно от аккаунтов. В голосе заполняется ровно одно из candidate_id/guest_candidate_key. Голосующий всегда ссылается на player_padel_db. [Контракт](community-awards.md).
