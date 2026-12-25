#!/usr/bin/env python3
"""Выбирает полный регламент по истории структуры проверяемого приложения."""

import argparse
from pathlib import Path
import re
import subprocess


MAIN_CLASS = "padel-bootstrap/src/main/java/com/padle/core/padelcoreservice/PadelCoreServiceApplication.java"
INTEGRATIONS = ("padel-integrations/pom.xml", ".github/bin/check-integrations-artifact.py",
                "padel-web/pom.xml", ".github/bin/check-web-artifact.py", ".github/bin/ci-build-files.sh")
REQUIRED = {
    "current": (MAIN_CLASS, ".github/bin/check_module_sources.py", *INTEGRATIONS),
    "integrations": INTEGRATIONS,
    "web": ("padel-web/pom.xml", ".github/bin/check-web-artifact.py", ".github/bin/ci-build-files.sh"),
    "split": (".github/bin/ci-build-files.sh",),
    "legacy": (),
}


def git(source, *arguments):
    return subprocess.check_output(["git", "-C", str(source), *arguments], text=True).strip()


def layout(source, revision):
    if not re.fullmatch(r"[0-9a-f]{40}", revision) or git(source, "rev-parse", "HEAD") != revision:
        raise ValueError("Проверяемая ревизия не совпадает с HEAD кандидата")
    if git(source, "rev-parse", "--is-shallow-repository") != "false":
        raise ValueError("Для выбора регламента требуется полная история Git")
    markers = ((MAIN_CLASS, "current"),
               ("padel-integrations/pom.xml", "integrations"),
               ("padel-web/pom.xml", "web"),
               (".github/bin/ci-build-files.sh", "split"))
    selected = next((value for marker, value in markers
                     if git(source, "log", "-1", "--format=%H", "--", marker)), "legacy")
    for name in ("pom.xml", *REQUIRED[selected]):
        if not (source / name).is_file():
            raise ValueError(f"Для структуры {selected} требуется файл {name}")
    return selected


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source", type=Path, required=True)
    parser.add_argument("--revision", required=True)
    args = parser.parse_args()
    try:
        print("layout=" + layout(args.source.resolve(), args.revision))
    except ValueError as error:
        raise SystemExit(str(error)) from None
