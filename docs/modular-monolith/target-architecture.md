# Архитектура многомодульного монолита

Семь Maven-модулей образуют одно приложение Spring Boot с одной PostgreSQL. `padel-bootstrap` выпускает исполняемый JAR, остальные шесть модулей входят в него как библиотеки. У каждого модуля своё дерево `src/`. Владельца существующего класса определяют его **физический каталог и POM**: после переноса часть классов сохранила пакет `com.padle.core.padelcoreservice`. Бизнес-инварианты определяет [мастер-спецификация](../../specs/MASTER.md), состав сборки — [корневой POM](../../pom.xml).

## Как добавить новую фичу

1. Найди пользовательское действие в спецификации и действующий вход в коде. Начать можно с части URL, имени DTO, шаблона, события или обработчика бота. HTTP-путь может складываться из аннотаций класса и метода.
2. Проследи вызов до решения и данных. Определи, какая часть меняется: представление, прикладное правило, расчёт, хранение или доставка. Найди ближайший существующий пакет предметной области и его тест. Одна функция может затрагивать несколько владельцев. Фронтенд и бэкенд оформляются отдельными задачами по [регламенту разработки](../../.agents/GIT_WORKFLOW.md).
3. Перед созданием класса проверь его потребителей во всём reactor, включая тесты bootstrap. Сохрани договорённости существующего входа: URL, параметры и ответы, роли, CSRF, редиректы и работу сессии. Новые пользовательские строки добавляй на ES, RU и EN в клиенте или серверном представлении, которое их показывает.
4. Если рабочая ветка заказчика отстаёт от активного релиза, найди файл также в релизной ветке. Развивай реализацию её владельца. Если нужный код приходит с другим PR, укажи зависимость по [правилам работы с PR](../../.agents/PR_MANAGEMENT.md).

Например, эти команды находят административный запрос в текущей копии и сверяют пути контроллера и шаблона в релизе.

```sh
rg -n 'bookings/journey' padel-web frontend tests
rg -l 'PlayerTelegramBookingJourney' --glob '*.java' padel-*
release_branch=$(python3 .github/bin/release_flow.py active)
git fetch origin "$release_branch"
git ls-tree -r --name-only "origin/$release_branch" | rg '/(AdminTelegramController\.java|templates/admin/panel\.html)$'
```

## Модули и зависимости

В последнем столбце указаны **прямые Maven-зависимости на другие модули проекта**. Во время выполнения прикладной код может вызвать адаптер через порт: интерфейс принадлежит `padel-application`, реализацию предоставляет `padel-persistence` или `padel-integrations`, а Spring связывает их при запуске.

| Где писать | За что отвечает модуль | От каких модулей зависит |
|---|---|---|
| [padel-api-contract](../../padel-api-contract/pom.xml) | Исходное описание выделенного клубного OpenAPI-контракта и генерация Java DTO. | — |
| [padel-tournament-engines](../../padel-tournament-engines/pom.xml) | Чистые расчёты форматов: посев, составление пар, расписание, распределение по кортам. Получает данные и возвращает результат без обращений к БД, сети и Spring. | — |
| [padel-application](../../padel-application/pom.xml) | Команды, запросы, правила и типизированные порты. Здесь решается, можно ли отменить запись, как сменить этап турнира и что должно сохраниться вместе. | `padel-tournament-engines` |
| [padel-persistence](../../padel-persistence/pom.xml) | Реализации портов хранения: SQL/JDBC, JPA, Spring Data, блокировки, отображение строк и сущностей, миграции Liquibase. | `padel-application` |
| [padel-web](../../padel-web/pom.xml) | HTTP/MVC, REST, формы, DTO и модели экранов, шаблоны, статика и публичные STOMP-подписки. Здесь запрос и текущий пользователь преобразуются в вызов сценария, а его результат — в HTTP-ответ или страницу. | `padel-application`, `padel-api-contract` |
| [padel-integrations](../../padel-integrations/pom.xml) | Внешние адаптеры: SMTP и шаблоны писем, транспорт Telegram и Meta CAPI, задачи опроса и доставки, формирование XLSX. | `padel-application` |
| [padel-bootstrap](../../padel-bootstrap/pom.xml) | Точка запуска, связывание Spring-компонентов, настройки провайдеров, фильтры безопасности и сессий, брокер STOMP, мосты для уведомлений после фиксации, упаковка клиентов и сквозные тесты. | Все шесть модулей выше |

Прикладной порт оперирует командами, результатами и снимками предметной области. Типы HTTP и Spring Security остаются у веб-адаптера, JPA-сущности и репозитории — у адаптера хранения. MapStruct-маппер размещай на стороне, у которой есть обе модели. В application допустимы согласованные Spring-аннотации транзакций и сервисов, а для расчётов — публичные типы движков, перечисленные в архитектурном тесте. В bootstrap добавляй конфигурацию, когда нужно связать реализации при запуске. Примером служит [подключение команд плей-офф](../../padel-bootstrap/src/main/java/com/padle/core/padelcoreservice/config/PlayoffConductConfiguration.java). Имеющиеся сквозные адаптеры перечислены в [карте bootstrap](bootstrap-ownership.md).

