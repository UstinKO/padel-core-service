"""Выбирает последний выпущенный коммит как базу обновления схемы CI."""

import argparse
import re

from release_flow import git, version


def production_baseline(base, candidate):
    for revision in (base, candidate):
        if not re.fullmatch(r"[a-f0-9]{40}", revision):
            raise ValueError("Для сравнения миграций нужны полные SHA")

    changes = git(
        "diff", "--name-only", "--no-renames", base, candidate, "--",
        ":(glob)**/db/changelog/**",
    )
    if not changes:
        return None

    tags = git("tag", "--list", "prod-*").splitlines()
    if not tags:
        raise ValueError("Для проверки обновления схемы нужен production-тег")
    tag = max(tags, key=lambda value: version(value.removeprefix("prod-")))
    return tag, git("rev-parse", f"refs/tags/{tag}^{{commit}}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("base")
    parser.add_argument("candidate")
    args = parser.parse_args()
    baseline = production_baseline(args.base, args.candidate)
    if baseline:
        tag, revision = baseline
        print(f"tag={tag}")
        print(f"revision={revision}")
