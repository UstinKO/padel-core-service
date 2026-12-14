"""Проверка состава и завершения фазы хранения перед недельным выпуском."""

from datetime import datetime, timedelta

import release_flow as flow
from phase_six import ISSUES, MILESTONE, PHASE_PARENT, STORAGE_PARENT, closes_issue, completed
from release_calendar import PHASE_SIX_RELEASE

SOURCE = PHASE_SIX_RELEASE


def accepted(tip):
    milestone = flow.api(f"milestones/{MILESTONE}")
    if milestone["open_issues"]:
        print(f"Открытых задач в разделе: {milestone['open_issues']}.")
        return False
    for number in (*ISSUES, 1443, STORAGE_PARENT, PHASE_PARENT):
        issue = flow.api(f"issues/{number}")
        if (issue.get("milestone") or {}).get("number") != MILESTONE or not completed(issue):
            print(f"Ожидается завершение #{number}.")
            return False
    # Две уже принятые задачи перенесены в кандидат отдельным PR.
    backport = flow.api("pulls/1743")
    if not included(backport, tip):
        print(f"Ожидается включение переноса #1743 в {SOURCE}.")
        return False
    remaining = set(ISSUES) - {1621, 1622}
    page = 1
    while remaining:
        pulls = flow.api(f"pulls?state=closed&per_page=100&page={page}")
        for pull in pulls:
            matches = {n for n in remaining if closes_issue(pull, n)}
            if matches and included(pull, tip):
                remaining.difference_update(matches)
        if len(pulls) < 100:
            break
        page += 1
    if remaining:
        print("Ожидается включение изменений задач", sorted(remaining))
    return not remaining


def included(pull, tip):
    return bool(pull.get("merged_at") and pull.get("merge_commit_sha")
                and flow.contains(pull["merge_commit_sha"], tip))


def close_accepted_milestone():
    path = f"milestones/{MILESTONE}"
    milestone = flow.api(path)
    if milestone["open_issues"]:
        return False
    if milestone["state"] == "closed":
        return True
    updated = flow.api(path, "--method", "PATCH", "-f", "state=closed")
    if updated["open_issues"]:
        flow.api(path, "--method", "PATCH", "-f", "state=open")
        print("При закрытии раздела появились новые задачи. Раздел снова открыт.")
        return False
    print(f"Раздел #{MILESTONE} закрыт после проверки состава и приёмки.")
    return updated["state"] == "closed"


def main():
    today = datetime.now(flow.MOSCOW).date()
    version = flow.source_version(SOURCE)
    if not version[0] - timedelta(days=3) <= today <= version[0]:
        print("Дата вне согласованного окна завершения фазы.")
        return
    sha = flow.tip(SOURCE)
    if not accepted(sha) or not close_accepted_milestone():
        return
    print(f"Фаза хранения принята в {SOURCE} на ревизии {sha}. Выкладка выполняется по недельному регламенту.")


if __name__ == "__main__":
    main()
