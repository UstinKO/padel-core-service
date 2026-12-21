# Настройки цены Cancha Abierta

| Метод | Маршрут | Результат |
|---|---|---|
| GET | /api/admin/tournaments/{eventId}/booking-settings | Черновик либо несохранённый пресет, опубликованная revision и расчёт |
| PUT | /api/admin/tournaments/{eventId}/booking-settings | Новая версия черновика без публикации |
| POST | /api/admin/tournaments/{eventId}/booking-settings/preview | Серверный расчёт входного черновика без записи |

Только управляющий конкретной одиночной Cancha Abierta или SUPER_ADMIN.
ADMIN и игроки доступа не получают. Сессионный допуск, CSRF на изменении/предпросмотре,
Cache-Control: no-store. Ошибки: 409 BOOKING_SETTINGS_CONFLICT, 422
BOOKING_SETTINGS_INVALID / BOOKING_SETTINGS_UNSUPPORTED в ProblemDetail, ES/RU/EN.

Input: revision, startsAt (Instant), timeZone, tariffs[code,amount,active],
offer[enabled,percentage,hoursBefore,endsAtLocal,channels,tariffCodes]. Ровно два
тарифа THREE_HOURS/FIVE_HOURS с длительностью 180/300 и ARS; сумма редактируема.
Дедлайн задаётся hoursBefore либо endsAtLocal в зоне события; двусмысленное
локальное время отвергается. Каналы TELEGRAM/WEB; UNKNOWN не принимается.

View: eventId/eventName/timeZone, saved, publishedRevision, input, deadline,
calculatedAt, prices (Telegram), webPrices (сайт). Каждый Price содержит стандартную
сумму, скидку и текущую итоговую цену. Расчёт информационный, не регистрационный Quote.
Изменение версии, начала или зоны требует повторного чтения перед записью.

Нет маршрута публикации. Черновик не меняет регистрацию игроков, личные цены,
оплату, явку или автоматические подтверждения. Копия на сервере создаётся вместе
с новым мероприятием из поля формы canchaBookingCopySourceId после проверки прав
источника. Относительный срок переносится, абсолютный сбрасывается в выключенные
48 часов. Подробности: [спецификация](../../specs/features/LFPT-1906-cancha-booking-settings.md).


## Запись на сайте

`CanchaSiteBookingController` и обработчик его HTTP-ошибок находятся в
`padel-web`. Bootstrap определяет игрока или организатора из текущего principal
и делегирует действующему транзакционному сервису записи.

- GET /api/tournaments/{eventId}/booking-prices — опубликованные тарифы и допуск;
  анонимно без личных цен, игроку только его текущая стоимость.
- POST /players/tournaments/{eventId}/booking-review — PLAYER, CSRF, JSON
  {tariffCode: THREE_HOURS|FIVE_HOURS}; серверные token/expiresAt/price/status.
- POST /players/tournaments/{eventId}/booking-confirm — PLAYER, CSRF, JSON {token};
  повторная проверка и прежняя транзакция записи. Ответ success/status/position/
  waitlistPosition/registrationPrice; чужой, старый либо изменившийся просмотр
  получает CANCHA_BOOKING_CHANGED (409), недоступный сценарий — 422.
- GET /players/booking-prices — PLAYER, только свои активные текущие выбранные цены.
- GET /api/admin/tournaments/{eventId}/booking-prices — прежние управляющие роли
  и право на конкретное событие; текущие тарифы отдельно от оплаты.

Везде Cache-Control: no-store. Клиент не передаёт доверенные цену, playerId или
канал. Автоматического повтора подтверждения нет. Неперсональные цены не содержат
имён и контактов; собственные суммы не выдаются другому игроку.

POST /api/admin/tournaments/{eventId}/booking-settings/publish принимает
revision/startsAt/timeZone, требует прежних прав и CSRF. Публикуется только
сохранённое содержимое, включая предложение ранней скидки; новая publishedRevision увеличивается.
Изменившийся снимок — BOOKING_SETTINGS_CONFLICT (409), неподходящие условия — 422.
publishAvailable в чтении редактора указывает готовность сайта и общего тарифа
Telegram. Новые флаги или API не включают автоматические сообщения.
