# LFPT-2046. Перенос HTTP-метрик почты

[Задача #2046](https://github.com/UstinKO/padel-core-service/issues/2046) продолжает выделение веб-модуля. [Границы email](LFPT-1932-email-integrations.md) определяют владельцев доставки, лимитов и инструментирования.

## Граница переноса

- `padel-web` владеет маршрутами `GET /api/admin/email-stats` и `GET /api/admin/email-daily-count`, единым типизированным ответом и проверкой ролей `SUPER_ADMIN` и `ORGANIZER`.
- Bootstrap предоставляет снимок действующих показателей. Связующий адаптер сохраняет таймеры `admin.email.stats.time` и `admin.email.daily.count.time`, счётчик `admin.email.stats.access` и тег `result=ResponseEntity` в сопутствующем счётчике результатов.
- Оба ответа содержат `dailyCount`, `dailyLimit`, `remainingQuota` и `usagePercentage`. Сводка ограничивает остаток снизу нулём. Дневной счётчик использует действующую смену даты и отдаёт арифметическую разницу с лимитом.

## Проверка

Интеграционный тест через HTTP сверяет анонимный отказ, роли, точные поля обоих ответов и регистрацию метрик. Проверка Boot JAR сверяет владельцев контроллера и контракта.
