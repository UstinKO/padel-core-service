import json
from pathlib import Path
from tempfile import TemporaryDirectory
from types import SimpleNamespace
import unittest
from unittest.mock import patch

from codex_executor import ExecutionDetails
import engine as eng
from phase_six import ISSUES, PhaseSix
import relay


def issue(number, done=False):
    return {"number": number, "state": "closed" if done else "open",
            "state_reason": "completed" if done else None, "milestone": {"number": 6}}


def run(run_id, sha="release", status="completed", conclusion="success", updated=None):
    return {"id": run_id, "head_sha": sha, "head_branch": "master", "status": status, "conclusion": conclusion,
            "updated_at": updated or f"2026-12-01T10:{run_id:02}:00Z", "html_url": f"https://github.test/runs/{run_id}"}


class GitHub:
    repo = "UstinKO/padel-core-service"

    def __init__(self):
        self.issues = {n: issue(n) for n in (*ISSUES, 1051, 1443, 1446)}
        self.dependencies = {}
        self.pulls = {}
        self.related_pulls = {}
        self.pull_details = {}
        self.checks = {}
        self.runs = [run(10)]
        self.halt = []
        self.docs_only = set()
        self.included = set()

    def issue(self, number):
        return self.issues[number]

    def issue_dependencies(self, number):
        return [self.issue(n) for n in self.dependencies.get(number, [])]

    def sub_issues(self, number):
        assert number == 1446
        return [self.issue(n) for n in ISSUES if n != 1447]

    def feature_pulls(self, number):
        return self.pulls.get(number, [])

    def prs_closing(self, number):
        return self.related_pulls.get(number, [])

    def pull(self, number):
        if number in self.pull_details:
            return self.pull_details[number]
        return next(pr for prs in self.related_pulls.values() for pr in prs if pr["number"] == number)

    def pr_check(self, sha):
        return self.checks.get(sha)

    def needs_deploy(self, number):
        return number not in self.docs_only

    def halt_issues(self):
        return self.halt

    def contains_revision(self, tip, revision):
        return tip == "release-tip" and revision in self.included

    def deploy_runs(self):
        return self.runs

    def merge(self, number, continuation=False):
        pr = number + 100
        sha = f"pr-head-{number}"
        merge_sha = f"merge-{number}"
        self.issues[number] = issue(number, done=True)
        head = f"feature/LFPT-{number}" + ("-continuation" if continuation else "")
        pulls = self.related_pulls if continuation else self.pulls
        pulls[number] = [{"number": pr, "state": "closed", "merged_at": "2026-12-01T10:00:00Z",
                          "base": {"ref": "realese-2026.12.14"}, "body": f"Closes #{number}",
                          "head": {"sha": sha, "ref": head}, "merge_commit_sha": merge_sha}]
        return pr, sha, merge_sha


