#!/usr/bin/env python3
"""Сверяет изменённые OpenAPI с базой и определяет потребителей контракта."""

import argparse
import os
from pathlib import Path
import re
import subprocess
import tempfile


DEFINITIONS = ("docs/frontend-react/contract/", "padel-api-contract/src/main/openapi/")
JAVA_INPUTS = ("padel-api-contract/", "automation/openapi-probe/", ".github/actions/openapi-probe/")
JAVA_FILES = {"pom.xml", ".github/bin/verify-club-generation.py"}
CANONICAL = "padel-api-contract/src/main/openapi/public-clubs.openapi.json"


def git(*args):
    return subprocess.check_output(["git", *args])


def is_definition(path):
    return path.startswith(DEFINITIONS) and path.endswith(
        (".openapi.json", ".openapi.yaml", ".openapi.yml")
    )


def changed_paths(base, revision):
    entries = iter(git("diff", "--name-status", "-z", "--find-renames", base, revision, "--").split(b"\0"))
    for status in entries:
        if not status:
            break
        path = os.fsdecode(next(entries))
        if status.startswith(b"R"):
            yield path, os.fsdecode(next(entries))
        elif status == b"A":
            yield None, path
        elif status == b"D":
            yield path, None
        else:
            yield path, path


def check_compatibility(binary, base, revision, changes):
    # Изолируем конфигурацию инструмента и разрешаем только ссылки внутри документа.
    with tempfile.TemporaryDirectory() as directory:
        root = Path(directory)
        for previous, current in changes:
            previous_spec = previous and is_definition(previous)
            current_spec = current and is_definition(current)
            if previous_spec and not current_spec:
                raise ValueError(f"Удалён контракт OpenAPI: {previous}")
            if not current_spec:
                continue
            print(f"Проверка OpenAPI: {current}", flush=True)
            after = root / ("revision" + Path(current).suffix)
            after.write_bytes(git("show", f"{revision}:{current}"))
            subprocess.run(
                [binary, "validate", "--allow-external-refs=false", "--fail-on", "ERR", after],
                cwd=root,
                check=True,
            )
            if previous_spec:
                before = root / ("base" + Path(previous).suffix)
                before.write_bytes(git("show", f"{base}:{previous}"))
                subprocess.run(
                    [binary, "breaking", "--allow-external-refs=false", "--fail-on", "ERR", before, after],
                    cwd=root,
                    check=True,
                )


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("base")
    parser.add_argument("revision")
    parser.add_argument("oasdiff", type=Path)
    args = parser.parse_args()
    for sha in (args.base, args.revision):
        if not re.fullmatch(r"[a-f0-9]{40}", sha):
            parser.error("Нужен полный SHA")
    if git("rev-parse", "HEAD").decode().strip() != args.revision:
        parser.error("Проверяется не заявленная ревизия")

    changes = list(changed_paths(args.base, args.revision))
    check_compatibility(args.oasdiff.resolve(), args.base, args.revision, changes)
    paths = {path for pair in changes for path in pair if path}
    java = any(path.startswith(JAVA_INPUTS) or path in JAVA_FILES for path in paths)
    typescript = CANONICAL in paths or any(
        path.startswith(DEFINITIONS[0]) and is_definition(path) for path in paths
    )
    result = f"java={str(java).lower()}\ntypescript={str(typescript).lower()}\n"
    if output := os.environ.get("GITHUB_OUTPUT"):
        with Path(output).open("a") as stream:
            stream.write(result)
    print(result, end="")


if __name__ == "__main__":
    try:
        main()
    except (ValueError, StopIteration, subprocess.CalledProcessError) as error:
        raise SystemExit(f"Проверка OpenAPI завершилась ошибкой: {error}") from error
