# padel-core-service — Wiki

Spring Boot монолит для управления падель-турнирами. Целевой рынок — Аргентина.

---

Контракт: [контакт организатора мероприятия](endpoints/organizer-contact.md).

## Документация

[Короткая помощь организатору](organizer-action-help.md): подсказки парных и индивидуальных турниров, административного календаря и управления игроками.

Переход среды разработки на Codex: [правила, запуск и активация конвейера](codex-migration.md).
Точка входа для агента — корневой `AGENTS.md`, подробные правила — `.agents/`.

| Раздел | Описание |
|--------|----------|
| [Жизненный цикл PR](../.agents/PR_MANAGEMENT.md) | Проверка существующей работы до публикации, продолжение PR и составные интеграции; [аудит 18.11.2026](pr-audit-2026-11-18.md) |
| [Организация бэклога](../.agents/ISSUE_ORGANIZATION.md) | Выбор Milestone при создании задачи, новый раздел при необходимости; [закреплённый индекс #1055](https://github.com/UstinKO/padel-core-service/issues/1055) |
| [Архитектура базы данных](database-architecture) | Все 21 таблица, столбцы, типы, enum-справочники, ERD, история миграций |
| [Доменный обзор](domain-overview) | 10 доменов, каждый HTTP-эндпоинт с описанием, анализ для декомпозиции в микросервисы |
| [Публичный календарь](endpoints/public-calendar.md) | Полный месяц, общий каталог, безопасные личные статусы и общие фильтры |
| [Ранняя цена Cancha Abierta](early-booking.md) | Серверные тарифы, фиксированная стоимость и история циклов; настройки и активация отдельными этапами |
| [Клубные аккаунты](endpoints/club-accounts.md) | Собственные мероприятия, несколько площадок и назначение доступа |
| [Auth Flow](auth-flow) | Form Login, JWT, Google OAuth2, rate limiting, защита регистрации |
| [Пилот рейтинга Elo](rating-pilot) | Ограничение доступа, проверенная история, автоматический пересчёт и тестовый откат |
| [Архитектура приложения](architecture) | Слои, AOP observability, Prometheus/Loki/Grafana, Docker, CI/CD |
| [Многомодульный монолит](modular-monolith/README.md) | Рабочие модули, текущая фаза хранения и целевой граф. [Где менять код и тесты](../.agents/PROJECT.md#размещение-исходников) |
| [Инфраструктурная безопасность](infrastructure-security) | Nginx, CrowdSec, UFW, Docker port isolation, SSL, runbook инцидентов. **Приватный документ — не в репозитории** (детали защиты сервера) |
| [Swarm на одной ВМ](swarm/README.md) | Инвентаризация 19.11.2026, схемы, ADR, ресурсы, риски и порядок #1207–#1218 |
| [Проведение турнира при отказе двух провайдеров](microservices/README.md) | Автономное судейство, сохранность счёта, Elo и смета. [Смета на 500 пользователей одного веб-приложения](microservices/customer-capacity.md) · [Карта сервисов и схемы взаимодействия](microservices/architecture-map.md) · [Шлюз и скорость ответа](microservices/gateway-and-services.md) · [Границы сервисов по коду и нагрузке](microservices/service-boundaries.md) · [Пять сервисов, базы и протоколы связи](microservices/data-and-contracts.md) · [Аудит пилота](microservices/pilot-readiness.md) · [Испытания команды](microservices/pilot-checks.md) · [Согласование с заказчиком](microservices/customer-agreement.md) |
| [Исторический план микросервисов](microservices-migration-plan) | Справочный материал связей и рисков; текущий план — многомодульный монолит, Swarm исследуется отдельно |
| [Дизайн-токены as-is](design-tokens-as-is) | Аудит текущих цветов/типографики/отступов из 14 CSS-файлов перед переносом фронтенда на React |
| [Архетипы экранов](screen-archetypes) | 56 Thymeleaf-шаблонов сгруппированы в 13 layout-архетипов для захвата в Figma |
| [Переход на React](frontend-react/README) | **Актуально (2026-09-28):** ADR, поэтапный план, контракт текущего UI (экраны, API, сквозные механизмы, находки) |
| [Сетка нового дизайна](frontend-react/design-grid) | Демо-страницы нового дизайна от заказчика (2026-10-26) ↔ текущие маршруты и шаблоны; экраны без макета |
| [План переноса фронтенда](frontend-migration-plan) | *Заменён [frontend-react/](frontend-react/README) — исторический, июль 2026* |
| [Сообщения игрокам в Telegram](telegram-message-preview-interface.md) | Выбор получателей, предпросмотр, подтверждённая отправка и история; [серверный контракт](endpoints/player-telegram.md), [порядок общего ручного выпуска](telegram-manual-rollout.md), действующие подключение, участие и чеки |
| [Telegram → AI-конвейер](telegram-ai-pipeline) | Как работает Telegram-вход в `/develop-feature` (relay → роутина), runbook восстановления после отключения роутины (истёкшая подписка). **Приватный документ — не в репозитории** (доступы к серверу, идентификаторы роутины) |
| [Клиент 1Padel.App](../mobile-app/README.md) | Expo/React Native: исходники `mobile-app/`, веб-сборка на `/app/` (`static/app/`), какие API сервера использует |
| [Аварийный режим турнира](emergency-mode-analysis) | **Анализ (2026-10-23), ждёт ответов заказчика:** офлайн-проведение Team Playoff при недоступном сервере, непрерывные бэкапы, этапы и открытые вопросы |
| [Регламент проверок PR, слияния и выпуска](ci-check-policy.md) | Действующие правила для команды и агентов. [Разбор времени CI и деплоя от 02.12.2026](ci-checks-analysis-2026-12-02.md) |
| [Автономный конвейер](pipeline-autonomy) | История устройства движка и автомержа, порядок бэк→фронт и UI в чате |
| [Движок конвейера: баги и грабли](pipeline-engine-lessons) | Разобранные инциденты движка задач, роутины и автомержа (19–23.10.2026), проверенные и опровергнутые гипотезы, как диагностировать «задача висит», открытые задачи. **Читать перед правкой движка** |

---

## Как поддерживать актуальность

`docs/` — контекст для автономного конвейера: агенты читают его перед задачей, поэтому устаревший документ хуже отсутствующего. Правило: **кто меняет код — правит документ в том же PR** (роли конвейера — `.agents/roles/*.md`, проверка — Шаг 4 `.agents/workflows/develop-feature.md`). Технические правила и навигация Codex описаны в корневом `AGENTS.md` и `.agents/PROJECT.md`.

| Изменение в коде | Что обновить |
|------------------|--------------|
| Новый, изменённый или удалённый HTTP-эндпоинт | Таблица домена в [domain-overview](domain-overview); подробности — в `endpoints/<файл>.md`, если эндпоинт там описан; таблицы URL в `.agents/PROJECT.md` |
| Перенос кода в другой модуль | [Карта исходников](../.agents/PROJECT.md#размещение-исходников) и документ текущего среза [фазы хранения](modular-monolith/phase-6/README.md) |
| Liquibase-миграция, поле entity, значение enum | [database-architecture](database-architecture): колонка, enum, «История миграций», версия схемы в шапке; «Текущая версия» в [architecture](architecture) и в `.agents/PROJECT.md` |
| `SecurityConfig`, `@PreAuthorize`, фильтры, JWT | [auth-flow](auth-flow), строка «Аутентификация» в `endpoints/*.md` |
| Email-шаблон | Таблица шаблонов в [domain-overview](domain-overview) § Notifications и в `.agents/PROJECT.md` |
| Деплой, CI, Docker, мониторинг | [architecture](architecture); конвейер — [pipeline-autonomy](pipeline-autonomy) |
| i18n | [i18n/README](i18n/README) |
| Клиент 1Padel.App (`mobile-app/**`) | `mobile-app/README.md` (контракт с сервером); пересобрать и закоммитить `static/app/` (`pnpm build:site`) |
| Исправлен баг из пометки `[BUG]` / `[MINOR]` / `[SECURITY — актуально]` | Заменить пометку на `[закрыто, сверено с кодом <дата>]` с одной фразой, как исправлено |

Расхождения, которые ловятся механически (версия схемы, таблицы/колонки/enum, неописанные и несуществующие эндпоинты, ссылки на несуществующие классы), проверяет скрипт:

```bash
python3 .github/bin/docs-drift.py   # код возврата 1 — есть расхождения, список в выводе
```

Смысл описаний скрипт не проверяет — за ним следит тот, кто меняет код. Исторические документы (`i18n/stage-*`, ADR в `frontend-react/adr/`, `frontend-migration-plan`) не актуализируются: это журнал решений на свою дату.

---

## Стек

```
Java 17 (source) / Java 21 (Docker)
Spring Boot 4.1 (Spring Framework 7, Security 7, Hibernate 7, Jackson 3)
PostgreSQL 15 + Liquibase
Thymeleaf (SSR)
Spring Security — JWT + Form Login + Google OAuth2
Spring WebSocket (STOMP/SockJS)
Micrometer → Prometheus → Grafana
Loki (structured JSON logs)
Bucket4j, MapStruct, Lombok
```

---

## Быстрый старт

```bash
# Сборка без тестов; обязательный verify выполняется отдельно с тестовой PostgreSQL.
./mvnw clean package -DskipTests

# Запуск с окружением своей БД и интеграций.
java -jar padel-bootstrap/target/padel-core-service-0.0.1-SNAPSHOT.jar

# Полный стек: приложение + postgres + loki + prometheus + grafana.
docker compose up -d
```

Обязательные env-переменные (если не используются дефолты):

```
DB_URL, DB_USERNAME, DB_PASSWORD
JWT_SECRET
MAIL_USERNAME, MAIL_PASSWORD
GOOGLE_CLIENT_ID, GOOGLE_CLIENT_SECRET
SITE_KEY, SECRET_KEY
```

---

## Два типа пользователей

| Тип | Таблица | Роли |
|-----|---------|------|
| `PlayerPrincipal` (сессия), `PlayerPadel` в `padel-persistence` | `player_padel_db` | `ROLE_PLAYER` |
| `Owner` (сессия), `OwnerEntity` (хранение) | `owners_db` | `ROLE_SUPER_ADMIN`, `ROLE_ORGANIZER`, `ROLE_ADMIN`, `ROLE_CLUB_ADMIN` |

---

## Форматы турниров

| Формат | Сервис | Real-time |
|--------|--------|-----------|
| King of Court | `KingOfCourtService` | WebSocket |
| Americano | `AmericanoService` | — |
| Team Americano | `TeamAmericanoService` | — |
| Bracket (сетка) | `BracketService` | — |

---

## Prod-окружение

| Параметр | Значение |
|---------|---------|
| Домен | `epadel.org` |
| Сервер | Ubuntu 22.04 (адрес не публикуется) |
| Grafana | `https://epadel.org/grafana/` |
| Deploy | [Пятничные ветки, PR заказчика и ручная выкладка](weekly-releases.md) → GitHub Actions → Docker |

Измерение рекламы: [Meta — события, согласие, атрибуция и CAPI](endpoints/meta-marketing.md).

- [Выпуск и восстановление UI v2](ui-v2-release.md) — артефакт, проверки, снимки и rollback.
- [Закрытый тестовый контур UI v2](ui-v2-preview.md) — локальный запуск, синтетический seed, изоляция, проверка и отключение.
- [Диагностика и reset preview](endpoints/ui-preview.md) — контракт только для SUPER_ADMIN закрытого контура.

## Аналитика аудитории

[Разделение служебного и тестового трафика](analytics-traffic.md) — обезличенные признаки MVC-страниц и границы чистого периода GA4.

Объединение выбранных профилей: [контракт, конфликты и аудит](guest-profile-merge.md).

- [Универсальный экспорт результатов](endpoints/tournament-results-export.md) — Excel / CSV одного мероприятия, только SUPER_ADMIN, контакты по явному выбору.

- [Экспорт результатов в админке](results-export-interface.md) — выбор Excel / CSV и отдельный режим телефонов.

- [Ожидание команд парного турнира](../specs/features/LFPT-1541-team-waiting-timeline.md) — временные границы, исправления и доступ только организаторам.

- [Интервалы в пульте организатора](../specs/features/LFPT-1542-team-waiting-interface.md) — детализация ожидания, состояния и доступ.

- [Завершение ранней 1/8 и приёмка Team Playoff](../specs/features/LFPT-1675-early-round-completion.md) — статус раунда и матрица 8–16 пар на 4/5 кортах.
