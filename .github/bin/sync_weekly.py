"""Создать следующий недельный выпуск или перенести в него поздние изменения."""
import argparse
from datetime import datetime
import subprocess
import sys

from ci_reuse import merge_source
from ci_scoped_evidence import latest as latest_scoped, verified as verified_scoped
from release_flow import MOSCOW, PREFIX, api, weekly_pair


def tips(prefix):
    refs = api(f"git/matching-refs/heads/{prefix}")
    return {ref["ref"].removeprefix("refs/heads/"): ref["object"]["sha"] for ref in refs}


def create_ref(name, sha):
    try:
        api("git/refs", "-f", f"ref=refs/heads/{name}", "-f", f"sha={sha}")
        print(f"Создана ветка {name} на {sha}.")
        return sha
    except subprocess.CalledProcessError:
        # Другой оператор мог создать ветку или ответ на запись мог потеряться.
        existing = tips(name).get(name)
        if existing is None:
            raise
        return existing


def advance(name, sha):
    try:
        api(f"git/refs/heads/{name}", "-X", "PATCH", "-f", f"sha={sha}", "-F", "force=false")
    except subprocess.CalledProcessError:
        print(f"GitHub не подтвердил продвижение {name}. Сверьте состояние и повторите команду.", file=sys.stderr)
        raise


def sync_head(staging, source, head):
    staged = tips(staging).get(staging) or create_ref(staging, head)
    if staged == head:
        return staged
    status = api(f"compare/{staged}...{head}")["status"]
    if status == "ahead":
        advance(staging, head)
        return head
    if status == "behind":
        return staged
    if status != "diverged":
        raise ValueError("GitHub вернул неизвестный результат сравнения служебной ветки")
    # В служебной ветке могло сохраниться разрешение предыдущего конфликта.
    try:
        merged = api("merges", "-f", f"base={staging}", "-f", f"head={head}")
    except subprocess.CalledProcessError:
        print(f"Проверьте {staging}. При конфликте влейте в неё {source}, разрешите конфликт и повторите команду.", file=sys.stderr)
        raise
    return merged["sha"] if merged else tips(staging)[staging]


def find_pull(repo, staging, target):
    owner = repo.split("/")[0]
    pulls = api(f"pulls?state=open&base={target}&head={owner}:{staging}")
    return next((p for p in pulls if (p["head"].get("repo") or {}).get("full_name") == repo), None)


def checked_merge(pull, repo, staging, staged, target, base):
    for side, name, sha in (("base", target, base), ("head", staging, staged)):
        ref = pull[side]
        if (ref.get("repo") or {}).get("full_name") != repo or ref["ref"] != name or ref["sha"] != sha:
            raise ValueError("Ветки или ревизии PR изменились. Повторите команду.")
    if pull["mergeable"] is False:
        raise ValueError(f"Влейте {target} в {staging}, разрешите конфликт в служебной ветке и повторите команду после CI.")
    candidate = pull.get("merge_commit_sha")
    if pull["state"] != "open" or pull["draft"] or pull["mergeable"] is not True or not candidate:
        raise ValueError("PR ещё не готов к слиянию. Проверьте его состояние и повторите команду.")
    runs = api(f"actions/workflows/pr-check.yml/runs?event=pull_request&head_sha={staged}&per_page=100")
    matching = (r for r in runs["workflow_runs"] if r.get("head_repository") and r["head_sha"] == staged
                and merge_source(r, repo) == (pull["number"], candidate))
    run = max(matching, key=lambda r: r["id"], default=None)
    if run:
        if run["status"] != "completed" or run["conclusion"] != "success":
            raise ValueError("У текущего слияния нет успешного PR Check.")
        jobs = api(f"actions/runs/{run['id']}/attempts/{run['run_attempt']}/jobs?per_page=100")
        if not any(j["name"] == "build" and j["conclusion"] == "success" for j in jobs["jobs"]):
            raise ValueError("В актуальной попытке PR Check отсутствует успешный итоговый build.")
    else:
        try:
            scoped = latest_scoped(api, repo, pull["number"], staged, candidate)
            verified = verified_scoped(api, scoped, candidate, base)
        except subprocess.CalledProcessError:
            verified = False
        if not verified:
            raise ValueError("У текущего слияния нет подтверждённого PR Scoped. "
                             "Если база ушла вперёд, обновите служебную ветку из цели.")
    if pull.get("mergeable_state") not in ("clean", "has_hooks"):
        raise ValueError("GitHub ещё не разрешил слияние. Проверьте блокировки и состояние PR.")
    parents = api(f"git/commits/{candidate}")["parents"]
    if [p["sha"] for p in parents] != [base, staged]:
        raise ValueError("Родители проверенного слияния изменились. Повторите команду.")
    return candidate


