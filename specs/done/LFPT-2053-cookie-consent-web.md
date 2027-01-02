# LFPT-2053 — HTTP согласия на cookie в padel-web

`CookieController` обслуживает `POST /api/cookies/accept`, `/reject` и `/customize` в `padel-web`.
Контроллер устанавливает cookie согласия и возвращает HTTP 200 с пустым телом.
Bootstrap реализует веб-порт `MarketingConsentRevocation` действующим `MarketingContextService`.

## Приёмка

- Запросы браузера проходят проверку CSRF.
- Cookie согласия получают прежние имена и значения, срок 365 дней, `Path=/`, `SameSite=Lax` и `Secure` для безопасного запроса.
- Отказ и сохранение `marketing=false` отзывают атрибуцию и завершают срок связанных cookie.
- Boot JAR содержит контроллер и порт в `padel-web`.

[Задача #2053](https://github.com/UstinKO/padel-core-service/issues/2053)
