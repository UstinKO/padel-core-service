# LFPT-2052 — API чтения King of Court в padel-web

`KingOfCourtApiController` и модели ответа принадлежат `padel-web`. Контроллер обслуживает состояние, рейтинг, историю игрока, диагностику, `ping` и совместимый `/rollback`. JWT, роли и защита CSRF применяются по действующим правилам. Фасад bootstrap передаёт контроллеру данные через `KingOfCourtRead`.

Снимок состояния и `conductVersion` читаются в одной транзакции `REPEATABLE_READ`. Административные страницы, табло и STOMP продолжают использовать те же модели. Устаревший `/rollback` отвечает `409` и требует обновления страницы. Команды проведения работают через `KingOfCourtCommandController`.

## Приёмка

- Сверить публичные ответы состояния, рейтинга, истории игрока и `ping`.
- Проверить права на диагностический маршрут и его JSON, отказ устаревшего `/rollback` и сохранение результатов.
- Проверить состав Boot JAR, компиляцию reactor и сценарии проведения на PostgreSQL 15.

[Задача #2052](https://github.com/UstinKO/padel-core-service/issues/2052) · [Контракт HTTP и STOMP](../../docs/endpoints/king-of-court.md)
