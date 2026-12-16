# LFPT-2035. HTTP ручной регистрации тестового состава

`padel-web` обслуживает четыре `POST`-маршрута под `/test/tournaments/{tournamentId}`. Это `register-guest-pair`, `register-guest-player`, `register-pair` и `register-pair-with-players`. Ручная регистрация использует типизированный порт `ManualTournamentRegistration` из [LFPT-1623](LFPT-1623-test-tournament-storage.md).

`SecurityConfig` в bootstrap проверяет роль `SUPER_ADMIN` и CSRF. Реализация `TestRegistrationFeedback` предоставляет сообщения ES/RU/EN и идентификатор запроса при технической ошибке. Модель статистики в `padel-web` используется также старым серверным контроллером.

## Приёмка

- Сохранить HTTP-статусы, JSON, существующие сообщения и заголовок `Idempotency-Key` на гостевых маршрутах.
- Подтвердить повтор гостевой записи по ключу, откат неудачной записи и наличие `requestId` в локализованной технической ошибке через `RegistrationCancellationIntegrationTest` на PostgreSQL 15.
- Проверить владельцев контроллера и модели статистики в исполняемом JAR. Сохранить запрет прямых ссылок на базу из веб-адаптера.

[Задача #2035](https://github.com/UstinKO/padel-core-service/issues/2035)
