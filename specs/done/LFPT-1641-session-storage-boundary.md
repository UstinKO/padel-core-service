# LFPT-1641. JDBC-сессии и общий контроль хранения

[Задача #1641](https://github.com/UstinKO/padel-core-service/issues/1641) завершает технические срезы [#1446](LFPT-1446-remaining-storage-boundaries.md). Правила авторизации заданы [MASTER](../MASTER.md) и [LFPT-1543](../done/LFPT-1543-admin-web-sessions.md).

`padel-persistence` управляет Spring Session JDBC, используя общий DataSource, действующую схему Liquibase и собственную транзакцию `REQUIRES_NEW`. В bootstrap находятся настройка cookie и Security. `PersistenceConfiguration` импортируется в точке запуска приложения.

Проверка итогового JAR инвентаризирует ссылки на инфраструктуру и типы хранения, закрепляет объём переходных зависимостей и проверяет владельца SQL-ресурсов. Приёмка включает совместимость прежней и новой сборок на существующей тестовой PostgreSQL, откат, независимость транзакции сессии, единый DataSource и Liquibase. Состояние границ и результаты переходят в [#1447](LFPT-1447-persistence-acceptance.md).
