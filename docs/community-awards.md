# Награды сообщества 2026

GET `/api/players/me/awards` возвращает только свои голоса и доступность пяти категорий. GET `/{category}/candidates?q=` возвращает до 50 ID/имён без контактов; запрос от 2 до 100 символов. PUT `/{category}` принимает candidateId/version, требует PLAYER и CSRF. Повтор одинакового выбора идемпотентен, устаревшее изменение даёт 409.

POST `/api/players/me/awards/proposals` принимает text до 1500 символов, ответ только квитанция id. Предложения не публикуются. Реестр допуска GET/PUT `/api/admin/community/awards/eligibility[/{playerId}]`, предложения GET `/api/admin/community/awards/proposals`; права по турниру 226. Подтверждение не выводится из имени/категории D. Подтверждённый дубль 383 приводится к 174; остальные требуют ручной сверки.

Настройки `app.community.awards.open` (false), `closes-at` (ISO instant, пусто), `self-voting` (UNDECIDED). До согласования срока и голоса за себя приём закрыт. Для открытия нужны срок и ALLOWED/FORBIDDEN. Отсутствие решения при open=true вызывает ошибку конфигурации. Итоги и специальные награды отсутствуют в публичном API.