class PhaseSixTest(unittest.TestCase):
    def setUp(self):
        self.tmp = TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.db_path = str(Path(self.tmp.name) / "engine.db")
        self.sent = []
        self.edits = []
        self.launched = []
        self.paused = False
        self.gh = GitHub()
        self.open_engine()

    def open_engine(self):
        self.store = eng.Store(self.db_path)
        self.addCleanup(self.store.db.close)
        telegram = eng.Telegram(send=self.send, edit=self.edit)
        self.engine = eng.Engine(eng.EngineConfig(repo=self.gh.repo, max_parallel=1), self.store, telegram,
                                 self.gh, fire=self.fire, is_paused=lambda: self.paused)
        self.phase = PhaseSix(self.engine)
        self.phase.integration.active_release = lambda: ("realese-2026.12.14", "release-tip")
        self.phase.integration.green_check = self.green_check

    def green_check(self, pull):
        check = self.gh.pr_check(pull["head"]["sha"])
        return check if check and check["head_sha"] == pull["head"]["sha"] and check["conclusion"] == "success" else None

    def send(self, message, **_kw):
        self.sent.append(message)
        return 800 + len(self.sent)

    def edit(self, _id, text, **_kw):
        self.edits.append(text)
        return True

    def fire(self, prompt):
        self.launched.append(prompt)
        return "ok", {}, None

    def tick(self):
        self.phase.next_poll = 0
        self.phase.tick()

    def task_id(self, number):
        row = self.store.db.execute("SELECT id FROM tasks WHERE phase_six_issue = ?", (number,)).fetchone()
        return row["id"] if row else None

    def test_requires_activation_and_reuses_the_same_card_across_restart(self):
        self.tick()
        self.assertEqual(self.launched, [])
        self.phase.command("start")
        self.tick()
        self.assertIn("issue #1615", self.launched[0])
        task_id = self.task_id(1615)
        self.open_engine()
        self.phase.command("start")
        self.tick()
        self.assertEqual(self.task_id(1615), task_id)
        self.assertEqual(len(self.launched), 1)
        self.assertIsNone(self.task_id(1616))

    def test_application_deploy_is_independent_of_phase_queue(self):
        self.phase.command("start")
        self.gh.deploy_runs = lambda: self.fail("Очередь запросила выкладку приложения")
        self.tick()
        self.assertIn("issue #1615", self.launched[0])

    def test_advances_only_after_exact_head_and_merge_in_active_branch(self):
        self.phase.command("start")
        self.tick()
        pr, sha, merge_sha = self.gh.merge(1615)
        task = self.store.get(self.task_id(1615))
        snapshot = eng.Snapshot([], [
            eng.PrInfo(number=pr, title="Проверка", url="https://github.test/pr", labels=set(),
                       state="merged", closes={1615}, deploy="success")
        ])
        self.engine._apply(task, snapshot)
        self.assertEqual(self.store.get(task["id"])["status"], eng.MERGING)
        self.gh.checks[sha] = run(11, "other")
        self.tick()
        self.assertIn(f"проверки PR #{pr}", self.sent[-1])
        self.gh.checks[sha] = run(11, sha)
        self.tick()
        self.assertIn("включения PR", self.sent[-1])
        self.gh.included.add(merge_sha)
        self.tick()
        self.assertEqual(len(self.launched), 1)
        self.assertEqual(self.store.get(task["id"])["status"], eng.DONE)
        self.tick()
        self.assertIn("issue #1616", self.launched[1])
        self.assertEqual(json.loads(self.phase.state()["results"])["1615"]["pr"], pr)

    def test_confirmed_merge_from_continuation_branch_releases_next_issue(self):
        self.phase.command("start")
        with self.store.db:
            self.store.db.execute("UPDATE phase_six SET results = ?", (json.dumps({"1615": {"pr": 1648}}),))
        self.tick()
        card = self.task_id(1616)
        pr, sha, release_sha = self.gh.merge(1616, continuation=True)
        self.assertEqual(self.gh.feature_pulls(1616), [])
        self.tick()
        self.assertIn(f"проверки PR #{pr}", self.sent[-1])
        self.gh.checks[sha] = run(11, sha)
        self.gh.included.add("other-merge")
        self.tick()
        self.assertIn("включения PR", self.sent[-1])
        self.assertIsNone(self.task_id(1617))
        self.gh.included.add(release_sha)
        self.tick()
        self.assertEqual(self.store.get(card)["status"], eng.DONE)
        self.assertEqual(json.loads(self.phase.state()["results"])["1616"]["pr"], pr)
        self.tick()
        self.assertIn("issue #1617", self.launched[1])

    def test_candidate_pulls_deduplicate_and_check_current_base_and_closing_link(self):
        pr, _, _ = self.gh.merge(1615)
        canonical = self.gh.feature_pulls(1615)[0]
        self.gh.related_pulls[1615] = [
            canonical,
            dict(canonical, number=98, base={"ref": "feature/parent"}),
            dict(canonical, number=99),
        ]
        self.gh.pull_details[99] = dict(canonical, number=99, body="Упоминает #1615")
        self.assertEqual([p["number"] for p in self.phase.candidate_pulls(1615)], [pr])

        self.gh.related_pulls[1615].append(dict(canonical, number=100))
        self.phase.command("start")
        self.tick()
        self.assertEqual(json.loads(self.phase.state()["results"]), {})
        self.assertIn("один подтверждённый влитый PR", self.sent[-1])

    def test_open_linked_pr_blocks_a_duplicate_card(self):
        self.phase.command("start")
        self.gh.related_pulls[1615] = [{
            "number": 45, "state": "open", "base": {"ref": "master"},
            "body": "Fixes #1615", "head": {"ref": "feature/LFPT-1615-continuation"},
        }]
        self.tick()
        self.assertIn("ожидает существующий PR", self.sent[-1])
        self.assertIsNone(self.task_id(1615))
        self.assertEqual(self.launched, [])

    def test_pending_card_respects_pause_and_changes_before_launch(self):
        ordinary = self.engine.submit("architect", "Тест", "Другое задание")
        self.phase.command("start")
        self.tick()
        queued = self.task_id(1615)
        self.assertEqual(self.store.get(queued)["status"], eng.QUEUED)
        self.phase.command("pause")
        self.store.update(ordinary, status=eng.DONE)
        self.open_engine()
        self.engine.tick(force_github=False)
        self.assertEqual(len(self.launched), 1)
        self.phase.command("start")
        self.gh.dependencies[1615] = [1446]
        self.engine.tick(force_github=False)
        self.assertEqual(len(self.launched), 1)
        self.gh.issues[1446] = issue(1446, done=True)
        self.gh.pulls[1615] = [{"number": 1, "state": "open"}]
        self.engine.tick(force_github=False)
        self.assertEqual(len(self.launched), 1)
        self.gh.pulls[1615] = []
        self.gh.halt = [issue(77)]
        self.engine.tick(force_github=False)
        self.assertEqual(len(self.launched), 1)
        self.gh.halt = []
        self.engine.tick(force_github=False)
        self.assertEqual(self.task_id(1615), queued)
        self.assertEqual(len(self.launched), 2)

    def configure_executor(self):
        self.engine.execution_status = lambda key: self.executions.get(key, ("failed", ExecutionDetails()))[0]
        self.engine.execution_details = lambda key: self.executions.get(key, ("failed", ExecutionDetails()))[1]
        self.engine.launch_phase_six = self.launch_phase_six

    def launch_phase_six(self, prompt, key, previous):
        if key not in self.executions:
            self.launched.append((prompt, key, previous))
            self.executions[key] = "running", ExecutionDetails(activity_at=self.engine.now())
        return "ok", {"execution_id": key}, None

    def test_existing_timeout_retries_once_with_same_card_across_restart(self):
        self.phase.command("start")
        with self.store.db:
            self.store.db.execute("UPDATE phase_six SET results = ?", (json.dumps({"1615": {"pr": 1648}}),))
        self.executions = {"old": ("failed", ExecutionDetails(timed_out=True, resumable=True))}
        self.configure_executor()
        self.store.add_task(6320, "architect", "Тест", "Задача GitHub #1616", 1, 1616)
        self.store.update(6320, status=eng.FAILED, execution_id="old", fired_at=1, note=eng.WORKER_FAILED)
        self.phase.command("pause")
        self.engine.tick(force_github=False)
        self.assertEqual(self.launched, [])
        self.assertEqual(self.store.get(6320)["timeout_retry"], eng.TIMEOUT_RETRY_QUEUED)

        self.open_engine()
        self.configure_executor()
        self.phase.command("start")
        self.engine.tick(force_github=False)
        self.assertEqual(self.task_id(1616), 6320)
        self.assertEqual(len(self.launched), 1)
        _, execution, previous = self.launched[0]
        self.assertEqual(previous, "old")
        self.assertIn("GitHub #1616 (карточка #6320)", self.sent[-1])
        self.assertIn("Последняя активность", self.edits[-1])
        self.assertIn("GitHub #1616 (карточка #6320)", self.phase.command("status"))
        self.executions[execution] = "failed", ExecutionDetails(timed_out=True, resumable=True)
        self.engine.tick(force_github=False)
        self.engine.tick(force_github=False)
        self.assertEqual(len(self.launched), 1)
        self.assertEqual(self.store.get(6320)["status"], eng.FAILED)
        self.assertIn("Автоматическая попытка исчерпана", self.sent[-1])
        self.assertEqual(sum("Автоматическая попытка исчерпана" in text for text in self.sent), 1)

    def test_timeout_retry_waits_for_current_issue_and_pr_checks(self):
        self.phase.command("start")
        self.executions = {}
        self.configure_executor()
        self.tick()
        card = self.task_id(1615)
        _, previous, _ = self.launched[0]
        self.executions[previous] = "failed", ExecutionDetails(timed_out=True, resumable=True)
        self.gh.issues[1615]["labels"] = [{"name": eng.L_NEEDS_INPUT}]
        self.engine.tick(force_github=False)
        self.assertEqual(len(self.launched), 1)
        self.gh.issues[1615]["labels"] = []
        self.gh.related_pulls[1615] = [{"number": 45, "state": "open", "head": {"sha": "head"},
                                      "base": {"ref": "master"}, "body": "Closes #1615"}]
        self.gh.checks["head"] = run(11, "head", conclusion="failure")
        self.engine.tick(force_github=False)
        self.assertEqual(len(self.launched), 1)
        self.assertIn("PR #45", self.sent[-1])
        self.gh.checks["head"] = run(12, "head")
        self.gh.related_pulls[1615][0]["labels"] = [{"name": eng.READY}]
        self.engine.tick(force_github=False)
        self.assertEqual(len(self.launched), 1)
        self.gh.related_pulls[1615][0]["labels"] = []
        self.engine.tick(force_github=False)
        self.assertEqual(len(self.launched), 2)
        self.assertEqual(self.task_id(1615), card)
        self.assertEqual(self.launched[-1][-1], previous)

    def test_missing_ci_reuses_card_once_per_head_and_reports_an_unstarted_retry(self):
        self.phase.command("start")
        self.tick()
        card = self.task_id(1615)
        self.store.update(card, status=eng.MERGING)
        pull = {"number": 45, "state": "open", "draft": False, "labels": [{"name": "pipeline"}],
                "body": "Closes #1615", "base": {"ref": "realese-2026.12.14"}, "html_url": "https://github.test/45",
                "head": {"sha": "abc", "repo": {"full_name": self.gh.repo}}}
        self.gh.related_pulls[1615] = [pull]
        self.phase.integration.has_no_jobs = lambda _: True
        self.engine.now = lambda: 1000
        self.tick()
        self.assertIn("не получили заданий", self.sent[-1])
        self.open_engine()
        self.engine.now = lambda: 1901
        self.phase.integration.has_no_jobs = lambda _: True
        self.tick()
        self.assertEqual(self.store.get(card)["status"], eng.QUEUED)
        self.assertIn("phase6-ci-recovery: abc", self.store.get(card)["next_text"])
        self.store.update(card, status=eng.MERGING)
        self.engine.now = lambda: 2802
        self.tick()
        self.assertIn("Требуется внимание", self.sent[-1])
        self.assertEqual(self.store.get(card)["status"], eng.MERGING)
        self.phase.integration.has_no_jobs = lambda _: False
        self.tick()
        self.assertIsNone(self.phase.state()["notice"])
        self.assertIsNone(self.task_id(1616))

    def ready_merge(self):
        self.phase.command("start")
        self.tick()
        card = self.task_id(1615)
        self.store.update(card, status=eng.MERGING)
        pull = {"number": 45, "state": "open", "draft": False, "mergeable": True,
                "labels": [{"name": "pipeline"}, {"name": eng.READY}], "body": "Closes #1615",
                "base": {"ref": "realese-2026.12.14"}, "html_url": "https://github.test/45",
                "head": {"sha": "abc", "repo": {"full_name": self.gh.repo}}}
        self.gh.related_pulls[1615] = [pull]
        self.gh.checks["abc"] = run(11, "abc")
        self.phase.integration.has_no_jobs = lambda _: False
        self.phase.integration.merge_busy = lambda: False
        self.engine.now = lambda: 1000
        return card, pull

    def test_ready_pull_for_other_week_is_retargeted_once_in_its_existing_card(self):
        card, pull = self.ready_merge()
        pull["base"]["ref"] = "realese-2026.12.7"
        self.tick()
        task = self.store.get(card)
        self.assertEqual(task["status"], eng.QUEUED)
        self.assertIn("существующем PR #45", task["next_text"])
        self.assertIn("согласованная цель realese-2026.12.14", task["next_text"])
        self.store.update(card, status=eng.MERGING)
        self.open_engine()
        self.tick()
        self.assertEqual(self.store.get(card)["status"], eng.MERGING)
        self.assertIsNone(self.task_id(1616))

    def test_green_pr_with_lost_merge_signal_reuses_card_once_across_restart(self):
        card, pull = self.ready_merge()
        self.phase.notice("Очередь фазы 6 ждёт решения. Конфликт при вливании.")
        self.tick()
        self.assertIsNone(self.phase.state()["notice"])
        self.engine.now = lambda: 1899
        self.tick()
        self.assertEqual(self.store.get(card)["status"], eng.MERGING)
        self.open_engine()
        self.phase.integration.has_no_jobs = lambda _: False
        self.phase.integration.merge_busy = lambda: False
        self.engine.now = lambda: 1900
        self.tick()
        self.assertEqual(self.store.get(card)["status"], eng.QUEUED)
        self.assertIn("phase6-merge-recovery: abc realese-2026.12.14 release-tip", self.store.get(card)["next_text"])
        self.engine.tick(force_github=False)
        self.assertEqual(self.launched[-1], self.store.get(card)["next_text"])
        self.store.update(card, status=eng.MERGING)
        self.open_engine()
        self.phase.integration.has_no_jobs = lambda _: False
        self.phase.integration.merge_busy = lambda: False
        self.engine.now = lambda: 2801
        self.tick()
        self.assertIn("Требуется внимание", self.sent[-1])
        self.assertEqual(self.store.get(card)["status"], eng.MERGING)
        self.assertIsNone(self.task_id(1616))
        pull["head"]["sha"] = "def"
        self.gh.checks["def"] = run(12, "def")
        self.tick()
        self.assertEqual(self.store.get(card)["status"], eng.MERGING)
        self.engine.now = lambda: 3702
        self.tick()
        self.assertIn("phase6-merge-recovery: def", self.store.get(card)["next_text"])

    def test_merge_wait_respects_active_run_base_pause_dependencies_and_checks(self):
        card, pull = self.ready_merge()
        self.tick()
        self.engine.now = lambda: 2000
        self.phase.integration.merge_busy = lambda: True
        self.tick()
        self.phase.integration.merge_busy = lambda: False
        self.phase.integration.active_release = lambda: ("realese-2026.12.14", "new-tip")
        self.tick()
        self.engine.now = lambda: 3000
        self.paused = True
        self.tick()
        self.assertEqual(self.store.get(card)["status"], eng.MERGING)
        self.paused = False
        self.gh.dependencies[1615] = [1616]
        self.tick()
        self.assertEqual(self.store.get(card)["status"], eng.MERGING)
        self.gh.dependencies[1615] = []
        self.gh.checks["abc"] = run(12, "abc", conclusion="failure")
        self.tick()
        self.assertEqual(self.store.get(card)["status"], eng.MERGING)
        self.gh.checks["abc"] = run(13, "abc")
        pull["labels"].append({"name": eng.L_CONFLICT})
        self.tick()
        self.assertEqual(self.store.get(card)["status"], eng.MERGING)
        pull["labels"].pop()
        self.tick()
        self.assertEqual(self.store.get(card)["status"], eng.MERGING)
        self.engine.now = lambda: 3900
        self.tick()
        self.assertIn("phase6-merge-recovery: abc realese-2026.12.14 new-tip", self.store.get(card)["next_text"])

    def test_running_worker_does_not_stall_without_a_github_snapshot(self):
        self.phase.command("start")
        self.executions = {}
        self.configure_executor()
        self.tick()
        card = self.task_id(1615)
        self.engine.now = lambda: 1700000000
        self.store.update(card, fired_at=1, progress_at=1)
        self.engine._apply(self.store.get(card), eng.Snapshot([], []))
        self.assertEqual(self.store.get(card)["status"], eng.RUNNING)

    def test_timeout_without_saved_work_is_reported_without_relaunch(self):
        self.phase.command("start")
        self.executions = {}
        self.configure_executor()
        self.tick()
        card = self.task_id(1615)
        _, previous, _ = self.launched[0]
        self.executions[previous] = "failed", ExecutionDetails(timed_out=True)
        self.engine.tick(force_github=False)
        self.assertEqual(self.store.get(card)["status"], eng.FAILED)
        self.assertIn("Рабочая копия для продолжения недоступна", self.sent[-1])
        self.assertEqual(len(self.launched), 1)

    def test_existing_dispatched_execution_is_reconciled_before_launch_gates(self):
        self.phase.command("start")
        self.executions = {"durable": ("running", ExecutionDetails())}
        self.configure_executor()
        self.store.add_task(6320, "architect", "Тест", "Задача GitHub #1615", 1, 1615)
        self.store.update(6320, launch_key="durable")
        self.gh.pulls[1615] = [{"number": 45, "state": "open"}]
        self.phase.command("pause")
        self.engine.tick(force_github=False)
        task = self.store.get(6320)
        self.assertEqual(task["status"], eng.RUNNING)
        self.assertEqual(task["execution_id"], "durable")
        self.assertEqual(self.launched, [])

    def test_existing_failed_execution_is_reported_without_relaunch(self):
        self.phase.command("start")
        self.executions = {"durable": ("failed", ExecutionDetails(recorded=True))}
        self.configure_executor()
        self.store.add_task(6320, "architect", "Тест", "Задача GitHub #1615", 1, 1615)
        self.store.update(6320, launch_key="durable")
        self.gh.pulls[1615] = [{"number": 45, "state": "open"}]
        self.engine.tick(force_github=False)
        task = self.store.get(6320)
        self.assertEqual(task["status"], eng.FAILED)
        self.assertEqual(task["execution_id"], "durable")
        self.assertEqual(self.launched, [])

    def test_queued_retry_delivers_github_question_and_preserves_checkout_on_reply(self):
        self.phase.command("start")
        self.executions = {}
        self.configure_executor()
        self.tick()
        card = self.task_id(1615)
        _, previous, _ = self.launched[0]
        self.executions[previous] = "failed", ExecutionDetails(timed_out=True, resumable=True)
        self.gh.issues[1615]["labels"] = [{"name": eng.L_NEEDS_INPUT}]
        self.engine.tick(force_github=False)
        snap = eng.Snapshot([
            eng.IssueInfo(1615, "Проверка", {eng.L_NEEDS_INPUT}, "open",
                          [(91, f"{eng.QUESTIONS_MARKER} Вопрос")])
        ], [])
        self.engine._apply(self.store.get(card), snap)
        self.assertEqual(self.store.get(card)["status"], eng.NEEDS_INPUT)
        self.assertIn("Вопрос", self.sent[-1])
        self.engine.continue_task(card, "architect", "Тест", "Ответ", 6330)
        self.assertEqual(len(self.launched), 2)
        self.assertIn("Ответ", self.launched[-1][0])
        self.assertEqual(self.launched[-1][-1], previous)

    def test_green_pr_nudge_cannot_bypass_timeout_recovery(self):
        self.phase.command("start")
        self.executions = {}
        self.configure_executor()
        self.tick()
        card = self.task_id(1615)
        _, previous, _ = self.launched[0]
        self.executions[previous] = "failed", ExecutionDetails(timed_out=True, resumable=True)
        snap = eng.Snapshot([eng.IssueInfo(1615, "Проверка", set(), "open")], [
            eng.PrInfo(number=45, title="Проверка", url="https://github.test/pr/45", labels=set(),
                       state="open", closes={1615}, checks="success")
        ])
        self.store.update(card, snapshot_key=snap.key(), progress_at=1)
        self.engine._apply(self.store.get(card), snap)
        self.assertNotEqual(self.store.get(card)["status"], eng.QUEUED)
        self.gh.issues[1615]["labels"] = [{"name": eng.L_NEEDS_INPUT}]
        self.engine.tick(force_github=False)
        self.assertEqual(self.store.get(card)["timeout_retry"], eng.TIMEOUT_RETRY_QUEUED)
        self.assertEqual(len(self.launched), 1)

    def test_final_report_waits_for_acceptance_and_parent_closure(self):
        self.phase.command("start")
        results = {str(n): {"pr": n + 100} for n in ISSUES if n != 1447}
        with self.store.db:
            self.store.db.execute("UPDATE phase_six SET results = ?", (json.dumps(results),))
        for n in (*ISSUES, 1443, 1446):
            if n != 1447:
                self.gh.issues[n] = issue(n, done=True)
        pr, sha, merged = self.gh.merge(1447)
        self.gh.included.add(merged)
        self.gh.checks[sha] = run(11, sha)
        self.gh.docs_only.add(pr)
        self.tick()
        self.tick()
        self.assertIn("#1051", self.sent[-1])
        self.assertEqual(self.phase.state()["status"], "running")
        self.gh.issues[1051] = issue(1051, done=True)
        self.tick()
        self.assertIn(f"#1447 → https://github.com/{self.gh.repo}/pull/{pr}", self.sent[-1])
        self.assertIn("Итог приёмки", self.sent[-1])
        count = len(self.sent)
        self.open_engine()
        self.assertIn("завершена", self.phase.command("start"))
        self.tick()
        self.assertEqual(len(self.sent), count)

    def test_only_architect_in_allowed_topic_can_start_phase(self):
        cfg = SimpleNamespace(allowed_chat_id=11, allowed_thread_id=12, architect_user_id=13, customer_user_ids={14})
        message = {"chat": {"id": 11}, "message_thread_id": 12, "from": {"id": 14}, "text": "/phase6_start"}
        with patch.object(relay, "send_telegram_message") as send:
            relay.handle_message(cfg, self.engine, {}, message, self.phase)
            relay.handle_message(cfg, self.engine, {}, dict(message, **{"from": {"id": 13}, "message_thread_id": 99}), self.phase)
            send.assert_not_called()
            self.assertIsNone(self.phase.state())
            relay.handle_message(cfg, self.engine, {}, dict(message, **{"from": {"id": 13}}), self.phase)
            send.assert_called_once()
            self.assertEqual(self.phase.state()["status"], "running")


if __name__ == "__main__":
    unittest.main()