Так проходит вызов при сохранении счёта. Пунктир показывает, какая библиотека реализует интерфейс.

```mermaid
flowchart LR
    W["web · форма результата"] --> A["application · команда"]
    A --> E["engines · расчёт сетки"]
    A --> P["application · порт записи"]
    J["persistence · JPA-адаптер"] -.->|реализует| P
    J --> D[(PostgreSQL)]
```

## Где лежат исходники и ресурсы

Пути отсчитываются от корня репозитория. Java-классы размещаются в `<модуль>/src/main/java/`, тесты — в `<модуль>/src/test/java/`, ресурсы — в соответствующем `src/main/resources/` или `src/test/resources/`. Пакет выбирай по предметной области рядом с существующим сценарием.

| Что меняется | Где начать поиск |
|---|---|
| Регистрация и отмена, учётная запись, оплата, проведение и отчёт | В [прикладных пакетах](../../padel-application/src/main/java/com/padle/core/application) ищи `registration`, `identity`, `conduct`, `results`. Например, `RegistrationCancellations` фиксирует историю отмены, `ResultReportBuilder` собирает данные отчёта. |
| Запрос к БД или изменение схемы | Найди имя прикладного порта в [адаптерах хранения](../../padel-persistence/src/main/java/com/padle/core/persistence). Новый changeset положи в `padel-persistence/src/main/resources/db/changelog/versions/` и подключи к [главному changelog](../../padel-persistence/src/main/resources/db/changelog/changelog-master.yaml). Сохраняй идентичность уже применённых миграций. |
| Админка, публичная страница, кабинет, пульт, API или табло | Контроллеры и модели находятся в [Java-дереве web](../../padel-web/src/main/java/com/padle/core), в том числе в пакетах `web/admin`, `web/player`, `web/conduct` и в классах с прежними именами пакетов. Страницы и фрагменты — в `padel-web/src/main/resources/templates/`, JS/CSS — в `static/`, переводы — в `i18n/` того же модуля. Действующая админка использует Thymeleaf. Переход на React UI v2 следует за пользовательскими интерфейсами. [Ресурсы web](../../padel-web/src/main/resources) · [Решение по админке](admin-migration.md) |
| React UI v2 | Компоненты, страницы, вызовы API и переводы — в `frontend/src/`, браузерные сценарии — в `frontend/e2e/`. Vite пишет в `target/generated-resources/frontend/static/web/`, Maven включает сборку в JAR. [Исходники React](../../frontend/src) · [Настройки Vite](../../frontend/vite.config.ts) |
| Expo / 1Padel.App | Точка входа интерфейса — `mobile-app/App.js`, экраны и запросы — в `mobile-app/src/`, тесты — в `mobile-app/tests/`. После изменения исходников собери сайт и включи результат в `padel-bootstrap/src/main/resources/static/app/`. [Клиент Expo](../../mobile-app/README.md) · [Скрипт экспорта](../../mobile-app/scripts/build-site.mjs) |
| Клубный OpenAPI-контракт | Изменяй [public-clubs.openapi.json](../../padel-api-contract/src/main/openapi/public-clubs.openapi.json). Maven генерирует Java-модели в `padel-api-contract/target/generated-sources/openapi/`. Клубную часть `public-discovery.openapi.json` синхронизируй командой `python3 .github/bin/sync-public-club-contract.py --write`. Описания API кабинета, публичного каталога и табло находятся в [контрактах интерфейса](../frontend-react/contract). |
| Письмо, интеграция, файл выгрузки | Шаблоны писем находятся в [templates/email](../../padel-integrations/src/main/resources/templates/email), адаптеры SMTP, Telegram, Meta и XLSX — в [Java-дереве integrations](../../padel-integrations/src/main/java/com/padle/core). Решение о доставке или составе отчёта ищи в прикладном сценарии. |
| Конфигурация запуска или профиля | Общие `application*.yml`, Logback и ресурсы запуска — в [ресурсах bootstrap](../../padel-bootstrap/src/main/resources). Настройки отдельной интеграции могут поставляться её библиотекой, например `padel-email.yml`. |

## Два действующих сценария

**Чтение статистики в админке.** `GET /api/admin/telegram/bookings/journey` входит в `AdminTelegramController` в web. Метод проверяет `SUPER_ADMIN` и вызывает `PlayerTelegramBookingJourney.journey`. Интерфейс и тип результата принадлежат application, запрос к PostgreSQL выполняет `JdbcPlayerTelegramBookingJourney`. Для изменения подсчёта начни с SQL и ожидаемого результата. Для изменения отображения существующего показателя начни с панели. [Контроллер](../../padel-web/src/main/java/com/padle/core/web/admin/AdminTelegramController.java) · [Порт и результат](../../padel-application/src/main/java/com/padle/core/application/telegram/PlayerTelegramBookingJourney.java) · [Реализация JDBC](../../padel-persistence/src/main/java/com/padle/core/persistence/telegram/JdbcPlayerTelegramBookingJourney.java)

