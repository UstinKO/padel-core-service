# Имена игроков латиницей

Общее правило PlayerNamePolicy и чистая проверка PlayerNameRules принадлежат
padel-application/identity. ConfiguredPlayerNamePolicy в bootstrap локализует
ошибки; JpaPlayerProfiles проверяет создание/изменение до записи. PlayerService
проверяет гостей и административное переименование. Неизменённые старые имена
не препятствуют входу, записи и сохранению других полей.

## Контракт

| Метод | URL | Доступ / результат |
|---|---|---|
| GET | /api/public/player-name-policy | Публичный no-store; latinNamesEnabled, без данных игроков |
| GET | /players/oauth2/name | Только временный OAuth-principal; форма из LFPT-2094 |
| POST | /players/oauth2/name | Тот же principal и CSRF; nombre/apellido, штатное завершение входа |
| GET | /api/oauth2/name | Только временный principal; собственные nombre/apellido, no-store |
| POST | /api/oauth2/name | JSON nombre/apellido; CSRF и прежний redirect после завершения OAuth |

Новый OAuth-профиль с неподдерживаемым именем до подтверждения существует только
во временном principal ROLE_OAUTH2_NAME_PENDING на 15 минут. Он не имеет профиля
в БД, роли PLAYER, JWT или remember-me и не может использовать обычные личные API.
Разрешены подтверждение, ресурсы формы, выход и повторная авторизация Google.
После подтверждения используются прежние создание аккаунта и success handler:
назначение турнира, destination, возврат в приложение и remember-me сохраняются.
Существующий Google-профиль не получает новое имя из внешнего провайдера.

## Правило и включение

Разрешены латинские буквы Unicode, NFC, прикреплённые диакритические знаки, пробел,
дефис, обычный/типографский апостроф, точка. Регистр, испанская диакритика и прежние
проверки обязательности/длины сохраняются. Кириллица, смешанный алфавит, цифры,
emoji и другие письменности отклоняются как новое имя.

app.players.latin-names.enabled / PLAYER_LATIN_NAMES_ENABLED по умолчанию false.
Включение требует поставки форм LFPT-2094 и совместной приёмки. Код не выполняет
переименование существующих профилей; это отдельный LFPT-2095.

API-ошибка: 422 application/problem+json, code=VALIDATION_ERROR; fieldErrors
с field=nombre/apellido, code=NAME_LATIN и сообщением ES/RU/EN. Старые контроллеры
со строковыми ответами получают локализованный текст. Веб-регистрация сохраняет
полевую ошибку и непарольный ввод. Неподдерживаемое имя не удаляется молча.

Проверки: PlayerNameRulesTest, ConfiguredPlayerNamePolicyTest и
PlayerLatinNamesIntegrationTest. Браузерная приёмка форм — в зависимой UI-задаче.

UI: подсказки и переход Google реализуются в LFPT-2094; клиент читает флаг политики,
сохраняет неизменённые старые имена и не выполняет автоматическую транслитерацию.
