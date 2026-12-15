# LFPT-1968 — служебные файлы действующего CI в master

Штатный customer-master запускает действующий workflow Default branch на точном
кандидате. Кандидат master, созданный раньше обновления кеша, не содержит локальных
actions, которые этот workflow вызывает после checkout кандидата. Сборка падает
до тестов; обязательный discovery OpenAPI также получает пустой набор и exit 5.

## Исправление

Включаются точные принятые файлы из ревизии
`563a906bf8aa5b945dd378486bb46e3578aa89ba` (изменения #1955/#1958):

- `.github/actions/ci-build-input/action.yml`;
- `.github/actions/maven-reactor-cache/action.yml`;
- `.github/actions/openapi-probe/action.yml`;
- `.github/bin/ci-build-files.sh`;
- `automation/openapi-probe/verify.py` и `test_verify.py`.

Кеш и упаковка поддерживают явный CI_MAVEN_REPOSITORY и прежний путь по умолчанию.
Пробы OpenAPI повторяют только HTTP 429 от Central, сохраняя ожидаемые отказы,
ограничение числа повторов и ошибку после исчерпания. Наличие кеша не засчитывает
проверки. Ошибка компиляции не превращается в успех.

Workflow, регламент выбора/зачёта, обязательные направления и тесты не меняются.
Новые продуктовые функции релизной ветки, Java, POM, данные и рабочие настройки
не переносятся. Синхронизация релизных веток не выполняется.

## Проверка

Сравнение blobs с закреплённым источником; Python-наборы CI и автоматики,
три проверки повторов OpenAPI, фактическая проба Java DTO, docs-drift,
agent-migration и git diff --check. Затем штатные PR Check и customer-master
проверяют тот же кандидат полным обязательным набором.
