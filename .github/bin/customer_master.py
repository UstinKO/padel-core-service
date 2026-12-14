"""Проверка персонального допуска PR в master на проверенной CI ревизии."""

import argparse
import os
from subprocess import CalledProcessError

from release_flow import PREFIX, api, check_halt, contains, git, tags, tip

CUSTOMER_ID = 226348735
CUSTOMER_LOGIN = "eugenegwork-coder"


def candidate(number):
    repo = os.environ["GITHUB_REPOSITORY"]
    if os.environ["GITHUB_REF_NAME"] != api("")["default_branch"]:
        raise ValueError("Запустите workflow из текущей основной ветки")
    pull = api(f"pulls/{number}")
    author = pull["user"]
    head, base = pull["head"], pull["base"]
    if (author["id"] != CUSTOMER_ID or author["login"] != CUSTOMER_LOGIN
            or pull["state"] != "open" or pull["draft"] or base["ref"] != "master"
            or base["repo"]["full_name"] != repo or (head.get("repo") or {}).get("full_name") != repo
            or head["ref"] == "master" or head["ref"].startswith((PREFIX, "hotfix-"))):
        raise ValueError("Требуется открытый PR заказчика из рабочей ветки репозитория в master")
    check_halt()
    master = tip("master")
    released = tags()
    if not contains(released[max(released)], master):
        raise ValueError("Завершите запись последней выкатки в master")
    if not contains(master, head["sha"]):
        raise ValueError("Обновите рабочую ветку из master и повторите проверку")
    merge = api(f"git/ref/pull/{number}/merge")["object"]["sha"]
    parents = api("git/commits/" + merge)["parents"]
    if [p["sha"] for p in parents] != [master, head["sha"]]:
        raise ValueError("GitHub ещё не подготовил слияние текущих ревизий")
    return merge, head["sha"], head["ref"]


def delete_merged_branch(branch, head):
    ref = f"refs/heads/{branch}"
    try:
        repository = api("")
        if not repository["delete_branch_on_merge"] or branch == repository["default_branch"]:
            return
        current = git("ls-remote", "--heads", "origin", ref)
        if not current:
            print(f"Ветка {branch} уже удалена")
            return
        if current != f"{head}\t{ref}":
            print(f"Ветка {branch} сохранена: вершина изменилась после проверки")
            return
        query = ("--method", "GET", "-f", "state=open", "-F", "per_page=1")
        owner = os.environ["GITHUB_REPOSITORY"].split("/")[0]
        if (api("pulls", *query, "-f", f"base={branch}")
                or api("pulls", *query, "-f", f"head={owner}:{branch}")):
            print(f"Ветка {branch} используется открытым PR")
            return
        git("push", f"--force-with-lease={ref}:{head}", "origin", f":{ref}")
        print(f"Ветка {branch} удалена")
    except CalledProcessError:
        print(f"::warning::PR влит, не удалось подтвердить удаление ветки {branch}")


def merge_checked(number, tested):
    merge, head, branch = candidate(number)
    current = api("git/commits/" + merge)
    verified = api("git/commits/" + tested)
    if (current["tree"]["sha"] != verified["tree"]["sha"]
            or [p["sha"] for p in current["parents"]] != [p["sha"] for p in verified["parents"]]):
        raise ValueError("Состав PR изменился во время CI. Запустите проверку заново")
    run_url = f"{os.environ['GITHUB_SERVER_URL']}/{os.environ['GITHUB_REPOSITORY']}/actions/runs/{os.environ['GITHUB_RUN_ID']}"
    api("statuses/" + head, "-f", "state=success", "-f", "context=release-source",
        "-f", "description=PR заказчика прошёл CI для текущего master", "-f", "target_url=" + run_url)
    result = api(f"pulls/{number}/merge", "-X", "PUT", "-f", "merge_method=squash", "-f", "sha=" + head)
    if not result["merged"]:
        raise ValueError(result["message"])
    delete_merged_branch(branch, head)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("command", choices=["candidate", "merge"])
    args = parser.parse_args()
    number = int(os.environ["CUSTOMER_PR"])
    if args.command == "candidate":
        print("revision=" + candidate(number)[0])
    else:
        merge_checked(number, os.environ["TESTED_REVISION"])
