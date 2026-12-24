# Архитектура многомодульного монолита

`padel-core-service` работает как одно приложение Spring Boot и использует одну PostgreSQL. [Корневой Maven reactor](../../pom.xml) агрегирует семь модулей. `padel-bootstrap` упаковывает один исполняемый Spring Boot JAR с шестью внутренними библиотеками, серверными шаблонами и статикой React и Expo.

## Модули и зависимости

| Модуль | Владелец | Прямые зависимости на модули проекта |
|---|---|---|
| `padel-api-contract` | OpenAPI для выделенных клубных HTTP-контрактов и сгенерированные Java DTO. | — |
| `padel-tournament-engines` | Чистые алгоритмы проведения и вычислительные модели King of Court, Americano, Team Playoff и классической сетки. | — |
| `padel-application` | Прикладные запросы и команды, доменные модели, правила и порты хранения, доставки и других операций. | `padel-tournament-engines` |
| `padel-persistence` | JPA-сущности, JDBC, Spring Data, адаптеры прикладных портов, маппинг хранения и Liquibase. | `padel-application` |
| `padel-web` | Выделенные HTTP/MVC-маршруты, формы, модели представления и STOMP-адаптеры публичного табло. | `padel-application`, `padel-api-contract` |
| `padel-integrations` | SMTP и шаблоны писем, транспорт Telegram и загрузка файлов, выделенные задачи опроса и доставки, клиент и планировщик Meta CAPI. | `padel-application` |
| `padel-bootstrap` | Единственная точка запуска, подключение Spring, безопасность и сессии, broker STOMP, переходные адаптеры, сквозные транзакции и сборка ресурсов. | `padel-api-contract`, `padel-tournament-engines`, `padel-application`, `padel-persistence`, `padel-web`, `padel-integrations` |

```mermaid
flowchart TB
    B[padel-bootstrap]
    C[padel-api-contract]
    E[padel-tournament-engines]
    A[padel-application]
    P[padel-persistence]
    W[padel-web]
    I[padel-integrations]

    B --> C
    B --> E
    B --> A
    B --> P
    B --> W
    B --> I
    W --> C
    W --> A
    P --> A
    I --> A
    A --> E
```

Стрелка показывает прямую Maven-зависимость. При исполнении сценарий вызывает прикладной порт, а Spring передаёт вызов внедрённому адаптеру в том же процессе. `PadelCoreServiceApplication` подключает `PersistenceConfiguration` и `WebConfiguration`. Настройки email, Telegram и CAPI подключаются отдельными конфигурациями bootstrap.

## Владельцы сценариев

- Публичные главная, каталог мероприятий, календарь, карточки клубов и событий, табло и SEO-модели выделенного веб-контура находятся в `padel-web`. Bootstrap связывает публичные данные с существующими HTTP- и STOMP-входами. [Приёмка публичного контура](phase-7/acceptance.md)
- Личный календарь, чтение профиля, обзор событий, серверный кабинет и выделенные HTTP-действия по участию находятся в `padel-web`. Правила записи, отмены и замены находятся в `padel-application`. Bootstrap проверяет текущего игрока, связывает сессию, сохраняет совместимые HTTP-команды и доставку уведомлений после фиксации. [Приёмка личного контура](phase-8/acceptance.md)
- Маршруты `/admin/**` и `/api/admin/**`, формы, модель текущего организатора и административные MVC-контроллеры принадлежат `padel-web`. Bootstrap подключает существующие сервисы, права, транзакции и доставку. Пульты под `/tournaments/**`, страницы зрителей и API Americano также принадлежат `padel-web`. Инициализация расписаний, управление матчами и контракты истории находятся в `padel-application`. [Проведение по форматам](../../specs/features/LFPT-2119-format-conduct.md). [Состав и приёмка админки](../../specs/features/LFPT-2123-admin-mvc.md)
- `WebSocketConfig` в bootstrap поднимает общий STOMP-брокер для `/ws` и `/topic/**`. В `padel-web` находятся правила публичной подписки и формат событий табло. Bootstrap отправляет события после фиксации транзакции.
- `padel-integrations` реализует порты транспортов. Bootstrap определяет контекст вызова и подключает конфигурацию. `padel-persistence` владеет состоянием доставки и опроса Telegram и очередью Meta CAPI. [Email](../../specs/done/LFPT-1932-email-integrations.md), [Telegram](../../specs/done/LFPT-1933-telegram-integrations.md), [CAPI](../../specs/done/LFPT-1934-meta-capi-integrations.md)
- Совместимые, тестовые и служебные входы имеют назначенных владельцев и сохраняют ограничения доступа. Прикладные модули получают типизированные данные из адаптеров. [Карта владельцев bootstrap](bootstrap-ownership.md), [аудит переходных связей](bootstrap-boundary-audit.md)

## Типы, транзакции и PostgreSQL

OpenAPI DTO и HTTP-модели описывают входы и ответы клиентов. Прикладные контракты используют доменные снимки, команды и результаты. JPA-сущности, Spring Data и SQL принадлежат модулю хранения. MapStruct связывает представления на границе их владельцев. Действующие переходные ссылки bootstrap проверяются по [точному реестру](../../.github/bin/persistence-bridges.txt).

Одна операция записи использует общую транзакцию базы, когда этого требует сценарий. Состояние игры, история, дополнительные очки и обязательная запись в журнале или outbox фиксируются согласованно. Внешняя доставка использует отдельный вызов после фиксации или обработку из очереди. В `padel-application` допускается ограниченная Spring-инфраструктура для прикладных сценариев и транзакций. Вычисления engines остаются независимыми от Spring и JPA.

`padel-persistence` владеет единственным главным changelog `db/changelog/changelog-master.yaml`. `padel-bootstrap` поднимает один `DataSource`, persistence context и Liquibase. Стабильные пути changeset и их идентификаторы сохраняют историю миграций. Физическое перемещение PostgreSQL и решения об инфраструктуре имеют отдельный план. [Схема базы](../database-architecture.md), [решение о выделении хранения](adr/0007-persistence-first.md)

## Сборка, выпуск и возврат

`./mvnw clean package -DskipTests` из корня собирает `padel-bootstrap/target/padel-core-service-0.0.1-SNAPSHOT.jar`. Для `./mvnw verify` нужна отдельная PostgreSQL 15. Корневой `target/` содержит результаты сборки фронтенда и файлы проверок. Maven собирает React из `frontend/` в ресурсы `/web/`, опубликованный экспорт Expo под `/app/` включается из `src/main/resources/static/app/`.

Проверки CI контролируют Maven-граф и точный состав Boot JAR, Java 17, владельцев классов и ресурсов и разрешённые переходные ссылки. Docker и релизный пакет используют единственный JAR из bootstrap. Ручной выпуск проверяет хеши, readiness и работоспособность ресурсов конкретной ревизии. Возврат приложения использует предыдущий образ на той же совместимой схеме PostgreSQL. [Регламент CI](../ci-check-policy.md), [запуск и эксплуатация](../architecture.md), [выпуск и восстановление](../ui-v2-release.md)

[История решений и этапов](README.md) сохраняет исходные схемы и критерии приёмки.

[Итоговая техническая приёмка](final-acceptance.md) содержит ревизии сравниваемых JAR, проверенные сценарии и фактическую совместимость схем при обновлении и возврате. [CI проверил ревизию `00069edf786f9ab5e0fb01a522ee4546216bacc8`](https://github.com/UstinKO/padel-core-service/actions/runs/49539992097) с итоговым деревом архитектурных границ из #2003.
