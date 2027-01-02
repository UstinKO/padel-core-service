"""Календарь релизов и продвижение проверенной ревизии в production."""

import argparse
from datetime import date, datetime, timedelta
import json
import os
import re
import subprocess
import sys
from pathlib import Path
from zoneinfo import ZoneInfo

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "automation" / "telegram-relay"))

MOSCOW = ZoneInfo("Europe/Moscow")
PREFIX = "realese-"
VERSION = re.compile(r"(\d{4})\.(\d{2})\.([1-9]\d?)(?:\.([1-9]\d*))?")


def version(value):
    match = VERSION.fullmatch(value)
    if not match:
        raise ValueError(f"Некорректная версия {value!r}")
    year, month, day, patch = match.groups()
    return date(int(year), int(month), int(day)), int(patch or 0)


def branch(day):
    return f"{PREFIX}{day:%Y.%m}.{day.day}"


def git(*args):
    return subprocess.check_output(["git", *args], text=True).strip()


def gh(*args):
    return subprocess.check_output(["gh", *args], text=True).strip()


def api(path, *args):
    data = gh("api", "repos/{owner}/{repo}" + ("/" + path if path else ""), *args)
    return json.loads(data) if data else None


def tip(name):
    return api("git/ref/heads/" + name)["object"]["sha"]


def active(refs, today):
    # check/finalize также работают из одиночной доверенной копии этого скрипта.
    from release_calendar import active as select_branch
    return select_branch(refs, today)


def active_branch(today):
    refs = git("ls-remote", "--heads", "origin", "refs/heads/realese-*")
    return active([line.split("refs/heads/")[1] for line in refs.splitlines()], today)


def weekly_pair(today, source=None):
    from release_calendar import HOLIDAY_RELEASE_DAY, HOLIDAY_SOURCE_DAY, holiday_schedule

    if source is None:
        if holiday_schedule(today):
            return branch(HOLIDAY_SOURCE_DAY), branch(HOLIDAY_RELEASE_DAY)
        friday = today - timedelta(days=(today.weekday() - 4) % 7)
        source_day = friday + timedelta(days=3)
    else:
        source_day, _ = source_version(source)
        if source != branch(source_day):
            raise ValueError("Укажите недельную релизную ветку в каноническом формате")
    if source_day == HOLIDAY_SOURCE_DAY:
        return branch(source_day), branch(HOLIDAY_RELEASE_DAY)
    return branch(source_day), branch(source_day + timedelta(days=7))


def task_branch(today, phase_six=False, pr=None):
    from release_calendar import PHASE_SIX_RELEASE
    if pr is not None:
        from phase_six import ISSUES, closes_issue
        pull = api(f"pulls/{pr}")
        phase_six = any(closes_issue(pull, issue) for issue in ISSUES)
    return PHASE_SIX_RELEASE if phase_six else active_branch(today)


def cut(today):
    if today.weekday() != 4:
        raise ValueError("Открытие новой ветки выполняется в пятницу по Москве")
    source, target = weekly_pair(today)
    if active_branch(today) != target:
        api("git/refs", "-f", f"ref=refs/heads/{target}", "-f", "sha=" + tip(source))
    print(target)
    return target


def source_version(source):
    if source.startswith(PREFIX):
        day, patch = version(source[len(PREFIX):])
        if patch or day.weekday() != 0:
            raise ValueError("Имя релизной ветки должно содержать дату понедельника")
        return day, patch
    if source.startswith("hotfix-"):
        day, patch = version(source[len("hotfix-"):])
        if patch:
            return day, patch
    raise ValueError("Ожидается релизная ветка или нумерованная ветка hotfix")


def tags():
    refs = git("ls-remote", "--tags", "--refs", "origin", "refs/tags/prod-*")
    result = {}
    for line in refs.splitlines():
        sha, ref = line.split()
        result[version(ref.split("refs/tags/prod-")[1])] = sha
    if not result:
        raise ValueError("Отсутствует тег последнего проверенного production-выпуска")
    return result