**Запись результата матча плей-офф.** Путь команды `POST /tournaments/team-playoff/admin/playoff-matches/{matchId}/result` показывает, куда вносить каждую часть изменения.

1. `TeamPlayoffViewController` принимает счёт, проверяет право организатора на матч и выбирает редирект. Веб-фасад передаёт типизированные данные прикладной команде. [Контроллер формы](../../padel-web/src/main/java/com/padle/core/web/conduct/playoff/TeamPlayoffViewController.java)
2. `PlayoffTournamentCommands` применяет команду, `PlayoffStageTransitions` определяет дальнейший ход сетки. Если для этапа нужен новый подбор пар, расчёт выполняет `PlayoffMatchingEngine`. [Команда](../../padel-application/src/main/java/com/padle/core/application/conduct/playoff/PlayoffTournamentCommands.java) · [Переходы этапов](../../padel-application/src/main/java/com/padle/core/application/conduct/playoff/PlayoffStageTransitions.java) · [Алгоритм](../../padel-tournament-engines/src/main/java/com/padle/core/engines/playoff/PlayoffMatchingEngine.java)
3. Команда сохраняет результат через `TeamPlayoffWrites`. Изменение счёта и запись истории проведения входят в общую транзакцию. Для повторной команды сохраняй действующие проверки версии и повтора. [Порт записи](../../padel-application/src/main/java/com/padle/core/application/conduct/playoff/TeamPlayoffWrites.java) · [Адаптер JPA](../../padel-persistence/src/main/java/com/padle/core/persistence/conduct/americano/JpaTeamPlayoffWrites.java) · [Граница транзакции](../../padel-bootstrap/src/main/java/com/padle/core/padelcoreservice/service/conduct/ConductChangeAspect.java) · [История команды](../../padel-application/src/main/java/com/padle/core/application/conduct/history/ConductHistoryCommands.java)
4. После фиксации bootstrap публикует обновление в STOMP. Это механизм обновления экрана. Если требуется повторная доставка, образец с сохранением задания в БД даёт [контракт очереди Meta](../endpoints/meta-marketing.md). [События плей-офф](../../padel-bootstrap/src/main/java/com/padle/core/padelcoreservice/service/americano/PlayoffWebSocketEvents.java) · [Проверка истории](../../padel-bootstrap/src/test/java/com/padle/core/padelcoreservice/service/conduct/TournamentConductHistoryIntegrationTest.java) · [Браузерная приёмка пульта](../../padel-bootstrap/src/test/java/com/padle/core/padelcoreservice/controller/api/TeamPlayoffAcceptanceBrowserTest.java)

## Как проверить изменение

| Что проверяется | Где тест и как запустить |
|---|---|
| Правило, алгоритм или маппинг | Тест рядом с владельцем в `<модуль>/src/test/java`. Из корня, например, `./mvnw -pl padel-tournament-engines -am test`. Границы импортов проверяют [EngineArchitectureTest](../../padel-tournament-engines/src/test/java/com/padle/core/padelcoreservice/service/americano/EngineArchitectureTest.java) и [ApplicationArchitectureTest](../../padel-application/src/test/java/com/padle/core/application/clubs/ApplicationArchitectureTest.java). |
| Серверная операция целиком | Общий Spring-контекст, транзакции, HTTP, сессии и STOMP проверяются в `padel-bootstrap/src/test/java`. Для перемещения типов выполни `./mvnw -B -DskipTests test-compile`, для серверного изменения — `./mvnw verify` из корня на отдельной PostgreSQL 15. |
| Интерфейс | Для React выполни `pnpm --dir frontend check`, для браузерных сценариев — `pnpm --dir frontend test:e2e`. Для Expo — `pnpm --dir mobile-app test`, `pnpm --dir mobile-app typecheck`, `pnpm --dir mobile-app build:site`. Серверную страницу проверь в реальном браузере, используя сценарий в [tests/browser](../../tests/browser) и его запуск из bootstrap, если они есть. |
| Раскладка и документация | `python3 .github/bin/check_module_sources.py` проверяет штатные исходники в чистой рабочей копии. `python3 .github/bin/docs-drift.py` сверяет документацию с кодом. Профили CI и проверки собранного JAR описаны в [регламенте CI](../ci-check-policy.md). |

Версия языка Java — 17, JDK для CI и Docker — 21. Команда `./mvnw clean package -DskipTests` собирает `padel-bootstrap/target/padel-core-service-0.0.1-SNAPSHOT.jar`. За настройками запуска обратись к [эксплуатационной документации](../architecture.md), за выпуском и возвратом — к [недельному регламенту](../weekly-releases.md). Решения и результаты завершённого переноса собраны в [истории проекта](README.md) и [приёмке компоновки](../../specs/features/LFPT-2121-reactor-layout.md).
