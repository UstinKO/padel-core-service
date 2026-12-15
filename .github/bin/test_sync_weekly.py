from datetime import date
import subprocess
import unittest
from unittest.mock import patch

from ci_reuse import BROWSER_WORKFLOW
import sync_weekly as weekly
from test_ci_scoped_evidence import BASE, CANDIDATE, HEAD, PR, direct_run, successful_jobs


FRIDAY = date(2026, 12, 4)
SOURCE = "realese-2026.12.7"
TARGET = "realese-2026.12.14"
STAGING = f"sync/weekly/{TARGET}"
REPO = "owner/repo"


def ref(name, sha):
    return {"ref": "refs/heads/" + name, "object": {"sha": sha}}


class WeeklyTest(unittest.TestCase):
    def test_calendar_keeps_weekend_pair_until_next_friday(self):
        for day in range(4, 11):
            self.assertEqual(weekly.weekly_pair(date(2026, 12, day)), (SOURCE, TARGET))
        self.assertEqual(weekly.weekly_pair(date(2026, 12, 11)), (TARGET, "realese-2026.12.21"))
        self.assertEqual(weekly.weekly_pair(FRIDAY, "realese-2026.12.28"), ("realese-2026.12.28", "realese-2027.01.4"))
        for invalid in ("master", "hotfix-2026.12.7.1", "realese-2026.12.8", "realese-2026.12.07"):
            with self.subTest(source=invalid), self.assertRaises(ValueError):
                weekly.sync(FRIDAY, invalid)

    def test_creation_retry_keeps_concurrent_target_and_missing_source_fails(self):
        with patch.object(weekly, "api", side_effect=[[], None]) as api, self.assertRaisesRegex(ValueError, "отсутствует"):
            weekly.sync(FRIDAY)
        self.assertEqual(api.call_count, 1)
        refs = [ref(SOURCE, "source")]
        with patch.object(weekly, "api", side_effect=[refs, None]) as api:
            weekly.sync(FRIDAY)
        self.assertEqual(api.call_args.args, ("git/refs", "-f", f"ref=refs/heads/{TARGET}", "-f", "sha=source"))
        race = subprocess.CalledProcessError(1, ["gh"])
        with patch.object(weekly, "api", side_effect=[refs, race, [ref(TARGET, "newer")], {"status": "behind"}]) as api:
            weekly.sync(FRIDAY)
        self.assertEqual(api.call_args.args, ("compare/newer...source",))

    def test_preview_and_repeat_never_write_and_late_commits_fast_forward_once(self):
        refs = [ref(SOURCE, "late"), ref(TARGET, "previous")]
        for status in ("ahead", "behind", "diverged"):
            with self.subTest(status=status), patch.object(weekly, "api", side_effect=[
                    refs, {"status": status, "ahead_by": 2, "behind_by": 1}]) as api:
                weekly.sync(FRIDAY, dry_run=True)
                self.assertTrue(all(len(c.args) == 1 for c in api.call_args_list))
        with patch.object(weekly, "api", side_effect=[refs, {"status": "ahead", "ahead_by": 2, "behind_by": 0},
                                                     None, [ref(SOURCE, "late"), ref(TARGET, "late")]]) as api:
            weekly.sync(FRIDAY)
            weekly.sync(FRIDAY)
        writes = [c.args for c in api.call_args_list if len(c.args) > 1]
        self.assertEqual(writes, [(f"git/refs/heads/{TARGET}", "-X", "PATCH", "-f", "sha=late", "-F", "force=false")])

    def test_divergence_opens_one_pr_and_updates_its_head_with_later_source(self):
        opened = {"number": 41, "html_url": "PR", "head": {"repo": {"full_name": REPO}}}
        with patch.object(weekly, "api", side_effect=[[], None, {"full_name": REPO}, [], opened]) as api:
            weekly.sync_diverged(SOURCE, "late", TARGET, "independent", False)
        self.assertIn(f"ref=refs/heads/{STAGING}", api.call_args_list[1].args)
        self.assertIn(f"base={TARGET}", api.call_args.args)
        self.assertIn(f"head={STAGING}", api.call_args.args)
        with patch.object(weekly, "api", side_effect=[[ref(STAGING, "late")], {"status": "ahead"}, None,
                                                     {"full_name": REPO}, [opened], opened, None]) as api, \
                patch.object(weekly, "checked_merge", return_value="tested"):
            weekly.sync_diverged(SOURCE, "later", TARGET, "independent", False)
        self.assertIn(f"git/refs/heads/{STAGING}", api.call_args_list[2].args)
        self.assertEqual(api.call_args.args, (f"git/refs/heads/{TARGET}", "-X", "PATCH", "-f", "sha=tested", "-F", "force=false"))
        self.assertNotIn("pulls", [c.args[0] for c in api.call_args_list])

    def test_checked_candidate_requires_matching_pr_ci_build_and_parents(self):
        sha = "a" * 40
        repo = {"full_name": REPO}
        pull = {"number": 41, "state": "open", "draft": False, "mergeable": True, "mergeable_state": "clean", "merge_commit_sha": sha,
                "base": {"ref": TARGET, "sha": "base", "repo": repo}, "head": {"ref": STAGING, "sha": "head", "repo": repo}}
        workflow = {"sha": sha, "ref": "refs/pull/41/merge", "path": f"{REPO}/{BROWSER_WORKFLOW}@{sha}"}
        run = {"id": 51, "head_sha": "head", "run_attempt": 2, "event": "pull_request", "repository": repo, "head_repository": repo,
               "path": ".github/workflows/pr-check.yml", "referenced_workflows": [workflow], "status": "completed", "conclusion": "success"}
        build = {"name": "build", "conclusion": "success"}
        first = {"sha": "base"}
        replies = [{"workflow_runs": [run]}, {"jobs": [build]}, {"parents": [first, {"sha": "head"}]}]

        def check():
            return weekly.checked_merge(pull, REPO, STAGING, "head", TARGET, "base")

        with patch.object(weekly, "api", side_effect=replies) as api:
            self.assertEqual(check(), sha)
            self.assertEqual(api.call_args_list[1].args, ("actions/runs/51/attempts/2/jobs?per_page=100",))
        for obj, change in [(pull, {"mergeable": False}), (pull, {"mergeable_state": "blocked"}), (pull["base"], {"ref": "master"}),
                            (pull["head"], {"repo": {"full_name": "fork/repo"}}),
                            (workflow, {"ref": "refs/pull/42/merge"}), (workflow, {"sha": "b" * 40}),
                            (run, {"conclusion": "failure"}), (build, {"conclusion": "skipped"}), (first, {"sha": "moved"})]:
            with self.subTest(change=change), patch.dict(obj, change), patch.object(weekly, "api", side_effect=replies) as api, \
                    patch.object(weekly, "latest_scoped", return_value=None), \
                    self.assertRaises(ValueError):
                check()
            self.assertTrue(all(len(c.args) == 1 for c in api.call_args_list))

    def test_scoped_candidate_validates_latest_attempt_and_both_parents(self):
        repo = {"full_name": REPO}
        pull = {"number": PR, "state": "open", "draft": False, "mergeable": True,
                "mergeable_state": "clean", "merge_commit_sha": CANDIDATE,
                "base": {"ref": TARGET, "sha": BASE, "repo": repo},
                "head": {"ref": STAGING, "sha": HEAD, "repo": repo}}
        runs = [{"workflow_runs": []}, {"workflow_runs": [direct_run()]}]
        with patch.object(weekly, "api", side_effect=[
                *runs, successful_jobs(), {"parents": [{"sha": BASE}, {"sha": HEAD}]}]) as api:
            self.assertEqual(weekly.checked_merge(pull, REPO, STAGING, HEAD, TARGET, BASE), CANDIDATE)
            self.assertIn("pr-scoped.yml", api.call_args_list[1].args[0])
        for jobs, parents in [
            (successful_jobs() | {"total_count": 3}, [BASE, HEAD]),
            (successful_jobs(), [HEAD, BASE]),
        ]:
            with patch.object(weekly, "api", side_effect=[
                    *runs, jobs, {"parents": [{"sha": sha} for sha in parents]}]), self.assertRaises(ValueError):
                weekly.checked_merge(pull, REPO, STAGING, HEAD, TARGET, BASE)
