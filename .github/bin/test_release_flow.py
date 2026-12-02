import os
from datetime import date, datetime
import unittest
from unittest.mock import patch

import release_flow as flow


class CalendarTest(unittest.TestCase):
    def test_friday_cutover_and_monday_freeze(self):
        names = ["master", "realese-2026.12.7", "realese-2026.12.14", "realese-2026.12.21"]
        for day, expected in [(2, 7), (3, 7), (4, 14), (7, 14), (11, 21), (14, 21)]:
            with self.subTest(day=day):
                self.assertEqual(flow.active(names, date(2026, 12, day)), f"realese-2026.12.{expected}")
        self.assertEqual(flow.active(names[:2], date(2026, 12, 4)), names[1])
        self.assertEqual(flow.active(["realese-2027.01.4", "realese-2026.12.28"], date(2026, 12, 25)),
                         "realese-2027.01.4")

    def test_friday_forks_previous_train_once(self):
        friday = date(2026, 12, 4)
        with patch.object(flow, "active_branch", side_effect=["realese-2026.12.7", "realese-2026.12.14"]), \
                patch.object(flow, "tip", return_value="previous") as tip, patch.object(flow, "api") as api:
            self.assertEqual(flow.cut(friday), flow.cut(friday))
            tip.assert_called_once_with("realese-2026.12.7")
            api.assert_called_once_with("git/refs", "-f", "ref=refs/heads/realese-2026.12.14", "-f", "sha=previous")

    def test_exact_window_source_and_hotfix_number(self):
        now = datetime(2026, 12, 7, 13, 59, tzinfo=flow.MOSCOW)
        day = now.date()
        self.assertEqual(flow.source_version("realese-2026.12.7", now), (day, 0))
        for source in ["master", "feature/X", "realese-2026.12.14", "realese-2026.12.07", "hotfix-2026.12.7"]:
            with self.subTest(source=source), self.assertRaises(ValueError):
                flow.source_version(source, now)
        with self.assertRaises(ValueError):
            flow.source_version("realese-2026.12.7", now.replace(hour=14))
        self.assertEqual(flow.source_version("hotfix-2026.12.7.2", now.replace(hour=23)), (day, 2))
        released = {(day, 1): "a"}
        flow.validate_version((day, 2), released)
        for candidate in [(day, 0), (day, 1), (day, 3), (date(2026, 11, 30), 2)]:
            with self.subTest(candidate=candidate), self.assertRaises(ValueError):
                flow.validate_version(candidate, released)


class PromotionTest(unittest.TestCase):
    def setUp(self):
        self.now = datetime(2026, 12, 7, 10, tzinfo=flow.MOSCOW)
        self.source = "realese-2026.12.7"
        self.pull = {"number": 99, "draft": False, "state": "open", "base": {"ref": "master"},
                     "head": {"ref": self.source, "sha": "candidate", "repo": {"full_name": "owner/repo"}}}
        env = dict(GITHUB_REPOSITORY="owner/repo", GITHUB_REF_NAME="control", CONTROL_BRANCH="control", RELEASE_SOURCE=self.source,
                   RELEASE_REVISION="candidate", RELEASE_PR="99")
        self.enter(patch.dict(os.environ, env))

    def enter(self, patcher):
        self.addCleanup(patcher.stop)
        return patcher.start()

    def test_wrong_base_draft_fork_or_moved_ref_never_deploy(self):
        self.enter(patch.object(flow, "api", return_value=self.pull))
        for obj, key, value in [(self.pull, "draft", True), (self.pull["head"], "sha", "moved"),
                                (self.pull["base"], "ref", "other"), (self.pull["head"], "ref", "feature/X"),
                                (self.pull["head"]["repo"], "full_name", "fork/repo")]:
            with self.subTest(key=key), patch.dict(obj, {key: value}), self.assertRaises(ValueError):
                flow.release_inputs()

    def test_retry_after_deployment_only_records_the_same_sha(self):
        self.enter(patch.object(flow, "api", return_value=self.pull))
        self.enter(patch.object(flow, "check_halt"))
        self.enter(patch.object(flow, "tags", return_value={(self.now.date(), 0): "candidate"}))
        self.enter(patch.object(flow, "tip", return_value="master"))
        self.enter(patch.object(flow, "contains", return_value=True))
        self.assertTrue(flow.check_release(self.now.replace(day=8)))
        with patch.dict(self.pull["head"], {"sha": "other"}), self.assertRaises(ValueError):
            flow.check_release(self.now)

    def test_preparation_syncs_previous_release_and_dispatches_the_exact_sha(self):
        previous_day = date(2026, 11, 30)
        self.enter(patch.object(flow, "tags", return_value={(previous_day, 0): "production"}))
        self.enter(patch.object(flow, "check_halt"))
        self.enter(patch.object(flow, "tip", side_effect=["candidate", "master", "synchronized"]))
        self.enter(patch.object(flow, "contains", side_effect=[True, False, True]))
        api = self.enter(patch.object(flow, "api", side_effect=[None, {"default_branch": "realese-2026.12.14"}]))
        gh = self.enter(patch.object(flow, "gh", side_effect=['[{"number":99,"isCrossRepository":false}]', '']))
        flow.prepare(self.source, self.now)
        self.assertEqual(api.call_args_list[0].args, ("merges", "-f", "base=" + self.source, "-f", "head=master"))
        gh.assert_called_with("workflow", "run", "production-release.yml", "--ref", "realese-2026.12.14",
                              "-f", "source=" + self.source, "-f", "pr=99", "-f", "revision=synchronized")

    def test_already_shipped_release_does_not_dispatch_again(self):
        self.enter(patch.object(flow, "tags", return_value={(self.now.date(), 0): "candidate"}))
        self.enter(patch.object(flow, "tip", side_effect=["candidate", "master"]))
        self.enter(patch.object(flow, "contains", return_value=True))
        gh = self.enter(patch.object(flow, "gh"))
        flow.prepare(self.source, self.now.replace(day=8))
        gh.assert_not_called()

    def test_only_verified_merge_tree_receives_status(self):
        self.enter(patch.object(flow, "release_inputs", return_value=(self.source, "candidate", self.pull)))
        self.enter(patch.object(flow, "tip", return_value="master"))
        self.enter(patch.object(flow, "tags", return_value={(self.now.date(), 0): "candidate"}))
        for tree in ["wrong", "expected"]:
            paths = []
            def fake_api(path, *args):
                paths.append(path)
                return {"git/ref/pull/99/merge": {"object": {"sha": "testmerge"}},
                        "git/commits/testmerge": {"tree": {"sha": tree}, "parents": [{"sha": "master"}, {"sha": "candidate"}]},
                        "git/commits/candidate": {"tree": {"sha": "expected"}},
                        "pulls/99/merge": {"merged": True}}.get(path)
            with self.subTest(tree=tree), patch.object(flow, "api", side_effect=fake_api):
                if tree == "wrong":
                    with self.assertRaises(ValueError):
                        flow.finalize()
                    self.assertNotIn("statuses/testmerge", paths)
                else:
                    flow.finalize()
                    self.assertEqual(paths[-2:], ["statuses/testmerge", "pulls/99/merge"])
