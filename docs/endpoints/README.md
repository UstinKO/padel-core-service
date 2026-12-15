# Документация API — padel-core-service

Здесь описаны публичные и административные HTTP-контракты. Выделенные API и MVC-адаптеры находятся в `padel-web`, совместимые и служебные входы перечислены в карте bootstrap. Генерируемые Java DTO клубного API принадлежат `padel-api-contract`. [Архитектура модулей](../modular-monolith/target-architecture.md), [карта владельцев маршрутов](../modular-monolith/bootstrap-ownership.md)

---

## Файлы документации

| Файл | Описание |
|------|----------|
| [auth.md](auth.md) | JWT-аутентификация: login, token refresh, /me |
| [public-schedule.md](public-schedule.md) | Публичное (анонимное) расписание и детали турнира для мобильного приложения |
| [players-registration.md](players-registration.md) | Регистрация игроков: web-форма и JSON API |
| [player-actions.md](player-actions.md) | Действия игрока: дашборд, регистрация/отмена на турнир |
| [player-contact.md](player-contact.md) | Контактные данные игрока (телефон/Telegram) |
| [tournaments.md](tournaments.md) | CRUD турниров |
| [cancha-booking.md](cancha-booking.md) | Черновик тарифов Cancha Abierta, серверный расчёт и копирование |
| [double-registration.md](double-registration.md) | Парная регистрация с приглашением партнёра |
| [king-of-court.md](king-of-court.md) | Турнир "King of Court" — управление в реальном времени + WebSocket |
| [americano.md](americano.md) | Americano и Team Americano — раунды, матчи, рейтинг |
| [clubs.md](clubs.md) | CRUD клубов |
| [owners.md](owners.md) | Данные организаторов/владельцев |
| [payments.md](payments.md) | Управление платежами через форму (admin) |
| [admin-metrics.md](admin-metrics.md) | Метрики email-рассылок |
| [admin-player-audit.md](admin-player-audit.md) | Аудит потенциальных дублей игроков (read-only, LFPT-0677) |
| [tournament-audit-export.md](tournament-audit-export.md) | Выгрузка турниров для сверки (LFPT-0884) |
| [cookies.md](cookies.md) | Cookie consent (GDPR) |
| [password-reset.md](password-reset.md) | Сброс пароля по email |
| [view-controllers.md](view-controllers.md) | Исторический аудит Thymeleaf и план выборочного переноса в SPA |

---

## Сводка критичных замечаний исходного аудита

### Безопасность

Сверено с кодом `master` 2026-10-16: все пункты исходного аудита закрыты.

| # | Файл | Проблема (исходный аудит) | Статус |
|---|------|----------|--------|
| 1 | king-of-court.md | Все write-эндпоинты KoC без `@PreAuthorize` | закрыто: `@PreAuthorize` + `assertCanManageKing` |
| 2 | americano.md | `hasRole('ADMIN')` не работает; большинство write без авторизации | закрыто: `@PreAuthorize` для ролей управления на всех write |
| 3 | owners.md | `ORGANIZER` может обновить любого `Owner` и сменить роль на `SUPER_ADMIN` | закрыто: только свой профиль, роль не меняется |
| 4 | clubs.md | `createdBy = 1L`; любой `OWNER` может удалить/изменить чужой клуб | закрыто: `createdBy` — текущий владелец, изменение/удаление — только `SUPER_ADMIN` |
| 5 | auth.md | `GET /api/auth/me` возвращает entity с хешем пароля | закрыто: ответ — DTO через маппер |
| 6 | players-registration.md | `GET /players/api` — публичный список email/телефонов | закрыто: `SUPER_ADMIN`/`ORGANIZER` |
| 7 | admin-metrics.md | Email-метрики без авторизации | закрыто: `SUPER_ADMIN`/`ORGANIZER` |
| 8 | cookies.md | `Secure=false` на всех cookie-эндпоинтах | закрыто: `Secure` по `request.isSecure()` |

Остаются некритичные замечания (помечены «актуально на 2026-10-16» в файлах): нет отзыва refresh-токенов (auth.md), одноразовые токены в URL (double-registration.md, password-reset.md), `success: false` при внутренней ошибке сброса пароля (password-reset.md), нет валидации ссылки YouTube (king-of-court.md), `httpOnly(false)` у consent-cookie — намеренно (cookies.md).

### Баги и технический долг

Сверено с кодом `master` 2026-10-16: все баги исходного аудита исправлены (вход `Owner` через `/api/auth/login` — #124; `SecurityException` → 403 — #125; дубли эндпоинтов контакта удалены; форма оплат — список объектов вместо параллельных массивов; `GET preview-rounds` с телом и REST-`initialize` Americano удалены; `/confirm` парной регистрации обрабатывает ошибки), как и техдолг (заглушки дашборда, `Thread.sleep` в HTTP-потоке, IP за Nginx, refresh-токен в query, base URL сброса пароля из request).

Остаются пометки `[MINOR]` / `[STYLE]` в отдельных файлах — они не сверялись построчно: перед тем как опираться на такую пометку, проверь код.

## Аккаунт UI v2

[Регистрация, профиль, сессия и восстановление пароля](account.md).

- [Telegram для игроков](player-telegram.md): подключение профиля, участие и сводка.
- [Чеки мероприятий](payment-receipts.md): приём ботом, защищённый файл и ручная проверка оплаты.

- [Запись на асадо и закрытый реестр](asado.md).
