# API административных метрик почты

`AdminMetricsController` в `padel-web` обслуживает диагностику рассылок. Оба GET требуют входа и роли `SUPER_ADMIN` или `ORGANIZER`. Bootstrap предоставляет снимок текущих показателей и публикует метрики Micrometer.

## GET `/api/admin/email-stats`

Возвращает сводку действующих показателей. Остаток квоты ограничен снизу нулём. Запрос регистрирует таймер `admin.email.stats.time`, счётчик `admin.email.stats.access` и счётчик `admin.email.stats.access.by.result` с тегом `result=ResponseEntity`.

## GET `/api/admin/email-daily-count`

Возвращает дневной счётчик с проверкой смены даты. После превышения лимита `remainingQuota` отрицателен. Запрос регистрирует таймер `admin.email.daily.count.time`.

## Поля успешного ответа

| Поле | Тип и назначение |
|---|---|
| `dailyCount` | Целое число попыток отправки |
| `dailyLimit` | Дневной лимит отправки |
| `remainingQuota` | Остаток относительно дневного лимита |
| `usagePercentage` | Процент использования лимита. При неположительном лимите равен нулю |
