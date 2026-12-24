Сайт показывает тарифы Cancha Abierta через `CanchaSiteBookingController` и
`CanchaSiteBookingWebAdapter` в padel-web. Прикладной сценарий `CanchaSiteBookings`
проверяет опубликованный тариф, срок предложения, игрока и наличие мест. При
подтверждении `IndividualEnrollment` сохраняет регистрацию и цену в одной транзакции.
`CanchaSiteBookingProperties` в bootstrap задаёт выключенный по умолчанию допуск.
Личные цены возвращаются только самому участнику либо организатору его события.
[Контракт](../docs/endpoints/cancha-booking.md#запись-на-сайте).

Персональная публикация использует `CanchaBookingStore.configuration(event, player, channel)`
и `publishPilot`. В padel-persistence `JdbcCanchaBookingStore` и миграция v1.110
хранят версию пилота отдельно от общей публикации. В padel-application
`CanchaBookingLifecycle` проверяет профиль и канал, а `PlayerTelegramTariffs`
показывает условия для соответствующего профиля Telegram.
[Правила](../docs/early-booking.md#персональная-публикация-пилота).

В padel-application `TelegramBooking.registerTariff` проверяет подписанный выбор и
передаёт его в сценарий регистрации. В bootstrap `PlayerTelegramBookingService`
связывает сценарий с регистрацией и метриками, `PlayerTelegramTariffProperties`
задаёт допуск и список событий с семейной подсказкой. [Контракт](../docs/endpoints/player-telegram.md#тарифы-cancha-abierta), [правила](../docs/early-booking.md#выбор-тарифа-в-telegram).

Настройками Cancha Abierta управляет `CanchaBookingEditor` в padel-application.
Он читает, рассчитывает, сохраняет и публикует версию при готовности сайта и Telegram.
`CanchaBookingSettingsController` и `CanchaBookingSettingsService` в padel-web принимают
защищённые HTTP-запросы и переводят DTO формы в прикладные команды. При копировании
`AdminTournamentCreationService` создаёт событие и копирует черновик в одной транзакции.
Владельцем опубликованных и черновых конфигураций служит `JdbcCanchaBookingStore` в
padel-persistence (миграции v1.108–v1.110). [Настройки](../specs/features/LFPT-1906-cancha-booking-settings.md).

Редактор, JavaScript и CSS находятся в `padel-web/src/main/resources`.
`CanchaRegistrationCharges` и `CanchaBookingLifecycle` в padel-application фиксируют цену
при записи и продвижении из резерва. Отмена связывает цикл цены с событием отмены.
[Интерфейс](../specs/features/LFPT-1907-cancha-booking-settings-ui.md), [контракт цены](../docs/early-booking.md).

Блок связи турнира: видимые счётчики/действия в player-telegram :: admin, правка и финальная проверка запросов в player-telegram-confirmations.js. Редактор мероприятия начинает с MAIN. [Интерфейс](../docs/player-telegram-interface.md).

Ручной запрос участия: TelegramConfirmationComposer готовит короткоживущий предпросмотр и проверяет утверждённые тексты/снимок перед прежней доставкой. [Контракт](../docs/endpoints/player-telegram.md).

Проба Telegram: TelegramCampaignService.prepared разрешает canTest при пустой аудитории с прежней проверкой главного организатора. Без доступных адресатов переводчик не вызывается; TEST использует исходный текст и оставляет исходную кампанию DRAFT. [Контракт](../docs/endpoints/player-telegram.md).

Локализованные кампании: TelegramCampaignTranslationService / TelegramCampaignTranslator готовят переводы OpenAI без отправки; CampaignModels.Texts и снимок языка/текста адресата, v1.96. [Контракт](../docs/endpoints/player-telegram.md).
Редактор языковых кампаний: telegram-messages.js готовит переводы по одному исходнику, позволяет проверить версии; подтверждение/история используют снимок адресатов. Браузерная приёмка в TelegramMessagePreviewBrowserTest. [Интерфейс](../docs/player-telegram-interface.md).

Telegram в кабинете: fragments/player-telegram :: invitation и player-telegram.js учитывают серверный invitationDismissed, WhatsApp и связь; возврат предложения в профиле. telegram-connections.html / JS / CSS показывают общий агрегат только SUPER_ADMIN. [Интерфейс и проверки](../docs/player-telegram-interface.md).

Статистика Telegram: PlayerTelegramConnections.connectionStatistics → GET /api/admin/telegram/connections (SUPER_ADMIN). Отдельный invitationDismissed сохраняется PUT своего профиля; без отправок и смены канала. [Контракт](../docs/endpoints/player-telegram.md).

Короткий Telegram UI: `telegram-join.html` / `telegram-join.js` используют общий стиль `telegram-connect.css`. Одна HTML-форма сразу открывает бота по 303. `telegram-invitation.js` получает новый site-invitation API, копирует HTTPS `/telegram/join`, не меняет кампанию. `PlayerTelegramJoinBrowserTest` включён в browser CI.

Короткий вход Telegram: `TelegramJoinController`, GET/POST `/telegram/join`, новый `/api/admin/telegram/site-invitation`. GET не выдаёт токен; POST PLAYER+CSRF возвращает 303 на прежний персональный bot Start. До выпуска шаблона показывается безопасная заглушка. Старый вход и API приглашения сохраняются.

# PROJECT.md — техническая карта проекта

Шаги записи Telegram: `PlayerTelegramBookingJourney` в application,
`JdbcPlayerTelegramBookingJourney` и v1.107 в persistence. Наблюдения личных callback
собирают `PlayerTelegramBookings`/`PlayerTelegramBookingTracking`; успех — в общей
транзакции прежнего журнала. API `/api/admin/telegram/bookings/journey` только
SUPER_ADMIN. Отправки/правила не меняются. Контракт — `docs/endpoints/player-telegram.md`.

Интерфейс шагов расширяет прежний `telegram-booking-statistics` без новой страницы:
четыре шага по разным игрокам, известные препятствия и другие исходы, ES/RU/EN.
Оба API обновляются вместе; старые цифры скрываются при ошибке. Приёмка — прежний
TelegramConnectionsBrowserTest с реальными наблюдениями и мобильными ширинами.

Статистика записей Telegram: порт `PlayerTelegramBookingStatistics` в application,
JDBC-журнал и миграция v1.106 в persistence. Существующий сценарий записи сохраняет
факт только для CREATED в общей транзакции; контроллер выдаёт агрегаты SUPER_ADMIN.
Контракт — `docs/endpoints/player-telegram.md`, объём — LFPT-1869.

Интерфейс статистики — `telegram-booking-statistics.html`, одноимённые JS/CSS,
подключённые рядом с telegram-connections на главной админки и в общем редакторе.
Права SUPER_ADMIN; реальный API, периоды, ошибка/повтор и ES/RU/EN проверяются
расширенным TelegramConnectionsBrowserTest. Объём — LFPT-1870.

Запись Telegram: `PlayerTelegramBookings` маршрутизирует `b:`, `PlayerTelegramBookingService`
читает `PublicTournamentCatalog` и вызывает прежний `TournamentService.registerPlayer`
с подписанным снимком и блокировкой связи/турнира. Отдельный флаг записи выключен;
парные турниры открываются на сайте. [Контракт](../docs/endpoints/player-telegram.md#запись-через-бота).

Закрытая сводка наград: ссылка из `admin/panel.html` в `community/awards-admin.html`,
`community-awards-admin.js` и отдельный CSS. Пять таблиц, ничья/ноль, статус/срок,
очистка при отказе и обновление после закрытия. [Интерфейс](../docs/community-awards.md).

Закрытые результаты наград: `AwardService.results` в application и `JdbcAwardStore.counts`
в persistence, GET `/api/admin/community/awards/results` с правами управления событием.
Согласованный подсчёт текущих голосов без авторов; [контракт](../docs/community-awards.md).

Отдельная закрытая расшифровка `AwardService.voteBreakdown` / `JdbcAwardStore.voteDetails`
возвращает текущие профили голосовавших и выбор с прежними правами управления событием.
Сверяет уникальность и итоги по кандидатам в одном снимке, без контактов и записей.

Действующий серверный кабинет `players/dashboard.html` подключает `dashboard-event-actions.js` и его CSS для обычного игрока и preview. Сводка `/api/players/me/events` дополняет прежние карточки; подтверждение и добавление партнёра на виду, остальные действия под «Управление записью». Старый отдельный блок `participationRequests` и его JS в этом шаблоне удалены. Рейтинг/график сохраняются, SPA-маршруты не включаются. Проверка обычного профиля — `SpaRoutingDisabledIntegrationTest` и `ParticipationBrowserTest`. [Объём](../specs/done/LFPT-1227-dashboard-card-actions.md).

Нативные окна `pair-terms.js` восстанавливают `margin:auto` после общего reset; высокая форма партнёра ограничена viewport и прокручивается. Регрессия геометрии и прежних действий — `frontend/e2e/pairTermsDialog.spec.ts`, Chromium в существующем E2E и отдельная локальная проверка WebKit. [Уточнение](../specs/done/LFPT-1679-pair-dialog-position.md).

Закрытая React-навигация: `App.tsx` сохраняет совместимый `/preview/players/events` и возвращает старый адрес кабинета на серверный `/players/dashboard`; `AccountNav` открывает существующие кабинет/профиль, `PlayerEventsPage` сохраняет preview-маршрут события и язык. Оформление и публичные переключатели не меняются. [Объём переходов](../specs/done/LFPT-1190-preview-navigation.md).

`TelegramConnectController` задаёт для страницы подключения и сохранения контекста no-store/no-transform, no-referrer и CSP со скриптами/соединениями только своего origin. Браузерный сценарий проверяет имитацию сторонней вставки и контроль без CSP. [Защита страницы](../docs/player-telegram-interface.md).

Общий вход Telegram UI: `telegram-connect.html` / JS / CSS, `telegram-invitation.js` в действующем редакторе. Кнопка подтверждает профиль только явным POST, окончательная связь — в исходном боте. Fragment очищается, контекст вкладки выбирает публичный UUID request; неизвестный ответ проверяется вручную. Настоящий `PlayerTelegramOnboardingBrowserTest` включён в существующий browser CI. [Проверки](../docs/player-telegram-interface.md).

Общий вход Telegram: `PlayerTelegramOnboarding` / `PlayerTelegramOnboardingStore`, `TelegramConnectController` и `TelegramOnboardingController`. Схема v1.93, флаг `telegram.players.onboarding-enabled=false`; временная ссылка сайта и подтверждение исходного Telegram, прежняя блокировка связей и дедупликация отправок. [Контракт](../docs/endpoints/player-telegram.md).

Технический справочник для Codex. Точка входа и обязательные правила — `AGENTS.md` в корне репозитория.

---

## Обзор проекта

**История эксплуатации.** [План Swarm](../docs/swarm/README.md) и [ADR одной ВМ](../docs/swarm/adr/0001-single-vm.md) описывают отдельную инфраструктурную инициативу. Действующий порядок развертывания и восстановления смотри в [эксплуатационной документации](../docs/architecture.md) и [регламенте выпуска](../docs/weekly-releases.md).

**padel-core-service** — Spring Boot 4.x монолит для управления падель-турнирами. Действующий UI рендерится через Thymeleaf; UI v2 поэтапно переносится в React SPA из `frontend/`, не переключая production-маршруты без отдельной задачи. Целевой рынок — Аргентина (валюта ARS, валидация телефона +54).

**Stack:** Java 17 (source) / Java 21 (Docker/CI), Spring Boot 4.1 (Spring 7, Security 7, Hibernate 7, Jackson 3), PostgreSQL 15, Liquibase, Spring Security (JWT + form login + Google OAuth2), Spring WebSocket (STOMP/SockJS), React 19 + TypeScript + Vite + pnpm (`frontend/`), TanStack Query, react-i18next, Micrometer + Prometheus + Grafana + Loki, Bucket4j, MapStruct, Lombok.

**Server security stack:** Nginx (rate limiting, DDoS protection, Cloudflare real_ip_module) + CrowdSec (behavioral IDS/IPS, iptables bouncer) + UFW + Cloudflare CDN (orange cloud для `1-padel.com`). Подробнее — [.agents/SECURITY.md](SECURITY.md). Каталог атак, за счёт чего каждая останавливается, и открытые риски — [.agents/THREATS.md](THREATS.md).

**Git-flow и код-ревью:** задача = GitHub issue с заголовком `LFPT-XXXX: <Fix|Feature> <что> — <что делаем>` на русском (номер issue с нулями до 4 цифр; заголовок issue = коммит = PR, в описании PR `Closes #N`), метки тип + `frontend`/`backend` + `format:*`, фронт и бэк — отдельными задачами ([GIT_WORKFLOW.md §1](GIT_WORKFLOW.md)); ветка `feature/LFPT-XXXX` от активной релизной базы по `python3 .github/bin/release_flow.py active`, обязательная локальная проверка перед коммитом, коммит, push и PR после проверок и локального ревью; пользователь принимает решение о мерже — [.agents/GIT_WORKFLOW.md](GIT_WORKFLOW.md). Стандарты качества кода (DRY/KISS/SOLID, соответствие ТЗ, известные архитектурные ловушки проекта) — [.agents/CODE_REVIEW.md](CODE_REVIEW.md). Стиль Java-кода (современный Java 17: `Optional` вместо `null`, Stream API, `record`, switch-выражения, без `catch (Exception)`) — [.agents/CODE_STYLE.md](CODE_STYLE.md), обязателен для любого нового и изменяемого кода.

**Жизненный цикл PR:** общий preflight, продолжение открытого PR, составные интеграции и проверка зависимостей — [PR_MANAGEMENT.md](PR_MANAGEMENT.md). [Аудит 18.11.2026](../docs/pr-audit-2026-11-18.md) фиксирует исходный срез и закрытие уже включённой цепочки Elo; это не живой список.

**Spec-Driven Development:** проект разрабатывается по спекам, не по интуиции. [specs/MASTER.md](../specs/MASTER.md) — единый источник истины по бизнес-логике продукта (роли, форматы турниров, статусы регистрации, инварианты). Любая новая фича начинается со спеки в `specs/features/LFPT-XXX-*.md` (шаблон — `specs/features/_template.md`), согласованной с MASTER.md, и только потом переходит в код. Клиентские запросы на доработку оформляются в `specs/requests/` по шаблону `specs/requests/_template.md` и перерабатываются в полную фиче-спеку до начала реализации. Перед любой задачей по фиче — сначала прочитать соответствующую спеку и MASTER.md, не додумывать поведение системы. Есть автономный конвейер `$develop-feature` (Analyst → Developer → Tester → Architect, роли в `.agents/roles/`), который проводит фичу от клиентского запроса до PR — см. [.agents/GIT_WORKFLOW.md §8](GIT_WORKFLOW.md) про его права/ограничения.

**Документация `docs/`** (в репозитории с LFPT-0602) — контекст приложения для конвейера и людей: [docs/Home.md](../docs/Home.md) — оглавление; [архитектура модулей](../docs/modular-monolith/target-architecture.md), эксплуатация (`architecture.md`), БД (`database-architecture.md`), домены и все эндпоинты (`domain-overview.md`, `endpoints/`), аутентификация (`auth-flow.md`), i18n (`i18n/`), переход на React (`frontend-react/`), автономный конвейер (`pipeline-autonomy.md`). Перед задачей в незнакомой области — прочитать соответствующий раздел, но источник истины по бизнес-логике — `specs/MASTER.md`, по поведению — код: если документ расходится с кодом, верить коду и поправить документ в том же PR. Пометки `[SECURITY — закрыто/актуально на <дата>]` и `[закрыто, сверено с кодом <дата>]` в `docs/endpoints/*` — результат сверки с кодом на указанную дату. **Документация обновляется в том же PR, что и код** — карта «что изменил → какой документ» в [docs/Home.md § Как поддерживать актуальность](../docs/Home.md#как-поддерживать-актуальность); механические расхождения (версия схемы, колонки, enum, эндпоинты, классы) проверяет `python3 .github/bin/docs-drift.py`, сверено до 0 на 2026-10-16 (LFPT-0615). `docs/infrastructure-security.md` и `docs/telegram-ai-pipeline.md` — приватные (в `.gitignore`), в облачном клоне их нет и не должно быть; IP сервера, доверенные IP, SSH-доступы и идентификаторы роутины в `docs/` и любые публичные файлы не писать.

**Многомодульный монолит.** Корневой POM собирает семь модулей. `padel-bootstrap` связывает библиотеки и выпускает один Spring Boot JAR. Система использует одну PostgreSQL, один набор Liquibase и один контекст JPA. [Схема зависимостей и границ](../docs/modular-monolith/target-architecture.md).

---

История выделения модулей и проверок хранится в [приёмке фазы 4](../docs/modular-monolith/phase-4/acceptance.md), [приёмке фазы 5](../docs/modular-monolith/phase-5/acceptance.md), [документации хранения фазы 6](../docs/modular-monolith/phase-6/README.md) и [приёмке личного контура](../docs/modular-monolith/phase-8/acceptance.md).

## Размещение исходников

Административные HTTP/MVC: `padel-web/.../web/admin`. Совместимые формы, DTO и сериализуемый Owner физически в padel-web с прежними именами пакетов. Прикладные контракты по-прежнему доступны через padel-application, сервисы bootstrap реализуют контракты веб-адаптеров. [Объём](../specs/features/LFPT-2123-admin-mvc.md).

Личный и служебный Telegram, тестовые турниры, preview, классический рейтинг и Elo используют MVC в `padel-web`. Сценарии рейтинга и тестовых фикстур находятся в `padel-application/.../elo` и `preview`, отчёты и атрибуция — в `marketing`, решения бота и доставки — в `telegram` и `notification`. Почтовый и Telegram-транспорт, сборка сообщений и расписания принадлежат `padel-integrations`. Выбор профиля, локальные файлы, настройка провайдеров и подключение действующих игровых сервисов выполняются в bootstrap. [Карта служебных сценариев и проверок](../specs/features/LFPT-2120-background-delivery.md).


Действующие участники reactor перечислены в корневом `pom.xml`. Для совместимых, тестовых и служебных входов используется [карта владельцев bootstrap](../docs/modular-monolith/bootstrap-ownership.md). Явно принятые зависимости хранения описаны в [аудите #1935](../docs/modular-monolith/bootstrap-boundary-audit.md). Перед изменением Java найди определение класса и его тесты по всему репозиторию, затем сверь модуль-владелец и зависимости по POM. Имя пакета может пережить перенос, как у части engines.

| Область | Где работать сейчас |
|---|---|
| JPA/JDBC, Spring Data и маппинг хранения для уже выделенных областей | `padel-persistence/src/main/java/com/padle/core/persistence/`. `clubs` хранит клубы, `identity` — владельцев, профили, контакты, гостевое объединение и токены восстановления. `tournament` владеет `Tournament`, `TournamentRegistration`, `Payment`, их репозиториями, журналом отмен, расчётами пар и outbox. `conduct.kingofcourt` хранит проведение King of Court, раунды, корты, пары, результаты и статистику. `conduct.americano` хранит раунды, матчи, игроков, команды и JPA-адаптеры кругового турнира. `conduct.bracket` владеет `Match`, `MatchRepository` и реализацией `BracketMatchLookup`. В `conduct.history` меняются запросы журнала, поиск по ключу повтора, снятие и восстановление снимков. `conduct.points.JdbcAdditionalPoints` читает данные редактора и сохраняет корректировки. В `ranking` находятся `Ranking`, `RankingRepository` и адаптер `JpaClassicRankings`. В `registration` адаптер `JpaParticipationRequests` владеет запросами на подтверждение участия, а `JdbcPairProposalResponses` хранит ответы на предложение пары. Журнал операций с одиночными заявками обслуживает `registration.JdbcSoloRosterOperations`. Уведомления о замене партнёра хранит `registration.JdbcPairReplacementNotices`. Планировщик напоминаний получает заявки через `registration.JpaSoloRegistrationReminders`. В `tournament` адаптер `JpaPublicTournamentCatalog` читает каталог, главную и календарь, а `JpaTournamentListDetails` загружает клубы и состав сразу для списка турниров. В `publication` адаптер `JdbcTournamentSocialPackages` хранит тексты и JPG комплекта турнира. Результат финала, проведение King и порядок Americano для редактора читает `JdbcTournamentSocialDraftSource`. В `marketing` адаптеры `JdbcInternalAttribution` и `JdbcMetaAttribution` хранят визиты, привязку к игроку и согласия. Чтение маркетинговых отчётов выполняют `JdbcMarketingPaymentsReader` и `JdbcSourceReportReader` через порты application. В `telegram` адаптер `JdbcTelegramPipelineControl` хранит паузу конвейера. Адаптер `JdbcPlayerTelegramDeliveryStore` хранит попытки доставки, аренду и смещение опроса. Выборки для подтверждений, предпросмотра и напоминаний выполняют JPA-адаптеры пакета `telegram`. [Порты и владельцы Telegram](../docs/modular-monolith/phase-6/remaining-storage.md#доставка-и-опрос-telegram). В `results` адаптер `JdbcResultExportSource` читает данные турнира, участников и матчей для отчёта, а `JdbcResultExportAudit` записывает факты выгрузки. Административный JSON для сверки формирует `JdbcTournamentAuditExport` по запросу из `padel-persistence/src/main/resources/sql/tournament-audit-export.sql` |
| Прикладные сценарии, нейтральные порты и доменные типы | `padel-application/src/main/java/com/padle/core/application/`. `clubs`, `conduct`, `identity`, `marketing`, `publication`, `ranking`, `registration`, `results`, `roundrobin`, `telegram`, `tournament`. Здесь находятся сценарий классического рейтинга `RankingService` и его порт `ClassicRankings`. Другие примеры — `AdditionalPoints`, `ScoreSheet`, `ConductSnapshots`, `ConductVersions`, `PlayerProfiles`, `PairSettlements`, `ParticipationRequestStore`, `PairProposalResponses`, `PairReplacementNotices`, `SoloRegistrationReminders`, `PublicTournamentCatalog`, `TournamentListDetails`, `TournamentSocialPackages`, `SoloRosterOperations`, `TelegramPipelineControl`, `RegistrationStatus`, `TournamentType` и команды кругового проведения |
| Административные платежи и чеки | `padel-application` содержит `ManualPaymentCommands`, `ReceiptReview` и `ReceiptWindow`. `padel-web` владеет REST-маршрутами и валидацией формы чека. Bootstrap подключает права, транзакции, Thymeleaf-форму оплат и уведомление после фиксации. `padel-persistence` через `Payments` и `ReceiptStorage` ведёт строки платежей, файлы и решения. [Контракт](../docs/endpoints/payment-receipts.md) |
| Чистые расчёты турнирных форматов | `padel-tournament-engines/src/main/java/`. Входы и результаты принадлежат engines. Зависимости ограничены JDK |
| Выделенный HTTP-контракт клубов | `padel-api-contract/src/main/openapi/public-clubs.openapi.json`. Изменения generated Java DTO вносятся через JSON и генерацию Maven |
| HTTP/MVC/WS и веб-модели | `padel-web/src/main/java/com/padle/core/web/` и `padel-web/src/main/resources/` содержат перенесённые контроллеры, формы, DTO и шаблоны. Примеры — страницы клубов, кабинет, профиль, административный редактор результатов и публичное табло. Обработчики совместимых маршрутов ищи по всему reactor. |
| Email | Порт `EmailDelivery` принадлежит `padel-application`. SMTP, рендер, шаблоны `templates/email/**` и основные параметры почты находятся в `padel-integrations`. Bootstrap подключает модуль, сохраняет правила формирования писем, лимиты, метрики, асинхронность и транзакционные вызовы. |
| Meta CAPI | HTTP-клиент, планировщик и настройки в `padel-integrations`. `padel-application` определяет `MarketingEvents`, `padel-persistence` ведёт очередь, а bootstrap подключает конфигурацию интеграции и браузерные маршруты. |
| Telegram | Контракты транспорта и `PlayerProfiles` находятся в `padel-application`. HTTP-клиенты ботов и оповещений, загрузка файлов, аренда опроса и запуск фоновых задач находятся в `padel-integrations`. Bootstrap связывает конфигурацию, права, маршрутизацию команд и меню. `padel-persistence` владеет состоянием доставки и опроса. [Границы #1933](../specs/done/LFPT-1933-telegram-integrations.md) |
| Запуск и связывание Spring | В `padel-bootstrap/src/main/java` находятся главный класс, настройки безопасности и сессий, STOMP-брокер и адаптеры для соединения нескольких модулей. Конфигурация запуска и сборка Expo находятся в `padel-bootstrap/src/main/resources`. Контроллеры, шаблоны и общие браузерные ресурсы поставляет `padel-web`. |
| Публичный каталог клубов | HTTP/MVC, модель страницы и шаблоны списка/карточки находятся в `padel-web`. Bootstrap подключает `WebConfiguration`, предоставляет JSON-фасад и общий обработчик ошибок. [Маршруты](../docs/endpoints/view-controllers.md#clubviewcontroller--get-clubs-get-clubsid) |
| Личный календарь, профиль, кабинет и участие | HTTP-чтение календаря и профиля, обзор и личные действия участия, GET кабинета и профиля находятся в `padel-web`. Типизированные сценарии записи и отмены находятся в `padel-application`. Bootstrap связывает текущего игрока, сессии, транзакции и старые HTTP-маршруты записи. [Карта владельцев фазы 8](../docs/modular-monolith/phase-8/acceptance.md#границы-после-фазы-8) |
| Управление мероприятием и права организатора | `TournamentAdministration` в `padel-application` определяет доступ к событию, назначение и активность новой площадки и правила базовых команд. Bootstrap подключает порты, разрешает ID HTTP-ресурсов, применяет прежние ошибки, заполняет формы и ведёт транзакции. [Граница управления](../specs/done/LFPT-1925-admin-tournament-management.md) |
| Редактор результатов и история проведения | `padel-application` содержит `FinishedResultsQuery`, `FinishedResultsCommand`, `FinishedResultsReads` и порты журнала. `padel-persistence` читает строки редактора через `JpaFinishedResultsReads`. Bootstrap связывает проверку организатора, версию, транзакции проведения и публикацию после фиксации. [Границы #1931](../specs/done/LFPT-1931-conduct-history-results.md) |
| Схема БД | `padel-persistence/src/main/resources/db/changelog/`. Новый changeset добавляется в `versions/` и включается в `changelog-master.yaml` |
| Тесты | Тесты чистого движка, сценария или контракта размещаются в `src/test/java` соответствующего модуля. Интеграционные проверки собранного приложения, HTTP и браузера остаются в `padel-bootstrap/src/test/java` |
| Клиенты | React в `frontend/`, Expo в `mobile-app/`. Сборка мобильного сайта публикуется из `padel-bootstrap/src/main/resources/static/app/` |

Например, правка запроса очереди в `TournamentRegistrationRepository` идёт в `padel-persistence`, общий статус заявки в `padel-application`, а браузерный тест регистрации в `padel-bootstrap/src/test/java` с импортами из этих модулей. В совместимом типе `model/PlayerPadel` сохранён формат чтения старых сессий. JPA-профиль и запросы к нему находятся в `padel-persistence`.

Для новых потребителей отделённых сценариев используй действующий прикладной порт или сценарий. Новый storage-адаптер получает типы из application, сохраняет текущую транзакцию и общий `DataSource`. Bootstrap подключает адаптеры. Действующие переходные ссылки перечислены точными парами в [реестре](../.github/bin/persistence-bridges.txt), который проверяется по байткоду JAR.

После изменения владельца Java-типа проверь импорты и ссылки в JPQL, шаблонах и тестах на актуальной базе ветки. Компиляцию интеграционного дерева проверяет `./mvnw -B -DskipTests test-compile` из корня. `-DskipTests` пропускает запуск тестов, компиляция входит в сборку релиза.

Принятый ответ участия в `TournamentParticipationService` также отмечает собственную
строку оплат через `TournamentRegistrations.confirmParticipation`; явка и платежи
не изменяются. `JpaTournamentRegistrations` очищает отметку при отмене/реактивации.
Форма оплат передаёт `originalParticipationConfirmed`, чтобы неизменённая старая
форма не снимала новый ответ игрока; явная ручная правка сохраняется.
Контракт: [LFPT-1859](../specs/features/LFPT-1859-participation-checkmark.md).

## Сборка и проверки

Все команды Maven запускай в корне reactor. Для интеграционных тестов используй отдельный PostgreSQL 15, передав его `DB_URL`, `DB_USERNAME` и `DB_PASSWORD`. Для запуска конкретного JAR используй синтетическую базу и подходящий изолированный профиль. Список модулей и полный профиль CI смотри в [регламенте проверок](../docs/ci-check-policy.md).

```bash
./mvnw -B -DskipTests test-compile
./mvnw verify
./mvnw package -DskipTests
java -jar padel-bootstrap/target/padel-core-service-0.0.1-SNAPSHOT.jar

pnpm --dir frontend check
pnpm --dir frontend test:e2e
pnpm --dir mobile-app test
pnpm --dir mobile-app typecheck
pnpm --dir mobile-app build:site

python3 .github/bin/docs-drift.py
python3 .github/bin/check-agent-migration.py
```

Для адресной проверки сервера без сборки React применяй `-Dskip.frontend=true`. Если критерий затрагивает React или Expo, используй собранные веб-ресурсы и настоящий браузер. Проверки `.github/bin/check-*-artifact.py` читают Boot JAR. Их применимость задаёт [CI](../docs/ci-check-policy.md).

---

Утверждена [фаза 6 / #1051](../docs/modular-monolith/phase-6/README.md). Порядок выделения хранения закреплён в ADR-0007. В #1439 публичная главная использует `PublicClubQuery.countActive`. В #1440 каталог, кабинет, регистрация и уведомления читают клубы через [InternalClubReadPort](../docs/modular-monolith/phase-6/internal-club-reads.md). В #1441 клубные фасады используют [порты административного чтения и записи](../docs/modular-monolith/phase-6/admin-club-storage.md). В #1442 клубный JPA и Liquibase принадлежат [padel-persistence](../docs/modular-monolith/phase-6/club-persistence.md).

## Navigation Map (URL → Template → Controller)

### Public Pages

| URL | Template | Controller |
|-----|----------|------------|
| `GET /` | `index.html` | `HomeController` |
| `GET /login` | `login.html` | `HomeController` |
| `GET /torneos` | `torneos.html` | `TorneosController` |
| `GET /torneo/{id}` | `tournament-details.html` | `TournamentViewController` |
| `GET /tournaments/king-of-court/{kingId}` | `king-of-court-view.html` | `KingOfCourtViewController` (по ID `TournamentKingOfCourt`) |
| `GET /torneo/{tournamentId}/king-of-court` | `king-of-court-view.html` | `KingOfCourtViewController` (по ID родительского турнира) |
| `GET /tournaments/americano/{tournamentId}` | `tournaments/americano/view.html` | `AmericanoViewController` |
| `GET /tournaments/team-americano/{tournamentId}` | `tournaments/team-americano/view.html` | `TeamAmericanoViewController` |
| `GET /tournaments/team-playoff/{tournamentId}` | `tournaments/team-playoff/view.html` | `TeamPlayoffViewController` |
| `GET /clubs` | `clubs/list.html` | `ClubViewController` |
| `GET /clubs/{id}` | `clubs/view.html` | `ClubViewController` |
| `GET /ranking` | `ranking.html` | `RankingController` |
| `GET /players/registro` | `registro.html` | `PlayerPadelController` |
| `GET /players/confirmar-email` | `waitlist-confirmation.html` | `ConfirmacionEmailController` |
| `GET /cookies` | `legal/cookies.html` | `LegalController` (нет префикса `/legal` — класс без `@RequestMapping`) |
| `GET /privacidad` | `legal/privacidad.html` | `LegalController` |
| `GET /terminos` | `legal/terminos.html` | `LegalController` |
| `GET /waitlist/confirm` | `waitlist-confirmation.html` | `WaitlistController` |
| `GET /double-registration/complete` | — (redirect) | `PartnerRegistrationController` |
| `GET /double-registration/accept-pair` | — (redirect) | `PartnerRegistrationController` |
| `GET /reserva/accion/confirmar` | `waitlist-confirmation.html` | `ReserveActionController` — self-service подтверждение, что резервная заявка без партнёра актуальна (LFPT-0668) |
| `GET /reserva/accion/cancelar` | `reserve-cancel-confirm.html` | `ReserveActionController` — страница подтверждения отмены резервной заявки без партнёра (LFPT-0668) |
| `GET /oct-tg`, `/oct-wa`, `/oct-ig` | — (redirect) | `MarketingRedirectController` — короткие ссылки на `1-padel.com/?utm_...` для октябрьского календаря (LFPT-0472) |
| `GET /ig-bio` | — (redirect) | `MarketingRedirectController` — короткая ссылка на `1-padel.com/?utm_...` для профиля Instagram (LFPT-0489) |
| `GET /ig-story` | — (redirect) | `MarketingRedirectController` — постоянная анонимная ссылка для сторис и репостов: `instagram / social`, кампания `instagram_stories`, содержание `shared_story` (LFPT-0779) |
| `GET /ig-ru` | — (redirect) | `MarketingRedirectController` — главная со списком турниров; `instagram / social`, кампания `instagram_profile_ru` |
| `GET /tg-calendar` | — (redirect) | `MarketingRedirectController` — главная со списком турниров; `telegram / social`, кампания `telegram_calendar` |
| `GET /tg-posts` | — (redirect) | `MarketingRedirectController` — главная со списком турниров; `telegram / social`, кампания `telegram_posts` |
| `GET /wa-info` | — (redirect) | `MarketingRedirectController` — главная со списком турниров; `whatsapp / message`, кампания `whatsapp_group` |
| `GET /wa-broadcast` | — (redirect) | `MarketingRedirectController` — календарь на испанском, `whatsapp / messaging`, кампания `whatsapp_broadcast` |
| `GET /threads` | — (redirect) | `MarketingRedirectController` — главная со списком турниров; `threads / social`, кампания `threads_profile` |
| `GET /app/` (`/app` → редирект) | `static/app/index.html` (forward) | `MobileAppViewController` — веб-версия клиента 1Padel.App, анонимно; сюда же возвращается Google-вход из приложения (LFPT-0637, LFPT-0643) |
| `GET\|HEAD /web/**` | `static/web/**` | Статика React UI v2; shell `no-cache`, versioned assets `immutable`, независимо от Expo `/app/**` |
| `GET\|HEAD /preview`, `/preview/**` | `static/web/index.html` (forward) | Закрытый preview React: только `ROLE_SUPER_ADMIN` вне профиля `preview`; точный допуск изолированного стенда — [в описании](../docs/ui-v2-preview.md). Production routes включаются явным `app.spa.routes`, пустым по умолчанию |

### Player Area (`ROLE_PLAYER`)

| URL | Template | Описание |
|-----|----------|----------|
| `GET /players/dashboard` | `players/dashboard.html` | Кабинет игрока |
| `GET /legacy/players/dashboard` | `players/dashboard.html` | Прежний кабинет игрока |
| `GET /perfil` | `players/perfil.html` | Профиль |
| `POST /perfil/actualizar` | — (redirect) | Обновление профиля |
| `GET /recuperar-password` | — | Форма сброса пароля |
| `POST /recuperar-password/solicitar` | — | Запрос письма для сброса |
| `POST /recuperar-password/confirmar` | — | Подтверждение нового пароля |
| `POST /players/tournaments/{tournamentId}/register` | — (redirect) | Регистрация на турнир |
| `POST /players/tournaments/{tournamentId}/cancel` | — (redirect) | Отмена одиночной регистрации |
| `POST /players/tournaments/{tournamentId}/cancel-double` | — (redirect) | Отмена парной регистрации |

### Admin Panel (`ROLE_OWNER / SUPER_ADMIN / ORGANIZER`)

| URL | Template | Описание |
|-----|----------|----------|
| `GET /admin` | `admin/panel.html` | Главная панель |
| `GET /admin/tournaments` | `admin/tournaments/list.html` | Общий/клубный список: ближайшие даты и время, затем прошедшие от свежих; область ownerId сохраняется. Локальный диалог ссылки публикации Telegram/Stories |
| `GET /admin/tournaments/new` | `admin/tournaments/form.html` | Форма создания турнира |
| `GET /admin/tournaments/{id}` | `admin/tournaments/details.html` | Детали турнира + список участников |
| `GET/POST /admin/tournaments/{id}/additional-points` | Редактор ручных очков и история, включая отдельный путь `finished-results/additional-points` |
| `GET /admin/tournaments/{id}/edit` | `admin/tournaments/form.html` | Редактирование турнира |
| `GET /admin/tournaments/{id}/copy` | `admin/tournaments/form.html` | Копирование турнира |
| `GET /admin/clubs` | `admin/clubs/list.html` | Список клубов |
| `GET /admin/clubs/new` | `admin/clubs/form.html` | Форма создания клуба |
| `GET /admin/clubs/{id}` | `admin/clubs/details.html` | Детали клуба |
| `GET /admin/clubs/{id}/edit` | `admin/clubs/form.html` | Редактирование клуба |
| `GET /admin/players` | `admin/players/list.html` | Список игроков |
| `GET /admin/players/{id}` | `admin/players/details.html` | Детали игрока |
| `GET /admin/tournaments/king-of-court/{kingId}` | `admin/tournaments/king-of-court.html` | Управление King of Court |
| `GET /admin/tournaments/{tournamentId}/payments` | `admin/tournaments/payments.html` | Управление платежами турнира; компактный раскрываемый блок участия и Telegram с сохранением выбора для аккаунта и турнира |
| `GET /admin/tournaments/{id}/results-export/preview`, `POST /admin/tournaments/{id}/results-export` | — (XLSX / CSV ZIP) | ResultExportController, только SUPER_ADMIN; [контракт](../docs/endpoints/tournament-results-export.md) |
| `GET /admin/export` | — (Excel file) | Экспорт всех данных в Excel |

### Americano Admin Pages

| URL | Template | Описание |
|-----|----------|----------|
| `GET /tournaments/americano/admin/{tournamentId}` | `admin/americano/tournament.html` | Americano турнир (реальный путь — не `/admin/americano/...`) |
| `GET /tournaments/team-americano/admin/{tournamentId}` | `admin/americano/tournament-double.html` | Team Americano |
| `GET /tournaments/team-playoff/admin/{tournamentId}` | `admin/americano/tournament-playoff.html` | Плей-офф |
| `POST /tournaments/americano/{tournamentId}/preview-rounds` | `admin/americano/preview-rounds.html` | Предпросмотр раундов — только по сабмиту формы конфигурации, прямого GET-URL нет |
| `POST /tournaments/team-americano/preview` (`tournamentId` в форме) | `admin/americano/preview-double-rounds.html` | Предпросмотр командных раундов — та же логика, только по сабмиту формы |

**Мёртвый роут (не падает, LFPT-314):** `GET /tournaments/americano/admin/{tournamentId}/preview` не используется нигде в UI (нет ссылок ни в одном шаблоне/JS). Раньше для неинициализированного турнира падал (`TemplateInputException` на несуществующий `admin/americano/initialize`); теперь просто редиректит — на `/admin/tournaments/{tournamentId}`, если турнир не инициализирован, на `/tournaments/americano/admin/{tournamentId}`, если уже инициализирован. Рабочий предпросмотр — через `POST .../preview-rounds` (форма на странице деталей турнира).

**Не мёртвый роут, но раньше падал (LFPT-316):** `GET /tournaments/americano/{tournamentId}/initialize` технически публичный (не под `/admin/`), прямых ссылок в UI на него нет, но реально достижим — catch-блок `POST /tournaments/americano/{tournamentId}/preview-rounds` при любом исключении из `AmericanoService.previewRounds(...)` редиректит именно сюда. Раньше для неинициализированного турнира падал (`TemplateInputException` на несуществующий `tournaments/americano/initialize`); теперь редиректит на `/admin/tournaments/{tournamentId}` (та же рабочая страница с формой конфигурации/предпросмотра/инициализации, откуда и приходит форма `preview-rounds`). Две другие ветки метода (неверный тип турнира → `/tournaments/{tournamentId}`, уже инициализирован → `/tournaments/americano/{tournamentId}`) не изменились.

**Мёртвые роуты без шаблонов (не падают, LFPT-330):** в `AmericanoViewController` шесть GET-роутов ссылались на несуществующие шаблоны `tournaments/americano/{register,rounds,round,match,match-result,player-stats}` и отдавали 500 (`TemplateInputException`) любому залогиненному пользователю по прямому URL. Ссылок на них в UI нет: раунды и результаты Americano идут через `/api/tournaments/americano/**`, запись игрока — со страницы `/torneo/{id}`. Теперь это редиректы: `GET /{id}/register` → `/torneo/{id}`; `GET /{id}/rounds`, `/rounds/{roundId}`, `/matches/{matchId}`, `/matches/{matchId}/result` → `/tournaments/americano/{tournamentId}`; `GET /{id}/players/{playerId}` → `/tournaments/americano/{id}/ranking`. Сюда же приземляются редиректы form-POST `rounds/{id}/start|complete` и `matches/{id}/result` этого контроллера (из UI тоже не вызываются — UI использует API).

### Internal / Test Pages

| URL | Template | Описание |
|-----|----------|----------|
| `GET /test/tournaments` | `test/tournaments.html` | Управление тестовыми турнирами (регистрация игроков, создание пар) |

---

## REST API Endpoints

Публичное (анонимное) расписание для мобильного приложения: `GET /api/public/tournaments` и `GET /api/public/tournaments/{id}` — без входа, отдельный DTO без контактов участников и полей управления; те же правила видимости, что у `/` и `/torneo/{id}`. Контракт — [docs/endpoints/public-schedule.md](../docs/endpoints/public-schedule.md). Остальной `/api/**` (в т.ч. `/api/tournaments/**`) сохраняет авторизацию.

### Auth API (`/api/auth`)

| Method | URL | Описание |
|--------|-----|----------|
| POST | `/api/auth/login` | Логин, возвращает JWT access + refresh токены |
| POST | `/api/auth/refresh` | Обновление access-токена по refresh-токену |
| GET | `/api/auth/me` | Данные текущего авторизованного пользователя |
| GET | `/api/auth/session` | Типизированное состояние same-origin web-сессии для React; anonymous/Player/Owner, `no-store`, без JWT и контактов |

### Players API (`/players/api`, `/api/players`)

| Method | URL | Описание |
|--------|-----|----------|
| POST | `/players/registro` | Регистрация (form) |
| POST | `/players/api/registro` | Регистрация (JSON) |
| GET | `/players/api` | Список всех игроков |
| GET | `/players/api/{id}` | Игрок по ID |
| GET | `/players/api/confirmar-email` | Подтверждение email по токену |
| PATCH | `/api/players/me/contact` | Обновление контакта (телефон / Telegram) |
| GET | `/api/players/me/contact-status` | Проверка наличия контакта |
| GET | `/api/players/me/tournaments` | «Мои мероприятия» (LFPT-0637) — предстоящие/история, только просмотр |
| GET | `/api/players/me/events` | Типизированный кабинет игрока, собственные заявки, история и доступные действия |
| GET | `/api/players/me/calendar` | Собственные действующие публичные регистрации, без оплат и контактов |
| POST | `/api/players/me/events/{registrationId}/withdraw` | Личный выход с версией заявки |
| PUT | `/api/players/me/events/{registrationId}/contact-visibility` | Согласие на показ контактов при поиске партнёра |
| GET | `/api/players/search` | Поиск партнёра для парной регистрации — по имени/фамилии/email/телефону/Telegram (LFPT-0679) |

### Tournaments API (`/api/tournaments`)

| Method | URL | Описание |
|--------|-----|----------|
| GET | `/api/tournaments` | Все турниры |
| GET | `/api/tournaments/upcoming` | Предстоящие турниры |
| GET | `/api/tournaments/{id}` | Турнир по ID |
| GET | `/api/tournaments/club/{clubId}` | Турниры клуба |
| GET | `/api/tournaments/status/{status}` | Турниры по статусу |
| GET | `/api/tournaments/search` | Поиск турниров |
| GET | `/api/tournaments/my` | Турниры текущего пользователя |
| POST | `/api/tournaments` | Создать турнир |
| PUT | `/api/tournaments/{id}` | Обновить турнир |
| PATCH | `/api/tournaments/{id}/status` | Изменить статус |
| DELETE | `/api/tournaments/{id}` | Удалить турнир |

### Double Tournament Registration API (`/api/tournaments/double`)

| Method | URL | Описание |
|--------|-----|----------|
| POST | `/api/tournaments/double/{tournamentId}/register` | Регистрация пары — создаёт запись для первого игрока, отправляет приглашение второму |
| POST | `/api/tournaments/double/confirm` | Подтверждение второго игрока по токену |
| POST | `/api/tournaments/double/{tournamentId}/register-solo` | Одиночная регистрация с намерением найти пару на месте |
| POST | `/api/tournaments/double/{tournamentId}/add-partner` | Добавить партнёра к уже созданной одиночной регистрации |
| GET | `/api/tournaments/double/{tournamentId}/looking-for-partner` | Список игроков, ищущих пару на турнир |
| POST | `/api/tournaments/double/{tournamentId}/propose-pair/{targetRegistrationId}` | Предложить объединиться в пару другому игроку без пары |
| POST | `/api/tournaments/double/accept-pair` | Принять предложение объединиться в пару |

### King of Court API (`/api/king-of-court`)

| Method | URL | Описание |
|--------|-----|----------|
| POST | `/api/king-of-court/tournaments/{tournamentId}/initialize` | Инициализировать KoC турнир |
| GET | `/api/king-of-court/tournaments/{kingId}/state` | Текущее состояние (раунды, корты, счёт) |
| GET | `/api/king-of-court/tournaments/{kingId}/ranking` | Итоговый рейтинг |
| POST | `/api/king-of-court/matches/result` | Сохранить результат матча |
| PUT | `/api/king-of-court/matches/result/{resultId}` | Обновить результат матча |
| POST | `/api/king-of-court/tournaments/{kingId}/next-round` | Перейти к следующему раунду |
| POST | `/api/king-of-court/tournaments/{kingId}/rollback` | Откатить последний раунд |
| POST | `/api/king-of-court/tournaments/{kingId}/finish` | Завершить турнир |
| POST | `/api/king-of-court/tournaments/{kingId}/youtube` | Сохранить ссылку на YouTube |
| GET | `/api/king-of-court/tournaments/{kingId}/players/{playerId}/history` | История матчей игрока |
| GET | `/api/king-of-court/debug/tournaments/{kingId}/check-players` | Debug: проверка состава игроков |
| GET | `/api/king-of-court/ping` | Health check |

### Americano API (`/api/tournaments/americano`)

| Method | URL | Описание |
|--------|-----|----------|
| POST | `/{tournamentId}/register/{playerId}` | Регистрация игрока |
| DELETE | `/{tournamentId}/cancel/{playerId}` | Отмена регистрации |
| GET | `/{tournamentId}/initialized` | Проверить инициализацию |
| GET | `/{tournamentId}/rounds` | Список раундов |
| GET | `/rounds/{roundId}` | Раунд по ID |
| POST | `/rounds/{roundId}/start` | Начать раунд |
| POST | `/rounds/{roundId}/complete` | Завершить раунд |
| GET | `/{tournamentId}/matches` | Все матчи |
| GET | `/rounds/{roundId}/matches` | Матчи раунда |
| GET | `/matches/{matchId}` | Матч по ID |
| POST | `/matches/{matchId}/result` | Сохранить результат |
| GET | `/{tournamentId}/ranking` | Рейтинг |
| GET | `/{tournamentId}/ranking/simple` | Упрощённый рейтинг |
| GET | `/{tournamentId}/players/{playerId}/stats` | Статистика игрока |
| GET | `/{tournamentId}/players/count` | Количество игроков |
| POST | `/{tournamentId}/players/{playerId}/dropout` | Выбыл из турнира |
| POST | `/{tournamentId}/finish` | Завершить турнир |
| PUT | `/rounds/{roundId}/points-limit` | Обновить лимит очков |

### Clubs API (`/api/clubs`)

| Method | URL | Описание |
|--------|-----|----------|
| GET | `/api/clubs` | Все клубы |
| GET | `/api/clubs/active` | Активные клубы |
| GET | `/api/clubs/{id}` | Клуб по ID |
| GET | `/api/clubs/nombre/{nombre}` | По названию |
| GET | `/api/clubs/zona/{zona}` | По зоне |
| GET | `/api/clubs/search` | Поиск |
| POST | `/api/clubs` | Создать клуб |
| PUT | `/api/clubs/{id}` | Обновить клуб |
| DELETE | `/api/clubs/{id}` | Мягкое удаление |
| DELETE | `/api/clubs/{id}/hard` | Жёсткое удаление |

### Owners API (`/api/owners`)

| Method | URL | Описание |
|--------|-----|----------|
| GET | `/api/owners/super-admin` | Данные суперадмина |
| GET | `/api/owners/{id}` | Владелец по ID |
| PUT | `/api/owners/{id}` | Обновить владельца |

### Admin Action Endpoints (form POST)

| Method | URL | Описание |
|--------|-----|----------|
| POST | `/admin/tournaments` | Создать турнир |
| POST | `/admin/tournaments/{id}/edit` | Обновить турнир |
| POST | `/admin/tournaments/{id}/status` | Изменить статус |
| POST | `/admin/tournaments/{id}/delete` | Удалить турнир |
| POST | `/admin/tournaments/{id}/deactivate` | Деактивировать |
| POST | `/admin/tournaments/{tournamentId}/move-to-waitlist/{playerId}` | Перенести в лист ожидания |
| POST | `/admin/tournaments/{tournamentId}/move-to-main/{playerId}` | Перевести в основной состав |
| POST | `/admin/clubs` | Создать клуб |
| POST | `/admin/clubs/{id}/edit` | Обновить клуб |
| POST | `/admin/clubs/{id}/toggle-status` | Включить/отключить клуб |
| POST | `/admin/clubs/{id}/delete` | Удалить клуб |
| POST | `/admin/players/{id}/nivel` | Задать уровень игрока (SUPER_ADMIN) |
| POST | `/admin/players/{id}/name` | Изменить имя и фамилию игрока (SUPER_ADMIN) |
| POST | `/admin/players/{id}/guest-credentials` | Временный пароль гостевого аккаунта (SUPER_ADMIN) |
| POST | `/api/players/me/guest-profile-claims` | Заявка игрока на ручное подтверждение гостевого профиля |
| GET | `/api/admin/guest-profile-claims/{reference}` | Проверка заявки организатором |
| POST | `/api/admin/guest-profile-claims/{reference}/approve` | Привязка гостевой истории после сверки номера |
| POST | `/api/admin/players/{guestId}/activate-guest-profile` | Активация исходного гостевого профиля |
| POST | `/admin/players/{id}/delete` | Удалить игрока (SUPER_ADMIN) |
| POST | `/admin/tournaments/king-of-court/start` | Запустить KoC турнир |
| POST | `/admin/tournaments/king-of-court/{kingId}/finish` | Завершить KoC турнир |
| POST | `/admin/tournaments/king-of-court/{kingId}/next-round` | Следующий раунд KoC |
| POST | `/admin/tournaments/king-of-court/{kingId}/youtube` | Сохранить YouTube ссылку |
| POST | `/admin/tournaments/{tournamentId}/matches/generate` | Сгенерировать сетку матчей |
| POST | `/admin/tournaments/{tournamentId}/matches/{matchId}` | Обновить результат матча |

### Test / Internal Endpoints (`/test/tournaments`)

| Method | URL | Описание |
|--------|-----|----------|
| GET | `/test/tournaments` | Страница управления тестовыми турнирами |
| POST | `/{tournamentId}/register-test-players` | Зарегистрировать тестовых игроков (ID 1–50) |
| POST | `/{tournamentId}/clear-test-players` | Очистить тестовые регистрации |
| POST | `/{tournamentId}/register-real-players` | Зарегистрировать реальных игроков по ID |
| POST | `/{tournamentId}/register-pair` | Зарегистрировать пару из базы |
| POST | `/{tournamentId}/register-guest-pair` | Зарегистрировать пару (один/оба не в базе) |
| POST | `/{tournamentId}/remove-player/{playerId}` | Отменить участие с сохранением истории (`RegistrationCancellationController`), повтор безопасен |
| GET | `/{tournamentId}/stats` | Статистика турнира |
| GET | `/{tournamentId}/stats-enhanced` | Расширенная статистика + список пар |
| GET | `/{tournamentId}/players` | Список зарегистрированных игроков |
| GET | `/available-players` | Доступные игроки для регистрации |
| GET | `/available-players-for-pairs` | Доступные игроки для создания пар |
| GET | `/available-pairs` | Список уже зарегистрированных пар |
| GET | `/search-players` | Поиск игроков по имени/телефону |
| GET | `/debug/registrations/{tournamentId}` | Debug: регистрации турнира |
| GET | `/debug/player-count` | Debug: количество игроков |
| GET | `/debug/first-players` | Debug: первые записи |
| POST | `/create-test-player` | Создать одного тестового игрока |
| POST | `/create-test-players-bulk` | Массовое создание тестовых игроков |
| POST | `/delete-test-players-bulk` | Массовое удаление тестовых игроков |
| GET | `/test-players-count` | Количество тестовых игроков |

### Other APIs

| Method | URL | Описание |
|--------|-----|----------|
| POST | `/api/cookies/accept` | Принять все cookie |
| POST | `/api/cookies/reject` | Отклонить cookie |
| POST | `/api/cookies/customize` | Настроить cookie |
| GET | `/api/admin/email-stats` | Статистика отправки email |
| GET | `/api/admin/email-daily-count` | Количество писем за день |
| GET | `/api/admin/players/duplicates-audit` | Read-only отчёт о потенциальных дублях игроков (`SUPER_ADMIN`, LFPT-0677) |
| POST | `/admin/tournaments/{tournamentId}/payments/save` | Зафиксировать платёж вручную (админом) |

### WebSocket

Публичное табло: `PublicLiveController`, `PublicLiveChannelInterceptor` и `PublicLiveTopic` находятся в `padel-web`. Bootstrap подключает общий брокер и рабочие сценарии чтения, проверки видимости и публикации после commit. [Контракт публичного табло](../docs/endpoints/public-live.md)

Восстановление истории Team Playoff после commit отправляет `STATE_UPDATED` в legacy-тему и прежний public invalidation; rollback не публикует обновление. [Доставка и проверка](../docs/endpoints/conduct-history-realtime.md).

| Endpoint | Topic | Описание |
|----------|-------|----------|
| `/ws` (SockJS) | `/topic/tournament/{kingId}` | Real-time обновления King of Court |

---

## Architecture

### Общая модель страниц

`config/PageModelAdvice` добавляет `siteBaseUrl: String` из `app.base-url` без завершающих `/` в модели публичных страниц, кабинета игрока и админки. В Thymeleaf атрибут доступен как `${siteBaseUrl}`. Обработчики `@ResponseBody` и `@RestController` исключены; MVC-тесты проверяют сохранность адресов редиректов. Размещение MVC-адаптеров и связывание показаны на [схеме модулей](../docs/modular-monolith/target-architecture.md).

### Two User Types

Принципалы Spring Security отделены от сущностей хранения.

| Принципал bootstrap | Сущность и таблица в persistence | Роли |
|---------------------|-----------------------------------|------|
| `PlayerPrincipal` | `PlayerPadel`, `player_padel_db` | `ROLE_PLAYER` |
| `Owner` | `OwnerEntity`, `owners_db` | `ROLE_OWNER`, `ROLE_SUPER_ADMIN`, `ROLE_ORGANIZER` |

`CompositeUserDetailsService` пробует `OwnerUserService` первым, затем `PlayerUserDetailsService`. Важно для form login, JWT-фильтра и remember-me.

### Authentication Flow

- **Web UI**: form login → Spring session cookie. В prod `JdbcWebSessionConfiguration` в persistence включает Spring Session JDBC, `PersistentWebSessionConfiguration` в bootstrap задаёт cookie. `AdminSessionPolicy` и `AdminSessionFilter` ограничивают Owner 12 часами от входа, проверяют актуальные пароль, роль и назначения; активность срок не продлевает, 30-дневный remember-me для Owner отключён. При успехе: admin → `/admin`, player → `/players/dashboard`.
- **Повторный вход Owner**: `admin-session.js` в административном заголовке показывает уведомление без перезагрузки страницы и возвращает через обычную форму входа на текущий маршрут. Offline/5xx не означает logout; POST не повторяется автоматически. Черновики Team Playoff и индивидуального Americano разделены по ID владельца. Браузерная проверка четырёх ролей RU/ES/EN: `AdminSessionBrowserTest`; длительная проверка на отдельной локальной базе: `tests/admin-session-soak.py`.
- **API**: `JwtAuthenticationFilter` извлекает Bearer-токен и устанавливает `SecurityContext`. `JwtService` выпускает access (24h) и refresh (7d) токены с claims: `userId`, `fullName`, `role`, `tokenType`.
- **React web**: использует ту же form-login/remember-me сессию и CSRF cookie; состояние читает
  через `GET /api/auth/session`. `/preview/**` проверяется сервером на `ROLE_SUPER_ADMIN`; в изолированном профиле `preview` GET/HEAD согласованных публичных страниц доступны за внешним паролем, а личные страницы кабинета, профиля и заявок — PLAYER/SUPER_ADMIN. Служебные страницы остаются административными. В обычных профилях исключение не действует.
- **Google OAuth2**: `CustomOAuth2UserService` создаёт/обновляет `PlayerPadel` при первом входе; `OAuth2AuthenticationSuccessHandler` выпускает JWT и делает redirect.
- **Rate limiting**: `RateLimitFilter` (Bucket4j + Guava cache) блокирует IP, превышающие порог попыток регистрации.

### Tournament Formats

Enum `TournamentType` определяет четыре формата, у каждого свой сервис:

| Format | Service | Key models |
|--------|---------|------------|
| Одиночный / парный bracket | `BracketService` | `Match`, `MatchStatus` |
| King of Court | `KingOfCourtService` | `TournamentKingOfCourt`, `KingOfCourtRound`, `KingOfCourtCourt`, `KingOfCourtPlayerStats` |
| Americano | `AmericanoService` | `AmericanoRound`, `AmericanoMatch`, `AmericanoPlayer` |
| Team Americano | `TeamAmericanoService` | `AmericanoTeam`, `AmericanoRound` |

King of Court шлёт real-time состояние на `/topic/tournament/{kingId}` через `WebSocketService`.

### Registration Status Flow

`TournamentRegistration.status` (enum `RegistrationStatus`). Резерв продвигается при освобождении места, без приглашения с таймером. В парных турнирах место получает первая готовая пара по `queuedAt`. См. [specs/MASTER.md § Статусы регистрации](../specs/MASTER.md#статусы-регистрации-на-турнир).

### Double Tournament Registration Flow

Технические endpoint'ы: `POST /api/tournaments/double/{tournamentId}/register` → `GET /double-registration/complete?token=...` (`PartnerRegistrationController`) → `POST /api/tournaments/double/confirm`. Бизнес-описание флоу — см. [specs/MASTER.md § Флоу парной регистрации](../specs/MASTER.md#флоу-парной-регистрации).

### Как найти владельца по типу изменения

| Изменение | Владелец и проверка |
|---|---|
| Маршрут клуба или экран результатов | Найди mapping в `padel-web`, проверь прикладной порт и связывание прав в bootstrap. Интеграционные тесты собранного приложения лежат в `padel-bootstrap/src/test/java`, например `PublicClubApplicationIntegrationTest` для каталога. Для UI используй браузер. |
| Запрос дополнительных очков или миграция | JDBC-адаптер `JdbcAdditionalPoints` и ресурсы Liquibase принадлежат `padel-persistence`. Порт `AdditionalPoints` — в `padel-application`. Интеграция проверяется на отдельной PostgreSQL. При изменении миграций CI сверяет запуск на чистой базе и обновление. |
| Вызов Telegram или почтовый шаблон | HTTP/SMTP и шаблоны принадлежат `padel-integrations`. Используй нейтральный порт из `padel-application`, сохрани границы транзакций и проверяй через тестовый транспорт. Например, `PlayerTelegramApiTest` находится в тестовом дереве bootstrap, а `MetaDeliveryJobTest` — в модуле интеграций. |

Сверяй соответствующий POM, где определены исходники, ресурсы, тесты и зависимости. [Полная карта владельцев](#размещение-исходников) и [граф модулей](../docs/modular-monolith/target-architecture.md) помогают проследить вызов через слои.

### Database Tables

| Table | Entity | Описание |
|-------|--------|----------|
| `player_padel_db` | `PlayerPadel` | Игроки |
| `owners_db` | `Owner` | Владельцы/администраторы |
| `club_db` | `Club` | Клубы |
| `tournaments_db` | `Tournament` | Турниры |
| `tournament_registrations_db` | `TournamentRegistration` | Регистрации (со статусом) |
| `matches_db` | `Match` | Матчи bracket-турниров |
| `ranking_db` | `Ranking` в `padel-persistence` | Рейтинг игроков |
| `payments_db` | `Payment` | Платежи (без реального платёжного шлюза — фиксируются вручную админом) |
| `password_reset_tokens_db` | `PasswordResetToken` в `padel-persistence` | Токены сброса пароля, связь по `player_id` |
| `tournament_king_of_court_db` | `TournamentKingOfCourt` | KoC конфигурация |
| `king_of_court_round_db` | `KingOfCourtRound` | Раунды KoC |
| `king_of_court_court_db` | `KingOfCourtCourt` | Корты KoC |
| `court_players_db` | — (M:N) | Игроки на корте KoC |
| `court_teams_db` | `CourtTeam` | Команды на корте KoC |
| `king_of_court_player_stats_db` | `KingOfCourtPlayerStats` | Статистика KoC |
| `king_of_court_match_result_db` | `KingOfCourtMatchResult` | Результаты KoC |
| `americano_rounds_db` | `AmericanoRound` | Раунды Americano |
| `americano_matches_db` | `AmericanoMatch` | Матчи Americano |
| `americano_players_db` | `AmericanoPlayer` | Игроки Americano |
| `americano_teams_db` | `AmericanoTeam` | Команды Team Americano |
| `telegram_pipeline_state_db` | `JdbcTelegramPipelineControl` в `padel-persistence` | Выключатель Telegram-входа в конвейер |

### Database Migrations

Все изменения схемы — YAML-файлы в `padel-persistence/src/main/resources/db/changelog/versions/`, подключены через `changelog-master.yaml`. `ddl-auto = none` оставляет управление схемой Liquibase. Новые файлы добавлять со следующим номером и регистрировать в `changelog-master.yaml`.

### Email Templates

HTML-письма используют Thymeleaf-шаблоны в `padel-integrations/src/main/resources/templates/email/`:

| Файл | Когда отправляется |
|------|--------------------|
| `bienvenida.html` | После регистрации нового игрока |
| `confirmacion.html` | Подтверждение email |
| `tournament-confirmation.html` | Подтверждение регистрации на турнир |
| `new-partner-invitation.html` | Приглашение второго игрока в пару |
| `vacancy-invitation.html` | Приглашение из листа ожидания (с дедлайном) |
| `waitlist-notification.html` | Уведомление о попадании в лист ожидания |
| `no-spots-left.html` | Уведомление что мест нет |
| `recuperar-password.html` | Ссылка для сброса пароля |
| `pair-tournament-reminder.html`, `individual-tournament-reminder.html`, `cancha-abierta-reminder.html` | Напоминание за 5 ч до старта турнира |
| `partner-data-reminder.html`, `looking-for-partner-notification.html`, `pair-proposal.html`, `admin-solo-registration.html` | Соло-регистрация на парный турнир |
| `partner-deadline-reserve.html` | Соло-регистрация (`SOLO_ADD_LATER`) переведена в резерв по дедлайну (старт − 24ч) (LFPT-0668) |
| `partner-final-reminder.html` | Повторное напоминание за 3ч до старта резервной заявке без партнёра, с действиями добавить/подтвердить/отменить (LFPT-0668) |
| `registration-cancelled.html` | Отмена регистрации на турнир — независимо от инициатора (игрок/админ/система), с причиной отмены, если она указана (LFPT-0752) |
| `registration-moved-to-reserve.html` | Перевод игрока из основного состава в резерв администратором — отдельное письмо от постановки в очередь при регистрации (LFPT-0752) |

### Observability

Custom AOP-аннотации → Micrometer:
- `@Timed` → `TimedAspect` → `Timer`
- `@Counted` → `CountedAspect` → `Counter`
- `@TrackErrors` → `TrackErrorsAspect` → error counter

Prometheus scrapes `/actuator/prometheus`. Логи — структурированный JSON (встроенный logback `JsonEncoder` для файла, JSON-шаблон сообщения в loki4j appender 2.x), отправляются в Loki. Grafana визуализирует всё.

Grafana доступна по адресу `https://epadel.org/grafana/`. Дашборды:

| Дашборд | Что показывает |
|---------|----------------|
| JVM Micrometer | Heap, GC, threads, CPU |
| SpringBoot APM | HTTP метрики, latency, error rate |
| Application Logs | Логи Spring Boot в реальном времени (Loki, фильтр по уровню и тексту) |
| Email Business Metrics | Письма по типам, дневной лимит (300), ошибки — `/grafana/d/email-business-metrics/` |
| CrowdSec Security | Активные блокировки IP, алерты по сценариям, SSH/HTTP атаки — `/grafana/d/crowdsec-security/` |

Email Prometheus-метрики: `email_daily`, `email_daily_limit`, `email_sent_total{type}`, `email_errors_total`, `email_rejected_total`. CrowdSec метрики: `cs_active_decisions`, `cs_alerts`, `cs_bucket_poured_total`.

### Registration Anti-Abuse

Слои защиты регистрации: reCAPTCHA v3 (`RecaptchaService`) → honeypot (`@NoBotPattern` / `BotPatternValidator`) → проверка disposable-email доменов → IP rate limit (Guava + Bucket4j). Prod настройки жёстче dev.

На уровне сети (до приложения): Cloudflare CDN (для `1-padel.com`) + Nginx rate limiting (5r/s на `/login` и `/api/auth/`) + CrowdSec автоблокировка по поведению (видит реальные IP благодаря `real_ip_module`).

### Entity–DTO Mapping

Все преобразования entity → DTO через MapStruct-маперы в `mapper/`. Никогда не маппить вручную в контроллерах или сервисах. Маперы — Spring-компоненты (`componentModel = "spring"`). Lombok должен отрабатывать до MapStruct — обеспечивается `lombok-mapstruct-binding` в POM.

---

## Deployment

По [регламенту релизов](../docs/weekly-releases.md) ответственный вручную запускает `.github/workflows/production-release.yml`. Этапы поставки — сборка jar, проверка Vite/Expo и SHA-256 → неизменяемый runtime-образ в CI → пакет образа и публичного манифеста → SCP → автономный `release-runner.pyz`. Runner снимает приватный снимок фактической Compose-конфигурации и окружения; переключает только `padel-app` по image ID с `--no-deps --no-build --pull never`, проверяет readiness, revision header и байты ресурсов. Лишь после smoke фиксирует текущую версию. Ошибка восстанавливает предыдущие образ, конфигурацию и метаданные; прерванное переключение восстанавливается по журналу. Текущий/предыдущий выпуск и исходный baseline сохраняются, старые hashed chunks доступны открытым вкладкам. БД не откатывается, production SPA allowlist остаётся пустым. [Механизм, ограничения и ручное восстановление](../docs/ui-v2-release.md).


### Серверный стек (production; адрес сервера — в приватном `.agents/SECURITY.md`)

```
[UFW / iptables]
  └─ CrowdSec iptables bouncer (crowdsec-blacklists-0 ipset → DROP)
       └─ Nginx 1.18 (:443 SSL, rate limiting, geo whitelist)
            ├─ /grafana/ → Grafana :3000 (Docker)
            ├─ /ws       → Spring Boot :8080 (Docker, WebSocket)
            ├─ /api/     → Spring Boot :8080 (Docker)
            └─ /         → Spring Boot :8080 (Docker)
                              ├─ PostgreSQL :5432 (Docker)
                              ├─ Loki :3100 (Docker)
                              └─ Prometheus :9090 (Docker, + scrapes CrowdSec :6060)
```

Все Docker-порты привязаны к `127.0.0.1` (localhost binding) — прямой доступ из интернета закрыт. Подробнее — [.agents/SECURITY.md](SECURITY.md).

**Доступ для анализа:** при необходимости диагностики (проверить состояние контейнеров, логи, `current_version.txt`, health-check и т.п.) — SSH на сервер напрямую (`ssh root@<адрес сервера>`, адрес — в приватном `.agents/SECURITY.md`, в облачной роутине недоступен и не нужен). Для рутинной проверки статуса деплоя предпочтительнее `gh run view <run-id> --log` (шаг "Activate and verify release" в `production-release.yml` сообщает итог выпуска без SSH) — см. `.agents/workflows/develop-feature.md § Шаг 7`. Read-only диагностика по SSH не требует отдельного согласования; любые изменения на сервере — по-прежнему только с отдельным согласованием (см. `GIT_WORKFLOW.md §7`).

---

## Key Conventions

- `@Transactional(readOnly = true)` — дефолт на уровне класса в большинстве сервисов; write-методы переопределяют через `@Transactional`.
- Язык домена смешанный: поля entity на испанском (`nombre`, `fechaInicio`, `modalidad`), комментарии и логи на русском.
- Язык работы — русский (все разработчики русскоязычные): issue (заголовок и описание), ТЗ в `specs/**`, документация в `docs/**` и `.agents/**`, коммиты и описания PR — на русском. Подробно — [GIT_WORKFLOW.md §1.5](GIT_WORKFLOW.md).
- `PlayerContacts.hasValidContact()` — регистрация на турнир требует заполненный телефон, Telegram необязателен. `PlayerContactService` нормализует новый номер по стране в E.164 и проверяет дубли транзакционно. ID вошедшего игрока берётся из `PlayerPrincipal`; перед записью и при запросе статуса контактов читается актуальный профиль через `PlayerService`.
- `TournamentLevelPolicy` (LFPT-0303) — самостоятельная регистрация на турнир с "простой" категорией (`Nivel.isPlayerLevel(categoriaNivel)`, т.е. `C9..C4`/`D9..D6`) требует уровень игрока в пределах ±1 ступени от категории турнира; не применяется к `CANCHA_ABIERTA`/`PADEL_CLINIC`, `TODOS`/`PRINCIPIANTES`/диапазонам/`SUMA_*`. Проверяется в `TournamentService.registerPlayer()` и в точках самостоятельной регистрации `DoubleTournamentRegistrationService` (не в `TestTournamentController` — ручная регистрация организатором не ограничивается).
- `TestTournamentController` использует прикладные порты для внутреннего тестирования организатором. SQL и JPA принадлежат модулю хранения.
- При добавлении новой Liquibase-миграции: создать файл `v1.XX-<description>.yaml` в `versions/` и добавить `include` в конец `changelog-master.yaml`.
- Таблица регистраций называется `tournament_registrations_db` (не `tournament_registration`).
- **i18n**: публичный UI, admin-панель и email-шаблоны переведены на `es`/`ru`/`en` через Spring `AcceptHeaderLocaleResolver` (auto-detect по `Accept-Language`, без переключателя). Ключи — в `padel-web/src/main/resources/i18n/messages_{es,ru,en}.properties`, JS-строки — в `static/js/i18n/messages-{es,ru,en}.js`. Подробности и статус — [docs/i18n/README.md](../docs/i18n/README.md).

## QR-ссылки Reby

| Метод и URL | Доступ | Реализация |
|---|---|---|
| `GET /qr/reby/site` | Публичный | RebyQrController, фиксированный 302, site |
| `GET /qr/reby/telegram` | Публичный | RebyQrController, фиксированный 302, telegram |
| `GET /api/admin/marketing/qr-stats` | SUPER_ADMIN | Отчёт за период по marketing_qr_daily_db |

Счётчики: QrStatsService в bootstrap, порт QrCounters в application и JdbcQrCounters в persistence; атомарный PostgreSQL upsert,
даты America/Argentina/Buenos_Aires. Подробности — docs/domain-overview.md.

## Измерение рекламы Meta

Bootstrap обслуживает CSRF-защищённые `/api/marketing/config`, `/api/marketing/context`, `/api/marketing/events`, `/api/marketing/ack` и экспорт `/admin/marketing/export.csv` с проверкой доступа к турниру. Схемы v1.58/v1.59, источник поступления сохраняется в очереди (наличные на месте — physical_store, перевод/неизвестный — other), интеграция выключена по умолчанию.

CAPI-клиент, фоновая доставка и привязка настроек `padel-meta.yml` принадлежат `padel-integrations`. Очередью управляет адаптер `JdbcMarketingEvents` в `padel-persistence` через порт `MarketingEvents`. HTTP-слой в bootstrap получает `MetaBrowserSettings` из `padel-application`. [Контракт, статусы, очередь, настройка и Test Events](../docs/endpoints/meta-marketing.md).


## QR напечатанных листовок
QrLandingConfig / QrLandingInterceptor: только успешный GET / с точными UTM
black_padel, 15cero_villa_crespo, 15cero_saavedra. Существующие QR неизменны.
GET /api/admin/marketing/qr-summary — SUPER_ADMIN, общий отчёт с source и from/to.
Старый qr-stats остаётся Reby. Миграция v1.60 расширяет CHECK источника.


GET /admin/marketing/qr — страница отчёта QR, только SUPER_ADMIN (HTTP + method).
Данные через /api/admin/marketing/qr-summary, фильтры from/to/source, ES/RU/EN.
Thymeleaf admin/qr-report, static/js/qr-report.js, static/css/qr-report.css.

## Календарь мероприятия

`GET /api/public/tournaments/{id}/calendar`, `/calendar/google`, `/calendar/event.ics` (последние два — относительно `/api/public/tournaments/{id}`): только чтение активного мероприятия, правила доступа как у `/torneo/{id}`. Один источник данных — `TournamentCalendarService`, Google TEMPLATE и iCalendar — `CalendarEventWriter`; кнопка — `calendar-picker.js`. Настройки `durationMinutes`, `timeZone`, схема v1.67. [Контракт](../docs/endpoints/event-calendar.md).


### Публичный API UI v2

`PublicDiscoveryController` в `padel-web` обслуживает `GET /api/public/home` и `/api/public/catalog` через интерфейс `PublicDiscovery`. Клубные `GET /api/public/clubs` и `/api/public/clubs/{id}` в `padel-web` вызывает `PublicClubController` через `PublicClubCatalog`, реализованный в `PublicDiscoveryService`. `PublicTournamentCatalog` возвращает страницу с общим числом совпадений. Criteria, сортировка и пакетное чтение мест и клубов находятся в `padel-persistence`. Мобильный `/api/public/tournaments` сохранён. [Контракт](../docs/endpoints/public-schedule.md#публичные-данные-ui-v2).

`PublicCalendarController` в `padel-web` вызывает `PublicCalendar`, реализованный в `PublicCalendarService`. GET `/api/public/calendar`, `/api/public/calendar/catalog` — публичный месяц без усечения и безопасный карточный каталог. GET `/api/players/me/calendar` — отдельные статусы только текущего PLAYER. Общие формат и уровни, локальные даты, названия организаций и публичные справочники. [Контракт](../docs/endpoints/public-calendar.md).


React UI v2: `/preview/` — главная, `/preview/torneos` — каталог с URL-фильтрами и серверной пагинацией. `frontend/src/api/discovery.ts` соответствует публичному API; `Catalogue` и `EventCard` отображают серверную вместимость. Служебный фундамент — `/preview/foundation`.


### Веб-карточка и SEO UI v2

`GET /api/public/events/{id}` принадлежит `padel-web`: `PublicEventController` вызывает действующий фасад `PublicEventService` через `PublicEvent`. Безопасный `PublicEventResponse` получает format/phase от `PublicEventStateService`. `PublicPageMetadata` в `padel-web` определяет метаданные event/club preview, сохраняя assets и noindex. Production allowlist пуст; прежний мобильный DTO не расширен.


React #907: `EventPage`, `ClubsPage`, `ClubPage`; типы/URL-проверки в `frontend/src/api/eventDetails.ts`, локальный QR/share — `ShareDialog`. Карточка клуба блокирует подмену clubId через query. Мобильный и legacy UI сохраняются; серверные метаданные предоставляет #944.

### Аккаунт UI v2

`PlayerProfileController` в `padel-web` обслуживает чтение своего профиля. `AccountController` / `AccountService` / `AccountMapper` в bootstrap обслуживают регистрацию, запись профиля и смену/reset пароля. `PublicAccountConfigController` обслуживает публичную конфигурацию. Spring `/login` и `/logout` отвечают JSON по Accept, mobile JWT сохранён. Методозависимый RateLimitFilter не эскалирует обычную валидацию. [Контракт](../docs/endpoints/account.md).

### React: аккаунт UI v2

`AccountPage` / `AccountNav` / `Captcha`: реальные формы входа, регистрации, reset и профиля под `/preview/**`. `frontend/src/api/account.ts` — типизированный session/profile контракт, разделение кэша профиля по ID и обновление вкладок. Ручной язык синхронизирован с серверной cookie lang. Production preview остаётся SUPER_ADMIN; публичные auth-маршруты не переключены.

### React: юридические и системные страницы

`LegalPage`: утверждённые тексты трёх языков из старых шаблонов, статическая миграция `frontend/scripts/sync-legal-content.py` и тест эквивалентности. `CookieConsent`: существующий серверный контракт, CSRF и update/revoke hooks без загрузки SDK в preview. `SystemPage`, `ReadError`, `AppErrorBoundary`: безопасные статусы, offline, 429/Retry-After и 401 с destination. Production routes сохранены.


### LFPT-0903: публичные live-снимки

GET/HEAD `/api/public/events/{eventId}/live` и `/api/public/king-of-court/{kingId}/live` разрешены анонимно, с проверкой active/не BORRADOR, no-store и безопасным DTO для всех ролей. [Контракт, ошибки, пакетное чтение и STOMP](../docs/endpoints/public-live.md). В `/topic/public/live/{eventId}` только invalidation после commit; wildcard SUBSCRIBE и клиентский SEND в публичный topic запрещены. Мутации и мобильный API прежние; preview остаётся SUPER_ADMIN.


## LFPT-0911: пользовательские live-экраны UI v2

Реализованы отдельные preview views KoC, индивидуального Americano и Team Playoff: раунды/корты, серверные рейтинги, история/участник, очередь и bracket, share/QR/PNG, ES/RU/EN и табло. Один STOMP-клиент слушает безопасный public topic #903; события объединяются в refetch, reconnect/focus/visibility перечитывают snapshot, polling 20 с и Retry-After ограничивают запросы. Временные ошибки сохраняют последний снимок со stale; 403/404/409 убирают его.

[Маршруты, детали реализации, бюджеты и проверки](../frontend/README.md#lfpt-0911-пользовательские-live-экраны-ui-v2). Production URL и SUPER_ADMIN-защита preview сохранены; отдельный контур #904 и физические устройства не входят в этот результат.


### История отмен — LFPT-0900

Мягкая отмена использует RegistrationCancellationService/CancellationHistoryRepository: отдельное событие, участники и cancellationVersion. История сохраняется при повторной записи; batch-чтение для своего игрока или управляемого турнира проходит проверку доступа. Существующие сроки, PairTerms, оплата и очередь сохраняются. [Модель, права, повтор и ограничения старых запросов](../docs/endpoints/registration-cancellation.md). Два optional поля старых путей: If-Registration-Version для player cancel/cancel-double и comment для организаторской отмены. REST-кабинет #902 использует собственную историю отмен игрока.

### Закрытый контур UI v2

Профиль `preview`, пакет `preview/` и `automation/ui-preview/` создают отдельную локальную среду с синтетическими данными, gateway Basic Auth, изолированной PostgreSQL и SMTP-приёмником. Ранние проверки конфигурации/UUID-маркера выполняются до миграций. `SchedulingConfiguration` сохраняет scheduling по умолчанию и отключает его только явным `app.scheduling.enabled=false`. Контракты диагностики/reset: [docs/endpoints/ui-preview.md](../docs/endpoints/ui-preview.md), запуск/проверка/остановка: [docs/ui-v2-preview.md](../docs/ui-v2-preview.md). Production SPA allowlist не включается.

### Данные пилота модульного монолита

В legacy-управлении Team Playoff успешное AJAX-сохранение квалификационного результата перечитывает только серверный блок `playoffStartSection`. Кнопка старта появляется по действующим Thymeleaf-условиям без навигации страницы; при отказе сохранения блок остаётся прежним. Нового API и клиентского правила допуска нет.

Браузерные проверки: `automation/ui-preview/playoff-pilot.py` и `tests/browser/modular-pilot/`. Команда `run` проверяет итоговый jar, прежние UI/API и реальные WS по [текущему эталону от 18.11](../docs/modular-monolith/phase-1/browser-expectations-2026-11-18.json); пересоздаёт только пилот. `extended` добавляет ранние 9/16/SF; `smoke --rehearse` сверяет пять snapshots через существующий выпуск/откат. `manual --reset` готовит отдельные ручные случаи и видимое окно с настоящими подтверждениями; `resume-manual` открывает без сброса, `end-manual` снимает локальную блокировку пилотных команд/check.py, не подтверждая результат. [Исходный отчёт](../docs/modular-monolith/phase-1/browser-baseline.md), [итоговая автоматизация #1045](../docs/modular-monolith/phase-1/final-report.md), [текущие ручные шаги и журнал](../docs/modular-monolith/phase-1/manual-final.md), [перенос движка #1050](../docs/modular-monolith/phase-1/engine-extraction.md). Исходная #1048 принята и влита через #1070: ручные 8/9 пар и полная автоматизация. Ручной сеанс #1045 от 18.11 сохранён с PARTIAL и принятыми ограничениями. #1195/#1196 уже в master; [повтор 20.11](../docs/modular-monolith/phase-1/followup-2026-11-20.md) отдельно проверяет restore MESSAGE/конечный UI, отрицательные случаи квалификации и функциональный Expo через QA-адаптер. 20.11 владелец принял совокупный результат с ограничениями без новых ручных повторов; #1045 завершена, допускается #1199. Сборка reactor — #1049.

`PlayoffPilotController`, `PlayoffPilotFixtureService` и `PlayoffPilotData` существуют только в профиле `preview`. Защищённые seed/read/reset пилота используют существующие проверки имени БД/UUID и блокировку control-row; пять турниров 8/9/16 команд формируются настоящим TeamPlayoffService. Метаданные сохраняются отдельным ключом JSON в существующем preview control, без Liquibase. [Контракт](../docs/endpoints/ui-preview.md), [backend baseline](../docs/modular-monolith/phase-1/backend-baseline.md). PlayoffMatchingEngine компилирует только engines; сервис/fixtures и остальные legacy-исходники — bootstrap.

## Изолированный Swarm-стенд — LFPT-1208

`automation/swarm/` поднимает полный стек внутри собственного Docker-in-Docker
Engine (4 GiB / 2 CPU), без Swarm на хосте и без production-данных.
Одна app replica, профиль preview, versioned secrets/configs, digest-образы,
TLS/WS и private overlay `events`, резерв REST-ключа, запрет `/internal/**` на proxy.
Восемь сервисов без RabbitMQ; переносимый render не требует вложенного Engine.
Endpoint/fan-out реализуется отдельно в #1211. [Runbook](../docs/swarm/lab.md).

### Сохранение данных — LFPT-1209

`automation/swarm/rehearse_data.py` / `data_volumes.py`: синтетическая репетиция
Compose → Swarm → Compose с custom pg_dump/restore, external volume map,
контролем UID/GID/прав и одного писателя. Принудительное пересоздание PostgreSQL
подтверждает новый task ID, прежний том и сохранённую запись из Swarm. Независимые
остановки Stack/Compose/restore сохраняют lease при неподтверждённом отсутствии writers.
Карта и backup остаются runtime,
production не подключается. `lab.py render --volume-map` выводит явные existing
имена без автоматического deploy. v1.88 квалифицирует helper индексной функции
телефона для ограниченного search_path pg_restore, сохраняя AR/+7-семантику.
[Runbook](../docs/swarm/data-recovery.md). Фактические production volumes,
расшифровка offsite и ресурсный допуск остаются условиями #1217/#1218.


## Клубные аккаунты

`ClubAccountService` / `AdminClubAccountController`: несколько назначенных площадок для создания мероприятий, управление существующими событиями по ownerId. Схема v1.79, контракт — [docs/endpoints/club-accounts.md](../docs/endpoints/club-accounts.md).

Круговой парный формат: `RoundRobinRules` — правила очков/сетов и итоговых мест; `RoundRobinStandings` — совместимый helper без production-callers после #1404; общая подготовка таблицы query/write принадлежит application `RoundRobinStandingsCalculation`, формулы личных встреч/разделённых мест — engines; `RoundRobinAdditionalMatches` — дополнительные встречи, `RoundRobinActionsController` — защищённые действия. См. `docs/endpoints/americano.md`, LFPT-1243/1244.

Календарь админки: `GET /api/admin/events/calendar` — `AdminCalendarController` / `AdminCalendarService`, права на события и фильтры, локальные дата/время с зоной, все события месяца. [Контракт](../docs/endpoints/admin-event-calendar.md).

Меню Telegram: PlayerEvents.Entry.cancellationDeadlinePassed объясняет закрытую отмену, не меняя доступные действия. PlayerTelegramOrganizerContact строит личную ссылку из профиля настроенного организатора; /contact и совместимый /help показывают кнопку без отправки сообщений организатору. [Уточнение](../specs/features/LFPT-1819-telegram-cancellation-contact.md).

Telegram для игроков: PlayerTelegramController, TelegramParticipationCoordinator и пакет telegram/. PlayerTelegramMenu использует PlayerEventsService для своих мероприятий и подтверждаемого личного выхода; /events показывает список, /summary сохраняет организаторский сценарий. Контракт и включение: [player-telegram](../docs/endpoints/player-telegram.md). Флаг telegram.players.enabled до согласованного выпуска выключен.

Предпочтение связи игрока: `player_contact_preferences`, схема v1.87. `PUT /api/players/me/telegram/preference` меняет только текущий профиль; WhatsApp отключает Telegram и старые ссылки, автоматической WA-отправки нет. Сводка содержит предпочтение и ручные контакты. Язык текущего сайта сохраняется для сообщений при создании ссылки подключения.

Telegram UI: `fragments/player-telegram` / `player-telegram.js` / `player-telegram.css`. Фрагмент `registration` вызывается после успешной записи в кабинете и карточке события, сохраняет прежний результат/условия и исключает подключённых/WhatsApp. Профиль редактирует предпочтение, админка показывает ручную связь. Тексты ES/RU/EN берут текущую серверную locale. [Проверки и ограничения](../docs/player-telegram-interface.md).

Организации календаря: Owner.organizationName, схема v1.86. AdminOrganizationController / OrganizerOrganizationService — отдельное название аккаунта; GET /api/admin/organizers/organizations, PUT /api/admin/organizers/{id}/organization. Календарь содержит organizer и доступный список organizers, фильтр organizerId. См. docs/endpoints/admin-event-calendar.md.

Telegram-пилот: `telegram.players.pilot-enabled=true` по умолчанию, один `pilot-player-id` и один `pilot-tournament-id`. Пустые ID закрывают доступ. Ограничение применяется к подключению, запросам/ответам, отправке и сводке; остальные аккаунты сохраняют старые уведомления.

Публичный календарь legacy `/torneos`: `public-event-calendar.mjs`, безопасные общие ссылки и чистые вычисления `public-event-calendar-state.mjs`, возврат `public-calendar-return.mjs`. Карточки остаются на главной; public-calendar-entry.mjs добавляет ссылку-иконку и переносит совместимые условия. /torneos — только календарь с быстрыми группами форматов и компактными фильтрами. Проверки: `node --test tests/public-event-calendar.test.mjs tests/admin-event-calendar.test.mjs`. Мобильная сетка — только даты/счётчики, личные статусы только в памяти текущей сессии. См. [контракт](../docs/endpoints/public-calendar.md).

Ручное объединение профилей по ID: `GuestProfileClaimService.manualReview/manualMerge`, readiness и contactChoice; [контракт](../docs/guest-profile-merge.md). Телефонная заявка проверяется независимо; миграция v1.90, аудит contact_resolution.

Ручной источник также может быть зарегистрированным аккаунтом. `ProfileMergePreparation`
и `identity.JdbcProfileMergePreparation` проверяют связанные строки, revision и перенос
служебных данных; v1.99 сохраняет снимок аудита и цепочки ID. Классический рейтинг
пересчитывается общим `RankingStatistics.replay`. `GuestSessionFilter` проверяет
доступность всех PlayerPrincipal; объединённый ID исключён из парольного и Google-входа.

Экран ручного объединения: явная готовность, contactChoice и отключённая кнопка с причиной; `GuestProfileMergeBrowserTest` проверяет настоящий UI на отдельной базе и входит в browser job.

Индивидуальные пульты и публичные страницы используют общий `individual-ranking.js`/CSS и фрагмент: итог рядом с именем, раскрытие статистики и прежних действий на телефоне; публично — весь состав, три столбца без уровня, расшифровка только для просмотра и серверная первичная выдача; серверный контракт сохраняется. [Спецификация](../specs/done/LFPT-1401-compact-individual-ranking.md).

Контакт организатора мероприятия: `OrganizerContacts` — единая чистая проверка libphonenumber, разбор WhatsApp URL и legacy без записи при чтении. Поля `Tournament.organizerName/organizerPhone/organizerCountry/organizerContactOriginal`, миграция v1.92. `TournamentMapper` отдаёт безопасное представление `organizerContact`, сервис проверяет создание/редактирование, `@ValidOrganizerContact` привязывает ошибку к полю формы. `OrganizerContactController` — служебный предпросмотр, `OrganizerContactFormAdvice` — страны для создания/редактирования/копирования. Контракт: [контакт организатора](../docs/endpoints/organizer-contact.md).

Форма контакта организатора: `static/js/organizer-contact.js` и `static/css/organizer-contact.css`; три поля, серверный предпросмотр с CSRF, защита от устаревшего ответа, inline-ошибки. `templates/tournament-details.html` и `admin/tournaments/details.html` используют безопасный `organizerContact`. Браузерная проверка: `OrganizerContactBrowserTest`, `tests/browser/organizer-contact.browser.mjs` (флаг `organizer.browser.qa=true`, отдельная БД, мок уведомлений).

### Помощь у действий парного турнира

`templates/fragments/action-help.html`, `static/js/action-help.js`, `static/css/action-help.css`: короткие RU/ES/EN пояснения у существующих действий, без API/отправки форм. Team Playoff показывает помощь у заголовков этапов и важных действий, внутри диалогов кортов/команд; карточки матчей и их динамическое исправление не содержат вопросов. [Контракт и проверка](../docs/organizer-action-help.md).

### Короткая помощь индивидуальных турниров

LFPT-1487: общий action-help используется на этапах King of Court и индивидуального Americano, с отдельными локализованными текстами. Подсказки не меняют серверный допуск, права, оплату или алгоритмы. Спецификация — specs/features/LFPT-1487-individual-action-help.md; сопровождение — docs/organizer-action-help.md.

### Помощь истории проведения

`fragments/conduct-history.html` и `admin/tournaments/conduct-history.html` используют девять тем общего action-help; узкая вёрстка — `conduct-history-help.css`. Серверные восстановление, права и снимки не меняются. `ConductHistoryActionHelpTest` проверяет HTML/доступ, `ConductHistoryHelpBrowserTest` — четыре роли, три языка, 1440/390/320, черновики и отсутствие записи от помощи на отдельной PostgreSQL; включён в browser-marketing. [Сопровождение и запуск](../docs/organizer-action-help.md).

Ожидание Team Playoff: TeamWaiting (engines), TeamQualificationScheduling и защищённый court-board; ready_at, замороженный плановый старт, первый старт/окончание. Реестры v1.100 переживают историю; общие DTO не сериализуют метрики. [Контракт](../specs/done/LFPT-1541-team-waiting-timeline.md).

Чтение Team Playoff и квалификации: `TeamPlayoffReads` в application, `JpaTeamPlayoffReads` и `TeamPlayoffReadMapper` в persistence, `TeamPlayoffReadService`, MVC и табло в bootstrap. [Карта хранения](../docs/modular-monolith/phase-6/americano-storage.md#чтение-парного-плей-офф)

Запись состава, кортов, сетки и результатов Team Playoff: `TeamPlayoffWrites` и `TeamPlayoffState` в application, `JpaTeamPlayoffWrites` и `TeamPlayoffWriteMapper` в persistence. Команды проведения и контроллеры используют прикладные контракты. [Карта записи](../docs/modular-monolith/phase-6/americano-storage.md#запись-парного-плей-офф)
Команды проведения Americano: `AmericanoRoundCommands`, `RoundRobinMatchCommands` и `TeamPlayoffMatchCommands` принадлежат application. Bootstrap владеет авторизацией, моделями HTTP, координацией этапов, историей и отправкой общего STOMP после фиксации. [Карта команд #1929](../specs/done/LFPT-1929-americano-conduct-commands.md)

Источники соперника Team Playoff: `TeamPlayoffOpponentSources` читает типизированный снимок через `TeamPlayoffReads.opponentFacts`, `JpaTeamPlayoffReads` сохраняет порядок матчей и квалификации, `PlayoffOpponentMapper` преобразует снимок для public/admin-чтения, которое обслуживает `PlayoffOpponentController`. DTO содержит состояния и ID-переходы для подписей/соединений. Чтение не назначает участников. [Контракт](../specs/features/LFPT-1717-playoff-opponent-sources.md).

`playoff-opponents.js` / `playoff-opponents.css` и fragment `playoff-opponents` показывают read-only источники соперника Team Playoff, включая резервный мобильный список над публичной сеткой. Компактная схема скрывает этот дублирующий список и показывает источники внутри карточек выбранного этапа. Используют score-preserving `teamPlayoffEarly.refreshBracket`, событие `playoff-bracket-updated`, focus/online и polling 20s; не назначают пары и не отправляют формы.

Сетка Team Playoff: TeamPlayoffOpponentSources и PlayoffBracketProjection дополняют прежний снимок всеми матчами, переходами до финала и прямыми проходами. Однозначный исторический переход проверяется по ID победителя и слоту соседнего этапа без записи; контракты — docs/endpoints/americano.md.

Отображение графа Team Playoff — общий `playoff-bracket.js` / CSS, подключённые фрагментом `playoff-opponents`. В пульте это обзор со ссылками на прежние формы. Оба интерфейса предлагают общую схему и плотный список по этапам; sessionStorage сохраняет явный выбор вида и этапа отдельно по турниру и интерфейсу. Без явного выбора до 768 px открываются этапы. Компактная карточка размещает счёт рядом с парой и прямой проход под ней; стрелки заменяют повторные текстовые ссылки. Неизвестные/предварительные источники сохраняют пояснения. Полный экспорт всегда содержит общую схему. PlayoffOpponentBrowserTest проверяет 12/16 пар, оба вида, состояния и интерфейсы.

## Асадо

`AsadoService` и `AsadoStore` находятся в padel-application/community, `JdbcAsadoStore` — padel-persistence/community.
`AsadoController` обслуживает GET/PUT `/api/players/me/asado` и POST `/api/players/me/asado/cancel`;
`AsadoAdminController` — GET `/api/admin/community/asado` и PUT `/api/admin/community/asado/{playerId}/payment`.
`AsadoConfiguration` связывает порт и настройки. Схема v1.102: отдельная заявка и снимки истории, без турнирной записи. [Контракт](../docs/endpoints/asado.md).

### LFPT-1750 — интерфейс асадо

- Участник: `/community/asado`; организатор: `/admin/community/asado`, проверка управления событием.
- `AsadoPageController` + `templates/community/asado.html` + `static/js/community-asado.js` и `static/css/community-asado.css`.
- `PlayerDashboardController` передаёт признак существующей заявки в шаблон кабинета без дополнительного HTTP-запроса.
- Безопасный возврат после входа/регистрации: `AccountDestination.asadoPage`.
- Спецификация: `specs/features/LFPT-1750-asado-web.md`; HTTP и настройки: `docs/endpoints/asado.md`.

## Награды сообщества

AwardService/AwardStore в application/community; JdbcAwardStore и v1.103 в persistence. Bootstrap AwardController, AwardAdminController, AwardConfiguration. [Контракт](../docs/community-awards.md).

Чеки после старта: ReceiptWindow использует прикладной EventTiming (минуты/текст, значение по умолчанию 4 часа) и добавляет 2 часа. ReceiptRegistrations разделяет проверку срока новой загрузки и прежние проверки ручного принятия. PlayerTelegramMenu дополняет будущие записи недавними из истории, разрешёнными для чека; действия участия после старта закрыты. [Объём](../specs/features/LFPT-1825-receipt-after-event.md).

Полный CI исторического кандидата: .github/bin/candidate_layout.py выбирает структуру
по полной истории Git и проверяет точный SHA и обязательные файлы. Доверенный
селектор берётся из управляющего workflow SHA, кандидат checkout отдельно.
verify-candidate.yml передаёт пакет/суммы из единственного полного режима.
[Правила](../docs/weekly-releases.md#историческая-структура-кандидата).

Телевизионный снимок Team Playoff: `TelevisionController` и `TelevisionViewController` в `padel-web` обслуживают GET `/api/public/events/{eventId}/television` и GET `/tournaments/team-playoff/{eventId}/tv` через порт `Television`. Модели снимка и сетки, маппинг категории и пола и шаблон `tournaments/team-playoff/tv.html` находятся в `padel-web`. Bootstrap реализует порт в `TelevisionService`, где проверяет доступ через `PublicLiveReadAccess` и собирает данные `PublicLive` и `TeamPlayoffOpponentSources` в одной read-only транзакции REPEATABLE_READ. [Контракт](../docs/endpoints/americano.md).

Телевизионный UI Team Playoff — `tournaments/team-playoff/tv.html`, `television.js` / CSS. Кнопки на `tournament-details` и публичных результатах; общие `playoff-opponents :: labels` и PlayoffBracket, отдельные настройки вида TV. Поллинг 10 секунд, каждый раздел целиком без страниц и прокрутки, клавиатура/пульт, последнее состояние при потере сети. [Инструкция и границы](../docs/television-mode.md). Приёмка `TelevisionBrowserTest` входит в существующую browser-playoff.

TV для старого браузера: `frontend/television/entry.js` и `compat.js` включают исходные PlayoffBracket/television, core-js и дополнения DOM. `frontend/scripts/build-television.mjs` после обычного Vite build формирует ES5 `static/js/television-tv.js` в generated-resources/frontend; Acorn и size-limit проверяют синтаксис и размер. Шаблон TV подключает только эту сборку; данные через XMLHttpRequest, светлая CSS без переменных с flex-раскладкой при отсутствии Grid. Обычные страницы сохраняют исходный компонент. [Сборка и реальный случай TV](../docs/television-mode.md).

Ранняя цена сайта: cancha-early-price.js дополняет прежний cancha-site-booking
серверным сроком/обычной ценой и таймером общего количества часов. Время из Date
ответа (резерв — серверный рендер), зона события; после срока только GET и повторная
проверка выбора. Приёмка расширяет tests/browser/cancha-site-booking.mjs в
AllLevelsBrowserTest. [Правила](../docs/early-booking.md#ранняя-цена-на-странице-мероприятия).

Условия ранней цены в Telegram: PlayerTelegramTariffs форматирует существующий Price
в зоне события для карточки и просмотра тарифа. PlayerTelegramEarlyPriceProperties
задаёт отдельный выключенный по умолчанию личный допуск. Оба класса — bootstrap.
После срока новый расчёт не содержит акции; сохранённая цена не меняется.
[Правила](../docs/early-booking.md#условия-ранней-цены-в-telegram).

Условия ранней цены в карточке Telegram и просмотре тарифа выделяются `bold` через
entities: 🔥 перед названием, ⏳ перед включительным сроком, между ними пустая строка.
Текст не разбирается как HTML/Markdown; действуют прежний личный допуск и сроки.
[Оформление и проверки](../specs/features/LFPT-2014-telegram-early-emphasis.md).

После новой записи Cancha Abierta в основу отдельный личный допуск позволяет показать
реквизиты настроенного организатора, фиксированную цену ARS и согласованную сумму USDT.
Остальные цены не конвертируются, резерв и повторная оплата не запрашиваются.
Доступная кнопка чека использует прежние права и версию записи. Автоматика выключена.
[Правила и приёмка](../specs/features/LFPT-2016-telegram-payment-instructions.md).

Оплата из собственных мероприятий: PlayerTelegramEventPayments читает текущий
CanchaBookingStore.Cycle, владельца через TournamentCardStore, активные Payments
и метаданные ReceiptStorage. Форматирование реквизитов общее с отправкой после
записи; PlayerTelegramEventPaymentProperties независимо ограничивает новый раздел.
Callback `m:p` проходит прежние проверки сессии, игрока, версии и времени меню.
[Контракт и тесты](../specs/features/LFPT-2018-telegram-my-event-payment.md).

Административные шаблоны `templates/admin/**` и связанные фрагменты, стили и скрипты панели поставляются библиотекой padel-web. [Карта переезда](../docs/modular-monolith/admin-migration.md).