def sync_diverged(source, head, target, base, dry_run):
    # При автоудалении head влитого PR обе релизные ветки должны сохраниться.
    staging = f"sync/weekly/{target}"
    if dry_run:
        print(f"Для переноса нужен PR из {staging} в {target}.")
        return
    staged = sync_head(staging, source, head)
    repo = api("")["full_name"]
    pull = find_pull(repo, staging, target)
    if pull is None:
        try:
            pull = api("pulls", "-f", f"head={staging}", "-f", f"base={target}",
                       "-f", f"title=Перенос изменений из {source} в {target}",
                       "-f", "body=После успешной проверки слияния ответственный повторяет команду синхронизации недельных выпусков.")
        except subprocess.CalledProcessError:
            pull = find_pull(repo, staging, target)
            if pull is None:
                raise
        print(f"PR синхронизации {pull['html_url']}. После успешной проверки повторите команду.")
        return
    print(f"PR синхронизации {pull['html_url']}", flush=True)
    candidate = checked_merge(api(f"pulls/{pull['number']}"), repo, staging, staged, target, base)
    # Обновляем только именованную цель до самого проверенного merge-коммита.
    # GitHub атомарно отклонит fast-forward, если за время CI появилась независимая работа.
    advance(target, candidate)
    print(f"Изменения {source} до {head} включены в {target} на {candidate}.")


def sync(today, source=None, dry_run=False):
    source, target = weekly_pair(today, source)
    refs = tips(PREFIX)
    if source not in refs:
        raise ValueError(f"Исходная ветка {source} отсутствует")
    head = refs[source]
    print(f"{source} ({head}) → {target}", flush=True)
    base = refs.get(target)
    if base is None:
        if dry_run:
            print("Будет создана новая ветка от исходной ревизии.")
            return
        base = create_ref(target, head)
    if head == base:
        print(f"Обе ветки указывают на {head}.")
        return
    comparison = api(f"compare/{base}...{head}")
    if comparison["status"] in ("behind", "identical"):
        print("Все коммиты исходной ветки уже включены.")
        return
    print(f"Коммитов к переносу: {comparison['ahead_by']}. Свои коммиты цели: {comparison['behind_by']}.")
    if comparison["status"] == "ahead":
        if dry_run:
            print("Новую ветку можно продвинуть до исходной ревизии (fast-forward).")
            return
        advance(target, head)
        print(f"Ветка {target} продвинута до {head}.")
    elif comparison["status"] == "diverged":
        sync_diverged(source, head, target, base, dry_run)
    else:
        raise ValueError("GitHub вернул неизвестный результат сравнения веток")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source", help="Предыдущий выпуск, например realese-2026.12.7. По умолчанию определяется по последней пятнице МСК.")
    parser.add_argument("--dry-run", action="store_true", help="Показать план без записи в GitHub.")
    args = parser.parse_args()
    try:
        sync(datetime.now(MOSCOW).date(), args.source, args.dry_run)
    except (ValueError, subprocess.CalledProcessError) as error:
        sys.exit(f"Синхронизация не завершена: {error}")
