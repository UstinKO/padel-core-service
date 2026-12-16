# LFPT-1935. Аудит границ bootstrap

[Задача #1935](https://github.com/UstinKO/padel-core-service/issues/1935) сопоставляет [исходный реестр на 88f9be75](https://github.com/UstinKO/padel-core-service/blob/88f9be75/.github/bin/persistence-bridges.txt), байткод релизной базы `a21ae770` и [действующий реестр](../../.github/bin/persistence-bridges.txt). Единица учёта — точная пара «класс bootstrap → тип хранения». Вложенный класс и сгенерированный MapStruct класс считаются отдельно. Импорт `PersistenceConfiguration` у единственной точки запуска относится к связыванию модулей и проверяется отдельно.

## Сверка 65 исходных связей

В исходном реестре было 65 пар. В байткоде релизной базы осталось 21. Из них ещё две сняты в рамках #1935, когда единственный тестовый потребитель получил собственный маппер. Итоговый реестр содержит 19 исключений. Все 19 пар присутствовали в исходном реестре. Таблицы ниже покрывают все 65 пар.

Левые имена классов в таблицах относятся к префиксу `com.padle.core.padelcoreservice`. Правые имена сгруппированы по точному подпакету `com.padle.core.persistence`. Для `JpaRepository` указан полный пакет Spring Data. Имена с `$` соответствуют байткоду.

| Где сняты | Исходный класс bootstrap | Пакет и точные типы хранения | Пар |
|---|---|---|---:|
| [#1995](https://github.com/UstinKO/padel-core-service/pull/1995), окно чека в application | `receipts.ReceiptWindow` | `tournament` → `Tournament` | 1 |
| [#1996](https://github.com/UstinKO/padel-core-service/pull/1996), данные сетки через `TeamPlayoffReads` | `mapper.PlayoffOpponentMapper` | `conduct.americano` → `AmericanoMatch`, `AmericanoMatch$Outcome`, `AmericanoTeam` | 3 |
| #1996 | `mapper.PlayoffOpponentMapperImpl` | `conduct.americano` → `AmericanoMatch`, `AmericanoTeam` | 2 |
| #1996 | `service.americano.TeamPlayoffOpponentSources` | `conduct.americano` → `AmericanoMatch`, `AmericanoMatch$Outcome`, `AmericanoMatchRepository`, `AmericanoTeam`, `AmericanoTeamRepository` | 5 |
| #1996 | `service.americano.TeamPlayoffOpponentSources$Slot` | `conduct.americano` → `AmericanoMatch`, `AmericanoTeam` | 2 |
| [#1997](https://github.com/UstinKO/padel-core-service/pull/1997), редактор результатов через `FinishedResultsReads` и `JpaFinishedResultsReads` | `mapper.conduct.FinishedResultsMapper` | `conduct.americano` → `AmericanoMatch`, `AmericanoTeam`. `conduct.kingofcourt` → `KingOfCourtCourt`. `identity` → `PlayerPadel` | 4 |
| #1997 | `mapper.conduct.FinishedResultsMapperImpl` | `conduct.americano` → `AmericanoMatch`, `AmericanoRound`, `AmericanoTeam`. `conduct.kingofcourt` → `KingOfCourtCourt`, `KingOfCourtMatchResult`, `KingOfCourtRound`. `identity` → `PlayerPadel` | 7 |
| #1997 | `service.conduct.FinishedResultsService` | `conduct.americano` → `AmericanoMatch`, `AmericanoMatchRepository`, `AmericanoRound`, `AmericanoRoundRepository`, `AmericanoTeam`, `AmericanoTeamRepository`. `conduct.kingofcourt` → `KingOfCourtCourt`, `KingOfCourtCourtRepository`, `KingOfCourtMatchResult`, `KingOfCourtRound`, `TournamentKingOfCourt`, `TournamentKingOfCourtRepository`. `identity` → `PlayerPadel`. `tournament` → `Tournament`, `TournamentRepository` | 15 |
| [#2001](https://github.com/UstinKO/padel-core-service/pull/2001), профиль через `PlayerProfiles` | `telegram.PlayerTelegramMenu` | `identity` → `PlayerPadel`, `PlayerRepository` | 2 |
| #2001 | `telegram.PlayerTelegramOrganizerContact` | `identity` → `PlayerPadel`, `PlayerRepository` | 2 |
| #2001 | `telegram.TelegramPlayerAdapter` | `identity` → `PlayerPadel` | 1 |
| #1935, перенос маппера в тестовые исходники | `mapper.LegacyTournamentRegistrationMapper` | `tournament` → `RegistrationSnapshotMapper`, `TournamentRegistration` | 2 |
| **Всего снято** | | | **46** |

Последний маппер используется только в `PlayingSideIntegrationTest` и `TournamentRegistrationMapperNivelTest`. Это подтверждено поиском в релизной базе, `origin/master` и всех модулях reactor. Интеграционный тест импортирует маппер явно, модульный создаёт его вручную. В тесте сохраняется прежнее преобразование сущности в снимок и DTO, а в исполняемый JAR маппер больше не входит. Рабочий `TournamentRegistrationMapper` в bootstrap принимает прикладные снимки.

## 19 исключений на момент аудита LFPT-1935

Каждая группа содержит точный перечень типов, которые проверка допускает для указанного класса. Владельцем сущностей, репозиториев и мапперов снимков остаётся `padel-persistence`. Владельцы потребителей и основание сохранения указаны ниже. У всех строк есть одинаковая обязательная проверка точных ссылок байткода. Последний столбец указывает на ближайшие действующие сценарные проверки в дополнение к ней.

| Класс bootstrap | Пакет и точные типы хранения | Пар | Владелец и причина сохранения | Сценарная проверка |
|---|---|---:|---|---|
| `mapper.LegacyPlayerMapper` | `identity` → `PlayerPadel` | 1 | Bootstrap, `PlayerService`. Сохраняет прежний `PlayerResponseDto` при подтверждении почты и чтении недавно зарегистрированных игроков. | `AccountIntegrationTest`, `AdminPanelClubStatsTest` |
| `mapper.LegacyPlayerMapperImpl` | `identity` → `PlayerPadel` | 1 | Bootstrap, MapStruct-реализация того же маппера. Реализация сохраняет переходную сигнатуру при генерации. | `AdminPanelClubStatsTest`, проверка отдельного сгенерированного класса в JAR |
| `service.LegacyGuestPartnerNotice` | `identity` → `PlayerPadel`. `tournament` → `TournamentRegistration` | 2 | Bootstrap, уведомления парной регистрации. По прежней сущности регистрации читает оформителя и контакт партнёра, формирует снимок адресата и передаёт нейтральному `GuestPartnerNotice`. | `TournamentServiceDoublesWaitlistPairTest`, `RegistrationCancellationIntegrationTest` |
| `service.PlayerService` | `identity` → `PlayerPadel`, `PlayerPadel$PlayerPadelBuilder`, `PlayerRepository` | 3 | Bootstrap, прежние сценарии identity. Подтверждение почты, административные операции профиля и создание гостя для игровых вызовов сохраняют действующие транзакции и JPA-сигнатуры. | `PlayingSideIntegrationTest`, `GuestProfileClaimIntegrationTest`, `AccountIntegrationTest` |
| `service.PlayerService` | `tournament` → `RegistrationSnapshotMapper`, `Tournament`, `TournamentRegistration`, `TournamentRegistrationRepository`, `TournamentStorageMapper` | 5 | Bootstrap, подтверждение почты участника пары. В одной транзакции обновляет связанные заявки и получает снимки заявок и турнира для уведомления. | `PlayingSideIntegrationTest`, `DoubleTournamentRegistrationNewPartnerInstantTest`, проверка байткода |
| `service.TournamentService` | `identity` → `PlayerPadel`. `tournament` → `RegistrationSnapshotMapper`, `Tournament`, `TournamentRegistration`, `TournamentRegistrationRepository`, `TournamentRepository`. `org.springframework.data.jpa.repository.JpaRepository` | 7 | Bootstrap, координатор совместимых операций отмены, перемещения состава и продвижения парного резерва. Сохраняет блокировку карточки турнира, чтение управляемых сущностей, запись порядка пары, создание снимка отмены и подготовку уведомления в действующих транзакциях. Прямая байткод-ссылка на `JpaRepository` возникает из `registrationRepository::getReferenceById` в `pairMembers`. | `RegistrationCancellationIntegrationTest`, `DoubleTournamentRegistrationReserveTest`, `TournamentServiceDoublesWaitlistPairTest` |
| **Всего принято** | | **19** | | |

Позднее [LFPT-2012](../../specs/features/LFPT-2012-player-email-confirmation-boundary.md) сняла обе зависимости `LegacyPlayerMapper` от `PlayerPadel`. Актуальный перечень проверяет [реестр](../../.github/bin/persistence-bridges.txt).

[LFPT-2013](../../specs/features/LFPT-2013-guest-partner-notice-boundary.md) сняла две зависимости адаптера `LegacyGuestPartnerNotice` от типов хранения.

## Проверка границы

`storage_bytecode.py` перечисляет классы `BOOT-INF/classes`, распознаёт типы полей, методов, сигнатур и вложенных классов, учитывает наследников репозиториев и SQL в строковых константах. `check-persistence-artifact.py` требует точного совпадения пар с реестром. Лишняя и исчезнувшая ссылки вызывают разные ошибки. Контроллеры с прямой ссылкой на хранилище отклоняются независимо от реестра.

Для связывания разрешён один отдельный импорт `PadelCoreServiceApplication → PersistenceConfiguration`. Проверки артефакта сверяют единственный Boot JAR, Java 17, обычные библиотеки reactor, одного владельца SQL и побайтный состав Liquibase. Контракты HTTP, транзакции и схема базы не меняются при переносе тестового маппера.

- Базовый Docker JAR `a21ae770` соответствует дереву `a79af9f62ae2ac073fbb1eee4aba570d8b42c4ca`, SHA-256 `0ea7cc05ef9aea9a5fc221d1fc0382fe1a4a13f21be2248852a1f9ed8a927300`. Штатная проверка обнаружила 21 пару и 112 ресурсов Liquibase.
- Для результата #1935 `./mvnw -o -B -Dskip.frontend=true -DskipTests test-compile` компилирует весь reactor. Целевой Maven `verify` на отдельной PostgreSQL 15 прошёл 23 теста из `PlayingSideIntegrationTest` и `TournamentRegistrationMapperNivelTest`. Состав выходного Boot JAR совпал с реестром из 19 пар, тестовый маппер из него исключён.
