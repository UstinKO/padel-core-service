# LFPT-2025 — публичное расписание и календарный экспорт в padel-web

`PublicTournamentController` обслуживает список и карточку `/api/public/tournaments` через порт `TournamentSchedule`. `TournamentScheduleService` связывает действующие операции `TournamentService` с существующими мапперами. Метрика `public.schedule.list.time` измеряет чтение и маппинг списка с прежними тегами.

`TournamentCalendarController` обслуживает календарные ссылки и ICS через порт `TournamentCalendar`. Действующий `TournamentCalendarService` формирует локализованный снимок из активного турнира. `CalendarEventWriter` в веб-модуле кодирует Google TEMPLATE и iCalendar.

## Приёмка

- Список исключает турниры только по ссылке. Карточка и календарный экспорт позволяют открыть такие турниры по прямому ID. Недоступные записи, некорректные ID и сбои чтения сохраняют действующие ответы.
- Список отдаёт прежний публичный DTO. Карточка добавляет публичные имена участников согласно настройкам события.
- Google и iCalendar используют дату, часовой пояс, длительность и язык одного снимка. Для ICS сохраняются UID, UTF-8, MIME-тип и варианты `inline` и `attachment`.
- В исполняемом JAR оба маршрута, модели и сериализатор находятся в `padel-web`.

[Мобильное расписание](../../docs/endpoints/public-schedule.md), [календарный экспорт](../../docs/endpoints/event-calendar.md), [задача #2025](https://github.com/UstinKO/padel-core-service/issues/2025).
