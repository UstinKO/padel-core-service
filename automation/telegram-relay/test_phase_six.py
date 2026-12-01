import json
from pathlib import Path
from tempfile import TemporaryDirectory
from types import SimpleNamespace
import unittest
from unittest.mock import patch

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
        self.checks = {}
        self.runs = [run(10)]
        self.halt = []
        self.docs_only = set()

    def issue(self, number):
        return self.issues[number]

    def issue_dependencies(self, number):
        return [self.issue(n) for n in self.dependencies.get(number, [])]

    def sub_issues(self, number):
        assert number == 1446
        return [self.issue(n) for n in ISSUES if n != 1447]

    def feature_pulls(self, number):
        return self.pulls.get(number, [])

    def pr_check(self, sha):
        return self.checks.get(sha)

    def needs_deploy(self, number):
        return number not in self.docs_only

    def halt_issues(self):
        return self.halt

    def deploy_runs(self):
        return self.runs

    def merge(self, number):
        pr = number + 100
        sha = f"pr-head-{number}"
        merge_sha = f"merge-{number}"
        self.issues[number] = issue(number, done=True)
        self.pulls[number] = [{"number": pr, "state": "closed", "merged_at": "2026-12-01T10:00:00Z",
                               "body": f"Closes #{number}", "head": {"sha": sha}, "merge_commit_sha": merge_sha}]
        return pr, sha, merge_sha


class PhaseSixTest(unittest.TestCase):
    def setUp(self):
        self.tmp = TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.db_path = str(Path(self.tmp.name) / "engine.db")
        self.sent = []
        self.launched = []
        self.paused = False
        self.gh = GitHub()
        self.open_engine()

    def open_engine(self):
        self.store = eng.Store(self.db_path)
        self.addCleanup(self.store.db.close)
        telegram = eng.Telegram(send=self.send, edit=lambda *_args, **_kw: True)
        self.engine = eng.Engine(eng.EngineConfig(repo=self.gh.repo, max_parallel=1), self.store, telegram,
                                 self.gh, fire=self.fire, is_paused=lambda: self.paused)
        self.phase = PhaseSix(self.engine)

    def send(self, message, **_kw):
        self.sent.append(message)
        return 800 + len(self.sent)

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

    def test_blocks_on_any_active_deploy_and_failed_rerun(self):
        self.phase.command("start")
        self.gh.runs.append(run(5, status="in_progress", conclusion=None))
        self.tick()
        self.assertEqual(self.launched, [])
        self.gh.runs[1] = run(5, conclusion="failure", updated="2026-12-01T10:15:00Z")
        self.tick()
        self.assertEqual(self.launched, [])
        self.assertIn("ожидает успешного выпуска", self.sent[-1])
        self.gh.runs[1]["conclusion"] = "success"
        self.tick()
        self.assertEqual(len(self.launched), 1)

    def test_advances_only_after_exact_head_and_merge_release(self):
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
        self.assertIn(f"PR Check для #{pr}", self.sent[-1])
        self.gh.checks[sha] = run(11, sha)
        self.tick()
        self.assertIn(merge_sha[:8], self.sent[-1])
        self.gh.runs.append(run(12, merge_sha))
        self.tick()
        self.assertEqual(len(self.launched), 1)
        self.assertEqual(self.store.get(task["id"])["status"], eng.DONE)
        self.tick()
        self.assertIn("issue #1616", self.launched[1])
        self.assertEqual(json.loads(self.phase.state()["results"])["1615"]["pr"], pr)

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

    def test_final_report_waits_for_acceptance_and_parent_closure(self):
        self.phase.command("start")
        results = {str(n): {"pr": n + 100} for n in ISSUES if n != 1447}
        with self.store.db:
            self.store.db.execute("UPDATE phase_six SET results = ?", (json.dumps(results),))
        for n in (*ISSUES, 1443, 1446):
            if n != 1447:
                self.gh.issues[n] = issue(n, done=True)
        pr, sha, _ = self.gh.merge(1447)
        self.gh.checks[sha] = run(11, sha)
        self.gh.docs_only.add(pr)
        self.tick()
        self.tick()
        self.assertIn("#1051", self.sent[-1])
        self.assertEqual(self.phase.state()["status"], "running")
        self.gh.issues[1051] = issue(1051, done=True)
        self.tick()
        self.assertIn(f"#1447 → https://github.com/{self.gh.repo}/pull/{pr}", self.sent[-1])
        self.assertIn("Последний успешный выпуск", self.sent[-1])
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
