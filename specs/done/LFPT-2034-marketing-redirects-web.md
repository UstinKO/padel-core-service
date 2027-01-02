# LFPT-2034 — HTTP коротких ссылок и QR в `padel-web`

Перенести `MarketingRedirectController`, `RebyQrController`, модели отчётов и обработку заголовков предварительного просмотра в `padel-web`. `QrStatsService` реализует веб-порт `RebyQrActions` и использует действующий `QrCounters` из `padel-application`. Учёт главной переиспользует тот же фильтр HTTP-запросов.

- Сохранить публичные пути коротких ссылок и QR, фиксированные назначения и статус 302. Входные параметры не подменяют назначение. Для QR сохраняется `Cache-Control: no-store`.
- Считать переходы QR по действующим правилам GET, фильтрации роботов и предварительных просмотров. Ошибка записи счётчика не препятствует перенаправлению. Учёт главной и атомарность записи сохраняются.
- Сохранить доступ `SUPER_ADMIN`, JSON, заголовок `Cache-Control`, диапазоны дат и ошибки по `/api/admin/marketing/qr-stats` и `/api/admin/marketing/qr-summary`.
- Подтвердить сценарии HTTP и хранения на PostgreSQL 15 и проверить владельцев классов в исполняемом JAR.

[Задача #2034](https://github.com/UstinKO/padel-core-service/issues/2034) · [Маркетинговый контракт](../../docs/endpoints/meta-marketing.md) · [Предыдущий перенос хранения](../done/LFPT-1616-qr-counter-storage.md)
