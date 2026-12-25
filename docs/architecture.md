# Запуск и эксплуатация padel-core-service

Приложение собирается из семи Maven-модулей и запускается как один Spring Boot JAR. Граф Maven, владельцы кода, транзакции и устройство PostgreSQL описаны на [странице архитектуры многомодульного монолита](modular-monolith/target-architecture.md). Эта страница описывает настройки, работу клиентов, мониторинг и выпуск.

[Архивная редакция схемы](https://github.com/UstinKO/padel-core-service/blob/a21ae770033aad8d44cb0e472adf8cbb56ad94eb/docs/architecture.md) сохраняет прежние схемы и описания для истории.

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

Spring Boot обслуживает браузерные и API-запросы за внешним прокси. Общие фильтры проверяют сессию, JWT или вход через OAuth2. Выделенные HTTP-адаптеры используют прикладные сценарии и порты. Существующие операции хранения работают в общей PostgreSQL 15.

Thymeleaf рендерит серверные страницы, React UI v2 использует ресурсы под `/web/`, Expo web-клиент 1Padel.App — под `/app/`. Все три получают HTTP-ответы от одного процесса. [Границы публичного веб-контура](modular-monolith/phase-7/acceptance.md), [границы личного контура](modular-monolith/phase-8/acceptance.md)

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

BOM Spring Boot 4.1.4 задаёт совместимые версии Spring Framework, Spring Security, Tomcat 11.0.30, Hibernate, PostgreSQL JDBC 42.7.15 и Thymeleaf 3.1.7. Корневой POM отдельно задаёт Jackson 3.3.1, Logback 1.6.10 и Commons Codec 1.23.0. Maven Enforcer проверяет минимальные версии Tomcat, PostgreSQL JDBC и Thymeleaf с учётом транзитивных зависимостей. [LFPT-2116](https://github.com/UstinKO/padel-core-service/issues/2116)

### Сосуществование Thymeleaf, React и Expo

- React shell размещается в `classpath:/static/web/`. `/web/index.html` получает `no-cache`, `/web/assets/**` получает долгий immutable cache.
- `/preview/**` выбирает оболочку React. Доступ проверяют `SecurityConfig` и `PreviewPagePolicy` с учётом профиля, метода, маршрута и роли.
- `app.spa.routes` задаёт сопоставление `GET` и `HEAD` для обычных SPA-маршрутов. Конфигурация выпуска допускает пустой список и согласованный маршрут кабинета `/players/dashboard`. Обычные настройки безопасности исходного URL продолжают применяться.
- `/app/` открывает статический экспорт Expo. Приватные мобильные данные доступны через JWT, React читает сессию через `GET /api/auth/session` и использует CSRF для изменяющих запросов.
- Maven собирает React через зафиксированные Node/pnpm и помещает результат из `target/generated-resources/frontend/static/web/` в JAR. Scoped CI бэкенда и быстрые локальные проверки могут использовать `-Dskip.frontend=true`. Полная проверка кандидата и пакет релиза включают React и опубликованный экспорт Expo.

---

## 2. Слои приложения

Семь модулей используют собственные каталоги `src/`. Для новой функции выбирай владельца по назначению кода и проверяй прямые зависимости в его POM. Пакеты `com.padle.core.padelcoreservice.*` сохранились в нескольких модулях. [Карта модулей](modular-monolith/target-architecture.md) · [Рабочие пути](../.agents/PROJECT.md#размещение-исходников)

### HTTP-входы

В `padel-web` находятся пользовательские и административные MVC-контроллеры, REST-контроллеры, формы и представления. `AdminController` возвращает имя Thymeleaf-шаблона или перенаправление. `TournamentController` отдаёт данные через REST. При вводе результата плей-офф HTTP-контроллер проверяет, может ли организатор управлять указанным матчем, и вызывает команду сохранения счёта. [Административные страницы](../padel-web/src/main/java/com/padle/core/web/admin/AdminController.java) · [REST турниров](../padel-web/src/main/java/com/padle/core/padelcoreservice/controller/TournamentController.java) · [Ввод результата](../padel-web/src/main/java/com/padle/core/web/conduct/playoff/TeamPlayoffViewController.java)

Глобальный `PageModelAdvice` подключён в `padel-bootstrap`. Для серверных HTML-страниц он добавляет `siteBaseUrl` из `app.base-url` и убирает завершающие косые черты. Письма формируют ссылки в собственном контексте Thymeleaf. При перенаправлении сохраняются query-параметры адреса. Bootstrap также собирает безопасность, сессии, WebSocket-брокер и служебные входы. [Код PageModelAdvice](../padel-bootstrap/src/main/java/com/padle/core/padelcoreservice/config/PageModelAdvice.java) · [Проверка редиректа](../padel-bootstrap/src/test/java/com/padle/core/padelcoreservice/config/PageModelAdviceMvcTest.java) · [Реестр служебных входов](modular-monolith/bootstrap-ownership.md)

### Прикладные операции и хранение

Сценарии и порты хранения принадлежат `padel-application`, алгоритмы подбора пар и посева — `padel-tournament-engines`. `padel-persistence` преобразует прикладные модели в JPA-данные или SQL-параметры. Например, `TeamPlayoffWrites` объявляет операции записи матча, а `JpaTeamPlayoffWrites` сохраняет результат через репозиторий. [Порт записи](../padel-application/src/main/java/com/padle/core/application/conduct/playoff/TeamPlayoffWrites.java) · [Реализация JPA](../padel-persistence/src/main/java/com/padle/core/persistence/conduct/americano/JpaTeamPlayoffWrites.java)

Два фасада регистрации сохранили общий Java-пакет. `TournamentService` расположен в `padel-web` и собирает модели для HTTP-клиентов. `DoubleTournamentRegistrationService` расположен в `padel-bootstrap` и связывает сценарий парной записи с действующими адаптерами. Правила формирования пары реализует `PairTournamentRegistration` в `padel-application`. [Фасад турниров](../padel-web/src/main/java/com/padle/core/padelcoreservice/service/TournamentService.java) · [Связывание парной регистрации](../padel-bootstrap/src/main/java/com/padle/core/padelcoreservice/service/DoubleTournamentRegistrationService.java) · [Сценарий парной записи](../padel-application/src/main/java/com/padle/core/application/registration/PairTournamentRegistration.java)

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
- Текущая версия: **v1.112**

**Добавление новой миграции:**
```
1. Создать файл `padel-persistence/src/main/resources/db/changelog/versions/v1.XX-<описание>.yaml` со следующим номером.
2. Добавить в конец changelog-master.yaml:
   - include:
       file: versions/v1.XX-<описание>.yaml
       relativeToChangelogFile: true
```

### Именование таблиц

Основные игровые таблицы используют существующие имена, в том числе `player_padel_db`, `owners_db`, `tournaments_db`, `tournament_registrations_db` и `payments_db`. Часть более поздних таблиц хранит версионную историю, очереди доставки и аудит. [Справочник схемы](database-architecture.md)

### Транзакционность

При сохранении счёта плей-офф `ConductChangeAspect` перехватывает команду `@ConductChange` и открывает транзакцию через `TransactionTemplate` либо присоединяется к текущей. `ConductHistoryCommands` блокирует турнир, проверяет переданную версию и ключ повтора, снимает состояние до и после команды. При откате отменяются и изменение счёта, и запись истории. В конфигурации приложения `open-in-view: false`, поэтому данные для ответа загружаются внутри читающего сценария. [Аспект транзакции](../padel-bootstrap/src/main/java/com/padle/core/padelcoreservice/service/conduct/ConductChangeAspect.java) · [История проведения](../padel-application/src/main/java/com/padle/core/application/conduct/history/ConductHistoryCommands.java) · [Сквозные проверки истории](../padel-bootstrap/src/test/java/com/padle/core/padelcoreservice/service/conduct/TournamentConductHistoryIntegrationTest.java)

Для активной транзакции `WebSocketService` регистрирует отправку STOMP через `AfterCommit`. Если БД зафиксировала изменение, а отправка дала ошибку, процесс пишет её в лог. При следующем обращении клиент может прочитать сохранённое состояние по HTTP. [Публикация в топик турнира](../padel-bootstrap/src/main/java/com/padle/core/padelcoreservice/service/WebSocketService.java) · [Выполнение после фиксации](../padel-bootstrap/src/main/java/com/padle/core/padelcoreservice/util/AfterCommit.java)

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

Парный состав и очередь резерва меняются под блокировкой турнира. В `padel-integrations` почтовый фасад `EmailService` готовит уведомления, а `SmtpEmailDelivery` реализует прикладной порт доставки через SMTP. [Порт EmailDelivery](../padel-application/src/main/java/com/padle/core/application/notification/EmailDelivery.java) · [SMTP-адаптер](../padel-integrations/src/main/java/com/padle/core/integrations/email/SmtpEmailDelivery.java)

---

## 8. WebSocket

`WebSocketConfig` в bootstrap подключает SockJS на `/ws` и один брокер `/topic/**`. В `padel-web` находятся правила публичной подписки и модель событий табло. Bootstrap публикует обновления после коммита.

| Топик | Назначение |
|---|---|
| `/topic/tournament/{kingId}` | Прежний контракт проведения King of Court. |
| `/topic/team-playoff/{tournamentId}` | Обновления проведения Team Playoff. |
| `/topic/public/live/{eventId}` | Публичный сигнал обновления табло. Клиент перечитывает текущий снимок через HTTP. |

[Контракт King of Court](endpoints/king-of-court.md), [публичный веб-контур](modular-monolith/phase-7/acceptance.md)

---

## 9. Docker и инфраструктура

Репозиторий содержит [Compose для приложения и наблюдаемости](../docker-compose.yml) и [отдельный preview-контур](ui-v2-preview.md). Развёртывание использует один сервис приложения и PostgreSQL. [Результаты лаборатории Swarm](swarm/README.md) фиксируют инвентаризацию, исторические решения и репетиции инфраструктурного переноса.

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

Для локального Compose [Prometheus](../prometheus.yml) запрашивает `padel-app:8080/actuator/prometheus`. Состояние процесса для выпуска проверяется отдельно через readiness. План раздельного мониторинга реплик относится к [истории экспериментов Swarm](swarm/README.md).

---

## 10. CI/CD и деплой

### GitHub Actions

Обычные PR в релизную ветку проверяет PR Scoped. Кандидат в `master` и ручной релиз проходят полную матрицу CI. Она включает проверки сборки, модульных границ, браузерных сценариев и совместимости артефакта. [Действующая политика CI](ci-check-policy.md), [недельные релизы](weekly-releases.md)

Генерация клубных Java DTO и исторические сценарии технической приёмки описаны в [пробе OpenAPI](modular-monolith/phase-2/generator-probe.md) и [отчёте пилота](modular-monolith/phase-1/followup-2026-11-20.md).

Для [ручного выпуска или hotfix](weekly-releases.md) ответственный запускает `.github/workflows/production-release.yml`.

1. CI собирает jar с React/Expo, проверяет Vite graph и SHA-256 каждого ресурса; собирает закреплённый runtime-образ с метками revision/jar SHA.
2. На сервер передаются пакет `image.tar` + публичный manifest и автономный Python runner. Сервер не пересобирает образ.
3. Runner сохраняет приватные снимки фактического Compose/env/secrets и исходного работающего образа. Candidate проверяется до переключения; приложение запускается по точному image ID без пересоздания зависимых сервисов.
4. Readiness, `X-Release-Revision`, HTTP-хеши, cache headers, 404 missing chunk и прежняя публичная главная подтверждают выпуск. После smoke фиксируются версия и указатели current/previous.
5. При сбое восстанавливаются образ, Compose/env и метаданные предыдущего выпуска; незавершённая операция оставляет журнал для `recover`. Старые hashed React chunks сохраняются для открытых вкладок.

Перезапускается контейнер приложения. Совместимость с предыдущей версией проверяется на общей схеме PostgreSQL. Маршруты SPA задаёт проверенная конфигурация выпуска. [Порядок переключения, восстановления и границы гарантий](ui-v2-release.md)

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

Интеграционные тесты поднимают Spring-контекст и используют отдельную PostgreSQL 15.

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
./mvnw clean verify   # использует тестовую PostgreSQL из DB_URL
```

## Измерение рекламы Meta

JPA callback записывает JDBC-журнал и outbox в `padel-persistence` в транзакции регистрации или оплаты. Bootstrap получает контекст согласия, а клиент Graph API и фоновый обработчик работают в `padel-integrations` через порт `MarketingEvents`. Настройки доставки подключаются из `padel-meta.yml`. [Контракт и ограничения](endpoints/meta-marketing.md).


### Серверные метаданные SPA

`SpaPageService` формирует SEO head для распознанных карточек события/клуба, сохраняя script/link Vite. Работает только внутри уже сопоставленных `SpaForwardHandlerMapping` путей: страницы preview получают noindex. Для обычных адресов выбор SPA определяет подтверждённая конфигурация выпуска. Метаданные экранируются, HTML no-store, неизвестные id дают 404, хранилище — 503. Canonical основан на app.base-url.


### Ресурсы и логирование тестов

Maven Surefire задаёт общий бюджет тестового JVM: Hikari maximum-pool-size=4, minimum-idle=0, Spring context cache=8. Это предотвращает исчерпание соединений PostgreSQL при нескольких кешированных контекстах. `padel-bootstrap/src/test/resources/logback-test.xml` выводит маскированные сообщения в консоль без Loki/Telegram и файловых аппендеров. Настройки не включаются в production jar и не меняют пулы или логирование приложения.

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

Миграция v1.111 добавляет standard_portions и standard_unit_price в заявку асадо и журнал.
Прежнее people — общее количество порций, небольших people − standard_portions.
Оплаты и снимки прежних записей сохраняются.
