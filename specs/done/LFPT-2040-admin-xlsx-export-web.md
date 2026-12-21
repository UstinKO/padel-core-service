# LFPT-2040 — общая выгрузка XLSX в padel-web

Продолжение [LFPT-1624](LFPT-1624-admin-xlsx-export-storage.md). `DataExportController` в `padel-web` обслуживает `GET /admin/export` для `SUPER_ADMIN`. Порт `AdminXlsxExport` передаёт дату формирования и выходной поток сервису `AdminXlsxExportService`. Сервис формирует книгу Apache POI и читает листы через `AdminXlsxExportSource` в транзакции только для чтения.

## Приёмка

- Суперадминистратор получает XLSX с прежним MIME-типом и именем файла. Остальные роли и анонимный запрос получают действующие перенаправления без вложения.
- Интеграционный тест на PostgreSQL 15 сверяет порядок листов, имена столбцов, типы ячеек и формат дат.
- Проверка JAR сверяет владельцев HTTP и сервиса, а также отсутствие прямого обращения к БД.

[Задача #2040](https://github.com/UstinKO/padel-core-service/issues/2040) · [Мастер-спецификация](../MASTER.md)
