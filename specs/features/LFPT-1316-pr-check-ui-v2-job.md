# LFPT-1316: Feature PR Check — вынести проверку UI v2 в отдельный job

## Статус
approved

## Источник

Техническая постановка по [GitHub issue #1316](https://github.com/UstinKO/padel-core-service/issues/1316). Основание — пункт П2 исследования LFPT-1220. [Разбор PR Check](../../docs/ci-cd-optimization-analysis.md#п2-проверка-ui-v2-выполняется-в-одном-job-с-maven). Клиентского запроса нет.

## Контекст / зачем

После LFPT-1315 job `backend` последовательно выполняет Maven `clean verify` (3:33), пробу OpenAPI (0:35), проверки артефактов и пакета выпуска, а затем шаг «Check isolated UI v2 environment» (7:16). Шагу UI v2 нужен только собранный JAR, результаты тестов ему не нужны. Из-за этого `backend` (~12:20) остаётся самым длинным участком PR Check. [PR Check](../../.github/workflows/pr-check.yml).

Цель — запускать проверку UI v2 в отдельном job параллельно с `backend` и сократить PR Check с ~12:25 до ~8:25.

## Связь с MASTER.md

Задача касается только CI. [MASTER.md](../MASTER.md) описывает бизнес-правила приложения и не меняется.

## Требования

### Функциональные

1. **Новый job `ui-v2`.** Добавить в `pr-check.yml` job `ui-v2` без `needs`. Он доступен планировщику одновременно с `frontend`, `backend` и `browser-marketing`. Сервис PostgreSQL job не нужен: у preview своя БД в Compose ([compose.yml](../../automation/ui-preview/compose.yml)). Задать `timeout-minutes` с запасом относительно фактической длительности. Ориентир — 25.
2. **Та же ревизия.** Checkout с `ref: ${{ inputs.ref || '' }}`, сразу после него шаг `Record checked revision` (`git rev-parse HEAD`) и job output `revision`, как в остальных job.
3. **Сборка JAR без тестов.** `setup-java` (temurin 21, `cache: maven`). JAR и frontend toolchain собирает `preview.py build`: внутри он уже вызывает `./mvnw -DskipTests package` ([preview.py](../../automation/ui-preview/preview.py)). Отдельный шаг `./mvnw package` перед ним не добавлять, иначе Maven отработает дважды. Frontend-сборку не отключать (`skip.frontend` не передавать): в результате сборки появляются `target/frontend-toolchain/node/node` и `frontend/node_modules/@playwright/test`, нужные браузерным сценариям.
4. **Перенос шагов из `backend`.** Перенести в `ui-v2` без изменения команд и порядка сценариев:
   - «Check isolated UI v2 environment» — `init`, `config`, `build`, установка Chromium, `up`, `check.py`, `playoff-pilot.py run --rehearse`, `playoff-pilot.py extended`, сценарии `round-robin-*`, `stop`/`up`, `compare`, паузы `sleep 60`;
   - «Modular pilot evidence» — выгрузка `modular-pilot-qa` с `if: always()`, тем же списком путей, `if-no-files-found: ignore` и `retention-days: 3`;
   - «Stop isolated UI v2 environment» с `if: always()` и проверкой `runtime/state.json`.

   Установку Chromium (`target/frontend-toolchain/node/node frontend/node_modules/@playwright/test/cli.js install chromium`) выполнять после `preview.py build`, когда toolchain уже собран. Переменную `PLAYWRIGHT_MODULE_PATH` сохранить.
5. **Что остаётся в `backend`.** Maven `clean verify`, разбор причин падения тестов, проба OpenAPI и её артефакт, проверки автоматизации (включая `unittest discover -s automation/ui-preview`), проверки артефактов модулей и контракта, проверка пакета выпуска. В `backend` не остаётся шагов и артефактов UI v2.
6. **Итоговый `build`.** Добавить `ui-v2` в `needs: [frontend, backend, browser-marketing, ui-v2]`. В шаге «Check required jobs and revisions» добавить `UI_V2_RESULT` и `UI_V2_REVISION`, строку `ui-v2` в напечатанную сводку, проверку `result == success` и сравнение SHA с остальными job. Остальные проверки (SHA события `pull_request`, SHA из `ref`) не меняются.
7. **Оба входа workflow.** `pull_request` и `workflow_call` с `ref` работают как раньше. Повторный `verify` в [pipeline-merge.yml](../../.github/workflows/pipeline-merge.yml) неуспешен при падении `ui-v2`.

### Нефункциональные

- **Производительность.** Критический путь PR Check около 8:25 (ориентир П2, без учёта #1317 и #1318). Сравнить интервал от старта первого обязательного job до окончания `build` на сопоставимых прогонах до и после. Ожидание раннера фиксировать отдельно. Приложить ссылки на прогоны.
- **Диагностика.** По журналу `build` видно итог и SHA `ui-v2`. Артефакт `modular-pilot-qa` выгружается и при падении сценария.
- **Безопасность.** Новые секреты и разрешения не нужны. Состав артефакта не меняется: учётные данные в него не попадают.
- i18n, API, БД, UI приложения — не затрагиваются.

## Вне скоупа

- Настраиваемый лимит входов вместо `sleep 60` — [#1317](https://github.com/UstinKO/padel-core-service/issues/1317).
- Отдельное окружение для `check.py` — [#1318](https://github.com/UstinKO/padel-core-service/issues/1318) (выполняется после этой задачи).
- Кэш Node, pnpm, Chromium, проба OpenAPI по изменениям контракта, отмена устаревших прогонов — отдельные задачи из `docs/ci-cd-optimization-analysis.md`.
- Изменение `preview.py` (флаг пропуска сборки и т. п.) — только если без него требование 3 невыполнимо. Тогда согласовать отдельно.

## Изменения в системе

| Область | Изменение |
| --- | --- |
| CI | [`.github/workflows/pr-check.yml`](../../.github/workflows/pr-check.yml): новый job `ui-v2`, из `backend` убраны три шага UI v2, `build` учитывает `ui-v2`. |
| Документация | [`docs/pipeline-autonomy.md`](../../docs/pipeline-autonomy.md#44-оркестратор-автомержа-githubworkflowspipeline-mergeyml): состав `build` — четыре job вместо трёх. |
| Автомерж | [`pipeline-select.sh`](../../.github/bin/pipeline-select.sh) и `pipeline-merge.yml` не меняются: имя check-run `build` сохраняется. |
| API, БД, UI, i18n | — |

## Порядок реализации

1. Создать job `ui-v2`: checkout, revision, Java, перенесённые шаги UI v2 с установкой Chromium после `preview.py build`, артефакт, остановка окружения, outputs.
2. Удалить перенесённые шаги из `backend`.
3. Расширить `needs` и проверку в итоговом `build`.
4. Открыть PR, проверить граф job, артефакты, имена check-runs и длительность.
5. Проверить отказ `ui-v2` и повторный `verify` на временном варианте workflow без меток автомержа и без шагов мержа и деплоя. Временные изменения удалить из итогового дифа.
6. Обновить `docs/pipeline-autonomy.md`.

## Критерии приёмки

- [ ] В обычном PR `ui-v2` стартует одновременно с `backend`, не дожидаясь его. Оба job отчитываются одним SHA.
- [ ] В `backend` нет шагов preview, установки Chromium и артефакта `modular-pilot-qa`. Его остальные проверки выполняются, как раньше.
- [ ] Артефакт `modular-pilot-qa` выгружается из `ui-v2` с тем же составом файлов: `report.json`, `extended-report.json`, `expo-smoke.json`, `rollback.json`, `jwt-smoke.json`, `release-rehearsal/report.json`, файлы `round-robin-acceptance/*`.
- [ ] Maven в `ui-v2` выполняется один раз, тесты не запускаются.
- [ ] Окружение preview останавливается и при успехе, и при падении сценария.
- [ ] Падение `ui-v2` при зелёных остальных job даёт `failure` в `build`. Несовпадение или отсутствие SHA `ui-v2` даёт `failure` в `build`.
- [ ] Повторный `verify` через `workflow_call` с `refs/pull/<N>/merge` выполняет `ui-v2` и неуспешен при его падении.
- [ ] Итоговый check-run на head PR называется `build` и находится запросом `gh api 'repos/UstinKO/padel-core-service/commits/<head-sha>/check-runs?per_page=100'`.
- [ ] Длительность PR Check зафиксирована по ссылкам на прогоны и сопоставлена с ориентиром ~8:25.

## Edge cases

- **Таймаут `ui-v2`.** `build` получает не `success` и блокирует автомерж. Шаг остановки с `if: always()` при отмене по таймауту может не выполниться. Это допустимо: раннер одноразовый, и контейнеры исчезают вместе с ним.
- **Повтор только упавшего `ui-v2`.** Допустим, если SHA совпадает с остальными job. При расхождении — полный прогон.
- **Открытые PR со старым `build`.** Как и в LFPT-1315: чтобы новая схема применилась, ветку нужно обновить от `master` и дождаться свежего PR Check.
- **Конфликт с #1317/#1318.** Они меняют тот же шаг и `check.py`. Если они вливаются раньше, перенести шаг в `ui-v2` уже в новом виде.

## Открытые вопросы

Нет.
