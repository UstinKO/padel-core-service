# LFPT-2027 — перенос HTTP выгрузки турнирного аудита

`TournamentAuditExportController` в `padel-web` принимает `GET /admin/export/tournament-audit`. Контроллер отдаёт готовый JSON через существующий порт `TournamentAuditExport` модуля `padel-application`. Снимок формирует `JdbcTournamentAuditExport` в `padel-persistence` одним SQL-запросом в транзакции только для чтения.

## Приёмка

- Суперадминистратор получает JSON в UTF-8 со статусом 200, заголовком `Cache-Control: no-store` и именем вложения `1padel-tournament-audit.json`. Для анонимного запроса действует переход на `/login`, для остальных ролей — прежний отказ в доступе.
- Выгрузка сохраняет схему версии 1 и список разрешённых полей, описанный в [постановке LFPT-0884](../done/LFPT-0884-tournament-audit-export.md).
- HTTP-сценарии проверяет `TournamentAuditExportIntegrationTest` на PostgreSQL 15. Исполняемый JAR содержит контроллер в `padel-web`.

[Задача #2027](https://github.com/UstinKO/padel-core-service/issues/2027)
