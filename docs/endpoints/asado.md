# Запись на асадо

| Метод | Путь | Доступ |
|---|---|---|
| GET | `/api/players/me/asado` | PLAYER: настройки и только собственная заявка |
| PUT | `/api/players/me/asado` | PLAYER + CSRF: telegram, smallPortions, standardPortions, paymentMethod, version |
| POST | `/api/players/me/asado/cancel` | PLAYER + CSRF: version |
| GET | `/api/admin/community/asado` | Организатор связанного турнира: реестр и итоги |
| PUT | `/api/admin/community/asado/{playerId}/payment` | Организатор + CSRF: amount, version |

`AsadoController`, `AsadoAdminController` и их HTTP-модели находятся в `padel-web`. Общий адаптер сообщества
в bootstrap определяет игрока через `AccountService` и проверяет управление событием через
`TournamentAccessService`. Ответы имеют `Cache-Control: no-store`. Роли дополнены проверкой прав на событие.

GET участника возвращает settings (tournamentId, unitPrice, registrationOpen) и signup (null, если записи нет).
PUT возвращает сохранённую заявку: tournamentId, playerId, name, telegram, telegramUrl, people,
paymentMethod (TRANSFER/ON_SITE), unitPrice, amountPaid, total, outstanding, overpaid, active, version, updatedAt.
Имя читается из профиля. Список организатора: signups[] и totals (people, total, received, outstanding, overpaid).
В people/total входят только активные заявки; received учитывает сохранённые деньги всех заявок,
включая отменённые. Переплата по одной заявке не гасит долг другой.

Входная version=0 создаёт заявку; изменения используют прочитанную версию. Идентичный повтор безопасен.
409 ASADO_VERSION_CONFLICT требует перечитать заявку; 409 ASADO_REGISTRATION_CLOSED — приём закрыт.
422 ASADO_TELEGRAM_REQUIRED/PEOPLE_REQUIRED/PAYMENT_METHOD_REQUIRED/INVALID_PAYMENT — исправить данные.
404 ASADO_SIGNUP_NOT_FOUND — заявки нет. Остальные валидационные ошибки следуют общему ProblemDetail.
Ввод суммы оплаты доступен только организатору, amount — текущая фактически полученная сумма, а не приращение.

## Настройки запуска

- `app.community.asado.tournament-id` — существующая Cancha Abierta, по умолчанию 226.
- `app.community.asado.unit-price` — положительная ставка ARS, по умолчанию 20000.00 — утверждённая 04.12.2026 цена за человека.
- `app.community.asado.registration-open` — false по умолчанию. Приём открывается отдельно при выпуске.

Для выпуска 04.12.2026 профиль `prod` открывает приём на событие №226 по цене 20 000 ARS.
Организатор закрывает приём настройкой `APP_COMMUNITY_ASADO_REGISTRATION_OPEN=false`
с перезапуском приложения; отмена заявок и учёт оплат сохраняются.

Отмена и учёт оплат доступны после закрытия приёма. Существующие заявки сохраняют первоначальную ставку.
Отдельные списки не меняют игровые регистрации, платежи турнира или рейтинг.
## Веб-страницы

- `/community/asado` — форма PLAYER. Анонимный посетитель входит или создаёт аккаунт и возвращается
  к форме; параметр destination ограничен каноническим локальным адресом формы и языком ES/RU/EN.
- `/admin/community/asado` — реестр с проверкой управления связанным событием.
- Личный кабинет показывает ссылку на собственную заявку, если она уже существует;
  наличие заявки определяется на сервере без дополнительного запроса из браузера.

Форма предварительно заполняет Telegram из профиля, но не изменяет профиль. Количество включает гостей.
Оплата на месте/перевод — предпочтение, получение денег отмечает организатор отдельно.
Страницы имеют no-store/noindex и self-only CSP; API использует существующую CSRF-защиту.
`AsadoPageController` и `templates/community/asado.html` находятся в `padel-web`.
Адаптер bootstrap читает профиль, проверяет право управления событием и предоставляет данные для шаблона.
Ресурсы `community-asado.js/css` загружаются по прежним адресам.
[Постановка интерфейса](../../specs/done/LFPT-1750-asado-web.md)

## Два размера порций

Settings дополнительно содержит `standardUnitPrice` (33 000 ARS); `unitPrice` — цена небольшой
порции (20 000 ARS). Небольшая ≈250 г, стандартная ≈500 г. Состав — говядина,
свинина и курица; приготовление, посуда и уборка включены.

PUT принимает `smallPortions` и `standardPortions` (неотрицательные целые, сумма положительная).
Пропущенное количество при наличии другого равно нулю. Старый запрос только с `people`
означает небольшие порции. Если переданы обе формы, `people` должен совпадать с суммой.
Переполнение INTEGER или NUMERIC(14,2) отклоняется как PEOPLE_REQUIRED.
Цены клиента не используются. Ответ Signup дополнен smallPortions, standardPortions,
standardUnitPrice, meatGrams. Legacy people означает общее количество порций, не гостей.
Итог = smallPortions × unitPrice + standardPortions × standardUnitPrice.
Totals также содержит оба количества и meatGrams только активных заявок.

Добавочная миграция v1.111 сохраняет все существующие заявки как небольшие порции,
полученные деньги и историю. Цены фиксируются при создании заявки и сохраняются
при изменении состава, оплате и отмене. Новый параметр запуска
`app.community.asado.standard-unit-price` по умолчанию 33000.00; старый unit-price остаётся 20000.00.

Интерфейс формы: два счётчика небольших/стандартных порций вместо количества людей;
цены загружаются из settings, нулевой заказ блокируется до отправки. Реестр показывает
оба количества и общий вес в кг. RU/ES/EN и адаптивная раскладка. Проверка — существующий
AwardBrowserTest с реальными сохранением, отменой, восстановлением и реестром на QA-БД.
