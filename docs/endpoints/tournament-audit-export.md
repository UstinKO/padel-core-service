# Выгрузка данных турниров

`GET /admin/export/tournament-audit` скачивает `1padel-tournament-audit.json`. Доступ требуется на уровне `ROLE_SUPER_ADMIN`. Сервер запрещает кэширование ответа.

Файл формата `schemaVersion: 1` содержит внутренние ID, результаты, статусы, регистрации, признаки дублей и версии матчей. Поля сравниваются с явным списком разрешённых данных. Имена, контакты, учётные данные, платежи и произвольный текст исключены из ответа.

`TournamentAuditExportController` в `padel-web` получает готовый JSON через порт `TournamentAuditExport` в `padel-application`. Адаптер `JdbcTournamentAuditExport` в `padel-persistence` выполняет один SQL-запрос в транзакции только для чтения с ограничением в 30 секунд. PostgreSQL присваивает полю `capturedAt` время транзакции. [SQL выгрузки](../../padel-persistence/src/main/resources/sql/tournament-audit-export.sql)