def validate_version(candidate, released):
    last_day, last_patch = max(released)
    day, patch = candidate
    if patch:
        if (day, patch) != (last_day, last_patch + 1):
            raise ValueError("Hotfix должен продолжать последний успешный выпуск")
    elif day <= last_day:
        raise ValueError("Версия уже выпущена или устарела")


def check_halt():
    if json.loads(gh("issue", "list", "--label", "pipeline:halt", "--state", "open", "--json", "number")):
        raise ValueError("Выпуск остановлен открытой задачей pipeline:halt")


def check_record_incident(source, sha, released, incident):
    candidate = source_version(source)
    if candidate != max(released) or released[candidate] != sha:
        raise ValueError("Для завершения записи нужен последний production-тег на указанной ревизии")
    halts = api("issues?state=open&labels=pipeline%3Ahalt&per_page=2")
    if len(halts) == 1:
        halt = halts[0]
        if (str(halt["number"]) == incident and "pull_request" not in halt
                and halt["title"] == f"Проверить выпуск {source}"
                and halt["user"]["login"] == "github-actions[bot]"):
            return
    raise ValueError("Укажите единственную открытую стоп-задачу, созданную workflow для этого выпуска")


def prepare(source):
    candidate = source_version(source)
    released = tags()
    sha = tip(source)
    master = tip("master")
    if released.get(candidate) == sha and contains(sha, master):
        print("Ревизия уже выпущена и включена в master")
        return
    check_halt()
    validate_candidate(candidate, sha, master, released)
    pr = promotion_pr(source) if sha != master else ""
    summary = (f"Кандидат `{source}` готов. Проверьте состав и запустите «Выпуск в production» вручную.\n\n"
               f"- Ветка: `{source}`\n- Ревизия: `{sha}`\n- Номер PR: {pr or 'оставить пустым'}\n"
               f"- [Состав выпуска]({os.environ['GITHUB_SERVER_URL']}/{os.environ['GITHUB_REPOSITORY']}"
               f"/compare/{previous_revision(candidate, released)}...{sha})")
    print(summary)
    if os.getenv("GITHUB_STEP_SUMMARY"):
        with open(os.environ["GITHUB_STEP_SUMMARY"], "a", encoding="utf-8") as output:
            print(summary, file=output)


def promotion_pr(source):
    pulls = json.loads(gh("pr", "list", "--base", "master", "--head", source,
                          "--json", "number,isCrossRepository"))
    local = [p for p in pulls if not p["isCrossRepository"]]
    if local:
        pr = local[0]["number"]
    else:
        url = gh("pr", "create", "--base", "master", "--head", source,
                 "--title", f"Выпуск {source}", "--body", f"Выкладка ветки `{source}`. Проверка и результат — в workflow «Выпуск в production».")
        pr = int(url.split("/")[-1])
    return pr


def contains(ancestor, descendant):
    status = api(f"compare/{ancestor}...{descendant}")["status"]
    return status in ("ahead", "identical")


def release_inputs():
    if os.environ["GITHUB_REF_NAME"] != os.environ["CONTROL_BRANCH"]:
        raise ValueError("Регламент выпуска запускается из основной ветки")
    source = os.environ["RELEASE_SOURCE"]
    sha = os.environ["RELEASE_REVISION"]
    source_version(source)
    if not os.environ["RELEASE_PR"]:
        if sha != tip(source) or sha != tip("master"):
            raise ValueError("Без релизного PR требуется одна и та же ревизия в master и ветке выпуска")
        return source, sha, None
    pr = int(os.environ["RELEASE_PR"])
    pull = api(f"pulls/{pr}")
    repo = os.environ["GITHUB_REPOSITORY"]
    if (pull["head"]["repo"]["full_name"] != repo or pull["head"]["ref"] != source
            or pull["head"]["sha"] != sha or pull["base"]["ref"] != "master"
            or pull["state"] != "open" or pull["draft"]):
        raise ValueError("Требуется открытый релизный PR этой ревизии в master")
    return source, sha, pull


