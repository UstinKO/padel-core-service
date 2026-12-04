"""Последовательный запуск согласованного остатка фазы хранения."""

import json
import logging
import re
from typing import Optional

import engine as eng
from release_calendar import PHASE_SIX_RELEASE
from release_integration import ReleaseIntegration

log = logging.getLogger("telegram-relay.phase-six")
ISSUES = (*range(1615, 1642), 1447)
STORAGE_PARENT = 1446
PHASE_PARENT = 1051
MILESTONE = 6
REPOSITORY = "UstinKO/padel-core-service"
CI_GRACE_SECONDS = 15 * 60
WAITING_STATES = {eng.QUEUED, eng.RUNNING, eng.MERGING}
BLOCKING_LABELS = {eng.L_CONFLICT, eng.L_FAILED, eng.L_NEEDS_INPUT, eng.L_DEPLOY_FAILED}


def completed(issue: dict) -> bool:
    return issue.get("state") == "closed" and issue.get("state_reason") == "completed"


def successful(run: Optional[dict]) -> bool:
    return bool(run and run.get("status") == "completed" and run.get("conclusion") == "success")


def closes_issue(pull: dict, number: int) -> bool:
    return number in {int(n) for n in eng.CLOSES_RE.findall(pull.get("body") or "")}


class PhaseSix:
    def __init__(self, engine: eng.Engine) -> None:
        self.engine = engine
        self.db = engine.store.db
        self.gh = engine.gh
        self.integration = ReleaseIntegration(self.gh)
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
                self.db.execute("UPDATE phase_six_merge_wait SET since = NULL WHERE since IS NOT NULL")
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
            current = f" {eng.task_label(card)} — {eng.task_status_line(card)}."
            if card["note"] and card["status"] in (eng.FAILED, eng.STALLED):
                current += f" {card['note']}"
        else:
            current = f" Следующая задача GitHub #{number}." if number else " Ожидается подтверждение итогов."
        if row["status"] == "paused":
            return f"Очередь фазы 6 приостановлена. Подтверждено {len(results)} из {len(ISSUES)}.{current}"
        status = f"Очередь фазы 6 запущена. Подтверждено {len(results)} из {len(ISSUES)}.{current}"
        return status + ("\n" + row["notice"] if row["notice"] else "")

    def allow_launch(self, number: int, started: bool) -> bool:
        row = self.state()
        if row is None or row["status"] != "running" or self.engine.is_paused():
            return False
        if self.gh.repo.casefold() != REPOSITORY.casefold() or self.next_issue(json.loads(row["results"])) != number:
            return False
        try:
            if self.gh.halt_issues():
                return False
            if number in (1641, 1447) and self.unfinished_storage(number):
                return False
            if self.gh.issue(number).get("state") != "open" or self.blockers(number):
                return False
            return started or not self.has_open_pull(number)
        except Exception:
            log.warning("Не удалось подтвердить готовность к запуску задачи фазы 6")
            return False

    def allow_timeout_retry(self, number: int) -> bool:
        try:
            issue = self.gh.issue(number)
            if issue["state"] != "open" or any(label["name"] in BLOCKING_LABELS for label in issue.get("labels", [])):
                self.notice(f"Повтор GitHub #{number} после таймаута ждёт решения по задаче.")
                return False
            for pr in self.candidate_pulls(number):
                if pr.get("merged_at") or (pr["state"] == "open" and (
                        any(label["name"] in BLOCKING_LABELS | {eng.READY} for label in pr.get("labels", []))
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
        results = json.loads(row["results"])
        number = self.next_issue(results)
        if self.engine.is_paused() or self.gh.halt_issues():
            if number is not None:
                self.reset_merge_wait(number)
            self.notice("Очередь фазы 6 ожидает снятия общей паузы конвейера.")
            return
        if number is None:
            self.finish(results)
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
            self.record_result(number, issue, results)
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

    def watch_checks(self, number: int, task, issue: dict) -> None:
        if (self.engine.execution_status and task["execution_id"]
                and self.engine.execution_status(task["execution_id"]) != "succeeded"):
            return
        pulls = [p for p in self.candidate_pulls(number)
                 if p["state"] == "open" and closes_issue(p, number)]
        if len(pulls) != 1:
            self.reset_merge_wait(number)
            return
        pull = self.gh.pull(pulls[0]["number"])
        labels = {label["name"] for label in pull["labels"]}
        if (pull["state"] != "open" or pull["draft"] or not closes_issue(pull, number)
                or "pipeline" not in labels or pull["head"]["repo"]["full_name"] != self.gh.repo
                or labels & BLOCKING_LABELS):
            self.reset_merge_wait(number)
            return
        base, tip = self.integration.active_release()
        if pull["base"]["ref"] != base:
            self.reset_merge_wait(number)
            if (task["status"] == eng.MERGING and eng.READY in labels
                    and not {label["name"] for label in issue.get("labels", [])} & BLOCKING_LABELS
                    and not self.blockers(number)):
                self.request_retarget(number, task, pull, base)
            return
        missing = self.integration.has_no_jobs(pull)
        self.track_ci_wait(number, task, pull, missing)
        if (not missing and task["status"] == eng.MERGING and eng.READY in labels
                and pull.get("mergeable") is True
                and not {label["name"] for label in issue.get("labels", [])} & BLOCKING_LABELS
                and self.integration.green_check(pull)):
            self.track_merge_wait(number, task, pull, base, tip)
        else:
            self.reset_merge_wait(number)

    def request_retarget(self, number, task, pull, base):
        tid, pr, head = task["id"], pull["number"], pull["head"]["sha"]
        source = pull["base"]["ref"]
        key = f"retarget:{pr}:{source}:{base}"
        notified = set(json.loads(task["notified"]))
        if key in notified:
            return
        text = (f"[отправитель: architect]\n[telegram_launch_message_id: {tid}]\n"
                f"Продолжи задачу #{number} в существующем PR #{pr}. Его цель {source}, "
                f"согласованная цель {base}, проверенная вершина PR {head}. "
                "Перед изменением проверь актуальные PR, ветки, стоп-кран и отсутствие другого исполнения. "
                "Сними pipeline:ready, перенеси только коммиты этой задачи на согласованную базу, "
                "сохрани чужие коммиты и используй защиту от параллельного изменения ветки. "
                "Укажи правильную цель в том же PR, сверь полный diff и повтори проверки и ревью. "
                "Верни pipeline:ready только после зелёных проверок новой ревизии. Сливает оркестратор.")
        with self.db:
            changed = self.db.execute(
                "UPDATE tasks SET status=?, next_text=?, notified=?, launch_key=NULL, fire_after=0 "
                "WHERE id=? AND status=? AND notified=?",
                (eng.QUEUED, text, json.dumps(sorted(notified | {key})), tid, eng.MERGING, task["notified"]))
        if changed.rowcount:
            self.notice(f"Автомерж PR #{pr} ждёт переноса из {source} в {base}. Задача передана воркеру.")

    def reset_merge_wait(self, number):
        with self.db:
            self.db.execute("UPDATE phase_six_merge_wait SET since = NULL WHERE issue = ? AND since IS NOT NULL",
                            (number,))
            self.db.execute("UPDATE phase_six SET notice = NULL WHERE id = 1 AND notice LIKE 'Автомерж PR #%'")

    def track_merge_wait(self, number, task, pull, base, tip):
        pr, head = pull["number"], pull["head"]["sha"]
        key = (number, pr, head, base, tip)
        where = "WHERE (issue, pr, head, base, tip) = (?, ?, ?, ?, ?)"
        now = self.engine.now()
        with self.db:
            changed = self.db.execute("""
                UPDATE phase_six_merge_wait SET since = NULL WHERE issue = ? AND since IS NOT NULL
                AND (pr, head, base, tip) != (?, ?, ?, ?)
                """, key)
            if changed.rowcount:
                self.db.execute("UPDATE phase_six SET notice = NULL WHERE id = 1 AND notice LIKE 'Автомерж PR #%'")
            self.db.execute("""
                INSERT INTO phase_six_merge_wait (issue, pr, head, base, tip, since) VALUES (?, ?, ?, ?, ?, ?)
                ON CONFLICT (issue, pr, head, base, tip) DO UPDATE SET since = excluded.since WHERE since IS NULL
                """, (*key, now))
        watch = self.db.execute("SELECT since, requested_at FROM phase_six_merge_wait " + where, key).fetchone()
        if now - watch["since"] < CI_GRACE_SECONDS:
            return
        if self.blockers(number) or not self.integration.dependencies_in_base(pull, tip) or self.integration.merge_busy():
            self.reset_merge_wait(number)
            return
        marker = f"<!-- phase6-merge-recovery: {head} {base} {tip} -->"
        if watch["requested_at"] is not None or marker in (pull.get("body") or ""):
            self.notice(f"Автомерж PR #{pr} после повтора всё ещё ожидает запуска. "
                        f"Требуется внимание архитектора. {pull['html_url']}")
            with self.db:
                self.db.execute("UPDATE phase_six_merge_wait SET since = ? " + where, (now, *key))
            return
        tid = task["id"]
        prompt = (
            f"[отправитель: architect]\n[telegram_launch_message_id: {tid}]\n"
            f"Проверь автомерж существующего PR #{pr} задачи #{number} в {REPOSITORY}. "
            "Перед действием перечитай состояние очереди, стоп-задач, зависимостей, PR и запусков. "
            f"Продолжай только при открытом готовом PR этого репозитория на head {head}, "
            f"в активную ветку {base} на {tip}, при зелёных проверках, со снятыми блокировками, "
            "без паузы, активной выкладки и ожидающего или работающего Pipeline Merge. "
            f"Если это подтверждено и в теле PR ещё нет строки {marker}, сохрани его текущее описание "
            f"и добавь эту строку один раз через редактирование PR. Событие edited запустит PR Check, "
            "по его завершении Pipeline Merge перечитает очередь. Сохрани код, ветку и метки. "
            "Слияние выполняет штатный оркестратор. Верни управление релею."
        )
        with self.db:
            reserved = self.db.execute("UPDATE phase_six_merge_wait SET requested_at = ?, since = ? "
                                       + where + " AND requested_at IS NULL", (now, now, *key))
            if not reserved.rowcount:
                return
            queued = self.db.execute("UPDATE tasks SET next_text = ?, status = ?, launch_key = NULL, fire_after = 0 "
                                     "WHERE id = ? AND status = ?", (prompt, eng.QUEUED, tid, eng.MERGING))
            if not queued.rowcount:
                self.db.rollback()
                return
        self.notice(f"Автомерж PR #{pr} ожидает запуска. Воркеру поручен один повтор для {head[:8]}. {pull['html_url']}")

    def track_ci_wait(self, number, task, pull, missing):
        pr, head = pull["number"], pull["head"]["sha"]
        now = self.engine.now()
        watch = self.db.execute("SELECT * FROM phase_six_ci WHERE issue = ? AND pr = ? AND head = ?",
                                (number, pr, head)).fetchone()
        prefix = f"Проверки PR #{pr}"
        if not missing:
            with self.db:
                if watch and watch["missing_since"] is not None:
                    self.db.execute("UPDATE phase_six_ci SET missing_since = NULL WHERE issue = ?", (number,))
                if (self.state()["notice"] or "").startswith(prefix):
                    self.db.execute("UPDATE phase_six SET notice = NULL WHERE id = 1")
            return
        marker = f"<!-- phase6-ci-recovery: {head} -->"
        if not watch or watch["missing_since"] is None:
            requested = watch["requested_at"] if watch else None
            if marker in (pull.get("body") or "") and requested is None:
                requested = now
            with self.db:
                self.db.execute("INSERT OR REPLACE INTO phase_six_ci VALUES (?, ?, ?, ?, ?)",
                                (number, pr, head, now, requested))
            self.notice(f"{prefix} ещё не получили заданий от GitHub. {pull['html_url']}/checks")
            return
        if now - watch["missing_since"] < CI_GRACE_SECONDS:
            return
        if watch["requested_at"] is not None or marker in (pull.get("body") or ""):
            if now - (watch["requested_at"] or watch["missing_since"]) >= CI_GRACE_SECONDS:
                self.notice(f"{prefix} — GitHub не создал задания после повтора. Требуется внимание архитектора. "
                            f"Карточка продолжится при появлении результата. {pull['html_url']}/checks")
            return
        tid = task["id"]
        prompt = (
            f"[отправитель: architect]\n[telegram_launch_message_id: {tid}]\n"
            f"Восстанови запуск PR Check существующей задачи #{number}, PR #{pr}, коммит {head}. "
            "Проверь, что PR открыт на том же коммите, очередь включена и не появилось заданий. "
            "Если заданий всё ещё ноль, однократно вызови предусмотренное workflow событие pull_request.edited. "
            f"Сохрани текущее описание PR и добавь к нему строку {marker} и причину повтора. "
            "Если отметка уже есть, повторно не редактируй. Сохрани код, ветку, метки и проверки. "
            "После запроса верни управление релею."
        )
        with self.db:
            self.db.execute("UPDATE phase_six_ci SET requested_at = ? WHERE issue = ?", (now, number))
            self.db.execute("UPDATE tasks SET next_text = ?, status = ?, launch_key = NULL, fire_after = 0 "
                            "WHERE id = ? AND status = ?", (prompt, eng.QUEUED, tid, task["status"]))
        self.notice(f"{prefix} — воркеру поручен один повтор запуска для {head[:8]}. {pull['html_url']}/checks")

    def start_task(self, number: int, issue: dict) -> None:
        task = self.db.execute("SELECT * FROM tasks WHERE phase_six_issue = ?", (number,)).fetchone()
        if task:
            if task["status"] in (eng.MERGING, eng.RUNNING, eng.STALLED):
                notice = self.state()["notice"] or ""
                if task["status"] in (eng.RUNNING, eng.MERGING) and notice and not notice.startswith(
                        ("Проверки PR #", "Автомерж PR #")):
                    with self.db:
                        self.db.execute("UPDATE phase_six SET notice = NULL WHERE id = 1")
                self.watch_checks(number, task, issue)
                if task["status"] == eng.STALLED and not (self.state()["notice"] or "").startswith("Проверки PR #"):
                    self.notice(f"Очередь фазы 6 ждёт решения. {eng.task_label(task)} — {eng.task_status_line(task)}.")
            elif task["status"] not in WAITING_STATES:
                self.reset_merge_wait(number)
                self.notice(f"Очередь фазы 6 ждёт решения. {eng.task_label(task)} — {eng.task_status_line(task)}.")
            return
        if {label["name"] for label in issue.get("labels", [])} & BLOCKING_LABELS:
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
            f"Целевая ветка этой фазы — {PHASE_SIX_RELEASE}. Создай ветку от неё и укажи её базой PR. "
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

    def record_result(self, number: int, issue: dict, results: dict) -> None:
        if not completed(issue):
            self.notice(f"Очередь фазы 6 остановилась на #{number}. Задача закрыта без отметки о выполнении.")
            return

        candidates = [p for p in self.candidate_pulls(number) if p.get("merged_at") and closes_issue(p, number)]
        if len(candidates) != 1:
            self.notice(f"Для #{number} нужен один подтверждённый влитый PR с закрывающей ссылкой.")
            return
        pull = candidates[0]
        revision = pull["head"]["sha"]
        base = pull["base"]["ref"]
        if not re.fullmatch(r"realese-\d{4}\.\d{2}\.[1-9]\d?", base):
            self.notice(f"Очередь фазы 6 ожидает интеграцию #{pull['number']} в недельную ветку.")
            return
        checks = self.integration.green_check(pull)
        if not checks:
            self.notice(f"Очередь фазы 6 ожидает зелёные проверки PR #{pull['number']} на коммите {revision[:8]}.")
            return
        active, tip = self.integration.active_release()
        merged = pull.get("merge_commit_sha")
        if not merged or not self.gh.contains_revision(tip, merged):
            self.notice(f"Очередь фазы 6 ожидает включения PR #{pull['number']} в {active}.")
            return
        results[str(number)] = {"pr": pull["number"], "check": checks["html_url"],
                                "branch": active, "merge": merged}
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

    def finish(self, results: dict) -> None:
        outstanding = self.unfinished_storage() + [
            n for n in (1443, STORAGE_PARENT, PHASE_PARENT) if not completed(self.gh.issue(n))
        ]
        if outstanding:
            self.notice("Приёмка записана. Очередь ждёт закрытия " + ", ".join(f"#{n}" for n in outstanding) + ".")
            return
        lines = [f"Фаза 6 завершена. Подтверждено задач после запуска — {len(results)}."]
        lines.extend(f"#{n} → https://github.com/{self.gh.repo}/pull/{results[str(n)]['pr']}" for n in ISSUES)
        lines.extend((f"Итог приёмки https://github.com/{self.gh.repo}/pull/{results['1447']['pr']}",
                      f"Фаза хранения https://github.com/{self.gh.repo}/issues/{PHASE_PARENT}"))
        if self.engine.tg.send("\n".join(lines)):
            with self.db:
                self.db.execute("UPDATE phase_six SET status = 'complete', notice = NULL WHERE id = 1")
