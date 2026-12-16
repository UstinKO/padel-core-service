# API: Сброс пароля — `/recuperar-password`

`PasswordResetController` в `padel-web` обслуживает прежнюю форму и ссылки из писем. Адаптер bootstrap связывает его с `PasswordResetService` и проверкой локального адреса возврата.

---

## Флоу

```
Пользователь: POST /recuperar-password/solicitar (email)
               → письмо с токеном
Пользователь: GET /recuperar-password?token=...
               → редирект на /?token=...
               → JS показывает модалку смены пароля
Пользователь: POST /recuperar-password/confirmar (token + новый пароль)
               → пароль обновлён
```

---

## POST `/recuperar-password/solicitar`

**Аутентификация:** Не требуется.  
**Content-Type:** `application/json`

### Алгоритм

1. Получает email из тела запроса.
2. Вызывает `PasswordResetService.requestPasswordReset(email)`.
3. Для подходящего профиля отзывает предыдущие токены, создаёт токен со сроком действия 24 часа и отправляет письмо. Ссылка строится из `app.base-url`.
4. Возвращает одинаковый успешный ответ для известного и неизвестного адреса.

### Контракт

**Request body** `application/json`:
```json
{
  "email": "juan@example.com"
}
```

**Response 200 OK**:
```json
{
  "success": true,
  "message": "Si el email existe, recibirás instrucciones para recuperar tu contraseña"
}
```

**Response 200 OK** (неожиданная внутренняя ошибка):
```json
{
  "success": false,
  "message": "Error al procesar la solicitud"
}
```

POST `/recuperar-password/**` входят в группу `REGISTER` фильтра `RateLimitFilter` и подчиняются действующим правилам CSRF. Невалидное JSON-тело получает HTTP 400.

---

## GET `/recuperar-password?token=...`

**Аутентификация:** Не требуется.

### Алгоритм

1. Принимает `token` из query param.
2. Валидирует токен через `PasswordResetService.validateToken(token)`.
3. Если токен валиден, отвечает HTTP 302 на `/?token={token}` и передаёт допустимый локальный `destination`. Главная страница читает параметр и открывает форму. Токен расходуется при подтверждении.
4. Для неизвестного, просроченного или уже использованного токена отвечает HTTP 302 на `/login?error=reset_expired`. Если параметр `token` отсутствует, общий обработчик перенаправляет на `/`.

---

## POST `/recuperar-password/confirmar`

**Аутентификация:** Не требуется.  
**Content-Type:** `application/json`

### Алгоритм

1. Принимает токен, новый пароль и его подтверждение. Минимальная длина пароля — 6 символов.
2. Сервис сверяет пароли, блокирует строку токена и проверяет срок, статус токена и доступность профиля.
3. Сервис хеширует пароль и сохраняет его вместе с отметкой об использовании токена в одной транзакции.

### Контракт

**Request body** `application/json`:
```json
{
  "token":          "uuid-токен-из-ссылки",
  "newPassword":    "новыйПароль",
  "confirmPassword": "подтверждение"
}
```

**Response 200 OK**:
```json
{
  "success": true,
  "message": "Contraseña actualizada correctamente"
}
```

**Response 200 OK** (ошибка):
```json
{
  "success": false,
  "message": "Error al actualizar la contraseña. El enlace puede haber expirado"
}
```

## Типизированный API UI v2

`/api/password-reset/request`, `/api/password-reset/validate` и `/api/password-reset/confirm` обслуживает `AccountController` в bootstrap. Он использует тот же сервис восстановления. [Контракт React](account.md)
