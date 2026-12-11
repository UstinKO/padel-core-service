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
