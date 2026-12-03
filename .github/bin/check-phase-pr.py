"""Проверить последний коммит PR очереди фазы 6 непосредственно перед слиянием."""

import os
from pathlib import Path
import sys

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "automation" / "telegram-relay"))
import engine
from phase_six import ISSUES, closes_issue
from release_integration import ReleaseIntegration


def main():
    github = engine.GitHub(os.environ["GH_TOKEN"], os.environ["GITHUB_REPOSITORY"])
    pull = github.pull(int(os.environ["PR"]))
    if not any(closes_issue(pull, issue) for issue in ISSUES):
        return True
    if pull["head"]["sha"] != os.environ["HEAD_SHA"]:
        return False
    return bool(ReleaseIntegration(github).green_check(pull))


if __name__ == "__main__":
    if not main():
        raise SystemExit("Очередь фазы 6 ждёт зелёные проверки последнего коммита PR.")
