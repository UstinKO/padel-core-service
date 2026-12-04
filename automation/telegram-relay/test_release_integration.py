import os
import unittest
from unittest.mock import Mock, patch

from engine import GitHub
from release_integration import ReleaseIntegration


class ReleaseIntegrationTest(unittest.TestCase):
    def setUp(self):
        self.gh = Mock(repo="test/repo")
        self.integration = ReleaseIntegration(self.gh)
        self.pull = {"number": 7, "head": {"sha": "abc", "ref": "feature/7"}, "base": {"ref": "weekly"}}
        self.run = {"id": 8, "run_attempt": 2, "status": "completed", "conclusion": "success",
                    "head_sha": "abc", "head_repository": {"full_name": "test/repo"}, "head_branch": "feature/7",
                    "pull_requests": [self.pull]}
        self.jobs = [{"name": name, "status": "completed", "conclusion": "success"}
                     for name in ("frontend", "backend", "browser-marketing", "build")]
        self.check = {"status": "completed", "conclusion": "success"}
        self.status = {"total_count": 0, "state": "pending"}
        self.data = {"actions/workflows/pr-check.yml/runs?event=pull_request&head_sha=abc&per_page=100":
                         {"workflow_runs": [self.run]},
                     "actions/runs/8/jobs?filter=latest&per_page=100": {"total_count": 4, "jobs": self.jobs},
                     "commits/abc/check-runs?filter=latest&per_page=100": {"total_count": 1, "check_runs": [self.check]},
                     "commits/abc/status?per_page=1": self.status}
        self.integration.get = self.data.__getitem__

    def test_closed_halt_returned_by_open_issue_index_does_not_hide_an_open_halt(self):
        github = GitHub("test", "test/repo")
        with patch.object(github, "_get", side_effect=[
                [{"number": 2, "state": "closed"}] * 100, [{"number": 3, "state": "open"}]]):
            self.assertEqual([x["number"] for x in github.halt_issues()], [3])
        with patch.object(github, "_get", return_value=[{"number": 2, "state": "closed"}]):
            self.assertEqual(github.halt_issues(), [])

    def test_requires_full_pr_check_and_remaining_checks(self):
        self.assertEqual(self.integration.green_check(self.pull), self.run)
        for obj, change in [(self.jobs[0], {"conclusion": "skipped"}), (self.check, {"status": "queued"}),
                            (self.check, {"conclusion": "failure"}), (self.status, {"total_count": 1}),
                            (self.run, {"conclusion": "cancelled"}), (self.run, {"pull_requests": []}),
                            (self.run, {"pull_requests": [dict(self.pull, number=9)]})]:
            with self.subTest(change=change), patch.dict(obj, change):
                self.assertIsNone(self.integration.green_check(self.pull))

    def test_merge_wait_checks_pending_workflows_and_dependencies_in_the_release(self):
        self.integration.get = lambda path: {"total_count": int("production-release.yml/runs?status=waiting&" in path)}
        self.assertTrue(self.integration.merge_busy())
        self.integration.get = lambda path: {"total_count": 0}
        self.assertFalse(self.integration.merge_busy())
        self.pull["body"] = "Closes #1\nDepends-On: #6 (бэкенд)"
        self.gh.pull.return_value = {"merged_at": None, "merge_commit_sha": "before-merge"}
        self.assertFalse(self.integration.dependencies_in_base(self.pull, "base"))
        self.gh.pull.return_value = {"merged_at": "today", "merge_commit_sha": "included"}
        self.gh.contains_revision.return_value = False
        self.assertFalse(self.integration.dependencies_in_base(self.pull, "base"))
        self.gh.contains_revision.return_value = True
        self.assertTrue(self.integration.dependencies_in_base(self.pull, "base"))
        self.gh.contains_revision.assert_called_with("base", "included")

    def test_reused_suites_keep_required_statuses_for_release_queue(self):
        for name in ("assemble", "automation", "frontend-tests", "backend-tests",
                     "browser-${{ matrix.group }}", "preview", "package"):
            self.jobs.append({"name": name, "status": "completed", "conclusion": "skipped"})
        self.data["actions/runs/8/jobs?filter=latest&per_page=100"]["total_count"] = len(self.jobs)
        self.assertEqual(self.integration.green_check(self.pull), self.run)
        build = next(job for job in self.jobs if job["name"] == "build")
        build["conclusion"] = "failure"
        self.assertIsNone(self.integration.green_check(self.pull))

    def test_empty_workflow_queue_is_distinct_from_an_actual_queued_job(self):
        self.run["status"] = "queued"
        path = "actions/runs/8/jobs?filter=latest&per_page=1"
        self.data[path] = {"total_count": 0, "jobs": []}
        self.assertTrue(self.integration.has_no_jobs(self.pull))
        self.data[path] = {"total_count": 1, "jobs": [{"status": "queued"}]}
        self.assertFalse(self.integration.has_no_jobs(self.pull))
        self.run["status"] = "completed"
        self.run["conclusion"] = "failure"
        self.assertFalse(self.integration.has_no_jobs(self.pull))

    def test_deleted_merged_branch_matches_same_repository_branch_and_sha(self):
        self.run["pull_requests"] = []
        self.pull["merged_at"] = "today"
        self.assertEqual(self.integration.green_check(self.pull), self.run)
        for change in ({"head_branch": "other"}, {"head_sha": "other"}, {"head_repository": {"full_name": "fork/repo"}}):
            with self.subTest(change=change), patch.dict(self.run, change):
                self.assertIsNone(self.integration.green_check(self.pull))

    def test_merge_workflow_can_check_head_while_its_own_job_runs(self):
        self.check.update(status="in_progress", details_url="https://github.com/test/repo/actions/runs/123/job/9")
        with patch.dict(os.environ, GITHUB_RUN_ID="123"):
            self.assertEqual(self.integration.green_check(self.pull), self.run)
        with patch.dict(os.environ, GITHUB_RUN_ID="124"):
            self.assertIsNone(self.integration.green_check(self.pull))
