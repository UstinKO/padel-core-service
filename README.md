# padel-core-service

Многомодульный монолит Spring Boot для проведения падель-турниров. Семь Maven-модулей собираются в один исполняемый JAR, приложение использует PostgreSQL 15. Исходники Java компилируются для Java 17, CI и Docker используют JDK 21.

## Локальный запуск

```bash
./mvnw clean package -DskipTests
java -jar padel-bootstrap/target/padel-core-service-0.0.1-SNAPSHOT.jar
```

Для запуска настройте подключение к своей PostgreSQL через `DB_URL`, `DB_USERNAME` и `DB_PASSWORD`. Проверки `./mvnw verify` выполняются на отдельной тестовой PostgreSQL.

- [Руководство по архитектуре и размещению кода, ресурсов и тестов](docs/modular-monolith/target-architecture.md)
- [Документация проекта](docs/Home.md) и [регламент проверок](docs/ci-check-policy.md)
- [Настройка запуска](docs/architecture.md#3-конфигурация-и-среды-запуска) и [выпуск с восстановлением](docs/ui-v2-release.md)
- [Правила работы в репозитории](AGENTS.md)
