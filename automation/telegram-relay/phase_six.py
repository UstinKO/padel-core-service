"""Последовательный запуск согласованного остатка фазы хранения."""

import json
import logging
from typing import Optional

import engine as eng

log = logging.getLogger("telegram-relay.phase-six")
ISSUES = (*range(1615, 1642), 1447)
STORAGE_PARENT = 1446
PHASE_PARENT = 1051
MILESTONE = 6
REPOSITORY = "UstinKO/padel-core-service"
WAITING_STATES = {eng.QUEUED, eng.RUNNING, eng.MERGING}


def completed(issue: dict) -> bool:
    return issue.get("state") == "closed" and issue.get("state_reason") == "completed"


def run_order(run: dict) -> tuple:
    return run.get("updated_at", ""), run["id"]


def successful(run: Optional[dict]) -> bool:
    return bool(run and run.get("status") == "completed" and run.get("conclusion") == "success")


def closes_issue(pull: dict, number: int) -> bool:
    return number in {int(n) for n in eng.CLOSES_RE.findall(pull.get("body") or "")}


class PhaseSix:
    def __init__(self, engine: eng.Engine) -> None:
        self.engine = engine
        self.db = engine.store.db
        self.gh = engine.gh
        self.engine.allow_phase_six_launch = self.allow_launch
        self.engine.allow_phase_six_timeout_retry = self.allow_timeout_retry
        self.next_poll = 0.0

    def state(self):
        return self.db.execute("SELECT * FROM phase_six WHERE id = 1").fetchone()

    def command(self, action: str) -> str:
        if self.gh.repo.casefold() != REPOSITORY.casefold():
            return "Очередь фазы 6 доступна в репозитории padel-core-service."
        with self.db:
            if action == "start":
                self.db.execute("""
                    INSERT INTO phase_six(id, status) VALUES (1, 'running')
                    ON CONFLICT(id) DO UPDATE SET status = 'running', notice = NULL WHERE phase_six.status = 'paused'
                    """)
            elif action == "pause":
                self.db.execute("UPDATE phase_six SET status = 'paused' WHERE id = 1 AND status = 'running'")
        self.next_poll = 0.0
        row = self.state()
        if row is None:
            return "Фаза 6 ожидает команды /phase6_start."
        results = json.loads(row["results"])
        if row["status"] == "complete":
            return (f"Фаза 6 завершена. Подтверждено задач — {len(results)}. "
                    f"Отчёт https://github.com/{self.gh.repo}/pull/{results['1447']['pr']}")
        number = self.next_issue(results)
        card = self.db.execute("SELECT * FROM tasks WHERE phase_six_issue = ?", (number,)).fetchone()
        if card:
            current = f" {eng.task_label(card)} — {eng.STATUS_LINE[card['status']]}."
            if card["note"] and card["status"] in (eng.FAILED, eng.STALLED):
                current += f" {card['note']}"
        else:
            current = f" Следующая задача GitHub #{number}." if number else " Ожидается подтверждение итогов."
        if row["status"] == "paused":
            return f"Очередь фазы 6 приостановлена. Подтверждено {len(results)} из {len(ISSUES)}.{current}"
        status = f"Очередь фазы 6 запущена. Подтверждено {len(results)} из {len(ISSUES)}.{current}"
        return status + ("\n" + row["notice"] if row["notice"] else "")

    @staticmethod
    def latest_release(runs: list[dict]) -> Optional[dict]:
        releases = [run for run in runs if run.get("head_branch") == "master" or eng.release_branch(run.get("head_branch") or "")]
        active = [run for run in releases if run.get("status") != "completed"]
        return max(active or releases, key=run_order, default=None)

    def allow_launch(self, number: int, started: bool) -> bool:
        row = self.state()
        if row is None or row["status"] != "running" or self.engine.is_paused():
            return False
        if self.gh.repo.casefold() != REPOSITORY.casefold() or self.next_issue(json.loads(row["results"])) != number:
            return False
        try:
            if self.gh.halt_issues() or not successful(self.latest_release(self.gh.deploy_runs())):
                return False
            if number in (1641, 1447) and self.unfinished_storage(number):
                return False
            if self.gh.issue(number).get("state") != "open" or self.blockers(number):
                return False
            return started or not self.has_open_pull(number)
        except Exception:
            log.warning("Не удалось подтвердить готовность выпуска для запуска фазы 6")
            return False

    def allow_timeout_retry(self, number: int) -> bool:
        blocking_labels = {eng.L_FAILED, eng.L_CONFLICT, eng.L_DEPLOY_FAILED, eng.L_NEEDS_INPUT}
        try:
            issue = self.gh.issue(number)
            if issue["state"] != "open" or any(label["name"] in blocking_labels for label in issue.get("labels", [])):
                self.notice(f"Повтор GitHub #{number} после таймаута ждёт решения по задаче.")
                return False
            for pr in self.candidate_pulls(number):
                if pr.get("merged_at") or (pr["state"] == "open" and (
                        any(label["name"] in blocking_labels | {eng.READY} for label in pr.get("labels", []))
                        or not self.retryable_pr_check(pr["head"]["sha"]))):
                    self.notice(f"Повтор GitHub #{number} после таймаута ждёт результата PR #{pr['number']}.")
                    return False
            return True
        except Exception:
            log.warning("Не удалось проверить GitHub перед повтором задачи фазы 6 после таймаута")
            return False

    def retryable_pr_check(self, sha: str) -> bool:
        check = self.gh.pr_check(sha)
        return check is None or successful(check)

    @staticmethod
    def next_issue(results: dict) -> Optional[int]:
        return next((number for number in ISSUES if str(number) not in results), None)

    def blockers(self, number: int) -> list[int]:
        return [dep["number"] for dep in self.gh.issue_dependencies(number) if not completed(dep)]

    def unfinished_storage(self, current: Optional[int] = None) -> list[int]:
        # Масштаб очереди согласован заранее. Новая или переоткрытая подзадача удерживает приёмку.
        return [child["number"] for child in self.gh.sub_issues(STORAGE_PARENT)
                if child["number"] != current and not completed(child)]

    def tick(self) -> None:
        row = self.state()
        now = self.engine.now()
        if (row is None or row["status"] != "running" or now < self.next_poll
                or self.gh.repo.casefold() != REPOSITORY.casefold()):
            return
        self.next_poll = now + self.engine.cfg.poll_interval
        if self.engine.is_paused() or self.gh.halt_issues():
            self.notice("Очередь фазы 6 ожидает снятия общей паузы конвейера.")
            return
        runs = self.gh.deploy_runs()
        latest = self.latest_release(runs)
        if not successful(latest):
            if latest and latest.get("status") == "completed":
                self.notice("Очередь фазы 6 ожидает успешного выпуска. " + latest["html_url"])
            return

        results = json.loads(row["results"])
        number = self.next_issue(results)
        if number is None:
            self.finish(results, latest)
            return

        if number in (1641, 1447):
            unfinished = self.unfinished_storage(number)
            if unfinished:
                self.notice("Приёмка фазы ждёт выполнения подзадач " + ", ".join(f"#{n}" for n in unfinished) + ".")
                return

        issue = self.gh.issue(number)
        if issue.get("number") != number or (issue.get("milestone") or {}).get("number") != MILESTONE:
            self.notice(f"Очередь фазы 6 остановилась на #{number}. Проверьте раздел задачи в GitHub.")
            return
        if issue["state"] == "closed":
            self.record_result(number, issue, results, runs)
            return
        self.start_task(number, issue)

    def has_open_pull(self, number: int) -> bool:
        return any(pr.get("state") == "open" for pr in self.candidate_pulls(number))

    def candidate_pulls(self, number: int) -> list[dict]:
        pulls = {pr["number"]: pr for pr in self.gh.feature_pulls(number)}
        for related in self.gh.prs_closing(number):
            pr_number = related["number"]
            if pr_number in pulls:
                continue
            pull = self.gh.pull(pr_number)
            if closes_issue(pull, number):
                pulls[pr_number] = pull
        return [p for p in pulls.values() if p["base"]["ref"] == "master" or eng.release_branch(p["base"]["ref"])]

    def start_task(self, number: int, issue: dict) -> None:
        task = self.db.execute("SELECT * FROM tasks WHERE phase_six_issue = ?", (number,)).fetchone()
        if task:
            if task["status"] not in WAITING_STATES:
                self.notice(f"Очередь фазы 6 ждёт решения. {eng.task_label(task)} — {eng.STATUS_LINE[task['status']]}.")
            elif task["status"] == eng.RUNNING and self.state()["notice"]:
                with self.db:
                    self.db.execute("UPDATE phase_six SET notice = NULL WHERE id = 1")
            return
        if {label["name"] for label in issue.get("labels", [])} & {
                eng.L_FAILED, eng.L_CONFLICT, eng.L_DEPLOY_FAILED, eng.L_NEEDS_INPUT}:
            self.notice(f"Задача #{number} требует решения перед запуском. Проверьте метки в GitHub.")
            return
        blocked = self.blockers(number)
        if blocked:
            self.notice(f"Очередь фазы 6 ожидает зависимости для #{number} — "
                        + ", ".join(f"#{dep}" for dep in blocked) + ".")
            return
        if self.has_open_pull(number):
            self.notice(f"Очередь фазы 6 ожидает существующий PR задачи #{number}.")
            return

        body = (
            f"Выполни GitHub issue #{number} по develop-feature. Это последовательная очередь фазы 6. "
            f"Работай только с #{number}, проверь все PR по протоколу и поставь pipeline:ready "
            "после проверок этого коммита и финального ревью. Верни управление оркестратору после готовности PR."
        )
        if number == 1641:
            body += (" Если критерии #1446 подтверждены итоговой проверкой, добавь отдельную строку Closes #1446. "
                     "Сверь #1443 по актуальному коду и отчётам #1465–#1468 и закрой её после подтверждения её критериев.")
        if number == 1447:
            body += (" Выполни независимую приёмку и приложи итоговый отчёт в PR. "
                     "Добавь отдельную строку Closes #1051 после подтверждения критериев. "
                     "Если обязательная проверка недоступна, зафиксируй блокирующую причину.")
        self.engine.submit("architect", "Очередь фазы 6", body, phase_six_issue=number)

    def record_result(self, number: int, issue: dict, results: dict, runs: list[dict]) -> None:
        if not completed(issue):
            self.notice(f"Очередь фазы 6 остановилась на #{number}. Задача закрыта без отметки о выполнении.")
            return

        candidates = [p for p in self.candidate_pulls(number) if p.get("merged_at") and closes_issue(p, number)]
        if len(candidates) != 1:
            self.notice(f"Для #{number} нужен один подтверждённый влитый PR с закрывающей ссылкой.")
            return
        pull = candidates[0]
        revision = pull["head"]["sha"]
        checks = self.gh.pr_check(revision)
        if not successful(checks) or checks.get("head_sha") != revision:
            self.notice(f"Очередь фазы 6 ожидает зелёный PR Check для #{pull['number']} на коммите {revision[:8]}.")
            return

        release = None
        if self.gh.needs_deploy(pull["number"]):
            base = pull["base"]["ref"]
            if not eng.release_branch(base):
                release = max((run for run in runs
                               if run.get("head_sha") == pull.get("merge_commit_sha") and run.get("head_branch") == "master"),
                              key=run_order, default=None)
            if release is None and (base == "master" or eng.release_branch(base)):
                release = eng.weekly_deploy(self.gh, pull["merge_commit_sha"], runs)
            if not successful(release):
                self.notice(f"Очередь фазы 6 ожидает выпуск PR #{pull['number']} на коммите {pull['merge_commit_sha'][:8]}.")
                return

        results[str(number)] = {
            "pr": pull["number"], "check": checks["html_url"], "deploy": release["html_url"] if release else None,
        }
        with self.db:
            self.db.execute("UPDATE phase_six SET results = ?, notice = NULL WHERE id = 1", (json.dumps(results),))
            card = self.db.execute("SELECT id FROM tasks WHERE phase_six_issue = ?", (number,)).fetchone()
            if card:
                self.db.execute("UPDATE tasks SET status = ?, updated_at = ? WHERE id = ?",
                                (eng.DONE, self.engine.now(), card["id"]))
        if card:
            self.engine.render(card["id"])

    def notice(self, message: str) -> None:
        if self.state()["notice"] != message and self.engine.tg.send(message):
            with self.db:
                self.db.execute("UPDATE phase_six SET notice = ? WHERE id = 1", (message,))

    def finish(self, results: dict, release: dict) -> None:
        outstanding = self.unfinished_storage() + [
            n for n in (1443, STORAGE_PARENT, PHASE_PARENT) if not completed(self.gh.issue(n))
        ]
        if outstanding:
            self.notice("Приёмка записана. Очередь ждёт закрытия " + ", ".join(f"#{n}" for n in outstanding) + ".")
            return
        lines = [f"Фаза 6 завершена. Подтверждено задач после запуска — {len(results)}."]
        lines.extend(f"#{n} → https://github.com/{self.gh.repo}/pull/{results[str(n)]['pr']}" for n in ISSUES)
        lines.extend((f"Итог приёмки https://github.com/{self.gh.repo}/pull/{results['1447']['pr']}",
                      f"Последний успешный выпуск {release['html_url']}",
                      f"Фаза хранения https://github.com/{self.gh.repo}/issues/{PHASE_PARENT}"))
        if self.engine.tg.send("\n".join(lines)):
            with self.db:
                self.db.execute("UPDATE phase_six SET status = 'complete', notice = NULL WHERE id = 1")
