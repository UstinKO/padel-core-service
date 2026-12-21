# API: Cookie Consent — `/api/cookies`

`CookieController` в `padel-web` сохраняет выбор в cookie браузера.

Маршруты доступны без авторизации и проверяют CSRF для запросов браузера.
Cookie согласия действуют 365 дней с `Path=/` и `SameSite=Lax`. Браузерный
код читает их без `HttpOnly`. Атрибут `Secure` определяется по `request.isSecure()`.

---

## POST `/api/cookies/accept`

**Аутентификация:** Не требуется.

Пользователь принял все cookie.

### Алгоритм

Устанавливает cookie `cookieConsent=accepted` со сроком 1 год.

**Response 200 OK**: пустое тело

---

## POST `/api/cookies/reject`

**Аутентификация:** Не требуется.

Пользователь отклонил все cookie.

### Алгоритм

Устанавливает `cookieConsent=rejected` (1 год). Сервер отзывает согласие на
маркетинговую атрибуцию и возвращает заголовки истечения связанных cookie.

**Response 200 OK**: пустое тело

---

## POST `/api/cookies/customize`

**Аутентификация:** Не требуется.

### Контракт

**Query params** (form params):
| Param | Тип | По умолчанию | Описание |
|-------|-----|---------|----------|
| `analytics` | boolean | false | Согласие на аналитику |
| `marketing` | boolean | false | Согласие на маркетинг |

### Алгоритм

Устанавливает три cookie:
- `cookieConsent=customized` (1 год)
- `analyticsConsent=true/false` (1 год)
- `marketingConsent=true/false` (1 год)

При `marketing=false` сервер выполняет тот же отзыв маркетинговой атрибуции,
что и при отклонении согласия.

**Response 200 OK**: пустое тело

## Клиент React UI v2

CookieConsent использует эти же POST-endpoint с CSRF. Успешный ответ — пустой HTTP 200, клиент не ожидает JSON-тело. Источник выбора — серверные cookieConsent/analyticsConsent/marketingConsent; invalid/unknown означает отказ от optional consent до сохранения. Принятие, отклонение и настройка вызывают обновление существующих analytics hooks и событие marketing-consent-changed; revoke остаётся серверным. React-preview внешние SDK сам не загружает.
