# Хранение Americano

Индивидуальный Americano, Team Americano и Team Playoff используют одну группу таблиц. Сущности и соответствующие Spring Data-репозитории находятся в `com.padle.core.persistence.conduct.americano`.

| Сущность | Таблица | Основные связи |
| --- | --- | --- |
| `AmericanoRound` | `americano_rounds_db` | Турнир и матчи раунда |
| `AmericanoMatch` | `americano_matches_db` | Раунд, турнир, профили участников и идентификаторы команд |
| `AmericanoTeam` | `americano_teams_db` | Турнир, профили игроков, данные гостевого партнёра |
| `AmericanoPlayer` | `americano_players_db` | Турнир и профиль игрока |

## Круговой турнир

Три порта принадлежат `padel-application`. В том же пакете persistence, что и сущности, находятся реализации и их MapStruct-мапперы.

| Порт | Реализация | Операция |
| --- | --- | --- |
| `RoundRobinReadPort` | `JpaRoundRobinReadAdapter` | Читает состав, раунды, матчи и дополнительные встречи. При инициализации использует уже сохранённые команды и раунды в текущей транзакции. |
| `RoundRobinPositionPort` | `JpaRoundRobinPositionAdapter` | Загружает данные расчёта и записывает позиции тех же команд через текущий EntityManager. Первый круговой раунд определяет режим. Для старого раунда без режима и при отсутствии кругового раунда используется POINTS. |
| `RoundRobinFinishPort` | `JpaRoundRobinFinishAdapter` | Читает статус турнира и готовность раундов, затем сохраняет `FINALIZADO` в текущем контексте. |

Общие перечисления проведения находятся в `application.conduct.americano`, источник регистрации — в `application.registration.RegistrationSource`. Конфигурация bootstrap связывает прикладные команды с портами. Сервисы проведения и история используют ту же транзакцию и PostgreSQL. Существующий SQL создания и восстановления снимков остаётся в `ConductSnapshotStore`. [Порядок следующих срезов](../../../specs/features/LFPT-1445-tournament-history-storage.md#порядок-рабочих-срезов)