def previous_revision(candidate, released):
    earlier = [v for v in released if v < candidate]
    return released[max(earlier)] if earlier else released[max(released)]


def validate_candidate(candidate, sha, master, released):
    last = max(released)
    resume = candidate == last and released[last] == sha
    if not resume:
        validate_version(candidate, released)
        if not contains(released[last], master):
            raise ValueError("Сначала завершите запись последней выкатки в master")
    if not contains(master, sha):
        raise ValueError("Включите текущий master в ветку выпуска через PR с сохранением истории и повторите подготовку")
    if not resume and sha == released[last]:
        raise ValueError("Эта ревизия уже развёрнута")
    if not contains(released[last], sha):
        raise ValueError("В релиз не вошёл предыдущий production-коммит")
    return resume


def check_release():
    source, sha, pull = release_inputs()
    candidate = source_version(source)
    released = tags()
    incident = os.environ.get("RECORD_INCIDENT")
    if incident:
        check_record_incident(source, sha, released, incident)
    else:
        check_halt()
    resume = validate_candidate(candidate, sha, tip("master"), released)
    if pull and pull.get("mergeable") is False:
        raise ValueError("Конфликт релизного PR")
    return resume, previous_revision(candidate, released)


def finalize():
    source, sha, pull = release_inputs()
    tag = "prod-" + source.split("-", 1)[1]
    released = tags()
    incident = os.environ.get("RECORD_INCIDENT")
    if incident:
        check_record_incident(source, sha, released, incident)
    candidate = source_version(source)
    if candidate < max(released):
        raise ValueError("Уже зарегистрирован более новый выпуск")
    existing = released.get(candidate)
    if existing is None:
        api("git/refs", "-f", f"ref=refs/tags/{tag}", "-f", "sha=" + sha)
    elif existing != sha:
        raise ValueError("Тег указывает на другой выпуск")
    if pull is None:
        return
    # GitHub может пересоздать тестовый коммит с теми же родителями и деревом.
    # Проверяем результат слияния, а выкладку подтверждаем для неизменного SHA.
    number = pull["number"]
    merge_sha = api(f"git/ref/pull/{number}/merge")["object"]["sha"]
    commit = api("git/commits/" + merge_sha)
    master = tip("master")
    if ([parent["sha"] for parent in commit["parents"]] != [master, sha]
            or commit["tree"]["sha"] != api("git/commits/" + sha)["tree"]["sha"]
            or not contains(master, sha)):
        raise ValueError("Версия PR изменилась после выкладки")
    run_url = f"{os.environ['GITHUB_SERVER_URL']}/{os.environ['GITHUB_REPOSITORY']}/actions/runs/{os.environ['GITHUB_RUN_ID']}"
    api("statuses/" + sha, "-f", "state=success", "-f", "context=release-source",
        "-f", "description=Проверенная релизная ревизия развёрнута", "-f", "target_url=" + run_url)
    result = api(f"pulls/{number}/merge", "-X", "PUT", "-f", "merge_method=merge", "-f", "sha=" + sha)
    if not result["merged"]:
        raise ValueError(result["message"])


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("command", choices=["active", "cut", "prepare", "check", "finalize"])
    parser.add_argument("source", nargs="?")
    target = parser.add_mutually_exclusive_group()
    target.add_argument("--phase-six", action="store_true")
    target.add_argument("--pr", type=int)
    args = parser.parse_args()
    now = datetime.now(MOSCOW)
    if args.command == "active":
        print(task_branch(now.date(), args.phase_six or os.getenv("PADEL_PHASE_SIX") == "1", args.pr))
    elif args.command == "cut":
        cut(now.date())
    elif args.command == "prepare":
        if not args.source:
            parser.error("Укажите ветку выпуска в source")
        prepare(args.source)
    elif args.command == "check":
        resume, previous = check_release()
        print("resume=" + str(resume).lower())
        print("previous=" + previous)
    else:
        finalize()
