"""Определяет обязательные проверки обычного PR по точному дереву кандидата."""
import argparse
import json
import os
import re
import subprocess


PROFILES = ("backend", "frontend", "docs", "contract", "automation")
FLAGS = (*PROFILES, "web", "mobile")
ALL = frozenset(FLAGS)
SHA = re.compile(r"[0-9a-f]{40}")
JAVA_ROOTS = (
    "padel-application/", "padel-bootstrap/", "padel-integrations/", "padel-persistence/",
    "padel-tournament-engines/", "padel-web/",
)
WEB_RESOURCES = (
    "src/main/resources/templates/", "src/main/resources/static/",
    "padel-web/src/main/resources/templates/", "padel-web/src/main/resources/static/",
)


def path_scopes(path):
    if path.startswith(("mobile-app/", "src/main/resources/static/app/")):
        return {"frontend", "mobile"}
    if path.startswith(("frontend/", *WEB_RESOURCES)) and not path.startswith(
        "src/main/resources/templates/email/"
    ):
        return {"frontend", "web"}
    if path.startswith("docs/frontend-react/contract/") and path.endswith(".md"):
        return {"docs"}
    if path.startswith(("docs/frontend-react/contract/", "padel-api-contract/src/main/openapi/")):
        return {"contract"}
    if path.startswith("padel-api-contract/"):
        return {"contract", "backend"}
    if path.startswith("automation/openapi-probe/"):
        return {"contract", "automation"}
    if path == "pom.xml" or path.startswith(".mvn/") or path in ("mvnw", "mvnw.cmd"):
        return {"backend", "contract"}
    if path.startswith(JAVA_ROOTS) or path.startswith(("src/main/", "src/test/")):
        return {"backend"}
    if path.startswith(("docs/", "specs/", ".agents/")) and path.endswith(".md"):
        return {"docs"}
    if path == "AGENTS.md":
        return {"docs"}
    if path.startswith("automation/"):
        return {"automation"}
    return ALL


def select(paths):
    return set().union(*(path_scopes(path) for path in paths)) or {"docs"}


def git(*args):
    return subprocess.check_output(["git", *args])


def changed_paths(base, head, revision, restacked=False):
    if not all(SHA.fullmatch(sha) for sha in (base, head, revision)):
        raise ValueError("Требуются полные SHA базы, head и кандидата")
    if restacked:
        if revision != head:
            raise ValueError("После перестройки проверяется только текущий head")
        git("merge-base", "--is-ancestor", base, head)
    elif git("show", "-s", "--format=%P", revision).decode().split() != [base, head]:
        raise ValueError("Родители кандидата не совпадают с текущими базой и head")

    # При отключённом распознавании переименований Git отдаёт оба пути.
    raw = git("diff", "--no-ext-diff", "--no-renames", "--name-only", "-z", base, revision, "--")
    return [os.fsdecode(path) for path in raw.split(b"\0") if path]


def matches_plan(plan, results):
    return (
        set(plan) == set(FLAGS)
        and all(type(value) is bool for value in plan.values())
        and set(results) == set(PROFILES)
        and any(plan[profile] for profile in PROFILES)
        and plan["frontend"] == (plan["web"] or plan["mobile"])
        and all(results[profile] == ("success" if plan[profile] else "skipped") for profile in PROFILES)
    )


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--base", required=True)
    parser.add_argument("--head", required=True)
    parser.add_argument("--revision", required=True)
    parser.add_argument("--restacked", action="store_true")
    args = parser.parse_args()
    paths = changed_paths(args.base, args.head, args.revision, args.restacked)
    scopes = select(paths)
    print(f"revision={args.revision}")
    print(f"base={args.base}")
    print("scopes=" + json.dumps({key: key in scopes for key in FLAGS}))


if __name__ == "__main__":
    main()
